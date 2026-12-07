package com.tsuro.weights.domain

import com.tsuro.weights.model.AthleteProfile
import com.tsuro.weights.model.LiftRecord
import com.tsuro.weights.model.ReadinessSnapshot
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

data class GoalProfile(
    val id: String,
    val name: String,
    val short: String,
    val tagline: String,
    val compoundRestSec: Int,
    val posteriorRestSec: Int,
    val isolationRestSec: Int,
    val priorityMovements: List<String>,
)

data class GoalSummary(
    val goals: List<String>,
    val short: String,
    val name: String,
    val badge: String,
    val isMulti: Boolean,
)

data class FocusAreaSpec(
    val id: String,
    val label: String,
    val muscles: List<String>,
)

data class MesocyclePhase(
    val week: Int,
    val totalWeeks: Int,
    val block: Int,
    val blockName: String,
    val name: String,
    val headerTag: String,
    val summary: String,
    val compoundWindow: Pair<Int, Int>,
    val posteriorWindow: Pair<Int, Int>,
    val isolationWindow: Pair<Int, Int>,
    val loadDelta: Double,
    val setMult: Double,
    val rir: Int,
    val deload: Boolean,
)

data class LadderEntry(
    val kg: Double,
    val pin: Double,
    val addons: Int,
    val addonKg: Double,
)

data class HrZoneInfo(
    val zone: Int,
    val label: String,
    val pctHrr: Int,
)

object ScienceEngine {
    val GOAL_PROFILES: Map<String, GoalProfile> = mapOf(
        "hypertrophy" to GoalProfile(
            id = "hypertrophy",
            name = "Build Muscle",
            short = "Build Muscle",
            tagline = "Grow & sculpt · 8–12 reps",
            compoundRestSec = 120,
            posteriorRestSec = 95,
            isolationRestSec = 75,
            priorityMovements = listOf("squat", "hinge", "vert_pull", "horiz_push", "horiz_pull", "vert_push", "knee_flex", "knee_ext", "pec_fly", "calf", "core"),
        ),
        "fat_loss" to GoalProfile(
            id = "fat_loss",
            name = "Lose Fat",
            short = "Lose Fat",
            tagline = "Zone 2 burn + brisk pace",
            compoundRestSec = 105,
            posteriorRestSec = 85,
            isolationRestSec = 65,
            priorityMovements = listOf("squat", "hinge", "vert_pull", "horiz_push", "horiz_pull", "vert_push", "knee_flex", "knee_ext", "core"),
        ),
        "max_strength" to GoalProfile(
            id = "max_strength",
            name = "Max Strength & Power",
            short = "Max Strength",
            tagline = "Force & power · 3–8 reps",
            compoundRestSec = 150,
            posteriorRestSec = 105,
            isolationRestSec = 75,
            priorityMovements = listOf("vert_pull", "horiz_pull", "knee_flex", "squat", "hinge", "vert_push", "horiz_push", "core", "scapular", "calf"),
        ),
        "endurance" to GoalProfile(
            id = "endurance",
            name = "Cardio & Stamina",
            short = "Cardio & Health",
            tagline = "VO₂max & heart stamina",
            compoundRestSec = 95,
            posteriorRestSec = 80,
            isolationRestSec = 60,
            priorityMovements = listOf("squat", "hinge", "vert_pull", "horiz_push", "horiz_pull", "vert_push", "knee_flex", "core"),
        ),
        "body_focus" to GoalProfile(
            id = "body_focus",
            name = "Target Body Parts",
            short = "Body Focus",
            tagline = "Extra sets on chosen areas (5w cycle)",
            compoundRestSec = 115,
            posteriorRestSec = 90,
            isolationRestSec = 70,
            priorityMovements = listOf("hinge", "squat", "vert_pull", "horiz_pull", "horiz_push", "vert_push", "knee_flex", "core", "scapular"),
        ),
    )

    val SELECTABLE_GOAL_IDS = listOf("hypertrophy", "fat_loss", "max_strength", "endurance")
    private val GOAL_ANCHOR_PRIORITY = listOf("max_strength", "hypertrophy", "fat_loss", "endurance", "body_focus")

