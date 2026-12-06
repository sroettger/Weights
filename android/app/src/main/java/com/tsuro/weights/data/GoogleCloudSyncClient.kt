package com.tsuro.weights.data

import android.net.Uri
import android.util.Base64
import com.tsuro.weights.domain.HangboardEngine
import com.tsuro.weights.domain.PlannerEngine
import com.tsuro.weights.model.CloudPayload
import com.tsuro.weights.model.CloudSyncState
import com.tsuro.weights.model.DEFAULT_GOOGLE_CLIENT_ID
import com.tsuro.weights.model.FriendEntry
import com.tsuro.weights.model.GITHUB_PAGES_REDIRECT_URI
import com.tsuro.weights.model.HealthSummary
import com.tsuro.weights.model.LiftRecord
import com.tsuro.weights.model.OAuthTokenState
import com.tsuro.weights.model.WeightsJson
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.model.WorkoutHistoryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.max
import kotlin.math.roundToInt

@Serializable
data class FriendInviteToken(
    val v: Int = 1,
    val s: String,
    val n: String,
    val e: String = "",
)

data class GoogleUserProfile(
    val sub: String,
    val email: String,
    val name: String,
    val picture: String,
)

class GoogleCloudSyncClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
) {
    companion object {
        const val CLOUD_STATE_FILENAME = "weights_coach_state_v1.json"
        const val CLOUD_SCOPES = "openid email profile https://www.googleapis.com/auth/drive.appdata"
        const val HEALTH_SCOPES =
            "https://www.googleapis.com/auth/googlehealth.activity_and_fitness.readonly " +
                "https://www.googleapis.com/auth/googlehealth.activity_and_fitness.writeonly " +
                "https://www.googleapis.com/auth/googlehealth.health_metrics_and_measurements.readonly " +
                "https://www.googleapis.com/auth/googlehealth.sleep.readonly"

        fun isPureHealthScope(scope: String): Boolean {
            val parts = scope.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            return parts.isNotEmpty() && parts.all { it.startsWith("https://www.googleapis.com/auth/googlehealth.") }
        }

        /**
         * Normalizes ISO / PostgREST / Google timestamps (`+00:00`, `+00`, space-separated) to `Z`
         * before `Instant.parse` for strict Android ART runtime compatibility.
         */
        fun parseIsoEpochMs(raw: String): Long? {
            val s = raw.trim()
                .replace(' ', 'T')
                .replace(Regex("\\+00(?::00)?$"), "Z")
            return runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()
        }

        fun buildOAuthUrl(
            purpose: String, // "cloud" | "health"
            clientId: String = DEFAULT_GOOGLE_CLIENT_ID,
            loginHint: String = "",
            selectAccount: Boolean = false,
        ): String {
            val cid = clientId.ifBlank { DEFAULT_GOOGLE_CLIENT_ID }
            val nonce = UUID.randomUUID().toString().replace("-", "").take(18)
            val statePrefix = if (purpose == "health") "andr_gh_" else "andr_gc_"
            val scopes = if (purpose == "health") HEALTH_SCOPES else CLOUD_SCOPES
            val builder = Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
                .appendQueryParameter("client_id", cid)
                .appendQueryParameter("redirect_uri", GITHUB_PAGES_REDIRECT_URI)
                .appendQueryParameter("response_type", "token")
                .appendQueryParameter("scope", scopes)
                .appendQueryParameter("state", "$statePrefix$nonce")
            if (loginHint.isNotBlank() && !selectAccount) {
                builder.appendQueryParameter("login_hint", loginHint)
            }
            if (selectAccount) {
                builder.appendQueryParameter("prompt", "select_account")
            }
            return builder.build().toString()
        }

        fun encodeFriendInvite(name: String, pairSecret: String, email: String = ""): String {
            val json = WeightsJson.encodeToString(
                FriendInviteToken(v = 1, s = pairSecret, n = name.ifBlank { "Friend" }, e = email),
            )
            val b64 = Base64.encodeToString(
                json.toByteArray(StandardCharsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
            )
            return "https://sroettger.github.io/Weights/#fr=$b64"
        }

        fun decodeFriendInvite(rawInput: String): FriendEntry? {
            val raw = rawInput.trim()
            val tokenPart = when {
                raw.contains("fr=") -> raw.substringAfter("fr=").substringBefore("&")
                else -> raw
            }
            if (tokenPart.isBlank()) return null
            return runCatching {
                val bytes = Base64.decode(tokenPart, Base64.URL_SAFE)
                val parsed = WeightsJson.decodeFromString<FriendInviteToken>(String(bytes, StandardCharsets.UTF_8))
                if (parsed.s.isBlank()) return null
                FriendEntry(
                    id = "fr_${parsed.s.take(10)}",
                    name = parsed.n.ifBlank { "Friend" },
                    email = parsed.e,
                    pairSecret = parsed.s,
                    addedAt = System.currentTimeMillis(),
                )
            }.getOrNull()
        }

        fun deriveEmailPairSecret(emailA: String, emailB: String): String {
            val sorted = listOf(emailA.trim().lowercase(), emailB.trim().lowercase()).sorted().joinToString("|")
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("weights-friend-pair-v28:$sorted".toByteArray(StandardCharsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return "em_${hex.take(26)}"
        }

        fun encryptPartnerPayload(secret: String, plaintextJson: String): String {
            val keyBytes = MessageDigest.getInstance("SHA-256")
                .digest("weights-ephemeral-aes-v28:$secret".toByteArray(StandardCharsets.UTF_8))
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            val ct = cipher.doFinal(plaintextJson.toByteArray(StandardCharsets.UTF_8))
            val combined = iv + ct
            val b64 = Base64.encodeToString(combined, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            return "e1.$b64"
        }
    }

    suspend fun fetchUserProfile(accessToken: String): GoogleUserProfile? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://openidconnect.googleapis.com/v1/userinfo")
            .header("Authorization", "Bearer $accessToken")
            .build()
        runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string().orEmpty()
                val obj = WeightsJson.parseToJsonElement(body).jsonObject
                val sub = obj["sub"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val email = obj["email"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (sub.isBlank() && email.isBlank()) return@withContext null
                GoogleUserProfile(
                    sub = sub.ifBlank { email },
                    email = email,
                    name = (obj["given_name"]?.jsonPrimitive?.contentOrNull ?: obj["name"]?.jsonPrimitive?.contentOrNull).orEmpty(),
                    picture = obj["picture"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }
        }.getOrNull()
    }

    private fun findCloudFileId(accessToken: String): Result<String?> {
        val q = Uri.encode("name='$CLOUD_STATE_FILENAME' and trashed=false")
        val url = "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=$q&orderBy=modifiedTime%20desc&pageSize=3&fields=files(id,name,modifiedTime)"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Drive HTTP ${resp.code}: ${txt.take(180)}")
                }
                val obj = WeightsJson.parseToJsonElement(txt).jsonObject
                val first = obj["files"]?.jsonArray?.firstOrNull()?.jsonObject
                first?.get("id")?.jsonPrimitive?.contentOrNull
            }
        }
    }

    suspend fun pullCloudState(accessToken: String, knownFileId: String = ""): Result<Pair<String, CloudPayload?>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val fileId = knownFileId.ifBlank { findCloudFileId(accessToken).getOrThrow().orEmpty() }
                if (fileId.isBlank()) return@runCatching "" to null
                val req = Request.Builder()
                    .url("https://www.googleapis.com/drive/v3/files/${Uri.encode(fileId)}?alt=media")
                    .header("Authorization", "Bearer $accessToken")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (resp.code == 404) return@runCatching "" to null
                    val txt = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Drive download HTTP ${resp.code}")
                    }
                    val payload = WeightsJson.decodeFromString<CloudPayload>(txt)
                    fileId to payload
                }
            }
        }

    suspend fun pushCloudState(accessToken: String, state: WeightsState, knownFileId: String = ""): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = buildCloudPayloadFromState(state)
                val jsonStr = WeightsJson.encodeToString(payload)
                var targetId = knownFileId.ifBlank { findCloudFileId(accessToken).getOrThrow().orEmpty() }

                if (targetId.isNotBlank()) {
                    val patchReq = Request.Builder()
                        .url("https://www.googleapis.com/upload/drive/v3/files/${Uri.encode(targetId)}?uploadType=media&fields=id")
                        .patch(jsonStr.toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .header("Authorization", "Bearer $accessToken")
                        .build()
                    http.newCall(patchReq).execute().use { resp ->
                        if (resp.isSuccessful) return@runCatching targetId
                        if (resp.code != 404) {
                            throw IllegalStateException("Drive update HTTP ${resp.code}")
                        }
                        targetId = ""
                    }
                }

                val boundary = "weights_cloud_${System.currentTimeMillis()}"
                val metaJson = """{"name":"$CLOUD_STATE_FILENAME","parents":["appDataFolder"],"mimeType":"application/json"}"""
                val multipart = buildString {
                    append("--$boundary\r\n")
                    append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                    append(metaJson).append("\r\n")
                    append("--$boundary\r\n")
                    append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                    append(jsonStr).append("\r\n")
                    append("--$boundary--")
                }
                val createReq = Request.Builder()
                    .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id")
                    .post(multipart.toRequestBody("multipart/related; boundary=$boundary".toMediaType()))
                    .header("Authorization", "Bearer $accessToken")
                    .build()
                http.newCall(createReq).execute().use { resp ->
                    val txt = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Drive create HTTP ${resp.code}: ${txt.take(180)}")
                    }
                    val obj = WeightsJson.parseToJsonElement(txt).jsonObject
                    obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                }
            }
        }

    suspend fun publishPartnerSnapshot(pairSecret: String, state: WeightsState): Boolean = withContext(Dispatchers.IO) {
        if (pairSecret.isBlank()) return@withContext false
        val topicDigest = MessageDigest.getInstance("SHA-256")
            .digest("weights-ntfy-topic-v28:$pairSecret".toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
        val snapJson = """{"name":${WeightsJson.encodeToString(state.athlete.name)},"split":${WeightsJson.encodeToString(state.activeSession?.splitName ?: "")},"step":${state.activeSession?.currentStepIndex ?: 0},"ts":${System.currentTimeMillis()}}"""
        val encrypted = encryptPartnerPayload(pairSecret, snapJson)
        val req = Request.Builder()
            .url("https://ntfy.sh/wgt28_$topicDigest")
            .post(encrypted.toRequestBody("text/plain; charset=utf-8".toMediaType()))
            .build()
        runCatching {
            http.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun pullGoogleHealthSummary(accessToken: String): Result<HealthSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://health.googleapis.com/v4/users/me/dataTypes/daily-resting-heart-rate/dataPoints?pageSize=14")
                .header("Authorization", "Bearer $accessToken")
                .build()
            var latestRhr: Int? = null
            val rhrs = mutableListOf<Int>()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Google Health HTTP ${resp.code}")
                }
                val obj = WeightsJson.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                obj["dataPoints"]?.jsonArray?.forEach { dp ->
                    val bpm = dp.jsonObject["beatsPerMinute"]?.jsonPrimitive?.doubleOrNull?.roundToInt()
                        ?: dp.jsonObject["value"]?.jsonPrimitive?.intOrNull
                    if (bpm != null && bpm in 35..120) {
                        rhrs += bpm
                        if (latestRhr == null) latestRhr = bpm
                    }
                }
            }
            val sorted = rhrs.sorted()
            val medianRhr = if (sorted.isNotEmpty()) sorted[sorted.size / 2] else null
            HealthSummary(
                syncedAt = System.currentTimeMillis(),
                todayRhr = latestRhr,
                baselineRhr = medianRhr,
            )
        }
    }

    suspend fun pushWorkoutToGoogleHealth(accessToken: String, entry: WorkoutHistoryEntry): Boolean =
        withContext(Dispatchers.IO) {
            if (accessToken.isBlank()) return@withContext false
            val startMs = entry.startedAt ?: (entry.date - entry.durationMin * 60_000L)
            val startIso = Instant.ofEpochMilli(startMs).toString()
            val endIso = Instant.ofEpochMilli(entry.date).toString()
            val exerciseType = if (entry.splitName.contains("Cardio", ignoreCase = true)) "AEROBIC_WORKOUT" else "STRENGTH_TRAINING"
            val payload = JsonObject(
                mapOf(
                    "exerciseType" to JsonPrimitive(exerciseType),
                    "title" to JsonPrimitive("Weights · ${entry.splitName}"),
                    "startTime" to JsonPrimitive(startIso),
                    "endTime" to JsonPrimitive(endIso),
                ),
            )
            val req = Request.Builder()
                .url("https://health.googleapis.com/v4/users/me/dataTypes/exercise/dataPoints")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Authorization", "Bearer $accessToken")
                .build()
            runCatching {
                http.newCall(req).execute().use { it.isSuccessful }
            }.getOrDefault(false)
        }

    fun buildCloudPayloadFromState(state: WeightsState): CloudPayload {
        val realHist = state.history.filter { it.id != "hist_seed_1" }.take(80)
        return CloudPayload(
            schemaVersion = 1,
            updatedAt = if (state.updatedAt > 0) state.updatedAt else System.currentTimeMillis(),
            accountSub = state.cloudSync.sub,
            accountEmail = state.cloudSync.email,
            settings = state.settings,
            athlete = state.athlete.copy(
                fingerTraining = HangboardEngine.normalizeFingerTraining(
                    state.athlete.fingerTraining,
                    state.athlete.bodyweightKg,
                ),
            ),
            floorOverrides = state.floorOverrides,
            friends = state.friends,
            deletedHistoryIds = state.deletedHistoryIds.takeLast(120),
            history = realHist,
            wearablePrefs = state.wearable.copy(googleHealthAuth = null),
        )
    }

    /**
     * Lossless cross-device merge matching `cloud-sync.js`:
     * - Isolates accounts when `sub` differs
     * - Auto-restores full profile on a fresh un-onboarded device
     * - Unions workout history (respecting `deletedHistoryIds` tombstones) & picks freshest per-machine lift records
     */
    fun mergeCloudAndLocalState(
        localState: WeightsState,
        cloudPayload: CloudPayload?,
        userProfile: GoogleUserProfile? = null,
        authToken: OAuthTokenState? = localState.cloudSync.auth,
        driveFileId: String = localState.cloudSync.driveFileId,
    ): WeightsState {
        val prevSub = localState.cloudSync.sub.trim()
        val nextSub = (userProfile?.sub ?: cloudPayload?.accountSub ?: prevSub).trim()
        val switchedAccount = prevSub.isNotEmpty() && nextSub.isNotEmpty() && prevSub != nextSub
        val baseLocal = if (switchedAccount) WeightsState(partnerSync = localState.partnerSync) else localState

        val nextCloudMeta = CloudSyncState(
            auth = authToken,
            sub = nextSub,
            email = userProfile?.email?.ifBlank { null } ?: cloudPayload?.accountEmail?.ifBlank { null } ?: baseLocal.cloudSync.email,
            name = userProfile?.name?.ifBlank { null } ?: baseLocal.cloudSync.name,
            picture = userProfile?.picture?.ifBlank { null } ?: baseLocal.cloudSync.picture,
            driveFileId = driveFileId,
            lastSyncedAt = System.currentTimeMillis(),
            lastError = "",
        )

        if (cloudPayload == null) {
            return baseLocal.copy(cloudSync = nextCloudMeta)
        }

        val tombstones = (baseLocal.deletedHistoryIds + cloudPayload.deletedHistoryIds).distinct().takeLast(120)
        val tombstoneSet = tombstones.toSet()

        val localRealHist = baseLocal.history.filter { it.id != "hist_seed_1" && !tombstoneSet.contains(it.id) }
        val isFreshLocal = !baseLocal.athlete.onboarded && localRealHist.isEmpty()

        if (isFreshLocal) {
            val restored = baseLocal.copy(
                updatedAt = max(cloudPayload.updatedAt, System.currentTimeMillis()),
                settings = cloudPayload.settings,
                athlete = cloudPayload.athlete.copy(onboarded = true),
                floorOverrides = cloudPayload.floorOverrides,
                friends = cloudPayload.friends,
                deletedHistoryIds = tombstones,
                history = cloudPayload.history.filterNot { tombstoneSet.contains(it.id) }.take(80),
                cloudSync = nextCloudMeta,
                activeSession = null,
            )
            return restored.copy(activeSession = PlannerEngine.createDynamicSession(restored))
        }

        val cloudNewer = cloudPayload.updatedAt > baseLocal.updatedAt
        val locAth = baseLocal.athlete
        val cldAth = cloudPayload.athlete
        val primaryAth = if (cloudNewer) cldAth else locAth
        val secondaryAth = if (cloudNewer) locAth else cldAth

        // Merge lifts per machine by freshest lastAt
        val allMachineIds = (locAth.lifts.keys + cldAth.lifts.keys).distinct()
        val mergedLifts = mutableMapOf<String, LiftRecord>()
        for (id in allMachineIds) {
            val l = locAth.lifts[id]
            val c = cldAth.lifts[id]
            mergedLifts[id] = when {
                l != null && c == null -> l
                c != null && l == null -> c!!
                l != null && c != null -> {
                    val winner = when {
                        c.lastAt != l.lastAt -> if (c.lastAt > l.lastAt) c else l
                        c.calibrated != l.calibrated -> if (c.calibrated) c else l
                        cloudNewer -> c
                        else -> l
                    }
                    val combinedHist = (l.history + c.history)
                        .sortedBy { it.date }
                        .distinctBy { it.date / 60_000L }
                        .takeLast(12)
                    winner.copy(calibrated = l.calibrated || c.calibrated, history = combinedHist)
                }
                else -> LiftRecord()
            }
        }

        // Union history newest-first
        val seenIds = mutableSetOf<String>()
        val seenFuzzy = mutableSetOf<String>()
        val mergedHistory = (localRealHist + cloudPayload.history)
            .filter { it.id != "hist_seed_1" && !tombstoneSet.contains(it.id) }
            .sortedByDescending { it.date }
            .filter { item ->
                val fk = "${(item.startedAt ?: item.date) / 60_000L}_${item.splitName}"
                val keep = (item.id.isBlank() || !seenIds.contains(item.id)) && !seenFuzzy.contains(fk)
                if (keep) {
                    if (item.id.isNotBlank()) seenIds += item.id
                    seenFuzzy += fk
                }
                keep
            }
            .take(80)

        // Merge friends by pairSecret
        val mergedFriends = (baseLocal.friends + cloudPayload.friends)
            .filter { it.pairSecret.isNotBlank() }
            .groupBy { it.pairSecret }
            .map { (_, entries) -> entries.maxBy { it.name.length } }

        val cloudMesoAhead = cldAth.mesocycle.totalCompleted > locAth.mesocycle.totalCompleted
        val mesoWinner = if (cloudMesoAhead) cldAth.mesocycle else locAth.mesocycle

        val mergedState = baseLocal.copy(
            updatedAt = max(max(baseLocal.updatedAt, cloudPayload.updatedAt), System.currentTimeMillis()),
            settings = if (cloudNewer) cloudPayload.settings else baseLocal.settings,
            athlete = primaryAth.copy(
                onboarded = locAth.onboarded || cldAth.onboarded,
                mesocycle = mesoWinner,
                lastWorkoutAt = max(locAth.lastWorkoutAt ?: 0L, cldAth.lastWorkoutAt ?: 0L).takeIf { it > 0L },
                lifts = mergedLifts,
                jointFlags = secondaryAth.jointFlags + primaryAth.jointFlags,
                formNotes = secondaryAth.formNotes + primaryAth.formNotes,
            ),
            floorOverrides = if (cloudNewer) baseLocal.floorOverrides + cloudPayload.floorOverrides else cloudPayload.floorOverrides + baseLocal.floorOverrides,
            friends = mergedFriends,
            deletedHistoryIds = tombstones,
            history = mergedHistory,
            cloudSync = nextCloudMeta,
        )

        val liveInProgress = mergedState.activeSession != null && mergedState.activeSession.phase != "briefing"
        return if (!liveInProgress && cloudMesoAhead) {
            mergedState.copy(activeSession = PlannerEngine.createDynamicSession(mergedState))
        } else {
            mergedState
        }
    }
}
