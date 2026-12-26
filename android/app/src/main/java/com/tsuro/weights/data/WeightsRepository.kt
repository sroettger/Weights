package com.tsuro.weights.data

import android.content.Context
import android.provider.Settings
import androidx.room.withTransaction
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tsuro.weights.data.local.CoachStateEntity
import com.tsuro.weights.data.local.SyncOutboxEntity
import com.tsuro.weights.data.local.WeightsDatabase
import com.tsuro.weights.data.local.WorkoutLogEntity
import com.tsuro.weights.domain.HangboardEngine
import com.tsuro.weights.domain.PlannerEngine
import com.tsuro.weights.domain.ScienceEngine
import com.tsuro.weights.model.OAuthTokenState
import com.tsuro.weights.model.PartnerSyncMeta
import com.tsuro.weights.model.WeightsJson
import com.tsuro.weights.model.WeightsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.util.UUID
import java.util.concurrent.TimeUnit

class WeightsRepository(
    private val context: Context,
    private val db: WeightsDatabase = WeightsDatabase.getInstance(context),
    val cloudClient: GoogleCloudSyncClient = GoogleCloudSyncClient(),
) {
    companion object {
        @Volatile
        private var INSTANCE: WeightsRepository? = null

        fun getInstance(context: Context): WeightsRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: WeightsRepository(context.applicationContext).also { INSTANCE = it }
            }
        }

        fun isTokenExpired(token: OAuthTokenState?, skewMs: Long = 60_000L): Boolean {
            if (token == null || token.accessToken.isBlank()) return true
            if (token.expiresAt <= 0L) return false
            return System.currentTimeMillis() + skewMs >= token.expiresAt
        }
    }

    private val dao = db.dao()
    private val writeMutex = Mutex()
    private val cloudSyncMutex = Mutex()
    private val authPrefs = context.getSharedPreferences("weights_oauth_tokens", Context.MODE_PRIVATE)

    fun isFirebaseTestLab(): Boolean {
        return runCatching {
            Settings.System.getString(context.contentResolver, "firebase.test.lab") == "true"
        }.getOrDefault(false)
    }

    fun savePendingOAuthState(stateNonce: String) {
        authPrefs.edit()
            .putString("pending_oauth_state", stateNonce)
            .putLong("pending_oauth_state_at", System.currentTimeMillis())
            .apply()
    }

    fun consumeAndValidateOAuthState(returnedState: String): Boolean {
        val expected = authPrefs.getString("pending_oauth_state", null).orEmpty()
        val createdAt = authPrefs.getLong("pending_oauth_state_at", 0L)
        authPrefs.edit().remove("pending_oauth_state").remove("pending_oauth_state_at").apply()
        if (expected.isBlank() || returnedState.isBlank()) return false
        if (System.currentTimeMillis() - createdAt > 15 * 60_000L) return false
        return java.security.MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            returnedState.toByteArray(Charsets.UTF_8),
        )
    }

    private fun readCloudAuthToken(): OAuthTokenState? {
        val raw = authPrefs.getString("cloud_token_json", null) ?: return null
        return runCatching { WeightsJson.decodeFromString<OAuthTokenState>(raw) }.getOrNull()
    }

    fun saveCloudOAuthToken(token: OAuthTokenState?) {
        if (token == null) {
            authPrefs.edit().remove("cloud_token_json").remove("health_token_json").apply()
        } else {
            authPrefs.edit().putString("cloud_token_json", WeightsJson.encodeToString(token)).apply()
        }
    }

    suspend fun loadInitialState(): WeightsState = withContext(Dispatchers.IO) {
        val row = dao.getCoachState()
        val now = System.currentTimeMillis()
        val decodedCorrupt = row != null && runCatching {
            WeightsJson.decodeFromString<WeightsState>(row.stateJson)
        }.isFailure
        val loaded = if (row != null && !decodedCorrupt) {
            runCatching { WeightsJson.decodeFromString<WeightsState>(row.stateJson) }
                .getOrNull()
                ?.copy(localMutationSeq = row.localMutationSeq)
        } else {
            null
        }

        val base = loaded ?: createDefaultWeightsState(now)
        val hydrated = ScienceEngine.resnapStateToCatalog(
            base.copy(
                cloudSync = base.cloudSync.copy(auth = readCloudAuthToken()),
                wearable = base.wearable.copy(googleHealthAuth = null),
            ),
        )

        val sessionStale = hydrated.activeSession == null ||
            hydrated.activeSession.steps.isEmpty() ||
            (hydrated.activeSession.phase == "briefing" &&
                hydrated.activeSession.startedAt == null &&
                now - hydrated.activeSession.createdAt > 3 * 3_600_000L)

        val ready = if (sessionStale) {
            hydrated.copy(activeSession = PlannerEngine.createDynamicSession(hydrated, nowMs = now))
        } else {
            hydrated
        }

        // Never overwrite an unreadable existing Room row with a blank default state.
        if (!decodedCorrupt && (row == null || ready.activeSession != base.activeSession || ready.athlete.lifts != base.athlete.lifts)) {
            persistState(ready, touchUpdatedAt = false, enqueueCloudSync = false)
        } else {
            ready
        }
    }

    fun createDefaultWeightsState(nowMs: Long = System.currentTimeMillis()): WeightsState {
        val seedLifts = ScienceEngine.buildSeedLifts(nowMs)
        val initial = WeightsState(
            updatedAt = nowMs,
            localMutationSeq = 1L,
            partnerSync = PartnerSyncMeta(
                deviceId = "p_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                myInviteSecret = UUID.randomUUID().toString().replace("-", ""),
            ),
            athlete = com.tsuro.weights.model.AthleteProfile(
                onboarded = false,
                lifts = seedLifts,
                fingerTraining = HangboardEngine.normalizeFingerTraining(
                    com.tsuro.weights.model.FingerTrainingState(),
                    70.0,
                ),
            ),
        )
        return initial.copy(activeSession = PlannerEngine.createDynamicSession(initial, nowMs = nowMs))
    }

    suspend fun persistState(
        next: WeightsState,
        touchUpdatedAt: Boolean = true,
        enqueueCloudSync: Boolean = true,
    ): WeightsState = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val shouldEnqueue = enqueueCloudSync && !isTokenExpired(next.cloudSync.auth) && !isFirebaseTestLab()
            val stamped = db.withTransaction {
                val diskSeq = dao.getCoachState()?.localMutationSeq ?: 0L
                val seq = if (next.localMutationSeq > diskSeq) next.localMutationSeq else diskSeq + 1L
                val s = next.copy(
                    updatedAt = if (touchUpdatedAt) now else next.updatedAt,
                    localMutationSeq = seq,
                )
                // Never embed raw OAuth access tokens inside Room SQLite JSON
                val sanitizedForDisk = s.copy(
                    cloudSync = s.cloudSync.copy(auth = null),
                    wearable = s.wearable.copy(googleHealthAuth = null),
                )
                dao.saveCoachState(
                    CoachStateEntity(
                        id = 1,
                        stateJson = WeightsJson.encodeToString(sanitizedForDisk),
                        updatedAt = s.updatedAt,
                        localMutationSeq = seq,
                    ),
                )
                val logRows = s.history.take(250).map { h ->
                    WorkoutLogEntity(
                        id = h.id.ifBlank { "hist_${h.date}" },
                        date = h.date,
                        splitName = h.splitName,
                        totalSets = h.totalSets,
                        durationMin = h.durationMin,
                        payloadJson = WeightsJson.encodeToString(h),
                    )
                }
                dao.clearLogs()
                if (logRows.isNotEmpty()) {
                    dao.upsertWorkoutLogs(logRows)
                }
                if (shouldEnqueue) {
                    dao.deleteOutboxByKey("drive_state", "latest")
                    dao.enqueueOutbox(SyncOutboxEntity(kind = "drive_state", refId = "latest", createdAt = now))
                }
                s
            }
            if (shouldEnqueue) {
                scheduleBackgroundCloudSync()
            }
            stamped
        }
    }

    /**
     * Atomically applies cloud sync results onto Room without clobbering any foreground workout edits
     * that occurred while the Drive upload was in flight.
     */
    private suspend fun persistCloudSyncResult(
        merged: WeightsState,
        nextCloudSync: com.tsuro.weights.model.CloudSyncState,
        seqAtMergeBase: Long,
        syncStartedAt: Long,
    ): WeightsState = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            db.withTransaction {
                val row = dao.getCoachState()
                val currentDisk = row?.let {
                    runCatching { WeightsJson.decodeFromString<WeightsState>(it.stateJson) }
                        .getOrNull()
                        ?.let { parsed ->
                            parsed.copy(
                                localMutationSeq = it.localMutationSeq,
                                cloudSync = parsed.cloudSync.copy(auth = readCloudAuthToken()),
                            )
                        }
                }
                val diskAdvancedDuringUpload = currentDisk != null && currentDisk.localMutationSeq > seqAtMergeBase
                val target = if (diskAdvancedDuringUpload) {
                    currentDisk!!.copy(cloudSync = nextCloudSync)
                } else {
                    merged.copy(cloudSync = nextCloudSync)
                }
                val seq = maxOf(target.localMutationSeq, row?.localMutationSeq ?: 0L) + 1L
                val stamped = target.copy(localMutationSeq = seq)
                val sanitizedForDisk = stamped.copy(
                    cloudSync = stamped.cloudSync.copy(auth = null),
                    wearable = stamped.wearable.copy(googleHealthAuth = null),
                )
                dao.saveCoachState(
                    CoachStateEntity(
                        id = 1,
                        stateJson = WeightsJson.encodeToString(sanitizedForDisk),
                        updatedAt = stamped.updatedAt,
                        localMutationSeq = seq,
                    ),
                )
                val logRows = stamped.history.take(250).map { h ->
                    WorkoutLogEntity(
                        id = h.id.ifBlank { "hist_${h.date}" },
                        date = h.date,
                        splitName = h.splitName,
                        totalSets = h.totalSets,
                        durationMin = h.durationMin,
                        payloadJson = WeightsJson.encodeToString(h),
                    )
                }
                dao.clearLogs()
                if (logRows.isNotEmpty()) {
                    dao.upsertWorkoutLogs(logRows)
                }
                dao.deleteOutboxUpTo(syncStartedAt)
                stamped
            }
        }
    }

    suspend fun syncWithGoogleDriveNow(currentState: WeightsState): Result<WeightsState> = cloudSyncMutex.withLock {
        if (isFirebaseTestLab()) return@withLock Result.failure(IllegalStateException("Cloud sync disabled in Firebase Test Lab"))
        val authToken = currentState.cloudSync.auth?.takeIf { it.accessToken.isNotBlank() }
            ?: readCloudAuthToken()?.takeIf { it.accessToken.isNotBlank() }
            ?: return@withLock Result.failure(IllegalStateException("Sign in with Google first"))
        if (isTokenExpired(authToken)) {
            return@withLock Result.failure(IllegalStateException("Google sign-in expired — tap Sign In to reconnect"))
        }
        val token = authToken.accessToken

        val syncStartedAt = System.currentTimeMillis()
        val seqBeforeSync = currentState.localMutationSeq
        val profile = cloudClient.fetchUserProfile(token)
        val pulled = cloudClient.pullCloudState(token, currentState.cloudSync.driveFileId)
        if (pulled.isFailure) {
            return@withLock Result.failure(pulled.exceptionOrNull() ?: IllegalStateException("Drive pull failed"))
        }
        val (fileId, cloudPayload) = pulled.getOrThrow()

        // Guard against clobbering concurrent local user edits while network pull was in flight
        val latestOnDisk = loadInitialState()
        val baseForMerge = if (latestOnDisk.localMutationSeq > seqBeforeSync) latestOnDisk else currentState
        val seqAtMergeBase = maxOf(latestOnDisk.localMutationSeq, baseForMerge.localMutationSeq)

        val merged = cloudClient.mergeCloudAndLocalState(
            localState = baseForMerge,
            cloudPayload = cloudPayload,
            userProfile = profile,
            authToken = authToken,
            driveFileId = fileId,
        )

        val now = System.currentTimeMillis()
        val pushRes = cloudClient.pushCloudState(token, merged, fileId)
        if (pushRes.isFailure) {
            return@withLock Result.failure(pushRes.exceptionOrNull() ?: IllegalStateException("Drive upload failed"))
        }
        val pushedId = pushRes.getOrThrow()
        var nextCloudSync = merged.cloudSync.copy(
            driveFileId = pushedId,
            lastSyncedAt = now,
            lastError = "",
        )

        if (GoogleCloudSyncClient.hasDriveFileScope(authToken)) {
            val mirrorRes = cloudClient.pushDriveLiveMirror(
                accessToken = token,
                state = merged,
                knownFolderId = nextCloudSync.mirrorFolderId,
                knownFileId = nextCloudSync.mirrorFileId,
            )
            nextCloudSync = mirrorRes.fold(
                onSuccess = { (folderId, mirrorId) ->
                    nextCloudSync.copy(
                        mirrorFolderId = folderId,
                        mirrorFileId = mirrorId,
                        mirrorLastSyncedAt = now,
                        mirrorLastError = "",
                    )
                },
                onFailure = { err ->
                    nextCloudSync.copy(mirrorLastError = err.message.orEmpty().take(120))
                },
            )
        }

        val persisted = persistCloudSyncResult(merged, nextCloudSync, seqAtMergeBase, syncStartedAt)
        Result.success(persisted)
    }

    suspend fun wipeAllLocalAndAccountData(): WeightsState = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching { WorkManager.getInstance(context).cancelUniqueWork("weights_drive_sync") }
            saveCloudOAuthToken(null)
            authPrefs.edit().clear().apply()
            context.getSharedPreferences("weights_ble_devices", Context.MODE_PRIVATE).edit().clear().apply()
            context.getSharedPreferences("weights_ai", Context.MODE_PRIVATE).edit().clear().apply()
            db.withTransaction {
                dao.clearState()
                dao.clearLogs()
                dao.clearOutbox()
                val fresh = createDefaultWeightsState()
                dao.saveCoachState(
                    CoachStateEntity(
                        id = 1,
                        stateJson = WeightsJson.encodeToString(fresh),
                        updatedAt = fresh.updatedAt,
                        localMutationSeq = fresh.localMutationSeq,
                    ),
                )
                fresh
            }
        }
    }

    private fun scheduleBackgroundCloudSync() {
        val req = OneTimeWorkRequestBuilder<CloudSyncWorker>()
            .setInitialDelay(2, TimeUnit.SECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        runCatching {
            WorkManager.getInstance(context)
                .enqueueUniqueWork("weights_drive_sync", ExistingWorkPolicy.KEEP, req)
        }
    }
}

class CloudSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val repo = WeightsRepository.getInstance(applicationContext)
        val db = WeightsDatabase.getInstance(applicationContext)
        val pending = db.dao().peekOutbox()
        if (pending.isEmpty()) return Result.success()

        val state = repo.loadInitialState()
        val auth = state.cloudSync.auth
        if (WeightsRepository.isTokenExpired(auth)) {
            return Result.failure()
        }

        val syncRes = repo.syncWithGoogleDriveNow(state)
        return if (syncRes.isSuccess) {
            Result.success()
        } else {
            val msg = syncRes.exceptionOrNull()?.message.orEmpty()
            if (msg.contains("401") || msg.contains("expired", ignoreCase = true)) {
                Result.failure()
            } else {
                Result.retry()
            }
        }
    }
}