    val FOCUS_AREAS = listOf(
        FocusAreaSpec("glutes", "Glutes", listOf("glutes", "hamstrings")),
        FocusAreaSpec("core", "Core", listOf("core", "lower_back")),
        FocusAreaSpec("pull", "Back & Pull", listOf("lats", "upper_back", "biceps", "forearms")),
        FocusAreaSpec("legs", "Quads & Calves", listOf("quads", "calves")),
        FocusAreaSpec("push", "Chest & Shoulders", listOf("chest", "shoulders", "rear_delt")),
    )

    val PAIN_LOCATIONS = listOf(
        "fingers" to "Hands / Grip / Wrists",
        "shoulder" to "Shoulder",
        "lower_back" to "Lower Back",
        "knee" to "Knee",
    )

    val MESOCYCLE_WEEKS: Map<Int, MesocyclePhase> = mapOf(
        1 to MesocyclePhase(1, 8, 1, "Base Phase", "Base W1", "Base · W1/8", "8–10 rep structural & muscle base", 8 to 10, 10 to 12, 12 to 15, 0.0, 1.0, 2, false),
        2 to MesocyclePhase(2, 8, 1, "Base Phase", "Build W2", "Base · W2/8", "8–10 rep progressive base", 8 to 10, 10 to 12, 12 to 15, 0.02, 1.0, 2, false),
        3 to MesocyclePhase(3, 8, 1, "Base Phase", "Heavy W3", "Heavy · W3/8", "6–8 rep heavy force & tendon strain", 6 to 8, 8 to 10, 12 to 15, 0.02, 1.0, 1, false),
        4 to MesocyclePhase(4, 8, 1, "Base Deload", "Deload W4", "Deload · W4/8", "Light recovery week (−45% sets, −10% load)", 8 to 8, 8 to 10, 12 to 12, -0.10, 0.5, 3, true),
        5 to MesocyclePhase(5, 8, 2, "Neural Strength", "Bridge W5", "Neural · W5/8", "5–7 rep heavy strength bridge", 5 to 7, 6 to 8, 10 to 12, 0.0, 1.0, 2, false),
        6 to MesocyclePhase(6, 8, 2, "Neural Strength", "Force W6", "Neural · W6/8", "4–6 rep high-force recruitment", 4 to 6, 6 to 8, 10 to 12, 0.02, 1.0, 2, false),
        7 to MesocyclePhase(7, 8, 2, "Neural Peak", "Peak W7", "Peak · W7/8", "3–5 rep peak neural force", 3 to 5, 6 to 8, 10 to 12, 0.03, 1.0, 1, false),
        8 to MesocyclePhase(8, 8, 2, "Neural Deload", "Deload W8", "Deload · W8/8", "Fast neural taper & reset (−45% sets)", 5 to 5, 8 to 8, 10 to 12, -0.12, 0.5, 3, true),
    )

    val STANDARD_MESO_WEEKS: Map<Int, MesocyclePhase> = mapOf(
        1 to MesocyclePhase(1, 5, 1, "Standard Cycle", "Base W1", "Base · W1/5", "8–12 rep baseline volume", 8 to 10, 10 to 12, 12 to 15, 0.0, 1.0, 2, false),
        2 to MesocyclePhase(2, 5, 1, "Standard Cycle", "Build W2", "Build · W2/5", "Progressive overload week", 8 to 10, 10 to 12, 12 to 15, 0.015, 1.0, 2, false),
        3 to MesocyclePhase(3, 5, 1, "Standard Cycle", "Progress W3", "Progress · W3/5", "Sustained progressive overload", 8 to 10, 10 to 12, 12 to 15, 0.025, 1.0, 2, false),
        4 to MesocyclePhase(4, 5, 1, "Standard Cycle", "Push W4", "Push · W4/5", "Peak effort before recovery deload", 8 to 10, 10 to 12, 12 to 15, 0.03, 1.0, 1, false),
        5 to MesocyclePhase(5, 5, 1, "Recovery Deload", "Deload W5", "Deload · W5/5", "Recovery deload (−45% sets, −10% load)", 8 to 8, 10 to 10, 12 to 12, -0.10, 0.5, 3, true),
    )

