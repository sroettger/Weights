package com.tsuro.weights.domain

import com.tsuro.weights.model.AthleteProfile
import com.tsuro.weights.model.FingerTrainingState
import com.tsuro.weights.model.HangboardLog
import com.tsuro.weights.model.WeightsState
import java.util.Calendar
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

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
    val kind: String, // "glide" | "warmup" | "work" | "rehab" | "test"
    val blockLabel: String,
    val gripType: String = "half_crimp", // "tendon_glide" | "open_hand" | "front3_drag" | "half_crimp"
    val gripTitle: String = "HALF CRIMP",
    val fingersSubtitle: String = "4 fingers · 90° PIP · thumb off",
    val activeFingers: List<Boolean> = listOf(true, true, true, true), // [Index, Middle, Ring, Pinky]
    val holdLabel: String = "Side Pockets · 20mm",
    val gripLabel: String,
    val edgeMm: Int, // 0 = off-board glide, 20 = BM2000 big side pockets w/ 20mm inlays, 14 = BM2000 lower outer 14mm edges
    val hand: String, // "both" | "left" | "right"
    val hangSec: Int,
    val restSec: Int,
    val targetKg: Double,
    val minKg: Double,
    val maxKg: Double,
    val beltLoadKg: Double = 0.0,
    val uncappedTop: Boolean = false,
    val cue: String,
    val autoTuneNote: String = "",
    val painScore: Int? = null,
    val done: Boolean = false,
    val peakKg: Double? = null,
    val meanKg: Double? = null,
)

data class InjurySeveritySpec(
    val id: String,
    val shortLabel: String,
    val title: String,
    val gradeTag: String,
    val timeline: String,
    val summary: String,
    val allowsBoardLoad: Boolean,
    val defaultPct: Double,
    val minPct: Double,
    val maxPct: Double,
    val stepPct: Double,
    val maxAcceptablePain: Int, // pain > maxAcceptablePain triggers -15% ease & next-session drop
    val progressMaxPain: Int,   // pain <= progressMaxPain allows gentle next-session step-up
    val rehabSets: Int,
    val rampSec: Int,
    val needsTapeOrSplint: Boolean,
    val presets: List<Double>,
)

object HangboardEngine {
    val INJURY_SEVERITIES: Map<String, InjurySeveritySpec> = linkedMapOf(
        "slight_pain" to InjurySeveritySpec(
            id = "slight_pain",
            shortLabel = "Slight Pain",
            title = "Slight Pain / Grade I Sprain",
            gradeTag = "Grade I · 2–6 wks",
            timeline = "2–6 weeks",
            summary = "Mild tenderness or tweak, no pop/swelling. Open-hand 3LD holds @ 40% (cap 65%, pain ≤ 3/10) + full healthy-hand max.",
            allowsBoardLoad = true,
            defaultPct = 0.40,
            minPct = 0.20,
            maxPct = 0.65,
            stepPct = 0.025,
            maxAcceptablePain = 3,
            progressMaxPain = 2,
            rehabSets = 4,
            rampSec = 3,
            needsTapeOrSplint = false,
            presets = listOf(0.25, 0.35, 0.40, 0.50, 0.60),
        ),
        "partial_tear" to InjurySeveritySpec(
            id = "partial_tear",
            shortLabel = "Partial Tear",
            title = "Partial Pulley Tear / Grade II",
            gradeTag = "Grade II · 6–12 wks",
            timeline = "6–12 weeks",
            summary = "Localized A2/A4 tear or swelling without bowstringing. Strict open-hand 3LD @ 25% (cap 50%, H-tape, pain ≤ 2/10) + healthy max.",
            allowsBoardLoad = true,
            defaultPct = 0.25,
            minPct = 0.15,
            maxPct = 0.50,
            stepPct = 0.02,
            maxAcceptablePain = 2,
            progressMaxPain = 1,
            rehabSets = 4,
            rampSec = 4,
            needsTapeOrSplint = true,
            presets = listOf(0.15, 0.20, 0.25, 0.35, 0.45),
        ),
        "full_rupture_acute" to InjurySeveritySpec(
            id = "full_rupture_acute",
            shortLabel = "Rupture · Acute",
            title = "Full Pulley Rupture · Acute (Wks 1–6)",
            gradeTag = "Grade III–IV · Splint Phase",
            timeline = "Weeks 1–6 (0 kg board load)",
            summary = "Audible pop / swelling / bowstringing or post-op. ZERO hangboard load on injured hand (off-board glides + splint only); full cross-education max on healthy hand.",
            allowsBoardLoad = false,
            defaultPct = 0.0,
            minPct = 0.0,
            maxPct = 0.0,
            stepPct = 0.0,
            maxAcceptablePain = 1,
            progressMaxPain = 0,
            rehabSets = 0,
            rampSec = 0,
            needsTapeOrSplint = true,
            presets = emptyList(),
        ),
        "full_rupture_reloading" to InjurySeveritySpec(
            id = "full_rupture_reloading",
            shortLabel = "Rupture · Reload",
            title = "Full Pulley Rupture · Reload (Wk 6+)",
            gradeTag = "Grade III–IV · 3–6+ mos",
            timeline = "Weeks 6–24+ (post-clearance)",
            summary = "Post-splint / specialist-cleared reloading. Ultra-graded 3×30s open-hand @ 15% (strict cap 40%, 4s ramp, H-tape, pain ≤ 2/10) + healthy max.",
            allowsBoardLoad = true,
            defaultPct = 0.15,
            minPct = 0.10,
            maxPct = 0.40,
            stepPct = 0.015,
            maxAcceptablePain = 2,
            progressMaxPain = 1,
            rehabSets = 3,
            rampSec = 4,
            needsTapeOrSplint = true,
            presets = listOf(0.10, 0.15, 0.20, 0.30, 0.40),
        ),
    )

    fun getInjurySeveritySpec(severity: String): InjurySeveritySpec =
        INJURY_SEVERITIES[severity] ?: INJURY_SEVERITIES.getValue("slight_pain")

