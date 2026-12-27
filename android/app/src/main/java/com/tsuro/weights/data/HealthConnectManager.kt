package com.tsuro.weights.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import com.tsuro.weights.model.HealthSummary
import com.tsuro.weights.model.MetricTrendPoint
import com.tsuro.weights.model.TimedHrSample
import com.tsuro.weights.model.WorkoutHistoryEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.reflect.KClass

data class HealthConnectUiState(
    val sdkStatus: Int = HealthConnectClient.SDK_UNAVAILABLE,
    val grantedPermissions: Set<String> = emptySet(),
    val lastError: String = "",
) {
    val isAvailable: Boolean
        get() = sdkStatus == HealthConnectClient.SDK_AVAILABLE

    val needsInstallOrUpdate: Boolean
        get() = sdkStatus == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED

    val hasAnyReadPermission: Boolean
        get() = grantedPermissions.any { HealthConnectManager.READ_PERMISSIONS.contains(it) }

    val hasWriteExercisePermission: Boolean
        get() = grantedPermissions.contains(HealthConnectManager.PERM_WRITE_EXERCISE)

    val allPermissionsGranted: Boolean
        get() = grantedPermissions.containsAll(HealthConnectManager.ALL_PERMISSIONS)
}

class HealthConnectManager(private val context: Context) {
    companion object {
        const val PROVIDER_PACKAGE = "com.google.android.apps.healthdata"

        val PERM_READ_HR: String = HealthPermission.getReadPermission(HeartRateRecord::class)
        val PERM_READ_RHR: String = HealthPermission.getReadPermission(RestingHeartRateRecord::class)
        val PERM_READ_HRV: String = HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)
        val PERM_READ_SLEEP: String = HealthPermission.getReadPermission(SleepSessionRecord::class)
        val PERM_READ_EXERCISE: String = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
        val PERM_READ_STEPS: String = HealthPermission.getReadPermission(StepsRecord::class)
        val PERM_READ_VO2_MAX: String = HealthPermission.getReadPermission(Vo2MaxRecord::class)

