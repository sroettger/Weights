package com.tsuro.weights.data

import android.net.Uri
import com.tsuro.weights.domain.HangboardEngine
import com.tsuro.weights.domain.PlannerEngine
import com.tsuro.weights.model.CloudPayload
import com.tsuro.weights.model.CloudSyncState
import com.tsuro.weights.model.DEFAULT_GOOGLE_CLIENT_ID
import com.tsuro.weights.model.DriveLiveSnapshot
import com.tsuro.weights.model.FingerTrainingState
import com.tsuro.weights.model.FriendEntry
import com.tsuro.weights.model.GITHUB_PAGES_REDIRECT_URI
import com.tsuro.weights.model.LiftRecord
import com.tsuro.weights.model.OAuthTokenState
import com.tsuro.weights.model.WeightsJson
import com.tsuro.weights.model.WeightsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.max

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

data class LivePartnerSnapshot(
    val pairSecret: String = "",
    val friendName: String,
    val splitId: String = "",
    val splitName: String,
    val phase: String = "briefing",
    val stepIndex: Int,
    val stationId: String = "",
    val stationName: String = "",
    val setsDone: Int = 0,
    val setsTotal: Int = 0,
    val restEndMs: Long? = null,
    val planStationIds: List<String> = emptyList(),
    val planSetCounts: Map<String, Int> = emptyMap(),
    val estimatedMin: Int = 0,
    val durationTargetMin: Int = 0,
    val sharedTimeMin: Int? = null,
    val cardioMode: String = "zone2",
    val cardioMin: Int = 12,
    val planVersion: Long = 0L,
    val planOrigin: String = "",
    val planChangeNote: String = "",
    val timestampMs: Long,
)

class GoogleCloudSyncClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build(),
) {
    companion object {
        const val CLOUD_STATE_FILENAME = "weights_coach_state_v1.json"
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        const val DRIVE_MIRROR_FOLDER_NAME = "Weights Coach"
        const val DRIVE_MIRROR_FILENAME = "weights_live_state.json"
        const val CLOUD_SCOPES = "openid email profile https://www.googleapis.com/auth/drive.appdata $DRIVE_FILE_SCOPE"

        fun hasDriveFileScope(token: OAuthTokenState?): Boolean =
            token?.scope?.contains("drive.file", ignoreCase = true) == true

        private fun encodeBase64Url(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        private fun decodeBase64Url(str: String): ByteArray {
            val clean = str.trim().trimEnd('=')
            return Base64.getUrlDecoder().decode(clean)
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

        fun buildCloudOAuthUrlWithState(
            clientId: String = DEFAULT_GOOGLE_CLIENT_ID,
            loginHint: String = "",
            selectAccount: Boolean = false,
            forceConsent: Boolean = false,
        ): Pair<String, String> {
            val cid = clientId.ifBlank { DEFAULT_GOOGLE_CLIENT_ID }
            val state = "andr_gc_${UUID.randomUUID().toString().replace("-", "")}"
            fun enc(v: String): String = java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")
            val params = mutableListOf(
                "client_id" to cid,
                "redirect_uri" to GITHUB_PAGES_REDIRECT_URI,
                "response_type" to "token",
                "scope" to CLOUD_SCOPES,
                "state" to state,
            )
            if (loginHint.isNotBlank() && !selectAccount) {
                params += "login_hint" to loginHint
            }
            when {
                selectAccount && forceConsent -> params += "prompt" to "select_account consent"
                selectAccount -> params += "prompt" to "select_account"
                forceConsent -> params += "prompt" to "consent"
            }
            val query = params.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
            return "https://accounts.google.com/o/oauth2/v2/auth?$query" to state
        }

        fun buildCloudOAuthUrl(
            clientId: String = DEFAULT_GOOGLE_CLIENT_ID,
            loginHint: String = "",
            selectAccount: Boolean = false,
            forceConsent: Boolean = false,
        ): String = buildCloudOAuthUrlWithState(clientId, loginHint, selectAccount, forceConsent).first

        fun encodeFriendInvite(name: String, pairSecret: String, email: String = ""): String {
            val json = WeightsJson.encodeToString(
                FriendInviteToken(v = 1, s = pairSecret, n = name.ifBlank { "Friend" }, e = email),
            )
            val b64 = encodeBase64Url(json.toByteArray(StandardCharsets.UTF_8))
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
                val bytes = decodeBase64Url(tokenPart)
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

        fun normalizeFriendEmail(rawEmail: String): String {
            val clean = rawEmail.trim().lowercase()
            if (!clean.contains('@')) return ""
            val parts = clean.split('@', limit = 2)
            val local = parts.getOrNull(0).orEmpty()
            val domain = parts.getOrNull(1).orEmpty()
            if (local.isEmpty() || domain.isEmpty()) return ""
            val canonDomain = if (domain == "googlemail.com") "gmail.com" else domain
            return "$local@$canonDomain"
        }

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray(StandardCharsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun deriveEmailPairSecret(emailA: String, emailB: String): String {
            val a = normalizeFriendEmail(emailA)
            val b = normalizeFriendEmail(emailB)
            if (a.isEmpty() || b.isEmpty() || a == b) return ""
            val sorted = listOf(a, b).sorted().joinToString("|")
            return "em_${sha256Hex("weights-friend-pair-v28:$sorted").take(26)}"
        }

        /**
         * Matches `deriveGroupMaterial` in `js/sync.js` (`wgt28_ch_<22hex>`).
         */
        fun deriveGroupTopicId(secret: String): String {
            val clean = secret.trim()
            if (clean.length < 6) return ""
            val topicHash = sha256Hex("weights-ephemeral-group-v28:$clean")
            return "wgt28_ch_${topicHash.take(22)}"
        }

        fun encryptPartnerPayload(secret: String, plaintextJson: String): String {
            val keyBytes = MessageDigest.getInstance("SHA-256")
                .digest("weights-ephemeral-aes-v28:${secret.trim()}".toByteArray(StandardCharsets.UTF_8))
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            val ct = cipher.doFinal(plaintextJson.toByteArray(StandardCharsets.UTF_8))
            val combined = iv + ct
            return "e1.${encodeBase64Url(combined)}"
        }

        fun decryptPartnerPayload(secret: String, envelope: String): String? {
            val clean = envelope.trim()
            if (!clean.startsWith("e1.")) return null
            return runCatching {
                val raw = decodeBase64Url(clean.removePrefix("e1."))
                if (raw.size < 29) return null
                val iv = raw.copyOfRange(0, 12)
                val ct = raw.copyOfRange(12, raw.size)
                val keyBytes = MessageDigest.getInstance("SHA-256")
                    .digest("weights-ephemeral-aes-v28:${secret.trim()}".toByteArray(StandardCharsets.UTF_8))
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
                String(cipher.doFinal(ct), StandardCharsets.UTF_8)
            }.getOrNull()
        }

        fun mergeFingerTraining(
            localFt: FingerTrainingState,
            cloudFt: FingerTrainingState,
            bodyweightKg: Double = 70.0,
            preferCloudOnTie: Boolean = false,
        ): FingerTrainingState {
            val loc = HangboardEngine.normalizeFingerTraining(localFt, bodyweightKg)
            val cld = HangboardEngine.normalizeFingerTraining(cloudFt, bodyweightKg)
            val locLast = max(loc.lastSubmaxAt ?: 0L, loc.lastMaxAt ?: 0L)
            val cldLast = max(cld.lastSubmaxAt ?: 0L, cld.lastMaxAt ?: 0L)
            val winner = when {
                cldLast != locLast -> if (cldLast > locLast) cld else loc
                preferCloudOnTie -> cld
                else -> loc
            }

            val dedupLogs = (loc.recentLogs + cld.recentLogs)
                .sortedByDescending { it.date }
                .distinctBy { it.id.ifBlank { "${it.date / 60_000L}" } }
                .take(80)

            val mvc2Hand = when {
                loc.calibrated2Hand && !cld.calibrated2Hand -> loc.mvc2Hand20mmKg
                cld.calibrated2Hand && !loc.calibrated2Hand -> cld.mvc2Hand20mmKg
                else -> winner.mvc2Hand20mmKg
            }
            val mvcLeft = when {
                loc.calibrated1Arm && !cld.calibrated1Arm -> loc.mvcLeft20mmKg
                cld.calibrated1Arm && !loc.calibrated1Arm -> cld.mvcLeft20mmKg
                else -> winner.mvcLeft20mmKg
            }
            val mvcRight = when {
                loc.calibrated1Arm && !cld.calibrated1Arm -> loc.mvcRight20mmKg
                cld.calibrated1Arm && !loc.calibrated1Arm -> cld.mvcRight20mmKg
                else -> winner.mvcRight20mmKg
            }

            val mvc2Hand14 = when {
                loc.mvc2Hand14mmKg > 10.0 && cld.mvc2Hand14mmKg <= 10.0 -> loc.mvc2Hand14mmKg
                cld.mvc2Hand14mmKg > 10.0 && loc.mvc2Hand14mmKg <= 10.0 -> cld.mvc2Hand14mmKg
                else -> winner.mvc2Hand14mmKg
            }

            return HangboardEngine.normalizeFingerTraining(
                winner.copy(
                    calibrated2Hand = loc.calibrated2Hand || cld.calibrated2Hand,
                    calibrated1Arm = loc.calibrated1Arm || cld.calibrated1Arm,
                    mvc2Hand20mmKg = mvc2Hand,
                    mvc2Hand14mmKg = mvc2Hand14,
                    mvcLeft20mmKg = mvcLeft,
                    mvcRight20mmKg = mvcRight,
                    lastSubmaxAt = max(loc.lastSubmaxAt ?: 0L, cld.lastSubmaxAt ?: 0L).takeIf { it > 0L },
                    lastMaxAt = max(loc.lastMaxAt ?: 0L, cld.lastMaxAt ?: 0L).takeIf { it > 0L },
                    totalSessions = max(max(loc.totalSessions, cld.totalSessions), dedupLogs.size),
                    recentLogs = dedupLogs,
                ),
                bodyweightKg,
            )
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
                var fileId = knownFileId.ifBlank { findCloudFileId(accessToken).getOrThrow().orEmpty() }
                if (fileId.isBlank()) return@runCatching "" to null
                fun download(id: String): Pair<Int, String> {
                    val req = Request.Builder()
                        .url("https://www.googleapis.com/drive/v3/files/${Uri.encode(id)}?alt=media")
                        .header("Authorization", "Bearer $accessToken")
                        .build()
                    return http.newCall(req).execute().use { resp ->
                        resp.code to resp.body?.string().orEmpty()
                    }
                }
                var (code, txt) = download(fileId)
                // If knownFileId belonged to a previous account or was deleted, re-query appDataFolder before giving up.
                if (code == 404 && knownFileId.isNotBlank()) {
                    fileId = findCloudFileId(accessToken).getOrThrow().orEmpty()
                    if (fileId.isBlank()) return@runCatching "" to null
                    val retry = download(fileId)
                    code = retry.first
                    txt = retry.second
                }
                if (code == 404) return@runCatching "" to null
                if (code !in 200..299) {
                    throw IllegalStateException("Drive download HTTP $code")
                }
                val payload = WeightsJson.decodeFromString<CloudPayload>(txt)
                fileId to payload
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

    fun buildDriveLiveSnapshot(
        state: WeightsState,
        nowMs: Long = System.currentTimeMillis(),
    ): DriveLiveSnapshot {
        val realHist = state.history.filter { it.id != "hist_seed_1" }.take(80)
        return DriveLiveSnapshot(
            schemaVersion = 2,
            exportedAt = nowMs,
            exportedIso = Instant.ofEpochMilli(nowMs).toString(),
            accountEmail = state.cloudSync.email,
            settings = state.settings,
            athlete = state.athlete.copy(
                fingerTraining = HangboardEngine.normalizeFingerTraining(
                    state.athlete.fingerTraining,
                    state.athlete.bodyweightKg,
                ),
            ),
            activeSession = state.activeSession?.copy(activeGroupSecret = null),
            history = realHist,
            wearableSummary = state.wearable.googleHealthSummary,
        )
    }

    private fun ensureMirrorFolderId(accessToken: String, knownFolderId: String): Result<String> {
        if (knownFolderId.isNotBlank()) return Result.success(knownFolderId)
        val q = Uri.encode("name='$DRIVE_MIRROR_FOLDER_NAME' and mimeType='application/vnd.google-apps.folder' and trashed=false")
        val searchUrl = "https://www.googleapis.com/drive/v3/files?spaces=drive&q=$q&orderBy=modifiedTime%20desc&pageSize=3&fields=files(id,name)"
        val searchReq = Request.Builder()
            .url(searchUrl)
            .header("Authorization", "Bearer $accessToken")
            .build()
        return runCatching {
            val existing = http.newCall(searchReq).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Drive mirror folder lookup HTTP ${resp.code}: ${txt.take(160)}")
                }
                val obj = WeightsJson.parseToJsonElement(txt).jsonObject
                obj["files"]?.jsonArray?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty()
            }
            if (existing.isNotBlank()) return@runCatching existing

            val metaJson = """{"name":"$DRIVE_MIRROR_FOLDER_NAME","mimeType":"application/vnd.google-apps.folder"}"""
            val createReq = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files?fields=id")
                .post(metaJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Authorization", "Bearer $accessToken")
                .build()
            http.newCall(createReq).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Drive mirror folder create HTTP ${resp.code}: ${txt.take(160)}")
                }
                val obj = WeightsJson.parseToJsonElement(txt).jsonObject
                obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    .ifBlank { throw IllegalStateException("Drive mirror folder id missing") }
            }
        }
    }

    private fun findMirrorFileId(accessToken: String, folderId: String): Result<String?> {
        val q = Uri.encode("name='$DRIVE_MIRROR_FILENAME' and '$folderId' in parents and trashed=false")
        val url = "https://www.googleapis.com/drive/v3/files?spaces=drive&q=$q&orderBy=modifiedTime%20desc&pageSize=3&fields=files(id,name,modifiedTime)"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Drive mirror lookup HTTP ${resp.code}: ${txt.take(160)}")
                }
                val obj = WeightsJson.parseToJsonElement(txt).jsonObject
                obj["files"]?.jsonArray?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
            }
        }
    }

    /**
     * Mirrors a readable [DriveLiveSnapshot] to `My Drive / Weights Coach / weights_live_state.json`
     * using the non-sensitive `drive.file` scope. Returns `(folderId, fileId)`.
     */
    suspend fun pushDriveLiveMirror(
        accessToken: String,
        state: WeightsState,
        knownFolderId: String = "",
        knownFileId: String = "",
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val snapshot = buildDriveLiveSnapshot(state)
            val jsonStr = WeightsJson.encodeToString(snapshot)
            var folderId = knownFolderId
            var targetId = knownFileId

            if (targetId.isNotBlank()) {
                val patchReq = Request.Builder()
                    .url("https://www.googleapis.com/upload/drive/v3/files/${Uri.encode(targetId)}?uploadType=media&fields=id")
                    .patch(jsonStr.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("Authorization", "Bearer $accessToken")
                    .build()
                http.newCall(patchReq).execute().use { resp ->
                    if (resp.isSuccessful) return@runCatching folderId to targetId
                    if (resp.code != 404) {
                        throw IllegalStateException("Drive mirror update HTTP ${resp.code}")
                    }
                    targetId = ""
                    folderId = ""
                }
            }

            folderId = ensureMirrorFolderId(accessToken, folderId).getOrThrow()
            targetId = findMirrorFileId(accessToken, folderId).getOrThrow().orEmpty()
            if (targetId.isNotBlank()) {
                val patchReq = Request.Builder()
                    .url("https://www.googleapis.com/upload/drive/v3/files/${Uri.encode(targetId)}?uploadType=media&fields=id")
                    .patch(jsonStr.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("Authorization", "Bearer $accessToken")
                    .build()
                http.newCall(patchReq).execute().use { resp ->
                    if (resp.isSuccessful) return@runCatching folderId to targetId
                    if (resp.code != 404) {
                        throw IllegalStateException("Drive mirror update HTTP ${resp.code}")
                    }
                    targetId = ""
                }
            }

            val boundary = "weights_mirror_${System.currentTimeMillis()}"
            val metaJson = """{"name":"$DRIVE_MIRROR_FILENAME","parents":["$folderId"],"mimeType":"application/json"}"""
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
                    throw IllegalStateException("Drive mirror create HTTP ${resp.code}: ${txt.take(180)}")
                }
                val obj = WeightsJson.parseToJsonElement(txt).jsonObject
                val newId = obj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                folderId to newId
            }
        }
    }

    fun encodePartnerSnapshotJson(
        state: WeightsState,
        nowMs: Long = System.currentTimeMillis(),
        phaseOverride: String? = null,
    ): String {
        val sess = state.activeSession
        val stepIdx = sess?.currentStepIndex ?: 0
        val curStep = sess?.steps?.getOrNull(stepIdx)
        val workSets = curStep?.sets?.filter { it.kind == "work" }.orEmpty()
        val isUni = workSets.any { it.side.isNotBlank() }
        val setsDone = if (isUni) {
            workSets.groupBy { it.setIndex }.count { (_, pair) -> pair.all { it.done } }
        } else {
            workSets.count { it.done }
        }
        val setsTotal = if (curStep != null) com.tsuro.weights.domain.PlannerEngine.countWorkRounds(curStep) else 0
        val effectivePhase = phaseOverride ?: (sess?.phase ?: "briefing")
        val restEndMs = if (effectivePhase == "resting" && state.timer.running && state.timer.mode == "rest" && !state.timer.paused) {
            state.timer.endTime
        } else {
            null
        }
        val planIds = sess?.steps?.map { it.stationId }.orEmpty()
        val planSets = sess?.steps
            ?.filter { it.type == "lift" }
            ?.associate { st -> st.stationId to com.tsuro.weights.domain.PlannerEngine.countWorkRounds(st) }
            .orEmpty()
        val estMin = sess?.estimatedMin ?: 0
        val targetMin = sess?.durationTargetMin ?: state.athlete.targetMinutes
        val sharedTimeMin = if (state.partner.enabled) sess?.tweaks?.durationMin else null
        val cardioStep = sess?.steps?.lastOrNull { it.type == "cardio" }
        val cardioMode = cardioStep?.cardioMode?.ifBlank { "zone2" } ?: "zone2"
        val cardioMin = ((cardioStep?.durationSec ?: (12 * 60)) / 60).coerceIn(5, 45)
        // planVersion only changes on explicit plan edits (swaps, reorders, set count changes, sync) — never on logging a set!
        val planVersion = sess?.planRevision ?: 0L
        val planOrigin = sess?.planChangeOrigin.orEmpty()
        val planChangeNote = sess?.planChangeNote.orEmpty()

        return buildString {
            append("{")
            append("\"t\":\"snap\",")
            append("\"v\":2,")
            append("\"from\":${WeightsJson.encodeToString(state.partnerSync.deviceId)},")
            append("\"name\":${WeightsJson.encodeToString(state.athlete.name)},")
            append("\"splitId\":${WeightsJson.encodeToString(sess?.splitId ?: "")},")
            append("\"split\":${WeightsJson.encodeToString(sess?.splitName ?: "")},")
            append("\"phase\":${WeightsJson.encodeToString(effectivePhase)},")
            append("\"step\":$stepIdx,")
            append("\"stationId\":${WeightsJson.encodeToString(curStep?.stationId ?: "")},")
            append("\"stationName\":${WeightsJson.encodeToString(curStep?.stationName ?: "")},")
            append("\"setsDone\":$setsDone,")
            append("\"setsTotal\":$setsTotal,")
            if (restEndMs != null) append("\"restEndMs\":$restEndMs,")
            append("\"plan\":${WeightsJson.encodeToString(planIds)},")
            append("\"planSets\":${WeightsJson.encodeToString(planSets)},")
            append("\"estMin\":$estMin,")
            append("\"targetMin\":$targetMin,")
            if (sharedTimeMin != null) append("\"sharedTimeMin\":$sharedTimeMin,")
            append("\"cardioMode\":${WeightsJson.encodeToString(cardioMode)},")
            append("\"cardioMin\":$cardioMin,")
            append("\"planVersion\":$planVersion,")
            if (planOrigin.isNotBlank()) append("\"planOrigin\":${WeightsJson.encodeToString(planOrigin)},")
            if (planChangeNote.isNotBlank()) append("\"planChangeNote\":${WeightsJson.encodeToString(planChangeNote)},")
            append("\"ts\":$nowMs")
            append("}")
        }
    }

    fun parsePartnerSnapshotJson(
        plain: String,
        friend: FriendEntry,
        localDeviceId: String,
    ): LivePartnerSnapshot? {
        val inner = runCatching { WeightsJson.parseToJsonElement(plain).jsonObject }.getOrNull() ?: return null
        val senderDev = inner["from"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (senderDev.isNotEmpty() && senderDev == localDeviceId) return null
        val split = inner["split"]?.jsonPrimitive?.contentOrNull
            ?: inner["splitName"]?.jsonPrimitive?.contentOrNull
            ?: return null
        val step = inner["step"]?.jsonPrimitive?.intOrNull
            ?: inner["stepIndex"]?.jsonPrimitive?.intOrNull
            ?: 0
        val rawTs = inner["ts"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis()
        if (rawTs > System.currentTimeMillis() + 5 * 60_000L) return null
        val ts = rawTs
        val senderName = inner["name"]?.jsonPrimitive?.contentOrNull?.ifBlank { null } ?: friend.name
        val planIds = runCatching {
            inner["plan"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.filter { it.isNotBlank() }
        }.getOrNull().orEmpty()
        val planSets = runCatching {
            inner["planSets"]?.jsonObject?.entries?.mapNotNull { (k, v) ->
                val n = v.jsonPrimitive.intOrNull
                if (k.isNotBlank() && n != null && n in 1..8) k to n else null
            }?.toMap()
        }.getOrNull().orEmpty()
        return LivePartnerSnapshot(
            pairSecret = friend.pairSecret,
            friendName = senderName,
            splitId = inner["splitId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            splitName = split,
            phase = inner["phase"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "active" },
            stepIndex = step,
            stationId = inner["stationId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            stationName = inner["stationName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            setsDone = inner["setsDone"]?.jsonPrimitive?.intOrNull ?: 0,
            setsTotal = inner["setsTotal"]?.jsonPrimitive?.intOrNull ?: 0,
            restEndMs = inner["restEndMs"]?.jsonPrimitive?.longOrNull,
            planStationIds = planIds,
            planSetCounts = planSets,
            estimatedMin = inner["estMin"]?.jsonPrimitive?.intOrNull ?: 0,
            durationTargetMin = inner["targetMin"]?.jsonPrimitive?.intOrNull ?: 0,
            sharedTimeMin = inner["sharedTimeMin"]?.jsonPrimitive?.intOrNull,
            cardioMode = inner["cardioMode"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "zone2" },
            cardioMin = inner["cardioMin"]?.jsonPrimitive?.intOrNull ?: 12,
            planVersion = inner["planVersion"]?.jsonPrimitive?.longOrNull ?: 0L,
            planOrigin = inner["planOrigin"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            planChangeNote = inner["planChangeNote"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            timestampMs = ts,
        )
    }

    suspend fun publishPartnerSnapshot(
        pairSecret: String,
        state: WeightsState,
        phaseOverride: String? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val topicId = deriveGroupTopicId(pairSecret)
        if (topicId.isBlank()) return@withContext false
        val snapJson = encodePartnerSnapshotJson(state, phaseOverride = phaseOverride)
        val encrypted = encryptPartnerPayload(pairSecret, snapJson)
        val body = encrypted.toRequestBody("text/plain; charset=utf-8".toMediaType())
        for (attempt in 0..1) {
            val req = Request.Builder()
                .url("https://ntfy.sh/$topicId")
                .post(body)
                .build()
            val ok = runCatching {
                http.newCall(req).execute().use { it.isSuccessful }
            }.getOrDefault(false)
            if (ok) return@withContext true
            if (attempt == 0) kotlinx.coroutines.delay(1200L)
        }
        false
    }

    suspend fun pollFriendSnapshots(
        friends: List<FriendEntry>,
        localDeviceId: String,
    ): List<LivePartnerSnapshot> = coroutineScope {
        friends.take(8).map { friend ->
            async(Dispatchers.IO) {
                val topicId = deriveGroupTopicId(friend.pairSecret)
                if (topicId.isBlank()) return@async null
                val req = Request.Builder()
                    .url("https://ntfy.sh/$topicId/json?poll=1&since=2h")
                    .build()
                runCatching {
                    http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val lines = resp.body?.string().orEmpty().lineSequence().toList()
                        var latestForFriend: LivePartnerSnapshot? = null
                        for (line in lines) {
                            if (line.isBlank()) continue
                            val msgObj = runCatching { WeightsJson.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                            val envelope = msgObj["message"]?.jsonPrimitive?.contentOrNull ?: continue
                            val plain = decryptPartnerPayload(friend.pairSecret, envelope) ?: continue
                            val parsed = parsePartnerSnapshotJson(plain, friend, localDeviceId) ?: continue
                            if (latestForFriend == null || parsed.timestampMs >= latestForFriend.timestampMs) {
                                latestForFriend = parsed
                            }
                        }
                        latestForFriend
                    }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
    }

    fun buildCloudPayloadFromState(state: WeightsState): CloudPayload {
        val realHist = state.history.filter { it.id != "hist_seed_1" }.take(250)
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
            deletedHistoryIds = state.deletedHistoryIds.takeLast(250),
            deletedFriendSecrets = state.deletedFriendSecrets.takeLast(60),
            history = realHist,
            wearablePrefs = state.wearable.copy(googleHealthAuth = null, googleHealthClientSecret = ""),
        )
    }

    /**
     * Lossless cross-device merge matching `cloud-sync.js`:
     * - Isolates accounts when `sub` differs
     * - Auto-restores full profile on a fresh un-onboarded device
     * - Unions workout history (respecting `deletedHistoryIds` & `deletedFriendSecrets` tombstones),
     *   merges `fingerTraining`, `wearablePrefs`, & picks freshest per-machine lift records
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
            mirrorFolderId = if (switchedAccount) "" else baseLocal.cloudSync.mirrorFolderId,
            mirrorFileId = if (switchedAccount) "" else baseLocal.cloudSync.mirrorFileId,
            mirrorLastSyncedAt = if (switchedAccount) 0L else baseLocal.cloudSync.mirrorLastSyncedAt,
            mirrorLastError = if (switchedAccount) "" else baseLocal.cloudSync.mirrorLastError,
        )

        if (cloudPayload == null) {
            return baseLocal.copy(cloudSync = nextCloudMeta)
        }

        val tombstones = (baseLocal.deletedHistoryIds + cloudPayload.deletedHistoryIds).distinct().takeLast(250)
        val tombstoneSet = tombstones.toSet()
        val friendTombstones = (baseLocal.deletedFriendSecrets + cloudPayload.deletedFriendSecrets).distinct().takeLast(60)
        val friendTombstoneSet = friendTombstones.toSet()

        val localRealHist = baseLocal.history.filter { it.id != "hist_seed_1" && !tombstoneSet.contains(it.id) }
        val isFreshLocal = !baseLocal.athlete.onboarded && localRealHist.isEmpty()

        if (isFreshLocal) {
            val restored = baseLocal.copy(
                updatedAt = max(cloudPayload.updatedAt, System.currentTimeMillis()),
                settings = cloudPayload.settings,
                wearable = cloudPayload.wearablePrefs.copy(
                    googleHealthAuth = null,
                    googleHealthSummary = cloudPayload.wearablePrefs.googleHealthSummary ?: baseLocal.wearable.googleHealthSummary,
                ),
                athlete = cloudPayload.athlete.copy(
                    onboarded = true,
                    fingerTraining = HangboardEngine.normalizeFingerTraining(
                        cloudPayload.athlete.fingerTraining,
                        cloudPayload.athlete.bodyweightKg,
                    ),
                ),
                floorOverrides = cloudPayload.floorOverrides,
                friends = cloudPayload.friends.filterNot { it.pairSecret in friendTombstoneSet },
                deletedHistoryIds = tombstones,
                deletedFriendSecrets = friendTombstones,
                history = cloudPayload.history.filterNot { tombstoneSet.contains(it.id) }.take(250),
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
                        .takeLast(60)
                    winner.copy(calibrated = l.calibrated || c.calibrated, history = combinedHist)
                }
                else -> LiftRecord()
            }
        }

        val mergedFingerTraining = mergeFingerTraining(
            localFt = locAth.fingerTraining,
            cloudFt = cldAth.fingerTraining,
            bodyweightKg = primaryAth.bodyweightKg,
            preferCloudOnTie = cloudNewer,
        )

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
            .take(250)

        // Merge friends by pairSecret, respecting deletion tombstones
        val mergedFriends = (baseLocal.friends + cloudPayload.friends)
            .filter { it.pairSecret.isNotBlank() && it.pairSecret !in friendTombstoneSet }
            .groupBy { it.pairSecret }
            .map { (_, entries) -> entries.maxBy { it.name.length } }

        // Respect cleared joint flags from the newer state; only preserve secondary flags created AFTER primary's last save
        val primaryUpdatedAt = if (cloudNewer) cloudPayload.updatedAt else baseLocal.updatedAt
        val mergedJointFlags = primaryAth.jointFlags.toMutableMap().apply {
            for ((joint, ts) in secondaryAth.jointFlags) {
                if (!containsKey(joint) && ts > primaryUpdatedAt) {
                    put(joint, ts)
                }
            }
        }

        val bestHcSummary = listOfNotNull(
            baseLocal.wearable.googleHealthSummary,
            cloudPayload.wearablePrefs.googleHealthSummary,
        ).maxByOrNull { it.syncedAt }

        val mergedWearable = if (cloudNewer) {
            cloudPayload.wearablePrefs.copy(
                googleHealthAuth = null,
                googleHealthSummary = bestHcSummary,
                uploadedSessionIds = baseLocal.wearable.uploadedSessionIds + cloudPayload.wearablePrefs.uploadedSessionIds,
            )
        } else {
            baseLocal.wearable.copy(
                googleHealthAuth = null,
                googleHealthSummary = bestHcSummary,
                uploadedSessionIds = cloudPayload.wearablePrefs.uploadedSessionIds + baseLocal.wearable.uploadedSessionIds,
            )
        }

        val mergedVo2History = com.tsuro.weights.domain.ProgressAnalytics.mergeMetricHistory(
            existing = secondaryAth.vo2History,
            incoming = primaryAth.vo2History,
            maxEntries = 36,
        )
        val mergedRhrHistory = com.tsuro.weights.domain.ProgressAnalytics.mergeMetricHistory(
            existing = secondaryAth.rhrHistory,
            incoming = primaryAth.rhrHistory,
            maxEntries = 36,
        )
        val mergedZone2Logs = (primaryAth.zone2Logs + secondaryAth.zone2Logs)
            .filter { it.date > 0L && (it.id.isBlank() || it.id !in tombstoneSet) }
            .sortedByDescending { it.date }
            .fold(mutableListOf<com.tsuro.weights.model.CardioSessionLog>()) { acc, log ->
                val dup = acc.any { ex ->
                    (log.id.isNotBlank() && ex.id == log.id) ||
                        kotlin.math.abs(ex.date - log.date) < 15 * 60_000L
                }
                if (!dup) acc += log
                acc
            }
            .take(120)

        val fresherRecoverySource = if ((secondaryAth.lastRecoveryAt ?: 0L) > (primaryAth.lastRecoveryAt ?: 0L)) {
            primaryAth.copy(
                todayRhr = secondaryAth.todayRhr,
                baselineRhr = secondaryAth.baselineRhr,
                todayHrv = secondaryAth.todayHrv ?: primaryAth.todayHrv,
                baselineHrv = secondaryAth.baselineHrv,
                baselineHrvSd = secondaryAth.baselineHrvSd,
                sleepHours = secondaryAth.sleepHours,
                sleepAvg7d = secondaryAth.sleepAvg7d,
                sleepEfficiency = secondaryAth.sleepEfficiency,
                vo2Max = secondaryAth.vo2Max ?: primaryAth.vo2Max,
                climbingMin72h = secondaryAth.climbingMin72h,
                cardioMin72h = secondaryAth.cardioMin72h,
                lastRecoveryAt = secondaryAth.lastRecoveryAt,
            )
        } else {
            primaryAth
        }

        val recoveryAth = if (bestHcSummary != null && bestHcSummary.syncedAt > (fresherRecoverySource.lastRecoveryAt ?: 0L)) {
            fresherRecoverySource.copy(
                todayRhr = bestHcSummary.todayRhr ?: fresherRecoverySource.todayRhr,
                baselineRhr = bestHcSummary.baselineRhr ?: fresherRecoverySource.baselineRhr,
                todayHrv = bestHcSummary.todayHrv ?: fresherRecoverySource.todayHrv,
                baselineHrv = bestHcSummary.baselineHrv ?: fresherRecoverySource.baselineHrv,
                baselineHrvSd = bestHcSummary.baselineHrvSd ?: fresherRecoverySource.baselineHrvSd,
                sleepHours = bestHcSummary.sleepHours ?: fresherRecoverySource.sleepHours,
                sleepAvg7d = bestHcSummary.sleepAvg7d ?: fresherRecoverySource.sleepAvg7d,
                sleepEfficiency = bestHcSummary.sleepEfficiency ?: fresherRecoverySource.sleepEfficiency,
                vo2Max = bestHcSummary.vo2Max ?: fresherRecoverySource.vo2Max,
                climbingMin72h = bestHcSummary.climbingMin72h,
                cardioMin72h = bestHcSummary.cardioMin72h,
                lastRecoveryAt = bestHcSummary.syncedAt,
            )
        } else {
            fresherRecoverySource
        }

        val cloudMesoAhead = cldAth.mesocycle.totalCompleted > locAth.mesocycle.totalCompleted
        val mesoWinner = if (cloudMesoAhead) cldAth.mesocycle else locAth.mesocycle

        val mergedState = baseLocal.copy(
            updatedAt = max(max(baseLocal.updatedAt, cloudPayload.updatedAt), System.currentTimeMillis()),
            settings = if (cloudNewer) cloudPayload.settings else baseLocal.settings,
            wearable = mergedWearable,
            athlete = recoveryAth.copy(
                onboarded = locAth.onboarded || cldAth.onboarded,
                mesocycle = mesoWinner,
                lastWorkoutAt = max(locAth.lastWorkoutAt ?: 0L, cldAth.lastWorkoutAt ?: 0L).takeIf { it > 0L },
                recentClimbingAt = max(locAth.recentClimbingAt ?: 0L, cldAth.recentClimbingAt ?: 0L).takeIf { it > 0L },
                fingerTraining = mergedFingerTraining,
                lifts = mergedLifts,
                vo2History = mergedVo2History,
                rhrHistory = mergedRhrHistory,
                zone2Logs = mergedZone2Logs,
                jointFlags = mergedJointFlags,
                formNotes = secondaryAth.formNotes + primaryAth.formNotes,
            ),
            floorOverrides = if (cloudNewer) baseLocal.floorOverrides + cloudPayload.floorOverrides else cloudPayload.floorOverrides + baseLocal.floorOverrides,
            friends = mergedFriends,
            deletedHistoryIds = tombstones,
            deletedFriendSecrets = friendTombstones,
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