    val MATRIX_STACK_PINS: Map<String, List<Double>> = mapOf(
        // MG-5STACK Lat Pulldown & Low Row: 7 upper plates (10 lb + 6×15 lb rounded whole-kg decals: 4.5..45 kg)
        // followed by 10 thicker 20 lb (9 kg) lower plates (54..135 kg) + up to 2 × 2.3 kg rubber add-ons
        "magnum_heavy" to listOf(
            4.5, 11.0, 18.0, 25.0, 32.0, 39.0, 45.0, 54.0, 63.0, 72.0, 81.0, 90.0, 99.0, 108.0, 117.0, 126.0, 135.0,
        ),
        "ultra_standard" to listOf(
            4.5, 9.0, 13.5, 18.0, 22.5, 27.0, 31.5, 36.0, 40.5, 45.0, 49.5, 54.0, 58.5, 63.0, 67.5, 72.0, 76.5, 81.0, 85.5, 90.0, 94.5, 99.0, 103.5, 108.0, 112.5, 117.0, 121.5, 126.0, 130.5, 135.0,
        ),
        "ultra_leg_press" to listOf(
            9.0, 18.0, 27.0, 36.0, 45.0, 54.0, 63.0, 72.0, 81.0, 90.0, 99.0, 108.0, 117.0, 126.0, 135.0, 144.0, 153.0, 162.0, 171.0, 180.0, 189.0,
        ),
        "crossover_2to1" to listOf(
            2.3, 4.5, 6.8, 9.0, 11.3, 13.5, 15.8, 18.0, 20.3, 22.5, 24.8, 27.0, 29.3, 31.5, 33.8, 36.0, 38.3, 40.5, 42.8, 45.0, 47.3, 49.5, 51.8, 54.0,
        ),
    )

    fun derivePrimaryGoalId(goalIds: List<String>): String {
        val valid = goalIds.filter { GOAL_PROFILES.containsKey(it) }
        for (pref in GOAL_ANCHOR_PRIORITY) {
            if (valid.contains(pref)) return pref
        }
        return "hypertrophy"
    }

    fun normalizeAthleteGoals(athlete: AthleteProfile): List<String> {
        val single = athlete.goal.takeIf { GOAL_PROFILES.containsKey(it) }.orEmpty()
        val clean = athlete.goals.filter { GOAL_PROFILES.containsKey(it) }.distinct()
        if (clean.isNotEmpty()) {
            if (single.isNotEmpty() && !clean.contains(single)) return listOf(single)
            return clean
        }
        return listOf(single.ifEmpty { "max_strength" })
    }

    fun hasAthleteGoal(athlete: AthleteProfile, goalId: String): Boolean =
        normalizeAthleteGoals(athlete).contains(goalId)

    fun isClimberAthlete(athlete: AthleteProfile): Boolean {
        athlete.climberMode?.let { return it }
        if (athlete.inSeasonNeuralOnly || athlete.recentClimbingAt != null) return true
        val goals = normalizeAthleteGoals(athlete)
        return goals.size == 1 && goals[0] == "max_strength"
    }

