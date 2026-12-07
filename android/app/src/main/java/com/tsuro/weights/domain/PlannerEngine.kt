package com.tsuro.weights.domain

import com.tsuro.weights.model.AthleteProfile
import com.tsuro.weights.model.FloorOverride
import com.tsuro.weights.model.LiftHistoryPoint
import com.tsuro.weights.model.LiftRecord
import com.tsuro.weights.model.LiftSet
import com.tsuro.weights.model.MesocycleState
import com.tsuro.weights.model.PartnerProfile
import com.tsuro.weights.model.PartnerStepInfo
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

    private fun pickNextSplit(
        athlete: AthleteProfile,
        readinessStatus: String,
        requestedSplitId: String?,
        nowMs: Long,
    ): Pair<SplitTemplate, String> {
        if (!requestedSplitId.isNullOrBlank() && SPLIT_TEMPLATES.containsKey(requestedSplitId)) {
            val t = SPLIT_TEMPLATES.getValue(requestedSplitId)
            return t to "Selected split override"
        }

        val hoursSinceLast = athlete.lastWorkoutAt?.let { (nowMs - it) / 3_600_000.0 } ?: 72.0
        if (readinessStatus == "recover" || hoursSinceLast < 20.0) {
            val reason = if (hoursSinceLast < 20.0) {
                "Lifted ${hoursSinceLast.roundToInt()}h ago · Active Zone 2 & Core recovery"
            } else {
                "Low readiness · Active Zone 2 & Core recovery"
            }
            return SPLIT_TEMPLATES.getValue("cardio_core") to reason
        }

        val climber = ScienceEngine.isClimberAthlete(athlete)
        val rotation = when {
            athlete.daysPerWeek <= 2 && climber -> listOf("finger_safe_lower", "power_vo2")
            athlete.daysPerWeek <= 2 -> listOf("full_body_a", "full_body_b")
            athlete.daysPerWeek >= 4 -> listOf("lower_a", "upper_a", "lower_b", "upper_b")
            else -> listOf("finger_safe_lower", "upper_push_pull", "power_vo2")
        }

        val activePains = activePainJoints(athlete, nowMs)
        val climbedRecently = athlete.recentClimbingAt?.let { (nowMs - it) < 24 * 3_600_000L } == true
        if ((activePains.contains("fingers") || climbedRecently) && rotation.contains("finger_safe_lower") && athlete.lastSplitId != "finger_safe_lower") {
            return SPLIT_TEMPLATES.getValue("finger_safe_lower") to "Grip-sparing lower & posterior rotation"
        }

        val lastIdx = rotation.indexOf(athlete.lastSplitId)
        val nextId = if (lastIdx >= 0) rotation[(lastIdx + 1) % rotation.size] else rotation.first()
        val tpl = SPLIT_TEMPLATES.getValue(nextId)
        val daysStr = if (hoursSinceLast < 240) "${(hoursSinceLast / 24.0).roundToInt()}d since last lift · " else ""
        return tpl to "${daysStr}Rotated from ${SPLIT_TEMPLATES[athlete.lastSplitId]?.code ?: "prev"} → ${tpl.code}"
    }

    fun createDynamicSession(
        state: WeightsState,
        requestedSplitId: String? = null,
        durationOverrideMin: Int? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): WorkoutSession {
        val athlete = state.athlete
        val readiness = ScienceEngine.evaluateReadiness(athlete, nowMs)
        val meso = ScienceEngine.getMesocyclePhase(athlete)
        val (split, splitReason) = pickNextSplit(athlete, readiness.status, requestedSplitId, nowMs)
        val targetMin = (durationOverrideMin ?: athlete.targetMinutes).coerceIn(25, 75)
        val activePains = activePainJoints(athlete, nowMs)

        val hoursSinceLast = athlete.lastWorkoutAt?.let { (nowMs - it) / 3_600_000.0 } ?: 72.0
        val rustMult = if (hoursSinceLast > 14 * 24.0) 0.96 else 1.0

        val maxLiftCount = when {
            split.id == "cardio_core" -> 3
            targetMin <= 32 -> 4
            targetMin >= 55 -> 6
            else -> 5
        }

        val chosenMachines = mutableListOf<GymMachine>()
        val adaptations = mutableListOf<String>()
        for (rawId in split.stations) {
            if (chosenMachines.size >= maxLiftCount) break
            val preferredSwap = athlete.formNotes[rawId]?.preferSwapId?.takeIf { it.isNotBlank() }
            var candidate = FloorCatalog.getMachineById(preferredSwap ?: rawId) ?: continue
            if (!isJointSafe(candidate, activePains)) {
                val safeAlt = findSafeAlternative(candidate, chosenMachines.map { it.id }.toSet(), activePains)
                if (safeAlt != null) {
                    adaptations += "Swapped ${candidate.shortName} → ${safeAlt.shortName} (joint protection)"
                    candidate = safeAlt
                } else {
                    continue
                }
            }
            if (chosenMachines.none { it.id == candidate.id }) {
                chosenMachines += candidate
            }
        }

        // Priority focus injection if room remains
        if (split.id != "cardio_core" && chosenMachines.size < maxLiftCount && athlete.focusAreas.isNotEmpty()) {
            val focusMuscleSet = ScienceEngine.FOCUS_AREAS
                .filter { athlete.focusAreas.contains(it.id) }
                .flatMap { it.muscles }
                .toSet()
            val bonus = FloorCatalog.GYM_MACHINES.firstOrNull { m ->
                m.loadType != "cardio" &&
                    chosenMachines.none { it.id == m.id } &&
                    isJointSafe(m, activePains) &&
                    m.muscles.keys.any { focusMuscleSet.contains(it) }
            }
            if (bonus != null) chosenMachines += bonus
        }

        val steps = mutableListOf<WorkoutStep>()

        // 1. General Warm-up (4–5 min Rower or Bike)
        val warmupMachineId = if (activePains.contains("fingers") || activePains.contains("lower_back")) "c_bike" else "c_rower"
        val warmupMachine = FloorCatalog.getMachineById(warmupMachineId)!!
        steps += WorkoutStep(
            id = "step_wu_${UUID.randomUUID().toString().take(8)}",
            type = "warmup",
            stationId = warmupMachine.id,
            stationName = "${warmupMachine.name} · Warm-up",
            gymLabel = warmupMachine.gymLabel,
            zoneCode = warmupMachine.zoneCode,
            setup = warmupMachine.setup,
            cue = "4 min progressive pulse raise into light Z2 sweat",
            durationSec = 240,
            cardioMode = "warmup",
            targetHrZone = "Z1–Z2",
        )

        // 2. Lift Stations
        for (machine in chosenMachines) {
            steps += buildLiftStepForMachine(
                machine = machine,
                athlete = athlete,
                meso = meso,
                readiness = readiness,
                rustMult = rustMult,
                targetMinutes = targetMin,
            )
        }

        // 3. Polarized Cardio Finisher (if cardioGoal != minimal or split is power_vo2 / cardio_core)
        val includeCardio = split.id == "cardio_core" || split.cardioMode == "vo2_4x3" || athlete.cardioGoal != "minimal"
        if (includeCardio) {
            var cardioMachine = FloorCatalog.getMachineById(split.defaultCardioId) ?: FloorCatalog.getMachineById("c_bike")!!
            if (!isJointSafe(cardioMachine, activePains)) {
                cardioMachine = FloorCatalog.getMachineById("c_bike")!!
            }
            val isVo2 = split.cardioMode == "vo2_4x3" && !meso.deload && readiness.status != "fatigued"
            val cardioMin = when {
                split.id == "cardio_core" -> 22
                isVo2 -> 18 // 4 × 3:00 VO2 work + 3 × 2:00 active recovery = 18:00
                split.cardioMode == "vo2_4x3" -> 14
                athlete.cardioGoal == "fat_burn" -> if (targetMin >= 55) 15 else 12
                else -> 10
            }
            steps += WorkoutStep(
                id = "step_cd_${UUID.randomUUID().toString().take(8)}",
                type = "cardio",
                stationId = cardioMachine.id,
                stationName = if (isVo2) "${cardioMachine.name} · VO₂max 4×3m" else "${cardioMachine.name} · Zone 2",
                gymLabel = cardioMachine.gymLabel,
                zoneCode = cardioMachine.zoneCode,
                setup = cardioMachine.setup,
                cue = if (isVo2) {
                    "4 × 3 min @ Z4–Z5 (85–93% HRR) with 2 min easy Z1–Z2 recovery between intervals"
                } else {
                    "Steady Zone 2 (60–70% HRR) · conversational nasal-breathing pace"
                },
                durationSec = cardioMin * 60,
                cardioMode = if (isVo2) "vo2_4x3" else "zone2",
                targetHrZone = if (isVo2) "Z4–Z5" else "Z2",
            )
        }

        val finalSteps = if (state.partner.enabled) {
            attachCoLocatedPartnerSteps(steps, state.partner, state.floorOverrides)
        } else {
            steps
        }

        val estMin = estimateSessionMinutes(finalSteps)

        return WorkoutSession(
            id = "sess_${nowMs}_${UUID.randomUUID().toString().take(6)}",
            createdAt = nowMs,
            phase = "briefing",
            splitId = split.id,
            splitCode = split.code,
            splitName = split.name,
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
            estimatedMin = estMin,
            currentStepIndex = 0,
            adaptations = adaptations,
            steps = finalSteps,
        )
    }

    fun buildLiftStepForMachine(
        machine: GymMachine,
        athlete: AthleteProfile,
        meso: MesocyclePhase,
        readiness: com.tsuro.weights.model.ReadinessSnapshot,
        rustMult: Double = 1.0,
        targetMinutes: Int = 45,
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
            val effectiveLoadMult = (1.0 + meso.loadDelta) * readiness.loadMult * rustMult
            val targetTotalKg = ScienceEngine.inverseEpleyKg(e1rm * effectiveLoadMult, targetReps, meso.rir)
            val rawDisp = ScienceEngine.displayedFromTotalKg(machine, targetTotalKg)
            var snapped = ScienceEngine.snapMachineLoadKg(machine, rawDisp)

            // Anti-stall step_up guarantee on non-deload, fresh days
            if (!meso.deload && readiness.loadMult >= 0.99 && existingRec?.progressionState == "step_up") {
                val prevW = existingRec.lastWorkingKg
                if (prevW > 0.0 && snapped <= prevW + 1e-4) {
                    snapped = ScienceEngine.nudgeWeightKg(machine, prevW, +1)
                }
            }
            if (!meso.deload && existingRec?.progressionState == "step_down") {
                val prevW = existingRec.lastWorkingKg
                if (prevW > 0.0 && snapped >= prevW - 1e-4) {
                    snapped = ScienceEngine.nudgeWeightKg(machine, prevW, -1)
                }
            }
            snapped
        }

        val sets = mutableListOf<LiftSet>()

        // Warm-up ramp sets for heavy compounds
        val totalWorkMechanical = ScienceEngine.totalMechanicalKg(machine, workingKg)
        if (machine.compound && machine.loadType != "bodyweight" && totalWorkMechanical >= 25.0) {
            val needTwoWarmups = repMax <= 7 || totalWorkMechanical >= 65.0
            if (needTwoWarmups) {
                val wu1Disp = ScienceEngine.displayedFromTotalKg(machine, totalWorkMechanical * 0.50)
                val wu2Disp = ScienceEngine.displayedFromTotalKg(machine, totalWorkMechanical * 0.75)
                val wu1Kg = ScienceEngine.snapMachineLoadKg(machine, wu1Disp, mainPinOnly = true)
                val wu2Kg = ScienceEngine.snapMachineLoadKg(machine, wu2Disp, mainPinOnly = true)
                sets += LiftSet(
                    kind = "warmup",
                    warmupIndex = 1,
                    warmupTotal = 2,
                    setIndex = 0,
                    targetReps = 8,
                    repMin = 8,
                    repMax = 8,
                    weightKg = wu1Kg,
                    rir = 4,
                    restSec = 60,
                )
                sets += LiftSet(
                    kind = "warmup",
                    warmupIndex = 2,
                    warmupTotal = 2,
                    setIndex = 0,
                    targetReps = 4,
                    repMin = 4,
                    repMax = 4,
                    weightKg = wu2Kg,
                    rir = 3,
                    restSec = 75,
                )
            } else {
                val wuDisp = ScienceEngine.displayedFromTotalKg(machine, totalWorkMechanical * 0.58)
                val wuKg = ScienceEngine.snapMachineLoadKg(machine, wuDisp, mainPinOnly = true)
                sets += LiftSet(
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
                )
            }
        }

        val bwBonus = if (machine.loadType == "bodyweight") (existingRec?.repBonus ?: 0) else 0
        for (idx in 1..rawWorkSets) {
            val isFinalSet = idx == rawWorkSets
            val gripSensitive = climber && (machine.jointStress["fingers"] ?: 0.0) >= 0.45
            val allowFailureLast =
                isFinalSet && !meso.deload && !machine.compound && machine.id != "m_lower_back" && !gripSensitive &&
                    (primaryGoalId == "hypertrophy" || primaryGoalId == "fat_loss")
            val setRir = when {
                machine.id == "m_lower_back" -> max(2, meso.rir)
                allowFailureLast -> 0
                else -> meso.rir
            }
            sets += LiftSet(
                kind = "work",
                setIndex = idx,
                targetReps = targetReps + bwBonus,
                repMin = repMin + bwBonus,
                repMax = repMax + bwBonus,
                weightKg = workingKg,
                rir = setRir,
                restSec = baseRest,
            )
        }

        val savedCue = athlete.formNotes[machine.id]?.pinnedCue?.takeIf { it.isNotBlank() }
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
                        prescription = "${(step.durationSec / 60).coerceAtLeast(1)} min together",
                    ),
                )
            } else {
                val myMachine = FloorCatalog.getMachineById(step.stationId)
                if (myMachine != null && myMachine.loadType != "plate_per_side") {
                    val pKg = ScienceEngine.snapMachineLoadKg(myMachine, myMachine.baselineWorkKg * 0.78)
                    step.copy(
                        partner = PartnerStepInfo(
                            name = partner.name,
                            stationId = myMachine.id,
                            stationName = myMachine.shortName,
                            distanceM = 0.0,
                            shared = true,
                            prescription = "Alternate pin @ ${ScienceEngine.formatKgNumber(pKg)} kg",
                        ),
                    )
                } else {
                    val nearby = FloorCatalog.GYM_MACHINES
                        .filter { it.loadType != "cardio" && it.id != step.stationId && it.sharedSeatGroup == null }
                        .minByOrNull { FloorCatalog.walkingDistanceMeters(step.stationId, it.id, overrides) }
                    if (nearby != null) {
                        val dist = FloorCatalog.walkingDistanceMeters(step.stationId, nearby.id, overrides).toDouble()
                        val pKg = ScienceEngine.snapMachineLoadKg(nearby, max(4.5, nearby.baselineWorkKg * 0.8))
                        step.copy(
                            partner = PartnerStepInfo(
                                name = partner.name,
                                stationId = nearby.id,
                                stationName = nearby.shortName,
                                distanceM = dist,
                                shared = false,
                                prescription = "3×10 @ ${ScienceEngine.formatKgNumber(pKg)} kg",
                            ),
                        )
                    } else {
                        step
                    }
                }
            }
        }
    }

    fun estimateSessionMinutes(steps: List<WorkoutStep>): Int {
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
        return (totalSec / 60.0).roundToInt().coerceAtLeast(15)
    }

    fun findSafeAlternative(
        current: GymMachine,
        excludeIds: Set<String>,
        activePains: Set<String>,
    ): GymMachine? {
        return FloorCatalog.GYM_MACHINES
            .filter { cand ->
                cand.id != current.id &&
                    cand.loadType != "cardio" &&
                    !excludeIds.contains(cand.id) &&
                    (cand.sharedSeatGroup == null || cand.sharedSeatGroup != current.sharedSeatGroup) &&
                    isJointSafe(cand, activePains)
            }
            .sortedByDescending { cand ->
                val sameMovement = if (cand.movement == current.movement) 10.0 else 0.0
                val overlap = current.muscles.entries.sumOf { (k, v) -> v * (cand.muscles[k] ?: 0.0) }
                sameMovement + overlap * 4.0
            }
            .firstOrNull()
    }

    fun buildStationSwapProposals(
        state: WeightsState,
        stepIndex: Int,
    ): List<SwapProposal> {
        val session = state.activeSession ?: return emptyList()
        val step = session.steps.getOrNull(stepIndex) ?: return emptyList()
        val current = FloorCatalog.getMachineById(step.stationId) ?: return emptyList()
        val usedIds = session.steps.map { it.stationId }.toSet()
        val activePains = activePainJoints(state.athlete)
        val meso = ScienceEngine.getMesocyclePhase(state.athlete, session.mesoWeek)

        return FloorCatalog.GYM_MACHINES
            .filter { cand ->
                cand.id != current.id &&
                    cand.loadType != "cardio" &&
                    !usedIds.contains(cand.id) &&
                    (cand.sharedSeatGroup == null || cand.sharedSeatGroup != current.sharedSeatGroup) &&
                    isJointSafe(cand, activePains)
            }
            .sortedWith(
                compareByDescending<GymMachine> { cand ->
                    val sameMove = if (cand.movement == current.movement) 8.0 else 0.0
                    val sameTier = if (cand.tier == current.tier) 3.0 else 0.0
                    val muscleOverlap = current.muscles.entries.sumOf { (m, w) -> w * (cand.muscles[m] ?: 0.0) }
                    sameMove + sameTier + muscleOverlap * 4.0
                }.thenBy { cand ->
                    FloorCatalog.walkingDistanceMeters(current.id, cand.id, state.floorOverrides)
                },
            )
            .take(3)
            .map { cand ->
                val previewStep = buildLiftStepForMachine(cand, state.athlete, meso, session.readiness)
                val workSets = previewStep.sets.filter { it.kind == "work" }
                val first = workSets.firstOrNull()
                val previewText = if (cand.loadType == "bodyweight") {
                    "${workSets.size}×${first?.targetReps ?: 12} BW"
                } else {
                    "${workSets.size}×${first?.repMin ?: 8}–${first?.repMax ?: 10} @ ${ScienceEngine.formatLoadWithUnit(first?.weightKg ?: cand.baselineWorkKg, state.settings.unit)}"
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
     * - Surpassing repMax (+1 step on remaining working sets today, non-deload)
     * - Falling <= repMin - 2 (-1 step and +20s rest on remaining sets)
     * - Falling == repMin - 1 (+15s rest)
     */
    fun recordLiftSetAndAdapt(
        session: WorkoutSession,
        actualReps: Int,
    ): Pair<WorkoutSession, LiftSet?> {
        val stepIdx = session.currentStepIndex
        val step = session.steps.getOrNull(stepIdx) ?: return session to null
        val setIdx = step.sets.indexOfFirst { !it.done }
        if (setIdx < 0) return session to null

        val loggedSet = step.sets[setIdx].copy(
            done = true,
            actualReps = actualReps,
            hitFailureEarly = actualReps < step.sets[setIdx].repMin,
        )
        val machine = FloorCatalog.getMachineById(step.stationId)
        val mutableSets = step.sets.toMutableList()
        mutableSets[setIdx] = loggedSet

        var banner = step.adaptationBanner
        if (loggedSet.kind == "work" && machine != null && machine.loadType != "bodyweight") {
            val priorMisses = mutableSets.take(setIdx).count { it.kind == "work" && it.done && (it.actualReps ?: it.repMin) < it.repMin }
            if (!session.isDeload && actualReps > loggedSet.repMax) {
                for (j in (setIdx + 1) until mutableSets.size) {
                    val rem = mutableSets[j]
                    if (rem.kind == "work" && !rem.done) {
                        val nextW = ScienceEngine.nudgeWeightKg(machine, rem.weightKg, +1)
                        mutableSets[j] = rem.copy(weightKg = nextW)
                    }
                }
                val newW = mutableSets.getOrNull(setIdx + 1)?.weightKg
                if (newW != null && abs(newW - loggedSet.weightKg) > 0.05) {
                    banner = "Strong set ($actualReps reps) · nudged remaining sets to ${ScienceEngine.formatKgNumber(newW)} kg"
                }
            } else if (actualReps <= loggedSet.repMin - 2 || (actualReps < loggedSet.repMin && priorMisses >= 1)) {
                for (j in (setIdx + 1) until mutableSets.size) {
                    val rem = mutableSets[j]
                    if (rem.kind == "work" && !rem.done) {
                        val nextW = ScienceEngine.nudgeWeightKg(machine, rem.weightKg, -1)
                        mutableSets[j] = rem.copy(weightKg = nextW, restSec = rem.restSec + 20)
                    }
                }
                val newW = mutableSets.getOrNull(setIdx + 1)?.weightKg
                if (newW != null) {
                    banner = "Tough set · eased remaining sets to ${ScienceEngine.formatKgNumber(newW)} kg (+20s rest)"
                }
            } else if (actualReps == loggedSet.repMin - 1) {
                for (j in (setIdx + 1) until mutableSets.size) {
                    val rem = mutableSets[j]
                    if (rem.kind == "work" && !rem.done) {
                        mutableSets[j] = rem.copy(restSec = rem.restSec + 15)
                    }
                }
                banner = "Near cap · added +15s ATP-PCr recovery"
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

    fun applyFirstExposureCalibration(
        state: WeightsState,
        stepsDelta: Int,
    ): WeightsState {
        val session = state.activeSession ?: return state
        val idx = session.currentStepIndex
        val step = session.steps.getOrNull(idx) ?: return state
        val machine = FloorCatalog.getMachineById(step.stationId) ?: return state

        val updatedSets = step.sets.map { s ->
            if (s.kind == "work" && !s.done && stepsDelta != 0) {
                s.copy(weightKg = ScienceEngine.nudgeWeightKg(machine, s.weightKg, stepsDelta))
            } else {
                s
            }
        }
        val newWorkKg = updatedSets.firstOrNull { it.kind == "work" && !it.done }?.weightKg
            ?: updatedSets.lastOrNull { it.kind == "work" }?.weightKg
            ?: machine.baselineWorkKg

        val updatedStep = step.copy(
            sets = updatedSets,
            calibrationShown = true,
            adaptationBanner = when {
                stepsDelta > 0 -> "Calibrated +$stepsDelta steps → ${ScienceEngine.formatKgNumber(newWorkKg)} kg"
                stepsDelta < 0 -> "Calibrated $stepsDelta steps → ${ScienceEngine.formatKgNumber(newWorkKg)} kg"
                else -> "Locked in ${ScienceEngine.formatKgNumber(newWorkKg)} kg baseline"
            },
        )
        val nextSteps = session.steps.toMutableList().also { it[idx] = updatedStep }

        val prevRec = state.athlete.lifts[machine.id] ?: LiftRecord()
        val nextRec = prevRec.copy(
            calibrated = true,
            lastWorkingKg = newWorkKg,
            lastWeight = newWorkKg,
            e1rm = ScienceEngine.estimate1RM(ScienceEngine.totalMechanicalKg(machine, newWorkKg), machine.baselineReps, 2),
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
        val nowUp = list[idx]
        return session.copy(
            steps = list,
            busyIds = (session.busyIds + busyStep.stationId).distinct(),
            phase = "active",
        ) to "Queued ${busyStep.stationName} for later · routed to ${nowUp.stationName}"
    }

    fun swapStepToMachine(
        state: WeightsState,
        stepIndex: Int,
        newMachineId: String,
    ): WeightsState {
        val session = state.activeSession ?: return state
        val machine = FloorCatalog.getMachineById(newMachineId) ?: return state
        val meso = ScienceEngine.getMesocyclePhase(state.athlete, session.mesoWeek)
        val newStep = if (machine.loadType == "cardio") {
            WorkoutStep(
                id = "step_cd_${UUID.randomUUID().toString().take(8)}",
                type = "cardio",
                stationId = machine.id,
                stationName = "${machine.name} · Zone 2",
                gymLabel = machine.gymLabel,
                zoneCode = machine.zoneCode,
                setup = machine.setup,
                cue = machine.cue,
                durationSec = 12 * 60,
                cardioMode = "zone2",
                targetHrZone = "Z2",
            )
        } else {
            buildLiftStepForMachine(machine, state.athlete, meso, session.readiness)
        }
        val list = session.steps.toMutableList()
        if (stepIndex !in list.indices) return state
        val oldName = list[stepIndex].stationName
        list[stepIndex] = newStep
        return state.copy(
            activeSession = session.copy(
                steps = list,
                estimatedMin = estimateSessionMinutes(list),
                adaptations = (session.adaptations + "Swapped $oldName → ${machine.shortName}").takeLast(6),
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
                val undoneWork = st.sets.filter { it.kind == "work" && !it.done }
                val trimmed = if (undoneWork.size >= 3) st.sets.dropLast(1) else st.sets
                st.copy(
                    sets = trimmed.map { s ->
                        if (!s.done) s.copy(restSec = max(55, s.restSec - 20)) else s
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

    fun applyPreWorkoutFeedback(state: WeightsState, rawFeedback: String): WeightsState {
        val txt = rawFeedback.trim().lowercase()
        if (txt.isEmpty()) return state
        val now = System.currentTimeMillis()
        var athlete = state.athlete
        var session = state.activeSession ?: createDynamicSession(state, nowMs = now)
        val notes = mutableListOf<String>()

        if (txt.contains("grip") || txt.contains("finger") || txt.contains("wrist") || txt.contains("climb")) {
            athlete = athlete.copy(jointFlags = athlete.jointFlags + ("fingers" to now))
            notes += "Grip-sparing protection active"
        }
        if (txt.contains("shoulder")) {
            athlete = athlete.copy(jointFlags = athlete.jointFlags + ("shoulder" to now))
            notes += "Shoulder protection active"
        }
        if (txt.contains("knee")) {
            athlete = athlete.copy(jointFlags = athlete.jointFlags + ("knee" to now))
            notes += "Knee protection active"
        }
        if (txt.contains("back") && (txt.contains("pain") || txt.contains("sore") || txt.contains("tight"))) {
            athlete = athlete.copy(jointFlags = athlete.jointFlags + ("lower_back" to now))
            notes += "Lower-back protection active"
        }

        // Rebuild if joint flags changed while still in briefing
        var nextState = state.copy(athlete = athlete)
        if (notes.isNotEmpty() && session.phase == "briefing" && session.startedAt == null) {
            session = createDynamicSession(nextState, requestedSplitId = session.splitId, nowMs = now)
        }

        if (txt.contains("tired") || txt.contains("poor sleep") || txt.contains("exhausted")) {
            val lighterSteps = session.steps.map { st ->
                if (st.type == "lift") {
                    val m = FloorCatalog.getMachineById(st.stationId)
                    st.copy(
                        sets = st.sets.map { s ->
                            if (s.kind == "work" && !s.done && m != null) {
                                s.copy(weightKg = ScienceEngine.nudgeWeightKg(m, s.weightKg, -1))
                            } else {
                                s
                            }
                        },
                    )
                } else {
                    st
                }
            }
            session = session.copy(steps = lighterSteps, isDiscounted = true)
            notes += "Dialed loads −1 step for fatigue"
        } else if (txt.contains("strong") || txt.contains("fresh") || txt.contains("great")) {
            val heavierSteps = session.steps.map { st ->
                if (st.type == "lift") {
                    val m = FloorCatalog.getMachineById(st.stationId)
                    st.copy(
                        sets = st.sets.map { s ->
                            if (s.kind == "work" && !s.done && m != null) {
                                s.copy(weightKg = ScienceEngine.nudgeWeightKg(m, s.weightKg, +1))
                            } else {
                                s
                            }
                        },
                    )
                } else {
                    st
                }
            }
            session = session.copy(steps = heavierSteps)
            notes += "Boosted working loads +1 step"
        }

        if (txt.contains("skip cardio") || txt.contains("no cardio")) {
            val noCardio = session.steps.filterNot { it.type == "cardio" }
            session = session.copy(steps = noCardio, estimatedMin = estimateSessionMinutes(noCardio))
            notes += "Removed cardio finisher"
        }
        if (txt.contains("glute")) {
            nextState = nextState.copy(activeSession = session)
            nextState = appendExtensionStep(nextState, "m_hip_thrust")
            session = nextState.activeSession!!
            notes += "Added Hip Thrust focus"
        }
        if (txt.contains("core") || txt.contains("abs")) {
            nextState = nextState.copy(activeSession = session)
            nextState = appendExtensionStep(nextState, "m_ab_crunch")
            session = nextState.activeSession!!
            notes += "Added Ab Crunch finisher"
        }

        return nextState.copy(
            activeSession = session.copy(
                feedbackNote = rawFeedback,
                adaptations = (session.adaptations + notes).distinct().takeLast(6),
            ),
        )
    }

    fun appendExtensionStep(state: WeightsState, stationId: String, customMinutes: Int? = null): WeightsState {
        val session = state.activeSession ?: return state
        val machine = FloorCatalog.getMachineById(stationId) ?: return state
        val meso = ScienceEngine.getMesocyclePhase(state.athlete, session.mesoWeek)
        val newStep = if (machine.loadType == "cardio") {
            val mins = customMinutes ?: 10
            val isVo2 = mins == 12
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
                targetHrZone = if (isVo2) "Z4" else "Z2",
            )
        } else {
            buildLiftStepForMachine(machine, state.athlete, meso, session.readiness)
        }
        val list = session.steps.toMutableList()
        // Insert lifts before final cardio finisher if session isn't already in summary
        val cardioIdx = list.indexOfLast { it.type == "cardio" && !it.done }
        if (newStep.type == "lift" && cardioIdx >= 0 && session.phase != "summary") {
            list.add(cardioIdx, newStep)
        } else {
            list.add(newStep)
        }
        val nextIndex = list.indexOfFirst { !it.done }.takeIf { it >= 0 } ?: list.lastIndex
        val nextPhase = if (session.phase == "summary") "active" else session.phase
        return state.copy(
            activeSession = session.copy(
                steps = list,
                currentStepIndex = if (session.phase == "summary") nextIndex else session.currentStepIndex,
                phase = nextPhase,
                estimatedMin = estimateSessionMinutes(list),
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

        for (step in session.steps) {
            if (step.type == "cardio" && step.done) {
                cardioSec += step.durationSec
                continue
            }
            if (step.type != "lift") continue
            val doneWork = step.sets.filter { it.kind == "work" && it.done }
            if (doneWork.isEmpty()) continue
            totalWorkingSets += doneWork.size

            val machine = FloorCatalog.getMachineById(step.stationId) ?: continue
            val prev = lifts[machine.id]

            if (machine.loadType == "bodyweight") {
                val allTop = doneWork.all { (it.actualReps ?: it.targetReps) >= it.repMax }
                val nextBonus = ((prev?.repBonus ?: 0) + if (allTop && !session.isDeload) 1 else 0).coerceIn(0, 12)
                val repsList = doneWork.map { it.actualReps ?: it.targetReps }
                lifts[machine.id] = (prev ?: LiftRecord()).copy(
                    repBonus = nextBonus,
                    progressionState = if (allTop) "step_up" else "hold",
                    calibrated = true,
                    lastReps = repsList,
                    lastAt = nowMs,
                )
                highlights += WorkoutHighlight(
                    name = machine.name,
                    summary = "${doneWork.size}×${repsList.joinToString("/")} BW",
                    e1rmGain = 0.0,
                )
                continue
            }

            val setE1rms = doneWork.map { s ->
                val reps = s.actualReps ?: s.targetReps
                val totalKg = ScienceEngine.totalMechanicalKg(machine, s.weightKg)
                ScienceEngine.estimate1RM(totalKg, reps, s.rir)
            }.sorted()
            val medianE1rm = setE1rms[setE1rms.size / 2]
            val prevE1rm = ScienceEngine.resolveMachineE1rm(machine, prev)

            val updatedE1rm = when {
                medianE1rm >= prevE1rm -> medianE1rm
                session.isDeload || session.isDiscounted -> prevE1rm
                else -> round((0.65 * prevE1rm + 0.35 * medianE1rm) * 100.0) / 100.0
            }

            val allHitTop = !session.isDeload && doneWork.all { (it.actualReps ?: 0) >= it.repMax }
            val missedBadly = !session.isDeload && doneWork.count { (it.actualReps ?: it.repMin) < it.repMin } >= 2
            val nextProg = when {
                allHitTop -> "step_up"
                missedBadly -> "step_down"
                else -> "hold"
            }
            val lastWorkW = doneWork.last().weightKg
            val repsArr = doneWork.map { it.actualReps ?: it.targetReps }
            val hist = ((prev?.history ?: emptyList()) + LiftHistoryPoint(
                date = nowMs,
                e1rm = updatedE1rm,
                weightKg = lastWorkW,
                discounted = session.isDeload || session.isDiscounted,
            )).takeLast(12)

            lifts[machine.id] = LiftRecord(
                e1rm = updatedE1rm,
                tareKg = machine.tareKg,
                lastWeight = lastWorkW,
                lastWorkingKg = lastWorkW,
                lastRepMax = doneWork.first().repMax,
                progressionState = nextProg,
                calibrated = true,
                lastReps = repsArr,
                lastAt = nowMs,
                history = hist,
            )

            val gain = round((updatedE1rm - prevE1rm) * 10.0) / 10.0
            val suffix = if (machine.loadType == "plate_per_side") "/side" else ""
            highlights += WorkoutHighlight(
                name = machine.name,
                summary = "${doneWork.size}×[${repsArr.joinToString(",")}] @ ${ScienceEngine.formatKgNumber(lastWorkW)} kg$suffix",
                e1rmGain = max(0.0, gain),
            )
        }

        val startedMs = session.startedAt ?: (nowMs - 35 * 60_000L)
        val rawDurMin = ((nowMs - startedMs) / 60_000.0).roundToInt()
        val healedDurMin = if (rawDurMin > 240) {
            (totalWorkingSets * 4 + 10).coerceIn(25, 90)
        } else {
            rawDurMin.coerceIn(10, 180)
        }
        val effectiveEndMs = if (rawDurMin > 240) startedMs + healedDurMin * 60_000L else nowMs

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

        val newHistoryEntry = WorkoutHistoryEntry(
            id = session.id.ifBlank { "hist_$nowMs" },
            startedAt = startedMs,
            date = effectiveEndMs,
            isFingerSession = false,
            splitName = session.splitName,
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
            .take(80)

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
}