    val PROTOCOLS: Map<String, HangboardProtocolSpec> = linkedMapOf(
        "submax_daily" to HangboardProtocolSpec(
            id = "submax_daily",
            shortLabel = "Tendon 7m",
            name = "Tendon Pulse (45%)",
            badge = "Daily / 3–5× wk · Zero fatigue",
            summary = "Tendon glides + 2 light primers + 6×10s Half-Crimp & 5×10s Front-3 Drag on 20mm @ 40–45%",
            scienceNote = "Drives epitenon collagen synthesis (Baar 2017; Gilmore et al. 2024) with zero CNS fatigue.",
            isMax = false,
            estMin = 7.0,
        ),
        "max_1arm" to HangboardProtocolSpec(
            id = "max_1arm",
            shortLabel = "1-Arm Max 19m",
            name = "1-Arm Max Pulls (88%)",
            badge = "1–2× / wk · Unbounded below BW",
            summary = "5m tendon warm-up ladder → 5×7s Half-Crimp + 2×7s Front-3 Drag per arm (~2m same-hand rest, auto-tuned)",
            scienceNote = "49s high-tension TUT/hand & ~2m ATP-PCr recovery (López-Rivera 2019; Levernier & Laffaye 2019). Full load control below BW with no belt.",
            isMax = true,
            estMin = 19.0,
        ),
        "max_2hand" to HangboardProtocolSpec(
            id = "max_2hand",
            shortLabel = "2-Hand Max 18m",
            name = "2-Hand Max Hangs (88%)",
            badge = "1–2× / wk · 14mm MED or Belt",
            summary = "5m tendon warm-up ladder → 5×10s (20mm) or 5×7s (14mm MED) @ 88% with 2:30 rest",
            scienceNote = "Eva López MAW/MED & Gilmore 2024: switches to 14mm MED at BW when no belt is used, or prescribes exact +kg belt load.",
            isMax = true,
            estMin = 18.0,
        ),
        "rehab_asymmetric" to HangboardProtocolSpec(
            id = "rehab_asymmetric",
            shortLabel = "Rehab L/R 18m",
            name = "Healthy Max + Injured Rehab",
            badge = "Injured finger · Cross-education",
            summary = "Healthy hand: 5×7s @ 88% Half-Crimp · Injured hand: severity-matched Baar 3LD open-hand or off-board glides",
            scienceNote = "Heavy unilateral healthy pulls trigger neural cross-education sparing (8–15%), while injured loading matches Schöffl Grade I–IV & Baar 3LD tissue limits.",
            isMax = true,
            estMin = 18.0,
        ),
        "peak_test" to HangboardProtocolSpec(
            id = "peak_test",
            shortLabel = "Peak Test 7.5m",
            name = "Peak Force Calibration",
            badge = "Benchmark · Auto-sets targets",
            summary = "4.5m progressive tendon warm-up → 5s Max Left, Right & 2-Hand on 20mm (2m rest between tests)",
            scienceNote = "Full warm-up before 100% pulls. Computes true 2H ceiling from L+R bilateral ratio if 2H hits 100% BW without a belt.",
            isMax = true,
            estMin = 7.5,
        ),
    )

    private fun roundHalf(v: Double): Double = round(v * 2.0) / 2.0