    fun describeAthleteGoals(athlete: AthleteProfile): GoalSummary {
        val goals = normalizeAthleteGoals(athlete)
        val set = goals.toSet()
        if (goals.size <= 1) {
            val g = GOAL_PROFILES[goals.firstOrNull()] ?: GOAL_PROFILES.getValue("hypertrophy")
            return GoalSummary(goals, g.short, g.name, "Select 1 or combine", false)
        }
        if (set == setOf("hypertrophy", "fat_loss")) {
            return GoalSummary(goals, "Body Recomp", "Body Recomposition (Muscle + Fat Loss)", "✓ Body Recomp · Muscle + Fat Loss", true)
        }
        if (set == setOf("hypertrophy", "fat_loss", "endurance")) {
            return GoalSummary(goals, "Recomp + Cardio", "Body Recomp + VO₂ Stamina", "✓ Recomp + Cardio Stamina", true)
        }
        if (set == setOf("max_strength", "hypertrophy")) {
            return GoalSummary(goals, "Strength + Muscle", "Powerbuilding (Strength + Muscle)", "✓ Strength + Hypertrophy", true)
        }
        if (set == setOf("max_strength", "fat_loss")) {
            return GoalSummary(goals, "Lean Strength", "Lean Strength & Fat Burn", "✓ Lean Strength + Fat Loss", true)
        }
        if (set == setOf("fat_loss", "endurance")) {
            return GoalSummary(goals, "Fat Loss + Cardio", "Fat Loss & VO₂ Conditioning", "✓ Fat Burn + Cardio Stamina", true)
        }
        if (set == setOf("hypertrophy", "endurance")) {
            return GoalSummary(goals, "Muscle + Cardio", "Lean Muscle & VO₂ Stamina", "✓ Muscle + Cardio Stamina", true)
        }
        val labels = goals.map { GOAL_PROFILES[it]?.short ?: it }
        return GoalSummary(goals, labels.joinToString(" + "), labels.joinToString(" + "), "✓ ${labels.joinToString(" + ")}", true)
    }

    fun getMesocyclePhase(athlete: AthleteProfile, weekOverride: Int? = null): MesocyclePhase {
        val safeWeek = max(1, weekOverride ?: athlete.mesocycle.week)
        return if (hasAthleteGoal(athlete, "max_strength")) {
            val w8 = ((safeWeek - 1) % 8) + 1
            MESOCYCLE_WEEKS.getValue(w8)
        } else {
            val w5 = ((safeWeek - 1) % 5) + 1
            STANDARD_MESO_WEEKS.getValue(w5)
        }
    }

    fun estimateMaxHrFromAge(age: Int): Int {
        val safeAge = age.coerceIn(14, 90)
        return (208.0 - 0.7 * safeAge).roundToInt()
    }

    fun totalMechanicalKg(machine: GymMachine, displayedKg: Double): Double {
        if (machine.loadType == "cardio" || machine.loadType == "bodyweight") return 0.0
        val d = max(0.0, displayedKg)
        return if (machine.loadType == "plate_per_side") {
            machine.tareKg + 2.0 * d
        } else {
            d
        }
    }

    fun displayedFromTotalKg(machine: GymMachine, totalKg: Double): Double {
        if (machine.loadType == "cardio" || machine.loadType == "bodyweight") return 0.0
        val t = max(0.0, totalKg)
        return if (machine.loadType == "plate_per_side") {
            max(0.0, (t - machine.tareKg) / 2.0)
        } else {
            t
        }
    }

    fun estimate1RM(weightKg: Double, reps: Int, rir: Int = 2): Double {
        if (weightKg <= 0.0) return 0.0
        val safeRir = max(0, rir)
        val effReps = (max(1, reps) + safeRir).coerceIn(1, 25)
        if (effReps == 1) return round(weightKg * 100.0) / 100.0
        return round(weightKg * (1.0 + effReps / 30.0) * 100.0) / 100.0
    }

    fun inverseEpleyKg(e1rm: Double, reps: Int, rir: Int = 2): Double {
        if (e1rm <= 0.0) return 0.0
        val safeRir = max(0, rir)
        val effReps = (max(1, reps) + safeRir).coerceIn(1, 25)
        if (effReps == 1) return e1rm
        return e1rm / (1.0 + effReps / 30.0)
    }

    fun canUseZeroPlates(machine: GymMachine): Boolean =
        machine.loadType == "plate_per_side" && machine.tareKg > 0.0

