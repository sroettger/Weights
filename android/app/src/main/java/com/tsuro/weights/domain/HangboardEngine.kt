package com.tsuro.weights.domain

import com.tsuro.weights.model.AthleteProfile
import com.tsuro.weights.model.FingerTrainingState
import com.tsuro.weights.model.HangboardLog
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.model.WorkoutHighlight
import com.tsuro.weights.model.WorkoutHistoryEntry
import java.util.Calendar
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt

data class HangboardProtocolSpec(
    val id: String,
    val shortLabel: String,
    val name: String,
    val badge: String,
    val summary: String,
    val scienceNote: String,
    val isMax: Boolean,
    val estMin: Double,
)

data class CollagenStatus(
    val ready: Boolean,
    val hoursSince: Double?,
    val hoursRemaining: Double,
    val doneToday: Boolean,
)

data class FingerRecommendation(
    val protocolId: String,
    val reason: String,
    val collagen: CollagenStatus,
    val isDeload: Boolean,
)

data class HangboardInterval(
    val index: Int,
    val kind: String, // "warmup" | "work" | "test"
    val blockLabel: String,
    val gripType: String = "half_crimp", // "half_crimp" | "front3_drag" | "jug_warmup"
    val gripTitle: String = "4-FINGER HALF CRIMP",
    val fingersSubtitle: String = "Index · Middle · Ring · Pinky · 90° PIP, thumb off",
    val activeFingers: List<Boolean> = listOf(true, true, true, true), // [Index, Middle, Ring, Pinky]
    val holdLabel: String = "BM2000 Big Side Pockets · 20mm Inlays",
    val gripLabel: String,
    val edgeMm: Int,
    val hand: String, // "both" | "left" | "right"
    val hangSec: Int,
    val restSec: Int,
    val targetKg: Double,
    val minKg: Double,
    val maxKg: Double,
    val uncappedTop: Boolean = false,
    val cue: String,
    val done: Boolean = false,
    val peakKg: Double? = null,
    val meanKg: Double? = null,
)

object HangboardEngine {
    val PROTOCOLS: Map<String, HangboardProtocolSpec> = linkedMapOf(
        "submax_daily" to HangboardProtocolSpec(
            id = "submax_daily",
            shortLabel = "Tendon 5.5m",
            name = "Morning Tendon Submax (45%)",
            badge = "Zero warm-up · Daily / 3–5× wk",
            summary = "Feet on floor · 6×10s 4-Finger Half-Crimp + 5×10s Front-3 Drag on BM2000 Side Pockets (20mm inlays) @ 40–45% MVC",
            scienceNote = "Stimulates epitenon collagen synthesis (Baar 2017; Gilmore et al. 2024) with zero CNS or evening climbing fatigue.",
            isMax = false,
            estMin = 5.5,
        ),
        "max_1arm" to HangboardProtocolSpec(
            id = "max_1arm",
            shortLabel = "Max 1-Arm 5.5m",
            name = "1-Arm Recruitment Pulls (88%)",
            badge = "1× / wk · L/R balance",
            summary = "Feet on floor · 2 ramp pairs + 3×5s Left / Right on BM2000 Side Pockets (20mm inlays) @ 88% MVC",
            scienceNote = "Alternating L/R 5s pulls give each forearm 75s+ PCr recovery in 5.5m with zero weight belt.",
            isMax = true,
            estMin = 5.5,
        ),
        "max_2hand" to HangboardProtocolSpec(
            id = "max_2hand",
            shortLabel = "Max 2-Hand 6m",
            name = "2-Hand Express Max Hangs (88%)",
            badge = "1× / wk · High strain",
            summary = "3 quick ramp pulls + 3×7s on BM2000 Side Pockets (20mm inlays) or Lower 14mm Edges @ 88% MVC",
            scienceNote = "Hits ≥85% MVC strain threshold for tendon Young's modulus stiffness & motor-unit recruitment.",
            isMax = true,
            estMin = 6.0,
        ),
        "peak_test" to HangboardProtocolSpec(
            id = "peak_test",
            shortLabel = "Peak Test 2.5m",
            name = "5s Peak Force Calibration",
            badge = "Benchmark · Auto-sets % targets",
            summary = "2 warm-up pulls + 5s Max 2-Hand, 5s Max Left & 5s Max Right on BM2000 Side Pockets (20mm inlays)",
            scienceNote = "Locks in exact 2-hand and unilateral L/R 20mm MVC so 45% Tendon and 88% Max targets match your real strength.",
            isMax = true,
            estMin = 2.5,
        ),
    )