    fun normalizeFingerTraining(ft: FingerTrainingState, bodyweightKg: Double = 70.0): FingerTrainingState {
        val bw = bodyweightKg.coerceIn(40.0, 150.0)
        val cleanInjuredHand = when (ft.injuredHand.lowercase()) {
            "left", "right" -> ft.injuredHand.lowercase()
            else -> "none"
        }
        val cleanInjuredFinger = when (ft.injuredFinger.lowercase()) {
            "index", "middle", "ring", "pinky" -> ft.injuredFinger.lowercase()
            else -> "none"
        }
        val cleanSeverity = if (INJURY_SEVERITIES.containsKey(ft.injurySeverity)) ft.injurySeverity else "slight_pain"
        val sevSpec = getInjurySeveritySpec(cleanSeverity)
        val cleanRehabPct = if (!sevSpec.allowsBoardLoad) {
            0.0
        } else {
            val raw = if (ft.rehabIntensityPct <= 0.01) sevSpec.defaultPct else ft.rehabIntensityPct
            (round(raw * 200.0) / 200.0).coerceIn(sevSpec.minPct, sevSpec.maxPct)
        }
        return ft.copy(
            mvc2Hand20mmKg = roundHalf(ft.mvc2Hand20mmKg.takeIf { it > 10.0 } ?: (bw * 1.12)).coerceIn(20.0, 220.0),
            mvc2Hand14mmKg = if (ft.mvc2Hand14mmKg > 10.0) roundHalf(ft.mvc2Hand14mmKg).coerceIn(15.0, 180.0) else 0.0,
            mvcLeft20mmKg = roundHalf(ft.mvcLeft20mmKg.takeIf { it > 5.0 } ?: (bw * 0.58)).coerceIn(10.0, 130.0),
            mvcRight20mmKg = roundHalf(ft.mvcRight20mmKg.takeIf { it > 5.0 } ?: (bw * 0.58)).coerceIn(10.0, 130.0),
            injuredHand = cleanInjuredHand,
            injuredFinger = if (cleanInjuredHand == "none") "none" else cleanInjuredFinger,
            injurySeverity = cleanSeverity,
            injuryOnsetAt = if (cleanInjuredHand == "none") null else ft.injuryOnsetAt,
            rehabIntensityPct = cleanRehabPct,
            targetOffsetKg = roundHalf(ft.targetOffsetKg).coerceIn(-25.0, 25.0),
            streakLeft = ft.streakLeft.coerceAtLeast(0),
            streakRight = ft.streakRight.coerceAtLeast(0),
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
        val fingerPain = athlete.jointFlags["fingers"]?.let { nowMs - it < 7 * 86_400_000L } == true
        val hasInjuredHand = ft.injuredHand == "left" || ft.injuredHand == "right"
        val climbed18h = athlete.recentClimbingAt?.let { nowMs in it..(it + 18 * 3_600_000L) } == true
        val daysSinceMax = ft.lastMaxAt?.let { (nowMs - it) / 86_400_000.0 } ?: 99.0
        val collagen = getCollagenWindowStatus(athlete, nowMs)

        // Specific injured hand configured -> severity-matched Cross-Education + Protected Rehab!
        if (hasInjuredHand) {
            val sideName = if (ft.injuredHand == "left") "Left" else "Right"
            val healthyName = if (ft.injuredHand == "left") "Right" else "Left"
            val sev = getInjurySeveritySpec(ft.injurySeverity)
            val weekTag = ft.injuryOnsetAt?.let { onset ->
                val wk = max(1, (((nowMs - onset).coerceAtLeast(0L) / (7 * 86_400_000L)).toInt() + 1))
                " (Wk $wk)"
            }.orEmpty()
            if (meso.deload) {
                return FingerRecommendation("submax_daily", "${meso.name} deload · ${sev.shortLabel} safe pulse", collagen, true)
            }
            if (!climbed18h && daysSinceMax >= 2.5) {
                val reason = if (!sev.allowsBoardLoad) {
                    "$sideName ${sev.shortLabel}$weekTag · 0 kg board load on $sideName + $healthyName cross-education max"
                } else {
                    "$sideName ${sev.shortLabel}$weekTag (${(ft.rehabIntensityPct * 100).toInt()}% 3LD) + $healthyName cross-education max"
                }
                return FingerRecommendation(
                    protocolId = "rehab_asymmetric",
                    reason = reason,
                    collagen = collagen,
                    isDeload = false,
                )
            }
            val recoveryReason = if (!sev.allowsBoardLoad) {
                "$sideName ${sev.shortLabel}$weekTag · $healthyName tendon pulse + off-board glides only"
            } else {
                "$sideName ${sev.shortLabel}$weekTag · protected open-hand tendon pulse"
            }
            return FingerRecommendation(
                protocolId = "submax_daily",
                reason = recoveryReason,
                collagen = collagen,
                isDeload = false,
            )
        }

        // Generic finger pain (hand not yet chosen) -> strict submax protection gate
        if (fingerPain) {
            return FingerRecommendation("submax_daily", "Finger protection active · gentle 40–45% collagen pulse", collagen, meso.deload)
        }
        if (meso.deload) {
            return FingerRecommendation("submax_daily", "${meso.name} deload · submax tendon nourishment only", collagen, true)
        }
        if (ft.preferredProtocol != "auto" && PROTOCOLS.containsKey(ft.preferredProtocol)) {
            return FingerRecommendation(ft.preferredProtocol, "Pinned protocol preference", collagen, false)
        }
        if (!climbed18h && daysSinceMax >= 3.5) {
            val bw = athlete.bodyweightKg.coerceIn(40.0, 150.0)
            // When 2H 20mm 88% working load exceeds BW without a belt & before 14mm calibration,
            // prefer 1-Arm Max for unbounded load control below BW; otherwise alternate with 2-Hand Max.
            val maxId = when {
                ft.lastMaxVariant == "max_1arm" && (ft.hasWeightBelt || ft.calibrated2Hand || ft.mvc2Hand20mmKg * 0.88 <= bw) -> "max_2hand"
                else -> "max_1arm"
            }
            val reason = if (ft.lastMaxAt == null) {
                "Max neural recruitment slot open"
            } else {
                "${daysSinceMax.toInt()}d since last Max pull · ready for heavy session"
            }
            return FingerRecommendation(maxId, reason, collagen, false)
        }
        return FingerRecommendation(
            protocolId = "submax_daily",
            reason = if (climbed18h) "Bouldered <18h ago · light tendon pulse" else "Tendon collagen pulse (≥6h before climbing)",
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
        val bw = athlete.bodyweightKg.coerceIn(40.0, 150.0)
        val offset = ft.targetOffsetKg
        val list = mutableListOf<HangboardInterval>()

        fun holdLabelFor(edgeMm: Int, hand: String): String = when (edgeMm) {
            0 -> "Off-Board · Hands Free"
            14 -> when (hand) {
                "left" -> "Lower Left · 14mm"
                "right" -> "Lower Right · 14mm"
                else -> "Lower Edges · 14mm"
            }
            else -> when (hand) {
                "left" -> "Left Side Pocket · 20mm"
                "right" -> "Right Side Pocket · 20mm"
                else -> "Side Pockets · 20mm"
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
            beltLoadKg: Double = 0.0,
            uncappedTop: Boolean = false,
            cue: String,
        ) {
            val isGlide = kind == "glide" || edgeMm == 0
            val appliedOffset = when {
                isGlide || kind == "test" -> 0.0
                hand == "left" || hand == "right" -> offset * 0.5
                else -> offset
            }
            val isLowRehab = kind == "rehab" || (kind == "warmup" && hand == ft.injuredHand && ft.injuredHand != "none")
            val minTargetFloor = if (isLowRehab) 3.0 else 6.0
            val tKg = if (isGlide) 0.0 else max(minTargetFloor, roundHalf(rawTargetKg + appliedOffset))
            val half = if (isGlide) 0.0 else (bandHalfKg ?: max(if (isLowRehab) 1.0 else 2.0, roundHalf(tKg * 0.07)))
            val holdLbl = holdLabelFor(edgeMm, hand)
            val (gripTitle, fingersSubtitle, activeFingers) = when (gripType) {
                "tendon_glide" -> Triple(
                    "TENDON GLIDES",
                    "Open → Hook → Full Fist · pump wrists slowly",
                    listOf(true, true, true, true),
                )
                "front3_drag" -> Triple(
                    "FRONT-3 DRAG",
                    "Index · Middle · Ring ON · Drop Pinky",
                    listOf(true, true, true, false),
                )
                "open_hand" -> Triple(
                    "OPEN HAND",
                    "4 fingers · straight PIP · zero crimp",
                    listOf(true, true, true, true),
                )
                else -> Triple(
                    "HALF CRIMP",
                    "4 fingers · 90° PIP · thumb off",
                    listOf(true, true, true, true),
                )
            }
            val handPrefix = when (hand) {
                "left" -> "L · "
                "right" -> "R · "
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
                minKg = if (isGlide) 0.0 else max(if (isLowRehab) 2.0 else 4.0, roundHalf(tKg - half)),
                maxKg = if (isGlide) 0.0 else if (uncappedTop) 999.0 else roundHalf(tKg + half),
                beltLoadKg = roundHalf(max(0.0, beltLoadKg)),
                uncappedTop = uncappedTop,
                cue = cue,
            )
        }

        fun addSharedTendonWarmup(mvc2: Double, includeGlideSec: Int = 60) {
            addStep(
                kind = "glide",
                blockLabel = "Tendon Glides",
                gripType = "tendon_glide",
                edgeMm = 0,
                hand = "both",
                hangSec = includeGlideSec,
                restSec = 10,
                rawTargetKg = 0.0,
                cue = "Open → Hook → Fist glides + wrist circles (synovial fluid warm-up)",
            )
            for (r in 1..2) {
                addStep(
                    kind = "warmup",
                    blockLabel = "Blood Flow $r/2",
                    gripType = "open_hand",
                    edgeMm = 20,
                    hand = "both",
                    hangSec = 10,
                    restSec = 20,
                    rawTargetKg = min(bw * 0.65, mvc2 * 0.30),
                    bandHalfKg = 3.0,
                    cue = "Feet on floor · easy 30% open-hand pull on 20mm",
                )
            }
            for (r in 1..2) {
                addStep(
                    kind = "warmup",
                    blockLabel = "Crimp Groove $r/2",
                    gripType = "half_crimp",
                    edgeMm = 20,
                    hand = "both",
                    hangSec = 8,
                    restSec = 25,
                    rawTargetKg = min(bw * 0.80, mvc2 * 0.50),
                    bandHalfKg = 3.0,
                    cue = "Feet on floor · smooth 50% half-crimp groove",
                )
            }
        }

        when (pid) {
            "submax_daily" -> {
                val mvc2 = ft.mvc2Hand20mmKg
                val hasInjured = ft.injuredHand == "left" || ft.injuredHand == "right"
                val sev = getInjurySeveritySpec(ft.injurySeverity)
                addStep(
                    kind = "glide",
                    blockLabel = "Tendon Glides",
                    gripType = "tendon_glide",
                    edgeMm = 0,
                    hand = "both",
                    hangSec = 45,
                    restSec = 10,
                    rawTargetKg = 0.0,
                    cue = if (hasInjured && !sev.allowsBoardLoad) {
                        "Gentle pain-free glides (splint/ring on) · 0 kg board load on injured hand"
                    } else {
                        "Slow finger curls & tendon glides to wake up stiff pulleys"
                    },
                )
                if (hasInjured && (!sev.allowsBoardLoad || ft.injurySeverity == "partial_tear" || ft.injurySeverity == "full_rupture_reloading")) {
                    val injured = ft.injuredHand
                    val healthy = if (injured == "left") "right" else "left"
                    val healthyLbl = if (healthy == "left") "Left" else "Right"
                    val injuredLbl = if (injured == "left") "Left" else "Right"
                    val healthyMvc = if (healthy == "left") ft.mvcLeft20mmKg else ft.mvcRight20mmKg
                    val injuredMvc = if (injured == "left") ft.mvcLeft20mmKg else ft.mvcRight20mmKg
                    val tapeTag = if (sev.needsTapeOrSplint) " · H-tape ON" else ""
                    for (r in 1..6) {
                        addStep(
                            kind = "work",
                            blockLabel = "Healthy Pulse $r/6 · $healthyLbl",
                            gripType = if (r <= 3) "half_crimp" else "front3_drag",
                            edgeMm = 20,
                            hand = healthy,
                            hangSec = 10,
                            restSec = if (!sev.allowsBoardLoad && r == 6) 0 else 20,
                            rawTargetKg = healthyMvc * if (r <= 3) 0.45 else 0.40,
                            bandHalfKg = 2.5,
                            cue = "$healthyLbl only · smooth 40–45% tendon nourishment",
                        )
                    }
                    if (!sev.allowsBoardLoad) {
                        addStep(
                            kind = "glide",
                            blockLabel = "Injured Glides · $injuredLbl",
                            gripType = "tendon_glide",
                            edgeMm = 0,
                            hand = injured,
                            hangSec = 45,
                            restSec = 0,
                            rawTargetKg = 0.0,
                            cue = "$injuredLbl off-board only · zero board load during acute rupture phase",
                        )
                    } else {
                        val safePct = min(ft.rehabIntensityPct, sev.maxPct)
                        for (r in 1..3) {
                            addStep(
                                kind = "rehab",
                                blockLabel = "Open Rehab $r/3 · $injuredLbl",
                                gripType = "open_hand",
                                edgeMm = 20,
                                hand = injured,
                                hangSec = 25,
                                restSec = if (r == 3) 0 else 30,
                                rawTargetKg = injuredMvc * safePct,
                                bandHalfKg = max(1.0, roundHalf(injuredMvc * 0.04)),
                                cue = "${sev.rampSec}s slow ramp · open-hand ONLY (zero crimp)$tapeTag · pain ≤ ${sev.maxAcceptablePain}/10",
                            )
                        }
                    }
                } else {
                    for (r in 1..2) {
                        addStep(
                            kind = "warmup",
                            blockLabel = "Primer $r/2",
                            gripType = "open_hand",
                            edgeMm = 20,
                            hand = "both",
                            hangSec = 10,
                            restSec = 15,
                            rawTargetKg = min(bw * 0.55, mvc2 * 0.28),
                            bandHalfKg = 3.0,
                            cue = "Feet on floor · gentle 28% open-hand blood flow",
                        )
                    }
                    for (r in 1..6) {
                        addStep(
                            kind = "work",
                            blockLabel = "Half-Crimp $r/6",
                            gripType = "half_crimp",
                            edgeMm = 20,
                            hand = "both",
                            hangSec = 10,
                            restSec = if (r == 6) 25 else 20,
                            rawTargetKg = min(bw * 0.85, mvc2 * 0.45),
                            bandHalfKg = max(3.0, roundHalf(mvc2 * 0.05)),
                            cue = "Feet on floor · steady 45% tension, zero pump",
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
                            rawTargetKg = min(bw * 0.80, mvc2 * 0.40),
                            bandHalfKg = max(3.0, roundHalf(mvc2 * 0.05)),
                            cue = "Feet on floor · Index + Middle + Ring only, pinky off",
                        )
                    }
                }
            }

            "max_1arm" -> {
                val mvc2 = ft.mvc2Hand20mmKg
                val workMult = if (meso.deload) 0.78 else 0.88
                val dragMult = if (meso.deload) 0.72 else 0.80
                val crimpSets = if (meso.deload) 3 else 5
                val dragSets = if (meso.deload) 1 else 2

                // 1. Complete 5-minute tendon warm-up ladder (glides -> 30% 2H -> 50% 2H -> 55/70/80% 1-arm)
                addSharedTendonWarmup(mvc2, includeGlideSec = 60)
                listOf(Triple(0.55, 7, 25), Triple(0.70, 6, 35), Triple(0.80, 5, 60)).forEachIndexed { idx, (mult, sec, pairRest) ->
                    for (hand in listOf("left", "right")) {
                        val mvc = if (hand == "left") ft.mvcLeft20mmKg else ft.mvcRight20mmKg
                        val hLbl = if (hand == "left") "L" else "R"
                        addStep(
                            kind = "warmup",
                            blockLabel = "1-Arm Ramp ${idx + 1}/3 · $hLbl",
                            gripType = if (idx == 0) "open_hand" else "half_crimp",
                            edgeMm = 20,
                            hand = hand,
                            hangSec = sec,
                            restSec = if (hand == "left") 15 + idx * 5 else pairRest,
                            rawTargetKg = min(bw * 0.95, mvc * mult),
                            bandHalfKg = 2.5,
                            cue = "Feet planted · 1.5s smooth ramp, lock shoulder down",
                        )
                    }
                }

                // 2. Main Block: 5x7s Half-Crimp per arm (~2 min same-hand ATP-PCr recovery via L/R alternation)
                for (s in 1..crimpSets) {
                    for (hand in listOf("left", "right")) {
                        val mvc = if (hand == "left") ft.mvcLeft20mmKg else ft.mvcRight20mmKg
                        val hLbl = if (hand == "left") "Left" else "Right"
                        addStep(
                            kind = "work",
                            blockLabel = "Half-Crimp $s/$crimpSets · $hLbl",
                            gripType = "half_crimp",
                            edgeMm = 20,
                            hand = hand,
                            hangSec = 7,
                            restSec = 55, // 55s + 7s + 55s = 117s (~2m) per hand!
                            rawTargetKg = min(bw * 0.98, mvc * workMult),
                            bandHalfKg = 2.5,
                            cue = "Feet planted · 1s ramp into crisp 7s recruitment pull",
                        )
                    }
                }

                // 3. Accessory Block: 2x7s Front-3 Open Drag per arm (open-hand strength + joint balance)
                for (s in 1..dragSets) {
                    for (hand in listOf("left", "right")) {
                        val mvc = if (hand == "left") ft.mvcLeft20mmKg else ft.mvcRight20mmKg
                        val hLbl = if (hand == "left") "Left" else "Right"
                        val isLast = s == dragSets && hand == "right"
                        addStep(
                            kind = "work",
                            blockLabel = "Front-3 Drag $s/$dragSets · $hLbl",
                            gripType = "front3_drag",
                            edgeMm = 20,
                            hand = hand,
                            hangSec = 7,
                            restSec = if (isLast) 0 else 55,
                            rawTargetKg = min(bw * 0.95, mvc * dragMult),
                            bandHalfKg = 2.5,
                            cue = "Index + Middle + Ring straight PIP · drop pinky",
                        )
                    }
                }
            }

            "max_2hand" -> {
                val mvc2 = ft.mvc2Hand20mmKg
                val workMult = if (meso.deload) 0.78 else 0.88
                val raw20Work = mvc2 * workMult
                val exceedsBw = raw20Work >= bw * 0.96

                // Physics of 100% BW ceiling:
                // - With Weight Belt (MAW): stay on 20mm and add exact +kg on harness/belt.
                // - Without Weight Belt (MED): switch to BM2000 Lower 14mm Edges once calibrated above BW,
                //   capped at BW so every target is physically achievable with feet grounded/hanging.
                val use14mm = !ft.hasWeightBelt && ft.calibrated2Hand && exceedsBw
                val edge = if (use14mm) 14 else 20
                val mvc14 = ft.mvc2Hand14mmKg.takeIf { it > 10.0 } ?: (mvc2 * 0.80)
                val workTarget = when {
                    use14mm -> min(bw, mvc14 * workMult)
                    !ft.hasWeightBelt -> min(bw, raw20Work)
                    else -> raw20Work
                }
                val beltKg = if (ft.hasWeightBelt && workTarget > bw) roundHalf(workTarget - bw) else 0.0

                // 5-minute progressive tendon warm-up (zero jugs — all on real 20mm / target edge!)
                addSharedTendonWarmup(mvc2, includeGlideSec = 60)
                addStep(
                    kind = "warmup",
                    blockLabel = "Warm-up 5/6",
                    gripType = "half_crimp",
                    edgeMm = 20,
                    hand = "both",
                    hangSec = 7,
                    restSec = 45,
                    rawTargetKg = min(bw * 0.92, mvc2 * 0.68),
                    bandHalfKg = 3.0,
                    cue = "Crisp 68% half-crimp on 20mm",
                )
                addStep(
                    kind = "warmup",
                    blockLabel = "Neural Primer 6/6",
                    gripType = "half_crimp",
                    edgeMm = edge,
                    hand = "both",
                    hangSec = 5,
                    restSec = 90,
                    rawTargetKg = min(bw, workTarget * 0.88),
                    bandHalfKg = 2.5,
                    cue = if (edge == 14) "5s primer on 14mm · 90s rest before max sets" else "5s primer on 20mm · 90s rest before max sets",
                )

                val sets = if (meso.deload) 3 else 5
                val hangSec = if (edge == 14) 7 else 10
                for (s in 1..sets) {
                    val cue = when {
                        beltKg > 0.0 -> "20mm · Hang with +${ScienceEngine.formatKgNumber(beltKg)} kg belt · 90° PIP"
                        edge == 14 -> "Lower 14mm MED · strict 90° PIP half-crimp"
                        workTarget >= bw * 0.96 -> "20mm @ BW ceiling · switch to 1-Arm or enable Belt to go heavier"
                        else -> "20mm · strict 90° PIP half-crimp, shoulders packed"
                    }
                    addStep(
                        kind = "work",
                        blockLabel = "Max Hang $s/$sets",
                        gripType = "half_crimp",
                        edgeMm = edge,
                        hand = "both",
                        hangSec = hangSec,
                        restSec = if (s == sets) 0 else 150, // 2:30 ATP-PCr recovery (Eva López / Gilmore 2024)
                        rawTargetKg = workTarget,
                        bandHalfKg = 2.5,
                        beltLoadKg = beltKg,
                        cue = cue,
                    )
                }
            }

            "rehab_asymmetric" -> {
                val injured = if (ft.injuredHand == "left" || ft.injuredHand == "right") ft.injuredHand else "right"
                val healthy = if (injured == "left") "right" else "left"
                val injuredLbl = if (injured == "left") "Left" else "Right"
                val healthyLbl = if (healthy == "left") "Left" else "Right"
                val injuredMvc = if (injured == "left") ft.mvcLeft20mmKg else ft.mvcRight20mmKg
                val healthyMvc = if (healthy == "left") ft.mvcLeft20mmKg else ft.mvcRight20mmKg
                val sev = getInjurySeveritySpec(ft.injurySeverity)
                val rehabPct = if (meso.deload) min(sev.defaultPct, ft.rehabIntensityPct) else ft.rehabIntensityPct
                val healthyMult = if (meso.deload) 0.78 else 0.88
                val dragMult = if (meso.deload) 0.72 else 0.80
                val fingerTag = if (ft.injuredFinger != "none") " (${ft.injuredFinger} protected)" else ""
                val tapeTag = if (sev.needsTapeOrSplint) " · H-tape/ring ON" else ""

                // 1. Synovial tendon glides (safe for every grade; pumps fluid out of swollen pulley sheath)
                addStep(
                    kind = "glide",
                    blockLabel = "Tendon Glides",
                    gripType = "tendon_glide",
                    edgeMm = 0,
                    hand = "both",
                    hangSec = 60,
                    restSec = 10,
                    rawTargetKg = 0.0,
                    cue = if (!sev.allowsBoardLoad) {
                        "Pain-free ROM glides (keep splint/ring on $injuredLbl) · ZERO board load on $injuredLbl"
                    } else {
                        "Gentle open → hook → fist pumps · zero pain, lubricate sheath"
                    },
                )

                // 2. Injured hand board check (ONLY if severity permits board load — skipped completely for acute full rupture!)
                if (sev.allowsBoardLoad) {
                    val checkPct = min(rehabPct * 0.70, when (sev.id) {
                        "full_rupture_reloading" -> 0.12
                        "partial_tear" -> 0.18
                        else -> 0.25
                    })
                    for (r in 1..2) {
                        addStep(
                            kind = "warmup",
                            blockLabel = "Rehab Check $r/2 · $injuredLbl",
                            gripType = "open_hand",
                            edgeMm = 20,
                            hand = injured,
                            hangSec = 15,
                            restSec = 20,
                            rawTargetKg = injuredMvc * checkPct,
                            bandHalfKg = 1.5,
                            cue = "${sev.rampSec}s slow ramp · open-hand check ≤ ${sev.progressMaxPain}/10$fingerTag$tapeTag",
                        )
                    }
                }

                // 3. Healthy hand progressive 1-arm ramp (55% -> 70% -> 80%)
                listOf(Triple(0.55, 7, 25), Triple(0.70, 6, 35), Triple(0.80, 5, 60)).forEachIndexed { idx, (mult, sec, rest) ->
                    addStep(
                        kind = "warmup",
                        blockLabel = "Healthy Ramp ${idx + 1}/3 · $healthyLbl",
                        gripType = if (idx == 0) "open_hand" else "half_crimp",
                        edgeMm = 20,
                        hand = healthy,
                        hangSec = sec,
                        restSec = rest,
                        rawTargetKg = min(bw * 0.95, healthyMvc * mult),
                        bandHalfKg = 2.5,
                        cue = "$healthyLbl warm-up · smooth ramp, pack shoulder",
                    )
                }

                // 4. Main Block tailored strictly by injury severity:
                val healthySets = if (meso.deload) 3 else 5
                if (!sev.allowsBoardLoad) {
                    // FULL RUPTURE (ACUTE WKS 1–6): 0 kg board load on injured hand!
                    // Healthy hand gets full Cross-Education Max (5×7s Half-Crimp + 2×7s Front-3 Drag, 105s PCr rest)
                    // paired with 2 gentle off-board tendon-glide blocks for the injured hand.
                    val dragSets = if (meso.deload) 1 else 2
                    for (i in 1..healthySets) {
                        addStep(
                            kind = "work",
                            blockLabel = "Healthy Max $i/$healthySets · $healthyLbl",
                            gripType = "half_crimp",
                            edgeMm = 20,
                            hand = healthy,
                            hangSec = 7,
                            restSec = if (i == 2 || i == 4) 30 else 105,
                            rawTargetKg = min(bw * 0.98, healthyMvc * healthyMult),
                            bandHalfKg = 2.5,
                            cue = "$healthyLbl cross-education max (preserves 8–15% $injuredLbl drive)",
                        )
                        if (i == 2 || i == 4) {
                            val glideIdx = if (i == 2) 1 else 2
                            addStep(
                                kind = "glide",
                                blockLabel = "Off-Board Glides $glideIdx/2 · $injuredLbl",
                                gripType = "tendon_glide",
                                edgeMm = 0,
                                hand = injured,
                                hangSec = 45,
                                restSec = 45,
                                rawTargetKg = 0.0,
                                cue = "$injuredLbl OFF-BOARD ONLY (splint on) · zero load on ruptured pulley",
                            )
                        }
                    }
                    for (d in 1..dragSets) {
                        addStep(
                            kind = "work",
                            blockLabel = "Healthy Drag $d/$dragSets · $healthyLbl",
                            gripType = "front3_drag",
                            edgeMm = 20,
                            hand = healthy,
                            hangSec = 7,
                            restSec = if (d == dragSets) 0 else 105,
                            rawTargetKg = min(bw * 0.95, healthyMvc * dragMult),
                            bandHalfKg = 2.5,
                            cue = "$healthyLbl Front-3 Drag · Index+Middle+Ring, drop pinky",
                        )
                    }
                } else {
                    // SLIGHT PAIN (Gr I) / PARTIAL TEAR (Gr II) / FULL RUPTURE RELOAD (Gr III–IV Wk 6+):
                    // Interleaved Cross-Education Healthy Max (5×7s @ 88%) + Severity-Capped Baar 3LD Open-Hand Rehab!
                    val rehabSets = if (meso.deload) min(3, sev.rehabSets) else sev.rehabSets
                    for (i in 1..healthySets) {
                        val hasRehabAfter = i <= rehabSets
                        val isFinal = i == healthySets && !hasRehabAfter
                        addStep(
                            kind = "work",
                            blockLabel = "Healthy Max $i/$healthySets · $healthyLbl",
                            gripType = "half_crimp",
                            edgeMm = 20,
                            hand = healthy,
                            hangSec = 7,
                            restSec = if (isFinal) 0 else if (hasRehabAfter) 35 else 105,
                            rawTargetKg = min(bw * 0.98, healthyMvc * healthyMult),
                            bandHalfKg = 2.5,
                            cue = "$healthyLbl heavy pull · cross-education protects $injuredLbl",
                        )
                        if (hasRehabAfter) {
                            val rehabLast = i == rehabSets && i == healthySets
                            val rehabLabelPrefix = when (sev.id) {
                                "full_rupture_reloading" -> "Rupture Reload"
                                "partial_tear" -> "Tear Rehab"
                                else -> "3LD Rehab"
                            }
                            addStep(
                                kind = "rehab",
                                blockLabel = "$rehabLabelPrefix $i/$rehabSets · $injuredLbl",
                                gripType = "open_hand",
                                edgeMm = 20,
                                hand = injured,
                                hangSec = 30,
                                restSec = if (rehabLast) 0 else 45,
                                rawTargetKg = injuredMvc * rehabPct,
                                bandHalfKg = max(1.0, roundHalf(injuredMvc * 0.04)),
                                cue = "${sev.rampSec}s slow ramp · open-hand ONLY (zero crimp)$tapeTag · pain ≤ ${sev.maxAcceptablePain}/10",
                            )
                        }
                    }
                }
            }

            else -> {
                // peak_test: full tendon warm-up before 100% MVC tests; strictly protects injured hand if configured!
                val mvc2 = ft.mvc2Hand20mmKg
                val hasInjured = ft.injuredHand == "left" || ft.injuredHand == "right"
                if (hasInjured) {
                    val healthy = if (ft.injuredHand == "left") "right" else "left"
                    val healthyLbl = if (healthy == "left") "Left" else "Right"
                    val healthyMvc = if (healthy == "left") ft.mvcLeft20mmKg else ft.mvcRight20mmKg
                    addStep(
                        kind = "glide",
                        blockLabel = "Tendon Glides",
                        gripType = "tendon_glide",
                        edgeMm = 0,
                        hand = "both",
                        hangSec = 60,
                        restSec = 10,
                        rawTargetKg = 0.0,
                        cue = "Gentle glides · injured hand excluded from Peak Test",
                    )
                    listOf(Triple(0.35, 10, 20), Triple(0.55, 8, 25), Triple(0.75, 5, 90)).forEachIndexed { idx, (mult, sec, rest) ->
                        addStep(
                            kind = "warmup",
                            blockLabel = "Warm-up ${idx + 1}/3 · $healthyLbl",
                            gripType = if (idx == 0) "open_hand" else "half_crimp",
                            edgeMm = 20,
                            hand = healthy,
                            hangSec = sec,
                            restSec = rest,
                            rawTargetKg = healthyMvc * mult,
                            bandHalfKg = 2.5,
                            cue = "$healthyLbl progressive warm-up before max test",
                        )
                    }
                } else {
                    addSharedTendonWarmup(mvc2, includeGlideSec = 60)
                    addStep(
                        kind = "warmup",
                        blockLabel = "Primer · 2-Hand",
                        gripType = "half_crimp",
                        edgeMm = 20,
                        hand = "both",
                        hangSec = 6,
                        restSec = 40,
                        rawTargetKg = min(bw * 0.85, mvc2 * 0.72),
                        bandHalfKg = 3.0,
                        cue = "Crisp 72% 2-hand recruitment primer",
                    )
                    addStep(
                        kind = "warmup",
                        blockLabel = "Primer · Left",
                        gripType = "half_crimp",
                        edgeMm = 20,
                        hand = "left",
                        hangSec = 5,
                        restSec = 30,
                        rawTargetKg = ft.mvcLeft20mmKg * 0.75,
                        bandHalfKg = 2.5,
                        cue = "75% Left primer before max test",
                    )
                    addStep(
                        kind = "warmup",
                        blockLabel = "Primer · Right",
                        gripType = "half_crimp",
                        edgeMm = 20,
                        hand = "right",
                        hangSec = 5,
                        restSec = 90,
                        rawTargetKg = ft.mvcRight20mmKg * 0.75,
                        bandHalfKg = 2.5,
                        cue = "75% Right primer · 90s reset before max tests",
                    )
                }

                // Max Tests (120s rest between tests for true peak force)
                val testLeft = ft.injuredHand != "left"
                val testRight = ft.injuredHand != "right"
                val testBoth = ft.injuredHand == "none"

                if (testLeft) {
                    addStep(
                        kind = "test",
                        blockLabel = "Max Test · Left",
                        gripType = "half_crimp",
                        edgeMm = 20,
                        hand = "left",
                        hangSec = 5,
                        restSec = if (testRight || testBoth) 120 else 0,
                        rawTargetKg = ft.mvcLeft20mmKg,
                        bandHalfKg = 3.0,
                        uncappedTop = true,
                        cue = "Feet on floor · 1s ramp → MAX 5s Left pull",
                    )
                }
                if (testRight) {
                    addStep(
                        kind = "test",
                        blockLabel = "Max Test · Right",
                        gripType = "half_crimp",
                        edgeMm = 20,
                        hand = "right",
                        hangSec = 5,
                        restSec = if (testBoth) 120 else 0,
                        rawTargetKg = ft.mvcRight20mmKg,
                        bandHalfKg = 3.0,
                        uncappedTop = true,
                        cue = "Feet on floor · 1s ramp → MAX 5s Right pull",
                    )
                }
                if (testBoth) {
                    addStep(
                        kind = "test",
                        blockLabel = "Max Test · 2-Hand",
                        gripType = "half_crimp",
                        edgeMm = 20,
                        hand = "both",
                        hangSec = 5,
                        restSec = 0,
                        rawTargetKg = min(if (ft.hasWeightBelt) 220.0 else bw, ft.mvc2Hand20mmKg),
                        bandHalfKg = 4.0,
                        uncappedTop = true,
                        cue = if (ft.hasWeightBelt) {
                            "1s ramp → MAX 5s 2-Hand (use belt if > BW)"
                        } else {
                            "1s ramp → MAX 5s 2-Hand (if BW-capped, L+R sets true ceiling)"
                        },
                    )
                }
            }
        }
        return proto to list
    }

    /**
     * Within-session pull-to-pull autoregulation (per-hand L/R independently):
     * - Learns from sustained Motherboard force (`meanKg`) on completed work sets (or final 80% 1-arm ramp).
     * - Never increases rehab, glide, or test intervals.
     * - Clamps upward jump to <= +10% per step for pulley safety, and autoregulates down on >7% fatigue drop.
     */
    fun autoregulateRemainingIntervals(
        intervals: List<HangboardInterval>,
        completedIndex: Int,
        isCalibrated1Arm: Boolean,
        isCalibrated2Hand: Boolean,
        bodyweightKg: Double,
        hasWeightBelt: Boolean,
    ): List<HangboardInterval> {
        val doneStep = intervals.getOrNull(completedIndex) ?: return intervals
        val mean = doneStep.meanKg ?: return intervals
        if (mean <= 5.0 || doneStep.kind == "glide" || doneStep.kind == "rehab" || doneStep.kind == "test") {
            return intervals
        }
        val isFinalRamp = doneStep.kind == "warmup" &&
            (doneStep.hand == "left" || doneStep.hand == "right") &&
            doneStep.blockLabel.contains("3/3")
        if (doneStep.kind != "work" && !isFinalRamp) return intervals

        val calibrated = if (doneStep.hand == "both") isCalibrated2Hand else isCalibrated1Arm
        val bw = bodyweightKg.coerceIn(40.0, 150.0)
        val handTag = when (doneStep.hand) {
            "left" -> "L"
            "right" -> "R"
            else -> "2H"
        }

        // Compute desired working target for matching subsequent work sets
        var nextWorkTarget: Double? = null
        var note = ""

        if (isFinalRamp) {
            // If final 80% ramp exceeded 88% target (especially when uncalibrated), project upward safely
            if (!calibrated && mean > doneStep.maxKg) {
                val projectedWork = roundHalf(min(doneStep.targetKg * 1.18, mean * 1.08))
                nextWorkTarget = projectedWork
                note = "$handTag auto-calibrated from ramp"
            }
        } else {
            val exceededTop = mean > doneStep.maxKg || (!calibrated && mean > doneStep.targetKg * 1.04)
            val fatigueDrop = mean < doneStep.minKg * 0.93
            if (exceededTop) {
                val bumped = roundHalf(min(doneStep.targetKg * 1.10, mean * 0.98))
                if (bumped > doneStep.targetKg + 0.4) {
                    nextWorkTarget = bumped
                    val delta = roundHalf(bumped - doneStep.targetKg)
                    note = "$handTag auto-tuned +${ScienceEngine.formatKgNumber(delta)} kg"
                }
            } else if (fatigueDrop) {
                val eased = roundHalf(max(doneStep.targetKg * 0.85, mean * 1.03))
                if (eased < doneStep.targetKg - 0.4) {
                    nextWorkTarget = eased
                    val delta = roundHalf(doneStep.targetKg - eased)
                    note = "$handTag eased -${ScienceEngine.formatKgNumber(delta)} kg (fatigue)"
                }
            }
        }

        val target = nextWorkTarget ?: return intervals
        val cappedTarget = when {
            doneStep.hand == "both" && !hasWeightBelt -> min(bw, target)
            doneStep.hand != "both" -> min(bw * 0.98, target)
            else -> target
        }

        return intervals.mapIndexed { idx, item ->
            if (idx <= completedIndex ||
                item.done ||
                item.kind != "work" ||
                item.hand != doneStep.hand ||
                item.gripType != doneStep.gripType ||
                item.edgeMm != doneStep.edgeMm
            ) {
                item
            } else {
                val half = max(2.0, roundHalf(cappedTarget * 0.07))
                val nextBelt = if (item.hand == "both" && hasWeightBelt && cappedTarget > bw) {
                    roundHalf(cappedTarget - bw)
                } else {
                    0.0
                }
                item.copy(
                    targetKg = cappedTarget,
                    minKg = max(4.0, roundHalf(cappedTarget - half)),
                    maxKg = if (item.uncappedTop) 999.0 else roundHalf(cappedTarget + half),
                    beltLoadKg = nextBelt,
                    autoTuneNote = note,
                )
            }
        }
    }

    /**
     * Pain traffic-light adaptation during Rehab L/R:
     * - Tags completed rehab interval with painScore (0..10).
     * - Triggers -15% ease whenever pain exceeds the severity tier's ceiling:
     *   - slight_pain (Grade I): pain >= 4/10
     *   - partial_tear (Grade II) & full_rupture_reloading (Grade III–IV): pain >= 3/10
     */
    fun adjustRehabForPain(
        intervals: List<HangboardInterval>,
        completedRehabIndex: Int,
        painScore: Int,
        injurySeverity: String = "slight_pain",
    ): List<HangboardInterval> {
        val cleanPain = painScore.coerceIn(0, 10)
        val step = intervals.getOrNull(completedRehabIndex) ?: return intervals
        if (step.kind != "rehab") return intervals
        val sev = getInjurySeveritySpec(injurySeverity)
        val shouldEase = cleanPain > sev.maxAcceptablePain
        return intervals.mapIndexed { idx, item ->
            when {
                idx == completedRehabIndex -> item.copy(painScore = cleanPain)
                idx > completedRehabIndex && !item.done && item.kind == "rehab" && shouldEase -> {
                    val lowered = max(3.0, roundHalf(item.targetKg * 0.85))
                    val half = max(1.0, roundHalf(lowered * 0.08))
                    item.copy(
                        targetKg = lowered,
                        minKg = max(2.0, roundHalf(lowered - half)),
                        maxKg = roundHalf(lowered + half),
                        autoTuneNote = "Rehab eased -15% (pain $cleanPain/10)",
                    )
                }
                else -> item
            }
        }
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
        val bw = state.athlete.bodyweightKg.coerceIn(40.0, 150.0)
        var ft = normalizeFingerTraining(state.athlete.fingerTraining, bw)
        val meso = ScienceEngine.getMesocyclePhase(state.athlete)

        var steppedUp = false
        val workDone = done.filter { it.kind == "work" || it.kind == "test" || it.kind == "rehab" }

        fun progressSingleHand(
            hand: String,
            currentMvc: Double,
            otherMvc: Double,
            currentStreak: Int,
            wasCalibrated: Boolean,
        ): Triple<Double, Int, Boolean> {
            val crimpDone = workDone.filter { it.kind == "work" && it.hand == hand && it.edgeMm == 20 && it.gripType == "half_crimp" }
            val expectedCrimp = completedSteps.count { it.kind == "work" && it.hand == hand && it.edgeMm == 20 && it.gripType == "half_crimp" }
            if (crimpDone.isEmpty()) return Triple(currentMvc, currentStreak, false)

            val bestPeak = crimpDone.mapNotNull { it.peakKg }.maxOrNull()
            val measuredMeans = crimpDone.mapNotNull { it.meanKg }
            val allMeasured = measuredMeans.size == crimpDone.size && measuredMeans.isNotEmpty()

            // Direct PR immediately raises MVC
            if (bestPeak != null && bestPeak > currentMvc) {
                return Triple(roundHalf(bestPeak), 0, true)
            }
            if (meso.deload || !allMeasured || ft.targetOffsetKg < -0.5) {
                return Triple(currentMvc, if (allMeasured) currentStreak else currentStreak, false)
            }

            // First calibrated measured session: estimate real 1-arm MVC from best sustained work pull (capped +15%)
            if (!wasCalibrated && crimpDone.size >= max(2, expectedCrimp - 1)) {
                val bestMean = measuredMeans.maxOrNull() ?: 0.0
                val estMvc = roundHalf(min(currentMvc * 1.15, bestMean / 0.88))
                if (estMvc > currentMvc + 0.4) {
                    return Triple(estMvc, 0, true)
                }
            }

            val hitZone = expectedCrimp > 0 &&
                crimpDone.size >= expectedCrimp &&
                crimpDone.all { (it.meanKg ?: 0.0) >= it.targetKg * 0.94 }
            val nextStreak = if (hitZone) currentStreak + 1 else 0
            if (nextStreak >= 2) {
                val diff = currentMvc - otherMvc
                val gain = if (diff >= 4.0) 0.5 else 1.5
                return Triple(roundHalf(currentMvc + gain), 0, true)
            }
            return Triple(currentMvc, nextStreak, false)
        }

        when (protocolId) {
            "peak_test" -> {
                val lPeak = done.firstOrNull { it.kind == "test" && it.hand == "left" }?.peakKg?.takeIf { it > 8.0 }
                val rPeak = done.firstOrNull { it.kind == "test" && it.hand == "right" }?.peakKg?.takeIf { it > 8.0 }
                val bothPeak = done.firstOrNull { it.kind == "test" && it.hand == "both" }?.peakKg?.takeIf { it > 10.0 }
                if (lPeak != null) ft = ft.copy(mvcLeft20mmKg = roundHalf(lPeak), calibrated1Arm = true)
                if (rPeak != null) ft = ft.copy(mvcRight20mmKg = roundHalf(rPeak), calibrated1Arm = true)
                if (bothPeak != null) {
                    // If bodyweight-capped without a weight belt, use bilateral L+R factor (0.92) to estimate true uncapped 2H MVC
                    val bilateralEst = if (!ft.hasWeightBelt && bothPeak >= bw * 0.97 && lPeak != null && rPeak != null) {
                        roundHalf((lPeak + rPeak) * 0.92)
                    } else {
                        0.0
                    }
                    val floorKeep = if (bothPeak >= bw * 0.97) ft.mvc2Hand20mmKg else 0.0
                    ft = ft.copy(mvc2Hand20mmKg = roundHalf(max(bothPeak, max(bilateralEst, floorKeep))), calibrated2Hand = true)
                }
                ft = ft.copy(lastMaxAt = nowMs)
            }

            "max_1arm" -> {
                val (nextL, nextSL, bumpedL) = progressSingleHand("left", ft.mvcLeft20mmKg, ft.mvcRight20mmKg, ft.streakLeft, ft.calibrated1Arm)
                val (nextR, nextSR, bumpedR) = progressSingleHand("right", ft.mvcRight20mmKg, ft.mvcLeft20mmKg, ft.streakRight, ft.calibrated1Arm)
                val anyMeasured = workDone.any { it.meanKg != null }
                steppedUp = bumpedL || bumpedR
                ft = ft.copy(
                    mvcLeft20mmKg = nextL,
                    mvcRight20mmKg = nextR,
                    calibrated1Arm = ft.calibrated1Arm || anyMeasured,
                    streakLeft = nextSL,
                    streakRight = nextSR,
                    streak1Arm = min(nextSL, nextSR),
                    lastMaxAt = nowMs,
                    lastMaxVariant = "max_1arm",
                )
            }

            "rehab_asymmetric" -> {
                val injured = if (ft.injuredHand == "left" || ft.injuredHand == "right") ft.injuredHand else "right"
                val healthy = if (injured == "left") "right" else "left"
                val anyMeasuredHealthy = workDone.any { it.kind == "work" && it.hand == healthy && it.meanKg != null }
                if (healthy == "left") {
                    val (nextL, nextSL, bumpedL) = progressSingleHand("left", ft.mvcLeft20mmKg, ft.mvcRight20mmKg, ft.streakLeft, ft.calibrated1Arm)
                    steppedUp = bumpedL
                    ft = ft.copy(mvcLeft20mmKg = nextL, streakLeft = nextSL, calibrated1Arm = ft.calibrated1Arm || anyMeasuredHealthy)
                } else {
                    val (nextR, nextSR, bumpedR) = progressSingleHand("right", ft.mvcRight20mmKg, ft.mvcLeft20mmKg, ft.streakRight, ft.calibrated1Arm)
                    steppedUp = bumpedR
                    ft = ft.copy(mvcRight20mmKg = nextR, streakRight = nextSR, calibrated1Arm = ft.calibrated1Arm || anyMeasuredHealthy)
                }

                // Severity-matched pain-guided rehab progression for the injured hand (NEVER jumps on pain!)
                val sev = getInjurySeveritySpec(ft.injurySeverity)
                val rehabDone = workDone.filter { it.kind == "rehab" }
                val maxPain = rehabDone.mapNotNull { it.painScore }.maxOrNull()
                val nextRehabPct = if (!sev.allowsBoardLoad) {
                    0.0
                } else {
                    when {
                        maxPain != null && maxPain > sev.maxAcceptablePain ->
                            (ft.rehabIntensityPct - 0.05).coerceAtLeast(sev.minPct)
                        !meso.deload && rehabDone.size >= min(3, sev.rehabSets) &&
                            (maxPain == null || maxPain <= sev.progressMaxPain) &&
                            rehabDone.all { it.meanKg == null || it.meanKg >= it.targetKg * 0.88 } ->
                            (ft.rehabIntensityPct + sev.stepPct).coerceAtMost(sev.maxPct)
                        else -> ft.rehabIntensityPct
                    }
                }
                ft = ft.copy(
                    rehabIntensityPct = nextRehabPct,
                    lastMaxAt = nowMs,
                    lastMaxVariant = "rehab_asymmetric",
                )
            }

            "max_2hand" -> {
                val work20 = workDone.filter { it.kind == "work" && it.edgeMm == 20 }
                val work14 = workDone.filter { it.kind == "work" && it.edgeMm == 14 }
                var bumpedByPr = false

                // Strictly isolate 20mm vs 14mm benchmarks (never mix 14mm pulls into 20mm MVC!)
                work20.mapNotNull { it.peakKg }.maxOrNull()?.takeIf { it > ft.mvc2Hand20mmKg }?.let {
                    ft = ft.copy(mvc2Hand20mmKg = roundHalf(it), calibrated2Hand = true)
                    bumpedByPr = true
                }
                work14.mapNotNull { it.peakKg }.maxOrNull()?.takeIf { it > ft.mvc2Hand14mmKg }?.let {
                    ft = ft.copy(mvc2Hand14mmKg = roundHalf(it))
                }

                if (!meso.deload) {
                    val expectedWork = completedSteps.count { it.kind == "work" }
                    val actualWork = workDone.filter { it.kind == "work" }
                    val hasMeasuredSensor = actualWork.isNotEmpty() && actualWork.all { it.meanKg != null }
                    val hitZone = expectedWork > 0 &&
                        actualWork.size >= expectedWork &&
                        hasMeasuredSensor &&
                        ft.targetOffsetKg >= -0.5 &&
                        actualWork.all { (it.meanKg ?: 0.0) >= it.targetKg * 0.94 }
                    val nextStreak = if (hitZone) ft.streak2Hand + 1 else 0
                    if (nextStreak >= 2 && !bumpedByPr) {
                        if (work14.isNotEmpty() && work20.isEmpty()) {
                            val base14 = ft.mvc2Hand14mmKg.takeIf { it > 10.0 } ?: (ft.mvc2Hand20mmKg * 0.80)
                            ft = ft.copy(mvc2Hand14mmKg = roundHalf(base14 + 2.0), streak2Hand = 0)
                        } else {
                            ft = ft.copy(mvc2Hand20mmKg = roundHalf(ft.mvc2Hand20mmKg + 2.5), streak2Hand = 0)
                        }
                        steppedUp = true
                    } else {
                        ft = ft.copy(streak2Hand = if (bumpedByPr) 0 else nextStreak)
                    }
                }
                ft = ft.copy(lastMaxAt = nowMs, lastMaxVariant = "max_2hand")
            }

            else -> {
                ft = ft.copy(lastSubmaxAt = nowMs)
            }
        }

        // Log peak force strictly from work/test/rehab intervals (excludes glides & warm-up spikes)
        val peakSource = workDone.ifEmpty { done.filter { it.kind != "glide" } }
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