    fun getMachineLoadLadder(
        machine: GymMachine,
        mainPinOnly: Boolean = false,
        allowZero: Boolean = canUseZeroPlates(machine),
    ): List<LadderEntry> {
        if (machine.loadType == "cardio" || machine.loadType == "bodyweight") return emptyList()
        if (machine.loadType == "plate_per_side") {
            val out = mutableListOf<LadderEntry>()
            if (allowZero) out += LadderEntry(0.0, 0.0, 0, 0.0)
            var w = 2.5
            while (w <= 180.0 + 1e-6) {
                val clean = round(w * 10.0) / 10.0
                out += LadderEntry(clean, clean, 0, 0.0)
                w += 2.5
            }
            return out
        }

        val mode = machine.stackMode
        val pins = MATRIX_STACK_PINS[mode] ?: MATRIX_STACK_PINS.getValue("ultra_standard")
        val dialOffsets = if (mainPinOnly) {
            listOf(0.0)
        } else {
            when (mode) {
                "ultra_leg_press" -> listOf(0.0, 2.3, 4.5, 6.8)
                "magnum_heavy" -> listOf(0.0, 2.3, 4.6)
                "ultra_standard" -> listOf(0.0, 1.1, 2.3, 3.4)
                else -> listOf(0.0)
            }
        }
        val list = mutableListOf<LadderEntry>()
        for (pin in pins) {
            dialOffsets.forEachIndexed { idx, off ->
                val kg = round((pin + off) * 10.0) / 10.0
                list += LadderEntry(kg, pin, idx, off)
            }
        }
        return list.sortedBy { it.kg }
    }

    fun findNearestLadderEntry(
        machine: GymMachine,
        rawKg: Double,
        mainPinOnly: Boolean = false,
        allowZero: Boolean = canUseZeroPlates(machine),
    ): LadderEntry? {
        val ladder = getMachineLoadLadder(machine, mainPinOnly, allowZero)
        if (ladder.isEmpty()) return null
        val target = max(0.0, rawKg)
        var best = ladder.first()
        var bestDiff = abs(best.kg - target)
        for (i in 1 until ladder.size) {
            val d = abs(ladder[i].kg - target)
            if (d < bestDiff - 1e-6) {
                best = ladder[i]
                bestDiff = d
            }
        }
        return best
    }

    fun snapMachineLoadKg(
        machine: GymMachine,
        rawKg: Double,
        mainPinOnly: Boolean = false,
        allowZero: Boolean = canUseZeroPlates(machine),
    ): Double = findNearestLadderEntry(machine, rawKg, mainPinOnly, allowZero)?.kg ?: 0.0

    fun nudgeWeightKg(
        machine: GymMachine,
        currentKg: Double,
        stepsDelta: Int,
        allowZero: Boolean = canUseZeroPlates(machine),
    ): Double {
        val ladder = getMachineLoadLadder(machine, mainPinOnly = false, allowZero = allowZero)
        if (ladder.isEmpty()) return currentKg
        var idx = 0
        var bestDiff = Double.MAX_VALUE
        ladder.forEachIndexed { i, entry ->
            val d = abs(entry.kg - currentKg)
            if (d < bestDiff) {
                bestDiff = d
                idx = i
            }
        }
        val nextIdx = (idx + stepsDelta).coerceIn(0, ladder.lastIndex)
        return ladder[nextIdx].kg
    }

    fun formatKgNumber(value: Double): String {
        val rounded = round(value * 10.0) / 10.0
        return if (abs(rounded - rounded.roundToInt()) < 0.05) {
            rounded.roundToInt().toString()
        } else {
            String.format(Locale.US, "%.1f", rounded)
        }
    }

    fun formatLoadWithUnit(kg: Double, unit: String = "kg"): String {
        return if (unit == "lb") {
            val lbs = (kg * 2.20462).roundToInt()
            "$lbs lb"
        } else {
            "${formatKgNumber(kg)} kg"
        }
    }

    fun describeMachineSetupLoad(machine: GymMachine, displayedKg: Double, unit: String = "kg"): String {
        if (machine.loadType == "bodyweight") return "Bodyweight · Turf mat"
        if (machine.loadType == "cardio") return "Matrix Console"
        if (machine.loadType == "plate_per_side") {
            val total = totalMechanicalKg(machine, displayedKg)
            if (displayedKg <= 0.01) {
                return "Empty sled/bar (${formatKgNumber(total)} kg total)"
            }
            val plates = greedyPlateBreakdown(displayedKg)
            return "Each side: $plates · (${formatLoadWithUnit(total, unit)} total)"
        }
        val entry = findNearestLadderEntry(machine, displayedKg) ?: return formatLoadWithUnit(displayedKg, unit)
        return if (entry.addonKg <= 0.01) {
            "Pin at ${formatKgNumber(entry.pin)} kg"
        } else if (machine.stackMode == "magnum_heavy") {
            "Pin at ${formatKgNumber(entry.pin)} + ${entry.addons}×2.3 kg rubber (${formatLoadWithUnit(entry.kg, unit)})"
        } else {
            "Pin at ${formatKgNumber(entry.pin)} · top dial ${formatKgNumber(entry.addonKg)} kg (${formatLoadWithUnit(entry.kg, unit)})"
        }
    }

