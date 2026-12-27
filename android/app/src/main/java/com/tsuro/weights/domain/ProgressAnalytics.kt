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

data class Zone2WeekBucket(
    val weekStartMs: Long,
    val label: String,
    val zone2Min: Int,
    val outsideZone2Min: Int,
    val gymZone2Min: Int,
    val vo2Sessions: Int,
    val sessionsCount: Int,
    val isCurrentWeek: Boolean,
)

data class Zone2ProgressSummary(
    val weeks: List<Zone2WeekBucket>,
    val weeklyTargetMin: Int,
    val thisWeekZone2Min: Int,
    val thisWeekVo2Sessions: Int,
    val avgZone2MinPerWeek4w: Int,
    val activeWeekStreak: Int,
    val totalZone2Min8w: Int,
    val outsideCardioCount8w: Int,
    val z2MinBpm: Int,
    val z2MaxBpm: Int,
    val rhrTrendPoints: List<TrendPoint>,
    val rhrDeltaBpm: Double?,
    val efficiencyPoints: List<TrendPoint>,
    val latestEfficiencyKmh: Double?,
    val deltaEfficiencyKmh: Double?,
    val recentLogs: List<com.tsuro.weights.model.CardioSessionLog>,
)

data class ProgressSnapshot(
    val generatedAtMs: Long,
    val frequency: WeeklyFrequencySummary,
    val areas: List<AreaProgressSummary>,
    val vo2: Vo2ProgressSummary,
    val finger: FingerProgressSummary,
    val zone2: Zone2ProgressSummary,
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
        "vert_pull", "horiz_pull", "elbow_flex", "rear_delt", "scapular" -> "pull"
        "horiz_push", "vert_push", "elbow_ext", "lat_delt", "pec_fly", "lateral_raise" -> "push"
        "squat", "knee_ext", "calf", "hip_abd", "hip_add" -> "legs"
        "hinge", "knee_flex" -> "posterior"
        "core" -> "core"
        else -> "pull"
    }

    /**
     * Filters out legacy corrupted pre-tare / impossible seed points (e.g., Smith, 45° Sled Leg Press, or
     * legacy plate-loaded Hip Thrust seeds), drops leading orphan onboarding seeds that predate the
     * athlete's real logged workouts, reconciles non-deload sessions against actual logged weights/reps
     * at a consistent RIR = 2 reference (immune to legacy seed-decay pollution and W4 RIR shifts), and
     * collapses same-day duplicates.
     */
    fun sanitizeLiftHistory(
        machine: GymMachine,
        record: LiftRecord,
        zone: ZoneId = ZoneId.systemDefault(),
        workoutHistory: List<com.tsuro.weights.model.WorkoutHistoryEntry> = emptyList(),
        allLifts: Map<String, LiftRecord> = emptyMap(),
    ): List<LiftHistoryPoint> {
        if (!record.calibrated && record.history.isEmpty()) return emptyList()
        val minPlausibleE1rm = if (machine.tareKg > 0.0) machine.tareKg * 0.95 else 1.0

        val realGymHistory = workoutHistory.filter { !it.isFingerSession && it.id != "hist_seed_1" }

        // Index real logged highlights for this machine by local day so we can repair seed-polluted
        // or RIR-shifted points and recognize which timestamps correspond to genuine workouts.
        data class ObservedSession(
            val dateMs: Long,
            val weightKg: Double,
            val stdE1rm: Double,
            val isDeload: Boolean,
        )
        val observedByDay = linkedMapOf<LocalDate, ObservedSession>()
        val realWorkoutTimes = mutableListOf<Long>()
        for (entry in realGymHistory.sortedBy { it.date }) {
            realWorkoutTimes += entry.date
            val isDeload = entry.mesoName.contains("Deload", ignoreCase = true)
            for (hl in entry.highlights) {
                val parsed = PlannerEngine.parseHighlightForEdit(hl, allLifts)
                if (parsed.stationId != machine.id || parsed.isBodyweight || parsed.reps.isEmpty()) continue
                val totalKg = ScienceEngine.totalMechanicalKg(machine, parsed.weightKg)
                if (totalKg <= 0.5) continue
                val sortedE1rms = parsed.reps.map { reps ->
                    ScienceEngine.estimate1RM(totalKg, reps.coerceAtLeast(1), rir = 2)
                }.sorted()
                val mid = sortedE1rms.size / 2
                val medE1rm = if (sortedE1rms.size % 2 == 0) {
                    round(((sortedE1rms[mid - 1] + sortedE1rms[mid]) / 2.0) * 100.0) / 100.0
                } else {
                    sortedE1rms[mid]
                }
                if (medE1rm >= minPlausibleE1rm) {
                    val day = Instant.ofEpochMilli(entry.date).atZone(zone).toLocalDate()
                    observedByDay[day] = ObservedSession(
                        dateMs = entry.date,
                        weightKg = parsed.weightKg,
                        stdE1rm = medE1rm,
                        isDeload = isDeload,
                    )
                }
            }
        }

        val raw = mutableListOf<LiftHistoryPoint>()
        for (pt in record.history) {
            if (pt.date <= 0L || pt.e1rm < minPlausibleE1rm) continue
            val totalKg = ScienceEngine.totalMechanicalKg(machine, pt.weightKg)
            // Epley with clamped effReps <= 25 caps at 1.833x total load; anything > 1.90x is a legacy seed/schema mismatch.
            if (totalKg > 0.5 && pt.e1rm > totalKg * 1.90) continue
            raw += pt
        }
        if (record.calibrated && record.e1rm >= minPlausibleE1rm && record.lastAt > 0L) {
            val alreadyHasLatest = raw.any { abs(it.date - record.lastAt) < 12 * 3_600_000L }
            val totalKg = ScienceEngine.totalMechanicalKg(machine, record.lastWorkingKg)
            if (!alreadyHasLatest && (totalKg <= 0.5 || record.e1rm <= totalKg * 1.90)) {
                raw += LiftHistoryPoint(
                    date = record.lastAt,
                    e1rm = record.e1rm,
                    weightKg = record.lastWorkingKg,
                    discounted = false,
                )
            }
        }

        val sortedRaw = raw.sortedBy { it.date }
        // Drop leading orphan onboarding seed points (e.g., Dec 1 / Dec 3 seeds stamped by buildSeedLifts
        // right around initial onboarding with no matching real workout) without ever dropping older points
        // when workout history is truncated or lacks per-lift highlights.
        val earliestRealWorkoutMs = realWorkoutTimes.minOrNull()
        val filteredRaw = if (observedByDay.isNotEmpty() && earliestRealWorkoutMs != null) {
            fun matchesRealWorkout(ts: Long): Boolean {
                val day = Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()
                return observedByDay.containsKey(day) ||
                    realWorkoutTimes.any { abs(it - ts) <= 18 * 3_600_000L }
            }
            fun inOnboardingSeedWindow(ts: Long): Boolean =
                ts in (earliestRealWorkoutMs - 7 * 86_400_000L)..(earliestRealWorkoutMs + 4 * 86_400_000L)
            sortedRaw.dropWhile { pt -> !matchesRealWorkout(pt.date) && inOnboardingSeedWindow(pt.date) }
        } else {
            sortedRaw
        }

        val byDay = linkedMapOf<LocalDate, LiftHistoryPoint>()
        for (pt in filteredRaw) {
            val day = Instant.ofEpochMilli(pt.date).atZone(zone).toLocalDate()
            val obs = observedByDay[day]
            val reconciled = if (obs != null && !obs.isDeload && !pt.discounted) {
                pt.copy(e1rm = obs.stdE1rm, weightKg = obs.weightKg)
            } else {
                pt
            }
            byDay[day] = reconciled
        }
        // If any real non-deload workout highlight wasn't captured in record.history (e.g., dropped above
        // because its stored e1rm was corrupted by a legacy seed), include its clean observed point!
        for ((day, obs) in observedByDay) {
            if (!obs.isDeload && !byDay.containsKey(day)) {
                byDay[day] = LiftHistoryPoint(
                    date = obs.dateMs,
                    e1rm = obs.stdE1rm,
                    weightKg = obs.weightKg,
                    discounted = false,
                )
            }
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
        val zone2 = computeZone2Summary(state, nowMs, zone)
        return ProgressSnapshot(
            generatedAtMs = nowMs,
            frequency = frequency,
            areas = areas,
            vo2 = vo2,
            finger = finger,
            zone2 = zone2,
        )
    }

    /**
     * Unifies standalone Zone 2 logs (`athlete.zone2Logs`), imported Health Connect outside cardio
     * (`wearable.googleHealthSummary.recentCardioSessions`), and gym-day cardio finishers from
     * `state.history`, deduplicating overlapping timestamps within ±20 min.
     */
    fun collectUnifiedCardioLogs(
        state: WeightsState,
    ): List<com.tsuro.weights.model.CardioSessionLog> {
        val tombstones = state.deletedHistoryIds.toSet()
        val appLogs = state.athlete.zone2Logs.filter { it.date > 0L && (it.id.isBlank() || it.id !in tombstones) }
        val hcLogs = state.wearable.googleHealthSummary?.recentCardioSessions
            ?.filter { it.date > 0L && (it.id.isBlank() || it.id !in tombstones) }
            .orEmpty()
        val gymFinishers = state.history
            .filter { !it.isFingerSession && it.id != "hist_seed_1" && it.date > 0L && it.cardioMin >= 5 }
            .map { h ->
                val lower = h.splitName.lowercase()
                val isVo2 = lower.contains("vo₂") || lower.contains("vo2") || lower.contains("hiit")
                com.tsuro.weights.model.CardioSessionLog(
                    id = "gym_${h.id}",
                    date = h.date,
                    durationMin = h.cardioMin,
                    zone2Min = if (isVo2) 0 else h.cardioMin,
                    vo2Min = if (isVo2) max(6, (h.cardioMin * 0.55).roundToInt()) else 0,
                    modality = "treadmill",
                    label = if (isVo2) "Gym VO₂max Intervals" else "Gym Zone 2 Finisher",
                    source = "gym_finisher",
                    avgBpm = h.avgBpm,
                    peakBpm = h.peakBpm,
                )
            }

        // Priority: standalone app logs > gym finishers > HC imports (so HC never double-counts Weights sessions)
        val combined = mutableListOf<com.tsuro.weights.model.CardioSessionLog>()
        for (log in (appLogs.sortedByDescending { it.date } + gymFinishers.sortedByDescending { it.date } + hcLogs.sortedByDescending { it.date })) {
            val dup = combined.any { ex ->
                (log.id.isNotBlank() && ex.id == log.id) ||
                    abs(ex.date - log.date) < 20 * 60_000L
            }
            if (!dup) combined += log
        }
        return combined.sortedByDescending { it.date }
    }

    fun computeZone2Summary(
        state: WeightsState,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Zone2ProgressSummary {
        val ath = state.athlete
        val rhr = ath.baselineRhr.coerceIn(38, 105)
        val mhr = max(rhr + 45, ath.maxHr)
        val hrr = (mhr - rhr).toDouble()
        val z2MinBpm = (rhr + 0.60 * hrr).roundToInt()
        val z2MaxBpm = (rhr + 0.70 * hrr).roundToInt()
        val z2MidBpm = (z2MinBpm + z2MaxBpm) / 2.0
        val weeklyTarget = ath.weeklyZone2TargetMin.coerceIn(0, 360)

        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val logs = collectUnifiedCardioLogs(state)

        val buckets = (7 downTo 0).map { weeksAgo ->
            val wkStart = thisMonday.minusWeeks(weeksAgo.toLong())
            val wkEnd = wkStart.plusWeeks(1)
            val startMs = wkStart.atStartOfDay(zone).toInstant().toEpochMilli()
            val endMs = wkEnd.atStartOfDay(zone).toInstant().toEpochMilli()
            val inWeek = logs.filter { it.date in startMs until endMs }
            val outsideZ2 = inWeek.filter { it.source != "gym_finisher" }.sumOf { it.zone2Min.coerceAtLeast(0) }
            val gymZ2 = inWeek.filter { it.source == "gym_finisher" }.sumOf { it.zone2Min.coerceAtLeast(0) }
            val vo2Sessions = inWeek.count { it.vo2Min >= 5 }
            Zone2WeekBucket(
                weekStartMs = startMs,
                label = if (weeksAgo == 0) "Now" else wkStart.format(shortDateFmt),
                zone2Min = outsideZ2 + gymZ2,
                outsideZone2Min = outsideZ2,
                gymZone2Min = gymZ2,
                vo2Sessions = vo2Sessions,
                sessionsCount = inWeek.count { it.zone2Min > 0 || it.vo2Min > 0 },
                isCurrentWeek = weeksAgo == 0,
            )
        }

        val last4 = buckets.takeLast(4)
        val firstActive = last4.indexOfFirst { it.zone2Min > 0 }
        val activeWindow = if (firstActive >= 0) last4.drop(firstActive) else emptyList()
        val avg4w = if (activeWindow.isEmpty()) 0 else (activeWindow.sumOf { it.zone2Min }.toDouble() / activeWindow.size).roundToInt()

        val streakThreshold = if (weeklyTarget > 0) max(45, (weeklyTarget * 0.75).roundToInt()) else 60
        var streak = 0
        val rev = buckets.reversed()
        val startIdx = if (rev.firstOrNull()?.zone2Min ?: 0 >= streakThreshold) 0 else 1
        for (i in startIdx until rev.size) {
            if (rev[i].zone2Min >= streakThreshold) streak++ else break
        }

        val window8wStart = thisMonday.minusWeeks(7).atStartOfDay(zone).toInstant().toEpochMilli()
        val outside8w = logs.count { it.date >= window8wStart && it.source != "gym_finisher" && (it.zone2Min > 0 || it.vo2Min > 0) }

        // Pair RHR history (last 30 readings) so user sees weekly Zone 2 -> dropping RHR directly
        val mergedRhr = mergeMetricHistory(
            ath.rhrHistory,
            state.wearable.googleHealthSummary?.rhrHistory.orEmpty(),
            maxEntries = 36,
            zone = zone,
        )
        val rhrPts = mergedRhr.map { pt ->
            TrendPoint(
                dateMs = pt.date,
                value = round(pt.value * 10.0) / 10.0,
                label = Instant.ofEpochMilli(pt.date).atZone(zone).toLocalDate().format(shortDateFmt),
            )
        }
        val rhrDelta = if (rhrPts.size >= 4) {
            val earlyAvg = rhrPts.take(min(4, rhrPts.size / 2)).map { it.value }.average()
            val recentAvg = rhrPts.takeLast(min(4, rhrPts.size / 2)).map { it.value }.average()
            round((recentAvg - earlyAvg) * 10.0) / 10.0
        } else if (rhrPts.size >= 2) {
            round((rhrPts.last().value - rhrPts.first().value) * 10.0) / 10.0
        } else {
            null
        }

        // Aerobic efficiency curve: speed (km/h) normalized to Zone 2 midpoint HR
        val effPts = logs
            .filter { it.date > 0L && (it.efficiencyKmh != null || (it.avgKmh != null && it.avgBpm != null && it.avgBpm in 90..190)) }
            .sortedBy { it.date }
            .map { log ->
                val eff = log.efficiencyKmh ?: round((log.avgKmh!! * (z2MidBpm / log.avgBpm!!.toDouble())) * 100.0) / 100.0
                TrendPoint(
                    dateMs = log.date,
                    value = eff,
                    label = Instant.ofEpochMilli(log.date).atZone(zone).toLocalDate().format(shortDateFmt),
                )
            }
            .takeLast(20)
        val latestEff = effPts.lastOrNull()?.value
        val deltaEff = if (effPts.size >= 2) round((effPts.last().value - effPts.first().value) * 100.0) / 100.0 else null

        return Zone2ProgressSummary(
            weeks = buckets,
            weeklyTargetMin = weeklyTarget,
            thisWeekZone2Min = buckets.lastOrNull()?.zone2Min ?: 0,
            thisWeekVo2Sessions = buckets.lastOrNull()?.vo2Sessions ?: 0,
            avgZone2MinPerWeek4w = avg4w,
            activeWeekStreak = streak,
            totalZone2Min8w = buckets.sumOf { it.zone2Min },
            outsideCardioCount8w = outside8w,
            z2MinBpm = z2MinBpm,
            z2MaxBpm = z2MaxBpm,
            rhrTrendPoints = rhrPts,
            rhrDeltaBpm = rhrDelta,
            efficiencyPoints = effPts,
            latestEfficiencyKmh = latestEff,
            deltaEfficiencyKmh = deltaEff,
            recentLogs = logs.take(40),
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
            val maxCount = inWeek.count { HangboardEngine.PROTOCOLS[it.protocolId]?.isMax == true || it.protocolId.startsWith("max") }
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

        // Plot comparable protocols only: prefer 100% 20mm peak_test logs (never mix 100% peak tests with
        // 88% / 14mm max_2hand work sets or 45% submax logs on the same trend line).
        val peakTestLogs = logs
            .filter { it.protocolId == "peak_test" && (it.peak2HandKg ?: 0.0) > 1.0 }
            .sortedBy { it.date }
        val max2HandOnlyLogs = logs
            .filter { it.protocolId == "max_2hand" && (it.peak2HandKg ?: 0.0) > 1.0 }
            .sortedBy { it.date }
        val forceLogs = when {
            peakTestLogs.isNotEmpty() -> peakTestLogs
            max2HandOnlyLogs.isNotEmpty() -> max2HandOnlyLogs
            else -> logs.filter { it.protocolId == "submax_daily" && (it.peak2HandKg ?: 0.0) > 1.0 }.sortedBy { it.date }
        }
        val peakPoints = forceLogs.map { log ->
            val peak = round((log.peak2HandKg ?: 0.0) * 10.0) / 10.0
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
        val maxTotal = logs.count { HangboardEngine.PROTOCOLS[it.protocolId]?.isMax == true || it.protocolId.startsWith("max") }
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
        val unitMult = if (unit == "lb") 2.20462 else 1.0
        val allSeries = mutableListOf<LiftProgressSeries>()

        for ((stationId, record) in state.athlete.lifts) {
            val machine = FloorCatalog.getMachineById(stationId) ?: continue
            if (machine.loadType == "cardio" || machine.loadType == "bodyweight") continue
            val clean = sanitizeLiftHistory(machine, record, zone, state.history, state.athlete.lifts)
            if (clean.isEmpty()) continue
            val points = clean.map { pt ->
                TrendPoint(
                    dateMs = pt.date,
                    value = round(pt.e1rm * unitMult * 10.0) / 10.0,
                    secondaryValue = round(pt.weightKg * unitMult * 10.0) / 10.0,
                    label = Instant.ofEpochMilli(pt.date).atZone(zone).toLocalDate().format(shortDateFmt),
                )
            }
            val first = points.first().value
            val latest = points.last().value
            val delta = round((latest - first) * 10.0) / 10.0
            val pct = if (first > 0.1) round(((latest - first) / first) * 1000.0) / 10.0 else 0.0
            val lastAt = points.last().dateMs
            val daysSince = ((nowMs - lastAt) / 86_400_000L).toInt().coerceAtLeast(0)
            val baseLoad = ScienceEngine.formatSetLoadDisplay(machine, record.lastWorkingKg, unit)
            val repSuffix = record.lastReps.filter { it > 0 }.takeIf { it.isNotEmpty() }?.let { reps ->
                val lo = reps.min()
                val hi = reps.max()
                if (lo == hi) " × $lo" else " × $lo–$hi"
            }.orEmpty()
            allSeries += LiftProgressSeries(
                stationId = stationId,
                name = machine.name,
                shortName = machine.shortName,
                areaId = mapMovementToArea(machine.movement),
                unitLabel = "e1RM $unit",
                points = points,
                firstValue = first,
                latestValue = latest,
                deltaValue = delta,
                deltaPct = pct,
                latestWorkingDisplay = baseLoad + repSuffix,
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
            val stalling = multiPoint.count { it.progressionState == "step_down" || it.deltaPct <= -1.0 }
            val improving = multiPoint.count {
                it.progressionState != "step_down" && it.deltaPct > -1.0 && (it.deltaPct >= 1.5 || it.progressionState == "step_up")
            }
            AreaProgressSummary(
                areaId = areaId,
                label = label,
                lifts = sortedLifts,
                compositePoints = composite,
                avgDeltaPct = avgDeltaPct,
                liftsTracked = sortedLifts.size,
                liftsImproving = improving,
                liftsStalling = stalling,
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
        val maxHr = ath.maxHr.takeIf { it in 140..220 } ?: ScienceEngine.estimateMaxHrFromAge(ath.age)

        val mergedVo2 = mergeMetricHistory(
            ath.vo2History,
            hcSummary?.vo2MaxHistory.orEmpty(),
        )
        val mergedRhr = mergeMetricHistory(
            ath.rhrHistory,
            hcSummary?.rhrHistory.orEmpty(),
        )

        val directPts = mergedVo2.filter { it.source == "hc" || it.source == "manual" }
        val latestDirect = directPts.lastOrNull()
        val hcFallback = hcSummary?.vo2Max?.takeIf { it in 18.0..95.0 }
        val manualFallback = ath.vo2Max?.takeIf { it in 18.0..95.0 }
        val paceVo2 = computeTreadmillPaceVo2Max(ath.vo2TreadmillKmh)
        val uthVo2 = computeUthVo2Max(maxHr, effectiveRhr)

        val (headline, sourceLabel, sourceCode) = when {
            latestDirect != null -> Triple(
                latestDirect.value,
                if (latestDirect.source == "hc") "Health Connect" else "Watch (logged)",
                latestDirect.source,
            )
            hcFallback != null -> Triple(hcFallback, "Health Connect", "hc")
            manualFallback != null -> Triple(manualFallback, "Watch (logged)", "manual")
            paceVo2 != null -> Triple(paceVo2, "VO₂ treadmill pace", "pace")
            uthVo2 != null -> Triple(uthVo2, "RHR / MaxHR est.", "rhr")
            else -> Triple(null, "Not measured", "none")
        }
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
            directPts.size == 1 -> {
                listOf(
                    TrendPoint(
                        dateMs = directPts.first().date,
                        value = directPts.first().value,
                        label = Instant.ofEpochMilli(directPts.first().date).atZone(zone).toLocalDate().format(shortDateFmt),
                    ),
                ) to "1 watch reading · log another or sync Health Connect to plot trend"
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
            hcVo2Max = directPts.lastOrNull { it.source == "hc" }?.value ?: hcFallback,
            manualVo2Max = directPts.lastOrNull { it.source == "manual" }?.value ?: manualFallback,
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

    private val DIGEST_KEY_STATION_IDS = listOf(
        "m_lat_pull", "m_ultra_lat", "m_pullup", "m_low_row", "m_ultra_row", "m_face_pull",
        "m_chest_press", "m_smith_incline", "m_shoulder_press", "m_butterfly", "m_reverse_fly",
        "m_leg_press", "m_seated_leg_press", "m_perfect_squat", "m_leg_curl", "m_leg_ext",
        "m_hip_thrust", "m_glute_kickback", "m_hip_abductor", "m_lower_back", "m_back_ext_45", "m_ghd",
        "m_ab_crunch", "m_rotary_torso", "m_abs_mat", "m_hanging_leg_raise", "m_decline_reverse_crunch", "m_calf",
    )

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

        // Trim leading all-zero weeks while keeping at least the last 4 weeks (up to 6).
        val firstNonZero = freq.weeks.indexOfFirst { it.liftSessions > 0 }
        val visibleWeeks = if (firstNonZero in 0 until freq.weeks.size) {
            freq.weeks.drop(min(firstNonZero, (freq.weeks.size - 4).coerceAtLeast(0))).takeLast(6)
        } else {
            freq.weeks.takeLast(4)
        }

        // Compact station catalog: key gym machines + any already-tracked or favorited lifts.
        val relevantIds = LinkedHashSet<String>().apply {
            addAll(DIGEST_KEY_STATION_IDS)
            addAll(ath.favoriteStationIds)
            addAll(ath.lifts.keys)
        }
        val catalogHint = FloorCatalog.GYM_MACHINES
            .filter { it.loadType != "cardio" && it.id in relevantIds }
            .joinToString(", ") { "${it.id}(${it.shortName})" }

        return buildString {
            appendLine("ATHLETE: ${ath.name}, ${ath.age}y, ${ath.bodyweightKg}kg, ${ath.experience} | Goals: ${goals.joinToString(",")} | Climber: $climber | Cardio: ${ath.cardioGoal}")
            appendLine("PLAN: ${ath.daysPerWeek}d/wk, ${ath.targetMinutes}m | Focus: ${ath.focusAreas.joinToString(",").ifBlank { "none" }} | Meso: W${ath.mesocycle.week} (#${ath.mesocycle.sessionInWeek}, total ${ath.mesocycle.totalCompleted}) | Favs: ${ath.favoriteStationIds.joinToString(",").ifBlank { "none" }}")

            val wkSummary = visibleWeeks.joinToString(" | ") { w -> "${w.label}:${w.liftSessions}d/${w.totalSets}s/${w.cardioMin}m" }
            appendLine("GYM FREQ (excludes home hangs): $wkSummary | 4w avg ${freq.avgLiftsPerWeek4w}/${freq.targetDaysPerWeek}d | Streak ${freq.activeWeekStreak}w | Total ${freq.totalLiftSessions}")

            if (climber || finger.totalSessions > 0) {
                appendLine("HOME FINGER (separate from gym): ${finger.avgSessionsPerWeek4w}/wk, this wk ${finger.thisWeekSessions}, total ${finger.totalSessions} (${finger.submaxTotal} submax/${finger.maxTotal} max) | 20mm MVC 2H ${finger.mvc2HandKg}kg L ${finger.mvcLeftKg} R ${finger.mvcRightKg} | Peak ${finger.latestPeakKg ?: "n/a"}kg (d ${finger.deltaPeakKg ?: "n/a"})")
            }

            appendLine("STRENGTH BY AREA (e1RM):")
            snapshot.areas.filter { it.areaId != "all" }.forEach { area ->
                val avgStr = area.avgDeltaPct?.let { "${if (it >= 0) "+" else ""}$it%" } ?: "n/a"
                appendLine("- ${area.label} (${area.liftsTracked} lifts, avg $avgStr, +${area.liftsImproving}/=${area.liftsStalling}):")
                area.lifts.take(4).forEach { l ->
                    val sign = if (l.deltaPct >= 0) "+" else ""
                    appendLine("  * ${l.stationId}: ${l.firstValue}->${l.latestValue} ($sign${l.deltaPct}%, ${l.sessionsCount}x, ${l.daysSinceLast}d ago, ${l.progressionState})")
                }
            }

            val z2 = snapshot.zone2
            val z2TargetStr = if (z2.weeklyTargetMin > 0) "${z2.thisWeekZone2Min}/${z2.weeklyTargetMin}m" else "${z2.thisWeekZone2Min}m"
            val rhrDeltaStr = z2.rhrDeltaBpm?.let { d -> " (d ${if (d >= 0) "+" else ""}$d)" }.orEmpty()
            appendLine("ZONE 2 AEROBIC (gym + HC outside): this wk $z2TargetStr, 4w avg ${z2.avgZone2MinPerWeek4w}m/wk, streak ${z2.activeWeekStreak}w, outside8w ${z2.outsideCardioCount8w} | Z2 band ${z2.z2MinBpm}-${z2.z2MaxBpm} bpm | Eff ${z2.latestEfficiencyKmh ?: "n/a"} km/h")
            appendLine("CARDIO & RECOVERY: VO2max ${vo2.headlineVo2Max ?: "n/a"} (${vo2.sourceLabel}, ${vo2.fitnessTier}, d ${vo2.deltaVo2 ?: "n/a"}) | RHR ${vo2.rhrCurrent}/${vo2.rhrBaseline}$rhrDeltaStr | HRV ${vo2.hrvCurrent ?: "n/a"}/${vo2.hrvBaseline} | Sleep7d ${ath.sleepAvg7d ?: ath.sleepHours ?: "n/a"}h | 30d cardio ${vo2.cardioMin30d}m (${vo2.vo2Sessions30d} VO2) | Pace VO2=${vo2.vo2TreadmillKmh} Z2=${vo2.zone2TreadmillKmh} km/h | Climb72h ${ath.climbingMin72h}m | Joints: ${ath.jointFlags.keys.joinToString(",").ifBlank { "none" }}")
            appendLine("VALID IDS: goals=[max_strength,hypertrophy,body_focus,fat_loss,endurance] focus=[pull,push,legs,glutes,core] cardio=[cardio_health,fat_burn,minimal] stations=[$catalogHint]")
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

        // 1. Frequency vs target mismatch (use completed weeks for drop proposals so mid-week Mondays don't skew average down)
        val completedLast4 = freq.weeks.filterNot { it.isCurrentWeek }.takeLast(4)
        val completedActiveStart = completedLast4.indexOfFirst { it.liftSessions > 0 }
        val completedWindow = if (completedActiveStart >= 0) completedLast4.subList(completedActiveStart, completedLast4.size) else emptyList()
        val completedAvg = if (completedWindow.size >= 2) {
            round((completedWindow.sumOf { it.liftSessions }.toDouble() / completedWindow.size) * 10.0) / 10.0
        } else {
            null
        }
        if (freq.totalLiftSessions >= 4 && completedAvg != null && completedAvg < ath.daysPerWeek - 0.7 && ath.daysPerWeek > 2) {
            val realisticDays = completedAvg.roundToInt().coerceIn(2, ath.daysPerWeek - 1)
            watchouts += "Averaging $completedAvg gym days/wk (completed weeks) vs ${ath.daysPerWeek}/wk target — mesocycle weeks may stretch too long."
            proposals += PlanChangeProposal(
                id = "prop_freq_match",
                title = "Match weekly target to $realisticDays days/wk",
                reason = "Aligning mesocycle progression to your real cadence ($completedAvg/wk) prevents stalled week transitions.",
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
            if (nextFocus != ath.focusAreas) {
                proposals += PlanChangeProposal(
                    id = "prop_focus_push",
                    title = "Add Push to Focus Areas",
                    reason = "Gives pressing movements +1 working set priority to break through the current plateau.",
                    category = "focus",
                    diffLabel = "${ath.focusAreas.joinToString(", ").ifBlank { "None" }} → ${nextFocus.joinToString(", ")}",
                    focusAreas = nextFocus,
                )
            }
        } else if (postLow && "glutes" !in ath.focusAreas && "legs" !in ath.focusAreas) {
            watchouts += "Posterior chain / glutes have lighter recent progression compared to upper body."
            val nextFocus = (ath.focusAreas + "glutes").distinct().take(3)
            if (nextFocus != ath.focusAreas) {
                proposals += PlanChangeProposal(
                    id = "prop_focus_glutes",
                    title = "Add Glutes & Posterior focus",
                    reason = "Balances upper-body pulling volume with stronger hip-hinge & posterior-chain progression.",
                    category = "focus",
                    diffLabel = "${ath.focusAreas.joinToString(", ").ifBlank { "None" }} → ${nextFocus.joinToString(", ")}",
                    focusAreas = nextFocus,
                )
            }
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
                val targetDeloadWeek = when {
                    curMeso.totalWeeks == 8 && curMeso.week >= 5 -> 8
                    curMeso.totalWeeks == 8 -> 4
                    else -> 5
                }
                proposals += PlanChangeProposal(
                    id = "prop_deload_now",
                    title = "Take a 1-week Recovery Deload",
                    reason = "Low sleep (${ScienceEngine.formatKgNumber(sleepAvg)}h) plus stalling lifts point to accumulated fatigue.",
                    category = "recovery",
                    diffLabel = "W${ath.mesocycle.week} → Deload W$targetDeloadWeek",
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
            p.focusAreas?.map { it.trim().lowercase() }?.filter { it in validFocusIds }?.distinct()?.take(3)?.takeIf { it.isNotEmpty() }?.let { f ->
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
            val validFavAdd = p.addFavoriteStationIds.filter { id ->
                FloorCatalog.getMachineById(id)?.let { it.loadType != "cardio" } == true
            }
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
                    val deloadWeek = when {
                        curMeso.totalWeeks == 8 && curMeso.week >= 5 -> 8
                        curMeso.totalWeeks == 8 -> 4
                        else -> 5
                    }
                    ath = ath.copy(mesocycle = ath.mesocycle.copy(week = deloadWeek, sessionInWeek = 1))
                    appliedNotes += "Switched to Deload W$deloadWeek"
                }
            }
            todayAdd = (todayAdd + p.todayAddStations.filter { id ->
                FloorCatalog.getMachineById(id)?.let { it.loadType != "cardio" } == true
            }).distinct()
            todayRemove = (todayRemove + p.todayRemoveStations.filter { id ->
                FloorCatalog.getMachineById(id)?.let { it.loadType != "cardio" } == true
            }).distinct()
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
