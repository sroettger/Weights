package com.tsuro.weights.domain

import com.tsuro.weights.model.AthleteProfile
import com.tsuro.weights.model.HangboardLog
import com.tsuro.weights.model.LiftHistoryPoint
import com.tsuro.weights.model.LiftRecord
import com.tsuro.weights.model.MetricTrendPoint
import com.tsuro.weights.model.SessionTweaks
import com.tsuro.weights.model.WeightsState
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

data class TrendPoint(
    val dateMs: Long,
    val value: Double,
    val secondaryValue: Double? = null,
    val label: String = "",
)

data class WeekFrequencyBucket(
    val weekStartMs: Long,
    val label: String,
    val liftSessions: Int,
    val cardioMin: Int,
    val totalSets: Int,
    val isCurrentWeek: Boolean,
)

data class WeeklyFrequencySummary(
    val weeks: List<WeekFrequencyBucket>,
    val targetDaysPerWeek: Int,
    val thisWeekLifts: Int,
    val avgLiftsPerWeek4w: Double,
    val avgCardioMinPerWeek4w: Int,
    val activeWeekStreak: Int,
    val totalLiftSessions: Int,
)

data class FingerWeekBucket(
    val weekStartMs: Long,
    val label: String,
    val submaxSessions: Int,
    val maxSessions: Int,
    val isCurrentWeek: Boolean,
) {
    val totalSessions: Int get() = submaxSessions + maxSessions
}

data class FingerProgressSummary(
    val weeks: List<FingerWeekBucket>,
    val thisWeekSessions: Int,
    val avgSessionsPerWeek4w: Double,
    val activeWeekStreak: Int,
    val totalSessions: Int,
    val submaxTotal: Int,
    val maxTotal: Int,
    val mvc2HandKg: Double,
    val mvcLeftKg: Double,
    val mvcRightKg: Double,
    val peakForcePoints: List<TrendPoint>,
    val latestPeakKg: Double?,
    val deltaPeakKg: Double?,
    val recentLogs: List<HangboardLog>,
)

data class LiftProgressSeries(
    val stationId: String,
    val name: String,
    val shortName: String,
    val areaId: String,
    val unitLabel: String, // "e1RM kg"
    val points: List<TrendPoint>, // value = e1RM, secondaryValue = working weight
    val firstValue: Double,
    val latestValue: Double,
    val deltaValue: Double,
    val deltaPct: Double,
    val latestWorkingDisplay: String,
    val progressionState: String,
    val sessionsCount: Int,
    val daysSinceLast: Int,
)

data class AreaProgressSummary(
    val areaId: String,
    val label: String,
    val lifts: List<LiftProgressSeries>,
    val compositePoints: List<TrendPoint>, // value = avg % change vs baseline across lifts in this area
    val avgDeltaPct: Double?,
    val liftsTracked: Int,
    val liftsImproving: Int,
    val liftsStalling: Int,
)

data class Vo2ProgressSummary(
    val headlineVo2Max: Double?,
    val sourceLabel: String,
    val sourceCode: String, // "hc" | "manual" | "pace" | "rhr" | "none"
    val fitnessTier: String,
    val deltaVo2: Double?,
    val trendPoints: List<TrendPoint>,
    val trendSourceNote: String,
    val hcVo2Max: Double?,
    val manualVo2Max: Double?,
    val paceImpliedVo2Max: Double?,
    val uthHrRatioVo2Max: Double?,
    val rhrCurrent: Int,
    val rhrBaseline: Int,
    val hrvCurrent: Double?,
    val hrvBaseline: Double,
    val cardioMin30d: Int,
    val vo2Sessions30d: Int,
    val vo2TreadmillKmh: Double,
    val zone2TreadmillKmh: Double,
)

data class ProgressSnapshot(
    val generatedAtMs: Long,
    val frequency: WeeklyFrequencySummary,
    val areas: List<AreaProgressSummary>,
    val vo2: Vo2ProgressSummary,
    val finger: FingerProgressSummary,
)

@Serializable
data class PlanChangeProposal(
    val id: String = "",
    val title: String = "",
    val reason: String = "",
    val category: String = "focus", // "schedule" | "focus" | "cardio" | "goal" | "favorites" | "recovery" | "today"
    val diffLabel: String = "",
    val daysPerWeek: Int? = null,
    val targetMinutes: Int? = null,
    val focusAreas: List<String>? = null,
    val cardioGoal: String? = null,
    val goals: List<String>? = null,
    val addFavoriteStationIds: List<String> = emptyList(),
    val removeFavoriteStationIds: List<String> = emptyList(),
    val vo2TreadmillKmh: Double? = null,
    val zone2TreadmillKmh: Double? = null,
    val skipDeload: Boolean = false,
    val triggerDeload: Boolean = false,
    val todayAddStations: List<String> = emptyList(),
    val todayRemoveStations: List<String> = emptyList(),
)

@Serializable
data class AiProgressReport(
    val headline: String = "",
    val grade: String = "B+",
    val summary: String = "",
    val wins: List<String> = emptyList(),
    val watchouts: List<String> = emptyList(),
    val proposals: List<PlanChangeProposal> = emptyList(),
    val fromGemini: Boolean = false,
    val generatedAtMs: Long = 0L,
)

object ProgressAnalytics {
    val AREA_TABS: List<Pair<String, String>> = listOf(
        "all" to "All",
        "pull" to "Pull",
        "push" to "Push",
        "legs" to "Legs",
        "posterior" to "Posterior",
        "core" to "Core",
    )