    private fun greedyPlateBreakdown(perSideKg: Double): String {
        val available = listOf(20.0, 15.0, 10.0, 5.0, 2.5, 1.25)
        var rem = round(perSideKg * 100.0) / 100.0
        val out = mutableListOf<String>()
        for (p in available) {
            while (rem >= p - 0.05) {
                out += formatKgNumber(p)
                rem = round((rem - p) * 100.0) / 100.0
            }
        }
        return if (out.isEmpty()) "${formatKgNumber(perSideKg)} kg" else "${out.joinToString(" + ")} kg"
    }

    fun resolveMachineE1rm(machine: GymMachine, record: LiftRecord?): Double {
        if (machine.loadType == "cardio" || machine.loadType == "bodyweight") return 0.0
        if (record != null && record.e1rm > 0.0) return record.e1rm
        val w = record?.lastWorkingKg?.takeIf { it > 0.0 } ?: machine.baselineWorkKg
        val r = record?.lastRepMax?.takeIf { it > 0 } ?: machine.baselineReps
        return estimate1RM(totalMechanicalKg(machine, w), r, 2)
    }

    fun buildSeedLifts(nowMs: Long = System.currentTimeMillis()): Map<String, LiftRecord> {
        val day = 86_400_000L
        val seeds = mapOf(
            "m_calf" to Triple(54.0, 12, 3),
            "m_leg_ext" to Triple(36.0, 12, 3),
            "m_leg_press" to Triple(12.5, 8, 3),
            "m_leg_curl" to Triple(36.0, 10, 3),
            "m_lower_back" to Triple(24.8, 12, 3),
            "m_low_row" to Triple(34.3, 10, 5),
            "m_lat_pull" to Triple(39.0, 10, 5),
            "m_chest_press" to Triple(36.0, 10, 5),
            "m_smith_incline" to Triple(7.5, 8, 5),
            "m_butterfly" to Triple(29.3, 12, 5),
            "m_reverse_fly" to Triple(22.5, 12, 5),
        )
        val out = mutableMapOf<String, LiftRecord>()
        for (m in FloorCatalog.GYM_MACHINES) {
            val s = seeds[m.id] ?: continue
            val snapped = snapMachineLoadKg(m, s.first)
            val e1rm = estimate1RM(totalMechanicalKg(m, snapped), s.second, 2)
            val ts = nowMs - s.third * day
            out[m.id] = LiftRecord(
                e1rm = e1rm,
                tareKg = m.tareKg,
                lastWeight = snapped,
                lastWorkingKg = snapped,
                lastRepMax = s.second,
                progressionState = "hold",
                calibrated = false,
                lastReps = listOf(s.second, s.second, s.second),
                lastAt = ts,
            )
        }
        return out
    }

