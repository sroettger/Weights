package com.tsuro.weights.domain

import com.tsuro.weights.data.LivePartnerSnapshot
import com.tsuro.weights.model.AthleteProfile
import com.tsuro.weights.model.FloorOverride
import com.tsuro.weights.model.LiftHistoryPoint
import com.tsuro.weights.model.LiftRecord
import com.tsuro.weights.model.LiftSet
import com.tsuro.weights.model.MesocycleState
import com.tsuro.weights.model.PartnerProfile
import com.tsuro.weights.model.PartnerStepInfo
import com.tsuro.weights.model.SessionTweaks
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.model.WorkoutHighlight
import com.tsuro.weights.model.WorkoutHistoryEntry
import com.tsuro.weights.model.WorkoutSession
import com.tsuro.weights.model.WorkoutStep
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class SplitTemplate(
    val id: String,
    val code: String,
    val name: String,
    val stations: List<String>,
    val cardioMode: String = "zone2", // "zone2" | "vo2_4x3" | "dedicated"
    val defaultCardioId: String = "c_bike",
)

data class SwapProposal(
    val machine: GymMachine,
    val walkMeters: Int,
    val prescriptionPreview: String,
)

data class SessionIntentBrief(
    val headline: String,
    val why: String,
    val effortRule: String,
    val canSkipDeload: Boolean = false,
    val nextNonDeloadWeek: Int = 1,
    val nextNonDeloadLabel: String = "",
)

object PlannerEngine {
    val SPLIT_TEMPLATES: Map<String, SplitTemplate> = mapOf(
        "finger_safe_lower" to SplitTemplate(
            id = "finger_safe_lower",
            code = "B",
            name = "Lower, Posterior & Shoulders",
            stations = listOf("m_leg_press", "m_leg_curl", "m_hip_thrust", "m_shoulder_press", "m_calf", "m_lower_back"),
            cardioMode = "zone2",
            defaultCardioId = "c_bike",
        ),
        "upper_push_pull" to SplitTemplate(
            id = "upper_push_pull",
            code = "A",
            name = "Upper Pull, Push & Core",
            stations = listOf("m_lat_pull", "m_chest_press", "m_low_row", "m_reverse_fly", "m_ab_crunch"),
            cardioMode = "zone2",
            defaultCardioId = "c_climbmill",
        ),
        "power_vo2" to SplitTemplate(
            id = "power_vo2",
            code = "C",
            name = "Force Compounds & VO₂max",
            stations = listOf("m_pullup", "m_seated_leg_press", "m_smith_incline", "m_leg_curl", "m_abs_mat"),
            cardioMode = "vo2_4x3",
            defaultCardioId = "c_treadmill",
        ),
        "full_body_a" to SplitTemplate(
            id = "full_body_a",
            code = "FB-A",
            name = "Full Body A · Squat, Pull & Press",
            stations = listOf("m_seated_leg_press", "m_lat_pull", "m_chest_press", "m_leg_curl", "m_ab_crunch"),
            cardioMode = "zone2",
            defaultCardioId = "c_bike",
        ),
        "full_body_b" to SplitTemplate(
            id = "full_body_b",
            code = "FB-B",
            name = "Full Body B · Hinge, Row & Shoulders",
            stations = listOf("m_hip_thrust", "m_low_row", "m_shoulder_press", "m_leg_ext", "m_reverse_fly", "m_calf"),
            cardioMode = "vo2_4x3",
            defaultCardioId = "c_climbmill",
        ),
        "lower_a" to SplitTemplate(
            id = "lower_a",
            code = "L1",
            name = "Lower A · Quads, Hamstrings & Core",
            stations = listOf("m_leg_press", "m_leg_curl", "m_leg_ext", "m_calf", "m_ab_crunch"),
            cardioMode = "zone2",
            defaultCardioId = "c_bike",
        ),
        "upper_a" to SplitTemplate(
            id = "upper_a",
            code = "U1",
            name = "Upper A · Lats, Chest & Rear Delts",
            stations = listOf("m_lat_pull", "m_chest_press", "m_low_row", "m_butterfly", "m_reverse_fly"),
            cardioMode = "zone2",
            defaultCardioId = "c_treadmill",
        ),
        "lower_b" to SplitTemplate(
            id = "lower_b",
            code = "L2",
            name = "Lower B · Glutes, Posterior & Core",
            stations = listOf("m_hip_thrust", "m_seated_leg_press", "m_leg_curl", "m_lower_back", "m_abs_mat"),
            cardioMode = "vo2_4x3",
            defaultCardioId = "c_climbmill",
        ),
        "upper_b" to SplitTemplate(
            id = "upper_b",
            code = "U2",
            name = "Upper B · Lock-Off, Incline & Delts",
            stations = listOf("m_pullup", "m_smith_incline", "m_low_row", "m_shoulder_press", "m_reverse_fly"),
            cardioMode = "zone2",
            defaultCardioId = "c_rower",
        ),
        "cardio_core" to SplitTemplate(
            id = "cardio_core",
            code = "REC",
            name = "Recovery · Cardio & Core",
            stations = listOf("m_ab_crunch", "m_reverse_fly", "m_abs_mat"),
            cardioMode = "dedicated",
            defaultCardioId = "c_bike",
        ),
    )

    /**
     * Block 2 / alternate-cycle variants drawn from the full 55-station Manegg Motion catalog.
     * Kept consistent within each 4-week block for clean progressive overload, then rotated across blocks
     * (unless the athlete explicitly pinned or swapped a slot).
     */
    val BLOCK2_VARIANT_MAP: Map<String, String> = mapOf(
        "m_lat_pull" to "m_ultra_lat",
        "m_low_row" to "m_ultra_row",
        "m_chest_press" to "m_vert_chest_press",
        "m_smith_incline" to "m_db_incline_press",
        "m_reverse_fly" to "m_face_pull",
        "m_seated_leg_press" to "m_perfect_squat",
        "m_lower_back" to "m_back_ext_45",
        "m_butterfly" to "m_cable_fly",
        "m_abs_mat" to "m_hanging_leg_raise",
    )

    fun activePainJoints(athlete: AthleteProfile, nowMs: Long = System.currentTimeMillis()): Set<String> {
        val sevenDays = 7 * 86_400_000L
        return athlete.jointFlags.filter { (_, ts) -> ts > 0 && nowMs - ts < sevenDays }.keys
    }

    fun isJointSafe(machine: GymMachine, activePains: Set<String>): Boolean {
        for (joint in activePains) {
            if ((machine.jointStress[joint] ?: 0.0) > 0.30) return false
        }
        return true
    }

    /** Checks whether [machine] belongs in [splitId] so favorites & focus stations land on matching days. */
    fun machineFitsSplit(machine: GymMachine, splitId: String): Boolean {
        if (machine.loadType == "cardio") return false
        val muscles = machine.muscles.keys
        val lowerMuscles = setOf("glutes", "quads", "hamstrings", "adductors", "calves")
        val upperMuscles = setOf("chest", "lats", "upper_back", "shoulders", "rear_delt", "biceps", "triceps", "forearms")
        val coreMuscles = setOf("core", "lower_back")
        return when (splitId) {
            "cardio_core" -> muscles.any { it in coreMuscles || it == "rear_delt" }
            "lower_a", "lower_b" -> muscles.any { it in lowerMuscles || it in coreMuscles }
            "finger_safe_lower" -> muscles.any { it in lowerMuscles || it in coreMuscles || it == "shoulders" }
            "upper_push_pull", "upper_a", "upper_b" -> muscles.any { it in upperMuscles || it == "core" }
            else -> true // full_body_a, full_body_b, power_vo2
        }
    }

    /**
     * Estimates rolling [windowDays]-day weighted working sets per muscle from logged lift histories.
     * Used to protect neglected/under-dosed muscles during time trimming and bonus-station selection.
     */
    fun computeRecentMuscleSets(
        athlete: AthleteProfile,
        nowMs: Long = System.currentTimeMillis(),
        windowDays: Int = 7,
    ): Map<String, Double> {
        val cutoff = nowMs - windowDays * 86_400_000L
        val totals = mutableMapOf<String, Double>()
        for ((machineId, rec) in athlete.lifts) {
            val m = FloorCatalog.getMachineById(machineId) ?: continue
            if (m.loadType == "cardio") continue
            val recentHits = rec.history.count { it.date in cutoff..nowMs }
            val sessions = when {
                recentHits > 0 -> recentHits
                rec.calibrated && (rec.lastAt ?: 0L) in cutoff..nowMs -> 1
                else -> 0
            }
            if (sessions == 0) continue
            val setsPerSession = rec.lastReps.size.takeIf { it > 0 }?.coerceIn(1, 5) ?: 3
            val totalSets = sessions * setsPerSession
            for ((muscle, weight) in m.muscles) {
                totals[muscle] = (totals[muscle] ?: 0.0) + totalSets * weight
            }
        }
        return totals
    }

