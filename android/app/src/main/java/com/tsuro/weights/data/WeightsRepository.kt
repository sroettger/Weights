package com.tsuro.weights.data

import android.content.Context
import android.provider.Settings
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
    private val dao = db.dao()
    private val writeMutex = Mutex()
    private val authPrefs = context.getSharedPreferences("weights_oauth_tokens", Context.MODE_PRIVATE)

    fun isFirebaseTestLab(): Boolean {
        return runCatching {
            Settings.System.getString(context.contentResolver, "firebase.test.lab") == "true"
        }.getOrDefault(false)
    }

    private fun readCloudAuthToken(): OAuthTokenState? {
        val raw = authPrefs.getString("cloud_token_json", null) ?: return null
        return runCatching { WeightsJson.decodeFromString<OAuthTokenState>(raw) }.getOrNull()
    }

    private fun readHealthAuthToken(): OAuthTokenState? {
        val raw = authPrefs.getString("health_token_json", null) ?: return null
        return runCatching { WeightsJson.decodeFromString<OAuthTokenState>(raw) }.getOrNull()
    }

    fun saveOAuthToken(purpose: String, token: OAuthTokenState?) {
        val key = if (purpose == "health") "health_token_json" else "cloud_token_json"
        if (token == null) {
            authPrefs.edit().remove(key).apply()
        } else {
            authPrefs.edit().putString(key, WeightsJson.encodeToString(token)).apply()
        }
    }

    suspend fun loadInitialState(): WeightsState = withContext(Dispatchers.IO) {
        val row = dao.getCoachState()
        val now = System.currentTimeMillis()
        val loaded = if (row != null) {
            runCatching { WeightsJson.decodeFromString<WeightsState>(row.stateJson) }
                .getOrNull()
                ?.copy(localMutationSeq = row.localMutationSeq)
        } else {
            null
        }

        val base = loaded ?: createDefaultWeightsState(now)
        val hydrated = base.copy(
            cloudSync = base.cloudSync.copy(auth = readCloudAuthToken()),
            wearable = base.wearable.copy(googleHealthAuth = readHealthAuthToken()),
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

        if (row == null) {
            persistState(ready, enqueueCloudSync = false)
        }
        ready
    }

    fun createDefaultWeightsState(nowMs: Long = System.currentTimeMillis()): WeightsState {
        val seedLifts = ScienceEngine.buildSeedLifts(nowMs)
        val initial = WeightsState(
            updatedAt = nowMs,
            localMutationSeq = 1L,
            partnerSync = PartnerSyncMeta(
                deviceId = "p_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                myInviteSecret = UUID.randomUUID().toString().replace("-", "").take(14),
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
            val seq = next.localMutationSeq + 1L
            val stamped = next.copy(
                updatedAt = if (touchUpdatedAt) now else next.updatedAt,
                localMutationSeq = seq,
            )
            // Never embed raw OAuth access tokens inside Room SQLite JSON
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
            val logRows = stamped.history.take(80).map { h ->
                WorkoutLogEntity(
                    id = h.id.ifBlank { "hist_${h.date}" },
                    date = h.date,
                    splitName = h.splitName,
                    totalSets = h.totalSets,
                    durationMin = h.durationMin,
                    payloadJson = WeightsJson.encodeToString(h),
                )
            }
            if (logRows.isNotEmpty()) {
                dao.upsertWorkoutLogs(logRows)
            }
            if (enqueueCloudSync && stamped.cloudSync.auth?.accessToken?.isNotBlank() == true && !isFirebaseTestLab()) {
                dao.enqueueOutbox(SyncOutboxEntity(kind = "drive_state", refId = "latest", createdAt = now))
                scheduleBackgroundCloudSync()
            }
            stamped
        }
    }

    suspend fun syncWithGoogleDriveNow(currentState: WeightsState): Result<WeightsState> {
        if (isFirebaseTestLab()) return Result.failure(IllegalStateException("Cloud sync disabled in Firebase Test Lab"))
        val token = currentState.cloudSync.auth?.accessToken?.takeIf { it.isNotBlank() }
            ?: readCloudAuthToken()?.accessToken?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("Sign in with Google first"))

        val seqBeforeSync = currentState.localMutationSeq
        val profile = cloudClient.fetchUserProfile(token)
        val pulled = cloudClient.pullCloudState(token, currentState.cloudSync.driveFileId)
        if (pulled.isFailure) {
            return Result.failure(pulled.exceptionOrNull() ?: IllegalStateException("Drive pull failed"))
        }
        val (fileId, cloudPayload) = pulled.getOrThrow()

        // Guard against clobbering concurrent local user edits while network pull was in flight
        val latestOnDisk = loadInitialState()
        val baseForMerge = if (latestOnDisk.localMutationSeq > seqBeforeSync) latestOnDisk else currentState

        val merged = cloudClient.mergeCloudAndLocalState(
            localState = baseForMerge,
            cloudPayload = cloudPayload,
            userProfile = profile,
            authToken = readCloudAuthToken(),
            driveFileId = fileId,
        )

        val pushedId = cloudClient.pushCloudState(token, merged, fileId).getOrDefault(fileId)
        val finalized = merged.copy(
            cloudSync = merged.cloudSync.copy(
                driveFileId = pushedId,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = "",
            ),
        )
        return Result.success(persistState(finalized, touchUpdatedAt = false, enqueueCloudSync = false))
    }

    suspend fun wipeAllLocalAndAccountData(): WeightsState = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            saveOAuthToken("cloud", null)
            saveOAuthToken("health", null)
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
                .enqueueUniqueWork("weights_drive_sync", ExistingWorkPolicy.REPLACE, req)
        }
    }
}

class CloudSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val repo = WeightsRepository(applicationContext)
        val db = WeightsDatabase.getInstance(applicationContext)
        val pending = db.dao().peekOutbox()
        if (pending.isEmpty()) return Result.success()

        val state = repo.loadInitialState()
        val token = state.cloudSync.auth?.accessToken
        if (token.isNullOrBlank()) return Result.success()

        val pushResult = repo.cloudClient.pushCloudState(token, state, state.cloudSync.driveFileId)
        return if (pushResult.isSuccess) {
            pending.forEach { db.dao().removeOutbox(it.seqId) }
            Result.success()
        } else {
            Result.retry()
        }
    }
}