    private fun roundHalf(v: Double): Double = round(v * 2.0) / 2.0

    fun normalizeFingerTraining(ft: FingerTrainingState, bodyweightKg: Double = 70.0): FingerTrainingState {
        val bw = bodyweightKg.coerceIn(40.0, 150.0)
        return ft.copy(
            mvc2Hand20mmKg = roundHalf(ft.mvc2Hand20mmKg.takeIf { it > 10.0 } ?: (bw * 1.12)).coerceIn(20.0, 220.0),
            mvcLeft20mmKg = roundHalf(ft.mvcLeft20mmKg.takeIf { it > 5.0 } ?: (bw * 0.58)).coerceIn(10.0, 130.0),
            mvcRight20mmKg = roundHalf(ft.mvcRight20mmKg.takeIf { it > 5.0 } ?: (bw * 0.58)).coerceIn(10.0, 130.0),
            targetOffsetKg = roundHalf(ft.targetOffsetKg).coerceIn(-25.0, 25.0),
        )
    }

    fun getCollagenWindowStatus(athlete: AthleteProfile, nowMs: Long = System.currentTimeMillis()): CollagenStatus {
        val ft = normalizeFingerTraining(athlete.fingerTraining, athlete.bodyweightKg)
        val lastFingerOnly = max(ft.lastSubmaxAt ?: 0L, ft.lastMaxAt ?: 0L)
        val lastAny = max(lastFingerOnly, athlete.recentClimbingAt ?: 0L)
        if (lastAny <= 0L || nowMs < lastAny) {
            return CollagenStatus(ready = true, hoursSince = null, hoursRemaining = 0.0, doneToday = false)
        }
        val hoursSince = (nowMs - lastAny) / 3_600_000.0
        val calNow = Calendar.getInstance().apply { timeInMillis = nowMs }
        val calLast = Calendar.getInstance().apply { timeInMillis = lastFingerOnly }
        val doneToday = lastFingerOnly > 0L &&
            calNow.get(Calendar.YEAR) == calLast.get(Calendar.YEAR) &&
            calNow.get(Calendar.DAY_OF_YEAR) == calLast.get(Calendar.DAY_OF_YEAR)
        val rem = max(0.0, 6.0 - hoursSince)
        return CollagenStatus(
            ready = hoursSince >= 6.0,
            hoursSince = round(hoursSince * 10.0) / 10.0,
            hoursRemaining = ceil(rem * 10.0) / 10.0,
            doneToday = doneToday,
        )
    }

    fun recommendFingerProtocol(athlete: AthleteProfile, nowMs: Long = System.currentTimeMillis()): FingerRecommendation {
        val ft = normalizeFingerTraining(athlete.fingerTraining, athlete.bodyweightKg)
        val meso = ScienceEngine.getMesocyclePhase(athlete)
        // Align finger-injury protection window (7 days) with PlannerEngine.activePainJoints
        val fingerPain = athlete.jointFlags["fingers"]?.let { nowMs - it < 7 * 86_400_000L } == true
        val climbed18h = athlete.recentClimbingAt?.let { nowMs in it..(it + 18 * 3_600_000L) } == true
        val daysSinceMax = ft.lastMaxAt?.let { (nowMs - it) / 86_400_000.0 } ?: 99.0
        val collagen = getCollagenWindowStatus(athlete, nowMs)

        // Safety gates (finger pain & deload) ALWAYS take priority over a pinned max protocol
        if (fingerPain) {
            return FingerRecommendation("submax_daily", "Finger protection active · gentle 40–45% collagen pulse", collagen, meso.deload)
        }
        if (meso.deload) {
            return FingerRecommendation("submax_daily", "${meso.name} deload · submax tendon nourishment only", collagen, true)
        }
        if (ft.preferredProtocol != "auto" && PROTOCOLS.containsKey(ft.preferredProtocol)) {
            return FingerRecommendation(ft.preferredProtocol, "Pinned protocol preference", collagen, false)
        }
        if (!climbed18h && daysSinceMax >= 5.5) {
            val maxId = if (ft.lastMaxVariant == "max_1arm") "max_2hand" else "max_1arm"
            val reason = if (ft.lastMaxAt == null) {
                "1×/wk neural peak slot open · Max Recruitment"
            } else {
                "${daysSinceMax.toInt()}d since last Max pull · 1×/wk peak stimulus ready"
            }
            return FingerRecommendation(maxId, reason, collagen, false)
        }
        return FingerRecommendation(
            protocolId = "submax_daily",
            reason = if (climbed18h) "Bouldered <18h ago · 5.5m submax tendon pulse" else "5.5m zero-fatigue morning tendon pulse (≥6h before gym)",
            collagen = collagen,
            isDeload = false,
        )
    }