    /**
     * Re-snaps persisted lift working weights and any undone sets in `activeSession` against
     * the latest `MATRIX_STACK_PINS` ladders (e.g. healing legacy 24.8 kg warm-ups -> 25 kg on MG-5STACK).
     */
    fun resnapStateToCatalog(state: com.tsuro.weights.model.WeightsState): com.tsuro.weights.model.WeightsState {
        val nextLifts = state.athlete.lifts.mapValues { (machineId, rec) ->
            val m = FloorCatalog.getMachineById(machineId)
            if (m == null || m.loadType == "cardio" || m.loadType == "bodyweight") {
                rec
            } else {
                val allowZero = canUseZeroPlates(m)
                val snappedWork = if (rec.lastWorkingKg > 0.0 || allowZero) {
                    snapMachineLoadKg(m, rec.lastWorkingKg, mainPinOnly = false, allowZero = allowZero)
                } else {
                    rec.lastWorkingKg
                }
                val snappedLast = if (rec.lastWeight > 0.0 || allowZero) {
                    snapMachineLoadKg(m, rec.lastWeight, mainPinOnly = false, allowZero = allowZero)
                } else {
                    rec.lastWeight
                }
                rec.copy(lastWorkingKg = snappedWork, lastWeight = snappedLast)
            }
        }

        val nextSession = state.activeSession?.let { sess ->
            val nextSteps = sess.steps.map { st ->
                val m = if (st.type == "lift") FloorCatalog.getMachineById(st.stationId) else null
                if (m == null || m.loadType == "cardio" || m.loadType == "bodyweight") {
                    st
                } else {
                    val allowZero = canUseZeroPlates(m)
                    val nextSets = st.sets.map { s ->
                        if (s.done || (s.weightKg <= 0.0 && !allowZero)) {
                            s
                        } else {
                            val snapped = snapMachineLoadKg(
                                machine = m,
                                rawKg = s.weightKg,
                                mainPinOnly = s.kind == "warmup",
                                allowZero = allowZero,
                            )
                            s.copy(weightKg = snapped)
                        }
                    }
                    st.copy(sets = nextSets)
                }
            }
            sess.copy(steps = nextSteps)
        }

        return state.copy(
            athlete = state.athlete.copy(lifts = nextLifts),
            activeSession = nextSession,
        )
    }

    fun buildPersonalizedInitialLifts(bodyweightKg: Double, experience: String): Map<String, LiftRecord> {
        val bw = bodyweightKg.coerceIn(35.0, 180.0)
        val bwFactor = (bw / 70.0).coerceIn(0.65, 1.40)
        val expFactor = when (experience) {
            "beginner" -> 0.62
            "experienced" -> 1.0
            else -> 0.82
        }
        val mult = bwFactor * expFactor
        val lifts = mutableMapOf<String, LiftRecord>()
        for (m in FloorCatalog.GYM_MACHINES) {
            if (m.loadType == "cardio" || m.loadType == "bodyweight") continue
            val baseTotal = totalMechanicalKg(m, m.baselineWorkKg.takeIf { it > 0.0 } ?: 25.0)
            val targetTotal = baseTotal * mult
            val allowZero = canUseZeroPlates(m)
            val rawDisplayed = if (m.loadType == "plate_per_side") {
                max(0.0, (targetTotal - m.tareKg) / 2.0)
            } else {
                max(4.5, targetTotal)
            }
            val snapped = snapMachineLoadKg(m, rawDisplayed, allowZero = allowZero)
            val e1rm = estimate1RM(totalMechanicalKg(m, snapped), m.baselineReps, 2)
            lifts[m.id] = LiftRecord(
                e1rm = e1rm,
                tareKg = m.tareKg,
                lastWeight = snapped,
                lastWorkingKg = snapped,
                lastRepMax = m.baselineReps,
                progressionState = "hold",
                calibrated = false,
            )
        }
        return lifts
    }

