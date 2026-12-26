package com.tsuro.weights.domain

import com.tsuro.weights.model.AthleteProfile
import com.tsuro.weights.model.LiftRecord
import com.tsuro.weights.model.ReadinessSnapshot
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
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
        FocusAreaSpec("legs", "Quads & Calves", listOf("quads", "calves", "adductors")),
        FocusAreaSpec("push", "Chest & Shoulders", listOf("chest", "shoulders", "rear_delt", "triceps")),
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

    /** Manegg Motion MG-A538 dumbbell rack (verified directly from floor photos: 1–10 kg hex + 12.5–35 kg Matrix urethane). */
    val DUMBBELL_KG_LADDER: List<Double> = listOf(
        1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0, 10.0,
        12.5, 15.0, 17.5, 20.0, 22.5, 25.0, 27.5, 30.0, 32.5, 35.0,
    )

    /** Single Olympic plates available at Manegg Motion for chest-held exercises (45° Back Ext, GHD). */
    val SINGLE_HELD_PLATES_KG: List<Double> = listOf(2.5, 5.0, 10.0, 15.0, 20.0)

    /**
     * Photo-verified Matrix Ultra G7 10-lb plate KG stickers (verified from Manegg Motion G7-S23 Shoulder Press):
     * 10 lb = 4.5 kg (top head plate), then integer-rounded plates:
     * 9, 14, 18, 23, 27, 32, 36, 41, 45, 50, 54, 59, 63, 68, 72, 77, 81, 86, 90 (and 95, 99, 104, 108 on 24-plate stacks).
     */
    private fun matrixUltra10LbPins(count: Int): List<Double> =
        List(count) { i ->
            val n = i + 1
            if (n == 1) 4.5 else ceil(n * 4.5)
        }

    val MATRIX_STACK_PINS: Map<String, List<Double>> = mapOf(
        // Matrix Ultra G7-S78 Glute: 14 × 10 lb (4.5, 9, 14, ..., 63 kg / 140 lbs) + top dial 1.1 / 2.3 / 3.4 kg → 66.4 kg
        "ultra_63" to matrixUltra10LbPins(14),
        // Matrix Ultra 90 kg / 200 lb machines (G7-S21, S23, S40, S55, S72, S74, S75): photo-verified 4.5, 9, 14, 18, 23, ..., 90 kg (+ dial → 93.4 kg)
        "ultra_90" to matrixUltra10LbPins(20),
        // Matrix Ultra 108 kg / 240 lb machines (G7-S13, S33, S34, S51, S52, S71): 24 × 10 lb (4.5, 9, 14, ..., 108 kg + dial → 111.4 kg)
        "ultra_108" to matrixUltra10LbPins(24),
        // Matrix Ultra G7-S42 Triceps Press (120 kg / 265 lbs): 16 upper × 10 lb (4.5..72 kg) + 7 lower × 15 lb (79..120 kg) + dial → 123.4 kg
        "ultra_120" to (
            matrixUltra10LbPins(16) +
                listOf(79.0, 86.0, 93.0, 100.0, 107.0, 113.0, 120.0)
            ),
        // Matrix Ultra G7-S22 Pec Fly / Rear Delt (135 kg / 300 lbs): 10 × 10 lb (4.5..45 kg) + 10 × 20 lb (54..135 kg) + dial → 138.4 kg
        "ultra_135" to (
            matrixUltra10LbPins(10) +
                List(10) { 45.0 + (it + 1) * 9.0 }
            ),
        // Matrix Ultra G7-S70 Seated Leg Press (180 kg / 400 lbs): 20 × 9.0 kg (+ top dial 2.3 / 4.5 / 6.8 kg → 186.8 kg)
        "ultra_180" to List(20) { (it + 1) * 9.0 },
        // Matrix Ultra G7-S79 Hip Thrust (189 kg / 420 lbs): 21 × 9.0 kg (+ top dial 2.3 / 4.5 / 6.8 kg → 195.8 kg)
        "ultra_189" to List(21) { (it + 1) * 9.0 },
        // MG-5STACK Lat Pulldown & Low Row (verified directly from Manegg Motion stack photo: 10 lbs / 4.5 kg top + 19×15 lb plates to 295 lbs / 134 kg + 2×2.3 kg rubber add-ons)
        "magnum_heavy" to listOf(
            4.5, 11.0, 18.0, 25.0, 32.0, 39.0, 45.0,
            52.0, 59.0, 66.0, 73.0, 79.0, 86.0, 93.0, 100.0, 107.0, 113.0, 120.0, 127.0, 134.0,
        ),
        // MG-5STACK Triceps Pushdown tower: 20 × 10 lb = 90 kg / 200 lbs (+ 2.3 kg rubber add-on → 92.3 kg)
        "magnum_triceps" to matrixUltra10LbPins(20),
        // MG-5STACK Adjustable Pulley & MG-924 Cable Crossover (2:1 ratio): 20 plates 2.3..45.0 kg effective (+ 1.1 kg eff rubber → 46.1 kg)
        "crossover_2to1" to listOf(
            2.3, 4.5, 6.8, 9.0, 11.3, 13.5, 15.8, 18.0, 20.3, 22.5, 24.8, 27.0, 29.3, 31.5, 33.8, 36.0, 38.3, 40.5, 42.8, 45.0,
        ),
        // Matrix Versa VS-VFT Functional Trainer Heavy Stack (95 kg / 210 lbs, 1:2 ratio): 21 plates 2.3..47.5 kg effective (+ 1.1 kg eff → 48.6 kg)
        "versa_ft_2to1" to listOf(
            2.3, 4.5, 6.8, 9.0, 11.3, 13.5, 15.8, 18.0, 20.3, 22.5, 24.8, 27.0, 29.3, 31.5, 33.8, 36.0, 38.3, 40.5, 42.8, 45.0, 47.5,
        ),
        // Legacy aliases kept for backwards compatibility
        "ultra_standard" to matrixUltra10LbPins(24),
        "ultra_leg_press" to List(20) { (it + 1) * 9.0 },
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
            // Only honor legacy scalar `goal` when `goals` is still at its single default value
            if (clean.size == 1 && clean[0] == "max_strength" && single.isNotEmpty() && single != "max_strength") {
                return listOf(single)
            }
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
        return when (machine.loadType) {
            "plate_per_side" -> machine.tareKg + 2.0 * d
            "plate_held" -> machine.tareKg + d
            else -> d
        }
    }

    fun displayedFromTotalKg(machine: GymMachine, totalKg: Double): Double {
        if (machine.loadType == "cardio" || machine.loadType == "bodyweight") return 0.0
        val t = max(0.0, totalKg)
        return when (machine.loadType) {
            "plate_per_side" -> max(0.0, (t - machine.tareKg) / 2.0)
            "plate_held" -> max(0.0, t - machine.tareKg)
            else -> t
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

    /** Upper effective per-side bound where a single extra 2.5 kg plate on one side is offered on guided rails (1.25, 3.75, 6.25). */
    const val SINGLE_SIDE_PLATE_MAX_PER_SIDE_KG = 6.5

    fun canUseZeroPlates(machine: GymMachine): Boolean =
        (machine.loadType == "plate_per_side" || machine.loadType == "plate_held") && machine.tareKg > 0.0

    /**
     * Returns true when [perSideKg] represents an asymmetric single-side 2.5 kg plate increment on a fixed-rail machine
     * (e.g., 1.25 = one 2.5 kg plate on one side only; 3.75 = 2.5 kg/side + one extra 2.5 kg on one side).
     */
    fun isSingleSideHalfStep(machine: GymMachine?, perSideKg: Double): Boolean {
        if (machine == null || machine.loadType != "plate_per_side" || !machine.allowSingleSidePlate) return false
        if (perSideKg <= 0.01) return false
        val halfSteps = round(perSideKg / 1.25).toInt()
        return halfSteps > 0 && halfSteps % 2 == 1 && abs(perSideKg - halfSteps * 1.25) < 0.05
    }

    fun getMachineLoadLadder(
        machine: GymMachine,
        mainPinOnly: Boolean = false,
        allowZero: Boolean = canUseZeroPlates(machine),
    ): List<LadderEntry> {
        if (machine.loadType == "cardio" || machine.loadType == "bodyweight") return emptyList()
        if (machine.loadType == "dumbbell") {
            return DUMBBELL_KG_LADDER.map { w -> LadderEntry(w, w, 0, 0.0) }
        }
        if (machine.loadType == "plate_held") {
            val out = mutableListOf<LadderEntry>()
            if (allowZero) out += LadderEntry(0.0, 0.0, 0, 0.0)
            for (plate in SINGLE_HELD_PLATES_KG) {
                out += LadderEntry(plate, plate, 0, 0.0)
            }
            return out
        }
        if (machine.loadType == "plate_per_side") {
            val out = mutableListOf<LadderEntry>()
            if (allowZero) out += LadderEntry(0.0, 0.0, 0, 0.0)
            val baseStep = if (machine.stepKg > 0.0) machine.stepKg else 2.5
            val step = if (mainPinOnly) max(2.5, baseStep) else baseStep
            val maxPerSide = when (machine.matrixCode) {
                "MG-PL70" -> 200.0
                "MG-A62" -> 35.0
                else -> 120.0
            }
            if (!mainPinOnly && machine.allowSingleSidePlate && abs(step - 2.5) < 0.05) {
                var w = 1.25
                while (w <= SINGLE_SIDE_PLATE_MAX_PER_SIDE_KG + 1e-6) {
                    val clean = round(w * 100.0) / 100.0
                    val isHalf = isSingleSideHalfStep(machine, clean)
                    val symBase = floor((clean + 1e-4) / 2.5) * 2.5
                    out += LadderEntry(
                        kg = clean,
                        pin = symBase,
                        addons = if (isHalf) 1 else 0,
                        addonKg = if (isHalf) 1.25 else 0.0,
                    )
                    w += 1.25
                }
                var sym = 7.5
                while (sym <= maxPerSide + 1e-6) {
                    val clean = round(sym * 100.0) / 100.0
                    out += LadderEntry(clean, clean, 0, 0.0)
                    sym += step
                }
            } else {
                var w = step
                while (w <= maxPerSide + 1e-6) {
                    val clean = round(w * 100.0) / 100.0
                    out += LadderEntry(clean, clean, 0, 0.0)
                    w += step
                }
            }
            return out
        }

        val mode = machine.stackMode
        val pins = MATRIX_STACK_PINS[mode] ?: MATRIX_STACK_PINS.getValue("ultra_108")
        val dialOffsets = if (mainPinOnly) {
            listOf(0.0)
        } else {
            when (mode) {
                "ultra_180", "ultra_189", "ultra_leg_press" -> listOf(0.0, 2.3, 4.5, 6.8)
                "ultra_63", "ultra_90", "ultra_108", "ultra_120", "ultra_135", "ultra_standard" -> listOf(0.0, 1.1, 2.3, 3.4)
                "magnum_heavy" -> listOf(0.0, 2.3, 4.6)
                "magnum_triceps" -> listOf(0.0, 2.3)
                "crossover_2to1", "versa_ft_2to1" -> listOf(0.0, 1.1)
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
        mainPinOnly: Boolean = false,
    ): Double {
        val ladder = getMachineLoadLadder(machine, mainPinOnly = mainPinOnly, allowZero = allowZero)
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
        val rounded2 = round(value * 100.0) / 100.0
        return when {
            abs(rounded2 - rounded2.roundToInt()) < 0.02 -> rounded2.roundToInt().toString()
            abs(rounded2 * 10.0 - (rounded2 * 10.0).roundToInt()) < 0.02 -> String.format(Locale.US, "%.1f", rounded2)
            else -> String.format(Locale.US, "%.2f", rounded2)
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

    fun loadUnitSuffix(machine: GymMachine?): String = when (machine?.loadType) {
        "plate_per_side" -> "/side"
        "dumbbell" -> "/hand"
        else -> ""
    }

    fun formatSetLoadDisplay(machine: GymMachine?, weightKg: Double, unit: String = "kg"): String {
        if (machine?.loadType == "bodyweight") return "Bodyweight"
        if (machine?.loadType == "plate_held") {
            return if (weightKg <= 0.01) "Bodyweight" else "+${formatLoadWithUnit(weightKg, unit)}"
        }
        if (isSingleSideHalfStep(machine, weightKg)) {
            val baseSide = floor((weightKg + 1e-4) / 2.5) * 2.5
            return if (baseSide <= 0.01) {
                "${formatLoadWithUnit(2.5, unit)} (1 side)"
            } else if (unit == "lb") {
                "${formatLoadWithUnit(baseSide, unit)}/side + 1×${formatLoadWithUnit(2.5, unit)}"
            } else {
                "${formatKgNumber(baseSide)}/side + 1×2.5"
            }
        }
        return "${formatLoadWithUnit(weightKg, unit)}${loadUnitSuffix(machine)}"
    }

    fun describeMachineSetupLoad(machine: GymMachine, displayedKg: Double, unit: String = "kg"): String {
        if (machine.loadType == "bodyweight") return "Bodyweight · ${machine.gymLabel}"
        if (machine.loadType == "cardio") return "Matrix Console"
        if (machine.loadType == "dumbbell") {
            val entry = findNearestLadderEntry(machine, displayedKg)
            val w = entry?.kg ?: displayedKg
            return "Dumbbells: ${formatLoadWithUnit(w, unit)} per hand"
        }
        if (machine.loadType == "plate_held") {
            if (displayedKg <= 0.01) {
                return "Bodyweight (no plate · tap + to hold a plate)"
            }
            val isSinglePlate = SINGLE_HELD_PLATES_KG.any { abs(it - displayedKg) < 0.05 }
            return if (isSinglePlate) {
                "Hold single ${formatLoadWithUnit(displayedKg, unit)} plate at chest"
            } else {
                val plates = greedyPlateBreakdown(displayedKg)
                "Hold at chest: $plates"
            }
        }
        if (machine.loadType == "plate_per_side") {
            val total = totalMechanicalKg(machine, displayedKg)
            if (displayedKg <= 0.01) {
                return "Empty bar/sled (${formatLoadWithUnit(total, unit)} total)"
            }
            if (isSingleSideHalfStep(machine, displayedKg)) {
                val baseSide = floor((displayedKg + 1e-4) / 2.5) * 2.5
                return if (baseSide <= 0.01) {
                    "One side only: 2.5 kg · (${formatLoadWithUnit(total, unit)} total)"
                } else {
                    val plates = greedyPlateBreakdown(baseSide)
                    "Each side: $plates + one extra 2.5 kg · (${formatLoadWithUnit(total, unit)} total)"
                }
            }
            val plates = greedyPlateBreakdown(displayedKg)
            return "Each side: $plates · (${formatLoadWithUnit(total, unit)} total)"
        }
        val entry = findNearestLadderEntry(machine, displayedKg) ?: return formatLoadWithUnit(displayedKg, unit)
        val isUltraHeadPlate = machine.stackMode.startsWith("ultra_") && abs(entry.pin - 4.5) < 0.05
        val lbSuffix = if (unit == "lb") " (${formatLoadWithUnit(entry.kg, unit)})" else ""
        return when {
            isUltraHeadPlate && entry.addonKg <= 0.01 ->
                "Top plate only (no pin · 4.5 kg)$lbSuffix"
            isUltraHeadPlate ->
                "Top plate (4.5 kg) · top dial ${formatKgNumber(entry.addonKg)} kg (${formatLoadWithUnit(entry.kg, unit)})"
            entry.addonKg <= 0.01 -> "Pin at ${formatKgNumber(entry.pin)} kg$lbSuffix"
            machine.stackMode == "magnum_heavy" || machine.stackMode == "magnum_triceps" ->
                "Pin at ${formatKgNumber(entry.pin)} + ${entry.addons}×2.3 kg rubber (${formatLoadWithUnit(entry.kg, unit)})"
            machine.stackMode == "crossover_2to1" || machine.stackMode == "versa_ft_2to1" ->
                "Pin at ${formatKgNumber(entry.pin)} + 1.1 kg add-on (${formatLoadWithUnit(entry.kg, unit)})"
            else ->
                "Pin at ${formatKgNumber(entry.pin)} · top dial ${formatKgNumber(entry.addonKg)} kg (${formatLoadWithUnit(entry.kg, unit)})"
        }
    }

    private fun greedyPlateBreakdown(perSideKg: Double): String {
        val plates = plateListForPerSide(perSideKg)
        return if (plates.isEmpty()) "${formatKgNumber(perSideKg)} kg" else "${plates.joinToString(" + ") { formatKgNumber(it) }} kg"
    }

    /** Decomposes [perSideKg] into Manegg Motion Olympic plates (20, 15, 10, 5, 2.5 kg), heaviest inner plate first. */
    fun plateListForPerSide(perSideKg: Double): List<Double> {
        val available = listOf(20.0, 15.0, 10.0, 5.0, 2.5)
        var rem = round(max(0.0, perSideKg) * 100.0) / 100.0
        val out = mutableListOf<Double>()
        for (p in available) {
            while (rem >= p - 0.05) {
                out += p
                rem = round((rem - p) * 100.0) / 100.0
            }
        }
        return out
    }

    private fun sidePlatePair(perSideKg: Double): Pair<List<Double>, List<Double>> {
        val baseSide = floor((max(0.0, perSideKg) + 1e-4) / 2.5) * 2.5
        val hasSingleExtra = abs(perSideKg - baseSide - 1.25) < 0.05
        val basePlates = plateListForPerSide(baseSide)
        return if (hasSingleExtra) basePlates to (basePlates + 2.5) else basePlates to basePlates
    }

    private fun singleSideTransitionCost(from: List<Double>, to: List<Double>): Double {
        var shared = 0
        while (shared < from.size && shared < to.size && abs(from[shared] - to[shared]) < 0.05) {
            shared++
        }
        val removals = from.size - shared
        val additions = to.size - shared
        return removals * 2.2 + additions * 1.0
    }

    /**
     * Effort score to transition a bar/sled from [fromPerSideKg] to [toPerSideKg] (averaged per side).
     * Inner plates shared as a prefix stay on the bar (cost 0); removing a plate costs 2.2, adding costs 1.0.
     * Supports asymmetric single-side 2.5 kg increments on guided rails.
     */
    fun plateChangeEffort(fromPerSideKg: Double, toPerSideKg: Double): Double {
        val (fromL, fromR) = sidePlatePair(fromPerSideKg)
        val (toL, toR) = sidePlatePair(toPerSideKg)
        return (singleSideTransitionCost(fromL, toL) + singleSideTransitionCost(fromR, toR)) / 2.0
    }

    /**
     * Selects a plate-loaded warm-up load (per side) that balances warm-up intensity against plate-swapping effort:
     * - Strongly prefers 0 kg/side (empty bar/sled) or inner-plate prefixes of [workingPerSideKg] so zero plates
     *   have to be stripped before working sets (e.g. Smith Incline @ 7.5 kg/side warms up at 0 kg/side, not 2.5).
     * - In [partnerMode], weights plate-change convenience twice as heavily to avoid bar-stripping between partners.
     */
    fun choosePlateFriendlyWarmupKg(
        machine: GymMachine,
        workingPerSideKg: Double,
        targetFraction: Double,
        partnerMode: Boolean = false,
        minPerSideKg: Double = 0.0,
        maxPerSideKg: Double = workingPerSideKg - 2.5,
    ): Double {
        val totalWorkMech = totalMechanicalKg(machine, workingPerSideKg)
        val rawFallback = snapMachineLoadKg(
            machine = machine,
            rawKg = displayedFromTotalKg(machine, totalWorkMech * targetFraction),
            mainPinOnly = true,
        )
        if (machine.loadType != "plate_per_side" || workingPerSideKg <= 0.01) return rawFallback

        val allowZero = canUseZeroPlates(machine)
        val ladder = getMachineLoadLadder(machine, mainPinOnly = true, allowZero = allowZero)
            .map { it.kg }
            .filter { it >= minPerSideKg - 1e-4 && it <= max(minPerSideKg, maxPerSideKg) + 1e-4 }
        if (ladder.isEmpty()) return rawFallback

        val baseDirectEffort = plateChangeEffort(0.0, workingPerSideKg)
        val effortWeight = if (partnerMode) 0.18 else 0.09
        val minFrac = when {
            partnerMode -> 0.20
            targetFraction <= 0.60 -> 0.25
            else -> 0.50
        }
        val maxFrac = if (targetFraction <= 0.60) 0.72 else 0.88

        val eligible = ladder.filter { cand ->
            val frac = totalMechanicalKg(machine, cand) / max(1.0, totalWorkMech)
            frac in minFrac..maxFrac || (cand <= 0.01 && allowZero && frac >= 0.20)
        }.ifEmpty { ladder }

        return eligible.minByOrNull { cand ->
            val frac = totalMechanicalKg(machine, cand) / max(1.0, totalWorkMech)
            val pctErr = abs(frac - targetFraction)
            val extraEffort = max(
                0.0,
                plateChangeEffort(0.0, cand) + plateChangeEffort(cand, workingPerSideKg) - baseDirectEffort,
            )
            // Small penalty for tiny 2.5 kg warm-up plates when an empty bar is viable
            val fussyMicroPenalty = if (cand in 0.1..2.6 && allowZero) 0.08 else 0.0
            pctErr + effortWeight * extraEffort + fussyMicroPenalty
        } ?: rawFallback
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
                rec.copy(tareKg = m.tareKg, lastWorkingKg = snappedWork, lastWeight = snappedLast)
            }
        }

        val nextSession = state.activeSession?.let { sess ->
            val nextSteps = sess.steps.map { st ->
                if (st.type == "cardio" && !st.done && st.cardioMode == "vo2_4x3" && st.durationSec == 900 && !st.id.startsWith("step_ext_")) {
                    return@map st.copy(
                        durationSec = 1080,
                        targetHrZone = "Z4–Z5",
                        cue = "4 × 3 min @ Z4–Z5 (85–93% HRR) with 2 min easy Z1–Z2 recovery between intervals",
                    )
                }
                if (st.type == "lift" && !st.done && st.stationId == "m_rev_hyper") {
                    val realBackExt = FloorCatalog.getMachineById("m_back_ext_45")
                    if (realBackExt != null) {
                        return@map st.copy(
                            stationId = realBackExt.id,
                            stationName = realBackExt.name,
                            gymLabel = realBackExt.gymLabel,
                            zoneCode = realBackExt.zoneCode,
                            setup = realBackExt.setup,
                            cue = realBackExt.cue,
                            sets = st.sets.map { s -> if (s.done) s else s.copy(weightKg = 0.0) },
                        )
                    }
                }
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
            val baseTotal = if (m.loadType == "plate_held") {
                totalMechanicalKg(m, m.baselineWorkKg)
            } else {
                totalMechanicalKg(m, m.baselineWorkKg.takeIf { it > 0.0 } ?: 25.0)
            }
            val targetTotal = baseTotal * mult
            val allowZero = canUseZeroPlates(m)
            val rawDisplayed = when (m.loadType) {
                "plate_per_side" -> max(0.0, (targetTotal - m.tareKg) / 2.0)
                "plate_held" -> if (m.baselineWorkKg <= 0.01) 0.0 else max(0.0, targetTotal - m.tareKg)
                else -> max(4.5, targetTotal)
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

        // Climbing load is tracked for HangboardEngine (collagen window & max-hang gating),
        // and does not penalize gym strength-training readiness.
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

    // =========================================================================
    // VO2max 4x3m Interval Timeline & Real-Time Running Speed / Pace Coach
    // =========================================================================

    data class CardioSegment(
        val index: Int,
        val kind: String, // "work" | "recovery" | "steady" | "warmup"
        val round: Int,
        val totalRounds: Int,
        val label: String,
        val shortLabel: String,
        val startSec: Int,
        val endSec: Int,
        val durationSec: Int,
        val targetMinBpm: Int,
        val targetMaxBpm: Int,
    )

    data class CardioTimelineSnapshot(
        val segments: List<CardioSegment>,
        val currentSegment: CardioSegment,
        val nextSegment: CardioSegment?,
        val elapsedTotalSec: Int,
        val remainingTotalSec: Int,
        val elapsedInSegmentSec: Int,
        val remainingInSegmentSec: Int,
        val isPreWorkRampWindow: Boolean,
        val workTargetMinBpm: Int,
        val workTargetMaxBpm: Int,
    )

    data class CardioPaceGuidance(
        val status: String, // "in_zone" | "ramping" | "speed_up" | "speed_up_small" | "slow_down" | "recovery" | "ramp_belt_now" | "no_hr"
        val headline: String,
        val subtext: String,
        val prescribedSpeedLabel: String,
        val baseWorkKmh: Double,
        val recoveryKmh: Double,
        val targetMinBpm: Int,
        val targetMaxBpm: Int,
        val vo2SecondsBanked: Int,
    )

    fun defaultVo2TreadmillKmh(athlete: AthleteProfile): Double {
        if (athlete.vo2TreadmillKmh >= 5.0) {
            return (round(athlete.vo2TreadmillKmh * 2.0) / 2.0).coerceIn(6.0, 22.0)
        }
        val rhr = athlete.baselineRhr.coerceIn(40, 95)
        val mhr = max(rhr + 45, athlete.maxHr)
        val estVo2Max = athlete.vo2Max?.takeIf { it in 25.0..85.0 }
            ?: (15.3 * mhr.toDouble() / rhr.toDouble()).coerceIn(34.0, 62.0)
        val expAdj = when (athlete.experience) {
            "beginner" -> 0.88
            "experienced" -> 1.04
            else -> 0.96
        }
        // ACSM running equation @ 88% VO2max on 1.5% treadmill incline: VO2 = 0.2135 * v(m/min) + 3.5
        val targetVo2 = estVo2Max * 0.88 * expAdj
        val metersPerMin = max(110.0, (targetVo2 - 3.5) / 0.2135)
        val rawKmh = metersPerMin * 0.06
        return (round(rawKmh * 2.0) / 2.0).coerceIn(8.5, 17.5)
    }

    fun defaultZone2TreadmillKmh(athlete: AthleteProfile): Double {
        if (athlete.zone2TreadmillKmh >= 4.0) {
            return (round(athlete.zone2TreadmillKmh * 2.0) / 2.0).coerceIn(4.5, 16.0)
        }
        val vo2Kmh = defaultVo2TreadmillKmh(athlete)
        return (round((vo2Kmh * 0.72) * 2.0) / 2.0).coerceIn(6.5, 12.0)
    }

    fun formatPaceMinPerKm(kmh: Double): String {
        if (kmh <= 1.0) return "—"
        val totalSecPerKm = (3600.0 / kmh).roundToInt()
        val mins = totalSecPerKm / 60
        val secs = totalSecPerKm % 60
        return String.format(Locale.US, "%d:%02d/km", mins, secs)
    }

    fun buildCardioTimeline(
        cardioMode: String,
        totalDurationSec: Int,
        elapsedSec: Int,
        restingHr: Int,
        maxHr: Int,
    ): CardioTimelineSnapshot {
        val total = max(60, totalDurationSec)
        val clampedElapsed = elapsedSec.coerceIn(0, total)
        val rhr = restingHr.coerceIn(38, 105)
        val mhr = max(rhr + 45, maxHr)
        val hrr = (mhr - rhr).toDouble()

        val vo2Min = (rhr + 0.85 * hrr).roundToInt()
        val vo2Max = (rhr + 0.93 * hrr).roundToInt()
        val recMin = (rhr + 0.50 * hrr).roundToInt()
        val recMax = (rhr + 0.66 * hrr).roundToInt()
        val z2Min = (rhr + 0.60 * hrr).roundToInt()
        val z2Max = (rhr + 0.70 * hrr).roundToInt()

        val segments = mutableListOf<CardioSegment>()
        if (cardioMode == "vo2_4x3") {
            // 4 rounds for >= 14 min (standard 18:00 = 4 × 3:00 HARD + 3 × 2:00 RECOVERY);
            // 3 rounds for shorter/compressed VO2 blocks (< 14 min, e.g. 12:00 = 3 × 3:00 + 2 × 1:30)
            val rounds = if (total < 840) 3 else 4
            val workWeight = 180.0
            val recWeight = if (rounds == 3) 90.0 else 120.0
            val weights = mutableListOf<Pair<String, Double>>()
            for (r in 1..rounds) {
                weights += "work" to workWeight
                if (r < rounds) weights += "recovery" to recWeight
            }
            val weightSum = weights.sumOf { it.second }
            var cursor = 0
            var workRound = 0
            var recRound = 0
            weights.forEachIndexed { idx, (kind, w) ->
                val dur = if (idx == weights.lastIndex) {
                    max(15, total - cursor)
                } else {
                    max(15, (total * (w / weightSum)).roundToInt())
                }
                val start = cursor
                val end = (cursor + dur).coerceAtMost(total)
                cursor = end
                if (kind == "work") {
                    workRound += 1
                    val suffix = if (workRound == rounds) "FINAL PUSH" else "VO₂ HARD"
                    segments += CardioSegment(
                        index = idx,
                        kind = "work",
                        round = workRound,
                        totalRounds = rounds,
                        label = "INTERVAL $workRound/$rounds · $suffix",
                        shortLabel = "I$workRound",
                        startSec = start,
                        endSec = end,
                        durationSec = max(1, end - start),
                        targetMinBpm = vo2Min,
                        targetMaxBpm = vo2Max,
                    )
                } else {
                    recRound += 1
                    segments += CardioSegment(
                        index = idx,
                        kind = "recovery",
                        round = recRound,
                        totalRounds = rounds - 1,
                        label = "RECOVERY $recRound/${rounds - 1} · EASY WALK / JOG",
                        shortLabel = "R$recRound",
                        startSec = start,
                        endSec = end,
                        durationSec = max(1, end - start),
                        targetMinBpm = recMin,
                        targetMaxBpm = recMax,
                    )
                }
            }
        } else if (cardioMode == "warmup") {
            segments += CardioSegment(
                index = 0,
                kind = "warmup",
                round = 1,
                totalRounds = 1,
                label = "WARM-UP · PROGRESSIVE PULSE RAISE",
                shortLabel = "WU",
                startSec = 0,
                endSec = total,
                durationSec = total,
                targetMinBpm = recMin,
                targetMaxBpm = z2Max,
            )
        } else {
            segments += CardioSegment(
                index = 0,
                kind = "steady",
                round = 1,
                totalRounds = 1,
                label = "ZONE 2 · AEROBIC BASE",
                shortLabel = "Z2",
                startSec = 0,
                endSec = total,
                durationSec = total,
                targetMinBpm = z2Min,
                targetMaxBpm = z2Max,
            )
        }

        val currentIdx = segments.indexOfFirst { clampedElapsed < it.endSec }
            .takeIf { it >= 0 } ?: segments.lastIndex
        val cur = segments[currentIdx]
        val next = segments.getOrNull(currentIdx + 1)
        val inSegElapsed = (clampedElapsed - cur.startSec).coerceIn(0, cur.durationSec)
        val inSegRem = (cur.endSec - clampedElapsed).coerceAtLeast(0)
        val isPreWorkRamp = cur.kind == "recovery" && next?.kind == "work" && inSegRem in 1..15

        val primaryMin = if (cardioMode == "vo2_4x3") vo2Min else cur.targetMinBpm
        val primaryMax = if (cardioMode == "vo2_4x3") vo2Max else cur.targetMaxBpm

        return CardioTimelineSnapshot(
            segments = segments,
            currentSegment = cur,
            nextSegment = next,
            elapsedTotalSec = clampedElapsed,
            remainingTotalSec = (total - clampedElapsed).coerceAtLeast(0),
            elapsedInSegmentSec = inSegElapsed,
            remainingInSegmentSec = inSegRem,
            isPreWorkRampWindow = isPreWorkRamp,
            workTargetMinBpm = primaryMin,
            workTargetMaxBpm = primaryMax,
        )
    }

    fun computeTimeInTargetSeconds(
        trace: List<com.tsuro.weights.model.CardioHrPoint>,
        minBpm: Int,
        maxBpm: Int? = null,
    ): Int {
        if (trace.isEmpty()) return 0
        var total = 0
        for (i in trace.indices) {
            val pt = trace[i]
            val matches = pt.bpm >= minBpm && (maxBpm == null || pt.bpm <= maxBpm)
            if (matches) {
                val dt = if (i == 0) 1 else (pt.sec - trace[i - 1].sec).coerceIn(1, 5)
                total += dt
            }
        }
        return total
    }

    fun evaluateCardioPaceGuidance(
        step: com.tsuro.weights.model.WorkoutStep,
        athlete: AthleteProfile,
        timeline: CardioTimelineSnapshot,
        liveBpm: Int?,
        timerRunning: Boolean,
    ): CardioPaceGuidance {
        val seg = timeline.currentSegment
        val isTreadmill = step.stationId == "c_treadmill"
        val isVo2 = step.cardioMode == "vo2_4x3"
        val workKmh = if (isVo2) defaultVo2TreadmillKmh(athlete) else defaultZone2TreadmillKmh(athlete)
        val recKmh = (round((workKmh * 0.50) * 2.0) / 2.0).coerceIn(4.5, 8.0)

        val workPrescription = when (step.stationId) {
            "c_treadmill" -> {
                val incl = if (isVo2) "1.5% incl" else "1.0% incl"
                "${formatKgNumber(workKmh)} km/h (${formatPaceMinPerKm(workKmh)} · $incl)"
            }
            "c_climbmill" -> if (isVo2) "Level 11–14 (85–105 SPM)" else "Level 6–8 (60–75 SPM)"
            "c_rower" -> if (isVo2) "1:52–2:02 /500m (28–30 spm)" else "2:15–2:25 /500m (20–22 spm)"
            else -> if (isVo2) "Level 13–16 (85–95 RPM)" else "Level 7–9 (75–85 RPM)"
        }
        val recPrescription = when (step.stationId) {
            "c_treadmill" -> "${formatKgNumber(recKmh)} km/h (${formatPaceMinPerKm(recKmh)} easy walk/jog)"
            "c_climbmill" -> "Level 4–5 slow step"
            "c_rower" -> "2:30+ /500m light paddle"
            else -> "Level 4–6 easy spin"
        }

        val vo2Banked = computeTimeInTargetSeconds(
            trace = step.cardioHrTrace,
            minBpm = timeline.workTargetMinBpm,
            maxBpm = if (isVo2) null else timeline.workTargetMaxBpm,
        )

        // 1. Pre-Interval 15s Belt Ramp Alert (during end of Recovery before next 3m VO2 interval)
        if (timerRunning && timeline.isPreWorkRampWindow) {
            val nextRound = timeline.nextSegment?.round ?: (seg.round + 1)
            val action = if (isTreadmill) {
                "⚡ RAMP BELT TO ${formatKgNumber(workKmh)} km/h NOW (${timeline.remainingInSegmentSec}s)"
            } else {
                "⚡ RAMP TO $workPrescription IN ${timeline.remainingInSegmentSec}s"
            }
            return CardioPaceGuidance(
                status = "ramp_belt_now",
                headline = action,
                subtext = "Bring speed up early so you hit Interval $nextRound/${timeline.nextSegment?.totalRounds ?: 4} at full pace!",
                prescribedSpeedLabel = workPrescription,
                baseWorkKmh = workKmh,
                recoveryKmh = recKmh,
                targetMinBpm = timeline.workTargetMinBpm,
                targetMaxBpm = timeline.workTargetMaxBpm,
                vo2SecondsBanked = vo2Banked,
            )
        }

        // 2. Active Recovery Valley between VO2 intervals
        if (seg.kind == "recovery") {
            val hrNote = if (liveBpm != null && liveBpm > 0) {
                if (timeline.elapsedInSegmentSec >= 55 && liveBpm > seg.targetMaxBpm + 12) {
                    val slowWalk = if (isTreadmill) "Walk at 4.5–5.0 km/h" else "Drop resistance lower"
                    "$slowWalk · HR still $liveBpm bpm (aim <${seg.targetMaxBpm} bpm before next push)"
                } else {
                    "Recovering at $liveBpm bpm → aim <${seg.targetMaxBpm} bpm · deep belly breaths"
                }
            } else {
                "2 min active recovery · slow nasal/belly breaths before next 3m push"
            }
            return CardioPaceGuidance(
                status = "recovery",
                headline = if (isTreadmill) "💨 EASY WALK / JOG · ${formatKgNumber(recKmh)} km/h" else "💨 ACTIVE RECOVERY · $recPrescription",
                subtext = hrNote,
                prescribedSpeedLabel = recPrescription,
                baseWorkKmh = workKmh,
                recoveryKmh = recKmh,
                targetMinBpm = seg.targetMinBpm,
                targetMaxBpm = seg.targetMaxBpm,
                vo2SecondsBanked = vo2Banked,
            )
        }

        // 3. No live BLE Heart Rate yet -> clear RPE + concrete speed target
        if (liveBpm == null || liveBpm <= 0) {
            val headline = if (isVo2) {
                "RUN @ $workPrescription"
            } else {
                "CRUISE @ $workPrescription"
            }
            val sub = if (isVo2) {
                "Target ${seg.targetMinBpm}–${seg.targetMaxBpm} bpm (RPE 8.5/10 · fast 2-2 rhythm, max 2–3 words) · Tap ♥ above for live HR coaching"
            } else {
                "Target ${seg.targetMinBpm}–${seg.targetMaxBpm} bpm (full-sentence nasal-breathing pace) · Tap ♥ above for live HR graph"
            }
            return CardioPaceGuidance(
                status = "no_hr",
                headline = headline,
                subtext = sub,
                prescribedSpeedLabel = workPrescription,
                baseWorkKmh = workKmh,
                recoveryKmh = recKmh,
                targetMinBpm = seg.targetMinBpm,
                targetMaxBpm = seg.targetMaxBpm,
                vo2SecondsBanked = vo2Banked,
            )
        }

        // 4. Live Heart-Rate-Guided Speed Feedback (with 20s HR slope & 55–60s cardiac-lag protection for VO2, Zone 2 & warm-up!)
        val recentRef = step.cardioHrTrace.lastOrNull { it.sec <= timeline.elapsedTotalSec - 18 }
        val hrDelta20s = if (recentRef != null) liveBpm - recentRef.bpm else 0
        val redlineBpm = seg.targetMaxBpm + if (isVo2) 4 else 5
        val rampGuardSec = if (isVo2) 55 else 60

        if (timerRunning && timeline.elapsedInSegmentSec < rampGuardSec) {
            return when {
                liveBpm > redlineBpm -> CardioPaceGuidance(
                    status = "slow_down",
                    headline = if (isTreadmill) "↓ SLOW DOWN −0.5 to −1.0 km/h" else "↓ EASE PACE SLIGHTLY",
                    subtext = if (isVo2) {
                        "Already $liveBpm bpm (<1m in) — trim speed so you don't blow up before 3:00!"
                    } else {
                        "Already $liveBpm bpm (<1m in) — ease pace to stay aerobic in ${seg.targetMinBpm}–${seg.targetMaxBpm} bpm"
                    },
                    prescribedSpeedLabel = workPrescription,
                    baseWorkKmh = workKmh,
                    recoveryKmh = recKmh,
                    targetMinBpm = seg.targetMinBpm,
                    targetMaxBpm = seg.targetMaxBpm,
                    vo2SecondsBanked = vo2Banked,
                )
                liveBpm >= seg.targetMinBpm -> CardioPaceGuidance(
                    status = "in_zone",
                    headline = if (isTreadmill) {
                        if (isVo2) "✓ IN VO₂ ZONE · HOLD ${formatKgNumber(workKmh)} km/h"
                        else "✓ IN TARGET ZONE · HOLD ${formatKgNumber(workKmh)} km/h"
                    } else {
                        if (isVo2) "✓ IN VO₂ ZONE · HOLD PACE" else "✓ IN TARGET ZONE · HOLD PACE"
                    },
                    subtext = "Locked at $liveBpm bpm (${seg.targetMinBpm}–${seg.targetMaxBpm} bpm) — hold smooth rhythm!",
                    prescribedSpeedLabel = workPrescription,
                    baseWorkKmh = workKmh,
                    recoveryKmh = recKmh,
                    targetMinBpm = seg.targetMinBpm,
                    targetMaxBpm = seg.targetMaxBpm,
                    vo2SecondsBanked = vo2Banked,
                )
                else -> {
                    val slopeTag = if (hrDelta20s >= 3) " · climbing +$hrDelta20s bpm" else ""
                    CardioPaceGuidance(
                        status = "ramping",
                        headline = if (isTreadmill) "⏳ HOLD ${formatKgNumber(workKmh)} km/h · HR CATCHING UP" else "⏳ HOLD PACE · HR RAMPING",
                        subtext = "Normal ~${rampGuardSec}s cardiac lag ($liveBpm → ${seg.targetMinBpm}–${seg.targetMaxBpm} bpm$slopeTag) — let HR climb steadily!",
                        prescribedSpeedLabel = workPrescription,
                        baseWorkKmh = workKmh,
                        recoveryKmh = recKmh,
                        targetMinBpm = seg.targetMinBpm,
                        targetMaxBpm = seg.targetMaxBpm,
                        vo2SecondsBanked = vo2Banked,
                    )
                }
            }
        }

        // Steady-state evaluation (>= 55s into VO2 interval, or Zone 2 / Warm-up)
        return when {
            liveBpm > redlineBpm -> {
                val targetDown = formatKgNumber(max(5.0, workKmh - 0.8))
                CardioPaceGuidance(
                    status = "slow_down",
                    headline = if (isTreadmill) "↓ SLOW DOWN −0.5 to −1.0 km/h (→ ~$targetDown)" else "↓ EASE RESISTANCE / PACE",
                    subtext = "HR $liveBpm bpm exceeds ${seg.targetMaxBpm} bpm ceiling — back off slightly to stay aerobic",
                    prescribedSpeedLabel = workPrescription,
                    baseWorkKmh = workKmh,
                    recoveryKmh = recKmh,
                    targetMinBpm = seg.targetMinBpm,
                    targetMaxBpm = seg.targetMaxBpm,
                    vo2SecondsBanked = vo2Banked,
                )
            }
            liveBpm > seg.targetMaxBpm -> {
                val targetDown = formatKgNumber(max(5.0, workKmh - 0.5))
                CardioPaceGuidance(
                    status = "slow_down",
                    headline = if (isTreadmill) "↓ TRIM −0.5 km/h (→ $targetDown km/h)" else "↓ TRIM PACE SLIGHTLY",
                    subtext = "HR $liveBpm bpm slightly above ${seg.targetMinBpm}–${seg.targetMaxBpm} bpm target band",
                    prescribedSpeedLabel = workPrescription,
                    baseWorkKmh = workKmh,
                    recoveryKmh = recKmh,
                    targetMinBpm = seg.targetMinBpm,
                    targetMaxBpm = seg.targetMaxBpm,
                    vo2SecondsBanked = vo2Banked,
                )
            }
            liveBpm >= seg.targetMinBpm -> CardioPaceGuidance(
                status = "in_zone",
                headline = if (isTreadmill) "✓ PERFECT PACE · HOLD ${formatKgNumber(workKmh)} km/h" else "✓ IN TARGET ZONE · HOLD PACE",
                subtext = "Sweet spot $liveBpm bpm inside ${seg.targetMinBpm}–${seg.targetMaxBpm} bpm — banking peak adaptation!",
                prescribedSpeedLabel = workPrescription,
                baseWorkKmh = workKmh,
                recoveryKmh = recKmh,
                targetMinBpm = seg.targetMinBpm,
                targetMaxBpm = seg.targetMaxBpm,
                vo2SecondsBanked = vo2Banked,
            )
            liveBpm >= seg.targetMinBpm - 5 && hrDelta20s >= 3 -> CardioPaceGuidance(
                status = "ramping",
                headline = if (isTreadmill) "↗ ALMOST IN ZONE · HOLD ${formatKgNumber(workKmh)} km/h" else "↗ RISING INTO ZONE · HOLD",
                subtext = "$liveBpm bpm (+${hrDelta20s} bpm) entering ${seg.targetMinBpm}–${seg.targetMaxBpm} bpm target band",
                prescribedSpeedLabel = workPrescription,
                baseWorkKmh = workKmh,
                recoveryKmh = recKmh,
                targetMinBpm = seg.targetMinBpm,
                targetMaxBpm = seg.targetMaxBpm,
                vo2SecondsBanked = vo2Banked,
            )
            liveBpm >= seg.targetMinBpm - 6 -> {
                val nextUp = formatKgNumber(workKmh + 0.5)
                CardioPaceGuidance(
                    status = "speed_up_small",
                    headline = if (isTreadmill) "↑ SPEED UP +0.5 km/h (→ $nextUp km/h)" else "↑ NUDGE PACE UP SLIGHTLY",
                    subtext = "HR plateaued at $liveBpm bpm — add +0.5 km/h to reach ${seg.targetMinBpm}–${seg.targetMaxBpm} bpm",
                    prescribedSpeedLabel = workPrescription,
                    baseWorkKmh = workKmh,
                    recoveryKmh = recKmh,
                    targetMinBpm = seg.targetMinBpm,
                    targetMaxBpm = seg.targetMaxBpm,
                    vo2SecondsBanked = vo2Banked,
                )
            }
            else -> {
                val nextUp = formatKgNumber(workKmh + 1.0)
                CardioPaceGuidance(
                    status = "speed_up",
                    headline = if (isTreadmill) "↑ SPEED UP +1.0 km/h (→ $nextUp km/h)" else "↑ INCREASE SPEED / LEVEL",
                    subtext = "HR $liveBpm bpm is ${seg.targetMinBpm - liveBpm} bpm below ${seg.targetMinBpm}–${seg.targetMaxBpm} bpm target",
                    prescribedSpeedLabel = workPrescription,
                    baseWorkKmh = workKmh,
                    recoveryKmh = recKmh,
                    targetMinBpm = seg.targetMinBpm,
                    targetMaxBpm = seg.targetMaxBpm,
                    vo2SecondsBanked = vo2Banked,
                )
            }
        }
    }
}