    fun buildHangboardPlan(
        athlete: AthleteProfile,
        requestedProtocolId: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<HangboardProtocolSpec, List<HangboardInterval>> {
        val ft = normalizeFingerTraining(athlete.fingerTraining, athlete.bodyweightKg)
        val rec = recommendFingerProtocol(athlete, nowMs)
        val pid = requestedProtocolId?.takeIf { PROTOCOLS.containsKey(it) } ?: rec.protocolId
        val proto = PROTOCOLS.getValue(pid)
        val meso = ScienceEngine.getMesocyclePhase(athlete)
        val offset = ft.targetOffsetKg
        val list = mutableListOf<HangboardInterval>()

        fun holdLabelFor(edgeMm: Int, hand: String): String = when (edgeMm) {
            35 -> "BM2000 Top Outer Jugs"
            14 -> when (hand) {
                "left" -> "BM2000 Lower Left 14mm Edge"
                "right" -> "BM2000 Lower Right 14mm Edge"
                else -> "BM2000 Lower Outer 14mm Edges"
            }
            else -> when (hand) {
                "left" -> "BM2000 Left Side Pocket · 20mm Inlay"
                "right" -> "BM2000 Right Side Pocket · 20mm Inlay"
                else -> "BM2000 Big Side Pockets · 20mm Inlays"
            }
        }

        fun addStep(
            kind: String,
            blockLabel: String,
            gripType: String,
            edgeMm: Int,
            hand: String,
            hangSec: Int,
            restSec: Int,
            rawTargetKg: Double,
            bandHalfKg: Double? = null,
            uncappedTop: Boolean = false,
            cue: String,
        ) {
            // Do not shift peak_test reference lines, and apply half-scale offset on single-arm pulls
            val appliedOffset = when {
                kind == "test" -> 0.0
                hand == "left" || hand == "right" -> offset * 0.5
                else -> offset
            }
            val tKg = max(6.0, roundHalf(rawTargetKg + appliedOffset))
            val half = bandHalfKg ?: max(2.5, roundHalf(tKg * 0.08))
            val holdLbl = holdLabelFor(edgeMm, hand)
            val (gripTitle, fingersSubtitle, activeFingers) = when (gripType) {
                "front3_drag" -> Triple(
                    "FRONT 3 OPEN DRAG",
                    "Index + Middle + Ring ON · Pinky OFF (straight PIP)",
                    listOf(true, true, true, false),
                )
                "jug_warmup" -> Triple(
                    "TOP JUGS WARM-UP",
                    "All 4 fingers relaxed · scapular pull",
                    listOf(true, true, true, true),
                )
                else -> Triple(
                    "4-FINGER HALF CRIMP",
                    "Index + Middle + Ring + Pinky ON · 90° PIP, thumb off",
                    listOf(true, true, true, true),
                )
            }
            val handPrefix = when (hand) {
                "left" -> "Left · "
                "right" -> "Right · "
                else -> ""
            }
            list += HangboardInterval(
                index = list.size,
                kind = kind,
                blockLabel = blockLabel,
                gripType = gripType,
                gripTitle = gripTitle,
                fingersSubtitle = fingersSubtitle,
                activeFingers = activeFingers,
                holdLabel = holdLbl,
                gripLabel = "$holdLbl · $handPrefix$gripTitle",
                edgeMm = edgeMm,
                hand = hand,
                hangSec = hangSec,
                restSec = restSec,
                targetKg = tKg,
                minKg = max(4.0, roundHalf(tKg - half)),
                maxKg = if (uncappedTop) 999.0 else roundHalf(tKg + half),
                uncappedTop = uncappedTop,
                cue = cue,
            )
        }

        when (pid) {
            "submax_daily" -> {
                val mvc2 = ft.mvc2Hand20mmKg
                for (r in 1..6) {
                    addStep(
                        kind = "work",
                        blockLabel = "Half-Crimp $r/6",
                        gripType = "half_crimp",
                        edgeMm = 20,
                        hand = "both",
                        hangSec = 10,
                        restSec = if (r == 6) 25 else 20,
                        rawTargetKg = mvc2 * 0.45,
                        bandHalfKg = max(3.0, roundHalf(mvc2 * 0.05)),
                        cue = "Feet stay on floor · smooth 45% tension (no pump!)",
                    )
                }
                for (r in 1..5) {
                    addStep(
                        kind = "work",
                        blockLabel = "Front-3 Drag $r/5",
                        gripType = "front3_drag",
                        edgeMm = 20,
                        hand = "both",
                        hangSec = 10,
                        restSec = if (r == 5) 0 else 20,
                        rawTargetKg = mvc2 * 0.40,
                        bandHalfKg = max(3.0, roundHalf(mvc2 * 0.05)),
                        cue = "Feet on floor · Index+Middle+Ring straight PIP, drop Pinky off",
                    )
                }
            }
            "max_1arm" -> {
                val workMult = if (meso.deload) 0.78 else 0.88
                val pairs = if (meso.deload) 2 else 3
                listOf(0.55, 0.75).forEachIndexed { idx, mult ->
                    for (hand in listOf("left", "right")) {
                        val mvc = if (hand == "left") ft.mvcLeft20mmKg else ft.mvcRight20mmKg
                        addStep(
                            kind = "warmup",
                            blockLabel = "Warm-up ${idx + 1}/2 (${if (hand == "left") "L" else "R"})",
                            gripType = "half_crimp",
                            edgeMm = 20,
                            hand = hand,
                            hangSec = 5,
                            restSec = if (hand == "left") 15 else if (idx == 0) 25 else 35,
                            rawTargetKg = mvc * mult,
                            bandHalfKg = 3.0,
                            cue = "Feet planted · ramp tension smoothly over 1.5s, engage scapula",
                        )
                    }
                }
                for (p in 1..pairs) {
                    for (hand in listOf("left", "right")) {
                        val mvc = if (hand == "left") ft.mvcLeft20mmKg else ft.mvcRight20mmKg
                        val last = p == pairs && hand == "right"
                        addStep(
                            kind = "work",
                            blockLabel = "Set $p/$pairs · ${hand.replaceFirstChar { it.uppercase() }}",
                            gripType = "half_crimp",
                            edgeMm = 20,
                            hand = hand,
                            hangSec = 5,
                            restSec = if (last) 0 else if (hand == "left") 30 else 40,
                            rawTargetKg = mvc * workMult,
                            bandHalfKg = 2.5,
                            cue = "Feet on floor · 1s ramp into crisp 5s high-recruitment pull (90° PIP)",
                        )
                    }
                }
            }
            "max_2hand" -> {
                val mvc2 = ft.mvc2Hand20mmKg
                val baseWorkTarget = mvc2 * (if (meso.deload) 0.78 else 0.88)
                // Only step down to 14 mm when 2-hand 20 mm MVC is genuinely calibrated above BW, and scale 14 mm target by 0.85×
                val use14mm = ft.calibrated2Hand && baseWorkTarget >= athlete.bodyweightKg * 0.96
                val edge = if (use14mm) 14 else 20
                val workTarget = if (use14mm) baseWorkTarget * 0.85 else baseWorkTarget
                addStep("warmup", "Warm-up 1/3", "jug_warmup", 35, "both", 10, 30, mvc2 * 0.50, 3.5, false, "Easy scapular engagement & blood flow on top jugs")
                addStep("warmup", "Warm-up 2/3", "half_crimp", 20, "both", 7, 45, mvc2 * 0.70, 3.0, false, "4-finger half-crimp check on 20mm inlay side pockets")
                addStep("warmup", "Warm-up 3/3", "half_crimp", edge, "both", 5, 60, workTarget * 0.90, 2.5, false, "5s neural primer pull before working sets")
                val sets = if (meso.deload) 2 else 3
                for (s in 1..sets) {
                    addStep(
                        kind = "work",
                        blockLabel = "Max Hang $s/$sets",
                        gripType = "half_crimp",
                        edgeMm = edge,
                        hand = "both",
                        hangSec = 7,
                        restSec = if (s == sets) 0 else 90,
                        rawTargetKg = workTarget,
                        bandHalfKg = 2.5,
                        cue = if (edge == 14) {
                            "Lower outer 14mm edge · strict 90° PIP half-crimp (scaled 14mm load)"
                        } else {
                            "20mm inlay side pockets · strict 90° PIP half-crimp, shoulders down"
                        },
                    )
                }
            }
            else -> {
                val bw = athlete.bodyweightKg
                addStep("warmup", "Warm-up 1/2", "half_crimp", 20, "both", 7, 30, bw * 0.55, 4.0, false, "Smooth 55% BW warm-up pull on 20mm inlay pockets")
                addStep("warmup", "Warm-up 2/2", "half_crimp", 20, "both", 5, 45, bw * 0.78, 4.0, false, "Crisp 78% BW recruitment primer")
                addStep("test", "Peak Test · 2-Hand", "half_crimp", 20, "both", 5, 60, ft.mvc2Hand20mmKg, 4.0, true, "Ramp smoothly over 1s and pull MAX for 5s")
                addStep("test", "Peak Test · Left", "half_crimp", 20, "left", 5, 45, ft.mvcLeft20mmKg, 3.0, true, "Feet on floor · smooth max 5s Left pull")
                addStep("test", "Peak Test · Right", "half_crimp", 20, "right", 5, 0, ft.mvcRight20mmKg, 3.0, true, "Feet on floor · smooth max 5s Right pull")
            }
        }
        return proto to list
    }

    fun finalizeHangboardWorkout(
        state: WeightsState,
        protocolId: String,
        completedSteps: List<HangboardInterval>,
        nowMs: Long = System.currentTimeMillis(),
    ): WeightsState {
        val done = completedSteps.filter { it.done }
        if (done.isEmpty()) return state
        val proto = PROTOCOLS[protocolId] ?: PROTOCOLS.getValue("submax_daily")
        var ft = normalizeFingerTraining(state.athlete.fingerTraining, state.athlete.bodyweightKg)
        val meso = ScienceEngine.getMesocyclePhase(state.athlete)

        var steppedUp = false
        val workDone = done.filter { it.kind == "work" || it.kind == "test" }

        if (protocolId == "peak_test") {
            done.firstOrNull { it.kind == "test" && it.hand == "both" }?.peakKg?.takeIf { it > 10.0 }?.let {
                val floorKeep = if (it >= state.athlete.bodyweightKg * 0.97) ft.mvc2Hand20mmKg else 0.0
                ft = ft.copy(mvc2Hand20mmKg = roundHalf(max(it, floorKeep)), calibrated2Hand = true)
            }
            val lPeak = done.firstOrNull { it.kind == "test" && it.hand == "left" }?.peakKg
            val rPeak = done.firstOrNull { it.kind == "test" && it.hand == "right" }?.peakKg
            if (lPeak != null && lPeak > 8.0) ft = ft.copy(mvcLeft20mmKg = roundHalf(lPeak), calibrated1Arm = true)
            if (rPeak != null && rPeak > 8.0) ft = ft.copy(mvcRight20mmKg = roundHalf(rPeak), calibrated1Arm = true)
            ft = ft.copy(lastMaxAt = nowMs)
        } else if (protocolId == "max_1arm") {
            var bumpedByPr = false
            workDone.filter { it.hand == "left" && it.edgeMm == 20 }.mapNotNull { it.peakKg }.maxOrNull()?.takeIf { it > ft.mvcLeft20mmKg }?.let {
                ft = ft.copy(mvcLeft20mmKg = roundHalf(it), calibrated1Arm = true)
                bumpedByPr = true
            }
            workDone.filter { it.hand == "right" && it.edgeMm == 20 }.mapNotNull { it.peakKg }.maxOrNull()?.takeIf { it > ft.mvcRight20mmKg }?.let {
                ft = ft.copy(mvcRight20mmKg = roundHalf(it), calibrated1Arm = true)
                bumpedByPr = true
            }
            if (!meso.deload) {
                val expectedWork = completedSteps.count { it.kind == "work" }
                val hasMeasuredSensor = workDone.isNotEmpty() && workDone.all { it.meanKg != null }
                val hitZone = expectedWork > 0 &&
                    workDone.size >= expectedWork &&
                    hasMeasuredSensor &&
                    ft.targetOffsetKg >= -0.5 &&
                    workDone.all { (it.meanKg ?: 0.0) >= it.targetKg * 0.93 }
                val nextStreak = if (hitZone) ft.streak1Arm + 1 else 0
                if (nextStreak >= 3 && !bumpedByPr) {
                    val diff = abs(ft.mvcLeft20mmKg - ft.mvcRight20mmKg)
                    val lGain = if (diff >= 4.0 && ft.mvcLeft20mmKg > ft.mvcRight20mmKg) 0.5 else 1.5
                    val rGain = if (diff >= 4.0 && ft.mvcRight20mmKg > ft.mvcLeft20mmKg) 0.5 else 1.5
                    ft = ft.copy(
                        mvcLeft20mmKg = roundHalf(ft.mvcLeft20mmKg + lGain),
                        mvcRight20mmKg = roundHalf(ft.mvcRight20mmKg + rGain),
                        streak1Arm = 0,
                    )
                    steppedUp = true
                } else {
                    ft = ft.copy(streak1Arm = if (bumpedByPr) 0 else nextStreak)
                }
            }
            ft = ft.copy(lastMaxAt = nowMs, lastMaxVariant = "max_1arm")
        } else if (protocolId == "max_2hand") {
            var bumpedByPr = false
            // Only record 20 mm peaks into mvc2Hand20mmKg (never mix 14 mm pulls into the 20 mm benchmark)
            workDone.filter { it.edgeMm == 20 }.mapNotNull { it.peakKg }.maxOrNull()?.takeIf { it > ft.mvc2Hand20mmKg }?.let {
                ft = ft.copy(mvc2Hand20mmKg = roundHalf(it), calibrated2Hand = true)
                bumpedByPr = true
            }
            if (!meso.deload) {
                val expectedWork = completedSteps.count { it.kind == "work" }
                val hasMeasuredSensor = workDone.isNotEmpty() && workDone.all { it.meanKg != null }
                val hitZone = expectedWork > 0 &&
                    workDone.size >= expectedWork &&
                    hasMeasuredSensor &&
                    ft.targetOffsetKg >= -0.5 &&
                    workDone.all { (it.meanKg ?: 0.0) >= it.targetKg * 0.93 }
                val nextStreak = if (hitZone) ft.streak2Hand + 1 else 0
                if (nextStreak >= 3 && !bumpedByPr) {
                    ft = ft.copy(mvc2Hand20mmKg = roundHalf(ft.mvc2Hand20mmKg + 2.5), streak2Hand = 0)
                    steppedUp = true
                } else {
                    ft = ft.copy(streak2Hand = if (bumpedByPr) 0 else nextStreak)
                }
            }
            ft = ft.copy(lastMaxAt = nowMs, lastMaxVariant = "max_2hand")
        } else {
            ft = ft.copy(lastSubmaxAt = nowMs)
        }

        // Log peak force from actual work/test intervals only (exclude 35 mm jug warm-ups)
        val peakSource = workDone.ifEmpty { done }
        val log = HangboardLog(
            id = "hb_${nowMs}_${UUID.randomUUID().toString().take(5)}",
            date = nowMs,
            protocolId = protocolId,
            protocolName = proto.name,
            completedIntervals = done.size,
            peak2HandKg = peakSource.filter { it.hand == "both" }.mapNotNull { it.peakKg }.maxOrNull(),
            peakLeftKg = peakSource.filter { it.hand == "left" }.mapNotNull { it.peakKg }.maxOrNull(),
            peakRightKg = peakSource.filter { it.hand == "right" }.mapNotNull { it.peakKg }.maxOrNull(),
            meanWorkKg = workDone.mapNotNull { it.meanKg }.takeIf { it.isNotEmpty() }?.average(),
            steppedUp = steppedUp,
        )

        ft = ft.copy(
            targetOffsetKg = 0.0,
            totalSessions = ft.totalSessions + 1,
            recentLogs = (listOf(log) + ft.recentLogs).take(80),
        )

        return state.copy(
            athlete = state.athlete.copy(fingerTraining = ft),
            updatedAt = nowMs,
        )
    }
}