    fun evaluateReadiness(athlete: AthleteProfile, nowMs: Long = System.currentTimeMillis()): ReadinessSnapshot {
        var score = 86
        val notes = mutableListOf<String>()
        val rhrDiff = athlete.todayRhr - athlete.baselineRhr
        when {
            rhrDiff <= -2 -> {
                score += 6
                notes += "RHR ${athlete.todayRhr}"
            }
            rhrDiff >= 7 -> {
                score -= 24
                notes += "RHR +$rhrDiff"
            }
            rhrDiff >= 4 -> {
                score -= 12
                notes += "RHR +$rhrDiff"
            }
            else -> notes += "RHR ${athlete.todayRhr}"
        }

        val todayHrv = athlete.todayHrv
        val baseHrv = athlete.baselineHrv
        val hrvSd = athlete.baselineHrvSd
        if (todayHrv != null && todayHrv > 0 && baseHrv > 0) {
            if (hrvSd != null && hrvSd >= 3.0) {
                val z = (todayHrv - baseHrv) / hrvSd
                when {
                    z >= 0.5 -> score += 6
                    z <= -1.5 -> score -= 22
                    z <= -0.75 -> score -= 10
                }
            } else {
                val ratio = todayHrv / baseHrv
                when {
                    ratio >= 1.05 -> score += 6
                    ratio <= 0.74 -> score -= 22
                    ratio <= 0.86 -> score -= 10
                }
            }
            notes += "HRV ${todayHrv.roundToInt()}ms"
        }

        athlete.sleepHours?.let { sh ->
            when {
                sh < 5.5 -> score -= 16
                sh < 6.5 -> score -= 8
                sh >= 7.5 -> score += 4
            }
            notes += "Sleep ${formatKgNumber(sh)}h"
        }

        athlete.sleepAvg7d?.let { avg ->
            when {
                avg < 5.8 -> score -= 10
                avg < 6.5 -> score -= 5
            }
        }

        athlete.lastWorkoutAt?.let { lastW ->
            if (nowMs > lastW && nowMs - lastW < 18 * 3_600_000L) {
                score -= 18
                notes += "Lifted <18h ago"
            }
        }

        athlete.recentClimbingAt?.let { lastC ->
            if (nowMs > lastC && nowMs - lastC < 18 * 3_600_000L) {
                val pen = when {
                    athlete.climbingMin72h >= 90 -> 11
                    athlete.climbingMin72h in 1..39 -> 4
                    else -> 8
                }
                score -= pen
            }
        }

        val clamped = score.coerceIn(30, 99)
        return when {
            clamped >= 85 -> ReadinessSnapshot(clamped, "prime", "Fresh", notes.joinToString(" · "), 1.0, 1.0)
            clamped >= 70 -> ReadinessSnapshot(clamped, "ready", "Ready", notes.joinToString(" · "), 1.0, 1.0)
            clamped >= 55 -> ReadinessSnapshot(clamped, "fatigued", "Fatigued", notes.joinToString(" · "), 0.95, 0.85)
            else -> ReadinessSnapshot(clamped, "recover", "Recover", notes.joinToString(" · "), 0.88, 0.70)
        }
    }

    fun computeHrZone(bpm: Int, restingHr: Int, maxHr: Int): HrZoneInfo {
        val rhr = restingHr.coerceIn(38, 105)
        val mhr = max(rhr + 40, maxHr)
        val pct = (((bpm - rhr).toDouble() / (mhr - rhr).toDouble()) * 100.0).roundToInt().coerceIn(0, 105)
        return when {
            pct >= 90 -> HrZoneInfo(5, "Z5 VO₂", pct)
            pct >= 80 -> HrZoneInfo(4, "Z4 Threshold", pct)
            pct >= 70 -> HrZoneInfo(3, "Z3 Tempo", pct)
            pct >= 60 -> HrZoneInfo(2, "Z2 Aerobic", pct)
            else -> HrZoneInfo(1, "Z1 Recovery", pct)
        }
    }

    /**
     * Asymmetric HR Rest Brake:
     * Ignores first 15s (wrist optical PPG lag). At <= 1s remaining in rest mode,
     * if live BPM exceeds 60% HRR ceiling and extensions < 4, adds +15s rest block.
     */
    fun evaluateHrRestBrake(
        liveBpm: Int?,
        elapsedRestSec: Int,
        remainingRestSec: Int,
        hrExtensions: Int,
        restingHr: Int,
        maxHr: Int,
        autoExtendEnabled: Boolean,
    ): Pair<Boolean, String> {
        if (!autoExtendEnabled || liveBpm == null || liveBpm <= 0) return false to ""
        if (elapsedRestSec < 15 || remainingRestSec > 1 || hrExtensions >= 4) return false to ""
        val ceiling = (restingHr + 0.60 * max(40, maxHr - restingHr)).roundToInt()
        return if (liveBpm > ceiling) {
            true to "HR $liveBpm > $ceiling bpm (60% HRR) · +15s recovery"
        } else {
            false to ""
        }
    }
}