    /** Days since [machineId] was actually trained (returns 30.0 if uncalibrated / never trained). */
    fun daysSinceMachineTrained(
        athlete: AthleteProfile,
        machineId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Double {
        val rec = athlete.lifts[machineId] ?: return 30.0
        if (!rec.calibrated) return 30.0
        val lastAt = rec.lastAt ?: return 30.0
        return ((nowMs - lastAt) / 86_400_000.0).coerceIn(0.0, 30.0)
    }

    /**
     * Orders lift steps to minimize back-and-forth wing walking at Manegg Motion while strictly
     * preserving biomechanics fatigue priority:
     *   Tier 0: primary compounds (t1_upper / t2_lean_legs)
     *   Tier 1: secondary / posterior compounds & hinges (t3_posterior or other compound)
     *   Tier 2: isolations & core (t4_iso)
     */
    fun optimizeLiftOrderForFloor(
        lifts: List<WorkoutStep>,
        startStationId: String?,
        overrides: Map<String, FloorOverride> = emptyMap(),
    ): List<WorkoutStep> {
        if (lifts.size <= 2) return lifts
        fun tierOf(st: WorkoutStep): Int {
            val m = FloorCatalog.getMachineById(st.stationId) ?: return 1
            return when {
                m.compound && (m.tier == "t1_upper" || m.tier == "t2_lean_legs") -> 0
                m.compound || m.tier == "t3_posterior" -> 1
                else -> 2
            }
        }
        val grouped = lifts.groupBy { tierOf(it) }
        val result = mutableListOf<WorkoutStep>()
        var cursorId = startStationId
        for (tier in listOf(0, 1, 2)) {
            val pool = grouped[tier]?.toMutableList() ?: continue
            while (pool.isNotEmpty()) {
                val nextIdx = if (cursorId == null) {
                    0
                } else {
                    pool.indices.minByOrNull { i ->
                        FloorCatalog.walkingDistanceMeters(cursorId, pool[i].stationId, overrides)
                    } ?: 0
                }
                val chosen = pool.removeAt(nextIdx)
                result += chosen
                cursorId = chosen.stationId
            }
        }
        return result
    }

    /**
     * Estimates weighted working sets per muscle trained within the last [windowHours] hours
     * (default 40h = consecutive training days). Used to prevent back-to-back muscle overlap
     * when rotating splits or selecting exercises on consecutive days.
     */
    fun computeRecentlyFatiguedMuscles(
        athlete: AthleteProfile,
        nowMs: Long = System.currentTimeMillis(),
        windowHours: Double = 40.0,
    ): Map<String, Double> {
        val cutoff = nowMs - (windowHours * 3_600_000.0).toLong()
        val totals = mutableMapOf<String, Double>()
        for ((machineId, rec) in athlete.lifts) {
            val m = FloorCatalog.getMachineById(machineId) ?: continue
            if (m.loadType == "cardio") continue
            val recentHits = rec.history.count { it.date in cutoff..nowMs }
            val trainedRecently = recentHits > 0 || (rec.calibrated && (rec.lastAt ?: 0L) in cutoff..nowMs)
            if (!trainedRecently) continue
            val sets = rec.lastReps.size.takeIf { it > 0 }?.coerceIn(1, 5) ?: 3
            val mult = max(1, recentHits)
            for ((muscle, weight) in m.muscles) {
                totals[muscle] = (totals[muscle] ?: 0.0) + sets * mult * weight
            }
        }
        // Fallback when lastWorkoutAt is within windowHours but lift timestamps weren't recorded yet.
        val lastAt = athlete.lastWorkoutAt
        if (totals.isEmpty() && lastAt != null && lastAt in cutoff..nowMs) {
            val prevTpl = SPLIT_TEMPLATES[athlete.lastSplitId]
            if (prevTpl != null) {
                for (stId in prevTpl.stations) {
                    val m = FloorCatalog.getMachineById(stId) ?: continue
                    if (m.loadType == "cardio") continue
                    for ((muscle, weight) in m.muscles) {
                        totals[muscle] = (totals[muscle] ?: 0.0) + 3.0 * weight
                    }
                }
            }
        }
        return totals
    }

    private data class SplitSelectionResult(
        val template: SplitTemplate,
        val reason: String,
        val redirectedFromVo2: Boolean = false,
    )

    internal fun coreSubRegion(machineId: String): String? = when (machineId) {
        "m_ab_crunch" -> "upper_flexion"
        "m_hanging_leg_raise", "m_decline_reverse_crunch", "m_abs_mat" -> "lower_abs"
        "m_rotary_torso", "m_func_trainer" -> "obliques"
        else -> null
    }

    private fun splitPrimaryOverlapScore(
        splitId: String,
        fatiguedMuscles: Map<String, Double>,
    ): Double {
        val tpl = SPLIT_TEMPLATES[splitId] ?: return 0.0
        if (tpl.stations.isEmpty() || fatiguedMuscles.isEmpty()) return 0.0
        val total = tpl.stations.sumOf { stId ->
            val m = FloorCatalog.getMachineById(stId) ?: return@sumOf 0.0
            m.muscles.entries.sumOf { (muscle, w) ->
                val fat = fatiguedMuscles[muscle] ?: 0.0
                if (muscle != "core" && w >= 0.70 && fat >= 1.5) w * fat else 0.0
            }
        }
        return total / tpl.stations.size.toDouble()
    }

    private fun pickNextSplit(
        athlete: AthleteProfile,
        readinessStatus: String,
        requestedSplitId: String?,
        nowMs: Long,
        fatiguedMuscles: Map<String, Double> = emptyMap(),
        thisWeekGymLifts: Int = 0,
        thisWeekZone2Min: Int = 0,
    ): SplitSelectionResult {
        if (!requestedSplitId.isNullOrBlank() && SPLIT_TEMPLATES.containsKey(requestedSplitId)) {
            val t = SPLIT_TEMPLATES.getValue(requestedSplitId)
            return SplitSelectionResult(t, "Selected split override")
        }

        val hoursSinceLast = athlete.lastWorkoutAt?.let { (nowMs - it) / 3_600_000.0 } ?: 72.0
        if (readinessStatus == "recover" || hoursSinceLast < 20.0) {
            val reason = if (hoursSinceLast < 20.0) {
                "Lifted ${hoursSinceLast.roundToInt()}h ago · Active Zone 2 & Core recovery"
            } else {
                "Low readiness · Active Zone 2 & Core recovery"
            }
            return SplitSelectionResult(SPLIT_TEMPLATES.getValue("cardio_core"), reason)
        }

        // Once the athlete has completed all planned strength sessions for the week and still has
        // weekly Zone 2 minutes remaining, proactively propose a dedicated Zone 2 & Core day for RHR.
        val targetDays = athlete.daysPerWeek.coerceIn(2, 6)
        val z2Target = athlete.weeklyZone2TargetMin.coerceIn(0, 360)
        if (thisWeekGymLifts >= targetDays &&
            z2Target > 0 &&
            thisWeekZone2Min < z2Target &&
            athlete.cardioGoal != "minimal"
        ) {
            return SplitSelectionResult(
                SPLIT_TEMPLATES.getValue("cardio_core"),
                "$thisWeekGymLifts/$targetDays lifts done this wk · Dedicated Zone 2 for RHR ($thisWeekZone2Min/${z2Target}m)",
            )
        }

        val climber = ScienceEngine.isClimberAthlete(athlete)
        val rotation = when {
            athlete.daysPerWeek <= 2 && climber -> listOf("finger_safe_lower", "power_vo2")
            athlete.daysPerWeek <= 2 -> listOf("full_body_a", "full_body_b")
            athlete.daysPerWeek >= 4 -> listOf("lower_a", "upper_a", "lower_b", "upper_b")
            else -> listOf("finger_safe_lower", "upper_push_pull", "power_vo2")
        }

        // Climbing load only gates HangboardEngine; explicit joint flags swap individual stressful
        // stations inside createDynamicSession so the full A -> C (VO2max) -> B rotation stays intact
        // when there is a rest day in between.
        val lastIdx = rotation.indexOf(athlete.lastSplitId)
        val defaultNextId = if (lastIdx >= 0) rotation[(lastIdx + 1) % rotation.size] else rotation.first()
        val prevCode = SPLIT_TEMPLATES[athlete.lastSplitId]?.code ?: "prev"
        val daysStr = if (hoursSinceLast < 240) "${(hoursSinceLast / 24.0).roundToInt()}d since last lift · " else ""

        // On consecutive training days (< 40h since last lift), avoid rotating into a split whose
        // primary movers overlap heavily with yesterday's workout (e.g. Upper A -> Full-Body C).
        if (hoursSinceLast < 40.0 && fatiguedMuscles.isNotEmpty() && rotation.size > 2) {
            val defaultScore = splitPrimaryOverlapScore(defaultNextId, fatiguedMuscles)
            val candidates = rotation.filter { it != athlete.lastSplitId }
            val bestId = candidates.minByOrNull { splitPrimaryOverlapScore(it, fatiguedMuscles) }
            if (bestId != null && bestId != defaultNextId) {
                val bestScore = splitPrimaryOverlapScore(bestId, fatiguedMuscles)
                if (defaultScore >= 0.75 && bestScore + 0.5 < defaultScore) {
                    val tpl = SPLIT_TEMPLATES.getValue(bestId)
                    val deferredVo2 = SPLIT_TEMPLATES[defaultNextId]?.cardioMode == "vo2_4x3"
                    return SplitSelectionResult(
                        template = tpl,
                        reason = "${daysStr}Switched $prevCode → ${tpl.code} (avoiding back-to-back muscle overlap)",
                        redirectedFromVo2 = deferredVo2,
                    )
                }
            }
        }

        val tpl = SPLIT_TEMPLATES.getValue(defaultNextId)
        return SplitSelectionResult(tpl, "${daysStr}Rotated from $prevCode → ${tpl.code}")
    }

    /** Session length bounds for user-chosen durations (minutes). */
    const val MIN_SESSION_MIN = 20
    const val MAX_SESSION_MIN = 90

    /** "Tired today" shortens the whole session to ~75 % of the chosen length. */
    const val TIRED_DURATION_FACTOR = 0.75

    val JOINT_IDS: List<String> = listOf("fingers", "shoulder", "knee", "lower_back")
    val JOINT_LABELS: Map<String, String> = mapOf(
        "fingers" to "grip/wrists",
        "shoulder" to "shoulder",
        "knee" to "knee",
        "lower_back" to "lower back",
    )

    /**
     * Builds today's session. Every user tweak lives in [tweaks] and is re-applied on each call, so
     * regenerations (Health Connect refresh, profile edits, more tweaks) never wipe what the user chose.
     *
     * The lift list is fitted to the time budget: stations and work sets are added or trimmed until
     * [estimateSessionMinutes] lands close to the target, so changing the duration really changes the plan.
     *
     * @param excludeStationIds lift stations already completed in this session (mid-session rebuilds).
     * @param consumedMin minutes already spent on completed steps (mid-session rebuilds).
     */
    fun createDynamicSession(
        state: WeightsState,
        requestedSplitId: String? = null,
        durationOverrideMin: Int? = null,
        nowMs: Long = System.currentTimeMillis(),
        tweaks: SessionTweaks? = null,
        excludeStationIds: Set<String> = emptySet(),
        consumedMin: Int = 0,
        skipWarmup: Boolean = false,
        skipCardioStep: Boolean = false,
    ): WorkoutSession {
        val baseTweaks = tweaks ?: SessionTweaks()
        val tw = baseTweaks.copy(
            splitId = requestedSplitId?.takeIf { it.isNotBlank() } ?: baseTweaks.splitId,
            durationMin = durationOverrideMin ?: baseTweaks.durationMin,
        )
        val athlete = state.athlete
        val readiness = ScienceEngine.evaluateReadiness(athlete, nowMs)
        val meso = ScienceEngine.getMesocyclePhase(athlete)
        val hoursSinceLast = athlete.lastWorkoutAt?.let { (nowMs - it) / 3_600_000.0 } ?: 72.0
        val fatiguedMuscles = if (hoursSinceLast < 40.0) {
            computeRecentlyFatiguedMuscles(athlete, nowMs, windowHours = 40.0)
        } else {
            emptyMap()
        }
        val thisWeekGymLifts = ProgressAnalytics.computeWeeklyFrequency(state, nowMs).thisWeekLifts
        val thisWeekZone2Min = ProgressAnalytics.computeZone2Summary(state, nowMs).thisWeekZone2Min
        val splitSelection = pickNextSplit(
            athlete = athlete,
            readinessStatus = readiness.status,
            requestedSplitId = tw.splitId,
            nowMs = nowMs,
            fatiguedMuscles = fatiguedMuscles,
            thisWeekGymLifts = thisWeekGymLifts,
            thisWeekZone2Min = thisWeekZone2Min,
        )
        val split = splitSelection.template
        val splitReason = splitSelection.reason
        val isRecovery = split.id == "cardio_core"
        val chosenMin = (tw.durationMin ?: athlete.targetMinutes).coerceIn(MIN_SESSION_MIN, MAX_SESSION_MIN)
        val targetMin = when {
            tw.tired -> max(MIN_SESSION_MIN, (chosenMin * TIRED_DURATION_FACTOR).roundToInt())
            meso.deload && tw.durationMin == null -> min(38, max(min(28, chosenMin), (chosenMin * 0.65).roundToInt()))
            else -> chosenMin
        }
        val budgetMin = max(8, targetMin - consumedMin)
        val tweakJoints = tw.avoidJoints.filter { it in JOINT_IDS }.distinct()
        val activePains = activePainJoints(athlete, nowMs) + tweakJoints
        val climber = ScienceEngine.isClimberAthlete(athlete)
        val recentMuscleSets = computeRecentMuscleSets(athlete, nowMs, windowDays = 7)
        val fiveWeekCycleSessions = (5 * athlete.daysPerWeek.coerceIn(2, 6)).coerceAtLeast(10)
        val useBlock2Variants = !isRecovery && (
            meso.block >= 2 || (meso.totalWeeks == 5 && (athlete.mesocycle.totalCompleted / fiveWeekCycleSessions) % 2 == 1)
            )

        val rustMult = if (hoursSinceLast > 14 * 24.0) 0.96 else 1.0

        val adaptations = mutableListOf<String>()
        val removed = tw.removedStationIds.toSet()
        val blocked = removed + excludeStationIds
        val excludedMachines = excludeStationIds.mapNotNull { FloorCatalog.getMachineById(it) }
        val excludedMovements = excludedMachines.map { it.movement }.toSet()

        val fatiguedCoreRegions: Set<String> = if (hoursSinceLast < 40.0 && !isRecovery) {
            val fromLifts = FloorCatalog.GYM_MACHINES
                .filter { it.movement == "core" && daysSinceMachineTrained(athlete, it.id, nowMs) < 40.0 / 24.0 }
                .mapNotNull { coreSubRegion(it.id) }
                .toSet()
            if (fromLifts.isNotEmpty()) {
                fromLifts
            } else {
                SPLIT_TEMPLATES[athlete.lastSplitId]?.stations
                    ?.mapNotNull { coreSubRegion(it) }
                    ?.toSet()
                    .orEmpty()
            }
        } else {
            emptySet()
        }

        fun isRecentlyOverloaded(m: GymMachine): Boolean {
            if (hoursSinceLast >= 40.0 || fatiguedMuscles.isEmpty() || isRecovery) return false
            if (m.movement == "core") {
                // High direct core volume (>= 5.5 sets in <40h, e.g. 2+ core stations) rests core completely;
                // otherwise only block repeating the exact same machine or same core sub-region so
                // upper flexion / lower abs / obliques can rotate cleanly across consecutive days.
                if ((fatiguedMuscles["core"] ?: 0.0) >= 5.5) return true
                if (daysSinceMachineTrained(athlete, m.id, nowMs) < 40.0 / 24.0) return true
                val sub = coreSubRegion(m.id)
                return sub != null && sub in fatiguedCoreRegions
            }
            if (daysSinceMachineTrained(athlete, m.id, nowMs) < 40.0 / 24.0) return true
            if (m.muscles.any { (muscle, w) -> muscle != "core" && w >= 0.80 && (fatiguedMuscles[muscle] ?: 0.0) >= 2.0 }) return true
            if (m.id == "m_shoulder_press" && (fatiguedMuscles["shoulders"] ?: 0.0) >= 1.8) return true
            return false
        }

        fun resolveSwap(id: String): String {
            var cur = id
            val visited = hashSetOf(cur)
            repeat(6) {
                val nxt = tw.swaps[cur] ?: return cur
                if (!visited.add(nxt)) return cur
                cur = nxt
            }
            return cur
        }

        // ---- 1. Template stations (with Block 2 variant rotation, user swaps & joint protection) ----
        val templateMachines = mutableListOf<GymMachine>()
        for (rawId in split.stations) {
            if (rawId in blocked) continue
            val isExplicitSwap = tw.swaps.containsKey(rawId)
            val preferred = athlete.formNotes[rawId]?.preferSwapId?.takeIf { it.isNotBlank() }
            val rotated = if (useBlock2Variants && preferred == null && !isExplicitSwap) {
                BLOCK2_VARIANT_MAP[rawId] ?: rawId
            } else {
                rawId
            }
            val startId = if (isExplicitSwap) rawId else (preferred ?: rotated)
            val resolvedId = resolveSwap(startId)
            if (resolvedId in blocked) continue
            var cand = FloorCatalog.getMachineById(resolvedId) ?: continue
            if (cand.loadType == "cardio") continue
            // Mid-session rebuilds must never add a second station for a movement already completed today
            // (e.g., adding Seated Leg Press after 45° Sled Leg Press was already logged), while intentional
            // template pairings (e.g., Hip Thrust + Back Extension, or Ab Crunch + Mat Core) stay intact.
            val dupTemplateSquat = cand.movement == "squat" && templateMachines.any { it.movement == "squat" }
            if (!isExplicitSwap && (cand.movement in excludedMovements || dupTemplateSquat)) {
                continue
            }
            if (!isJointSafe(cand, activePains)) {
                val exclude = (templateMachines.map { it.id } + split.stations + blocked).toSet()
                val usedMoves = templateMachines.map { it.movement }.toSet() + excludedMovements
                val safeAlt = findSafeAlternative(cand, exclude, activePains)
                    ?.takeUnless { it.movement in usedMoves && it.movement != cand.movement }
                if (safeAlt != null) {
                    adaptations += "Swapped ${cand.shortName} → ${safeAlt.shortName} (joint protection)"
                    cand = safeAlt
                } else {
                    adaptations += "Skipped ${cand.shortName} (joint protection)"
                    continue
                }
            }
            if (templateMachines.none { it.id == cand.id }) templateMachines += cand
        }

        // ---- 1b. Consecutive-day muscle recovery guard (< 40h since last workout) ----
        if (hoursSinceLast < 40.0 && fatiguedMuscles.isNotEmpty() && !isRecovery) {
            val explicitSwapTargets = tw.swaps.values.toSet()
            val focusMuscleSet = ScienceEngine.FOCUS_AREAS
                .filter { athlete.focusAreas.contains(it.id) }
                .flatMap { it.muscles }
                .toSet()
            var i = 0
            while (i < templateMachines.size) {
                val cur = templateMachines[i]
                if (cur.id !in explicitSwapTargets && isRecentlyOverloaded(cur)) {
                    val usedIds = templateMachines.map { it.id }.toSet() + blocked
                    val usedMovements = templateMachines.filterIndexed { idx, _ -> idx != i }.map { it.movement }.toSet() + excludedMovements
                    val alreadyHasLeanLeg = templateMachines.filterIndexed { idx, _ -> idx != i }.any { it.tier == "t2_lean_legs" } ||
                        excludedMachines.any { it.tier == "t2_lean_legs" }
                    // For core slots, first rotate to a fresh core plane (upper flexion ↔ lower abs ↔ obliques)
                    // rather than replacing abs with an unrelated muscle group — unless high direct core volume
                    // (>= 5.5 sets <40h ago) already marked all core planes overloaded.
                    val freshCoreAlt = if (cur.movement == "core" && "core" !in usedMovements) {
                        FloorCatalog.GYM_MACHINES
                            .filter { alt ->
                                alt.movement == "core" &&
                                    alt.id !in usedIds &&
                                    alt.id != "m_abs_mat" &&
                                    isJointSafe(alt, activePains) &&
                                    !isRecentlyOverloaded(alt)
                            }
                            .maxByOrNull { alt ->
                                val favHit = if (alt.id in athlete.favoriteStationIds) 4.0 else 0.0
                                val lowerAbBonus = if (coreSubRegion(alt.id) == "lower_abs" && "lower_abs" !in fatiguedCoreRegions) 1.5 else 0.0
                                val stale = min(4.0, daysSinceMachineTrained(athlete, alt.id, nowMs) / 3.0)
                                favHit + lowerAbBonus + stale
                            }
                    } else {
                        null
                    }
                    if (freshCoreAlt != null) {
                        templateMachines[i] = freshCoreAlt
                        adaptations += "Rotated ${cur.shortName} → ${freshCoreAlt.shortName} (fresh core angle · ${cur.shortName} <40h ago)"
                        i++
                        continue
                    }
                    val freshAlt = FloorCatalog.GYM_MACHINES
                        .filter { alt ->
                            alt.loadType != "cardio" &&
                                alt.id !in usedIds &&
                                alt.id != "m_abs_mat" &&
                                alt.movement !in usedMovements &&
                                machineFitsSplit(alt, split.id) &&
                                isJointSafe(alt, activePains) &&
                                !isRecentlyOverloaded(alt) &&
                                !(climber && alreadyHasLeanLeg && alt.tier == "t2_lean_legs")
                        }
                        .maxByOrNull { alt ->
                            val focusHit = if (alt.muscles.keys.any { it in focusMuscleSet }) 6.0 else 0.0
                            val favHit = if (alt.id in athlete.favoriteStationIds) 4.0 else 0.0
                            val deficit = alt.muscles.entries.maxOfOrNull { (k, w) ->
                                val target = if (k in focusMuscleSet) 10.0 else 6.0
                                w * max(0.0, target - (recentMuscleSets[k] ?: 0.0)) / target
                            } ?: 0.0
                            val stale = min(2.0, daysSinceMachineTrained(athlete, alt.id, nowMs) / 7.0)
                            val compBonus = if (alt.compound) 1.0 else 0.0
                            focusHit + favHit + deficit * 3.0 + stale + compBonus
                        }
                    if (freshAlt != null) {
                        templateMachines[i] = freshAlt
                        adaptations += "Swapped ${cur.shortName} → ${freshAlt.shortName} (trained <40h ago)"
                        i++
                    } else if (templateMachines.size > 4) {
                        templateMachines.removeAt(i)
                        adaptations += "Skipped ${cur.shortName} (trained <40h ago)"
                    } else {
                        i++
                    }
                } else {
                    i++
                }
            }
        }

        // ---- 2. User-added stations (never trimmed by the time solver) ----
        val forcedIds = mutableSetOf<String>()
        val forcedMachines = mutableListOf<GymMachine>()
        for (rawId in tw.addedStationIds) {
            val id = resolveSwap(rawId)
            if (id in blocked) continue
            val m = FloorCatalog.getMachineById(id) ?: continue
            if (m.loadType == "cardio") continue
            if (!isJointSafe(m, activePains)) {
                adaptations += "Skipped ${m.shortName} (joint protection)"
                continue
            }
            forcedIds += m.id
            if (templateMachines.none { it.id == m.id } && forcedMachines.none { it.id == m.id }) forcedMachines += m
        }

        // ---- 2b. Focus-area specialty machine wiring (brings Ultra Hip Abductor, Glute Kickback, Lateral Raise, etc. into routines) ----
        val focusMuscles = ScienceEngine.FOCUS_AREAS
            .filter { athlete.focusAreas.contains(it.id) }
            .flatMap { it.muscles }
            .toSet()
        val favoriteSet = athlete.favoriteStationIds
            .map { resolveSwap(it) }
            .filter { it !in blocked }
            .toSet()
        val swappedTargets = tw.swaps.values.toSet()
        val focusInjectedIds = mutableSetOf<String>()

        if (!isRecovery) {
            val lowerOrFull = split.id in setOf("finger_safe_lower", "lower_a", "lower_b", "full_body_a", "full_body_b", "power_vo2")
            val upperOnly = split.id in setOf("upper_push_pull", "upper_a", "upper_b")
            val lowerOnly = split.id in setOf("finger_safe_lower", "lower_a", "lower_b")
            val wantsHypertrophy = ScienceEngine.hasAthleteGoal(athlete, "hypertrophy")

            fun canAutoUse(rawId: String): GymMachine? {
                val id = resolveSwap(rawId)
                if (rawId in blocked || id in blocked) return null
                if (templateMachines.any { it.id == id } || forcedMachines.any { it.id == id }) return null
                val m = FloorCatalog.getMachineById(id) ?: return null
                return if (m.loadType != "cardio" && isJointSafe(m, activePains)) m else null
            }

            fun pickStalestCandidate(ids: List<String>): GymMachine? =
                ids.mapNotNull { canAutoUse(it) }
                    .maxByOrNull { daysSinceMachineTrained(athlete, it.id, nowMs) }

            fun injectOrReplace(cand: GymMachine, replaceIds: List<String>, maxTemplateSize: Int = 6) {
                val repIdx = replaceIds.firstNotNullOfOrNull { rid ->
                    templateMachines.indexOfFirst { m ->
                        m.id == rid &&
                            m.id !in swappedTargets &&
                            m.id !in favoriteSet &&
                            m.id !in forcedIds &&
                            m.id !in focusInjectedIds
                    }.takeIf { it >= 0 }
                }
                if (repIdx != null) {
                    templateMachines[repIdx] = cand
                    focusInjectedIds += cand.id
                } else if (templateMachines.size < maxTemplateSize) {
                    templateMachines += cand
                    focusInjectedIds += cand.id
                }
            }

            // Glutes focus -> rotate Ultra Hip Abductor (glute medius) & Ultra Glute Kickback on lower / full-body days
            if ("glutes" in athlete.focusAreas && lowerOrFull) {
                val cand = pickStalestCandidate(listOf("m_hip_abductor", "m_glute_kickback"))
                if (cand != null) {
                    val replaceable = buildList {
                        if ("legs" !in athlete.focusAreas) add("m_calf")
                        if ("core" !in athlete.focusAreas) add("m_lower_back")
                    }
                    injectOrReplace(cand, replaceable)
                }
            }

            // Push focus -> rotate Ultra Lateral Raise (side delts) & Ultra Triceps Press on upper days
            if ("push" in athlete.focusAreas && upperOnly) {
                val cand = pickStalestCandidate(listOf("m_lat_raise", "m_triceps_press"))
                if (cand != null) {
                    injectOrReplace(cand, listOf("m_butterfly"))
                }
            }

            // Pull focus + hypertrophy -> rotate Ultra Biceps Curl / Cable Curl on upper days
            if ("pull" in athlete.focusAreas && wantsHypertrophy && upperOnly) {
                val cand = pickStalestCandidate(listOf("m_biceps_curl", "m_cable_curl"))
                if (cand != null) {
                    injectOrReplace(cand, listOf("m_butterfly"))
                }
            }

            // Core focus -> balance lower abs (Hanging Leg Raise / Decline Reverse Crunch / Hollow Leg Lowers),
            // obliques & anti-rotation (Rotary Torso / Pallof Press), and upper abs (Ab Crunch)
            if ("core" in athlete.focusAreas) {
                val lowerAbIds = listOf("m_hanging_leg_raise", "m_decline_reverse_crunch", "m_abs_mat")
                val noRecentLowerAbs = lowerAbIds.all { daysSinceMachineTrained(athlete, it, nowMs) >= 6.0 }
                val crunchIdx = templateMachines.indexOfFirst { it.id == "m_ab_crunch" && it.id !in swappedTargets && it.id !in favoriteSet }
                if (crunchIdx >= 0) {
                    val crunchRecent = daysSinceMachineTrained(athlete, "m_ab_crunch", nowMs) < 5.0
                    val obliqueRecent = daysSinceMachineTrained(athlete, "m_rotary_torso", nowMs) < 6.0 ||
                        daysSinceMachineTrained(athlete, "m_func_trainer", nowMs) < 6.0
                    val cand = when {
                        noRecentLowerAbs && (crunchRecent || obliqueRecent) ->
                            pickStalestCandidate(listOf("m_decline_reverse_crunch", "m_hanging_leg_raise", "m_abs_mat"))
                        crunchRecent ->
                            pickStalestCandidate(listOf("m_decline_reverse_crunch", "m_rotary_torso", "m_func_trainer"))
                        else -> null
                    }
                    if (cand != null && daysSinceMachineTrained(athlete, cand.id, nowMs) >= 6.0) {
                        templateMachines[crunchIdx] = cand
                        focusInjectedIds += cand.id
                    }
                } else {
                    // On lower-ab template slots (Split C / Lower B), rotate fresh lower-ab variants if recently trained
                    val lowerAbIdx = templateMachines.indexOfFirst {
                        it.id in lowerAbIds && it.id !in swappedTargets && it.id !in favoriteSet
                    }
                    if (lowerAbIdx >= 0) {
                        val curLower = templateMachines[lowerAbIdx]
                        if (daysSinceMachineTrained(athlete, curLower.id, nowMs) < 5.0) {
                            val altLower = pickStalestCandidate(lowerAbIds.filter { it != curLower.id })
                            if (altLower != null && daysSinceMachineTrained(athlete, altLower.id, nowMs) >= 6.0) {
                                templateMachines[lowerAbIdx] = altLower
                                focusInjectedIds += altLower.id
                            }
                        }
                    }
                }
            }

            // Legs focus -> alternate Ultra Hip Adductor when Calves was trained recently on lower days
            if ("legs" in athlete.focusAreas && lowerOnly) {
                val calfIdx = templateMachines.indexOfFirst { it.id == "m_calf" && it.id !in swappedTargets && it.id !in favoriteSet }
                val adductor = canAutoUse("m_hip_adductor")
                if (calfIdx >= 0 && adductor != null &&
                    daysSinceMachineTrained(athlete, "m_calf", nowMs) < 5.0 &&
                    daysSinceMachineTrained(athlete, "m_hip_adductor", nowMs) >= 7.0
                ) {
                    templateMachines[calfIdx] = adductor
                    focusInjectedIds += adductor.id
                }
            }
        }

        // ---- 2c. User-starred Favorite machines (up to 2 matching today's split, rotated by staleness) ----
        val matchingFavorites = athlete.favoriteStationIds
            .map { resolveSwap(it) }
            .distinct()
            .filter { it !in blocked }
            .mapNotNull { FloorCatalog.getMachineById(it) }
            .filter { m -> m.loadType != "cardio" && machineFitsSplit(m, split.id) && isJointSafe(m, activePains) }
            .sortedByDescending { daysSinceMachineTrained(athlete, it.id, nowMs) }
            .take(if (isRecovery) 1 else 2)

        for (fav in matchingFavorites) {
            if (templateMachines.any { it.id == fav.id } || forcedMachines.any { it.id == fav.id }) continue
            if (fav.movement in excludedMovements) continue
            val sameMoveIdx = templateMachines.indexOfFirst { m ->
                m.movement == fav.movement &&
                    m.id !in swappedTargets &&
                    m.id !in favoriteSet &&
                    m.id !in forcedIds
            }
            if (sameMoveIdx >= 0) {
                templateMachines[sameMoveIdx] = fav
                adaptations += "Favorite: ${fav.shortName}"
            } else if (templateMachines.any { it.movement == fav.movement } || forcedMachines.any { it.movement == fav.movement }) {
                // Another favorite/forced/swapped station already covers this movement pattern (e.g. squat)
                continue
            } else if (templateMachines.size < 6) {
                templateMachines += fav
                adaptations += "Favorite: ${fav.shortName}"
            } else {
                val dropIsoIdx = templateMachines.indices
                    .filter { i ->
                        val m = templateMachines[i]
                        !m.compound &&
                            m.id !in swappedTargets &&
                            m.id !in favoriteSet &&
                            m.id !in forcedIds &&
                            m.id !in focusInjectedIds
                    }
                    .minByOrNull { i ->
                        val m = templateMachines[i]
                        val inFocus = if (m.muscles.keys.any { it in focusMuscles }) 10.0 else 0.0
                        inFocus + daysSinceMachineTrained(athlete, m.id, nowMs) / 5.0
                    }
                if (dropIsoIdx != null) {
                    templateMachines[dropIsoIdx] = fav
                    adaptations += "Favorite: ${fav.shortName}"
                }
            }
        }

        // ---- 3. Extras ranked by fit, favorites, focus areas, 7-day muscle deficit & staleness ----
        val baseMachines = templateMachines + forcedMachines
        val baseMovements = baseMachines.map { it.movement }.toSet() + excludedMovements
        val hasLeanLegCompound = baseMachines.any { it.tier == "t2_lean_legs" } ||
            excludedMachines.any { it.tier == "t2_lean_legs" }
        val templateMuscles = mutableMapOf<String, Double>()
        for (m in baseMachines) {
            for ((k, w) in m.muscles) templateMuscles[k] = max(templateMuscles[k] ?: 0.0, w)
        }
        val extraQueue = ArrayDeque(
            if (isRecovery) {
                emptyList()
            } else {
                FloorCatalog.GYM_MACHINES
                    .filter { m ->
                        m.loadType != "cardio" &&
                            m.id !in blocked &&
                            m.id !in tw.swaps.keys &&
                            m.id !in split.stations &&
                            m.id != "m_lower_back" &&
                            m.id != "m_abs_mat" &&
                            baseMachines.none { it.id == m.id } &&
                            m.movement !in baseMovements &&
                            !(climber && hasLeanLegCompound && m.tier == "t2_lean_legs") &&
                            machineFitsSplit(m, split.id) &&
                            isJointSafe(m, activePains) &&
                            !isRecentlyOverloaded(m)
                    }
                    .sortedByDescending { m ->
                        val overlap = m.muscles.entries.sumOf { (k, w) -> w * (templateMuscles[k] ?: 0.0) }
                        val maxFocusHit = m.muscles.entries.maxOfOrNull { (k, w) -> if (k in focusMuscles) w else 0.0 } ?: 0.0
                        val deficit = m.muscles.entries.maxOfOrNull { (k, w) ->
                            val target = if (k in focusMuscles) 10.0 else 6.0
                            w * max(0.0, target - (recentMuscleSets[k] ?: 0.0)) / target
                        } ?: 0.0
                        val staleness = min(1.5, daysSinceMachineTrained(athlete, m.id, nowMs) / 14.0)
                        val favBoost = if (m.id in favoriteSet) 3.5 else 0.0
                        overlap + maxFocusHit * 1.8 + deficit * 1.6 + staleness + favBoost
                    }
            },
        )

        val loadDelta = (tw.loadStepDelta + if (tw.feelStrong) 1 else 0).coerceIn(-3, 3)
        fun buildLift(m: GymMachine): WorkoutStep {
            val step = buildLiftStepForMachine(m, athlete, meso, readiness, rustMult, targetMin, activePains, partnerMode = state.partner.enabled)
            if (loadDelta == 0 || m.loadType == "bodyweight") return step
            return step.copy(
                sets = step.sets.map { s ->
                    if (s.kind == "work") s.copy(weightKg = ScienceEngine.nudgeWeightKg(m, s.weightKg, loadDelta)) else s
                },
            )
        }

        // ---- Warm-up ----
        val warmupSec = if (targetMin <= 30) 180 else 240
        val warmupStep: WorkoutStep? = if (skipWarmup) {
            null
        } else {
            val warmupMachineId = if (activePains.contains("fingers") || activePains.contains("lower_back")) "c_bike" else "c_rower"
            val warmupMachine = FloorCatalog.getMachineById(warmupMachineId)!!
            WorkoutStep(
                id = "step_wu_${UUID.randomUUID().toString().take(8)}",
                type = "warmup",
                stationId = warmupMachine.id,
                stationName = "${warmupMachine.name} · Warm-up",
                gymLabel = warmupMachine.gymLabel,
                zoneCode = warmupMachine.zoneCode,
                setup = warmupMachine.setup,
                cue = "${warmupSec / 60} min progressive pulse raise into light Z2 sweat",
                durationSec = warmupSec,
                cardioMode = "warmup",
                targetHrZone = "Z1–Z2",
            )
        }

        // ---- Cardio finisher ----
        val sevenDaysAgo = nowMs - 7L * 86_400_000L
        val vo2PeakThreshold = (athlete.maxHr * 0.88).roundToInt()
        val hadRecentVo27d = state.history.any { h ->
            if (h.isFingerSession || h.date !in sevenDaysAgo..nowMs) return@any false
            val peak = h.peakBpm
            if (peak != null) {
                h.cardioMin >= 12 && peak >= vo2PeakThreshold
            } else {
                h.cardioMin >= 14 && (
                    h.splitName.contains("VO₂", ignoreCase = true) ||
                        h.splitName.contains("VO2", ignoreCase = true)
                    )
            }
        }
        val carryOverVo2 = splitSelection.redirectedFromVo2 &&
            athlete.cardioGoal == "cardio_health" &&
            !meso.deload &&
            readiness.status in setOf("prime", "ready") &&
            !hadRecentVo27d
        val autoVo2 = (split.cardioMode == "vo2_4x3" || carryOverVo2) && !meso.deload &&
            readiness.status != "fatigued" && readiness.status != "recover"
        val wantedVo2 = when (tw.cardioMode) {
            "vo2_4x3" -> true
            "zone2" -> false
            else -> autoVo2
        }
        val isVo2 = wantedVo2 && !tw.tired
        val zone2GoalMet = athlete.weeklyZone2TargetMin > 0 && thisWeekZone2Min >= athlete.weeklyZone2TargetMin
        val autoSkipFinisherForGoal = !isRecovery && !isVo2 && zone2GoalMet && tw.cardioMode == null && !tw.skipCardio
        if (autoSkipFinisherForGoal) {
            adaptations += "Zone 2 goal met ($thisWeekZone2Min/${athlete.weeklyZone2TargetMin}m this wk) · skipped finisher"
        }
        val wantsCardio = !tw.skipCardio && !skipCardioStep && !autoSkipFinisherForGoal &&
            (isRecovery || split.cardioMode == "vo2_4x3" || carryOverVo2 || athlete.cardioGoal != "minimal" || tw.cardioMode != null)
        val defaultCardioId = if (carryOverVo2 && isVo2 && tw.cardioMode == null) "c_treadmill" else split.defaultCardioId
        var cardioMachine = FloorCatalog.getMachineById(defaultCardioId) ?: FloorCatalog.getMachineById("c_bike")!!
        if (!isJointSafe(cardioMachine, activePains)) cardioMachine = FloorCatalog.getMachineById("c_bike")!!
        if (carryOverVo2 && isVo2 && wantsCardio) {
            adaptations += "VO₂max carried over (none in 7d)"
        }
        var cardioStep: WorkoutStep? = if (!wantsCardio) {
            null
        } else if (isVo2) {
            buildVo2Step(cardioMachine, rounds = if (targetMin < 40) 3 else 4)
        } else {
            val mins = if (isRecovery) {
                val frac = if (athlete.cardioGoal != "minimal") 0.65 else 0.50
                (targetMin * frac).roundToInt().coerceIn(20, 45)
            } else {
                val base = (targetMin * 0.2).roundToInt().coerceIn(8, 20)
                if (athlete.cardioGoal == "fat_burn") (base * 1.3).roundToInt().coerceAtMost(25) else base
            }
            buildZone2Step(cardioMachine, mins)
        }

        // ---- Time-budget solver (protects compounds, focus areas, and neglected muscles) ----
        val lifts = baseMachines.map { buildLift(it) }.toMutableList()
        fun assemble(list: List<WorkoutStep> = lifts): List<WorkoutStep> = listOfNotNull(warmupStep) + list + listOfNotNull(cardioStep)
        fun estMin(): Int = (estimateSessionSeconds(assemble()) / 60.0).roundToInt()
        fun workCount(st: WorkoutStep): Int = countWorkRounds(st)
        fun isCompound(st: WorkoutStep): Boolean = FloorCatalog.getMachineById(st.stationId)?.compound == true
        fun keepScore(idx: Int): Double {
            val st = lifts[idx]
            val m = FloorCatalog.getMachineById(st.stationId) ?: return 0.0
            val compScore = if (m.compound) 10.0 else 0.0
            val favScore = if (m.id in favoriteSet) 12.0 else 0.0
            val focusInjectedScore = if (m.id in focusInjectedIds) 4.0 else 0.0
            val focusScore = if (m.muscles.keys.any { it in focusMuscles }) 6.0 else 0.0
            val staleScore = min(5.0, daysSinceMachineTrained(athlete, m.id, nowMs) / 3.0)
            val primaryMuscle = m.muscles.maxByOrNull { it.value }?.key
            val recentSets = primaryMuscle?.let { recentMuscleSets[it] ?: 0.0 } ?: 0.0
            val fatiguePenalty = if (isRecentlyOverloaded(m)) 8.0 else 0.0
            return compScore + favScore + focusInjectedScore + focusScore + staleScore - 0.35 * recentSets - fatiguePenalty - 0.1 * idx
        }
        fun pickStationToDrop(): Int? = lifts.indices
            .filter { lifts[it].stationId !in forcedIds }
            .minByOrNull { keepScore(it) }
        val minLifts = if (isRecovery) 1 else 2
        val tolerance = 2

        var guard = 0
        while (guard++ < 80) {
            val over = estMin() - budgetMin
            if (over <= tolerance) break
            // a) trim lowest-priority isolation work sets down to 2
            val isoIdx = lifts.indices
                .filter { workCount(lifts[it]) > 2 && !isCompound(lifts[it]) }
                .minByOrNull { keepScore(it) }
            if (isoIdx != null) {
                lifts[isoIdx] = removeLastWorkSet(lifts[isoIdx])
                continue
            }
            // b) clearly over → drop lowest-priority / most-recently-trained accessory while more than 3 remain
            if (over > 4 && lifts.size > max(3, minLifts)) {
                val idx = pickStationToDrop()
                if (idx != null) {
                    lifts.removeAt(idx)
                    continue
                }
            }
            // c) trim lowest-priority compound work sets down to 2
            val cIdx = lifts.indices
                .filter { workCount(lifts[it]) > 2 }
                .minByOrNull { keepScore(it) }
            if (cIdx != null) {
                lifts[cIdx] = removeLastWorkSet(lifts[cIdx])
                continue
            }
            // d) drop lowest-priority stations down to the minimum
            if (lifts.size > minLifts) {
                val idx = pickStationToDrop()
                if (idx != null) {
                    lifts.removeAt(idx)
                    continue
                }
            }
            // e) shorten cardio
            val cs = cardioStep
            if (cs != null && cs.cardioMode == "zone2" && cs.durationSec > 8 * 60) {
                cardioStep = cs.copy(durationSec = max(8 * 60, cs.durationSec - 120))
                continue
            }
            if (cs != null && cs.cardioMode == "vo2_4x3" && cs.durationSec > 12 * 60) {
                cardioStep = buildVo2Step(cardioMachine, rounds = 3)
                continue
            }
            // f) still over with minimal lifts → drop an auto (not explicitly requested) finisher
            if (cs != null && !isRecovery && tw.cardioMode == null && over > 3) {
                cardioStep = null
                adaptations += "Short session: cardio finisher dropped"
                continue
            }
            break
        }

        if (!meso.deload) {
            guard = 0
            while (budgetMin - estMin() > 6 && extraQueue.isNotEmpty() && guard++ < 12) {
                val m = extraQueue.removeFirst()
                if (lifts.any { it.stationId == m.id || FloorCatalog.getMachineById(it.stationId)?.movement == m.movement }) continue
                lifts += buildLift(m)
                while (estMin() > budgetMin + tolerance && workCount(lifts.last()) > 2) {
                    lifts[lifts.lastIndex] = removeLastWorkSet(lifts.last())
                }
                if (estMin() > budgetMin + tolerance) {
                    lifts.removeAt(lifts.lastIndex)
                    break
                }
            }

            guard = 0
            while (budgetMin - estMin() > 3 && guard++ < 16) {
                val growIdx = lifts.indices
                    .filter { i ->
                        val st = lifts[i]
                        val m = FloorCatalog.getMachineById(st.stationId)
                        m != null && m.id != "m_lower_back" &&
                            !(climber && m.tier == "t2_lean_legs") &&
                            workCount(st) < if (m.compound) 4 else 3
                    }
                    .minWithOrNull(compareBy<Int> { workCount(lifts[it]) }.thenBy { if (isCompound(lifts[it])) 0 else 1 })
                if (growIdx != null) {
                    val before = lifts[growIdx]
                    lifts[growIdx] = addWorkSet(before)
                    if (estMin() > budgetMin + tolerance) {
                        lifts[growIdx] = before
                    } else {
                        continue
                    }
                }
                val cs = cardioStep
                if (cs != null && cs.cardioMode == "zone2" && cs.durationSec < 25 * 60) {
                    cardioStep = cs.copy(durationSec = cs.durationSec + 120)
                    continue
                }
                break
            }
        }

        if (tw.setCountOverrides.isNotEmpty()) {
            for (i in lifts.indices) {
                val desired = tw.setCountOverrides[lifts[i].stationId]?.coerceIn(1, 8) ?: continue
                var st = lifts[i]
                var curWork = workCount(st)
                while (curWork < desired) {
                    val next = addWorkSet(st)
                    if (next == st) break
                    st = next
                    curWork++
                }
                while (curWork > desired) {
                    val next = removeLastWorkSet(st)
                    if (next == st) break
                    st = next
                    curWork--
                }
                lifts[i] = st
            }
        }

        val orderedLifts = if (tw.customOrder.isNotEmpty()) {
            val rank = tw.customOrder.withIndex().associate { (i, id) -> id to i }
            lifts.withIndex()
                .sortedWith(compareBy<IndexedValue<WorkoutStep>> { rank[it.value.stationId] ?: (1000 + it.index) })
                .map { it.value }
        } else {
            optimizeLiftOrderForFloor(lifts, warmupStep?.stationId, state.floorOverrides)
        }
        val steps = assemble(orderedLifts)
        val finalSteps = if (state.partner.enabled) {
            attachCoLocatedPartnerSteps(steps, state.partner, state.floorOverrides)
        } else {
            steps
        }

        // ---- Human-readable tweak summary ----
        if (tw.tired) {
            adaptations += buildString {
                append("Tired: ")
                if (wantedVo2 && wantsCardio) append("VO₂max → Zone 2 · ")
                append("$chosenMin → $targetMin min")
            }
        } else if (tw.durationMin != null) {
            adaptations += "Time box: $targetMin min"
        }
        if (tw.feelStrong) adaptations += "Feeling strong: loads +1 step"
        if (tw.loadStepDelta != 0) {
            adaptations += "Loads ${if (tw.loadStepDelta > 0) "+" else ""}${tw.loadStepDelta} step${if (abs(tw.loadStepDelta) > 1) "s" else ""}"
        }
        if (tweakJoints.isNotEmpty()) {
            adaptations += "Protecting ${tweakJoints.joinToString(", ") { JOINT_LABELS[it] ?: it }} today"
        }
        if (tw.skipCardio) {
            adaptations += "Cardio skipped"
        } else if (tw.cardioMode == "vo2_4x3" && !tw.tired) {
            adaptations += "Cardio: VO₂max intervals"
        } else if (tw.cardioMode == "zone2" && !tw.tired) {
            adaptations += "Cardio: easy Zone 2"
        } else if (split.cardioMode == "vo2_4x3" && !isVo2 && !tw.tired) {
            when {
                meso.deload -> adaptations += "VO₂max → Zone 2 (Deload week)"
                readiness.status == "fatigued" || readiness.status == "recover" ->
                    adaptations += "VO₂max → Zone 2 (${readiness.label} readiness)"
            }
        }
        if (removed.isNotEmpty()) {
            adaptations += "Removed ${removed.mapNotNull { FloorCatalog.getMachineById(it)?.shortName }.joinToString(", ")}"
        }
        if (forcedMachines.isNotEmpty()) {
            adaptations += "Added ${forcedMachines.joinToString(", ") { it.shortName }}"
        }

        val dynamicSplitName = resolveDynamicSplitName(split.id, split.name, finalSteps)

        return WorkoutSession(
            id = "sess_${nowMs}_${UUID.randomUUID().toString().take(6)}",
            createdAt = nowMs,
            phase = "briefing",
            splitId = split.id,
            splitCode = split.code,
            splitName = dynamicSplitName,
            splitReason = splitReason,
            mesoWeek = meso.week,
            mesoBlock = meso.block,
            mesoName = meso.name,
            mesoHeaderTag = meso.headerTag,
            mesoSummary = meso.summary,
            isDeload = meso.deload,
            isDiscounted = readiness.loadMult < 0.99 || rustMult < 0.99,
            readiness = readiness,
            durationTargetMin = targetMin,
            estimatedMin = estimateSessionMinutes(finalSteps),
            currentStepIndex = 0,
            adaptations = adaptations.distinct(),
            steps = finalSteps,
            tweaks = tw,
        )
    }

    /**
     * Resolves the display/history split title so it accurately reflects the actual cardio steps
     * (never calling a session "Force Compounds & VO₂max" when VO₂max was downgraded to Zone 2 or skipped).
     * When [completedOnly] is true (for summary/history/Health Connect), only completed cardio steps count.
     */
    fun resolveDynamicSplitName(
        baseSplitId: String,
        baseSplitName: String,
        steps: List<WorkoutStep>,
        completedOnly: Boolean = false,
    ): String {
        val cardioSteps = steps.filter { it.type == "cardio" && (!completedOnly || it.done) }
        val hasVo2 = cardioSteps.any { it.cardioMode == "vo2_4x3" }
        val hasZone2 = cardioSteps.any { it.cardioMode != "vo2_4x3" }
        val mentionsVo2 = baseSplitName.contains("VO₂max", ignoreCase = true) || baseSplitName.contains("VO2", ignoreCase = true)

        if (baseSplitId == "power_vo2" || mentionsVo2) {
            val baseStem = baseSplitName
                .replace(Regex("\\s*[&+·]\\s*VO[₂2]max", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*[&+·]\\s*Zone\\s*2", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { "Force Compounds" }
            return when {
                hasVo2 -> "$baseStem & VO₂max"
                hasZone2 -> "$baseStem & Zone 2"
                else -> baseStem
            }
        }
        return if (hasVo2) {
            if (baseSplitName.contains("&")) "$baseSplitName · VO₂max" else "$baseSplitName & VO₂max"
        } else {
            baseSplitName
        }
    }

    private fun buildVo2Step(machine: GymMachine, rounds: Int): WorkoutStep {
        val three = rounds == 3
        return WorkoutStep(
            id = "step_cd_${UUID.randomUUID().toString().take(8)}",
            type = "cardio",
            stationId = machine.id,
            stationName = "${machine.name} · VO₂max ${if (three) "3" else "4"}×3m",
            gymLabel = machine.gymLabel,
            zoneCode = machine.zoneCode,
            setup = machine.setup,
            cue = if (three) {
                "3 × 3 min @ Z4–Z5 (85–93% HRR) with 90 s easy Z1–Z2 recovery between intervals"
            } else {
                "4 × 3 min @ Z4–Z5 (85–93% HRR) with 2 min easy Z1–Z2 recovery between intervals"
            },
            // 4 × 3:00 + 3 × 2:00 = 18:00 · 3 × 3:00 + 2 × 1:30 = 12:00
            durationSec = if (three) 12 * 60 else 18 * 60,
            cardioMode = "vo2_4x3",
            targetHrZone = "Z4–Z5",
        )
    }

    private fun buildZone2Step(machine: GymMachine, minutes: Int): WorkoutStep = WorkoutStep(
        id = "step_cd_${UUID.randomUUID().toString().take(8)}",
        type = "cardio",
        stationId = machine.id,
        stationName = "${machine.name} · Zone 2",
        gymLabel = machine.gymLabel,
        zoneCode = machine.zoneCode,
        setup = machine.setup,
        cue = "Steady Zone 2 (60–70% HRR) · conversational nasal-breathing pace",
        durationSec = minutes * 60,
        cardioMode = "zone2",
        targetHrZone = "Z2",
    )

    /** True when the step contains unilateral L/R sets or targets a unilateral machine. */
    fun isUnilateralStep(step: WorkoutStep): Boolean =
        step.sets.any { it.side.isNotBlank() } || FloorCatalog.getMachineById(step.stationId)?.unilateral == true

    /** Number of working rounds (each L+R pair on a unilateral lift counts as 1 round). */
    fun countWorkRounds(step: WorkoutStep): Int {
        val work = step.sets.filter { it.kind == "work" }
        if (work.isEmpty()) return 0
        return if (work.any { it.side.isNotBlank() }) {
            work.map { it.setIndex }.distinct().size
        } else {
            work.size
        }
    }

    /** Number of completely undone working rounds (for unilateral lifts, rounds where neither side is done). */
    fun countRemovableWorkRounds(step: WorkoutStep): Int {
        val work = step.sets.filter { it.kind == "work" }
        if (work.isEmpty()) return 0
        return if (work.any { it.side.isNotBlank() }) {
            val undoneRoundIds = work.filter { !it.done }.map { it.setIndex }.distinct()
            if (undoneRoundIds.size <= 1) return 0
            val fullyUndone = work.groupBy { it.setIndex }.count { (_, pair) -> pair.all { !it.done } }
            min(fullyUndone, undoneRoundIds.size - 1).coerceAtLeast(0)
        } else {
            work.count { !it.done }.let { if (it <= 1) 0 else it - 1 }
        }
    }

    /** Formats completed working reps cleanly for summary & history (e.g. "[12/10, 12/11] L/R" or "[10,10,9]"). */
    fun formatStepRepSummary(doneWork: List<LiftSet>): String {
        if (doneWork.isEmpty()) return "[]"
        if (doneWork.any { it.side.isNotBlank() }) {
            val grouped = doneWork.groupBy { it.setIndex }.toSortedMap()
            val pairs = grouped.values.map { round ->
                val l = round.firstOrNull { it.side == "L" }?.let { it.actualReps ?: it.targetReps }
                val r = round.firstOrNull { it.side == "R" }?.let { it.actualReps ?: it.targetReps }
                when {
                    l != null && r != null -> "$l/$r"
                    l != null -> "${l}L"
                    r != null -> "${r}R"
                    else -> round.joinToString("/") { (it.actualReps ?: it.targetReps).toString() }
                }
            }
            return "[${pairs.joinToString(", ")}] L/R"
        }
        return "[${doneWork.joinToString(",") { (it.actualReps ?: it.targetReps).toString() }}]"
    }

    /** Removes the last undone work round (both L & R on unilateral lifts); the new final round inherits a 0-RIR finisher. */
    fun removeLastWorkSet(step: WorkoutStep): WorkoutStep {
        val work = step.sets.filter { it.kind == "work" }
        if (work.any { it.side.isNotBlank() }) {
            val totalRounds = work.map { it.setIndex }.distinct().size
            val undoneRoundIds = work.filter { !it.done }.map { it.setIndex }.distinct().sorted()
            if (totalRounds <= 1 || undoneRoundIds.size <= 1) return step
            val lastRoundId = undoneRoundIds.last()
            val lastRoundSets = work.filter { it.setIndex == lastRoundId }
            if (lastRoundSets.any { it.done }) return step
            val lastRir = lastRoundSets.minOf { it.rir }
            val list = step.sets.filterNot { it.kind == "work" && it.setIndex == lastRoundId }.toMutableList()
            val newLastRoundId = undoneRoundIds[undoneRoundIds.size - 2]
            for (i in list.indices) {
                if (list[i].kind == "work" && list[i].setIndex == newLastRoundId) {
                    list[i] = list[i].copy(rir = min(list[i].rir, lastRir))
                }
            }
            return step.copy(sets = list)
        }
        val workIdx = step.sets.indices.filter { step.sets[it].kind == "work" && !step.sets[it].done }
        if (workIdx.size <= 1 || work.size <= 1) return step
        val lastI = workIdx.last()
        val lastRir = step.sets[lastI].rir
        val list = step.sets.toMutableList()
        list.removeAt(lastI)
        val newLastI = workIdx[workIdx.size - 2]
        list[newLastI] = list[newLastI].copy(rir = min(list[newLastI].rir, lastRir))
        return step.copy(sets = list)
    }

    fun addWorkSet(step: WorkoutStep): WorkoutStep {
        val lastI = step.sets.indexOfLast { it.kind == "work" }
        if (lastI < 0) return step
        val last = step.sets[lastI]
        val list = step.sets.toMutableList()
        if (last.side.isNotBlank() || FloorCatalog.getMachineById(step.stationId)?.unilateral == true) {
            val machine = FloorCatalog.getMachineById(step.stationId)
            val prevRoundIdx = last.setIndex
            // Only the final work round should be 0 RIR failure; restore previous last round to 2 RIR if undone
            if (last.rir == 0) {
                for (i in list.indices) {
                    val s = list[i]
                    if (s.kind == "work" && !s.done && s.setIndex == prevRoundIdx && s.rir == 0) {
                        list[i] = s.copy(rir = 2)
                    }
                }
            }
            val nextIdx = (step.sets.filter { it.kind == "work" }.maxOfOrNull { it.setIndex } ?: 0) + 1
            val lastLeft = step.sets.lastOrNull { it.kind == "work" && it.side == "L" }
            val lastRight = step.sets.lastOrNull { it.kind == "work" && it.side == "R" } ?: last
            val switchRest = lastLeft?.restSec ?: (machine?.sideSwitchRestSec ?: 20)
            val fullRest = lastRight.restSec
            val leftNew = lastRight.copy(
                side = "L",
                setIndex = nextIdx,
                restSec = switchRest,
                done = false,
                actualReps = null,
                hitFailureEarly = false,
            )
            val rightNew = lastRight.copy(
                side = "R",
                setIndex = nextIdx,
                restSec = fullRest,
                done = false,
                actualReps = null,
                hitFailureEarly = false,
            )
            list.add(lastI + 1, leftNew)
            list.add(lastI + 2, rightNew)
            return step.copy(sets = list, done = false)
        }
        if (last.rir == 0 && !last.done) {
            list[lastI] = last.copy(rir = 2)
        }
        list.add(lastI + 1, last.copy(setIndex = last.setIndex + 1, done = false, actualReps = null, hitFailureEarly = false))
        return step.copy(sets = list, done = false)
    }

    /** Appends one more working round (L+R pair on unilateral lifts) and records the override in tweaks. */
    fun addSetToStep(state: WeightsState, stepIndex: Int, maxWorkSets: Int = 8): WeightsState {
        val session = state.activeSession ?: return state
        if (stepIndex !in session.steps.indices) return state
        val step = session.steps[stepIndex]
        if (step.type != "lift") return state
        val curWorkRounds = countWorkRounds(step)
        if (curWorkRounds >= maxWorkSets) return state
        val updatedStep = addWorkSet(step)
        if (updatedStep == step) return state
        val nextSteps = session.steps.toMutableList().also { it[stepIndex] = updatedStep }
        val nextWorkRounds = countWorkRounds(updatedStep)
        val nextTweaks = session.tweaks.copy(
            setCountOverrides = session.tweaks.setCountOverrides + (step.stationId to nextWorkRounds),
        )
        return state.copy(
            activeSession = session.copy(
                steps = nextSteps,
                estimatedMin = estimateSessionMinutes(nextSteps),
                tweaks = nextTweaks,
            ),
        )
    }

    /** Removes the last undone working round from the lift at [stepIndex] (never removing completed sets or the active round). */
    fun removeUndoneSetFromStep(state: WeightsState, stepIndex: Int): WeightsState {
        val session = state.activeSession ?: return state
        if (stepIndex !in session.steps.indices) return state
        val step = session.steps[stepIndex]
        if (step.type != "lift") return state
        val updatedStep = removeLastWorkSet(step)
        if (updatedStep == step) return state
        val nextSteps = session.steps.toMutableList().also { it[stepIndex] = updatedStep }
        val nextWorkRounds = countWorkRounds(updatedStep)
        val nextTweaks = session.tweaks.copy(
            setCountOverrides = session.tweaks.setCountOverrides + (step.stationId to nextWorkRounds),
        )
        return state.copy(
            activeSession = session.copy(
                steps = nextSteps,
                estimatedMin = estimateSessionMinutes(nextSteps),
                tweaks = nextTweaks,
            ),
        )
    }

    /**
     * Nudges weights for the active undone set of [step]:
     * - On a working set: shifts all remaining undone working sets by [stepsDelta].
     * - On a warm-up set: shifts the warm-up cleanly (main pins on stacks), keeps the matching opposite side
     *   in the same warm-up round synced, scales all undone working sets proportionally (capped at ±2 ladder steps
     *   per warm-up nudge so light warm-ups never cause wild working-set jumps), and re-centers any subsequent
     *   warm-up round (e.g. WU 2) at 75%.
     */
    fun nudgeStepWeight(step: WorkoutStep, machine: GymMachine, stepsDelta: Int): WorkoutStep {
        if (stepsDelta == 0 || machine.loadType == "bodyweight" || machine.loadType == "cardio") return step
        val firstUndoneIdx = step.sets.indexOfFirst { !it.done }
        if (firstUndoneIdx < 0) return step
        val curSet = step.sets[firstUndoneIdx]

        if (curSet.kind != "warmup") {
            val updated = step.sets.mapIndexed { sIdx, s ->
                if (!s.done && (s.kind == "work" || sIdx == firstUndoneIdx)) {
                    s.copy(weightKg = ScienceEngine.nudgeWeightKg(machine, s.weightKg, stepsDelta))
                } else {
                    s
                }
            }
            return step.copy(sets = updated)
        }

        val warmupMainPinOnly = machine.loadType == "stack" || machine.loadType == "plate_per_side"
        val newCurWuKg = ScienceEngine.nudgeWeightKg(machine, curSet.weightKg, stepsDelta, mainPinOnly = warmupMainPinOnly)
        val oldWuMech = ScienceEngine.totalMechanicalKg(machine, curSet.weightKg)
        val newWuMech = ScienceEngine.totalMechanicalKg(machine, newCurWuKg)
        val ratio = if (oldWuMech > 0.01 && newWuMech > 0.01) newWuMech / oldWuMech else 1.0

        val firstUndoneWork = step.sets.firstOrNull { !it.done && it.kind == "work" }
        val newWorkKg = if (firstUndoneWork != null) {
            val oldWorkMech = ScienceEngine.totalMechanicalKg(machine, firstUndoneWork.weightKg)
            val rawScaledDisp = ScienceEngine.displayedFromTotalKg(machine, oldWorkMech * ratio)
            var candidate = ScienceEngine.snapMachineLoadKg(machine, rawScaledDisp)
            val maxUp = ScienceEngine.nudgeWeightKg(machine, firstUndoneWork.weightKg, +2)
            val maxDown = ScienceEngine.nudgeWeightKg(machine, firstUndoneWork.weightKg, -2)
            if (stepsDelta > 0) {
                if (candidate <= firstUndoneWork.weightKg + 1e-4 && abs(newCurWuKg - curSet.weightKg) > 1e-4) {
                    candidate = ScienceEngine.nudgeWeightKg(machine, firstUndoneWork.weightKg, +1)
                }
                if (candidate > maxUp) candidate = maxUp
            } else if (stepsDelta < 0) {
                if (candidate >= firstUndoneWork.weightKg - 1e-4 && abs(newCurWuKg - curSet.weightKg) > 1e-4) {
                    candidate = ScienceEngine.nudgeWeightKg(machine, firstUndoneWork.weightKg, -1)
                }
                if (candidate < maxDown) candidate = maxDown
            }
            if (candidate < newCurWuKg) {
                ScienceEngine.snapMachineLoadKg(machine, newCurWuKg)
            } else {
                candidate
            }
        } else {
            null
        }
        val newWorkMech = newWorkKg?.let { ScienceEngine.totalMechanicalKg(machine, it) }

        val updatedSets = step.sets.mapIndexed { sIdx, s ->
            when {
                s.done -> s
                sIdx == firstUndoneIdx -> s.copy(weightKg = newCurWuKg)
                s.kind == "warmup" && s.warmupIndex == curSet.warmupIndex && s.side.isNotBlank() ->
                    s.copy(weightKg = newCurWuKg)
                s.kind == "work" && newWorkKg != null -> s.copy(weightKg = newWorkKg)
                s.kind == "warmup" && sIdx > firstUndoneIdx && newWorkKg != null -> {
                    val midDisp = ScienceEngine.displayedFromTotalKg(machine, (newWorkMech ?: 0.0) * 0.75)
                    var snappedMid = ScienceEngine.snapMachineLoadKg(machine, midDisp, mainPinOnly = warmupMainPinOnly)
                    if (snappedMid < newCurWuKg) snappedMid = newCurWuKg
                    if (snappedMid > newWorkKg) snappedMid = newWorkKg
                    s.copy(weightKg = snappedMid)
                }
                else -> s
            }
        }
        return step.copy(sets = updatedSets)
    }

    /** Skips the current undone warm-up set (removing it from the step without triggering rest). */
    fun skipCurrentWarmupSet(state: WeightsState, stepIndex: Int): WeightsState {
        val session = state.activeSession ?: return state
        if (stepIndex !in session.steps.indices) return state
        val step = session.steps[stepIndex]
        val firstUndoneIdx = step.sets.indexOfFirst { !it.done }
        if (firstUndoneIdx < 0 || step.sets[firstUndoneIdx].kind != "warmup") return state
        val remaining = step.sets.toMutableList().also { it.removeAt(firstUndoneIdx) }
        val remainingWarmups = remaining.filter { it.kind == "warmup" }
        val isUniWu = remainingWarmups.any { it.side.isNotBlank() }
        val reindexed = if (isUniWu) {
            val distinctRounds = remainingWarmups.map { it.warmupIndex }.distinct().sorted()
            val roundMap = distinctRounds.withIndex().associate { (i, old) -> old to (i + 1) }
            remaining.map { s ->
                if (s.kind == "warmup") {
                    s.copy(warmupIndex = roundMap[s.warmupIndex] ?: 1, warmupTotal = distinctRounds.size)
                } else {
                    s
                }
            }
        } else {
            val total = remainingWarmups.size
            var wuCounter = 0
            remaining.map { s ->
                if (s.kind == "warmup") {
                    wuCounter++
                    s.copy(warmupIndex = wuCounter, warmupTotal = total)
                } else {
                    s
                }
            }
        }
        val nextSteps = session.steps.toMutableList().also { it[stepIndex] = step.copy(sets = reindexed) }
        return state.copy(
            activeSession = session.copy(
                steps = nextSteps,
                estimatedMin = estimateSessionMinutes(nextSteps),
            ),
        )
    }

    /**
     * Re-plans the session with [newTweaks] while keeping everything the athlete already did
     * (completed steps and partially logged stations). Only the not-yet-started part is rebuilt.
     */
    fun rebuildPreservingProgress(
        state: WeightsState,
        newTweaks: SessionTweaks,
        nowMs: Long = System.currentTimeMillis(),
    ): WorkoutSession {
        val old = state.activeSession ?: return createDynamicSession(state, nowMs = nowMs, tweaks = newTweaks)
        val isExtCardio = { st: WorkoutStep -> st.type == "cardio" && st.id.startsWith("step_ext_") }
        val kept = old.steps.filter { st -> st.done || st.sets.any { it.done } || isExtCardio(st) }

        if (kept.isEmpty()) {
            val fresh = createDynamicSession(state, nowMs = nowMs, tweaks = newTweaks)
            return fresh.copy(
                id = old.id.ifBlank { fresh.id },
                startedAt = old.startedAt,
                phase = if (old.phase == "summary") "briefing" else old.phase,
                busyIds = old.busyIds,
                bpmSamples = old.bpmSamples,
                hrSamples = old.hrSamples,
                activeGroupSecret = old.activeGroupSecret,
                planRevision = old.planRevision,
                planChangeOrigin = old.planChangeOrigin,
                planChangeNote = old.planChangeNote,
                feedbackNote = old.feedbackNote,
            )
        }

        val keptLiftIds = kept.filter { it.type == "lift" }.map { it.stationId }.toSet()
        val keptLiftMovements = keptLiftIds.mapNotNull { FloorCatalog.getMachineById(it)?.movement }.toSet()
        val explicitNewIds = (newTweaks.addedStationIds + newTweaks.swaps.values).toSet()
        val hasWarmup = kept.any { it.type == "warmup" }
        val hasCardio = kept.any { it.type == "cardio" && !isExtCardio(it) }
        val consumed = (estimateSessionSeconds(kept.filterNot { isExtCardio(it) && !it.done }) / 60.0).roundToInt()
        val effectiveSplitId = newTweaks.splitId?.takeIf { it.isNotBlank() } ?: old.splitId.takeIf { SPLIT_TEMPLATES.containsKey(it) }
        val fresh = createDynamicSession(
            state = state,
            requestedSplitId = effectiveSplitId,
            nowMs = nowMs,
            tweaks = newTweaks,
            excludeStationIds = keptLiftIds,
            consumedMin = consumed,
            skipWarmup = hasWarmup,
            skipCardioStep = hasCardio,
        )
        val filteredFreshSteps = fresh.steps.filter { st ->
            if (st.type != "lift" || st.stationId in explicitNewIds) return@filter true
            val candM = FloorCatalog.getMachineById(st.stationId) ?: return@filter true
            // Always block duplicate squats/compounds of an already-started movement, while allowing
            // complementary isolation/posterior accessories (e.g., Glute Kickback or Back Ext after Hip Thrust).
            if (candM.movement == "squat" && "squat" in keptLiftMovements) return@filter false
            if (candM.compound && candM.movement in keptLiftMovements) return@filter false
            true
        }
        val keptCore = kept.filterNot { isExtCardio(it) && !it.done }
        val extPending = kept.filter { isExtCardio(it) && !it.done }
        val merged = keptCore + filteredFreshSteps + extPending
        val curId = old.steps.getOrNull(old.currentStepIndex)?.id
        val idx = merged.indexOfFirst { it.id == curId && !it.done }.takeIf { it >= 0 }
            ?: merged.indexOfFirst { !it.done }.takeIf { it >= 0 }
            ?: merged.lastIndex
        val allDone = merged.all { it.done }
        return fresh.copy(
            id = old.id,
            createdAt = old.createdAt,
            startedAt = old.startedAt,
            completedAt = if (allDone) old.completedAt else null,
            lastStepDoneAt = old.lastStepDoneAt,
            phase = if (!allDone && old.phase == "summary") "active" else old.phase,
            splitName = resolveDynamicSplitName(
                baseSplitId = fresh.splitId,
                baseSplitName = SPLIT_TEMPLATES[fresh.splitId]?.name ?: fresh.splitName,
                steps = merged,
            ),
            steps = merged,
            currentStepIndex = idx,
            estimatedMin = estimateSessionMinutes(merged),
            busyIds = old.busyIds,
            bpmSamples = old.bpmSamples,
            hrSamples = old.hrSamples,
            activeGroupSecret = old.activeGroupSecret,
            planRevision = old.planRevision,
            planChangeOrigin = old.planChangeOrigin,
            planChangeNote = old.planChangeNote,
            feedbackNote = old.feedbackNote,
        )
    }

    fun buildLiftStepForMachine(
        machine: GymMachine,
        athlete: AthleteProfile,
        meso: MesocyclePhase,
        readiness: com.tsuro.weights.model.ReadinessSnapshot,
        rustMult: Double = 1.0,
        targetMinutes: Int = 45,
        activePains: Set<String> = emptySet(),
        partnerMode: Boolean = false,
    ): WorkoutStep {
        val primaryGoalId = ScienceEngine.derivePrimaryGoalId(ScienceEngine.normalizeAthleteGoals(athlete))
        val goalProfile = ScienceEngine.GOAL_PROFILES[primaryGoalId] ?: ScienceEngine.GOAL_PROFILES.getValue("max_strength")
        val climber = ScienceEngine.isClimberAthlete(athlete)

        val repWindow = when (machine.tier) {
            "t1_upper", "t2_lean_legs" -> meso.compoundWindow
            "t3_posterior" -> meso.posteriorWindow
            else -> meso.isolationWindow
        }
        val repMin = repWindow.first
        val repMax = repWindow.second
        val targetReps = ((repMin + repMax) / 2.0).roundToInt()

        // Volume landmarks & tissue safety caps
        val focusMuscles = ScienceEngine.FOCUS_AREAS
            .filter { athlete.focusAreas.contains(it.id) }
            .flatMap { it.muscles }
            .toSet()
        val matchesFocus = machine.muscles.keys.any { focusMuscles.contains(it) }

        var rawWorkSets = when {
            machine.id == "m_lower_back" -> 2
            climber && machine.tier == "t2_lean_legs" -> 2
            primaryGoalId == "endurance" -> 2
            primaryGoalId == "hypertrophy" && targetMinutes >= 52 && machine.compound -> 4
            matchesFocus -> 3
            athlete.focusAreas.isNotEmpty() && !machine.compound -> 2
            else -> 3
        }
        rawWorkSets = max(1, (rawWorkSets * meso.setMult * readiness.setMult).roundToInt())
        if (machine.id == "m_lower_back") rawWorkSets = min(2, rawWorkSets)

        var baseRest = when (machine.tier) {
            "t1_upper", "t2_lean_legs" -> {
                if (primaryGoalId == "max_strength" && meso.block == 1 && meso.week <= 2) 120
                else goalProfile.compoundRestSec
            }
            "t3_posterior" -> goalProfile.posteriorRestSec
            else -> goalProfile.isolationRestSec
        }
        if (meso.deload) baseRest = max(60, baseRest - 25)

        // Resolve working weight
        val existingRec = athlete.lifts[machine.id]
            ?: if (machine.id == "m_pullup") athlete.lifts["m_lat_pull"] else null

        val workingKg = if (machine.loadType == "bodyweight") {
            0.0
        } else {
            val e1rm = ScienceEngine.resolveMachineE1rm(machine, existingRec)
            val sameOrHigherReps = existingRec == null || existingRec.lastRepMax <= 0 || repMax >= existingRec.lastRepMax
            val sameOrLowerReps = existingRec == null || existingRec.lastRepMax <= 0 || repMax <= existingRec.lastRepMax
            val stepDownDamper = if (!meso.deload && existingRec?.progressionState == "step_down" && !sameOrHigherReps) 0.94 else 1.0
            val effectiveLoadMult = (1.0 + meso.loadDelta) * readiness.loadMult * rustMult * stepDownDamper
            val targetTotalKg = ScienceEngine.inverseEpleyKg(e1rm * effectiveLoadMult, targetReps, meso.rir)
            val rawDisp = ScienceEngine.displayedFromTotalKg(machine, targetTotalKg)
            var snapped = ScienceEngine.snapMachineLoadKg(machine, rawDisp)

            // Anti-stall step_up guarantee on non-deload, fresh days when staying in the same or lower rep range
            // (moving UP in rep range e.g. 5 reps -> 10 reps trusts inverse Epley instead of forcing a 5RM+ load).
            if (!meso.deload && sameOrLowerReps && readiness.loadMult >= 0.99 && existingRec?.progressionState == "step_up") {
                val prevW = existingRec.lastWorkingKg
                if ((prevW > 0.0 || ScienceEngine.canUseZeroPlates(machine)) && snapped <= prevW + 1e-4) {
                    snapped = ScienceEngine.nudgeWeightKg(machine, prevW, +1)
                }
            }
            // Only enforce strict < lastWorkingKg step_down when staying in the same or higher rep range
            // (moving down to a heavier low-rep week uses the 0.94 caution damper above instead).
            if (!meso.deload && sameOrHigherReps && existingRec?.progressionState == "step_down") {
                val prevW = existingRec.lastWorkingKg
                if (prevW > 0.0 && snapped >= prevW - 1e-4) {
                    snapped = ScienceEngine.nudgeWeightKg(machine, prevW, -1)
                }
            }
            snapped
        }

        val sets = mutableListOf<LiftSet>()

        fun appendSet(template: LiftSet, switchRest: Int = machine.sideSwitchRestSec) {
            if (machine.unilateral) {
                sets += template.copy(side = "L", restSec = switchRest)
                sets += template.copy(side = "R")
            } else {
                sets += template
            }
        }

        // Warm-up ramp sets for heavy compounds (balance warm-up intensity against plate-changing effort;
        // collapse to 1 clean warm-up whenever WU 1 & WU 2 aren't meaningfully separated or require fussy plate stripping)
        val totalWorkMechanical = ScienceEngine.totalMechanicalKg(machine, workingKg)
        if (machine.compound && machine.loadType != "bodyweight" && totalWorkMechanical >= 25.0) {
            val isPlateLoaded = machine.loadType == "plate_per_side"
            val wantTwoWarmups = !meso.deload && when {
                partnerMode && isPlateLoaded -> totalWorkMechanical >= 120.0
                else -> repMax <= 7 || totalWorkMechanical >= 65.0
            }
            val wu1Cand = if (isPlateLoaded) {
                ScienceEngine.choosePlateFriendlyWarmupKg(
                    machine = machine,
                    workingPerSideKg = workingKg,
                    targetFraction = 0.50,
                    partnerMode = partnerMode,
                )
            } else {
                ScienceEngine.snapMachineLoadKg(
                    machine,
                    ScienceEngine.displayedFromTotalKg(machine, totalWorkMechanical * 0.50),
                    mainPinOnly = true,
                )
            }
            val wu2Cand = if (isPlateLoaded) {
                ScienceEngine.choosePlateFriendlyWarmupKg(
                    machine = machine,
                    workingPerSideKg = workingKg,
                    targetFraction = 0.75,
                    partnerMode = partnerMode,
                    minPerSideKg = wu1Cand,
                )
            } else {
                ScienceEngine.snapMachineLoadKg(
                    machine,
                    ScienceEngine.displayedFromTotalKg(machine, totalWorkMechanical * 0.75),
                    mainPinOnly = true,
                )
            }
            val wu1Mech = ScienceEngine.totalMechanicalKg(machine, wu1Cand)
            val wu2Mech = ScienceEngine.totalMechanicalKg(machine, wu2Cand)
            val wu2ExtraPlateEffort = if (isPlateLoaded) {
                val baseDirect = ScienceEngine.plateChangeEffort(wu1Cand, workingKg)
                max(
                    0.0,
                    ScienceEngine.plateChangeEffort(wu1Cand, wu2Cand) +
                        ScienceEngine.plateChangeEffort(wu2Cand, workingKg) - baseDirect,
                )
            } else {
                0.0
            }
            val hasRealTwoStepRamp = wantTwoWarmups &&
                (wu2Mech - wu1Mech) >= 7.0 &&
                (totalWorkMechanical - wu2Mech) >= 7.0 &&
                (totalWorkMechanical - wu1Mech) >= 18.0 &&
                !(isPlateLoaded && wu2ExtraPlateEffort > 0.1 && totalWorkMechanical < 90.0)

            if (hasRealTwoStepRamp) {
                appendSet(
                    LiftSet(
                        kind = "warmup",
                        warmupIndex = 1,
                        warmupTotal = 2,
                        setIndex = 0,
                        targetReps = 8,
                        repMin = 8,
                        repMax = 8,
                        weightKg = wu1Cand,
                        rir = 4,
                        restSec = 60,
                    ),
                    switchRest = 15,
                )
                appendSet(
                    LiftSet(
                        kind = "warmup",
                        warmupIndex = 2,
                        warmupTotal = 2,
                        setIndex = 0,
                        targetReps = 4,
                        repMin = 4,
                        repMax = 4,
                        weightKg = wu2Cand,
                        rir = 3,
                        restSec = 75,
                    ),
                    switchRest = 15,
                )
            } else {
                val wuKg = if (isPlateLoaded) {
                    ScienceEngine.choosePlateFriendlyWarmupKg(
                        machine = machine,
                        workingPerSideKg = workingKg,
                        targetFraction = 0.58,
                        partnerMode = partnerMode,
                    )
                } else {
                    val wuDisp = ScienceEngine.displayedFromTotalKg(machine, totalWorkMechanical * 0.58)
                    ScienceEngine.snapMachineLoadKg(machine, wuDisp, mainPinOnly = true)
                }
                appendSet(
                    LiftSet(
                        kind = "warmup",
                        warmupIndex = 1,
                        warmupTotal = 1,
                        setIndex = 0,
                        targetReps = 8,
                        repMin = 8,
                        repMax = 8,
                        weightKg = wuKg,
                        rir = 4,
                        restSec = 60,
                    ),
                    switchRest = 15,
                )
            }
        }

        val bwBonus = if (machine.loadType == "bodyweight") (existingRec?.repBonus ?: 0) else 0
        for (idx in 1..rawWorkSets) {
            val isFinalSet = idx == rawWorkSets
            val gripSensitive = "fingers" in activePains && (machine.jointStress["fingers"] ?: 0.0) >= 0.45
            val allowFailureLast =
                isFinalSet && !meso.deload && !machine.compound && machine.id != "m_lower_back" && !gripSensitive &&
                    (primaryGoalId == "hypertrophy" || primaryGoalId == "fat_loss")
            val setRir = when {
                machine.id == "m_lower_back" -> max(2, meso.rir)
                allowFailureLast -> 0
                else -> meso.rir
            }
            appendSet(
                LiftSet(
                    kind = "work",
                    setIndex = idx,
                    targetReps = targetReps + bwBonus,
                    repMin = repMin + bwBonus,
                    repMax = repMax + bwBonus,
                    weightKg = workingKg,
                    rir = setRir,
                    restSec = baseRest,
                ),
            )
        }

        val savedCue = athlete.formNotes[machine.id]?.pinnedCue?.takeIf { it.isNotBlank() }
        val rationale = buildString {
            val prevRepsStr = existingRec?.lastReps?.takeIf { it.isNotEmpty() }?.joinToString("/")
            val prevWStr = existingRec?.lastWorkingKg
                ?.takeIf { it > 0.0 || ScienceEngine.canUseZeroPlates(machine) }
                ?.let { ScienceEngine.formatSetLoadDisplay(machine, it) }
            when {
                meso.deload -> {
                    append("Deload −10% load · $rawWorkSets crisp sets (stop ~3 reps shy of failure)")
                }
                machine.loadType == "bodyweight" -> {
                    if (prevRepsStr != null) append("Last: $prevRepsStr · hit ${repMax + bwBonus} reps on all sets to progress")
                    else append("Bodyweight baseline · stop ${meso.rir} reps shy of failure")
                }
                existingRec == null || !existingRec.calibrated -> {
                    append("First exposure · calibrates automatically after Set 1")
                }
                existingRec.progressionState == "step_up" && workingKg > existingRec.lastWorkingKg + 0.05 -> {
                    append("▲ +1 step")
                    if (prevRepsStr != null && prevWStr != null) append(" (hit $prevRepsStr @ $prevWStr last time)")
                }
                existingRec.progressionState == "step_down" -> {
                    append("▼ Eased load")
                    if (prevRepsStr != null && prevWStr != null) append(" (last: $prevRepsStr @ $prevWStr)")
                }
                else -> {
                    val curW = ScienceEngine.formatSetLoadDisplay(machine, workingKg)
                    if (prevRepsStr != null) {
                        append("Last: $prevRepsStr")
                        if (prevWStr != null && abs(workingKg - existingRec.lastWorkingKg) > 0.05) {
                            append(" @ $prevWStr → $curW")
                        }
                        append(" · hit all $repMax reps to step up")
                    } else {
                        append("Target $repMin–$repMax reps · leave ${meso.rir} RIR")
                    }
                }
            }
            if (!meso.deload && climber && machine.tier == "t2_lean_legs" && rawWorkSets <= 2) {
                append(" · 2 sets (climber leg cap)")
            }
            if (!meso.deload && readiness.loadMult < 0.99) {
                append(" · eased for readiness")
            }
        }
        return WorkoutStep(
            id = "step_lf_${machine.id}_${UUID.randomUUID().toString().take(6)}",
            type = "lift",
            stationId = machine.id,
            stationName = machine.name,
            gymLabel = machine.gymLabel,
            zoneCode = machine.zoneCode,
            setup = machine.setup,
            cue = savedCue ?: machine.cue,
            sets = sets,
            rationale = rationale,
        )
    }

    /** Produces a plain-English summary of today's workout intent so the user can decide whether to tweak or skip deload. */
    fun describeSessionIntent(
        state: WeightsState,
        session: WorkoutSession,
        nowMs: Long = System.currentTimeMillis(),
    ): SessionIntentBrief {
        val ath = state.athlete
        val meso = ScienceEngine.getMesocyclePhase(ath, session.mesoWeek)
        val recentLifts21d = state.history.count { !it.isFingerSession && it.date in (nowMs - 21 * 86_400_000L)..nowMs }
        val nextWeek = meso.week + 1
        val nextPhase = ScienceEngine.getMesocyclePhase(ath, nextWeek)
        val sleepNote = ath.sleepHours?.takeIf { it < 6.5 }?.let { "Sleep ${ScienceEngine.formatKgNumber(it)}h" }
        val freqNote = if (recentLifts21d >= 2) "$recentLifts21d lifts in last 21d" else null
        val contextBits = listOfNotNull(freqNote, sleepNote).joinToString(" · ")

        if (session.splitId == "cardio_core") {
            return SessionIntentBrief(
                headline = "Active Recovery · Cardio & Core",
                why = buildString {
                    append("Low-stress flush to keep blood moving without taxing lifting recovery")
                    if (contextBits.isNotBlank()) append(" ($contextBits)")
                    append(".")
                },
                effortRule = "Conversational Zone 2 + controlled core — zero grinding.",
            )
        }

        if (session.isDeload || meso.deload) {
            return SessionIntentBrief(
                headline = "Recovery Deload · W${meso.week}/${meso.totalWeeks}",
                why = buildString {
                    append("Scheduled recovery week")
                    if (contextBits.isNotBlank()) append(" ($contextBits)")
                    append(" to shed fatigue before ${nextPhase.name} (${nextPhase.compoundWindow.first}–${nextPhase.compoundWindow.second} reps). ")
                    append("Keep it quick & light — or skip straight to ${nextPhase.name} if you feel fresh.")
                },
                effortRule = "2 light sets/lift (−10% load) · stop ~3 reps short of failure.",
                canSkipDeload = true,
                nextNonDeloadWeek = nextWeek,
                nextNonDeloadLabel = nextPhase.name,
            )
        }

        val rirText = if (meso.rir <= 1) "1 rep in reserve (heavy)" else "${meso.rir} reps in reserve"
        val phaseGoal = when {
            meso.block >= 2 -> "Heavy neural strength (${meso.compoundWindow.first}–${meso.compoundWindow.second} reps) — recruit max force with full rest."
            meso.compoundWindow.second <= 8 -> "Heavy force week (${meso.compoundWindow.first}–${meso.compoundWindow.second} reps) — push loads cleanly before deload."
            else -> "Progressive volume (${meso.compoundWindow.first}–${meso.compoundWindow.second} reps) — build muscle & technique base."
        }
        return SessionIntentBrief(
            headline = "${meso.name} · W${meso.week}/${meso.totalWeeks}",
            why = buildString {
                append(phaseGoal)
                if (contextBits.isNotBlank()) append(" ($contextBits)")
            },
            effortRule = "Leave $rirText · hit top reps on every set to earn +1 step next time.",
        )
    }

    private fun attachCoLocatedPartnerSteps(
        steps: List<WorkoutStep>,
        partner: PartnerProfile,
        overrides: Map<String, FloorOverride>,
    ): List<WorkoutStep> {
        return steps.map { step ->
            if (step.type != "lift") {
                step.copy(
                    partner = PartnerStepInfo(
                        name = partner.name,
                        stationId = step.stationId,
                        stationName = step.stationName,
                        distanceM = 0.0,
                        shared = true,
                        prescription = "${(step.durationSec / 60).coerceAtLeast(1)} min side-by-side",
                    ),
                )
            } else {
                val myMachine = FloorCatalog.getMachineById(step.stationId)
                val rx = when (myMachine?.loadType) {
                    "plate_per_side" -> "Work in together · swap plates between sets"
                    "plate_held" -> "Alternate sets · swap chest plate between sets"
                    "dumbbell" -> "Work in together · grab your own DBs"
                    "bodyweight" -> "Alternate sets together"
                    else -> "Share stack · flip pin between sets (+20s rest)"
                }
                step.copy(
                    partner = PartnerStepInfo(
                        name = partner.name,
                        stationId = myMachine?.id ?: step.stationId,
                        stationName = myMachine?.shortName ?: step.stationName,
                        distanceM = 0.0,
                        shared = true,
                        prescription = rx,
                    ),
                )
            }
        }
    }

    /**
     * Builds a workout that matches your partner's exact ordered station list (same machines, same order)
     * while calculating YOUR OWN personalized working weights, warm-ups, rep targets, and RIR.
     * Any steps you have already completed or started today are preserved.
     */
    private fun adjustStepWorkSetCount(step: WorkoutStep, targetWorkSets: Int): WorkoutStep {
        val desired = targetWorkSets.coerceIn(1, 8)
        var cur = step
        var curWork = countWorkRounds(cur)
        while (curWork < desired) {
            val next = addWorkSet(cur)
            if (next == cur) break
            cur = next
            curWork++
        }
        while (curWork > desired) {
            val next = removeLastWorkSet(cur)
            if (next == cur) break
            cur = next
            curWork--
        }
        return cur
    }

    fun buildSyncedPartnerSession(
        state: WeightsState,
        partnerName: String,
        pairSecret: String,
        partnerSplitId: String,
        partnerSplitName: String,
        partnerStationIds: List<String>,
        partnerSetCounts: Map<String, Int> = emptyMap(),
        sharedMaxMinutes: Int? = null,
        fixedSetsPerLift: Int? = null,
        matchPartnerSets: Boolean = true,
        partnerCardioMode: String = "zone2",
        partnerCardioMin: Int = 12,
        partnerPlanVersion: Long = 0L,
        partnerPlanOrigin: String = "",
        partnerPlanChangeNote: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ): WorkoutSession {
        val validMachines = partnerStationIds.mapNotNull { FloorCatalog.getMachineById(it) }
        if (validMachines.isEmpty()) {
            return createDynamicSession(
                state = state,
                requestedSplitId = partnerSplitId.takeIf { SPLIT_TEMPLATES.containsKey(it) },
                nowMs = nowMs,
            )
        }
        val athlete = state.athlete
        val readiness = ScienceEngine.evaluateReadiness(athlete, nowMs)
        val meso = ScienceEngine.getMesocyclePhase(athlete)
        val activePains = activePainJoints(athlete, nowMs)
        val hoursSinceLast = athlete.lastWorkoutAt?.let { (nowMs - it) / 3_600_000.0 } ?: 72.0
        val rustMult = if (hoursSinceLast > 14 * 24.0) 0.96 else 1.0

        val old = state.activeSession
        val keptSteps = old?.steps
            ?.filter { it.done || it.sets.any { s -> s.done } }
            .orEmpty()
        val consumedKeptIds = mutableSetOf<String>()

        val firstCardioIdx = validMachines.indexOfFirst { it.loadType == "cardio" }
        val lastCardioIdx = validMachines.indexOfLast { it.loadType == "cardio" }
        val effectiveTargetMin = sharedMaxMinutes?.coerceIn(MIN_SESSION_MIN, MAX_SESSION_MIN) ?: athlete.targetMinutes

        val builtSteps = validMachines.mapIndexed { idx, m ->
            val isWarmup = m.loadType == "cardio" && idx == 0 && idx == firstCardioIdx && validMachines.size > 1
            val kept = keptSteps.firstOrNull { st ->
                st.id !in consumedKeptIds &&
                    st.stationId == m.id &&
                    if (m.loadType == "cardio") (st.type == "warmup") == isWarmup else st.type == "lift"
            }
            if (kept != null) {
                consumedKeptIds += kept.id
                if (!kept.done && kept.type == "lift") {
                    val desiredSets = when {
                        fixedSetsPerLift != null -> fixedSetsPerLift
                        matchPartnerSets && partnerSetCounts[m.id] != null -> partnerSetCounts[m.id]
                        else -> null
                    }
                    if (desiredSets != null) adjustStepWorkSetCount(kept, desiredSets) else kept
                } else {
                    kept
                }
            } else if (m.loadType == "cardio") {
                if (isWarmup) {
                    WorkoutStep(
                        id = "step_wu_${UUID.randomUUID().toString().take(8)}",
                        type = "warmup",
                        stationId = m.id,
                        stationName = "${m.name} · Warm-up",
                        gymLabel = m.gymLabel,
                        zoneCode = m.zoneCode,
                        setup = m.setup,
                        cue = "4 min progressive pulse raise together",
                        durationSec = 240,
                        cardioMode = "warmup",
                        targetHrZone = "Z1–Z2",
                    )
                } else if (idx == lastCardioIdx && partnerCardioMode == "vo2_4x3") {
                    buildVo2Step(m, rounds = if (partnerCardioMin <= 14) 3 else 4)
                } else {
                    buildZone2Step(m, partnerCardioMin.coerceIn(6, 35))
                }
            } else {
                val baseLift = buildLiftStepForMachine(
                    machine = m,
                    athlete = athlete,
                    meso = meso,
                    readiness = readiness,
                    rustMult = rustMult,
                    targetMinutes = effectiveTargetMin,
                    activePains = activePains,
                    partnerMode = true,
                )
                val desiredSets = when {
                    fixedSetsPerLift != null -> fixedSetsPerLift
                    matchPartnerSets && partnerSetCounts[m.id] != null -> partnerSetCounts[m.id]
                    sharedMaxMinutes != null -> if (sharedMaxMinutes <= 35) 2 else 3
                    else -> null
                }
                if (desiredSets != null) adjustStepWorkSetCount(baseLift, desiredSets) else baseLift
            }
        }.toMutableList()

        // Retain any already-completed / started steps even if partner removed them from their remaining plan
        val orphanedCompleted = keptSteps.filter { it.id !in consumedKeptIds }
        if (orphanedCompleted.isNotEmpty()) {
            builtSteps.addAll(0, orphanedCompleted)
        }

        // When a shared max time is explicitly chosen (without locking a fixed set count or matching partner's exact sets),
        // equalize working sets across undone lifts so both partners finish every machine together inside the budget.
        val shouldAutoFitSets = sharedMaxMinutes != null && fixedSetsPerLift == null && !(matchPartnerSets && partnerSetCounts.isNotEmpty())
        if (shouldAutoFitSets) {
            val budget = effectiveTargetMin
            fun workCount(st: WorkoutStep) = countWorkRounds(st)
            fun isCompound(st: WorkoutStep) = FloorCatalog.getMachineById(st.stationId)?.compound == true

            var guard = 0
            while (estimateSessionMinutes(builtSteps) > budget + 2 && guard++ < 24) {
                val trimIdx = builtSteps.indices
                    .filter { i -> builtSteps[i].type == "lift" && !builtSteps[i].done && workCount(builtSteps[i]) > 2 }
                    .maxWithOrNull(compareBy<Int> { workCount(builtSteps[it]) }.thenBy { if (isCompound(builtSteps[it])) 0 else 1 })
                if (trimIdx != null) {
                    val before = builtSteps[trimIdx]
                    val trimmed = removeLastWorkSet(before)
                    if (trimmed != before) {
                        builtSteps[trimIdx] = trimmed
                        continue
                    }
                }
                val cardioIdx = builtSteps.indexOfLast { it.type == "cardio" && !it.done }
                if (cardioIdx >= 0) {
                    val cs = builtSteps[cardioIdx]
                    if (cs.cardioMode == "zone2" && cs.durationSec > 8 * 60) {
                        builtSteps[cardioIdx] = cs.copy(durationSec = max(8 * 60, cs.durationSec - 120))
                        continue
                    }
                    if (cs.cardioMode == "vo2_4x3" && cs.durationSec > 12 * 60) {
                        val cm = FloorCatalog.getMachineById(cs.stationId)
                        if (cm != null) {
                            builtSteps[cardioIdx] = buildVo2Step(cm, rounds = 3)
                            continue
                        }
                    }
                }
                break
            }

            guard = 0
            while (budget - estimateSessionMinutes(builtSteps) > 4 && guard++ < 24) {
                val growIdx = builtSteps.indices
                    .filter { i ->
                        val st = builtSteps[i]
                        val m = FloorCatalog.getMachineById(st.stationId)
                        st.type == "lift" && !st.done && m != null && m.id != "m_lower_back" && workCount(st) < 4
                    }
                    .minWithOrNull(compareBy<Int> { workCount(builtSteps[it]) }.thenBy { if (isCompound(builtSteps[it])) 0 else 1 })
                if (growIdx != null) {
                    val before = builtSteps[growIdx]
                    builtSteps[growIdx] = addWorkSet(before)
                    if (estimateSessionMinutes(builtSteps) > budget + 3) {
                        builtSteps[growIdx] = before
                        break
                    }
                    continue
                }
                val cardioIdx = builtSteps.indexOfLast { it.type == "cardio" && !it.done }
                if (cardioIdx >= 0 && builtSteps[cardioIdx].cardioMode == "zone2" && builtSteps[cardioIdx].durationSec < 20 * 60) {
                    val cs = builtSteps[cardioIdx]
                    builtSteps[cardioIdx] = cs.copy(durationSec = cs.durationSec + 120)
                    continue
                }
                break
            }
        } else if (sharedMaxMinutes != null && fixedSetsPerLift != null) {
            val cardioIdx = builtSteps.indexOfLast { it.type == "cardio" && !it.done }
            var guard = 0
            while (cardioIdx >= 0 && estimateSessionMinutes(builtSteps) > effectiveTargetMin + 3 && guard++ < 8) {
                val cs = builtSteps[cardioIdx]
                if (cs.cardioMode == "zone2" && cs.durationSec > 8 * 60) {
                    builtSteps[cardioIdx] = cs.copy(durationSec = max(8 * 60, cs.durationSec - 120))
                } else {
                    break
                }
            }
        }

        val partnerProfile = state.partner.copy(
            enabled = true,
            name = partnerName.ifBlank { state.partner.name },
            pairSecret = pairSecret,
        )
        val finalSteps = attachCoLocatedPartnerSteps(builtSteps, partnerProfile, state.floorOverrides)
        val tpl = SPLIT_TEMPLATES[partnerSplitId]
        val liftOrder = finalSteps.filter { it.type == "lift" }.map { it.stationId }.distinct()
        val matchedSetMap = finalSteps
            .filter { it.type == "lift" }
            .associate { st -> st.stationId to countWorkRounds(st) }
        val inProgressIdx = finalSteps.indexOfFirst { !it.done && it.sets.any { s -> s.done } }.takeIf { it >= 0 }
        val firstUndoneIdx = inProgressIdx ?: finalSteps.indexOfFirst { !it.done }.takeIf { it >= 0 } ?: 0
        val keepActivePhase = old != null && old.phase != "briefing" && old.phase != "summary"
        val finalEstMin = estimateSessionMinutes(finalSteps)
        val totalMatchedWorkSets = matchedSetMap.values.sum()
        val adaptationNote = when {
            partnerPlanChangeNote.isNotBlank() ->
                "${partnerProfile.name}: $partnerPlanChangeNote"
            sharedMaxMinutes != null ->
                "Synced with ${partnerProfile.name} · ${sharedMaxMinutes}m cap ($totalMatchedWorkSets shared sets, your own weights)"
            matchPartnerSets && partnerSetCounts.isNotEmpty() ->
                "Matched ${partnerProfile.name}'s ${finalSteps.size} stations & $totalMatchedWorkSets sets (your own weights)"
            else ->
                "Matched ${partnerProfile.name}'s ${finalSteps.size} stations (personalized loads)"
        }

        return WorkoutSession(
            id = old?.id?.ifBlank { null } ?: "sess_${nowMs}_${UUID.randomUUID().toString().take(6)}",
            createdAt = old?.createdAt?.takeIf { it > 0L } ?: nowMs,
            startedAt = old?.startedAt,
            phase = if (keepActivePhase) old!!.phase else "briefing",
            splitId = tpl?.id ?: partnerSplitId.ifBlank { old?.splitId ?: "upper_push_pull" },
            splitCode = tpl?.code ?: "SYNC",
            splitName = resolveDynamicSplitName(
                baseSplitId = tpl?.id ?: partnerSplitId,
                baseSplitName = partnerSplitName.ifBlank { tpl?.name ?: "Synced Partner Workout" },
                steps = finalSteps,
            ),
            splitReason = "Synced with ${partnerProfile.name} · exact same stations & sets, your own weights",
            mesoWeek = meso.week,
            mesoBlock = meso.block,
            mesoName = meso.name,
            mesoHeaderTag = meso.headerTag,
            mesoSummary = meso.summary,
            isDeload = meso.deload,
            isDiscounted = readiness.loadMult < 0.99 || rustMult < 0.99,
            readiness = readiness,
            durationTargetMin = effectiveTargetMin,
            estimatedMin = finalEstMin,
            currentStepIndex = if (keepActivePhase) firstUndoneIdx else 0,
            lastStepDoneAt = old?.lastStepDoneAt,
            busyIds = old?.busyIds.orEmpty(),
            bpmSamples = old?.bpmSamples.orEmpty(),
            hrSamples = old?.hrSamples.orEmpty(),
            feedbackNote = old?.feedbackNote.orEmpty(),
            adaptations = listOf(adaptationNote),
            steps = finalSteps,
            activeGroupSecret = pairSecret.ifBlank { null },
            planRevision = partnerPlanVersion,
            planChangeOrigin = partnerPlanOrigin,
            planChangeNote = partnerPlanChangeNote,
            tweaks = (old?.tweaks ?: SessionTweaks()).copy(
                durationMin = sharedMaxMinutes,
                splitId = tpl?.id,
                customOrder = liftOrder,
                setCountOverrides = if (matchPartnerSets || sharedMaxMinutes != null || fixedSetsPerLift != null) matchedSetMap else emptyMap(),
            ),
        )
    }

    /**
     * Returns true ONLY when the partner's remaining workout plan genuinely differs from [mySession]
     * and has not already been acknowledged via [syncedPlanVersion] / [WorkoutSession.planRevision].
     * Never triggers when a partner finishes a station, advances ahead, finishes their workout, or is on another day's briefing.
     */
    fun hasPartnerPlanDiverged(
        mySession: WorkoutSession,
        snap: LivePartnerSnapshot,
        syncedPlanVersion: Long,
    ): Boolean {
        if (snap.phase == "finished" || snap.phase == "summary") return false
        if (mySession.phase != "briefing" && snap.phase == "briefing") return false
        if (snap.planStationIds.isEmpty()) return false

        val knownVersion = max(syncedPlanVersion, mySession.planRevision)
        if (knownVersion > 0L && snap.planVersion <= knownVersion) return false

        val myUndoneIds = mySession.steps
            .filter { !it.done }
            .map { it.stationId }
        val partnerRelevantIds = if (mySession.phase == "briefing") {
            snap.planStationIds
        } else {
            // Subtract completed stations as a multiset (1-for-1) so finishing c_bike warm-up
            // does NOT strip the undone c_bike Zone 2 finisher!
            val doneCounts = mySession.steps
                .filter { it.done }
                .groupingBy { it.stationId }
                .eachCount()
                .toMutableMap()
            snap.planStationIds.filter { id ->
                val rem = doneCounts[id] ?: 0
                if (rem > 0) {
                    doneCounts[id] = rem - 1
                    false
                } else {
                    true
                }
            }
        }
        val stationsDiffer = partnerRelevantIds != myUndoneIds

        val mySetCounts = mySession.steps
            .filter { it.type == "lift" && !it.done }
            .associate { st -> st.stationId to countWorkRounds(st) }
        val setsDiffer = snap.planSetCounts.isNotEmpty() && mySetCounts.any { (stId, mySets) ->
            val pSets = snap.planSetCounts[stId]
            pSets != null && pSets != mySets
        }
        return stationsDiffer || setsDiffer
    }

    /**
     * Returns true when an incoming partner snapshot carries a newer explicit shared plan edit
     * originated by the partner (not echoed from [localDeviceId]) that can be auto-applied without prompting.
     */
    fun canAutoApplyPartnerPlan(
        mySession: WorkoutSession,
        snap: LivePartnerSnapshot,
        localDeviceId: String,
        syncedPlanVersion: Long,
    ): Boolean {
        if (snap.planVersion <= 0L) return false
        if (snap.planOrigin.isBlank() || snap.planOrigin == localDeviceId) return false
        val knownVersion = max(syncedPlanVersion, mySession.planRevision)
        if (snap.planVersion <= knownVersion) return false
        return hasPartnerPlanDiverged(mySession, snap, syncedPlanVersion)
    }

    /** Rough minutes a station would take today (used when restoring a removed station). */
    fun estimateStationMinutes(state: WeightsState, machineId: String): Int {
        val m = FloorCatalog.getMachineById(machineId) ?: return 0
        if (m.loadType == "cardio") return 12
        val sess = state.activeSession
        val meso = ScienceEngine.getMesocyclePhase(state.athlete, sess?.mesoWeek ?: state.athlete.mesocycle.week)
        val readiness = sess?.readiness ?: ScienceEngine.evaluateReadiness(state.athlete)
        val step = buildLiftStepForMachine(m, state.athlete, meso, readiness)
        return (estimateSessionSeconds(listOf(step)) / 60.0).roundToInt()
    }

    fun estimateSessionMinutes(steps: List<WorkoutStep>): Int =
        (estimateSessionSeconds(steps) / 60.0).roundToInt().coerceAtLeast(15)

    fun estimateSessionSeconds(steps: List<WorkoutStep>): Int {
        var totalSec = 0
        for (st in steps) {
            if (st.type == "warmup" || st.type == "cardio") {
                totalSec += st.durationSec + 45
            } else {
                for (s in st.sets) {
                    totalSec += 42 + s.restSec
                }
                totalSec += 55 // Walk & machine setup
            }
        }
        return totalSec
    }

    private fun cosineMuscleSimilarity(a: Map<String, Double>, b: Map<String, Double>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val dot = a.entries.sumOf { (k, w) -> w * (b[k] ?: 0.0) }
        val na = sqrt(a.values.sumOf { it * it })
        val nb = sqrt(b.values.sumOf { it * it })
        return if (na > 0.0 && nb > 0.0) dot / (na * nb) else 0.0
    }

    /**
     * Scores how well [cand] substitutes for [current] (returns null if biomechanically unrelated).
     * Weights exact movement match + primary-muscle hit + cosine muscle similarity so unrelated
     * same-tier isolations (e.g. Pec Fly for Calves or Calf Press for Triceps) are never proposed.
     */
    private fun scoreSwapCandidate(current: GymMachine, cand: GymMachine): Double? {
        val sameMove = if (cand.movement == current.movement) 8.0 else 0.0
        val primaryMuscle = current.muscles.maxByOrNull { it.value }?.key
        val primaryHit = primaryMuscle?.let { (cand.muscles[it] ?: 0.0) * 6.0 } ?: 0.0
        val sim = cosineMuscleSimilarity(current.muscles, cand.muscles)
        if (sameMove == 0.0 && sim < 0.15 && primaryHit < 1.0) return null
        val sameCompound = if (cand.compound == current.compound) 1.5 else 0.0
        val sameTier = if (cand.tier == current.tier) 1.0 else 0.0
        val sameLoad = if (sameMove > 0.0 && cand.loadType == current.loadType) 0.6 else 0.0
        return sameMove + primaryHit + sim * 6.0 + sameCompound + sameTier + sameLoad
    }

    fun findSafeAlternative(
        current: GymMachine,
        excludeIds: Set<String>,
        activePains: Set<String>,
    ): GymMachine? {
        val eligible = FloorCatalog.GYM_MACHINES.filter { cand ->
            cand.id != current.id &&
                cand.loadType != "cardio" &&
                !excludeIds.contains(cand.id) &&
                (cand.sharedSeatGroup == null || cand.sharedSeatGroup != current.sharedSeatGroup) &&
                isJointSafe(cand, activePains)
        }
        return eligible
            .mapNotNull { cand -> scoreSwapCandidate(current, cand)?.let { cand to it } }
            .maxByOrNull { it.second }
            ?.first
    }

    fun buildStationSwapProposals(
        state: WeightsState,
        stepIndex: Int,
    ): List<SwapProposal> {
        val session = state.activeSession ?: return emptyList()
        val step = session.steps.getOrNull(stepIndex) ?: return emptyList()
        val current = FloorCatalog.getMachineById(step.stationId) ?: return emptyList()
        val usedIds = session.steps.map { it.stationId }.toSet()
        val activePains = activePainJoints(state.athlete) + session.tweaks.avoidJoints.filter { it in JOINT_IDS }
        val meso = ScienceEngine.getMesocyclePhase(state.athlete, session.mesoWeek)

        if (current.loadType == "cardio") {
            val mins = (step.durationSec / 60).coerceAtLeast(1)
            return FloorCatalog.GYM_MACHINES
                .filter { cand -> cand.id != current.id && cand.loadType == "cardio" && isJointSafe(cand, activePains) }
                .sortedBy { cand -> FloorCatalog.walkingDistanceMeters(current.id, cand.id, state.floorOverrides) }
                .take(3)
                .map { cand ->
                    SwapProposal(
                        machine = cand,
                        walkMeters = FloorCatalog.walkingDistanceMeters(current.id, cand.id, state.floorOverrides),
                        prescriptionPreview = "${mins}m · ${step.targetHrZone}",
                    )
                }
        }

        return FloorCatalog.GYM_MACHINES
            .filter { cand ->
                cand.id != current.id &&
                    cand.loadType != "cardio" &&
                    !usedIds.contains(cand.id) &&
                    (cand.sharedSeatGroup == null || cand.sharedSeatGroup != current.sharedSeatGroup) &&
                    isJointSafe(cand, activePains)
            }
            .mapNotNull { cand -> scoreSwapCandidate(current, cand)?.let { cand to it } }
            .sortedWith(
                compareByDescending<Pair<GymMachine, Double>> { it.second }
                    .thenBy { FloorCatalog.walkingDistanceMeters(current.id, it.first.id, state.floorOverrides) },
            )
            .take(3)
            .map { (cand, _) ->
                val previewStep = buildLiftStepForMachine(cand, state.athlete, meso, session.readiness, activePains = activePains)
                val workSets = previewStep.sets.filter { it.kind == "work" }
                val workRounds = countWorkRounds(previewStep)
                val first = workSets.firstOrNull()
                val uniTag = if (cand.unilateral) " L/R" else ""
                val previewText = if (cand.loadType == "bodyweight") {
                    "${workRounds}×${first?.targetReps ?: 12}$uniTag BW"
                } else {
                    "${workRounds}×${first?.repMin ?: 8}–${first?.repMax ?: 10}$uniTag @ ${ScienceEngine.formatSetLoadDisplay(cand, first?.weightKg ?: cand.baselineWorkKg, state.settings.unit)}"
                }
                SwapProposal(
                    machine = cand,
                    walkMeters = FloorCatalog.walkingDistanceMeters(current.id, cand.id, state.floorOverrides),
                    prescriptionPreview = previewText,
                )
            }
    }

    /**
     * 6-key 1-tap Rep Picker centered around target rep window (e.g., [<=6, 7, 8, 9, 10, 11+]).
     */
    fun buildRepChoices(set: LiftSet): List<Pair<String, Int>> {
        val mid = set.targetReps.coerceAtLeast(3)
        val start = max(1, mid - 2)
        return (0..5).map { offset ->
            val v = start + offset
            val label = when {
                offset == 0 && v > 1 -> "≤$v"
                offset == 5 -> "$v+"
                else -> "$v"
            }
            label to v
        }
    }

    fun describeSetEffortTarget(set: LiftSet, isLastSet: Boolean): String {
        return when {
            set.kind == "warmup" -> "Smooth groove warm-up · fast concentric"
            set.rir == 0 && isLastSet -> "🔥 Last set · push to clean failure (0 RIR)"
            set.rir <= 1 -> "Heavy effort · leave 1 rep in tank (1 RIR)"
            set.rir >= 3 -> "Deload / control · leave 3 reps in tank"
            else -> " crisp speed · leave 1–2 reps in tank (${set.rir} RIR)".trim()
        }
    }

    /**
     * Logs the current set and performs live intra-session double progression:
     * - On unilateral lifts (side = "L" / "R"): locks weight during the L→R pair so both sides lift the same load,
     *   then evaluates the completed round using the weaker side (`min(L, R)`) to adapt remaining rounds.
     * - Surpassing repMax (non-deload): +1 step for 1–2 reps over; Epley-scaled jump (capped at +30% mechanical)
     *   when 3+ reps over repMax.
     * - Falling <= repMin - 4 (-2 steps and +25s rest on full-rest sets)
     * - Falling <= repMin - 2 (-1 step and +20s rest on full-rest sets)
     * - Falling == repMin - 1 (+15s rest on full-rest sets)
     */
    fun recordLiftSetAndAdapt(
        session: WorkoutSession,
        actualReps: Int,
        unit: String = "kg",
    ): Pair<WorkoutSession, LiftSet?> {
        val stepIdx = session.currentStepIndex
        val step = session.steps.getOrNull(stepIdx) ?: return session to null
        val setIdx = step.sets.indexOfFirst { !it.done }
        if (setIdx < 0) return session to null

        var loggedSet = step.sets[setIdx].copy(
            done = true,
            actualReps = actualReps,
            hitFailureEarly = actualReps < step.sets[setIdx].repMin,
        )
        val machine = FloorCatalog.getMachineById(step.stationId)
        val mutableSets = step.sets.toMutableList()
        mutableSets[setIdx] = loggedSet

        var banner = step.adaptationBanner
        if (loggedSet.kind == "work" && machine != null && machine.loadType != "bodyweight") {
            val isUnilateralLeft = loggedSet.side == "L" &&
                mutableSets.drop(setIdx + 1).any { !it.done && it.kind == "work" && it.setIndex == loggedSet.setIndex && it.side == "R" }

            if (!isUnilateralLeft) {
                // For unilateral right-side completion, evaluate the round using the weaker of (L, R)
                val pairLeft = if (loggedSet.side == "R") {
                    mutableSets.take(setIdx).lastOrNull { it.kind == "work" && it.done && it.setIndex == loggedSet.setIndex && it.side == "L" }
                } else {
                    null
                }
                val leftReps = pairLeft?.actualReps
                val effectiveReps = if (leftReps != null) min(leftReps, actualReps) else actualReps
                val repLabel = if (leftReps != null) "$leftReps/$actualReps L/R" else "$actualReps reps"

                val priorMisses = mutableSets.take(setIdx).count {
                    it.kind == "work" && it.done && it.setIndex < loggedSet.setIndex && (it.actualReps ?: it.repMin) < it.repMin
                }
                val hasLaterWorkSet = mutableSets.drop(setIdx + 1).any { it.kind == "work" && !it.done && it.setIndex > loggedSet.setIndex }

                if (!session.isDeload && effectiveReps > loggedSet.repMax) {
                    val over = effectiveReps - loggedSet.repMax
                    fun computeBumpedWeight(curWeightKg: Double): Double {
                        val oneStepUp = ScienceEngine.nudgeWeightKg(machine, curWeightKg, +1)
                        if (over <= 2) return oneStepUp
                        val curMech = ScienceEngine.totalMechanicalKg(machine, curWeightKg)
                        val impliedE1rm = ScienceEngine.estimate1RM(curMech, effectiveReps, loggedSet.rir)
                        val targetMech = ScienceEngine.inverseEpleyKg(impliedE1rm, loggedSet.targetReps, loggedSet.rir)
                        val maxMech = curMech * 1.30
                        val clampedMech = min(targetMech, maxMech)
                        val rawDisp = ScienceEngine.displayedFromTotalKg(machine, clampedMech)
                        val snapped = ScienceEngine.snapMachineLoadKg(machine, rawDisp)
                        return max(oneStepUp, snapped)
                    }

                    var appliedNewW: Double? = null
                    for (j in (setIdx + 1) until mutableSets.size) {
                        val rem = mutableSets[j]
                        if (rem.kind == "work" && !rem.done && rem.setIndex > loggedSet.setIndex) {
                            val nextW = computeBumpedWeight(rem.weightKg)
                            mutableSets[j] = rem.copy(weightKg = nextW)
                            if (appliedNewW == null) appliedNewW = nextW
                        }
                    }
                    if (appliedNewW != null && appliedNewW > loggedSet.weightKg + 0.05) {
                        val verb = if (over >= 3) "Crushed" else "Strong"
                        val loadStr = ScienceEngine.formatSetLoadDisplay(machine, appliedNewW, unit)
                        banner = "$verb set ($repLabel) · bumped remaining sets to $loadStr"
                    }
                } else if (effectiveReps <= loggedSet.repMin - 4 && hasLaterWorkSet) {
                    // Apply extra recovery to the rest period starting RIGHT NOW (loggedSet) as well as subsequent sets
                    loggedSet = loggedSet.copy(restSec = loggedSet.restSec + 25)
                    mutableSets[setIdx] = loggedSet
                    var appliedNewW: Double? = null
                    for (j in (setIdx + 1) until mutableSets.size) {
                        val rem = mutableSets[j]
                        if (rem.kind == "work" && !rem.done && rem.setIndex > loggedSet.setIndex) {
                            val nextW = ScienceEngine.nudgeWeightKg(machine, rem.weightKg, -2)
                            val nextRest = if (rem.side == "L") rem.restSec else rem.restSec + 25
                            mutableSets[j] = rem.copy(weightKg = nextW, restSec = nextRest)
                            if (appliedNewW == null) appliedNewW = nextW
                        }
                    }
                    if (appliedNewW != null && appliedNewW < loggedSet.weightKg - 0.05) {
                        val loadStr = ScienceEngine.formatSetLoadDisplay(machine, appliedNewW, unit)
                        banner = "Too heavy ($repLabel) · dropped remaining sets to $loadStr (+25s rest)"
                    } else {
                        banner = "Too heavy ($repLabel) · at minimum load (+25s rest)"
                    }
                } else if ((effectiveReps <= loggedSet.repMin - 2 || (effectiveReps < loggedSet.repMin && priorMisses >= 1)) && hasLaterWorkSet) {
                    loggedSet = loggedSet.copy(restSec = loggedSet.restSec + 20)
                    mutableSets[setIdx] = loggedSet
                    var appliedNewW: Double? = null
                    for (j in (setIdx + 1) until mutableSets.size) {
                        val rem = mutableSets[j]
                        if (rem.kind == "work" && !rem.done && rem.setIndex > loggedSet.setIndex) {
                            val nextW = ScienceEngine.nudgeWeightKg(machine, rem.weightKg, -1)
                            val nextRest = if (rem.side == "L") rem.restSec else rem.restSec + 20
                            mutableSets[j] = rem.copy(weightKg = nextW, restSec = nextRest)
                            if (appliedNewW == null) appliedNewW = nextW
                        }
                    }
                    if (appliedNewW != null && appliedNewW < loggedSet.weightKg - 0.05) {
                        val loadStr = ScienceEngine.formatSetLoadDisplay(machine, appliedNewW, unit)
                        banner = "Tough set ($repLabel) · eased remaining sets to $loadStr (+20s rest)"
                    } else {
                        banner = "Tough set ($repLabel) · at minimum load (+20s rest)"
                    }
                } else if (effectiveReps == loggedSet.repMin - 1 && hasLaterWorkSet) {
                    loggedSet = loggedSet.copy(restSec = loggedSet.restSec + 15)
                    mutableSets[setIdx] = loggedSet
                    for (j in (setIdx + 1) until mutableSets.size) {
                        val rem = mutableSets[j]
                        if (rem.kind == "work" && !rem.done && rem.setIndex > loggedSet.setIndex && rem.side != "L") {
                            mutableSets[j] = rem.copy(restSec = rem.restSec + 15)
                        }
                    }
                    banner = "Near cap ($repLabel) · added +15s ATP-PCr recovery"
                }
            }
        }

        val allSetsDone = mutableSets.all { it.done }
        val updatedStep = step.copy(
            sets = mutableSets,
            adaptationBanner = banner,
            done = allSetsDone,
        )
        val nextSteps = session.steps.toMutableList().also { it[stepIdx] = updatedStep }

        return if (allSetsDone) {
            advanceToNextUndoneStepOrSummary(session.copy(steps = nextSteps, lastStepDoneAt = System.currentTimeMillis())) to null
        } else {
            session.copy(steps = nextSteps, phase = "resting") to loggedSet
        }
    }

    /**
     * Edits the recorded weight and/or actual reps of a logged set (or an upcoming set) on [stepIndex].
     * When [applyWeightToRemaining] is true on a work set, also updates any undone work sets on that step.
     */
    fun editLoggedSet(
        session: WorkoutSession,
        stepIndex: Int,
        setIndex: Int,
        newWeightKg: Double,
        newActualReps: Int,
        applyWeightToRemaining: Boolean = false,
    ): WorkoutSession {
        val step = session.steps.getOrNull(stepIndex) ?: return session
        if (setIndex !in step.sets.indices) return session
        val machine = FloorCatalog.getMachineById(step.stationId)
        val target = step.sets[setIndex]
        val cleanWeight = if (machine?.loadType == "bodyweight") {
            0.0
        } else {
            round(newWeightKg.coerceAtLeast(0.0) * 100.0) / 100.0
        }
        val cleanReps = newActualReps.coerceIn(0, 100)
        val mutableSets = step.sets.toMutableList()
        mutableSets[setIndex] = target.copy(
            weightKg = cleanWeight,
            actualReps = if (target.done) cleanReps else target.actualReps,
            hitFailureEarly = target.done && target.kind == "work" && cleanReps < target.repMin,
        )
        if (applyWeightToRemaining && target.kind == "work" && machine?.loadType != "bodyweight") {
            for (j in (setIndex + 1) until mutableSets.size) {
                val rem = mutableSets[j]
                if (rem.kind == "work" && !rem.done) {
                    mutableSets[j] = rem.copy(weightKg = cleanWeight)
                }
            }
        }
        val nextStep = step.copy(sets = mutableSets)
        val nextSteps = session.steps.toMutableList().also { it[stepIndex] = nextStep }
        return session.copy(steps = nextSteps)
    }

    /**
     * Un-logs a previously completed set so the athlete can re-perform or re-log it,
     * re-opening the step and focusing it in the active deck.
     */
    fun unlogSet(
        session: WorkoutSession,
        stepIndex: Int,
        setIndex: Int,
    ): WorkoutSession {
        val step = session.steps.getOrNull(stepIndex) ?: return session
        if (setIndex !in step.sets.indices) return session
        val target = step.sets[setIndex]
        if (!target.done) return session
        val mutableSets = step.sets.toMutableList()
        mutableSets[setIndex] = target.copy(
            done = false,
            actualReps = null,
            hitFailureEarly = false,
        )
        val nextStep = step.copy(
            sets = mutableSets,
            done = false,
        )
        val nextSteps = session.steps.toMutableList().also { it[stepIndex] = nextStep }
        return session.copy(
            steps = nextSteps,
            currentStepIndex = stepIndex,
            phase = "active",
            completedAt = null,
        )
    }

    fun applyFirstExposureCalibration(
        state: WeightsState,
        stepsDelta: Int,
    ): WeightsState {
        val session = state.activeSession ?: return state
        val idx = session.currentStepIndex
        val step = session.steps.getOrNull(idx) ?: return state
        val machine = FloorCatalog.getMachineById(step.stationId) ?: return state

        val activeUnilateralRound = step.sets
            .firstOrNull { it.kind == "work" && it.done && it.side == "L" }
            ?.setIndex
            ?.takeIf { roundIdx -> step.sets.any { it.kind == "work" && !it.done && it.setIndex == roundIdx && it.side == "R" } }

        val updatedSets = step.sets.map { s ->
            val lockedRightPair = activeUnilateralRound != null && s.setIndex == activeUnilateralRound && s.side == "R"
            if (s.kind == "work" && !s.done && !lockedRightPair && stepsDelta != 0) {
                s.copy(weightKg = ScienceEngine.nudgeWeightKg(machine, s.weightKg, stepsDelta))
            } else {
                s
            }
        }
        val refWorkSet = updatedSets.lastOrNull { it.kind == "work" && !it.done }
            ?: updatedSets.lastOrNull { it.kind == "work" }
        val newWorkKg = refWorkSet?.weightKg ?: machine.baselineWorkKg

        val updatedStep = step.copy(
            sets = updatedSets,
            calibrationShown = true,
            adaptationBanner = when {
                stepsDelta > 0 -> "Calibrated +$stepsDelta steps → ${ScienceEngine.formatSetLoadDisplay(machine, newWorkKg, state.settings.unit)}"
                stepsDelta < 0 -> "Calibrated $stepsDelta steps → ${ScienceEngine.formatSetLoadDisplay(machine, newWorkKg, state.settings.unit)}"
                else -> "Locked in ${ScienceEngine.formatSetLoadDisplay(machine, newWorkKg, state.settings.unit)} baseline"
            },
        )
        val nextSteps = session.steps.toMutableList().also { it[idx] = updatedStep }

        val prevRec = state.athlete.lifts[machine.id] ?: LiftRecord()
        val refReps = refWorkSet?.targetReps ?: machine.baselineReps
        val refRir = refWorkSet?.rir ?: 2
        val nextRec = prevRec.copy(
            calibrated = true,
            lastWorkingKg = newWorkKg,
            lastWeight = newWorkKg,
            e1rm = ScienceEngine.estimate1RM(ScienceEngine.totalMechanicalKg(machine, newWorkKg), refReps, refRir),
        )
        val nextLifts = state.athlete.lifts.toMutableMap().also { it[machine.id] = nextRec }
        return state.copy(
            athlete = state.athlete.copy(lifts = nextLifts),
            activeSession = session.copy(steps = nextSteps),
        )
    }

    fun rerouteBusyStation(session: WorkoutSession): Pair<WorkoutSession, String> {
        val idx = session.currentStepIndex
        val current = session.steps.getOrNull(idx) ?: return session to "No active station"
        val nextOpenIdx = (idx + 1 until session.steps.size).firstOrNull { i ->
            val st = session.steps[i]
            !st.done && st.type == "lift"
        } ?: return session to "No later lift station to swap order with"

        val list = session.steps.toMutableList()
        val busyStep = list.removeAt(idx)
        val targetInsert = min(list.size, nextOpenIdx)
        list.add(targetInsert, busyStep)
        // Always route to the next undone step (never onto an already-completed step sitting at idx)
        val nextIdx = (idx until list.size).firstOrNull { !list[it].done && list[it].id != busyStep.id }
            ?: list.indexOfFirst { !it.done && it.id != busyStep.id }.takeIf { it >= 0 }
            ?: idx
        val nowUp = list[nextIdx]
        return session.copy(
            steps = list,
            currentStepIndex = nextIdx,
            busyIds = (session.busyIds + busyStep.stationId).distinct(),
            phase = "active",
        ) to "Queued ${busyStep.stationName} for later · routed to ${nowUp.stationName}"
    }

    /**
     * Reorders an undone step from [fromIndex] to [toIndex] and records the athlete's custom lift order
     * in [SessionTweaks.customOrder] so rebuilds preserve the manual arrangement.
     */
    fun moveStep(
        state: WeightsState,
        fromIndex: Int,
        toIndex: Int,
    ): WeightsState {
        val session = state.activeSession ?: return state
        val list = session.steps.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return state
        if (list[fromIndex].done || list[toIndex].done) return state

        val currentStep = list.getOrNull(session.currentStepIndex)
        val hasCurrentProgress = currentStep != null && currentStep.sets.any { it.done }

        val moved = list.removeAt(fromIndex)
        list.add(toIndex, moved)

        val nextIdx = when {
            session.phase == "briefing" -> 0
            hasCurrentProgress ->
                list.indexOfFirst { it.id == currentStep.id }.takeIf { it >= 0 } ?: session.currentStepIndex
            else -> list.indexOfFirst { !it.done }.takeIf { it >= 0 } ?: 0
        }

        val nextOrder = list.filter { it.type == "lift" }.map { it.stationId }.distinct()
        return state.copy(
            activeSession = session.copy(
                steps = list,
                currentStepIndex = nextIdx,
                tweaks = session.tweaks.copy(customOrder = nextOrder),
            ),
        )
    }

    fun swapStepToMachine(
        state: WeightsState,
        stepIndex: Int,
        newMachineId: String,
    ): WeightsState {
        val session = state.activeSession ?: return state
        val machine = FloorCatalog.getMachineById(newMachineId) ?: return state
        val list = session.steps.toMutableList()
        if (stepIndex !in list.indices) return state
        val oldStep = list[stepIndex]
        val meso = ScienceEngine.getMesocyclePhase(state.athlete, session.mesoWeek)
        val tw = session.tweaks
        val activePains = activePainJoints(state.athlete) + tw.avoidJoints.filter { it in JOINT_IDS }
        val newStep = if (machine.loadType == "cardio") {
            val isWarmup = oldStep.type == "warmup"
            val mode = if (isWarmup) "warmup" else if (oldStep.type == "cardio") oldStep.cardioMode.ifBlank { "zone2" } else "zone2"
            val dur = if (oldStep.type == "warmup" || oldStep.type == "cardio") oldStep.durationSec else 12 * 60
            val hrZone = if (oldStep.type == "warmup" || oldStep.type == "cardio") oldStep.targetHrZone else "Z2"
            val title = when {
                isWarmup -> "${machine.name} · Warm-up"
                mode == "vo2_4x3" -> "${machine.name} · VO₂ Intervals"
                else -> "${machine.name} · Zone 2"
            }
            val preservedCue = when {
                isWarmup -> oldStep.cue
                mode == "vo2_4x3" -> oldStep.cue.ifBlank { machine.cue }
                else -> machine.cue
            }
            WorkoutStep(
                id = "step_cd_${UUID.randomUUID().toString().take(8)}",
                type = if (isWarmup) "warmup" else "cardio",
                stationId = machine.id,
                stationName = title,
                gymLabel = machine.gymLabel,
                zoneCode = machine.zoneCode,
                setup = machine.setup,
                cue = preservedCue,
                durationSec = dur,
                cardioMode = mode,
                targetHrZone = hrZone,
            )
        } else {
            val baseBuilt = buildLiftStepForMachine(
                machine = machine,
                athlete = state.athlete,
                meso = meso,
                readiness = session.readiness,
                targetMinutes = session.durationTargetMin,
                activePains = activePains,
                partnerMode = state.partner.enabled,
            )
            val totalLoadSteps = tw.loadStepDelta + (if (tw.feelStrong) 1 else 0) + (if (tw.tired) -1 else 0)
            if (totalLoadSteps != 0 && machine.loadType != "bodyweight") {
                baseBuilt.copy(
                    sets = baseBuilt.sets.map { s ->
                        if (s.kind == "work") {
                            s.copy(weightKg = ScienceEngine.nudgeWeightKg(machine, s.weightKg, totalLoadSteps))
                        } else {
                            s
                        }
                    },
                )
            } else {
                baseBuilt
            }
        }.let { built ->
            if (state.partner.enabled) {
                attachCoLocatedPartnerSteps(listOf(built), state.partner, state.floorOverrides).first()
            } else {
                built
            }
        }
        val oldName = oldStep.stationName
        list[stepIndex] = newStep
        val t = session.tweaks
        val templateIds = SPLIT_TEMPLATES[session.splitId]?.stations.orEmpty()
        val isTemplateSlot = oldStep.stationId in templateIds || oldStep.stationId in t.swaps.values
        val updatedOrder = if (t.customOrder.isNotEmpty()) {
            t.customOrder.map { if (it == oldStep.stationId) machine.id else it }.distinct()
        } else {
            t.customOrder
        }
        val nextTweaks = if (oldStep.type == "lift" && newStep.type == "lift" && oldStep.stationId != machine.id) {
            if (oldStep.stationId in t.addedStationIds) {
                t.copy(
                    addedStationIds = t.addedStationIds.map { if (it == oldStep.stationId) machine.id else it }.distinct(),
                    customOrder = updatedOrder,
                )
            } else if (isTemplateSlot) {
                t.copy(
                    swaps = t.swaps + (oldStep.stationId to machine.id),
                    removedStationIds = t.removedStationIds - machine.id,
                    customOrder = updatedOrder,
                )
            } else {
                t.copy(
                    removedStationIds = (t.removedStationIds - machine.id + oldStep.stationId).distinct(),
                    addedStationIds = (t.addedStationIds + machine.id).distinct(),
                    customOrder = updatedOrder,
                )
            }
        } else {
            t.copy(customOrder = updatedOrder)
        }.let { tw ->
            if (oldStep.stationId != machine.id && oldStep.stationId in tw.setCountOverrides) {
                tw.copy(setCountOverrides = tw.setCountOverrides - oldStep.stationId)
            } else {
                tw
            }
        }
        return state.copy(
            activeSession = session.copy(
                steps = list,
                estimatedMin = estimateSessionMinutes(list),
                adaptations = (session.adaptations + "Swapped $oldName → ${machine.shortName}").distinct().takeLast(8),
                tweaks = nextTweaks,
            ),
        )
    }

    fun compressRemainingSession(session: WorkoutSession): WorkoutSession {
        val compressed = session.steps.mapIndexed { idx, st ->
            if (st.done || idx < session.currentStepIndex) {
                st
            } else if (st.type == "cardio") {
                st.copy(durationSec = max(300, (st.durationSec * 0.65).roundToInt()))
            } else if (st.type == "lift") {
                val baseTrimmed = if (countRemovableWorkRounds(st) >= 2) removeLastWorkSet(st) else st
                baseTrimmed.copy(
                    sets = baseTrimmed.sets.map { s ->
                        if (!s.done && s.side != "L") s.copy(restSec = max(55, s.restSec - 20)) else s
                    },
                )
            } else {
                st
            }
        }
        return session.copy(
            steps = compressed,
            estimatedMin = estimateSessionMinutes(compressed),
            adaptations = (session.adaptations + "Compressed remaining workout (short on time)").takeLast(6),
        )
    }

    /**
     * Free-text "how do you feel" feedback → local rule-based parser → persistent [SessionTweaks] → rebuild.
     * (The Gemini coach in the ViewModel produces the same [AiTweakPlan] shape.)
     */
    fun applyPreWorkoutFeedback(state: WeightsState, rawFeedback: String): WeightsState {
        val txt = rawFeedback.trim()
        if (txt.isEmpty()) return state
        val base = state.activeSession ?: createDynamicSession(state)
        val st0 = state.copy(activeSession = base)
        val plan = SessionTweakEngine.parseFeedbackLocally(txt, st0)
        val nextTweaks = SessionTweakEngine.applyPlan(base.tweaks, plan)
        val rebuilt = rebuildPreservingProgress(st0, nextTweaks)
        return st0.copy(activeSession = rebuilt.copy(feedbackNote = txt))
    }


    fun appendExtensionStep(
        state: WeightsState,
        stationId: String,
        customMinutes: Int? = null,
        forceVo2: Boolean? = null,
    ): WeightsState {
        val session = state.activeSession ?: return state
        val machine = FloorCatalog.getMachineById(stationId) ?: return state
        if (machine.loadType != "cardio" && session.steps.any { it.type == "lift" && it.stationId == machine.id && !it.done }) {
            return state
        }
        val meso = ScienceEngine.getMesocyclePhase(state.athlete, session.mesoWeek)
        val newStep = if (machine.loadType == "cardio") {
            val mins = customMinutes ?: 10
            val isVo2 = forceVo2 ?: (mins == 12)
            WorkoutStep(
                id = "step_ext_${UUID.randomUUID().toString().take(7)}",
                type = "cardio",
                stationId = machine.id,
                stationName = if (isVo2) "${machine.name} · VO₂ Intervals" else "${machine.name} · +${mins}m Zone 2",
                gymLabel = machine.gymLabel,
                zoneCode = machine.zoneCode,
                setup = machine.setup,
                cue = machine.cue,
                durationSec = mins * 60,
                cardioMode = if (isVo2) "vo2_4x3" else "zone2",
                targetHrZone = if (isVo2) "Z4–Z5" else "Z2",
            )
        } else {
            buildLiftStepForMachine(
                machine = machine,
                athlete = state.athlete,
                meso = meso,
                readiness = session.readiness,
                partnerMode = state.partner.enabled,
            )
        }.let { built ->
            if (state.partner.enabled) {
                attachCoLocatedPartnerSteps(listOf(built), state.partner, state.floorOverrides).first()
            } else {
                built
            }
        }
        val list = session.steps.toMutableList()
        val prevCurId = list.getOrNull(session.currentStepIndex)?.id
        // Insert lifts before final cardio finisher if session isn't already in summary
        val cardioIdx = list.indexOfLast { it.type == "cardio" && !it.done }
        if (newStep.type == "lift" && cardioIdx >= 0 && session.phase != "summary") {
            list.add(cardioIdx, newStep)
        } else {
            list.add(newStep)
        }
        val nextIndex = if (session.phase == "summary") {
            list.indexOfFirst { !it.done }.takeIf { it >= 0 } ?: list.lastIndex
        } else {
            prevCurId?.let { id -> list.indexOfFirst { it.id == id }.takeIf { it >= 0 } } ?: session.currentStepIndex
        }
        val nextPhase = if (session.phase == "summary") "active" else session.phase
        val t = session.tweaks
        val nextTweaks = if (newStep.type == "lift") {
            t.copy(
                addedStationIds = (t.addedStationIds + machine.id).distinct(),
                removedStationIds = t.removedStationIds - machine.id,
            )
        } else {
            t
        }
        return state.copy(
            activeSession = session.copy(
                splitName = resolveDynamicSplitName(
                    baseSplitId = session.splitId,
                    baseSplitName = SPLIT_TEMPLATES[session.splitId]?.name ?: session.splitName,
                    steps = list,
                ),
                steps = list,
                currentStepIndex = nextIndex,
                phase = nextPhase,
                estimatedMin = estimateSessionMinutes(list),
                tweaks = nextTweaks,
            ),
        )
    }

    fun completeCurrentStep(session: WorkoutSession): WorkoutSession {
        val idx = session.currentStepIndex
        if (idx !in session.steps.indices) return session.copy(phase = "summary")
        val nextSteps = session.steps.toMutableList()
        nextSteps[idx] = nextSteps[idx].copy(done = true)
        return advanceToNextUndoneStepOrSummary(
            session.copy(steps = nextSteps, lastStepDoneAt = System.currentTimeMillis()),
        )
    }

    fun advanceToNextUndoneStepOrSummary(session: WorkoutSession): WorkoutSession {
        val curr = session.currentStepIndex
        val forward = (curr + 1 until session.steps.size).firstOrNull { !session.steps[it].done }
        if (forward != null) {
            return session.copy(currentStepIndex = forward, phase = "active")
        }
        val earlier = (0 until session.steps.size).firstOrNull { !session.steps[it].done }
        if (earlier != null) {
            return session.copy(currentStepIndex = earlier, phase = "active")
        }
        return session.copy(
            phase = "summary",
            completedAt = session.completedAt ?: System.currentTimeMillis(),
        )
    }

    /**
     * Finalizes a completed workout:
     * - Updates per-machine e1RM (median RIR-adjusted set e1RM, protected on deload/discounted days)
     * - Sets `progressionState = "step_up"` whenever all working sets hit `>= repMax`
     * - Advances mesocycle week/session counter (except for `cardio_core` recovery sessions)
     * - Appends self-healed `WorkoutHistoryEntry` and builds next briefing
     */
    fun finalizeSessionToPlan(
        state: WeightsState,
        nowMs: Long = System.currentTimeMillis(),
    ): WeightsState {
        val session = state.activeSession ?: return state
        val lifts = state.athlete.lifts.toMutableMap()
        val highlights = mutableListOf<WorkoutHighlight>()
        var totalWorkingSets = 0
        var cardioSec = 0

        // Pre-compute totalWorkingSets and effectiveEndMs BEFORE writing lift records so LiftRecord.lastAt,
        // LiftHistoryPoint.date, and WorkoutHistoryEntry.date always agree (even on healed >240 min sessions!).
        val preTotalSets = session.steps.sumOf { st ->
            if (st.type != "lift") 0
            else {
                val dw = st.sets.filter { it.kind == "work" && it.done }
                if (dw.any { it.side.isNotBlank() }) dw.map { it.setIndex }.distinct().size else dw.size
            }
        }
        val startedMs = session.startedAt ?: (nowMs - 35 * 60_000L)
        val rawDurMin = ((nowMs - startedMs) / 60_000.0).roundToInt()
        val healedDurMin = if (rawDurMin > 240) {
            (preTotalSets * 4 + 10).coerceIn(25, 90)
        } else {
            rawDurMin.coerceIn(10, 180)
        }
        val effectiveEndMs = if (rawDurMin > 240) startedMs + healedDurMin * 60_000L else nowMs

        for (step in session.steps) {
            if (step.type == "cardio" && step.done) {
                cardioSec += (step.completedActualSec ?: step.durationSec).coerceAtLeast(0)
                continue
            }
            if (step.type != "lift") continue
            val doneWork = step.sets.filter { it.kind == "work" && it.done }
            if (doneWork.isEmpty()) continue
            val isUnilateral = doneWork.any { it.side.isNotBlank() }
            val doneRounds = if (isUnilateral) doneWork.map { it.setIndex }.distinct().size else doneWork.size
            totalWorkingSets += doneRounds

            val machine = FloorCatalog.getMachineById(step.stationId) ?: continue
            val prev = lifts[machine.id]

            if (machine.loadType == "bodyweight") {
                val allTop = !session.isDeload && doneWork.all { (it.actualReps ?: it.targetReps) >= it.repMax }
                val nextBonus = ((prev?.repBonus ?: 0) + if (allTop) 1 else 0).coerceIn(0, 12)
                val repsList = if (isUnilateral) {
                    doneWork.groupBy { it.setIndex }.toSortedMap().values.map { round ->
                        round.minOf { it.actualReps ?: it.targetReps }
                    }
                } else {
                    doneWork.map { it.actualReps ?: it.targetReps }
                }
                val bwHist = ((prev?.history ?: emptyList()) + LiftHistoryPoint(
                    date = effectiveEndMs,
                    e1rm = 0.0,
                    weightKg = 0.0,
                    repBonus = nextBonus,
                    discounted = session.isDeload || session.isDiscounted,
                )).takeLast(60)
                lifts[machine.id] = (prev ?: LiftRecord()).copy(
                    repBonus = nextBonus,
                    progressionState = if (session.isDeload) (prev?.progressionState ?: "hold") else if (allTop) "step_up" else "hold",
                    calibrated = true,
                    lastReps = if (session.isDeload && prev?.lastReps?.isNotEmpty() == true) prev.lastReps else repsList,
                    lastAt = effectiveEndMs,
                    history = bwHist,
                )
                val repStr = if (isUnilateral) formatStepRepSummary(doneWork) else repsList.joinToString("/")
                highlights += WorkoutHighlight(
                    name = machine.name,
                    summary = "${doneRounds}×$repStr BW",
                    e1rmGain = 0.0,
                    stationId = machine.id,
                    weightKg = 0.0,
                    reps = repsList,
                    repMin = doneWork.first().repMin,
                    repMax = doneWork.first().repMax,
                    rir = doneWork.first().rir,
                )
                continue
            }

            fun computeSetE1rm(s: LiftSet): Double {
                val reps = s.actualReps ?: s.targetReps
                val totalKg = ScienceEngine.totalMechanicalKg(machine, s.weightKg)
                return if (reps <= 0) {
                    round(totalKg * 0.90 * 100.0) / 100.0
                } else {
                    val effectiveRir = if (reps < s.repMin) 0 else s.rir
                    ScienceEngine.estimate1RM(totalKg, reps, effectiveRir)
                }
            }

            // On unilateral lifts, govern e1RM by the weaker side of each round so progression never outpaces a lagging side.
            val roundE1rms = if (isUnilateral) {
                doneWork.groupBy { it.setIndex }.toSortedMap().values.map { round ->
                    round.minOf { computeSetE1rm(it) }
                }.sorted()
            } else {
                doneWork.map { computeSetE1rm(it) }.sorted()
            }
            val mid = roundE1rms.size / 2
            val medianE1rm = if (roundE1rms.size % 2 == 0) {
                round(((roundE1rms[mid - 1] + roundE1rms[mid]) / 2.0) * 100.0) / 100.0
            } else {
                roundE1rms[mid]
            }
            val prevE1rm = ScienceEngine.resolveMachineE1rm(machine, prev)
            val severeMiss = !session.isDeload && doneWork.any { (it.actualReps ?: it.repMin) <= it.repMin - 3 }
            val isFirstRealExposure = prev == null || !prev.calibrated

            // Never let a stricter mesocycle target RIR (e.g. Push W4 RIR 2 -> 1) drag e1RM down
            // when the athlete matched or beat their previous session's load, median reps, and rounds.
            val prevRepsSorted = prev?.lastReps?.sorted().orEmpty()
            val prevMedianReps = if (prevRepsSorted.isNotEmpty()) prevRepsSorted[prevRepsSorted.size / 2] else 0
            val curRepsSorted = if (isUnilateral) {
                doneWork.groupBy { it.setIndex }.values.map { r -> r.minOf { it.actualReps ?: it.targetReps } }.sorted()
            } else {
                doneWork.map { it.actualReps ?: it.targetReps }.sorted()
            }
            val curMedianReps = curRepsSorted[curRepsSorted.size / 2]
            val matchedOrBeatPrevWork = prev != null && prev.calibrated && prevRepsSorted.isNotEmpty() &&
                doneWork.last().weightKg >= prev.lastWorkingKg - 0.05 &&
                curMedianReps >= prevMedianReps &&
                doneRounds >= prevRepsSorted.size

            val updatedE1rm = when {
                isFirstRealExposure && !session.isDeload -> medianE1rm
                medianE1rm >= prevE1rm -> medianE1rm
                matchedOrBeatPrevWork -> prevE1rm
                session.isDeload || session.isDiscounted -> prevE1rm
                severeMiss -> round((0.50 * prevE1rm + 0.50 * medianE1rm) * 100.0) / 100.0
                else -> round((0.65 * prevE1rm + 0.35 * medianE1rm) * 100.0) / 100.0
            }

            val allHitTop = !session.isDeload && doneWork.all { (it.actualReps ?: 0) >= it.repMax }
            val missedRounds = if (isUnilateral) {
                doneWork.groupBy { it.setIndex }.values.count { round ->
                    round.any { (it.actualReps ?: it.repMin) < it.repMin }
                }
            } else {
                doneWork.count { (it.actualReps ?: it.repMin) < it.repMin }
            }
            val droppedLoadInSession = doneWork.size >= 2 && doneWork.last().weightKg < doneWork.first().weightKg - 0.05
            val droppedSetsRecovered = droppedLoadInSession && doneWork
                .filter { abs(it.weightKg - doneWork.last().weightKg) <= 0.05 }
                .all { (it.actualReps ?: 0) >= it.repMin }
            val missedBadly = !session.isDeload && !droppedSetsRecovered && (missedRounds >= 2 || severeMiss)
            val nextProg = when {
                session.isDeload && prev?.calibrated == true -> prev.progressionState
                allHitTop -> "step_up"
                missedBadly -> "step_down"
                else -> "hold"
            }
            val lastWorkW = doneWork.last().weightKg
            val repsArr = if (isUnilateral) {
                doneWork.groupBy { it.setIndex }.toSortedMap().values.map { round ->
                    round.minOf { it.actualReps ?: it.targetReps }
                }
            } else {
                doneWork.map { it.actualReps ?: it.targetReps }
            }
            val hist = ((prev?.history ?: emptyList()) + LiftHistoryPoint(
                date = effectiveEndMs,
                e1rm = updatedE1rm,
                weightKg = lastWorkW,
                discounted = session.isDeload || session.isDiscounted,
            )).takeLast(60)

            val keepPreDeloadBenchmarks = session.isDeload && prev?.calibrated == true
            lifts[machine.id] = LiftRecord(
                e1rm = updatedE1rm,
                tareKg = machine.tareKg,
                lastWeight = if (keepPreDeloadBenchmarks) prev!!.lastWeight else lastWorkW,
                lastWorkingKg = if (keepPreDeloadBenchmarks) prev!!.lastWorkingKg else lastWorkW,
                lastRepMax = if (keepPreDeloadBenchmarks) prev!!.lastRepMax else doneWork.first().repMax,
                progressionState = nextProg,
                calibrated = true,
                lastReps = if (keepPreDeloadBenchmarks) prev!!.lastReps else repsArr,
                lastAt = effectiveEndMs,
                history = hist,
            )

            val gain = round((updatedE1rm - prevE1rm) * 10.0) / 10.0
            val gapNote = if (isUnilateral) {
                val gaps = doneWork.groupBy { it.setIndex }.values.mapNotNull { round ->
                    val l = round.firstOrNull { it.side == "L" }?.actualReps
                    val r = round.firstOrNull { it.side == "R" }?.actualReps
                    if (l != null && r != null) abs(l - r) else null
                }
                if (gaps.isNotEmpty() && gaps.average() >= 2.0) " · L/R gap" else ""
            } else {
                ""
            }
            val loadStr = ScienceEngine.formatSetLoadDisplay(machine, lastWorkW, "kg")
            highlights += WorkoutHighlight(
                name = machine.name,
                summary = "${doneRounds}×${formatStepRepSummary(doneWork)} @ $loadStr$gapNote",
                e1rmGain = max(0.0, gain),
                stationId = machine.id,
                weightKg = lastWorkW,
                reps = repsArr,
                repMin = doneWork.first().repMin,
                repMax = doneWork.first().repMax,
                rir = doneWork.first().rir,
            )
        }

        val avgBpm = session.bpmSamples.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
        val peakBpm = session.bpmSamples.maxOrNull()
        val estKcal = ((healedDurMin * 5.6) * (state.athlete.bodyweightKg / 70.0)).roundToInt()

        val isRecovery = session.splitId == "cardio_core"
        val prevMeso = state.athlete.mesocycle
        val totalWeeks = if (ScienceEngine.hasAthleteGoal(state.athlete, "max_strength")) 8 else 5
        val nextMeso = if (isRecovery) {
            prevMeso
        } else {
            val targetPerWeek = state.athlete.daysPerWeek.coerceIn(2, 6)
            if (prevMeso.sessionInWeek >= targetPerWeek) {
                var nextWeek = (prevMeso.week % totalWeeks) + 1
                if (state.athlete.inSeasonNeuralOnly && totalWeeks == 8 && nextWeek < 5) {
                    nextWeek = 5
                }
                MesocycleState(
                    week = nextWeek,
                    sessionInWeek = 1,
                    totalCompleted = prevMeso.totalCompleted + 1,
                )
            } else {
                prevMeso.copy(
                    sessionInWeek = prevMeso.sessionInWeek + 1,
                    totalCompleted = prevMeso.totalCompleted + 1,
                )
            }
        }

        val finalizedSplitName = resolveDynamicSplitName(
            baseSplitId = session.splitId,
            baseSplitName = SPLIT_TEMPLATES[session.splitId]?.name ?: session.splitName,
            steps = session.steps,
            completedOnly = true,
        )

        val newHistoryEntry = WorkoutHistoryEntry(
            id = session.id.ifBlank { "hist_$effectiveEndMs" },
            startedAt = startedMs,
            date = effectiveEndMs,
            isFingerSession = false,
            splitName = finalizedSplitName,
            mesoWeek = session.mesoWeek,
            mesoName = session.mesoName,
            durationMin = healedDurMin,
            totalSets = totalWorkingSets,
            cardioMin = (cardioSec / 60.0).roundToInt(),
            avgBpm = avgBpm,
            peakBpm = peakBpm,
            estKcal = estKcal,
            highlights = highlights,
        )

        val cleanedHistory = (listOf(newHistoryEntry) + state.history.filter { it.id != "hist_seed_1" })
            .take(250)

        val nextAthlete = state.athlete.copy(
            lifts = lifts,
            mesocycle = nextMeso,
            lastWorkoutAt = if (isRecovery) state.athlete.lastWorkoutAt else effectiveEndMs,
            lastRecoveryAt = if (isRecovery) effectiveEndMs else state.athlete.lastRecoveryAt,
            lastSplitId = if (isRecovery) state.athlete.lastSplitId else session.splitId,
        )

        val interimState = state.copy(
            athlete = nextAthlete,
            history = cleanedHistory,
            activeSession = null,
            updatedAt = nowMs,
        )
        val nextBriefing = createDynamicSession(interimState, nowMs = nowMs)
        return interimState.copy(activeSession = nextBriefing)
    }

    data class EditableHistoryLift(
        val stationId: String,
        val name: String,
        val weightKg: Double,
        val reps: List<Int>,
        val repMin: Int,
        val repMax: Int,
        val rir: Int,
        val isBodyweight: Boolean,
    )

    /**
     * Parses a [WorkoutHighlight] (supporting both new structured highlights and legacy summary strings
     * like `"3×[9,7,7] @ 65.3 kg"`, `"3×9 @ 52 + 2×2.3 kg"`, `"3×10/10/9 BW"`) into editable values.
     */
    fun parseHighlightForEdit(hl: WorkoutHighlight, lifts: Map<String, LiftRecord> = emptyMap()): EditableHistoryLift {
        val rawName = hl.name.trim()
        val lowerName = rawName.lowercase()
        val hlTokens = Regex("""[a-z0-9]+""").findAll(lowerName).map { it.value }.toSet()
        val resolvedMachine = hl.stationId.takeIf { it.isNotBlank() }?.let { FloorCatalog.getMachineById(it) }
            ?: FloorCatalog.GYM_MACHINES.firstOrNull { it.name.equals(rawName, ignoreCase = true) }
            ?: FloorCatalog.GYM_MACHINES.firstOrNull { it.shortName.equals(rawName, ignoreCase = true) }
            ?: FloorCatalog.GYM_MACHINES.firstOrNull {
                lowerName.contains(it.name.lowercase()) || it.name.lowercase().contains(lowerName)
            }
            ?: FloorCatalog.GYM_MACHINES.mapNotNull { m ->
                val shortLower = m.shortName.lowercase()
                val nameLower = m.name.lowercase()
                val mTokens = Regex("""[a-z0-9]+""").findAll("$nameLower $shortLower").map { it.value }.toSet()
                val overlap = hlTokens.intersect(mTokens).size
                val startsWithShort = lowerName.startsWith("$shortLower ") || lowerName == shortLower
                val startsWithFirst = nameLower.substringBefore(" ").let { first ->
                    first.length >= 3 && (lowerName.startsWith("$first ") || lowerName == first)
                }
                val wholeShortMatch = Regex("""\b${Regex.escape(shortLower)}\b""").containsMatchIn(lowerName)
                val score = (if (startsWithShort) 100 else 0) +
                    (if (startsWithFirst) 60 else 0) +
                    (if (wholeShortMatch) 40 else 0) +
                    overlap * 10
                if (score >= 20) m to score else null
            }.maxByOrNull { it.second }?.first
        val stationId = hl.stationId.ifBlank { resolvedMachine?.id.orEmpty() }
        val summaryIsBw = hl.summary.contains("BW", ignoreCase = true) ||
            hl.summary.contains("Bodyweight", ignoreCase = true)
        val isBw = if (resolvedMachine != null) {
            resolvedMachine.loadType == "bodyweight"
        } else {
            summaryIsBw
        }

        val parsedReps = if (hl.reps.isNotEmpty()) {
            hl.reps
        } else {
            val s = hl.summary
            val bracketMatch = Regex("""\[([^\]]+)]""").find(s)
            when {
                bracketMatch != null -> {
                    bracketMatch.groupValues[1].split(",").mapNotNull { part ->
                        val nums = Regex("""\d+""").findAll(part).map { it.value.toInt() }.toList()
                        nums.minOrNull()
                    }
                }
                Regex("""\d+×(\d+(?:/\d+)+)""").containsMatchIn(s) -> {
                    val m = Regex("""\d+×(\d+(?:/\d+)+)""").find(s)!!
                    m.groupValues[1].split("/").mapNotNull { it.toIntOrNull() }
                }
                Regex("""(\d+)×(\d+)""").containsMatchIn(s) -> {
                    val m = Regex("""(\d+)×(\d+)""").find(s)!!
                    val count = m.groupValues[1].toInt().coerceIn(1, 8)
                    val rep = m.groupValues[2].toInt().coerceIn(0, 100)
                    List(count) { rep }
                }
                else -> listOf(resolvedMachine?.baselineReps ?: 8)
            }
        }.ifEmpty { listOf(resolvedMachine?.baselineReps ?: 8) }

        val parsedWeight = if (hl.weightKg != null) {
            hl.weightKg
        } else if (isBw || summaryIsBw) {
            0.0
        } else {
            val afterAt = hl.summary.substringAfter("@", "").trim()
            val plusTwoMicro = Regex("""(\d+(?:\.\d+)?)\s*\+\s*(\d+)×(\d+(?:\.\d+)?)""").find(afterAt)
            val oneSidePlus = Regex("""(\d+(?:\.\d+)?)/side\s*\+\s*1×(\d+(?:\.\d+)?)""").find(afterAt)
            val oneSideOnly = Regex("""(\d+(?:\.\d+)?)\s*kg\s*\(1 side\)""").find(afterAt)
            val firstNum = Regex("""\d+(?:\.\d+)?""").find(afterAt)?.value?.toDoubleOrNull()
            when {
                oneSidePlus != null -> {
                    val base = oneSidePlus.groupValues[1].toDouble()
                    val extra = oneSidePlus.groupValues[2].toDouble()
                    round((base + extra / 2.0) * 100.0) / 100.0
                }
                oneSideOnly != null -> {
                    round((oneSideOnly.groupValues[1].toDouble() / 2.0) * 100.0) / 100.0
                }
                plusTwoMicro != null -> {
                    val base = plusTwoMicro.groupValues[1].toDouble()
                    val count = plusTwoMicro.groupValues[2].toInt()
                    val add = plusTwoMicro.groupValues[3].toDouble()
                    round((base + count * add) * 100.0) / 100.0
                }
                firstNum != null -> firstNum
                else -> lifts[stationId]?.lastWorkingKg ?: resolvedMachine?.baselineWorkKg ?: 0.0
            }
        }

        val rec = lifts[stationId]
        val repMax = hl.repMax.takeIf { it > 0 } ?: rec?.lastRepMax?.takeIf { it > 0 } ?: (resolvedMachine?.baselineReps ?: 10)
        val repMin = hl.repMin.takeIf { it > 0 } ?: max(1, repMax - 2)
        return EditableHistoryLift(
            stationId = stationId,
            name = hl.name.ifBlank { resolvedMachine?.name ?: "Exercise" },
            weightKg = if (isBw) 0.0 else parsedWeight.coerceAtLeast(0.0),
            reps = parsedReps,
            repMin = repMin,
            repMax = repMax,
            rir = hl.rir.coerceIn(0, 4),
            isBodyweight = isBw,
        )
    }

    /**
     * Applies user corrections to a saved [WorkoutHistoryEntry] and recalculates the affected
     * [LiftRecord] progression, e1RM, and history points so Progress charts and future sessions
     * reflect the corrected weights & reps (while respecting deload e1RM protection & untouched L/R formatting).
     */
    fun editHistoryWorkout(
        state: WeightsState,
        historyId: String,
        editedLifts: List<EditableHistoryLift>,
    ): WeightsState {
        val targetIdx = state.history.indexOfFirst { it.id == historyId }
        if (targetIdx < 0) return state
        val entry = state.history[targetIdx]
        val lifts = state.athlete.lifts.toMutableMap()
        val isDeloadEntry = entry.mesoName.contains("Deload", ignoreCase = true)
        val origByIndex = entry.highlights

        val rebuiltHighlights = editedLifts.mapIndexedNotNull { idx, edit ->
            val cleanReps = edit.reps.map { it.coerceIn(0, 100) }.ifEmpty { return@mapIndexedNotNull null }
            val machine = edit.stationId.takeIf { it.isNotBlank() }?.let { FloorCatalog.getMachineById(it) }
            val isBw = edit.isBodyweight || machine?.loadType == "bodyweight"
            val cleanWeight = if (isBw) 0.0 else round(edit.weightKg.coerceAtLeast(0.0) * 100.0) / 100.0

            val origHl = origByIndex.getOrNull(idx)?.takeIf {
                (it.stationId.isNotBlank() && it.stationId == (machine?.id ?: edit.stationId)) ||
                    it.name.equals(edit.name, ignoreCase = true)
            }
            val origParsed = origHl?.let { parseHighlightForEdit(it, state.athlete.lifts) }
            val unchanged = origParsed != null &&
                origParsed.reps == cleanReps &&
                abs(origParsed.weightKg - cleanWeight) < 0.01

            // Preserve original unilateral L/R summary formatting when this lift wasn't modified
            val repSummary = if (cleanReps.size == 1) "[${cleanReps.first()}]" else "[${cleanReps.joinToString(",")}]"
            val summary = if (unchanged && origHl != null) {
                origHl.summary
            } else if (isBw) {
                "${cleanReps.size}×${cleanReps.joinToString("/")} BW"
            } else {
                val loadStr = ScienceEngine.formatSetLoadDisplay(machine, cleanWeight, "kg")
                "${cleanReps.size}×$repSummary @ $loadStr"
            }

            var e1rmGain = origHl?.e1rmGain ?: 0.0
            if (machine != null && !unchanged) {
                val prevRec = lifts[machine.id]
                val isLatestForLift = prevRec == null ||
                    prevRec.lastAt <= 0L ||
                    abs(prevRec.lastAt - entry.date) <= 5 * 60_000L ||
                    entry.date >= prevRec.lastAt

                if (isBw) {
                    if (isLatestForLift) {
                        val allTop = !isDeloadEntry && cleanReps.all { it >= edit.repMax }
                        val prevAllTop = !isDeloadEntry && origParsed != null && origParsed.reps.all { it >= edit.repMax }
                        val bonusDelta = when {
                            allTop && !prevAllTop -> 1
                            !allTop && prevAllTop -> -1
                            else -> 0
                        }
                        lifts[machine.id] = (prevRec ?: LiftRecord()).copy(
                            repBonus = ((prevRec?.repBonus ?: 0) + bonusDelta).coerceIn(0, 12),
                            progressionState = if (isDeloadEntry) (prevRec?.progressionState ?: "hold") else if (allTop) "step_up" else "hold",
                            calibrated = true,
                            lastReps = cleanReps,
                            lastAt = max(prevRec?.lastAt ?: 0L, entry.date),
                        )
                    }
                } else {
                    val totalKg = ScienceEngine.totalMechanicalKg(machine, cleanWeight)
                    val setE1rms = cleanReps.map { r ->
                        if (r <= 0) round(totalKg * 0.90 * 100.0) / 100.0
                        else ScienceEngine.estimate1RM(totalKg, r, if (r < edit.repMin) 0 else edit.rir)
                    }.sorted()
                    val mid = setE1rms.size / 2
                    val rawSessionE1rm = if (setE1rms.size % 2 == 0) {
                        round(((setE1rms[mid - 1] + setE1rms[mid]) / 2.0) * 100.0) / 100.0
                    } else {
                        setE1rms[mid]
                    }

                    val oldHistory = prevRec?.history.orEmpty()
                    val matchHistIdx = oldHistory.indexOfLast { abs(it.date - entry.date) <= 5 * 60_000L }
                    val isFirstSessionForLift = matchHistIdx == 0 || (matchHistIdx < 0 && oldHistory.isEmpty())
                    val priorPoint = if (matchHistIdx > 0) oldHistory[matchHistIdx - 1] else if (matchHistIdx < 0) oldHistory.lastOrNull() else null
                    val wasDiscounted = isDeloadEntry || (matchHistIdx >= 0 && oldHistory[matchHistIdx].discounted)
                    val baselineE1rm = priorPoint?.e1rm ?: ScienceEngine.resolveMachineE1rm(machine, prevRec)
                    val severeMiss = !isDeloadEntry && cleanReps.any { it <= edit.repMin - 3 }
                    val sessionE1rm = when {
                        isFirstSessionForLift -> rawSessionE1rm
                        rawSessionE1rm >= baselineE1rm -> rawSessionE1rm
                        wasDiscounted -> baselineE1rm
                        severeMiss -> round((0.50 * baselineE1rm + 0.50 * rawSessionE1rm) * 100.0) / 100.0
                        else -> round((0.65 * baselineE1rm + 0.35 * rawSessionE1rm) * 100.0) / 100.0
                    }
                    e1rmGain = if (isFirstSessionForLift) 0.0 else max(0.0, round((sessionE1rm - baselineE1rm) * 10.0) / 10.0)

                    val updatedHist = if (matchHistIdx >= 0) {
                        oldHistory.toMutableList().also { list ->
                            list[matchHistIdx] = list[matchHistIdx].copy(
                                e1rm = sessionE1rm,
                                weightKg = cleanWeight,
                            )
                        }
                    } else if (isLatestForLift) {
                        (oldHistory + LiftHistoryPoint(
                            date = entry.date,
                            e1rm = sessionE1rm,
                            weightKg = cleanWeight,
                            discounted = isDeloadEntry,
                        )).takeLast(60)
                    } else {
                        oldHistory
                    }

                    if (isLatestForLift) {
                        val allHitTop = !isDeloadEntry && cleanReps.all { it >= edit.repMax }
                        val missedRounds = cleanReps.count { it < edit.repMin }
                        val nextProg = when {
                            isDeloadEntry -> prevRec?.progressionState ?: "hold"
                            allHitTop -> "step_up"
                            missedRounds >= 2 || severeMiss -> "step_down"
                            else -> "hold"
                        }
                        lifts[machine.id] = (prevRec ?: LiftRecord()).copy(
                            e1rm = sessionE1rm,
                            tareKg = machine.tareKg,
                            lastWeight = if (isDeloadEntry && prevRec?.calibrated == true) prevRec.lastWeight else cleanWeight,
                            lastWorkingKg = if (isDeloadEntry && prevRec?.calibrated == true) prevRec.lastWorkingKg else cleanWeight,
                            lastRepMax = if (isDeloadEntry && prevRec?.calibrated == true) prevRec.lastRepMax else edit.repMax,
                            progressionState = nextProg,
                            calibrated = true,
                            lastReps = if (isDeloadEntry && prevRec?.calibrated == true) prevRec.lastReps else cleanReps,
                            lastAt = max(prevRec?.lastAt ?: 0L, entry.date),
                            history = updatedHist,
                        )
                    } else if (matchHistIdx >= 0) {
                        lifts[machine.id] = prevRec.copy(history = updatedHist)
                    }
                }
            }

            WorkoutHighlight(
                name = machine?.name ?: edit.name,
                summary = summary,
                e1rmGain = e1rmGain,
                stationId = machine?.id ?: edit.stationId,
                weightKg = cleanWeight,
                reps = cleanReps,
                repMin = edit.repMin,
                repMax = edit.repMax,
                rir = edit.rir,
            )
        }

        val updatedEntry = entry.copy(
            highlights = rebuiltHighlights,
            totalSets = rebuiltHighlights.sumOf { it.reps.size }.takeIf { it > 0 } ?: entry.totalSets,
        )
        val nextHistory = state.history.toMutableList().also { it[targetIdx] = updatedEntry }
        val nextState = state.copy(
            athlete = state.athlete.copy(lifts = lifts),
            history = nextHistory,
        )

        // If today's session is still an unstarted briefing, refresh its prescribed loads from the edited lift records.
        val sess = nextState.activeSession
        return if (sess != null && sess.phase == "briefing" && sess.startedAt == null) {
            nextState.copy(activeSession = rebuildPreservingProgress(nextState, sess.tweaks))
        } else {
            nextState
        }
    }
}