    private val shortDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)

    fun mapMovementToArea(movement: String): String = when (movement) {
        "vert_pull", "horiz_pull", "elbow_flex", "rear_delt" -> "pull"
        "horiz_push", "vert_push", "elbow_ext", "lat_delt" -> "push"
        "squat", "knee_ext", "calf", "hip_abd", "hip_add" -> "legs"
        "hinge", "knee_flex" -> "posterior"
        "core" -> "core"
        else -> "pull"
    }

    /**
     * Filters out legacy corrupted pre-tare points (e.g., Smith or 45° Sled Leg Press logged before tareKg
     * was included in e1RM), collapses same-day duplicates, and ensures latest calibrated record is included.
     */
    fun sanitizeLiftHistory(
        machine: GymMachine,
        record: LiftRecord,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<LiftHistoryPoint> {
        val minPlausibleE1rm = if (machine.tareKg > 0.0) machine.tareKg * 0.95 else 1.0
        val raw = mutableListOf<LiftHistoryPoint>()
        for (pt in record.history) {
            if (pt.date <= 0L || pt.e1rm < minPlausibleE1rm) continue
            raw += pt
        }
        if (record.e1rm >= minPlausibleE1rm && record.lastAt > 0L) {
            val alreadyHasLatest = raw.any { abs(it.date - record.lastAt) < 12 * 3_600_000L }
            if (!alreadyHasLatest) {
                raw += LiftHistoryPoint(
                    date = record.lastAt,
                    e1rm = record.e1rm,
                    weightKg = record.lastWorkingKg,
                    discounted = false,
                )
            }
        }
        val byDay = linkedMapOf<LocalDate, LiftHistoryPoint>()
        for (pt in raw.sortedBy { it.date }) {
            val day = Instant.ofEpochMilli(pt.date).atZone(zone).toLocalDate()
            byDay[day] = pt
        }
        return byDay.values.sortedBy { it.date }
    }

    fun computeUthVo2Max(maxHr: Int, rhr: Int): Double? {
        if (maxHr !in 130..220 || rhr !in 35..110 || rhr >= maxHr) return null
        val est = 15.3 * (maxHr.toDouble() / rhr.toDouble())
        return round(est.coerceIn(22.0, 82.0) * 10.0) / 10.0
    }

    /** Implied VO2max from sustained 3–4 min treadmill VO2 interval speed (ACSM running equation at ~92% vVO2max). */
    fun computeTreadmillPaceVo2Max(vo2Kmh: Double): Double? {
        if (vo2Kmh < 6.0 || vo2Kmh > 24.0) return null
        val speedMPerMin = vo2Kmh * 1000.0 / 60.0
        val intervalVo2 = 0.2 * speedMPerMin + 3.5
        val est = intervalVo2 / 0.92
        return round(est.coerceIn(25.0, 82.0) * 10.0) / 10.0
    }

    fun classifyVo2FitnessTier(vo2Max: Double?, age: Int): String {
        if (vo2Max == null || vo2Max <= 0.0) return "Unmeasured"
        // Age-adjusted general adult cardio fitness bands (ACSM/Cooper reference midpoints)
        val ageShift = ((age - 30).coerceIn(-10, 40)) * 0.25
        val adj = vo2Max + ageShift
        return when {
            adj >= 54.0 -> "Superior"
            adj >= 47.0 -> "Excellent"
            adj >= 41.0 -> "Good"
            adj >= 35.0 -> "Fair"
            else -> "Building"
        }
    }

    fun computeSnapshot(
        state: WeightsState,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): ProgressSnapshot {
        val frequency = computeWeeklyFrequency(state, nowMs, zone)
        val areas = computeAreaProgress(state, nowMs, zone)
        val vo2 = computeVo2Summary(state, nowMs, zone)
        val finger = computeFingerProgress(state, nowMs, zone)
        return ProgressSnapshot(
            generatedAtMs = nowMs,
            frequency = frequency,
            areas = areas,
            vo2 = vo2,
            finger = finger,
        )
    }

    /**
     * Collects all finger/tendon hangboard logs from [AthleteProfile.fingerTraining] plus any legacy
     * `isFingerSession == true` entries previously saved in `history`, deduplicated by id / timestamp.
     */
    fun collectUnifiedFingerLogs(state: WeightsState): List<HangboardLog> {
        val fromFinger = state.athlete.fingerTraining.recentLogs.filter { it.date > 0L }
        val legacyFromHistory = state.history
            .filter { it.isFingerSession && it.date > 0L }
            .map { h ->
                val isMax = h.splitName.lowercase().contains("max") || h.highlights.any { it.name.lowercase().contains("max") }
                HangboardLog(
                    id = h.id,
                    date = h.date,
                    protocolId = if (isMax) "max_2hand" else "submax_daily",
                    protocolName = h.highlights.firstOrNull()?.name ?: h.splitName.removePrefix("🧗").trim(),
                    completedIntervals = h.totalSets,
                )
            }
        return (fromFinger + legacyFromHistory)
            .sortedByDescending { it.date }
            .distinctBy { it.id.ifBlank { "${it.date / 60_000L}" } }
    }

    /** Strictly counts gym workouts (`!isFingerSession`) — home tendon/finger hangs are tracked separately. */
    fun computeWeeklyFrequency(
        state: WeightsState,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): WeeklyFrequencySummary {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekMondays = (7 downTo 0).map { offset -> thisMonday.minusWeeks(offset.toLong()) }

        val gymHistory = state.history.filter { !it.isFingerSession && it.id != "hist_seed_1" && it.date > 0L }
        val buckets = weekMondays.mapIndexed { idx, monday ->
            val startMs = monday.atStartOfDay(zone).toInstant().toEpochMilli()
            val endMs = monday.plusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val inWeek = gymHistory.filter { it.date in startMs until endMs }
            val lifts = inWeek.size
            val cardioMin = inWeek.sumOf { it.cardioMin.coerceAtLeast(0) }
            val sets = inWeek.sumOf { it.totalSets.coerceAtLeast(0) }
            val isCurrent = idx == weekMondays.lastIndex
            WeekFrequencyBucket(
                weekStartMs = startMs,
                label = if (isCurrent) "Now" else monday.format(shortDateFmt),
                liftSessions = lifts,
                cardioMin = cardioMin,
                totalSets = sets,
                isCurrentWeek = isCurrent,
            )
        }

        val last4 = buckets.takeLast(4)
        val firstActiveIdx = last4.indexOfFirst { it.liftSessions > 0 }
        val activeWindow = if (firstActiveIdx >= 0) last4.subList(firstActiveIdx, last4.size) else last4
        val avgLifts = if (activeWindow.isEmpty()) 0.0 else round((activeWindow.sumOf { it.liftSessions }.toDouble() / activeWindow.size) * 10.0) / 10.0
        val avgCardio = if (activeWindow.isEmpty()) 0 else (activeWindow.sumOf { it.cardioMin }.toDouble() / activeWindow.size).roundToInt()

        // Active gym streak: consecutive weeks with >= 1 gym session (allow current week to be 0 if still mid-week)
        var streak = 0
        val rev = buckets.reversed()
        val startIdx = if (rev.firstOrNull()?.liftSessions == 0 && (rev.getOrNull(1)?.liftSessions ?: 0) > 0) 1 else 0
        for (i in startIdx until rev.size) {
            if (rev[i].liftSessions > 0) streak++ else break
        }

        return WeeklyFrequencySummary(
            weeks = buckets,
            targetDaysPerWeek = state.athlete.daysPerWeek.coerceIn(1, 7),
            thisWeekLifts = buckets.lastOrNull()?.liftSessions ?: 0,
            avgLiftsPerWeek4w = avgLifts,
            avgCardioMinPerWeek4w = avgCardio,
            activeWeekStreak = streak,
            totalLiftSessions = gymHistory.size,
        )
    }

    /** Dedicated tracker for home Beastmaker finger & tendon training — completely separate from gym visits. */
    fun computeFingerProgress(
        state: WeightsState,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): FingerProgressSummary {
        val ft = HangboardEngine.normalizeFingerTraining(state.athlete.fingerTraining, state.athlete.bodyweightKg)
        val logs = collectUnifiedFingerLogs(state)
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val weekMondays = (7 downTo 0).map { offset -> thisMonday.minusWeeks(offset.toLong()) }

        val buckets = weekMondays.mapIndexed { idx, monday ->
            val startMs = monday.atStartOfDay(zone).toInstant().toEpochMilli()
            val endMs = monday.plusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val inWeek = logs.filter { it.date in startMs until endMs }
            val maxCount = inWeek.count { it.protocolId.startsWith("max") }
            val submaxCount = inWeek.size - maxCount
            FingerWeekBucket(
                weekStartMs = startMs,
                label = if (idx == weekMondays.lastIndex) "Now" else monday.format(shortDateFmt),
                submaxSessions = submaxCount,
                maxSessions = maxCount,
                isCurrentWeek = idx == weekMondays.lastIndex,
            )
        }

        val last4 = buckets.takeLast(4)
        val firstActiveIdx = last4.indexOfFirst { it.totalSessions > 0 }
        val activeWindow = if (firstActiveIdx >= 0) last4.subList(firstActiveIdx, last4.size) else last4
        val avgPerWk = if (activeWindow.isEmpty()) 0.0 else round((activeWindow.sumOf { it.totalSessions }.toDouble() / activeWindow.size) * 10.0) / 10.0

        var streak = 0
        val rev = buckets.reversed()
        val startIdx = if (rev.firstOrNull()?.totalSessions == 0 && (rev.getOrNull(1)?.totalSessions ?: 0) > 0) 1 else 0
        for (i in startIdx until rev.size) {
            if (rev[i].totalSessions > 0) streak++ else break
        }

        val forceLogs = logs
            .filter { (it.peak2HandKg ?: it.meanWorkKg ?: 0.0) > 1.0 }
            .sortedBy { it.date }
        val peakPoints = forceLogs.map { log ->
            val peak = round((log.peak2HandKg ?: log.meanWorkKg ?: 0.0) * 10.0) / 10.0
            TrendPoint(
                dateMs = log.date,
                value = peak,
                secondaryValue = log.meanWorkKg,
                label = Instant.ofEpochMilli(log.date).atZone(zone).toLocalDate().format(shortDateFmt),
            )
        }
        val latestPeak = peakPoints.lastOrNull()?.value
        val deltaPeak = if (peakPoints.size >= 2) {
            round((peakPoints.last().value - peakPoints.first().value) * 10.0) / 10.0
        } else {
            null
        }
        val maxTotal = logs.count { it.protocolId.startsWith("max") }
        val submaxTotal = logs.size - maxTotal

        return FingerProgressSummary(
            weeks = buckets,
            thisWeekSessions = buckets.lastOrNull()?.totalSessions ?: 0,
            avgSessionsPerWeek4w = avgPerWk,
            activeWeekStreak = streak,
            totalSessions = max(ft.totalSessions, logs.size),
            submaxTotal = submaxTotal,
            maxTotal = maxTotal,
            mvc2HandKg = ft.mvc2Hand20mmKg,
            mvcLeftKg = ft.mvcLeft20mmKg,
            mvcRightKg = ft.mvcRight20mmKg,
            peakForcePoints = peakPoints,
            latestPeakKg = latestPeak,
            deltaPeakKg = deltaPeak,
            recentLogs = logs,
        )
    }

    fun computeAreaProgress(
        state: WeightsState,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<AreaProgressSummary> {
        val unit = state.settings.unit
        val allSeries = mutableListOf<LiftProgressSeries>()

        for ((stationId, record) in state.athlete.lifts) {
            val machine = FloorCatalog.getMachineById(stationId) ?: continue
            if (machine.loadType == "cardio" || machine.loadType == "bodyweight") continue
            val clean = sanitizeLiftHistory(machine, record, zone)
            if (clean.isEmpty()) continue
            val points = clean.map { pt ->
                TrendPoint(
                    dateMs = pt.date,
                    value = round(pt.e1rm * 10.0) / 10.0,
                    secondaryValue = pt.weightKg,
                    label = Instant.ofEpochMilli(pt.date).atZone(zone).toLocalDate().format(shortDateFmt),
                )
            }
            val first = points.first().value
            val latest = points.last().value
            val delta = round((latest - first) * 10.0) / 10.0
            val pct = if (first > 0.1) round(((latest - first) / first) * 1000.0) / 10.0 else 0.0
            val lastAt = points.last().dateMs
            val daysSince = ((nowMs - lastAt) / 86_400_000L).toInt().coerceAtLeast(0)
            allSeries += LiftProgressSeries(
                stationId = stationId,
                name = machine.name,
                shortName = machine.shortName,
                areaId = mapMovementToArea(machine.movement),
                unitLabel = "e1RM kg",
                points = points,
                firstValue = first,
                latestValue = latest,
                deltaValue = delta,
                deltaPct = pct,
                latestWorkingDisplay = ScienceEngine.formatSetLoadDisplay(machine, record.lastWorkingKg, unit),
                progressionState = record.progressionState,
                sessionsCount = points.size,
                daysSinceLast = daysSince,
            )
        }

        return AREA_TABS.map { (areaId, label) ->
            val group = if (areaId == "all") allSeries else allSeries.filter { it.areaId == areaId }
            val sortedLifts = group.sortedWith(
                compareByDescending<LiftProgressSeries> { it.sessionsCount >= 2 }
                    .thenByDescending { it.points.lastOrNull()?.dateMs ?: 0L },
            )
            val composite = buildAreaCompositeTrend(sortedLifts, zone)
            val multiPoint = sortedLifts.filter { it.sessionsCount >= 2 }
            val avgDeltaPct = multiPoint.takeIf { it.isNotEmpty() }?.let { list ->
                round(list.map { it.deltaPct }.average() * 10.0) / 10.0
            }
            AreaProgressSummary(
                areaId = areaId,
                label = label,
                lifts = sortedLifts,
                compositePoints = composite,
                avgDeltaPct = avgDeltaPct,
                liftsTracked = sortedLifts.size,
                liftsImproving = multiPoint.count { it.deltaPct >= 1.5 || it.progressionState == "step_up" },
                liftsStalling = multiPoint.count { it.deltaPct <= -1.0 || it.progressionState == "step_down" },
            )
        }
    }

    /**
     * Builds a composite "% change vs starting baseline" time series for an area by carrying forward
     * each lift's latest known e1RM on every date any lift in the area was logged.
     */
    private fun buildAreaCompositeTrend(
        lifts: List<LiftProgressSeries>,
        zone: ZoneId,
    ): List<TrendPoint> {
        val multi = lifts.filter { it.points.isNotEmpty() && it.firstValue > 0.1 }
        if (multi.isEmpty()) return emptyList()

        val allDays = multi
            .flatMap { s -> s.points.map { Instant.ofEpochMilli(it.dateMs).atZone(zone).toLocalDate() } }
            .distinct()
            .sorted()
        if (allDays.isEmpty()) return emptyList()

        val perLiftByDay = multi.map { s ->
            s.firstValue to s.points.associateBy { Instant.ofEpochMilli(it.dateMs).atZone(zone).toLocalDate() }
        }
        val latestKnown = DoubleArray(multi.size) { Double.NaN }
        val out = mutableListOf<TrendPoint>()

        for (day in allDays) {
            var sumPct = 0.0
            var count = 0
            for (i in multi.indices) {
                val (baseline, map) = perLiftByDay[i]
                map[day]?.let { latestKnown[i] = it.value }
                if (!latestKnown[i].isNaN()) {
                    sumPct += ((latestKnown[i] - baseline) / baseline) * 100.0
                    count++
                }
            }
            if (count > 0) {
                val avgPct = round((sumPct / count) * 10.0) / 10.0
                out += TrendPoint(
                    dateMs = day.atStartOfDay(zone).toInstant().toEpochMilli(),
                    value = avgPct,
                    label = day.format(shortDateFmt),
                )
            }
        }
        return out
    }

    fun computeVo2Summary(
        state: WeightsState,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Vo2ProgressSummary {
        val ath = state.athlete
        val hcSummary = state.wearable.googleHealthSummary
        val effectiveRhr = ath.todayRhr.takeIf { it in 38..110 } ?: ath.baselineRhr.coerceIn(40, 105)
        val baselineRhr = ath.baselineRhr.coerceIn(40, 105)
        val maxHr = ath.maxHr.takeIf { it in 140..220 } ?: (220 - ath.age).coerceIn(155, 205)

        val mergedVo2 = mergeMetricHistory(
            ath.vo2History,
            hcSummary?.vo2MaxHistory.orEmpty(),
        )
        val mergedRhr = mergeMetricHistory(
            ath.rhrHistory,
            hcSummary?.rhrHistory.orEmpty(),
        )

        val hcVo2 = mergedVo2.lastOrNull { it.source == "hc" }?.value
            ?: hcSummary?.vo2Max?.takeIf { it in 18.0..95.0 }
        val manualVo2 = mergedVo2.lastOrNull { it.source == "manual" }?.value
            ?: ath.vo2Max?.takeIf { it in 18.0..95.0 && hcVo2 == null }
        val paceVo2 = computeTreadmillPaceVo2Max(ath.vo2TreadmillKmh)
        val uthVo2 = computeUthVo2Max(maxHr, effectiveRhr)

        val (headline, sourceLabel, sourceCode) = when {
            hcVo2 != null -> Triple(hcVo2, "Health Connect", "hc")
            manualVo2 != null -> Triple(manualVo2, "Watch (logged)", "manual")
            paceVo2 != null -> Triple(paceVo2, "VO₂ treadmill pace", "pace")
            uthVo2 != null -> Triple(uthVo2, "RHR / MaxHR est.", "rhr")
            else -> Triple(null, "Not measured", "none")
        }

        val directPts = mergedVo2.filter { it.source == "hc" || it.source == "manual" }
        val (trendPoints, trendSourceNote) = when {
            directPts.size >= 2 -> {
                directPts.map { pt ->
                    TrendPoint(
                        dateMs = pt.date,
                        value = round(pt.value * 10.0) / 10.0,
                        label = Instant.ofEpochMilli(pt.date).atZone(zone).toLocalDate().format(shortDateFmt),
                    )
                } to "Watch / logged VO₂max readings"
            }
            mergedRhr.size >= 2 -> {
                mergedRhr.mapNotNull { pt ->
                    val est = computeUthVo2Max(maxHr, pt.value.roundToInt()) ?: return@mapNotNull null
                    TrendPoint(
                        dateMs = pt.date,
                        value = est,
                        secondaryValue = pt.value,
                        label = Instant.ofEpochMilli(pt.date).atZone(zone).toLocalDate().format(shortDateFmt),
                    )
                } to "Estimated from daily RHR & MaxHR (15.3 × MaxHR/RHR)"
            }
            directPts.size == 1 -> {
                listOf(
                    TrendPoint(
                        dateMs = directPts.first().date,
                        value = directPts.first().value,
                        label = Instant.ofEpochMilli(directPts.first().date).atZone(zone).toLocalDate().format(shortDateFmt),
                    ),
                ) to "1 watch reading · log another or sync Health Connect to plot trend"
            }
            headline != null -> {
                listOf(
                    TrendPoint(
                        dateMs = nowMs,
                        value = headline,
                        label = "Today",
                    ),
                ) to "Current estimate · sync daily RHR or log watch VO₂max to build trend"
            }
            else -> emptyList<TrendPoint>() to "Sync Health Connect or log watch VO₂max"
        }

        val deltaVo2 = if (trendPoints.size >= 2) {
            round((trendPoints.last().value - trendPoints.first().value) * 10.0) / 10.0
        } else {
            null
        }

        val cutoff30d = nowMs - 30L * 86_400_000L
        val recent30 = state.history.filter { !it.isFingerSession && it.id != "hist_seed_1" && it.date >= cutoff30d }
        val cardioMin30d = recent30.sumOf { it.cardioMin.coerceAtLeast(0) }
        val vo2Sessions30d = recent30.count {
            val low = it.splitName.lowercase()
            low.contains("vo₂") || low.contains("vo2") || low.contains("hiit")
        }

        return Vo2ProgressSummary(
            headlineVo2Max = headline,
            sourceLabel = sourceLabel,
            sourceCode = sourceCode,
            fitnessTier = classifyVo2FitnessTier(headline, ath.age),
            deltaVo2 = deltaVo2,
            trendPoints = trendPoints,
            trendSourceNote = trendSourceNote,
            hcVo2Max = hcVo2,
            manualVo2Max = manualVo2,
            paceImpliedVo2Max = paceVo2,
            uthHrRatioVo2Max = uthVo2,
            rhrCurrent = effectiveRhr,
            rhrBaseline = baselineRhr,
            hrvCurrent = ath.todayHrv,
            hrvBaseline = ath.baselineHrv,
            cardioMin30d = cardioMin30d,
            vo2Sessions30d = vo2Sessions30d,
            vo2TreadmillKmh = ath.vo2TreadmillKmh,
            zone2TreadmillKmh = ath.zone2TreadmillKmh,
        )
    }

    fun mergeMetricHistory(
        existing: List<MetricTrendPoint>,
        incoming: List<MetricTrendPoint>,
        maxEntries: Int = 36,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<MetricTrendPoint> {
        if (existing.isEmpty() && incoming.isEmpty()) return emptyList()
        val byDay = linkedMapOf<LocalDate, MetricTrendPoint>()
        for (pt in (existing + incoming).filter { it.date > 0L && it.value > 0.0 }.sortedBy { it.date }) {
            val day = Instant.ofEpochMilli(pt.date).atZone(zone).toLocalDate()
            val prev = byDay[day]
            // Prefer direct watch/manual measurements over estimates on the same day
            val ptPriority = when (pt.source) {
                "hc" -> 3
                "manual" -> 2
                else -> 1
            }
            val prevPriority = when (prev?.source) {
                "hc" -> 3
                "manual" -> 2
                else -> 1
            }
            if (prev == null || ptPriority >= prevPriority) {
                byDay[day] = pt
            }
        }
        return byDay.values.sortedBy { it.date }.takeLast(maxEntries)
    }

    /**
     * Builds a concise, structured training digest for Gemini to evaluate multi-week progress
     * and propose concrete, schema-valid training plan changes.
     */
    fun buildProgressAnalysisDigest(
        state: WeightsState,
        snapshot: ProgressSnapshot = computeSnapshot(state),
    ): String {
        val ath = state.athlete
        val freq = snapshot.frequency
        val vo2 = snapshot.vo2
        val finger = snapshot.finger
        val goals = ScienceEngine.normalizeAthleteGoals(ath)
        val climber = ScienceEngine.isClimberAthlete(ath)

        return buildString {
            appendLine("ATHLETE PROFILE:")
            appendLine("- Name: ${ath.name}, Age: ${ath.age}, BW: ${ath.bodyweightKg} kg, Experience: ${ath.experience}")
            appendLine("- Goals: ${goals.joinToString(", ")} | Climber mode: $climber | Cardio goal: ${ath.cardioGoal}")
            appendLine("- Focus areas: ${ath.focusAreas.joinToString(", ").ifBlank { "none" }}")
            appendLine("- Plan schedule: ${ath.daysPerWeek} gym days/wk, ${ath.targetMinutes} min/session | Mesocycle: W${ath.mesocycle.week} (session ${ath.mesocycle.sessionInWeek}, total ${ath.mesocycle.totalCompleted})")
            appendLine("- Favorite stations: ${ath.favoriteStationIds.joinToString(", ").ifBlank { "none" }}")
            appendLine()

            appendLine("GYM WEEKLY FREQUENCY (last 8 weeks, Mon-Sun; excludes home finger/tendon hangs):")
            freq.weeks.forEach { w ->
                appendLine("- ${w.label}: ${w.liftSessions} gym visits (${w.totalSets} sets, ${w.cardioMin}m cardio)")
            }
            appendLine("- 4-week avg: ${freq.avgLiftsPerWeek4w} gym/wk vs target ${freq.targetDaysPerWeek}/wk | Streak: ${freq.activeWeekStreak}w | Total gym: ${freq.totalLiftSessions}")
            appendLine()

            if (climber || finger.totalSessions > 0) {
                appendLine("HOME FINGER & TENDON TRAINING (Beastmaker 2000 — tracked separately, does NOT count as gym):")
                appendLine("- 4-week avg: ${finger.avgSessionsPerWeek4w}/wk | This week: ${finger.thisWeekSessions} | Total: ${finger.totalSessions} (${finger.submaxTotal} submax, ${finger.maxTotal} max)")
                appendLine("- 20mm MVC: 2H ${finger.mvc2HandKg} kg, L ${finger.mvcLeftKg} kg, R ${finger.mvcRightKg} kg | Latest peak: ${finger.latestPeakKg ?: "n/a"} kg (delta ${finger.deltaPeakKg ?: "n/a"} kg)")
                appendLine()
            }

            appendLine("GYM STRENGTH TRENDS BY AREA (e1RM):")
            snapshot.areas.filter { it.areaId != "all" }.forEach { area ->
                val avgStr = area.avgDeltaPct?.let { "${if (it >= 0) "+" else ""}$it%" } ?: "n/a"
                appendLine("- ${area.label} (${area.liftsTracked} lifts, avg $avgStr, ${area.liftsImproving} improving, ${area.liftsStalling} stalling):")
                area.lifts.take(6).forEach { l ->
                    val sign = if (l.deltaPct >= 0) "+" else ""
                    appendLine("  * ${l.stationId} (${l.shortName}): ${l.firstValue} -> ${l.latestValue} ${l.unitLabel} ($sign${l.deltaPct}%, ${l.sessionsCount} logs, ${l.daysSinceLast}d ago, state=${l.progressionState})")
                }
            }
            appendLine()

            appendLine("VO2MAX, CARDIO & RECOVERY:")
            appendLine("- VO2max: ${vo2.headlineVo2Max ?: "unknown"} ml/kg/min (${vo2.sourceLabel}, tier=${vo2.fitnessTier}, trend=${vo2.deltaVo2 ?: "n/a"})")
            appendLine("- RHR: ${vo2.rhrCurrent} bpm (baseline ${vo2.rhrBaseline}) | HRV: ${vo2.hrvCurrent ?: "n/a"} ms (baseline ${vo2.hrvBaseline}) | Sleep 7d avg: ${ath.sleepAvg7d ?: ath.sleepHours ?: "n/a"} h")
            appendLine("- Last 30d cardio: ${vo2.cardioMin30d} min (${vo2.vo2Sessions30d} VO2 sessions) | Treadmill VO2 pace: ${vo2.vo2TreadmillKmh} km/h, Zone2: ${vo2.zone2TreadmillKmh} km/h")
            appendLine("- Recent climbing 72h: ${ath.climbingMin72h} min | Joint flags: ${ath.jointFlags.keys.joinToString(", ").ifBlank { "none" }}")
            appendLine()

            appendLine("VALID OPTIONS FOR PROPOSALS:")
            appendLine("- goals: max_strength, hypertrophy, body_focus, fat_loss, endurance")
            appendLine("- focusAreas: pull, push, legs, glutes, core, arms, posture")
            appendLine("- cardioGoal: cardio_health, fat_burn, minimal")
            appendLine("- daysPerWeek: 2..6 | targetMinutes: 25..90")
            appendLine("- Sample lift station IDs: " + FloorCatalog.GYM_MACHINES.filter { it.loadType != "cardio" }.joinToString(", ") { "${it.id}(${it.shortName})" })
        }
    }

    /**
     * Deterministic local coach report used when no Gemini API key is configured (or as offline fallback).
     * Produces concrete, toggleable [PlanChangeProposal] items backed by real metrics.
     */
    fun buildOfflineProgressReport(
        state: WeightsState,
        snapshot: ProgressSnapshot = computeSnapshot(state),
        nowMs: Long = System.currentTimeMillis(),
    ): AiProgressReport {
        val ath = state.athlete
        val freq = snapshot.frequency
        val vo2 = snapshot.vo2
        val allArea = snapshot.areas.firstOrNull { it.areaId == "all" }
        val pullArea = snapshot.areas.firstOrNull { it.areaId == "pull" }
        val pushArea = snapshot.areas.firstOrNull { it.areaId == "push" }
        val legsArea = snapshot.areas.firstOrNull { it.areaId == "legs" }
        val postArea = snapshot.areas.firstOrNull { it.areaId == "posterior" }

        val wins = mutableListOf<String>()
        val watchouts = mutableListOf<String>()
        val proposals = mutableListOf<PlanChangeProposal>()

        if (allArea?.avgDeltaPct != null && allArea.avgDeltaPct > 1.0) {
            wins += "Overall strength up +${allArea.avgDeltaPct}% across ${allArea.liftsTracked} tracked lifts (${allArea.liftsImproving} progressing)."
        }
        val bestArea = snapshot.areas
            .filter { it.areaId != "all" && (it.avgDeltaPct ?: -999.0) > 2.0 }
            .maxByOrNull { it.avgDeltaPct ?: 0.0 }
        if (bestArea != null) {
            wins += "${bestArea.label} is your standout area (+${bestArea.avgDeltaPct}% avg e1RM)."
        }
        if (freq.activeWeekStreak >= 2) {
            wins += "Consistent ${freq.activeWeekStreak}-week gym streak (${freq.avgLiftsPerWeek4w} lifts/wk avg)."
        }
        if (wins.isEmpty()) {
            wins += "Logged ${freq.totalLiftSessions} gym sessions so far — solid foundation for progression tracking."
        }

        // 1. Frequency vs target mismatch
        if (freq.totalLiftSessions >= 4 && freq.avgLiftsPerWeek4w < ath.daysPerWeek - 0.7 && ath.daysPerWeek > 2) {
            val realisticDays = freq.avgLiftsPerWeek4w.roundToInt().coerceIn(2, ath.daysPerWeek - 1)
            watchouts += "Averaging ${freq.avgLiftsPerWeek4w} gym days/wk vs ${ath.daysPerWeek}/wk target — mesocycle weeks may stretch too long."
            proposals += PlanChangeProposal(
                id = "prop_freq_match",
                title = "Match weekly target to $realisticDays days/wk",
                reason = "Aligning mesocycle progression to your real cadence (${freq.avgLiftsPerWeek4w}/wk) prevents stalled week transitions.",
                category = "schedule",
                diffLabel = "${ath.daysPerWeek}d/wk → ${realisticDays}d/wk",
                daysPerWeek = realisticDays,
            )
        } else if (freq.avgLiftsPerWeek4w > ath.daysPerWeek + 0.6 && ath.daysPerWeek < 5) {
            val bumped = (ath.daysPerWeek + 1).coerceAtMost(5)
            proposals += PlanChangeProposal(
                id = "prop_freq_up",
                title = "Raise weekly target to $bumped days/wk",
                reason = "You're averaging ${freq.avgLiftsPerWeek4w} sessions/wk — bumping the schedule spreads volume better.",
                category = "schedule",
                diffLabel = "${ath.daysPerWeek}d/wk → ${bumped}d/wk",
                daysPerWeek = bumped,
            )
        }

        // 2. Under-trained or lagging muscle area -> focus area tweak
        val pushStalling = (pushArea?.liftsStalling ?: 0) >= 1 && (pushArea?.avgDeltaPct ?: 0.0) < 2.0
        val postLow = (postArea?.liftsTracked ?: 0) <= 1 || (postArea?.avgDeltaPct ?: 0.0) < 1.0
        if (pushStalling && "push" !in ath.focusAreas) {
            watchouts += "Push lifts are lagging (${pushArea?.liftsStalling ?: 0} stalling / eased recently)."
            val nextFocus = (ath.focusAreas + "push").distinct().take(3)
            proposals += PlanChangeProposal(
                id = "prop_focus_push",
                title = "Add Push to Focus Areas",
                reason = "Gives pressing movements +1 working set priority to break through the current plateau.",
                category = "focus",
                diffLabel = "${ath.focusAreas.joinToString(", ").ifBlank { "None" }} → ${nextFocus.joinToString(", ")}",
                focusAreas = nextFocus,
            )
        } else if (postLow && "glutes" !in ath.focusAreas && "legs" !in ath.focusAreas) {
            watchouts += "Posterior chain / glutes have lighter recent progression compared to upper body."
            val nextFocus = (ath.focusAreas + "glutes").distinct().take(3)
            proposals += PlanChangeProposal(
                id = "prop_focus_glutes",
                title = "Add Glutes & Posterior focus",
                reason = "Balances upper-body pulling volume with stronger hip-hinge & posterior-chain progression.",
                category = "focus",
                diffLabel = "${ath.focusAreas.joinToString(", ").ifBlank { "None" }} → ${nextFocus.joinToString(", ")}",
                focusAreas = nextFocus,
            )
        }

        // 3. VO2max & cardio deficit
        if (vo2.cardioMin30d < 40 || (vo2.vo2Sessions30d == 0 && ath.cardioGoal != "cardio_health")) {
            watchouts += "Cardio volume is low (${vo2.cardioMin30d} min in 30d; ${vo2.vo2Sessions30d} VO₂max sessions)."
            if (ath.cardioGoal != "cardio_health") {
                proposals += PlanChangeProposal(
                    id = "prop_cardio_vo2",
                    title = "Enable VO₂max & Cardio Health finisher",
                    reason = "Schedules structured 4×3 min Norwegian intervals & Zone 2 blocks to raise VO₂max.",
                    category = "cardio",
                    diffLabel = "${ath.cardioGoal} → cardio_health",
                    cardioGoal = "cardio_health",
                )
            } else if (ath.targetMinutes < 55) {
                proposals += PlanChangeProposal(
                    id = "prop_time_cardio",
                    title = "Extend session budget to 60 min",
                    reason = "Leaves room for full strength sets plus a 12–15 min VO₂max / Zone 2 finisher.",
                    category = "schedule",
                    diffLabel = "${ath.targetMinutes}m → 60m",
                    targetMinutes = 60,
                )
            }
        }

        // 4. Chronic sleep / recovery check
        val sleepAvg = ath.sleepAvg7d ?: ath.sleepHours
        val curMeso = ScienceEngine.getMesocyclePhase(ath)
        if (sleepAvg != null && sleepAvg < 6.2) {
            watchouts += "7-day sleep average is low (${ScienceEngine.formatKgNumber(sleepAvg)}h) — watch cumulative fatigue."
            if (!curMeso.deload && ath.mesocycle.week >= 3 && (pullArea?.liftsStalling ?: 0) + (pushArea?.liftsStalling ?: 0) >= 2) {
                proposals += PlanChangeProposal(
                    id = "prop_deload_now",
                    title = "Take a 1-week Recovery Deload",
                    reason = "Low sleep (${ScienceEngine.formatKgNumber(sleepAvg)}h) plus stalling lifts point to accumulated fatigue.",
                    category = "recovery",
                    diffLabel = "W${ath.mesocycle.week} → Deload W4",
                    triggerDeload = true,
                )
            }
        }

        val score = 78 +
            (if ((allArea?.avgDeltaPct ?: 0.0) >= 5.0) 10 else if ((allArea?.avgDeltaPct ?: 0.0) > 0.0) 5 else 0) +
            (if (freq.avgLiftsPerWeek4w >= ath.daysPerWeek - 0.4) 7 else 0) +
            (if (vo2.cardioMin30d >= 45) 5 else 0) -
            (if (sleepAvg != null && sleepAvg < 6.0) 5 else 0)
        val grade = when {
            score >= 93 -> "A"
            score >= 88 -> "A-"
            score >= 82 -> "B+"
            score >= 76 -> "B"
            else -> "B-"
        }

        val headline = when {
            (allArea?.avgDeltaPct ?: 0.0) >= 5.0 && watchouts.isNotEmpty() ->
                "Strong strength gains (+${allArea?.avgDeltaPct}%) with ${watchouts.size} easy upgrade${if (watchouts.size == 1) "" else "s"}"
            (allArea?.avgDeltaPct ?: 0.0) > 0.0 ->
                "Steady progression (+${allArea?.avgDeltaPct}%) across ${allArea?.liftsTracked ?: 0} lifts"
            else ->
                "Solid early base — ${freq.totalLiftSessions} workouts logged"
        }

        val summary = buildString {
            append("You averaged ${freq.avgLiftsPerWeek4w} gym sessions/week (target ${freq.targetDaysPerWeek}/wk)")
            if (vo2.headlineVo2Max != null) {
                append(" with an estimated VO₂max of ${ScienceEngine.formatKgNumber(vo2.headlineVo2Max)} (${vo2.fitnessTier}). ")
            } else {
                append(". ")
            }
            if (proposals.isNotEmpty()) {
                append("Review the ${proposals.size} suggested plan adjustments below and tap Apply on any you want.")
            } else {
                append("Your schedule, focus areas, and cardio balance look well-calibrated — keep progressing!")
            }
        }

        return AiProgressReport(
            headline = headline,
            grade = grade,
            summary = summary,
            wins = wins.take(3),
            watchouts = watchouts.take(3),
            proposals = proposals.take(4),
            fromGemini = false,
            generatedAtMs = nowMs,
        )
    }

    /**
     * Applies one or more accepted [PlanChangeProposal] items cleanly to [WeightsState], updating
     * [AthleteProfile] and rebuilding today's session while preserving any in-progress sets.
     */
    fun applyPlanProposals(
        state: WeightsState,
        proposals: List<PlanChangeProposal>,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<WeightsState, List<String>> {
        if (proposals.isEmpty()) return state to emptyList()
        val validFocusIds = ScienceEngine.FOCUS_AREAS.map { it.id }.toSet()
        val validGoalIds = ScienceEngine.GOAL_PROFILES.keys
        val validCardioGoals = setOf("cardio_health", "fat_burn", "minimal")

        var ath = state.athlete
        var todayAdd = emptyList<String>()
        var todayRemove = emptyList<String>()
        val appliedNotes = mutableListOf<String>()

        for (p in proposals) {
            p.daysPerWeek?.takeIf { it in 2..6 }?.let { d ->
                if (d != ath.daysPerWeek) {
                    ath = ath.copy(daysPerWeek = d)
                    appliedNotes += "${d}d/wk"
                }
            }
            p.targetMinutes?.takeIf { it in PlannerEngine.MIN_SESSION_MIN..PlannerEngine.MAX_SESSION_MIN }?.let { m ->
                if (m != ath.targetMinutes) {
                    ath = ath.copy(targetMinutes = m)
                    appliedNotes += "${m} min"
                }
            }
            p.focusAreas?.map { it.trim().lowercase() }?.filter { it in validFocusIds }?.distinct()?.take(3)?.let { f ->
                if (f != ath.focusAreas) {
                    ath = ath.copy(focusAreas = f)
                    appliedNotes += "Focus: ${f.joinToString(", ")}"
                }
            }
            p.cardioGoal?.trim()?.lowercase()?.takeIf { it in validCardioGoals }?.let { cg ->
                if (cg != ath.cardioGoal) {
                    ath = ath.copy(cardioGoal = cg)
                    appliedNotes += "Cardio: $cg"
                }
            }
            p.goals?.map { it.trim().lowercase() }?.filter { it in validGoalIds }?.distinct()?.take(2)?.takeIf { it.isNotEmpty() }?.let { g ->
                if (g != ath.goals) {
                    ath = ath.copy(goals = g, goal = ScienceEngine.derivePrimaryGoalId(g))
                    appliedNotes += "Goal: ${g.joinToString("+")}"
                }
            }
            val validFavAdd = p.addFavoriteStationIds.filter { FloorCatalog.getMachineById(it) != null }
            val validFavRem = p.removeFavoriteStationIds.toSet()
            if (validFavAdd.isNotEmpty() || validFavRem.isNotEmpty()) {
                val nextFavs = ((ath.favoriteStationIds - validFavRem) + validFavAdd).distinct()
                if (nextFavs != ath.favoriteStationIds) {
                    ath = ath.copy(favoriteStationIds = nextFavs)
                    if (validFavAdd.isNotEmpty()) {
                        appliedNotes += "Fav +${validFavAdd.mapNotNull { FloorCatalog.getMachineById(it)?.shortName }.joinToString(", ")}"
                    }
                }
            }
            p.vo2TreadmillKmh?.takeIf { it in 6.0..22.0 }?.let { kmh ->
                val clean = round(kmh * 2.0) / 2.0
                ath = ath.copy(vo2TreadmillKmh = clean)
                appliedNotes += "VO₂ pace ${ScienceEngine.formatKgNumber(clean)} km/h"
            }
            p.zone2TreadmillKmh?.takeIf { it in 4.5..16.0 }?.let { kmh ->
                val clean = round(kmh * 2.0) / 2.0
                ath = ath.copy(zone2TreadmillKmh = clean)
                appliedNotes += "Z2 pace ${ScienceEngine.formatKgNumber(clean)} km/h"
            }
            if (p.skipDeload) {
                val curMeso = ScienceEngine.getMesocyclePhase(ath)
                if (curMeso.deload) {
                    val nextWeek = (curMeso.week % curMeso.totalWeeks) + 1
                    ath = ath.copy(mesocycle = ath.mesocycle.copy(week = nextWeek, sessionInWeek = 1))
                    appliedNotes += "Skipped deload → W$nextWeek"
                }
            } else if (p.triggerDeload) {
                val curMeso = ScienceEngine.getMesocyclePhase(ath)
                if (!curMeso.deload) {
                    val deloadWeek = if (curMeso.totalWeeks == 8) 4 else 5
                    ath = ath.copy(mesocycle = ath.mesocycle.copy(week = deloadWeek, sessionInWeek = 1))
                    appliedNotes += "Switched to Deload W$deloadWeek"
                }
            }
            todayAdd = (todayAdd + p.todayAddStations.filter { FloorCatalog.getMachineById(it) != null }).distinct()
            todayRemove = (todayRemove + p.todayRemoveStations.filter { FloorCatalog.getMachineById(it) != null }).distinct()
        }

        var nextState = state.copy(athlete = ath)
        val curSess = nextState.activeSession
        if (curSess != null && curSess.phase != "summary") {
            val baseTweaks = curSess.tweaks.copy(
                durationMin = if (proposals.any { it.targetMinutes != null }) null else curSess.tweaks.durationMin,
                addedStationIds = (curSess.tweaks.addedStationIds + todayAdd - todayRemove.toSet()).distinct(),
                removedStationIds = (curSess.tweaks.removedStationIds + todayRemove - todayAdd.toSet()).distinct(),
            )
            val rebuilt = PlannerEngine.rebuildPreservingProgress(nextState, baseTweaks, nowMs = nowMs)
            nextState = nextState.copy(activeSession = rebuilt)
        }
        return nextState to appliedNotes.distinct()
    }
}
