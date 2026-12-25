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

    suspend fun readReadinessAndActivitySummary(
        nowMs: Long = System.currentTimeMillis(),
    ): Result<HealthSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val client = clientOrNull()
                ?: throw IllegalStateException("Health Connect is unavailable on this device")
            val granted = client.permissionController.getGrantedPermissions()
            if (granted.intersect(READ_PERMISSIONS).isEmpty()) {
                throw IllegalStateException("Grant Health Connect read permissions first")
            }

            val zone = ZoneId.systemDefault()
            val nowInstant = Instant.ofEpochMilli(nowMs)
            val start28d = nowInstant.minus(Duration.ofDays(28))
            val start14d = nowInstant.minus(Duration.ofDays(14))
            val start72h = nowInstant.minus(Duration.ofHours(72))
            val startOfToday = LocalDate.now(zone).atStartOfDay(zone).toInstant()

            // 1. Resting Heart Rate (28d baseline + latest within 48h, with Garmin HeartRateRecord fallback)
            var todayRhr: Int? = null
            var baselineRhr: Int? = null
            val rhrHistory = mutableListOf<MetricTrendPoint>()
            if (granted.contains(PERM_READ_RHR)) {
                val resp = client.readRecords(
                    ReadRecordsRequest(
                        recordType = RestingHeartRateRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start28d, nowInstant),
                    ),
                )
                val byDay = linkedMapOf<LocalDate, Pair<Instant, Int>>()
                for (rec in resp.records) {
                    val bpm = rec.beatsPerMinute.toInt()
                    if (bpm !in 32..120) continue
                    val day = rec.time.atZone(zone).toLocalDate()
                    val prev = byDay[day]
                    if (prev == null || rec.time.isAfter(prev.first)) {
                        byDay[day] = rec.time to bpm
                    }
                }
                if (byDay.isNotEmpty()) {
                    val latestEntry = byDay.values.maxByOrNull { it.first }
                    if (latestEntry != null && Duration.between(latestEntry.first, nowInstant).toHours() <= 48) {
                        todayRhr = latestEntry.second
                    }
                    val sortedRhrs = byDay.values.map { it.second }.sorted()
                    baselineRhr = sortedRhrs[sortedRhrs.size / 2]
                    byDay.entries.sortedBy { it.key }.forEach { (_, pair) ->
                        rhrHistory += MetricTrendPoint(date = pair.first.toEpochMilli(), value = pair.second.toDouble(), source = "hc")
                    }
                }
            }
            if (todayRhr == null && baselineRhr == null && granted.contains(PERM_READ_HR)) {
                val hrResp = client.readRecords(
                    ReadRecordsRequest(
                        recordType = HeartRateRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start14d, nowInstant),
                    ),
                )
                val byDayBpms = linkedMapOf<LocalDate, Pair<Instant, MutableList<Int>>>()
                for (rec in hrResp.records) {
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
                val dailyRhrs = byDayBpms.entries
                    .sortedBy { it.key }
                    .mapNotNull { (_, pair) ->
                        computeCalmDailyRhr(pair.second)?.let { pair.first to it }
                    }
                if (dailyRhrs.isNotEmpty()) {
                    val latest = dailyRhrs.maxByOrNull { it.first }
                    if (latest != null && Duration.between(latest.first, nowInstant).toHours() <= 48) {
                        todayRhr = latest.second
                    }
                    val sortedRhrs = dailyRhrs.map { it.second }.sorted()
                    baselineRhr = sortedRhrs[sortedRhrs.size / 2]
                    dailyRhrs.forEach { (ts, bpm) ->
                        rhrHistory += MetricTrendPoint(date = ts.toEpochMilli(), value = bpm.toDouble(), source = "hc")
                    }
                }
            }

            // 2. Heart Rate Variability RMSSD (28d daily averages -> median + SD + latest)
            var todayHrv: Double? = null
            var baselineHrv: Double? = null
            var baselineHrvSd: Double? = null
            if (granted.contains(PERM_READ_HRV)) {
                val resp = client.readRecords(
                    ReadRecordsRequest(
                        recordType = HeartRateVariabilityRmssdRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start28d, nowInstant),
                    ),
                )
                val byDaySamples = linkedMapOf<LocalDate, MutableList<Pair<Instant, Double>>>()
                for (rec in resp.records) {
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

            // 3. Sleep Sessions (last night duration, 7d rolling average & sleep efficiency)
            var sleepHours: Double? = null
            var sleepAvg7d: Double? = null
            var sleepEfficiency: Double? = null
            if (granted.contains(PERM_READ_SLEEP)) {
                val resp = client.readRecords(
                    ReadRecordsRequest(
                        recordType = SleepSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start14d, nowInstant),
                    ),
                )
                // Group sessions by wake-up local date so split segments combine cleanly
                data class NightSleep(var asleepMin: Double = 0.0, var totalBedMin: Double = 0.0, var endTs: Instant = Instant.EPOCH)
                val byWakeDay = linkedMapOf<LocalDate, NightSleep>()
                for (rec in resp.records) {
                    val bedMin = Duration.between(rec.startTime, rec.endTime).toMinutes().toDouble()
                    if (bedMin < 25.0 || bedMin > 16.0 * 60.0) continue
                    val awakeMin = rec.stages
                        .filter { AWAKE_SLEEP_STAGES.contains(it.stage) }
                        .sumOf { Duration.between(it.startTime, it.endTime).toMinutes().toDouble().coerceAtLeast(0.0) }
                    val netAsleepMin = (bedMin - awakeMin).coerceAtLeast(bedMin * 0.5)
                    val wakeDay = rec.endTime.atZone(zone).toLocalDate()
                    val agg = byWakeDay.getOrPut(wakeDay) { NightSleep() }
                    agg.asleepMin += netAsleepMin
                    agg.totalBedMin += bedMin
                    if (rec.endTime.isAfter(agg.endTs)) agg.endTs = rec.endTime
                }
                val nights = byWakeDay.entries
                    .filter { it.value.asleepMin >= 90.0 }
                    .sortedBy { it.key }
                if (nights.isNotEmpty()) {
                    val latestNight = nights.last().value
                    if (Duration.between(latestNight.endTs, nowInstant).toHours() <= 36) {
                        sleepHours = round((latestNight.asleepMin / 60.0) * 10.0) / 10.0
                        if (latestNight.totalBedMin > 0.0) {
                            sleepEfficiency = round((latestNight.asleepMin / latestNight.totalBedMin) * 100.0)
                                .coerceIn(40.0, 100.0)
                        }
                    }
                    val recent7 = nights.takeLast(7).map { it.value.asleepMin / 60.0 }
                    sleepAvg7d = round(recent7.average() * 10.0) / 10.0
                }
            }

            // 4. External Climbing & Cardio Exercise Sessions over last 72h
            var recentClimbingAt: Long? = null
            var climbingMin72h = 0
            var cardioMin72h = 0
            if (granted.contains(PERM_READ_EXERCISE)) {
                val resp = client.readRecords(
                    ReadRecordsRequest(
                        recordType = ExerciseSessionRecord::class,
                        timeRangeFilter = TimeRangeFilter.between(start72h, nowInstant),
                    ),
                )
                for (rec in resp.records) {
                    // Ignore sessions written by Weights itself to prevent double-counting
                    if (rec.metadata.dataOrigin.packageName == context.packageName) continue
                    val durMin = Duration.between(rec.startTime, rec.endTime).toMinutes().toInt().coerceAtLeast(0)
                    if (durMin < 5) continue
                    val endEpoch = rec.endTime.toEpochMilli()
                    if (isClimbingWorkout(rec.exerciseType, rec.title)) {
                        climbingMin72h += durMin
                        recentClimbingAt = max(recentClimbingAt ?: 0L, endEpoch)
                    } else if (CARDIO_EXERCISE_TYPES.contains(rec.exerciseType)) {
                        cardioMin72h += durMin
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
                val vo2Resp = runCatching {
                    client.readRecords(
                        ReadRecordsRequest(
                            recordType = Vo2MaxRecord::class,
                            timeRangeFilter = TimeRangeFilter.between(start90d, nowInstant),
                        ),
                    )
                }.getOrNull()
                if (vo2Resp != null) {
                    val byDay = linkedMapOf<LocalDate, Pair<Instant, Double>>()
                    for (rec in vo2Resp.records) {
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
            )
        }
    }

    suspend fun writeWorkoutToHealthConnect(
        entry: WorkoutHistoryEntry,
        bpmSamples: List<Int> = emptyList(),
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

            // Attach continuous BLE Watch Heart Rate samples if recorded during session
            val cleanBpms = bpmSamples.filter { it in 38..225 }
            if (cleanBpms.isNotEmpty() && granted.contains(PERM_WRITE_HR)) {
                val spanMs = max(1_000L, endMs - startMs)
                val samples = cleanBpms.mapIndexed { idx, bpm ->
                    val frac = if (cleanBpms.size <= 1) 0.5 else idx.toDouble() / (cleanBpms.size - 1).toDouble()
                    val sampleMs = (startMs + (spanMs * frac).toLong()).coerceIn(startMs, endMs)
                    HeartRateRecord.Sample(
                        time = Instant.ofEpochMilli(sampleMs),
                        beatsPerMinute = bpm.toLong(),
                    )
                }.distinctBy { it.time }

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