        val PERM_WRITE_EXERCISE: String = HealthPermission.getWritePermission(ExerciseSessionRecord::class)
        val PERM_WRITE_HR: String = HealthPermission.getWritePermission(HeartRateRecord::class)
        val PERM_WRITE_KCAL: String = HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class)

        val READ_PERMISSIONS: Set<String> = setOf(
            PERM_READ_HR,
            PERM_READ_RHR,
            PERM_READ_HRV,
            PERM_READ_SLEEP,
            PERM_READ_EXERCISE,
            PERM_READ_STEPS,
            PERM_READ_VO2_MAX,
        )

        val WRITE_PERMISSIONS: Set<String> = setOf(
            PERM_WRITE_EXERCISE,
            PERM_WRITE_HR,
            PERM_WRITE_KCAL,
        )

        val ALL_PERMISSIONS: Set<String> = READ_PERMISSIONS + WRITE_PERMISSIONS

        private val CARDIO_EXERCISE_TYPES: Set<Int> = setOf(
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING,
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY,
            ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL,
            ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
            ExerciseSessionRecord.EXERCISE_TYPE_HIKING,
            ExerciseSessionRecord.EXERCISE_TYPE_ROWING,
            ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE,
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING,
            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL,
            ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING,
            ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE,
            ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER,
            ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
        )

        private val AWAKE_SLEEP_STAGES: Set<Int> = setOf(
            SleepSessionRecord.STAGE_TYPE_AWAKE,
            SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
            SleepSessionRecord.STAGE_TYPE_OUT_OF_BED,
        )

        fun isClimbingWorkout(exerciseType: Int, title: String?): Boolean {
            if (exerciseType == ExerciseSessionRecord.EXERCISE_TYPE_ROCK_CLIMBING) return true
            val t = title?.lowercase().orEmpty()
            return t.contains("boulder") || t.contains("climb") || t.contains("kletter")
        }

        fun mapWeightsWorkoutToExerciseType(entry: WorkoutHistoryEntry): Int {
            if (entry.isFingerSession) {
                // Keep Beastmaker hangs as strength training so they don't self-trigger outdoor/gym bouldering fatigue
                return ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
            }
            val lower = entry.splitName.lowercase()
            return when {
                lower.contains("vo₂") || lower.contains("vo2") || lower.contains("hiit") ->
                    ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING
                lower.contains("cardio") || lower.contains("recovery") ->
                    ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY
                else -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
            }
        }

        fun mapExerciseTypeToCardioModality(exerciseType: Int, title: String?): Pair<String, String> {
            val cleanTitle = title?.trim().orEmpty()
            return when (exerciseType) {
                ExerciseSessionRecord.EXERCISE_TYPE_RUNNING -> "outdoor_run" to (cleanTitle.ifBlank { "Outdoor Run" })
                ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> "treadmill" to (cleanTitle.ifBlank { "Treadmill Run" })
                ExerciseSessionRecord.EXERCISE_TYPE_BIKING -> "outdoor_bike" to (cleanTitle.ifBlank { "Outdoor Cycling" })
                ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "bike" to (cleanTitle.ifBlank { "Indoor Cycling" })
                ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "hike" to (cleanTitle.ifBlank { "Hike" })
                ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "outdoor_walk" to (cleanTitle.ifBlank { "Brisk Walk" })
                ExerciseSessionRecord.EXERCISE_TYPE_ROWING,
                ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> "rower" to (cleanTitle.ifBlank { "Rowing" })
                ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> "elliptical" to (cleanTitle.ifBlank { "Elliptical" })
                ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING,
                ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE -> "climbmill" to (cleanTitle.ifBlank { "Stair Climber" })
                ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> "other" to (cleanTitle.ifBlank { "HIIT / Intervals" })
                else -> "other" to (cleanTitle.ifBlank { "Cardio Session" })
            }
        }

        fun mapModalityToExerciseType(modality: String): Int = when (modality) {
            "outdoor_run" -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
            "treadmill" -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL
            "outdoor_bike" -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
            "bike" -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY
            "outdoor_walk" -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
            "hike" -> ExerciseSessionRecord.EXERCISE_TYPE_HIKING
            "rower" -> ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE
            "elliptical" -> ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL
            "climbmill" -> ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE
            else -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL
        }

        /**
         * Computes HR-verified Zone 2 minutes (60–70% HRR with -3/+4 bpm wrist-HR tolerance)
         * and VO2max minutes (>=85% HRR) from timestamped HeartRateRecord samples.
         */
        fun computeHrZoneMinutes(
            samples: List<Pair<Long, Int>>,
            durationMin: Int,
            restingHr: Int,
            maxHr: Int,
            isHiit: Boolean = false,
            isWalk: Boolean = false,
        ): Triple<Int, Int, Pair<Int?, Int?>> {
            val rhr = restingHr.coerceIn(38, 105)
            val mhr = max(rhr + 45, maxHr)
            val hrr = (mhr - rhr).toDouble()
            val z2Low = (rhr + 0.60 * hrr).roundToInt() - 3
            val z2High = (rhr + 0.70 * hrr).roundToInt() + 4
            val vo2Low = (rhr + 0.85 * hrr).roundToInt()

            val clean = samples.filter { it.second in 40..225 }.sortedBy { it.first }
            if (clean.size < 3) {
                val estZ2 = when {
                    isHiit -> 0
                    isWalk -> (durationMin * 0.50).roundToInt()
                    else -> (durationMin * 0.75).roundToInt()
                }
                return Triple(estZ2.coerceIn(0, durationMin), if (isHiit) (durationMin * 0.45).roundToInt() else 0, null to null)
            }

            var z2Sec = 0L
            var vo2Sec = 0L
            for (i in clean.indices) {
                val (ts, bpm) = clean[i]
                val dtSec = if (i == 0) {
                    ((clean[1].first - ts) / 1000L).coerceIn(1L, 60L)
                } else {
                    ((ts - clean[i - 1].first) / 1000L).coerceIn(1L, 60L)
                }
                if (bpm in z2Low..z2High) z2Sec += dtSec
                if (bpm >= vo2Low) vo2Sec += dtSec
            }
            val avgBpm = clean.map { it.second }.average().roundToInt()
            val peakBpm = clean.maxOf { it.second }
            val z2Min = (z2Sec / 60.0).roundToInt().coerceIn(0, durationMin)
            val vo2Min = (vo2Sec / 60.0).roundToInt().coerceIn(0, durationMin)
            return Triple(z2Min, vo2Min, avgBpm to peakBpm)
        }

        fun computeMedianAndSd(values: List<Double>): Pair<Double?, Double?> {
            if (values.isEmpty()) return null to null
            val sorted = values.sorted()
            val mid = sorted.size / 2
            val median = if (sorted.size % 2 == 1) {
                sorted[mid]
            } else {
                (sorted[mid - 1] + sorted[mid]) / 2.0
            }
            val sd = if (values.size >= 4) {
                val mean = values.average()
                val variance = values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)
                sqrt(variance)
            } else {
                null
            }
            return (round(median * 10.0) / 10.0) to sd?.let { round(it * 10.0) / 10.0 }
        }

        /**
         * Merges overlapping `[startMs, endMs]` intervals and returns the deduplicated total duration in ms.
         * Prevents multi-app double-counting when e.g. Garmin + Fitbit + Strava write overlapping sessions.
         */
        fun mergeIntervalsDurationMs(intervals: List<Pair<Long, Long>>): Long {
            val valid = intervals.filter { it.second > it.first }.sortedBy { it.first }
            if (valid.isEmpty()) return 0L
            var totalMs = 0L
            var curStart = valid[0].first
            var curEnd = valid[0].second
            for (i in 1 until valid.size) {
                val (s, e) = valid[i]
                if (s <= curEnd) {
                    if (e > curEnd) curEnd = e
                } else {
                    totalMs += (curEnd - curStart)
                    curStart = s
                    curEnd = e
                }
            }
            totalMs += (curEnd - curStart)
            return totalMs
        }

        /**
         * Estimates daily resting HR from continuous HeartRateRecord samples (e.g. Garmin Connect,
         * which syncs HeartRateRecord to Health Connect without RestingHeartRateRecord) using the
         * 5th-percentile calm/overnight BPM when at least 8 calm samples exist for a day.
         */
        fun computeCalmDailyRhr(bpms: List<Int>): Int? {
            val calm = bpms.filter { it in 36..95 }.sorted()
            if (calm.size < 8) return null
            val idx = ((calm.size - 1) * 0.05).roundToInt().coerceIn(0, calm.lastIndex)
            return calm[idx]
        }
    }

    fun getSdkStatus(): Int = runCatching {
        HealthConnectClient.getSdkStatus(context, PROVIDER_PACKAGE)
    }.getOrDefault(HealthConnectClient.SDK_UNAVAILABLE)

    private fun clientOrNull(): HealthConnectClient? {
        if (getSdkStatus() != HealthConnectClient.SDK_AVAILABLE) return null
        return runCatching { HealthConnectClient.getOrCreate(context) }.getOrNull()
    }

    suspend fun getUiState(): HealthConnectUiState = withContext(Dispatchers.IO) {
        val status = getSdkStatus()
        if (status != HealthConnectClient.SDK_AVAILABLE) {
            return@withContext HealthConnectUiState(sdkStatus = status)
        }
        val client = clientOrNull() ?: return@withContext HealthConnectUiState(sdkStatus = status)
        val granted = runCatching { client.permissionController.getGrantedPermissions() }
            .getOrDefault(emptySet())
        HealthConnectUiState(sdkStatus = status, grantedPermissions = granted)
    }

    fun buildOpenOrInstallIntent(): Intent {
        val status = getSdkStatus()
        if (status == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED) {
            return Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("market://details?id=$PROVIDER_PACKAGE&url=healthconnect%3A%2F%2Fonboarding")
                setPackage("com.android.vending")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private suspend inline fun <R> safeRunCatching(block: () -> R): Result<R> = try {
        Result.success(block())
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }

    private suspend fun <T : Record> readAllRecords(
        client: HealthConnectClient,
        recordType: KClass<T>,
        timeRangeFilter: TimeRangeFilter,
        maxPages: Int = 25,
    ): List<T> {
        val all = mutableListOf<T>()
        var pageToken: String? = null
        var pages = 0
        do {
            val resp = client.readRecords(
                ReadRecordsRequest(
                    recordType = recordType,
                    timeRangeFilter = timeRangeFilter,
                    ascendingOrder = false,
                    pageToken = pageToken,
                ),
            )
            all += resp.records
            pageToken = resp.pageToken
            pages++
        } while (!pageToken.isNullOrEmpty() && pages < maxPages)
        return all
    }

    suspend fun readReadinessAndActivitySummary(
        nowMs: Long = System.currentTimeMillis(),
        restingHr: Int = 60,
        maxHr: Int = 185,
    ): Result<HealthSummary> = withContext(Dispatchers.IO) {
        safeRunCatching {
            val client = clientOrNull()
                ?: throw IllegalStateException("Health Connect is unavailable on this device")
            val granted = client.permissionController.getGrantedPermissions()
            if (granted.intersect(READ_PERMISSIONS).isEmpty()) {
                throw IllegalStateException("Grant Health Connect read permissions first")
            }

            val zone = ZoneId.systemDefault()
            val nowInstant = Instant.ofEpochMilli(nowMs)
            val start56d = nowInstant.minus(Duration.ofDays(56))
            val start28d = nowInstant.minus(Duration.ofDays(28))
            val start14d = nowInstant.minus(Duration.ofDays(14))
            val start72hMs = nowMs - 72L * 3_600_000L
            val startOfToday = nowInstant.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()

            // 1. Resting Heart Rate (28d baseline + latest within 48h, with Garmin HeartRateRecord fallback)
            var todayRhr: Int? = null
            var baselineRhr: Int? = null
            val rhrByDay = linkedMapOf<LocalDate, Pair<Instant, Int>>()
            if (granted.contains(PERM_READ_RHR)) {
                safeRunCatching {
                    val records = readAllRecords(
                        client = client,
                        recordType = RestingHeartRateRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start28d, nowInstant),
                    )
                    for (rec in records) {
                        val bpm = rec.beatsPerMinute.toInt()
                        if (bpm !in 32..120) continue
                        val day = rec.time.atZone(zone).toLocalDate()
                        val prev = rhrByDay[day]
                        if (prev == null || rec.time.isAfter(prev.first)) {
                            rhrByDay[day] = rec.time to bpm
                        }
                    }
                    if (rhrByDay.isNotEmpty()) {
                        val latestEntry = rhrByDay.values.maxByOrNull { it.first }
                        if (latestEntry != null && Duration.between(latestEntry.first, nowInstant).toHours() <= 48) {
                            todayRhr = latestEntry.second
                        }
                        val sortedRhrs = rhrByDay.values.map { it.second }.sorted()
                        baselineRhr = sortedRhrs[sortedRhrs.size / 2]
                    }
                }
            }
            // Fall back to continuous HeartRateRecord whenever today's RHR is missing (e.g. switched to Garmin
            // while historical Fitbit RHR records still exist, or watch only writes continuous HR).
            if (todayRhr == null && granted.contains(PERM_READ_HR)) {
                safeRunCatching {
                    val hrRecords = readAllRecords(
                        client = client,
                        recordType = HeartRateRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start14d, nowInstant),
                    )
                    val byDayBpms = linkedMapOf<LocalDate, Pair<Instant, MutableList<Int>>>()
                    for (rec in hrRecords) {
                        if (rec.metadata.dataOrigin.packageName == context.packageName) continue
                        for (sample in rec.samples) {
                            val bpm = sample.beatsPerMinute.toInt()
                            if (bpm !in 36..95) continue
                            val day = sample.time.atZone(zone).toLocalDate()
                            val entry = byDayBpms.getOrPut(day) { sample.time to mutableListOf() }
                            entry.second.add(bpm)
                            if (sample.time.isAfter(entry.first)) {
                                byDayBpms[day] = sample.time to entry.second
                            }
                        }
                    }
                    for ((day, pair) in byDayBpms.entries.sortedBy { it.key }) {
                        if (rhrByDay.containsKey(day)) continue
                        computeCalmDailyRhr(pair.second)?.let { est ->
                            rhrByDay[day] = pair.first to est
                        }
                    }
                    if (rhrByDay.isNotEmpty()) {
                        val latest = rhrByDay.values.maxByOrNull { it.first }
                        if (latest != null && Duration.between(latest.first, nowInstant).toHours() <= 48) {
                            todayRhr = latest.second
                        }
                        val sortedRhrs = rhrByDay.values.map { it.second }.sorted()
                        baselineRhr = sortedRhrs[sortedRhrs.size / 2]
                    }
                }
            }
            val rhrHistory = rhrByDay.entries
                .sortedBy { it.key }
                .map { (_, pair) ->
                    MetricTrendPoint(date = pair.first.toEpochMilli(), value = pair.second.toDouble(), source = "hc")
                }

            // 2. Heart Rate Variability RMSSD (28d daily averages -> median + SD + latest)
            var todayHrv: Double? = null
            var baselineHrv: Double? = null
            var baselineHrvSd: Double? = null
            if (granted.contains(PERM_READ_HRV)) {
                safeRunCatching {
                    val records = readAllRecords(
                        client = client,
                        recordType = HeartRateVariabilityRmssdRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start28d, nowInstant),
                    )
                    val byDaySamples = linkedMapOf<LocalDate, MutableList<Pair<Instant, Double>>>()
                    for (rec in records) {
                        val ms = rec.heartRateVariabilityMillis
                        if (ms !in 8.0..260.0) continue
                        val day = rec.time.atZone(zone).toLocalDate()
                        byDaySamples.getOrPut(day) { mutableListOf() }.add(rec.time to ms)
                    }
                    if (byDaySamples.isNotEmpty()) {
                        val dailyMeans = byDaySamples.entries
                            .sortedBy { it.key }
                            .map { (day, list) ->
                                val latestTs = list.maxOf { it.first }
                                val meanMs = round(list.map { it.second }.average() * 10.0) / 10.0
                                Triple(day, latestTs, meanMs)
                            }
                        val newest = dailyMeans.last()
                        if (Duration.between(newest.second, nowInstant).toHours() <= 48) {
                            todayHrv = newest.third
                        }
                        val (med, sd) = computeMedianAndSd(dailyMeans.map { it.third })
                        baselineHrv = med
                        baselineHrvSd = sd
                    }
                }
            }

            // 3. Sleep Sessions (last night duration, 7d rolling average & sleep efficiency, interval-deduplicated)
            var sleepHours: Double? = null
            var sleepAvg7d: Double? = null
            var sleepEfficiency: Double? = null
            if (granted.contains(PERM_READ_SLEEP)) {
                safeRunCatching {
                    val records = readAllRecords(
                        client = client,
                        recordType = SleepSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start14d, nowInstant),
                    )
                    data class NightIntervals(
                        val bedIntervals: MutableList<Pair<Long, Long>> = mutableListOf(),
                        val awakeIntervals: MutableList<Pair<Long, Long>> = mutableListOf(),
                        var endTs: Instant = Instant.EPOCH,
                    )
                    val byWakeDay = linkedMapOf<LocalDate, NightIntervals>()
                    for (rec in records) {
                        val bedMin = Duration.between(rec.startTime, rec.endTime).toMinutes().toDouble()
                        if (bedMin < 25.0 || bedMin > 16.0 * 60.0) continue
                        val wakeDay = rec.endTime.atZone(zone).toLocalDate()
                        val agg = byWakeDay.getOrPut(wakeDay) { NightIntervals() }
                        agg.bedIntervals += rec.startTime.toEpochMilli() to rec.endTime.toEpochMilli()
                        for (st in rec.stages) {
                            if (AWAKE_SLEEP_STAGES.contains(st.stage) && st.endTime.isAfter(st.startTime)) {
                                agg.awakeIntervals += st.startTime.toEpochMilli() to st.endTime.toEpochMilli()
                            }
                        }
                        if (rec.endTime.isAfter(agg.endTs)) agg.endTs = rec.endTime
                    }
                    data class NightSleep(val asleepMin: Double, val totalBedMin: Double, val endTs: Instant)
                    val nights = byWakeDay.entries
                        .sortedBy { it.key }
                        .mapNotNull { (_, agg) ->
                            val totalBedMin = mergeIntervalsDurationMs(agg.bedIntervals) / 60_000.0
                            if (totalBedMin < 25.0) return@mapNotNull null
                            val awakeMin = mergeIntervalsDurationMs(agg.awakeIntervals) / 60_000.0
                            val netAsleepMin = (totalBedMin - awakeMin).coerceAtLeast(totalBedMin * 0.5)
                            if (netAsleepMin < 90.0) null else NightSleep(netAsleepMin, totalBedMin, agg.endTs)
                        }
                    if (nights.isNotEmpty()) {
                        val latestNight = nights.last()
                        if (Duration.between(latestNight.endTs, nowInstant).toHours() <= 36) {
                            sleepHours = round((latestNight.asleepMin / 60.0) * 10.0) / 10.0
                            if (latestNight.totalBedMin > 0.0) {
                                sleepEfficiency = round((latestNight.asleepMin / latestNight.totalBedMin) * 100.0)
                                    .coerceIn(40.0, 100.0)
                            }
                        }
                        val recent7 = nights.takeLast(7).map { it.asleepMin / 60.0 }
                        sleepAvg7d = round(recent7.average() * 10.0) / 10.0
                    }
                }
            }

            // 4. External Climbing & Cardio Exercise Sessions over last 56d (8w cardio import + 72h recovery load)
            var recentClimbingAt: Long? = null
            var climbingMin72h = 0
            var cardioMin72h = 0
            val importedCardio = mutableListOf<com.tsuro.weights.model.CardioSessionLog>()
            val effectiveRhrForZones = baselineRhr ?: todayRhr ?: restingHr
            if (granted.contains(PERM_READ_EXERCISE)) {
                safeRunCatching {
                    val records = readAllRecords(
                        client = client,
                        recordType = ExerciseSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start56d, nowInstant),
                    )
                    val climbingIntervals72h = mutableListOf<Pair<Long, Long>>()
                    val cardioIntervals72h = mutableListOf<Pair<Long, Long>>()
                    val cardioCandidates = mutableListOf<ExerciseSessionRecord>()
                    for (rec in records) {
                        // Ignore sessions written by Weights itself to prevent double-counting
                        if (rec.metadata.dataOrigin.packageName == context.packageName) continue
                        val startEpoch = rec.startTime.toEpochMilli()
                        val endEpoch = rec.endTime.toEpochMilli()
                        val durMin = ((endEpoch - startEpoch) / 60_000L).toInt().coerceAtLeast(0)
                        if (durMin < 5) continue
                        val in72h = endEpoch >= start72hMs
                        val isClimb = isClimbingWorkout(rec.exerciseType, rec.title)
                        val isBriskWalk = rec.exerciseType == ExerciseSessionRecord.EXERCISE_TYPE_WALKING && durMin >= 20
                        val isCardio = CARDIO_EXERCISE_TYPES.contains(rec.exerciseType) || isBriskWalk
                        if (isClimb) {
                            if (in72h) {
                                climbingIntervals72h += max(startEpoch, start72hMs) to endEpoch
                                recentClimbingAt = max(recentClimbingAt ?: 0L, endEpoch)
                            }
                        } else if (isCardio) {
                            if (in72h && CARDIO_EXERCISE_TYPES.contains(rec.exerciseType)) {
                                cardioIntervals72h += max(startEpoch, start72hMs) to endEpoch
                            }
                            if (durMin >= 10) {
                                cardioCandidates += rec
                            }
                        }
                    }
                    climbingMin72h = (mergeIntervalsDurationMs(climbingIntervals72h) / 60_000L).toInt()
                    cardioMin72h = (mergeIntervalsDurationMs(cardioIntervals72h) / 60_000L).toInt()

                    // Deduplicate multi-app overlapping external cardio imports (e.g., Garmin + Strava)
                    val dedupedCardio = cardioCandidates
                        .sortedByDescending { it.endTime }
                        .fold(mutableListOf<ExerciseSessionRecord>()) { acc, rec ->
                            val s = rec.startTime.toEpochMilli()
                            val e = rec.endTime.toEpochMilli()
                            val overlaps = acc.any { ex ->
                                val es = ex.startTime.toEpochMilli()
                                val ee = ex.endTime.toEpochMilli()
                                minOf(e, ee) - maxOf(s, es) >= 5 * 60_000L
                            }
                            if (!overlaps) acc += rec
                            acc
                        }
                        .take(40)

                    val canReadHr = granted.contains(PERM_READ_HR)
                    for (rec in dedupedCardio) {
                        val startEpoch = rec.startTime.toEpochMilli()
                        val endEpoch = rec.endTime.toEpochMilli()
                        val durMin = ((endEpoch - startEpoch) / 60_000L).toInt().coerceAtLeast(1)
                        val (modality, label) = mapExerciseTypeToCardioModality(rec.exerciseType, rec.title)
                        val isHiit = rec.exerciseType == ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING
                        val isWalk = rec.exerciseType == ExerciseSessionRecord.EXERCISE_TYPE_WALKING

                        val hrSamples = if (canReadHr) {
                            safeRunCatching {
                                readAllRecords(
                                    client = client,
                                    recordType = HeartRateRecord::class,
                                    timeRangeFilter = TimeRangeFilter.between(rec.startTime, rec.endTime),
                                    maxPages = 5,
                                ).flatMap { hrRec ->
                                    hrRec.samples.map { smp -> smp.time.toEpochMilli() to smp.beatsPerMinute.toInt() }
                                }
                            }.getOrDefault(emptyList())
                        } else {
                            emptyList()
                        }

                        val (z2Min, vo2Min, bpmPair) = computeHrZoneMinutes(
                            samples = hrSamples,
                            durationMin = durMin,
                            restingHr = effectiveRhrForZones,
                            maxHr = maxHr,
                            isHiit = isHiit,
                            isWalk = isWalk,
                        )
                        // Skip casual low-HR walks that didn't actually spend >= 8 min in Zone 2
                        if (isWalk && hrSamples.size >= 3 && z2Min < 8) continue

                        importedCardio += com.tsuro.weights.model.CardioSessionLog(
                            id = "hc_${rec.metadata.id.ifBlank { startEpoch.toString() }}",
                            date = endEpoch,
                            durationMin = durMin,
                            zone2Min = z2Min,
                            vo2Min = vo2Min,
                            modality = modality,
                            label = label,
                            source = "hc",
                            avgBpm = bpmPair.first,
                            peakBpm = bpmPair.second,
                        )
                    }
                }
            }

            // 5. Aggregated Steps Today (deduplicated across phone + watch by Health Connect)
            var stepsToday: Int? = null
            if (granted.contains(PERM_READ_STEPS) && nowInstant.isAfter(startOfToday)) {
                val agg = runCatching {
                    client.aggregate(
                        AggregateRequest(
                            metrics = setOf(StepsRecord.COUNT_TOTAL),
                            timeRangeFilter = TimeRangeFilter.between(startOfToday, nowInstant),
                        ),
                    )
                }.getOrNull()
                stepsToday = agg?.get(StepsRecord.COUNT_TOTAL)?.toInt()
            }

            // 6. VO2max readings over last 90 days (if watch/platform writes Vo2MaxRecord to Health Connect)
            var latestVo2Max: Double? = null
            val vo2MaxHistory = mutableListOf<MetricTrendPoint>()
            if (granted.contains(PERM_READ_VO2_MAX)) {
                val start90d = nowInstant.minus(Duration.ofDays(90))
                safeRunCatching {
                    val records = readAllRecords(
                        client = client,
                        recordType = Vo2MaxRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start90d, nowInstant),
                    )
                    val byDay = linkedMapOf<LocalDate, Pair<Instant, Double>>()
                    for (rec in records) {
                        val v = rec.vo2MillilitersPerMinuteKilogram
                        if (v !in 18.0..95.0) continue
                        val day = rec.time.atZone(zone).toLocalDate()
                        val prev = byDay[day]
                        if (prev == null || rec.time.isAfter(prev.first)) {
                            byDay[day] = rec.time to (round(v * 10.0) / 10.0)
                        }
                    }
                    byDay.entries.sortedBy { it.key }.forEach { (_, pair) ->
                        vo2MaxHistory += MetricTrendPoint(date = pair.first.toEpochMilli(), value = pair.second, source = "hc")
                    }
                    latestVo2Max = vo2MaxHistory.lastOrNull()?.value
                }
            }

            HealthSummary(
                syncedAt = nowMs,
                todayRhr = todayRhr,
                baselineRhr = baselineRhr,
                todayHrv = todayHrv,
                baselineHrv = baselineHrv,
                baselineHrvSd = baselineHrvSd,
                sleepHours = sleepHours,
                sleepAvg7d = sleepAvg7d,
                sleepEfficiency = sleepEfficiency,
                vo2Max = latestVo2Max,
                stepsToday = stepsToday,
                recentClimbingAt = recentClimbingAt,
                climbingMin72h = climbingMin72h,
                cardioMin72h = cardioMin72h,
                vo2MaxHistory = vo2MaxHistory.takeLast(30),
                rhrHistory = rhrHistory.takeLast(30),
                recentCardioSessions = importedCardio.take(40),
            )
        }
    }

    suspend fun writeStandaloneZone2ToHealthConnect(
        log: com.tsuro.weights.model.CardioSessionLog,
        startedAtMs: Long,
        timedHrSamples: List<TimedHrSample> = emptyList(),
    ): Boolean = withContext(Dispatchers.IO) {
        val client = clientOrNull() ?: return@withContext false
        val granted = runCatching { client.permissionController.getGrantedPermissions() }
            .getOrDefault(emptySet())
        if (!granted.contains(PERM_WRITE_EXERCISE)) return@withContext false

        runCatching {
            val endMs = log.date.takeIf { it > 0L } ?: System.currentTimeMillis()
            val startMs = startedAtMs.coerceAtMost(endMs - 60_000L)
            val startInstant = Instant.ofEpochMilli(startMs)
            val endInstant = Instant.ofEpochMilli(endMs)
            val zoneRules = ZoneId.systemDefault().rules
            val startOffset = zoneRules.getOffset(startInstant)
            val endOffset = zoneRules.getOffset(endInstant)
            val recordClientId = log.id.ifBlank { "z2_${startMs}" }

            val recordsToInsert = mutableListOf<Record>()
            val notes = buildString {
                append("Zone 2 banked: ${log.zone2Min}/${log.durationMin} min")
                log.avgBpm?.let { append(" · Avg $it bpm") }
                log.avgKmh?.let { append(" · ${String.format(java.util.Locale.US, "%.1f", it)} km/h") }
            }

            recordsToInsert += ExerciseSessionRecord(
                startTime = startInstant,
                startZoneOffset = startOffset,
                endTime = endInstant,
                endZoneOffset = endOffset,
                metadata = Metadata.activelyRecorded(
                    device = Device(type = Device.TYPE_PHONE),
                    clientRecordId = recordClientId,
                    clientRecordVersion = 1L,
                ),
                exerciseType = mapModalityToExerciseType(log.modality),
                title = "Weights · Zone 2 ${log.label.ifBlank { "Aerobic Base" }}",
                notes = notes,
                segments = emptyList(),
                laps = emptyList(),
                exerciseRoute = null,
            )

            if (granted.contains(PERM_WRITE_HR)) {
                val cleanTimed = timedHrSamples
                    .filter { it.bpm in 38..225 && it.timestampMs in startMs..endMs }
                    .sortedBy { it.timestampMs }
                    .distinctBy { it.timestampMs }
                if (cleanTimed.isNotEmpty()) {
                    recordsToInsert += HeartRateRecord(
                        startTime = startInstant,
                        startZoneOffset = startOffset,
                        endTime = endInstant,
                        endZoneOffset = endOffset,
                        samples = cleanTimed.map { s ->
                            HeartRateRecord.Sample(
                                time = Instant.ofEpochMilli(s.timestampMs),
                                beatsPerMinute = s.bpm.toLong(),
                            )
                        },
                        metadata = Metadata.activelyRecorded(
                            device = Device(type = Device.TYPE_WATCH),
                            clientRecordId = "${recordClientId}_hr",
                            clientRecordVersion = 1L,
                        ),
                    )
                }
            }

            client.insertRecords(recordsToInsert)
            true
        }.getOrDefault(false)
    }

    suspend fun writeWorkoutToHealthConnect(
        entry: WorkoutHistoryEntry,
        bpmSamples: List<Int> = emptyList(),
        timedHrSamples: List<TimedHrSample> = emptyList(),
    ): Boolean = withContext(Dispatchers.IO) {
        val client = clientOrNull() ?: return@withContext false
        val granted = runCatching { client.permissionController.getGrantedPermissions() }
            .getOrDefault(emptySet())
        if (!granted.contains(PERM_WRITE_EXERCISE)) return@withContext false

        runCatching {
            val endMs = entry.date.takeIf { it > 0L } ?: System.currentTimeMillis()
            val fallbackStartMs = endMs - entry.durationMin.coerceAtLeast(3) * 60_000L
            val startMs = (entry.startedAt ?: fallbackStartMs).coerceAtMost(endMs - 60_000L)
            val startInstant = Instant.ofEpochMilli(startMs)
            val endInstant = Instant.ofEpochMilli(endMs)
            val zoneRules = ZoneId.systemDefault().rules
            val startOffset = zoneRules.getOffset(startInstant)
            val endOffset = zoneRules.getOffset(endInstant)
            val recordClientId = entry.id.ifBlank { "weights_${startMs}" }

            val recordsToInsert = mutableListOf<Record>()
            val notesSummary = entry.highlights.joinToString(" · ") { "${it.name}: ${it.summary}" }.take(400)

            recordsToInsert += ExerciseSessionRecord(
                startTime = startInstant,
                startZoneOffset = startOffset,
                endTime = endInstant,
                endZoneOffset = endOffset,
                metadata = Metadata.activelyRecorded(
                    device = Device(type = Device.TYPE_PHONE),
                    clientRecordId = recordClientId,
                    clientRecordVersion = 1L,
                ),
                exerciseType = mapWeightsWorkoutToExerciseType(entry),
                title = "Weights · ${entry.splitName}",
                notes = notesSummary.ifBlank { null },
                segments = emptyList(),
                laps = emptyList(),
                exerciseRoute = null,
            )

            // Attach continuous BLE Watch Heart Rate samples using real sample timestamps when available
            if (granted.contains(PERM_WRITE_HR)) {
                val cleanTimed = timedHrSamples
                    .filter { it.bpm in 38..225 && it.timestampMs in startMs..endMs }
                    .sortedBy { it.timestampMs }
                    .distinctBy { it.timestampMs }
                val samples: List<HeartRateRecord.Sample> = if (cleanTimed.isNotEmpty()) {
                    cleanTimed.map { s ->
                        HeartRateRecord.Sample(
                            time = Instant.ofEpochMilli(s.timestampMs),
                            beatsPerMinute = s.bpm.toLong(),
                        )
                    }
                } else {
                    val cleanBpms = bpmSamples.filter { it in 38..225 }
                    val spanMs = max(1_000L, endMs - startMs)
                    cleanBpms.mapIndexed { idx, bpm ->
                        val frac = if (cleanBpms.size <= 1) 0.5 else idx.toDouble() / (cleanBpms.size - 1).toDouble()
                        val sampleMs = (startMs + (spanMs * frac).toLong()).coerceIn(startMs, endMs)
                        HeartRateRecord.Sample(
                            time = Instant.ofEpochMilli(sampleMs),
                            beatsPerMinute = bpm.toLong(),
                        )
                    }.distinctBy { it.time }
                }

                if (samples.isNotEmpty()) {
                    recordsToInsert += HeartRateRecord(
                        startTime = startInstant,
                        startZoneOffset = startOffset,
                        endTime = endInstant,
                        endZoneOffset = endOffset,
                        samples = samples,
                        metadata = Metadata.activelyRecorded(
                            device = Device(type = Device.TYPE_WATCH),
                            clientRecordId = "${recordClientId}_hr",
                            clientRecordVersion = 1L,
                        ),
                    )
                }
            }

            // Attach Active Calories Burned if estimated
            val kcal = entry.estKcal
            if (kcal != null && kcal > 5 && granted.contains(PERM_WRITE_KCAL)) {
                recordsToInsert += ActiveCaloriesBurnedRecord(
                    startTime = startInstant,
                    startZoneOffset = startOffset,
                    endTime = endInstant,
                    endZoneOffset = endOffset,
                    energy = Energy.kilocalories(kcal.toDouble()),
                    metadata = Metadata.activelyRecorded(
                        device = Device(type = Device.TYPE_PHONE),
                        clientRecordId = "${recordClientId}_kcal",
                        clientRecordVersion = 1L,
                    ),
                )
            }

            client.insertRecords(recordsToInsert)
            true
        }.getOrDefault(false)
    }
}
