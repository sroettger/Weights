package com.tsuro.weights.ui.screens

import android.app.Activity
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.tsuro.weights.domain.CollagenStatus
import com.tsuro.weights.domain.FingerRecommendation
import com.tsuro.weights.domain.HangboardEngine
import com.tsuro.weights.domain.HangboardInterval
import com.tsuro.weights.domain.HangboardProtocolSpec
import com.tsuro.weights.domain.ScienceEngine
import com.tsuro.weights.hardware.MotherboardSnapshot
import com.tsuro.weights.model.FingerTrainingState
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.ui.WeightsViewModel
import com.tsuro.weights.ui.theme.LocalDeckColors
import com.tsuro.weights.ui.theme.StationDeckColors
import com.tsuro.weights.ui.theme.TabularMonoStyle
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.roundToInt

private fun gripAccentColor(step: HangboardInterval?, c: StationDeckColors): Color {
    if (step == null) return c.accent
    if (step.kind == "rehab") return c.teal
    if (step.kind == "glide") return c.success
    return when (step.gripType) {
        "front3_drag" -> if (c.isDark) Color(0xFF22D3EE) else Color(0xFF0284C7)
        "open_hand" -> c.teal
        "tendon_glide" -> c.success
        else -> if (c.isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
    }
}

private fun formatForceVal(kg: Double, unit: String): String {
    val value = if (unit == "lb") kg * 2.20462 else kg
    return ScienceEngine.formatKgNumber(value)
}

private fun formatForceWithUnit(kg: Double, unit: String): String =
    "${formatForceVal(kg, unit)} ${if (unit == "lb") "lb" else "kg"}"

@Composable
fun HangboardCoachScreen(
    fromSettings: Boolean,
    state: WeightsState,
    viewModel: WeightsViewModel,
    onRequestBlePermissionAndConnect: () -> Unit,
) {
    val c = LocalDeckColors.current
    val unit = state.settings.unit
    val ft = remember(state.athlete.fingerTraining, state.athlete.bodyweightKg) {
        HangboardEngine.normalizeFingerTraining(state.athlete.fingerTraining, state.athlete.bodyweightKg)
    }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var confirmDiscardExit by remember { mutableStateOf(false) }
    var showRehabDialog by remember { mutableStateOf(false) }

    val closeScreenNow: () -> Unit = { viewModel.closeModal() }

    // Immersive full-bleed landscape when clipped into the Beastmaker mount
    DisposableEffect(isLandscape) {
        val window = (context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (isLandscape) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.motherboardBle.setLed("off") }
    }

    val mb by viewModel.motherboard.collectAsState()
    val rec = remember(state.athlete) { HangboardEngine.recommendFingerProtocol(state.athlete) }
    var selectedProtoId by rememberSaveable { mutableStateOf(rec.protocolId) }
    var pendingProtoSwitchId by remember { mutableStateOf<String?>(null) }
    var showDemoSlider by rememberSaveable { mutableStateOf(false) }

    // Key plan regeneration cleanly on protocol + injury/belt config (not mid-session auto-tunes!)
    val planKey = remember(selectedProtoId, ft.injuredHand, ft.injuredFinger, ft.injurySeverity, ft.hasWeightBelt, ft.rehabIntensityPct) {
        "$selectedProtoId|${ft.injuredHand}|${ft.injuredFinger}|${ft.injurySeverity}|${ft.hasWeightBelt}|${ft.rehabIntensityPct}"
    }
    val (proto, basePlan) = remember(state.athlete, selectedProtoId) {
        HangboardEngine.buildHangboardPlan(state.athlete, selectedProtoId)
    }
    var intervals by remember(planKey) { mutableStateOf(basePlan) }
    var stepIdx by rememberSaveable(planKey) { mutableIntStateOf(0) }
    var phase by rememberSaveable(planKey) { mutableStateOf("idle") } // "idle" | "prep" | "hang" | "rest" | "done"
    var remainingSec by rememberSaveable(planKey) { mutableIntStateOf(0) }
    var pausedPhase by rememberSaveable(planKey) { mutableStateOf<String?>(null) }
    var pausedRemainingSec by rememberSaveable(planKey) { mutableIntStateOf(0) }
    var repPeakKg by remember { mutableDoubleStateOf(0.0) }
    var repSamplesSum by remember { mutableDoubleStateOf(0.0) }
    var repSamplesCount by remember { mutableIntStateOf(0) }
    var lastCompletedIdx by remember(planKey) { mutableIntStateOf(-1) }

    val onRequestClose: () -> Unit = {
        if (intervals.any { it.done } && phase != "done") {
            confirmDiscardExit = true
        } else {
            closeScreenNow()
        }
    }
    BackHandler(onBack = onRequestClose)

    // Apply -1/+1 kg target offset nudges without clobbering completed reps or live auto-tune notes
    LaunchedEffect(ft.targetOffsetKg) {
        if (intervals.size == basePlan.size) {
            intervals = intervals.mapIndexed { idx, existing ->
                val updated = basePlan.getOrNull(idx) ?: return@mapIndexed existing
                if (existing.done || existing.autoTuneNote.isNotBlank()) {
                    existing
                } else {
                    existing.copy(
                        targetKg = updated.targetKg,
                        minKg = updated.minKg,
                        maxKg = updated.maxKg,
                        beltLoadKg = updated.beltLoadKg,
                    )
                }
            }
        }
    }

    val currentStep = intervals.getOrNull(stepIdx)
    val prevStep = if (lastCompletedIdx >= 0) intervals.getOrNull(lastCompletedIdx) else null
    val firstMainIdx = remember(intervals) {
        intervals.indexOfFirst { it.kind == "work" || it.kind == "rehab" || it.kind == "test" }
    }
    val canSkipWarmup = currentStep != null &&
        (currentStep.kind == "glide" || currentStep.kind == "warmup") &&
        firstMainIdx > stepIdx &&
        phase != "done"

    // Sample live force & drive Motherboard onboard Green / Orange / Red LEDs while pulling
    LaunchedEffect(mb.totalKg, phase, currentStep) {
        if (phase == "hang" && currentStep != null && currentStep.edgeMm > 0) {
            if (mb.totalKg > 0.5) {
                repPeakKg = max(repPeakKg, mb.totalKg)
                repSamplesSum += mb.totalKg
                repSamplesCount += 1
            }
            if (mb.status == "connected") {
                val led = when {
                    !currentStep.uncappedTop && mb.totalKg > currentStep.maxKg -> "red"
                    mb.totalKg >= currentStep.minKg -> "green"
                    else -> "orange"
                }
                viewModel.motherboardBle.setLed(led)
            }
        } else if (mb.status == "connected") {
            viewModel.motherboardBle.setLed("off")
        }
    }

    // Auto-start hang on sustained pull (>= 180ms debounce). Disabled on off-board tendon glides (edgeMm == 0).
    val autoTriggerKg = currentStep?.takeIf { it.edgeMm > 0 }?.let { max(6.0, it.minKg * 0.55) } ?: Double.MAX_VALUE
    val isAboveTrigger = (phase == "idle" || phase == "prep") &&
        currentStep != null &&
        currentStep.edgeMm > 0 &&
        mb.status != "disconnected" &&
        mb.totalKg >= autoTriggerKg

    LaunchedEffect(isAboveTrigger, phase, currentStep?.index, mb.status) {
        if (isAboveTrigger && currentStep != null) {
            delay(180L)
            val liveForce = viewModel.motherboard.value.totalKg
            if ((phase == "idle" || phase == "prep") && liveForce >= autoTriggerKg) {
                pausedPhase = null
                pausedRemainingSec = 0
                repPeakKg = liveForce
                repSamplesSum = liveForce
                repSamplesCount = 1
                viewModel.soundAndHaptics.playSetLogged(state.settings.sound)
                phase = "hang"
                remainingSec = currentStep.hangSec
            }
        }
    }

    // 1s Interval Timer Loop + Immediate Pull-to-Pull Autoregulation on Hang Completion
    LaunchedEffect(phase, stepIdx) {
        while (phase == "prep" || phase == "hang" || phase == "rest") {
            delay(1000L)
            val next = remainingSec - 1
            if (next in 1..3) {
                viewModel.soundAndHaptics.playCountdownTick(state.settings.sound)
            }
            if (next > 0) {
                remainingSec = next
            } else {
                when (phase) {
                    "prep" -> {
                        val st = intervals.getOrNull(stepIdx) ?: break
                        repPeakKg = 0.0
                        repSamplesSum = 0.0
                        repSamplesCount = 0
                        viewModel.soundAndHaptics.playSetLogged(state.settings.sound)
                        phase = "hang"
                        remainingSec = st.hangSec
                    }
                    "hang" -> {
                        val st = intervals.getOrNull(stepIdx) ?: break
                        viewModel.motherboardBle.setLed("off")
                        val mean = if (st.edgeMm > 0 && repSamplesCount > 0) repSamplesSum / repSamplesCount else null
                        val peak = if (st.edgeMm > 0 && repPeakKg > 0.0) repPeakKg else null
                        val withDone = intervals.toMutableList().also {
                            it[stepIdx] = st.copy(done = true, peakKg = peak, meanKg = mean)
                        }
                        // Learn pull-to-pull from live Motherboard force (L & R independently!)
                        val updated = HangboardEngine.autoregulateRemainingIntervals(
                            intervals = withDone,
                            completedIndex = stepIdx,
                            isCalibrated1Arm = ft.calibrated1Arm,
                            isCalibrated2Hand = ft.calibrated2Hand,
                            bodyweightKg = state.athlete.bodyweightKg,
                            hasWeightBelt = ft.hasWeightBelt,
                        )
                        intervals = updated
                        lastCompletedIdx = stepIdx

                        if (stepIdx < updated.lastIndex) {
                            val nextIdx = stepIdx + 1
                            val nextStep = updated[nextIdx]
                            val switching = st.gripType != nextStep.gripType ||
                                st.edgeMm != nextStep.edgeMm ||
                                st.hand != nextStep.hand
                            if (switching) {
                                viewModel.soundAndHaptics.playGripSwitchAlert(state.settings.sound)
                            } else {
                                viewModel.soundAndHaptics.playRestComplete(
                                    soundEnabled = state.settings.sound,
                                    stationTitle = nextStep.blockLabel,
                                    showBackgroundAlert = false,
                                )
                            }
                            stepIdx = nextIdx
                            if (st.restSec > 0) {
                                phase = "rest"
                                remainingSec = st.restSec
                            } else {
                                phase = "prep"
                                remainingSec = 3
                            }
                        } else {
                            viewModel.soundAndHaptics.playRestComplete(
                                soundEnabled = state.settings.sound,
                                stationTitle = st.blockLabel,
                                showBackgroundAlert = false,
                            )
                            phase = "done"
                            remainingSec = 0
                        }
                    }
                    "rest" -> {
                        if (stepIdx <= intervals.lastIndex) {
                            phase = "prep"
                            remainingSec = 3
                        } else {
                            phase = "done"
                        }
                    }
                }
            }
        }
    }

    // Crisp switch alert when changing grip, hold edge, or hand
    val switchBanner = remember(stepIdx, phase, intervals) {
        val cur = intervals.getOrNull(stepIdx)
        val prev = if (stepIdx > 0) intervals.getOrNull(stepIdx - 1) else null
        if (cur == null || prev == null || phase == "hang" || phase == "done") {
            null
        } else {
            when {
                prev.gripType != cur.gripType -> {
                    val detail = if (cur.gripType == "front3_drag") " · DROP PINKY" else ""
                    "⇄ ${cur.gripTitle}$detail"
                }
                prev.edgeMm != cur.edgeMm -> "⇄ ${cur.holdLabel.uppercase()}"
                prev.hand != cur.hand -> {
                    val handLbl = when (cur.hand) {
                        "left" -> "LEFT HAND"
                        "right" -> "RIGHT HAND"
                        else -> "BOTH HANDS"
                    }
                    "⇄ SWITCH TO $handLbl"
                }
                else -> null
            }
        }
    }

    val onRequestSelectProto: (String) -> Unit = { protoId ->
        if (protoId != selectedProtoId) {
            if (intervals.any { it.done } && phase != "done") {
                pendingProtoSwitchId = protoId
            } else {
                selectedProtoId = protoId
                if (protoId == "rehab_asymmetric" && ft.injuredHand == "none") {
                    showRehabDialog = true
                }
            }
        }
    }
    val onStartOrResume: () -> Unit = {
        val resumePhase = pausedPhase
        val resumeSec = pausedRemainingSec
        if (phase == "idle" && resumePhase != null && resumeSec > 0) {
            pausedPhase = null
            pausedRemainingSec = 0
            phase = resumePhase
            remainingSec = resumeSec
        } else {
            pausedPhase = null
            pausedRemainingSec = 0
            // Tendon glides start immediately without 3s hangboard prep
            if (currentStep?.edgeMm == 0) {
                phase = "hang"
                remainingSec = currentStep.hangSec
            } else {
                phase = "prep"
                remainingSec = 3
            }
        }
    }
    val onPause: () -> Unit = {
        viewModel.motherboardBle.setLed("off")
        if (phase == "rest" || phase == "hang" || phase == "prep") {
            pausedPhase = phase
            pausedRemainingSec = remainingSec.coerceAtLeast(1)
        }
        phase = "idle"
    }
    val onSkipCurrentRep: () -> Unit = {
        viewModel.motherboardBle.setLed("off")
        pausedPhase = null
        pausedRemainingSec = 0
        if (stepIdx < intervals.lastIndex) {
            stepIdx += 1
            phase = if (phase == "idle") "idle" else "prep"
            remainingSec = if (phase == "prep") 3 else 0
        } else {
            phase = "done"
            remainingSec = 0
        }
    }
    val onSkipWarmup: () -> Unit = {
        if (firstMainIdx > stepIdx) {
            viewModel.motherboardBle.setLed("off")
            pausedPhase = null
            pausedRemainingSec = 0
            stepIdx = firstMainIdx
            phase = "idle"
            remainingSec = 0
        }
    }
    val onSelectStep: (Int) -> Unit = { idx ->
        viewModel.motherboardBle.setLed("off")
        pausedPhase = null
        pausedRemainingSec = 0
        stepIdx = idx
        phase = "idle"
        remainingSec = 0
    }
    val onLogRehabPain: (Int) -> Unit = { painScore ->
        if (lastCompletedIdx >= 0) {
            intervals = HangboardEngine.adjustRehabForPain(intervals, lastCompletedIdx, painScore, ft.injurySeverity)
        }
    }

    if (confirmDiscardExit) {
        AlertDialog(
            onDismissRequest = { confirmDiscardExit = false },
            containerColor = c.surface1,
            title = { Text("Discard unsaved session?", color = c.text, fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    text = "${intervals.count { it.done }} completed interval(s) in ${proto.shortLabel} haven't been saved yet.",
                    color = c.textSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscardExit = false
                        closeScreenNow()
                    },
                ) { Text("Discard & Close", color = c.danger, fontWeight = FontWeight.ExtraBold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscardExit = false }) {
                    Text("Keep Training", color = c.textSecondary)
                }
            },
        )
    }

    if (pendingProtoSwitchId != null) {
        val targetProto = HangboardEngine.PROTOCOLS[pendingProtoSwitchId]
        AlertDialog(
            onDismissRequest = { pendingProtoSwitchId = null },
            containerColor = c.surface1,
            title = { Text("Switch protocol?", color = c.text, fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    text = "Switching to ${targetProto?.shortLabel ?: "another protocol"} will discard ${intervals.count { it.done }} unsaved interval(s).",
                    color = c.textSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val nextId = pendingProtoSwitchId
                        pendingProtoSwitchId = null
                        if (nextId != null) {
                            selectedProtoId = nextId
                            if (nextId == "rehab_asymmetric" && ft.injuredHand == "none") {
                                showRehabDialog = true
                            }
                        }
                    },
                ) { Text("Switch", color = c.danger, fontWeight = FontWeight.ExtraBold) }
            },
            dismissButton = {
                TextButton(onClick = { pendingProtoSwitchId = null }) {
                    Text("Keep Session", color = c.textSecondary)
                }
            },
        )
    }

    if (showRehabDialog) {
        FingerRehabConfigDialog(
            ft = ft,
            onDismiss = { showRehabDialog = false },
            onSave = { hand, finger, severity, pct ->
                showRehabDialog = false
                viewModel.setFingerInjuryConfig(hand, finger, severity, pct)
                if (hand != "none" && !intervals.any { it.done }) {
                    selectedProtoId = "rehab_asymmetric"
                } else if (hand == "none" && selectedProtoId == "rehab_asymmetric" && !intervals.any { it.done }) {
                    selectedProtoId = "max_1arm"
                }
            },
        )
    }

    val showPainPrompt = phase == "rest" && prevStep?.kind == "rehab"

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = c.bg,
        contentColor = c.text,
    ) {
        if (isLandscape) {
            HangboardLandscapeCockpit(
                fromSettings = fromSettings,
                unit = unit,
                ft = ft,
                bodyweightKg = state.athlete.bodyweightKg,
                proto = proto,
                rec = rec,
                selectedProtoId = selectedProtoId,
                onSelectProto = onRequestSelectProto,
                onOpenRehabConfig = { showRehabDialog = true },
                onToggleWeightBelt = { viewModel.setHangboardWeightBelt(!ft.hasWeightBelt) },
                intervals = intervals,
                stepIdx = stepIdx,
                currentStep = currentStep,
                phase = phase,
                pausedPhase = pausedPhase,
                pausedRemainingSec = pausedRemainingSec,
                remainingSec = remainingSec,
                switchBanner = switchBanner,
                canSkipWarmup = canSkipWarmup,
                onSkipWarmup = onSkipWarmup,
                showPainPrompt = showPainPrompt,
                loggedPainScore = prevStep?.painScore,
                onLogRehabPain = onLogRehabPain,
                mb = mb,
                showDemoSlider = showDemoSlider,
                onToggleDemoSlider = {
                    val next = !showDemoSlider
                    showDemoSlider = next
                    if (!next && mb.status == "simulating") viewModel.motherboardBle.disconnect()
                },
                onSimulatedForce = { viewModel.motherboardBle.setSimulatedForce(it) },
                onConnectOrDisconnectBle = {
                    if (mb.status == "connected" || mb.status == "simulating") {
                        viewModel.motherboardBle.disconnect()
                    } else {
                        onRequestBlePermissionAndConnect()
                    }
                },
                onZeroTare = { viewModel.motherboardBle.zeroTare() },
                onNudgeOffset = { viewModel.nudgeHangboardTargetOffset(it) },
                onSelectStep = onSelectStep,
                onStartPrep = onStartOrResume,
                onPause = onPause,
                onSkipCurrentRep = onSkipCurrentRep,
                onSaveSession = { viewModel.saveHangboardSession(proto.id, intervals) },
                onClose = onRequestClose,
            )
        } else {
            HangboardPortraitFullScreen(
                fromSettings = fromSettings,
                unit = unit,
                ft = ft,
                bodyweightKg = state.athlete.bodyweightKg,
                proto = proto,
                rec = rec,
                selectedProtoId = selectedProtoId,
                onSelectProto = onRequestSelectProto,
                onOpenRehabConfig = { showRehabDialog = true },
                onToggleWeightBelt = { viewModel.setHangboardWeightBelt(!ft.hasWeightBelt) },
                intervals = intervals,
                stepIdx = stepIdx,
                currentStep = currentStep,
                phase = phase,
                pausedPhase = pausedPhase,
                pausedRemainingSec = pausedRemainingSec,
                remainingSec = remainingSec,
                switchBanner = switchBanner,
                canSkipWarmup = canSkipWarmup,
                onSkipWarmup = onSkipWarmup,
                showPainPrompt = showPainPrompt,
                loggedPainScore = prevStep?.painScore,
                onLogRehabPain = onLogRehabPain,
                mb = mb,
                showDemoSlider = showDemoSlider,
                onToggleDemoSlider = {
                    val next = !showDemoSlider
                    showDemoSlider = next
                    if (!next && mb.status == "simulating") viewModel.motherboardBle.disconnect()
                },
                onSimulatedForce = { viewModel.motherboardBle.setSimulatedForce(it) },
                onConnectOrDisconnectBle = {
                    if (mb.status == "connected" || mb.status == "simulating") {
                        viewModel.motherboardBle.disconnect()
                    } else {
                        onRequestBlePermissionAndConnect()
                    }
                },
                onZeroTare = { viewModel.motherboardBle.zeroTare() },
                onNudgeOffset = { viewModel.nudgeHangboardTargetOffset(it) },
                onSelectStep = onSelectStep,
                onStartPrep = onStartOrResume,
                onPause = onPause,
                onSkipCurrentRep = onSkipCurrentRep,
                onSaveSession = { viewModel.saveHangboardSession(proto.id, intervals) },
                onClose = onRequestClose,
            )
        }
    }
}

// ============================================================================
// CLEAN LANDSCAPE COCKPIT (Beastmaker 2000 Mount)
// ============================================================================

@Composable
private fun HangboardLandscapeCockpit(
    fromSettings: Boolean,
    unit: String,
    ft: FingerTrainingState,
    bodyweightKg: Double,
    proto: HangboardProtocolSpec,
    rec: FingerRecommendation,
    selectedProtoId: String,
    onSelectProto: (String) -> Unit,
    onOpenRehabConfig: () -> Unit,
    onToggleWeightBelt: () -> Unit,
    intervals: List<HangboardInterval>,
    stepIdx: Int,
    currentStep: HangboardInterval?,
    phase: String,
    pausedPhase: String?,
    pausedRemainingSec: Int,
    remainingSec: Int,
    switchBanner: String?,
    canSkipWarmup: Boolean,
    onSkipWarmup: () -> Unit,
    showPainPrompt: Boolean,
    loggedPainScore: Int?,
    onLogRehabPain: (Int) -> Unit,
    mb: MotherboardSnapshot,
    showDemoSlider: Boolean,
    onToggleDemoSlider: () -> Unit,
    onSimulatedForce: (Double) -> Unit,
    onConnectOrDisconnectBle: () -> Unit,
    onZeroTare: () -> Unit,
    onNudgeOffset: (Double) -> Unit,
    onSelectStep: (Int) -> Unit,
    onStartPrep: () -> Unit,
    onPause: () -> Unit,
    onSkipCurrentRep: () -> Unit,
    onSaveSession: () -> Unit,
    onClose: () -> Unit,
) {
    val c = LocalDeckColors.current
    val gripColor = gripAccentColor(currentStep, c)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .displayCutoutPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Ultra-clean Top Bar: Close | Protocol Chips | Rehab Pill | Motherboard BLE
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = c.surface2,
                border = BorderStroke(1.dp, c.borderStrong),
                modifier = Modifier.clickable(onClick = onClose),
            ) {
                Text(
                    text = if (fromSettings) "‹ Back" else "✕",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.text,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HangboardEngine.PROTOCOLS.values.forEach { p ->
                    val selected = selectedProtoId == p.id
                    val star = if (p.id == rec.protocolId) "★ " else ""
                    Surface(
                        shape = CircleShape,
                        color = if (selected) c.accentSoft else c.surface2,
                        border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                        modifier = Modifier.clickable { onSelectProto(p.id) },
                    ) {
                        Text(
                            text = "$star${p.shortLabel}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) c.accent else c.textSecondary,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            RehabQuickPill(ft = ft, onClick = onOpenRehabConfig)

            MotherboardCompactControls(
                unit = unit,
                mb = mb,
                showDemoSlider = showDemoSlider,
                onToggleDemoSlider = onToggleDemoSlider,
                onZeroTare = onZeroTare,
                onConnectOrDisconnectBle = onConnectOrDisconnectBle,
            )
        }

        if (mb.errorMessage.isNotBlank()) {
            Text(
                text = mb.errorMessage,
                fontSize = 11.sp,
                color = c.warning,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Clean 2-Column Cockpit: Left = Unified Grip & BM2000 Card | Right = Timer, Force & Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(0.47f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (switchBanner != null) {
                    GripSwitchAlertBanner(text = switchBanner, accentColor = gripColor)
                }

                if (currentStep != null && phase != "done") {
                    UnifiedGripAndBoardCard(
                        step = currentStep,
                        ft = ft,
                        gripColor = gripColor,
                        compact = true,
                    )
                } else {
                    SessionCompleteSummaryCard(proto = proto, intervals = intervals, unit = unit)
                }
            }

            Column(
                modifier = Modifier
                    .weight(0.53f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StepProgressHeaderRow(
                    intervals = intervals,
                    stepIdx = stepIdx,
                    currentStep = currentStep,
                    phase = phase,
                    collagen = rec.collagen,
                    canSkipWarmup = canSkipWarmup,
                    onSkipWarmup = onSkipWarmup,
                    gripColor = gripColor,
                    onSelectStep = onSelectStep,
                )

                if (currentStep != null && phase != "done") {
                    TimerAndForceCockpitCard(
                        unit = unit,
                        protoId = proto.id,
                        ft = ft,
                        bodyweightKg = bodyweightKg,
                        step = currentStep,
                        phase = phase,
                        pausedPhase = pausedPhase,
                        pausedRemainingSec = pausedRemainingSec,
                        remainingSec = remainingSec,
                        showPainPrompt = showPainPrompt,
                        loggedPainScore = loggedPainScore,
                        onLogRehabPain = onLogRehabPain,
                        onToggleWeightBelt = onToggleWeightBelt,
                        mb = mb,
                        gripColor = gripColor,
                        showDemoSlider = showDemoSlider,
                        onSimulatedForce = onSimulatedForce,
                        onNudgeOffset = onNudgeOffset,
                        landscape = true,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }

                HangboardActionButtonsRow(
                    phase = phase,
                    pausedPhase = pausedPhase,
                    pausedRemainingSec = pausedRemainingSec,
                    intervals = intervals,
                    onStartPrep = onStartPrep,
                    onPause = onPause,
                    onSkipCurrentRep = onSkipCurrentRep,
                    onSaveSession = onSaveSession,
                )
            }
        }
    }
}

// ============================================================================
// CLEAN FULL-SCREEN PORTRAIT LAYOUT
// ============================================================================

@Composable
private fun HangboardPortraitFullScreen(
    fromSettings: Boolean,
    unit: String,
    ft: FingerTrainingState,
    bodyweightKg: Double,
    proto: HangboardProtocolSpec,
    rec: FingerRecommendation,
    selectedProtoId: String,
    onSelectProto: (String) -> Unit,
    onOpenRehabConfig: () -> Unit,
    onToggleWeightBelt: () -> Unit,
    intervals: List<HangboardInterval>,
    stepIdx: Int,
    currentStep: HangboardInterval?,
    phase: String,
    pausedPhase: String?,
    pausedRemainingSec: Int,
    remainingSec: Int,
    switchBanner: String?,
    canSkipWarmup: Boolean,
    onSkipWarmup: () -> Unit,
    showPainPrompt: Boolean,
    loggedPainScore: Int?,
    onLogRehabPain: (Int) -> Unit,
    mb: MotherboardSnapshot,
    showDemoSlider: Boolean,
    onToggleDemoSlider: () -> Unit,
    onSimulatedForce: (Double) -> Unit,
    onConnectOrDisconnectBle: () -> Unit,
    onZeroTare: () -> Unit,
    onNudgeOffset: (Double) -> Unit,
    onSelectStep: (Int) -> Unit,
    onStartPrep: () -> Unit,
    onPause: () -> Unit,
    onSkipCurrentRep: () -> Unit,
    onSaveSession: () -> Unit,
    onClose: () -> Unit,
) {
    val c = LocalDeckColors.current
    val gripColor = gripAccentColor(currentStep, c)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Portrait Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = c.surface2,
                border = BorderStroke(1.dp, c.borderStrong),
                modifier = Modifier.clickable(onClick = onClose),
            ) {
                Text(
                    text = if (fromSettings) "‹ Back" else "✕ Close",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.text,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Text(
                text = "BM2000",
                fontWeight = FontWeight.Black,
                fontSize = 15.sp,
                color = c.text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            RehabQuickPill(ft = ft, onClick = onOpenRehabConfig)
            MotherboardCompactControls(
                unit = unit,
                mb = mb,
                showDemoSlider = showDemoSlider,
                onToggleDemoSlider = onToggleDemoSlider,
                onZeroTare = onZeroTare,
                onConnectOrDisconnectBle = onConnectOrDisconnectBle,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Protocol Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                HangboardEngine.PROTOCOLS.values.forEach { p ->
                    val selected = selectedProtoId == p.id
                    val star = if (p.id == rec.protocolId) "★ " else ""
                    Surface(
                        shape = CircleShape,
                        color = if (selected) c.accentSoft else c.surface2,
                        border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                        modifier = Modifier.clickable { onSelectProto(p.id) },
                    ) {
                        Text(
                            text = "$star${p.shortLabel}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) c.accent else c.textSecondary,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // Single concise status line
            Text(
                text = if (rec.collagen.ready) {
                    "✓ ${rec.reason}"
                } else {
                    "⏳ ${rec.collagen.hoursRemaining}h to 6h collagen reset · ${rec.reason}"
                },
                fontSize = 11.sp,
                color = if (rec.collagen.ready) c.success else c.warning,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
            )

            StepProgressHeaderRow(
                intervals = intervals,
                stepIdx = stepIdx,
                currentStep = currentStep,
                phase = phase,
                collagen = null,
                canSkipWarmup = canSkipWarmup,
                onSkipWarmup = onSkipWarmup,
                gripColor = gripColor,
                onSelectStep = onSelectStep,
            )

            if (switchBanner != null) {
                GripSwitchAlertBanner(text = switchBanner, accentColor = gripColor)
            }

            if (currentStep != null && phase != "done") {
                UnifiedGripAndBoardCard(
                    step = currentStep,
                    ft = ft,
                    gripColor = gripColor,
                    compact = false,
                )

                TimerAndForceCockpitCard(
                    unit = unit,
                    protoId = proto.id,
                    ft = ft,
                    bodyweightKg = bodyweightKg,
                    step = currentStep,
                    phase = phase,
                    pausedPhase = pausedPhase,
                    pausedRemainingSec = pausedRemainingSec,
                    remainingSec = remainingSec,
                    showPainPrompt = showPainPrompt,
                    loggedPainScore = loggedPainScore,
                    onLogRehabPain = onLogRehabPain,
                    onToggleWeightBelt = onToggleWeightBelt,
                    mb = mb,
                    gripColor = gripColor,
                    showDemoSlider = showDemoSlider,
                    onSimulatedForce = onSimulatedForce,
                    onNudgeOffset = onNudgeOffset,
                    landscape = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                SessionCompleteSummaryCard(proto = proto, intervals = intervals, unit = unit)
            }

            if (mb.errorMessage.isNotBlank()) {
                Text(mb.errorMessage, fontSize = 11.sp, color = c.warning)
            }
        }

        HangboardActionButtonsRow(
            phase = phase,
            pausedPhase = pausedPhase,
            pausedRemainingSec = pausedRemainingSec,
            intervals = intervals,
            onStartPrep = onStartPrep,
            onPause = onPause,
            onSkipCurrentRep = onSkipCurrentRep,
            onSaveSession = onSaveSession,
        )
    }
}

// ============================================================================
// SHARED CLEAN BUILDING BLOCKS
// ============================================================================

@Composable
private fun RehabQuickPill(
    ft: FingerTrainingState,
    onClick: () -> Unit,
) {
    val c = LocalDeckColors.current
    val active = ft.injuredHand != "none"
    val sev = HangboardEngine.getInjurySeveritySpec(ft.injurySeverity)
    val tint = when {
        !active -> c.textSecondary
        !sev.allowsBoardLoad -> c.danger
        ft.injurySeverity == "full_rupture_reloading" || ft.injurySeverity == "partial_tear" -> c.warning
        else -> c.teal
    }
    val label = if (active) {
        val h = if (ft.injuredHand == "left") "L" else "R"
        val f = if (ft.injuredFinger != "none") "·${ft.injuredFinger.take(3).replaceFirstChar { it.uppercase() }}" else ""
        if (!sev.allowsBoardLoad) {
            "🩹 $h$f 0kg"
        } else {
            "🩹 $h$f ${(ft.rehabIntensityPct * 100).roundToInt()}%"
        }
    } else {
        "🩹 Rehab"
    }
    Surface(
        shape = CircleShape,
        color = if (active) tint.copy(alpha = 0.16f) else c.surface2,
        border = BorderStroke(1.dp, if (active) tint else c.border),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = tint,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun MotherboardCompactControls(
    unit: String,
    mb: MotherboardSnapshot,
    showDemoSlider: Boolean,
    onToggleDemoSlider: () -> Unit,
    onZeroTare: () -> Unit,
    onConnectOrDisconnectBle: () -> Unit,
) {
    val c = LocalDeckColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        if (mb.status == "connected") {
            Surface(
                shape = CircleShape,
                color = c.surface2,
                border = BorderStroke(1.dp, c.borderStrong),
                modifier = Modifier.clickable(onClick = onZeroTare),
            ) {
                Text(
                    text = "Zero",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.text,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
        } else {
            Surface(
                shape = CircleShape,
                color = if (showDemoSlider) c.warningSoft else c.surface2,
                border = BorderStroke(1.dp, if (showDemoSlider) c.warning else c.border),
                modifier = Modifier.clickable(onClick = onToggleDemoSlider),
            ) {
                Text(
                    text = "Sim",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (showDemoSlider) c.warning else c.textMuted,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                )
            }
        }

        val connected = mb.status == "connected"
        val connecting = mb.status == "connecting"
        val unitLbl = if (unit == "lb") "lb" else "kg"
        val label = when {
            connected -> "● ${formatForceVal(mb.totalKg, unit)}$unitLbl"
            connecting -> "◌ BLE…"
            mb.status == "simulating" -> "● ${formatForceVal(mb.totalKg, unit)}$unitLbl"
            else -> "Pair BLE"
        }
        Surface(
            shape = CircleShape,
            color = if (connected) c.successSoft else c.surface2,
            border = BorderStroke(1.dp, if (connected) c.success else c.borderStrong),
            modifier = Modifier.clickable(onClick = onConnectOrDisconnectBle),
        ) {
            Text(
                text = label,
                style = if (connected || mb.status == "simulating") TabularMonoStyle else androidx.compose.ui.text.TextStyle.Default,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (connected) c.success else c.text,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun GripSwitchAlertBanner(
    text: String,
    accentColor: Color,
) {
    val c = LocalDeckColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = accentColor.copy(alpha = if (c.isDark) 0.24f else 0.16f),
        border = BorderStroke(2.dp, accentColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Black,
            color = if (c.isDark) c.text else accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

/**
 * Clean, unified Grip + Hand + Accurate Beastmaker 2000 Hold Card (zero clutter / zero debug notes).
 */
@Composable
private fun UnifiedGripAndBoardCard(
    step: HangboardInterval,
    ft: FingerTrainingState,
    gripColor: Color,
    compact: Boolean,
) {
    val c = LocalDeckColors.current
    val handBadge = when {
        step.edgeMm == 0 -> "HANDS FREE"
        step.hand == "left" -> "LEFT HAND"
        step.hand == "right" -> "RIGHT HAND"
        else -> "BOTH HANDS"
    }
    val sev = HangboardEngine.getInjurySeveritySpec(ft.injurySeverity)
    val kindBadge = when (step.kind) {
        "glide" -> if (ft.injuredHand != "none" && !sev.allowsBoardLoad && step.hand == ft.injuredHand) "ZERO BOARD LOAD" else "WARM-UP"
        "warmup" -> "WARM-UP"
        "rehab" -> "REHAB · ≤${sev.maxAcceptablePain}/10 PAIN"
        "test" -> "MAX TEST"
        else -> "WORK"
    }
    val injuredIdx = if (ft.injuredHand != "none" && (step.hand == "both" || step.hand == ft.injuredHand)) {
        when (ft.injuredFinger) {
            "index" -> 0
            "middle" -> 1
            "ring" -> 2
            "pinky" -> 3
            else -> -1
        }
    } else {
        -1
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = c.surface1,
        border = BorderStroke(1.5.dp, gripColor.copy(alpha = 0.8f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = if (compact) 9.dp else 11.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 9.dp),
        ) {
            // Top badges row: Mode | Hand
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = gripColor.copy(alpha = 0.16f),
                ) {
                    Text(
                        text = kindBadge,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        color = gripColor,
                        letterSpacing = 0.4.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = if (step.hand == "both" || step.edgeMm == 0) c.surface3 else gripColor.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, if (step.hand == "both" || step.edgeMm == 0) c.borderStrong else gripColor),
                ) {
                    Text(
                        text = handBadge,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (step.hand == "both" || step.edgeMm == 0) c.text else gripColor,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                    )
                }
            }

            // Hero Grip Title
            Text(
                text = step.gripTitle,
                fontSize = if (compact) 21.sp else 23.sp,
                fontWeight = FontWeight.Black,
                color = gripColor,
                lineHeight = if (compact) 23.sp else 26.sp,
            )

            // Either Tendon-Glide visual strip (edgeMm == 0) OR 4-Finger Diagram + BM2000 Hold Strip
            if (step.edgeMm == 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("1. OPEN" to "Straight fingers", "2. HOOK" to "Bend tips only", "3. FIST" to "Soft full curl").forEach { (title, sub) ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = c.surface2,
                            border = BorderStroke(1.dp, gripColor.copy(alpha = 0.45f)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(title, fontSize = 11.sp, fontWeight = FontWeight.Black, color = gripColor)
                                Text(sub, fontSize = 10.sp, color = c.textSecondary, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            } else {
                FingerPositionDiagram(
                    activeFingers = step.activeFingers,
                    gripType = step.gripType,
                    injuredFingerIdx = injuredIdx,
                    gripColor = gripColor,
                    capsuleHeight = if (compact) 46.dp else 54.dp,
                )

                // Clean inline Beastmaker 2000 hold strip (zero redundant prose!)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surface2)
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Beastmaker2000BoardCanvas(
                        edgeMm = step.edgeMm,
                        hand = step.hand,
                        accentColor = gripColor,
                        isDark = c.isDark,
                        modifier = Modifier
                            .width(if (compact) 118.dp else 132.dp)
                            .height(if (compact) 56.dp else 64.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = step.holdLabel,
                            fontSize = if (compact) 13.sp else 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = c.text,
                            maxLines = 2,
                        )
                        Text(
                            text = step.fingersSubtitle,
                            fontSize = 11.sp,
                            color = c.textSecondary,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FingerPositionDiagram(
    activeFingers: List<Boolean>,
    gripType: String,
    injuredFingerIdx: Int,
    gripColor: Color,
    capsuleHeight: Dp,
) {
    val c = LocalDeckColors.current
    val names = listOf("INDEX", "MIDDLE", "RING", "PINKY")
    val jointTag = when (gripType) {
        "front3_drag", "open_hand" -> "OPEN"
        else -> "90° PIP"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        names.forEachIndexed { i, fingerName ->
            val isOn = activeFingers.getOrElse(i) { true }
            val isInjured = i == injuredFingerIdx
            val borderColor = when {
                isInjured -> c.warning
                isOn -> gripColor
                else -> c.danger.copy(alpha = 0.55f)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(capsuleHeight)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when {
                            isInjured -> c.warningSoft
                            isOn -> gripColor.copy(alpha = if (c.isDark) 0.20f else 0.14f)
                            else -> c.surface3.copy(alpha = 0.40f)
                        },
                    )
                    .border(
                        width = if (isOn || isInjured) 2.dp else 1.dp,
                        color = borderColor,
                        shape = RoundedCornerShape(10.dp),
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = when {
                            isInjured -> "🩹 EASY"
                            isOn -> jointTag
                            else -> "OFF"
                        },
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = when {
                            isInjured -> c.warning
                            isOn -> gripColor
                            else -> c.danger
                        },
                        maxLines = 1,
                    )
                    Text(
                        text = fingerName,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        color = if (isOn) c.text else c.textMuted,
                        maxLines = 1,
                    )
                    if (isOn) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.76f)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(if (isInjured) c.warning else gripColor),
                        )
                    } else {
                        Text(
                            text = "DROP",
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textMuted,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Accurate front schematic of the real Beastmaker 2000 (NO top jugs!):
 * - Top row: Angled 45° outer slopers, 35° mid slopers, 20° inner slopers + small central mouth incut
 * - Middle row: Outer deep 4-finger Side Pockets (with 20mm wooden inlay reducers), inner 2/3-finger pockets & 22mm center edge
 * - Bottom row: Outer 14mm small 4-finger edges, inner 2-finger pockets & monos
 */
@Composable
private fun Beastmaker2000BoardCanvas(
    edgeMm: Int,
    hand: String,
    accentColor: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val woodFill = if (isDark) Color(0xFF3A2C20) else Color(0xFFD9C3A5)
    val woodBorder = if (isDark) Color(0xFF6E553F) else Color(0xFF9C7B59)
    val sloperShade = if (isDark) Color(0xFF2B2017) else Color(0xFFC2A684)
    val slotFill = if (isDark) Color(0xFF1D1610) else Color(0xFF8C7258)
    val inlayFill = if (isDark) Color(0xFF8B6843) else Color(0xFFEADBC4)

    val leftActive = hand == "both" || hand == "left"
    val rightActive = hand == "both" || hand == "right"

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val boardR = CornerRadius(w * 0.08f, w * 0.08f)
        val slotR = CornerRadius(w * 0.03f, w * 0.03f)

        // Outer BM2000 sloped-top wooden silhouette
        drawRoundRect(color = woodFill, topLeft = Offset.Zero, size = Size(w, h), cornerRadius = boardR)
        drawRoundRect(
            color = woodBorder,
            topLeft = Offset(1f, 1f),
            size = Size(w - 2f, h - 2f),
            cornerRadius = boardR,
            style = Stroke(width = 2f),
        )

        fun drawHoldSlot(xFrac: Float, yFrac: Float, wFrac: Float, hFrac: Float, active: Boolean) {
            val tl = Offset(w * xFrac, h * yFrac)
            val sz = Size(w * wFrac, h * hFrac)
            drawRoundRect(
                color = if (active) accentColor.copy(alpha = 0.34f) else slotFill,
                topLeft = tl,
                size = sz,
                cornerRadius = slotR,
            )
            if (active) {
                drawRoundRect(
                    color = accentColor,
                    topLeft = tl,
                    size = sz,
                    cornerRadius = slotR,
                    style = Stroke(width = 2.6f),
                )
                drawLine(
                    color = accentColor,
                    start = Offset(tl.x + 3f, tl.y + sz.height - 1.5f),
                    end = Offset(tl.x + sz.width - 3f, tl.y + sz.height - 1.5f),
                    strokeWidth = 3.8f,
                )
            }
        }

        // 1. TOP ROW: Real BM2000 angled 45° / 35° / 20° slopers (NO jugs!) + small center mouth
        val leftSloper = Path().apply {
            moveTo(w * 0.05f, h * 0.24f)
            lineTo(w * 0.16f, h * 0.06f)
            lineTo(w * 0.39f, h * 0.06f)
            lineTo(w * 0.39f, h * 0.22f)
            close()
        }
        val rightSloper = Path().apply {
            moveTo(w * 0.95f, h * 0.24f)
            lineTo(w * 0.84f, h * 0.06f)
            lineTo(w * 0.61f, h * 0.06f)
            lineTo(w * 0.61f, h * 0.22f)
            close()
        }
        drawPath(leftSloper, color = sloperShade)
        drawPath(rightSloper, color = sloperShade)
        // Small center mouth incut
        drawHoldSlot(0.43f, 0.08f, 0.14f, 0.13f, active = false)

        // 2. MIDDLE ROW: Big Outer Side 4-Finger Pockets (with 20mm wooden inlays) + inner pockets
        fun drawSidePocketWith20mmInlay(xFrac: Float, active: Boolean) {
            val tl = Offset(w * xFrac, h * 0.33f)
            val sz = Size(w * 0.24f, h * 0.30f)
            drawRoundRect(color = slotFill, topLeft = tl, size = sz, cornerRadius = slotR)
            val inlaySz = Size(sz.width - 4f, sz.height * 0.42f)
            drawRoundRect(
                color = if (active) accentColor.copy(alpha = 0.50f) else inlayFill,
                topLeft = Offset(tl.x + 2f, tl.y + 2f),
                size = inlaySz,
                cornerRadius = CornerRadius(w * 0.02f, w * 0.02f),
            )
            if (active) {
                drawRoundRect(color = accentColor.copy(alpha = 0.26f), topLeft = tl, size = sz, cornerRadius = slotR)
                drawRoundRect(color = accentColor, topLeft = tl, size = sz, cornerRadius = slotR, style = Stroke(width = 3f))
                drawLine(
                    color = accentColor,
                    start = Offset(tl.x + 3f, tl.y + sz.height - 1.5f),
                    end = Offset(tl.x + sz.width - 3f, tl.y + sz.height - 1.5f),
                    strokeWidth = 4.2f,
                )
            }
        }

        drawSidePocketWith20mmInlay(0.06f, active = edgeMm == 20 && leftActive)
        drawHoldSlot(0.34f, 0.39f, 0.08f, 0.20f, active = false)
        drawHoldSlot(0.44f, 0.38f, 0.12f, 0.17f, active = false)
        drawHoldSlot(0.58f, 0.39f, 0.08f, 0.20f, active = false)
        drawSidePocketWith20mmInlay(0.70f, active = edgeMm == 20 && rightActive)

        // 3. BOTTOM ROW: Lower Outer 14mm Small Edges + inner pockets & monos
        drawHoldSlot(0.07f, 0.74f, 0.22f, 0.14f, active = edgeMm == 14 && leftActive)
        drawHoldSlot(0.34f, 0.75f, 0.08f, 0.12f, active = false)
        drawHoldSlot(0.45f, 0.75f, 0.10f, 0.12f, active = false)
        drawHoldSlot(0.58f, 0.75f, 0.08f, 0.12f, active = false)
        drawHoldSlot(0.71f, 0.74f, 0.22f, 0.14f, active = edgeMm == 14 && rightActive)
    }
}

@Composable
private fun StepProgressHeaderRow(
    intervals: List<HangboardInterval>,
    stepIdx: Int,
    currentStep: HangboardInterval?,
    phase: String,
    collagen: CollagenStatus?,
    canSkipWarmup: Boolean,
    onSkipWarmup: () -> Unit,
    gripColor: Color,
    onSelectStep: (Int) -> Unit,
) {
    val c = LocalDeckColors.current
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val prefix = if (phase == "rest") "NEXT · " else ""
            val stepText = if (currentStep != null && phase != "done") {
                "$prefix${currentStep.blockLabel} (${stepIdx + 1}/${intervals.size})"
            } else {
                "All ${intervals.size} Intervals Complete"
            }
            Text(
                text = stepText,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 12.sp,
                color = gripColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (canSkipWarmup) {
                Surface(
                    shape = CircleShape,
                    color = c.surface2,
                    border = BorderStroke(1.dp, c.borderStrong),
                    modifier = Modifier.clickable(onClick = onSkipWarmup),
                ) {
                    Text(
                        text = "Skip Warm-up ›",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.textSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            } else if (collagen != null) {
                Text(
                    text = if (collagen.ready) "✓ 6h Ready" else "⏳ ${collagen.hoursRemaining}h",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (collagen.ready) c.success else c.warning,
                )
            }
        }

        // Segmented Step Bars (tall 24dp hit targets; warm-ups subtly thinner than main work/rehab bars)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            intervals.forEachIndexed { idx, item ->
                val itemAccent = gripAccentColor(item, c)
                val isWarmup = item.kind == "glide" || item.kind == "warmup"
                val segColor = when {
                    item.done -> c.success
                    idx == stepIdx && phase != "done" -> itemAccent
                    isWarmup -> c.textMuted.copy(alpha = 0.28f)
                    else -> itemAccent.copy(alpha = 0.24f)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(22.dp)
                        .clickable { onSelectStep(idx) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isWarmup) 5.dp else 8.dp)
                            .clip(CircleShape)
                            .background(segColor),
                    )
                }
            }
        }
    }
}

@Composable
private fun TimerAndForceCockpitCard(
    unit: String,
    protoId: String,
    ft: FingerTrainingState,
    bodyweightKg: Double,
    step: HangboardInterval,
    phase: String,
    pausedPhase: String?,
    pausedRemainingSec: Int,
    remainingSec: Int,
    showPainPrompt: Boolean,
    loggedPainScore: Int?,
    onLogRehabPain: (Int) -> Unit,
    onToggleWeightBelt: () -> Unit,
    mb: MotherboardSnapshot,
    gripColor: Color,
    showDemoSlider: Boolean,
    onSimulatedForce: (Double) -> Unit,
    onNudgeOffset: (Double) -> Unit,
    landscape: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = LocalDeckColors.current
    val unitLbl = if (unit == "lb") "lb" else "kg"
    val isGlide = step.edgeMm == 0
    val inZone = !isGlide && mb.totalKg >= step.minKg && (step.uncappedTop || mb.totalKg <= step.maxKg)
    val overZone = !isGlide && !step.uncappedTop && mb.totalKg > step.maxKg
    val cardBorder = when {
        phase == "hang" && overZone -> c.danger
        phase == "hang" -> c.success
        phase == "prep" -> c.warning
        else -> c.borderStrong
    }

    val isPaused = phase == "idle" && pausedPhase != null && pausedRemainingSec > 0
    val phaseBadgeText = when {
        isPaused -> "PAUSED"
        phase == "prep" -> "GET SET"
        phase == "hang" && isGlide -> "GLIDE / PUMP"
        phase == "hang" && step.kind == "rehab" -> "3LD REHAB HOLD"
        phase == "hang" -> "PULL"
        phase == "rest" -> "REST"
        else -> "READY"
    }
    val phaseColor = when {
        isPaused -> c.warning
        phase == "hang" -> if (step.kind == "rehab") c.teal else c.success
        phase == "prep" -> c.warning
        phase == "rest" -> gripColor
        else -> c.textSecondary
    }
    val timerDisplay = when {
        isPaused -> "${pausedRemainingSec}s"
        phase == "prep" || phase == "hang" || phase == "rest" -> "${remainingSec}s"
        else -> "${step.hangSec}s"
    }
    val showBeltToggle = protoId == "max_2hand" && (ft.mvc2Hand20mmKg * 0.88 >= bodyweightKg * 0.94 || ft.hasWeightBelt)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = c.surface1,
        border = BorderStroke(if (phase == "hang") 2.dp else 1.dp, cardBorder),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (landscape) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = 12.dp, vertical = if (landscape) 8.dp else 11.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Giant Countdown + Target/Force Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Surface(
                        shape = CircleShape,
                        color = phaseColor.copy(alpha = 0.18f),
                    ) {
                        Text(
                            text = phaseBadgeText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            color = phaseColor,
                            letterSpacing = 0.5.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = timerDisplay,
                        style = TabularMonoStyle,
                        fontSize = if (landscape) 46.sp else 52.sp,
                        fontWeight = FontWeight.Black,
                        color = if (phase == "hang") phaseColor else c.text,
                        lineHeight = if (landscape) 50.sp else 56.sp,
                    )
                    if (phase == "idle") {
                        Text(
                            text = "${step.hangSec}s on · ${step.restSec}s rest",
                            fontSize = 11.sp,
                            color = c.textMuted,
                        )
                    }
                }

                if (!isGlide) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        val maxStr = if (step.uncappedTop) "MAX" else formatForceVal(step.maxKg, unit)
                        Text(
                            text = "${formatForceVal(step.minKg, unit)}–$maxStr $unitLbl",
                            style = TabularMonoStyle,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = c.accent,
                        )

                        if (step.beltLoadKg > 0.0) {
                            Surface(
                                shape = CircleShape,
                                color = c.warningSoft,
                                border = BorderStroke(1.dp, c.warning),
                            ) {
                                Text(
                                    text = "Belt +${formatForceWithUnit(step.beltLoadKg, unit)}",
                                    style = TabularMonoStyle,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = c.warning,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }

                        if (mb.status == "connected" || mb.status == "simulating") {
                            val forceColor = when {
                                overZone -> c.danger
                                inZone -> c.success
                                else -> c.text
                            }
                            Text(
                                text = formatForceWithUnit(mb.totalKg, unit),
                                style = TabularMonoStyle,
                                fontSize = if (landscape) 25.sp else 27.sp,
                                fontWeight = FontWeight.Black,
                                color = forceColor,
                            )
                        } else {
                            Text(
                                text = "~${formatForceWithUnit(step.targetKg, unit)}",
                                style = TabularMonoStyle,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.textSecondary,
                            )
                        }

                        if (step.kind != "test") {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                OutlinedButton(
                                    onClick = { onNudgeOffset(-1.0) },
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(34.dp),
                                ) { Text(if (unit == "lb") "-2" else "-1", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                OutlinedButton(
                                    onClick = { onNudgeOffset(+1.0) },
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.height(34.dp),
                                ) { Text(if (unit == "lb") "+2" else "+1", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
            }

            // Live Auto-Tune / Belt Status Chips
            if (step.autoTuneNote.isNotBlank() || showBeltToggle) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (step.autoTuneNote.isNotBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = c.tealSoft,
                            border = BorderStroke(1.dp, c.teal.copy(alpha = 0.6f)),
                        ) {
                            Text(
                                text = "⚡ ${step.autoTuneNote}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.teal,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (showBeltToggle) {
                        Surface(
                            shape = CircleShape,
                            color = if (ft.hasWeightBelt) c.warningSoft else c.surface2,
                            border = BorderStroke(1.dp, if (ft.hasWeightBelt) c.warning else c.borderStrong),
                            modifier = Modifier.clickable(onClick = onToggleWeightBelt),
                        ) {
                            Text(
                                text = if (ft.hasWeightBelt) "Belt: ON (20mm MAW)" else "No Belt (14mm MED)",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (ft.hasWeightBelt) c.warning else c.textSecondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            // Force Gauge Bar (hidden on hands-free glides)
            if (!isGlide) {
                TargetZoneForceBar(
                    liveKg = mb.totalKg,
                    minKg = step.minKg,
                    maxKg = step.maxKg,
                    targetKg = step.targetKg,
                    uncappedTop = step.uncappedTop,
                    c = c,
                )
            }

            // Pain Traffic-Light Check Bar during rest right after an injured-hand Rehab hold
            if (showPainPrompt) {
                val sev = HangboardEngine.getInjurySeveritySpec(ft.injurySeverity)
                val easeThreshold = sev.maxAcceptablePain + 1
                val okLabel = "0–${sev.progressMaxPain} OK"
                val mildLabel = "${sev.maxAcceptablePain} Mild"
                val easeLabel = "${easeThreshold}+ Ease -15%"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Pain:", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.textSecondary)
                    listOf(
                        Triple(sev.progressMaxPain, okLabel, c.success),
                        Triple(sev.maxAcceptablePain, mildLabel, c.warning),
                        Triple(easeThreshold + 1, easeLabel, c.danger),
                    ).forEach { (score, label, tint) ->
                        val picked = loggedPainScore != null && when (score) {
                            sev.progressMaxPain -> loggedPainScore <= sev.progressMaxPain
                            sev.maxAcceptablePain -> loggedPainScore == sev.maxAcceptablePain
                            else -> loggedPainScore > sev.maxAcceptablePain
                        }
                        Surface(
                            shape = CircleShape,
                            color = if (picked) tint.copy(alpha = 0.24f) else c.surface2,
                            border = BorderStroke(1.dp, if (picked) tint else c.borderStrong),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onLogRehabPain(score) },
                        ) {
                            Text(
                                text = label,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (picked) tint else c.text,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }

            // Concise single-line cue
            Text(
                text = step.cue,
                fontSize = 11.sp,
                color = c.textSecondary,
                maxLines = if (landscape) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (showDemoSlider && !isGlide) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Sim:", fontSize = 11.sp, color = c.warning, fontWeight = FontWeight.Bold)
                    Slider(
                        value = mb.totalKg.toFloat(),
                        onValueChange = { onSimulatedForce(it.toDouble()) },
                        valueRange = 0f..110f,
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FingerRehabConfigDialog(
    ft: FingerTrainingState,
    onDismiss: () -> Unit,
    onSave: (injuredHand: String, injuredFinger: String, injurySeverity: String, rehabPct: Double) -> Unit,
) {
    val c = LocalDeckColors.current
    var hand by remember { mutableStateOf(ft.injuredHand) }
    var finger by remember { mutableStateOf(ft.injuredFinger) }
    var severity by remember { mutableStateOf(ft.injurySeverity) }
    var pct by remember { mutableDoubleStateOf(ft.rehabIntensityPct) }
    val sevSpec = HangboardEngine.getInjurySeveritySpec(severity)
    val recoveryWeek = ft.injuryOnsetAt?.let { onset ->
        max(1, (((System.currentTimeMillis() - onset).coerceAtLeast(0L) / (7 * 86_400_000L)).toInt() + 1))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface1,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Finger Rehab Mode", fontWeight = FontWeight.ExtraBold, color = c.text)
                if (hand != "none" && recoveryWeek != null) {
                    Surface(shape = CircleShape, color = c.surface2) {
                        Text(
                            text = "Wk $recoveryWeek",
                            style = TabularMonoStyle,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.teal,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Text("Injured Hand", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("none" to "Healthy", "left" to "Left", "right" to "Right").forEach { (id, lbl) ->
                        val sel = hand == id
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = if (sel) c.tealSoft else c.surface2,
                            border = BorderStroke(1.dp, if (sel) c.teal else c.border),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { hand = id },
                        ) {
                            Text(
                                text = lbl,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (sel) c.teal else c.text,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 7.dp),
                            )
                        }
                    }
                }

                if (hand != "none") {
                    Text("Injury Severity (Schöffl Pulley Grade)", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        HangboardEngine.INJURY_SEVERITIES.values.forEach { spec ->
                            val sel = severity == spec.id
                            val accent = when (spec.id) {
                                "full_rupture_acute" -> c.danger
                                "full_rupture_reloading", "partial_tear" -> c.warning
                                else -> c.teal
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (sel) accent.copy(alpha = 0.16f) else c.surface2,
                                border = BorderStroke(if (sel) 1.5.dp else 1.dp, if (sel) accent else c.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        severity = spec.id
                                        pct = spec.defaultPct
                                    },
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = spec.title,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (sel) accent else c.text,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = spec.gradeTag,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (sel) accent else c.textMuted,
                                        )
                                    }
                                    if (sel) {
                                        Text(
                                            text = spec.summary,
                                            fontSize = 11.sp,
                                            color = c.textSecondary,
                                            lineHeight = 14.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Text("Painful Finger (optional)", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        listOf("none" to "General", "index" to "Index", "middle" to "Middle", "ring" to "Ring", "pinky" to "Pinky").forEach { (id, lbl) ->
                            val sel = finger == id
                            Surface(
                                shape = CircleShape,
                                color = if (sel) c.warningSoft else c.surface2,
                                border = BorderStroke(1.dp, if (sel) c.warning else c.border),
                                modifier = Modifier.clickable { finger = id },
                            ) {
                                Text(
                                    text = lbl,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (sel) c.warning else c.textSecondary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }

                    if (!sevSpec.allowsBoardLoad) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = c.danger.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, c.danger.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "0 kg board load on injured hand. Wear pulley ring splint, get dynamic ultrasound / hand specialist clearance, and switch to Rupture · Reload around Wk 6+.",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.danger,
                                lineHeight = 15.sp,
                                modifier = Modifier.padding(9.dp),
                            )
                        }
                    } else {
                        Text(
                            text = "Injured Load (cap ${(sevSpec.maxPct * 100).toInt()}% · pain ≤ ${sevSpec.maxAcceptablePain}/10)",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = c.textMuted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                            sevSpec.presets.forEach { p ->
                                val sel = kotlin.math.abs(pct - p) < 0.015
                                Surface(
                                    shape = CircleShape,
                                    color = if (sel) c.tealSoft else c.surface2,
                                    border = BorderStroke(1.dp, if (sel) c.teal else c.border),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { pct = p },
                                ) {
                                    Text(
                                        text = "${(p * 100).toInt()}%",
                                        style = TabularMonoStyle,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (sel) c.teal else c.textSecondary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(hand, if (hand == "none") "none" else finger, severity, pct) },
                colors = ButtonDefaults.buttonColors(containerColor = c.teal, contentColor = c.bg),
            ) { Text("Apply", fontWeight = FontWeight.ExtraBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = c.textSecondary) }
        },
    )
}

@Composable
private fun TargetZoneForceBar(
    liveKg: Double,
    minKg: Double,
    maxKg: Double,
    targetKg: Double,
    uncappedTop: Boolean,
    c: StationDeckColors,
) {
    val scaleMax = max(15.0, if (uncappedTop) targetKg * 1.35 else maxKg * 1.25)
    val liveRatio = (liveKg / scaleMax).toFloat().coerceIn(0f, 1f)
    val minRatio = (minKg / scaleMax).toFloat().coerceIn(0f, 1f)
    val maxRatio = if (uncappedTop) 1f else (maxKg / scaleMax).toFloat().coerceIn(minRatio, 1f)

    val inZone = liveKg >= minKg && (uncappedTop || liveKg <= maxKg)
    val overZone = !uncappedTop && liveKg > maxKg
    val fillColor = when {
        overZone -> c.danger
        inZone -> c.success
        else -> c.warning
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(15.dp)
            .clip(CircleShape),
    ) {
        val w = size.width
        val h = size.height
        val r = CornerRadius(h / 2f, h / 2f)

        drawRoundRect(color = c.surface3, size = Size(w, h), cornerRadius = r)

        val zoneStart = w * minRatio
        val zoneWidth = (w * (maxRatio - minRatio)).coerceAtLeast(4f)
        drawRect(
            color = c.success.copy(alpha = if (c.isDark) 0.25f else 0.20f),
            topLeft = Offset(zoneStart, 0f),
            size = Size(zoneWidth, h),
        )

        if (liveRatio > 0.005f) {
            drawRoundRect(
                color = fillColor,
                size = Size((w * liveRatio).coerceAtLeast(6f), h),
                cornerRadius = r,
            )
        }

        drawLine(color = c.success, start = Offset(zoneStart, 0f), end = Offset(zoneStart, h), strokeWidth = 2.5f)
        if (!uncappedTop) {
            val zoneEnd = w * maxRatio
            drawLine(color = c.success, start = Offset(zoneEnd, 0f), end = Offset(zoneEnd, h), strokeWidth = 2.5f)
        }
    }
}

@Composable
private fun SessionCompleteSummaryCard(
    proto: HangboardProtocolSpec,
    intervals: List<HangboardInterval>,
    unit: String = "kg",
) {
    val c = LocalDeckColors.current
    val doneCount = intervals.count { it.done }
    val peak = intervals.filter { it.kind == "work" || it.kind == "test" }.mapNotNull { it.peakKg }.maxOrNull()
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = c.surface1,
        border = BorderStroke(2.dp, c.success),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("SESSION COMPLETE", fontSize = 11.sp, fontWeight = FontWeight.Black, color = c.success)
            Text(proto.name, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = c.text, textAlign = TextAlign.Center)
            val peakSuffix = peak?.let { " · Peak ${formatForceWithUnit(it, unit)}" }.orEmpty()
            Text(
                text = "$doneCount/${intervals.size} intervals$peakSuffix",
                style = TabularMonoStyle,
                fontSize = 13.sp,
                color = c.accent,
            )
        }
    }
}

@Composable
private fun HangboardActionButtonsRow(
    phase: String,
    pausedPhase: String?,
    pausedRemainingSec: Int,
    intervals: List<HangboardInterval>,
    onStartPrep: () -> Unit,
    onPause: () -> Unit,
    onSkipCurrentRep: () -> Unit,
    onSaveSession: () -> Unit,
) {
    val c = LocalDeckColors.current
    val doneCount = intervals.count { it.done }
    val hasPausedTimer = phase == "idle" && pausedPhase != null && pausedRemainingSec > 0

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (phase) {
            "done" -> {
                Button(
                    onClick = onSaveSession,
                    colors = ButtonDefaults.buttonColors(containerColor = c.success, contentColor = c.accentFg),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    Text(
                        text = "Save Session ($doneCount/${intervals.size}) ✓",
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
            "idle" -> {
                val idleBtnText = when {
                    hasPausedTimer -> "Resume (${pausedRemainingSec}s) →"
                    doneCount == 0 -> "Start Session →"
                    else -> "Next Rep →"
                }
                Button(
                    onClick = onStartPrep,
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) { Text(text = idleBtnText, fontWeight = FontWeight.ExtraBold) }
                if (doneCount > 0) {
                    Button(
                        onClick = onSaveSession,
                        colors = ButtonDefaults.buttonColors(containerColor = c.success, contentColor = c.accentFg),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(44.dp),
                    ) { Text("Save ($doneCount) ✓", fontWeight = FontWeight.ExtraBold) }
                }
            }
            "rest" -> {
                OutlinedButton(
                    onClick = onPause,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(0.35f)
                        .height(44.dp),
                ) { Text("Pause", fontWeight = FontWeight.Bold) }
                Button(
                    onClick = onStartPrep,
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(0.65f)
                        .height(44.dp),
                ) { Text("Skip Rest ›", fontWeight = FontWeight.ExtraBold) }
            }
            else -> {
                OutlinedButton(
                    onClick = onPause,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(0.42f)
                        .height(44.dp),
                ) { Text("Pause", fontWeight = FontWeight.Bold) }
                Button(
                    onClick = onSkipCurrentRep,
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(0.58f)
                        .height(44.dp),
                ) { Text("Skip ›", fontWeight = FontWeight.ExtraBold) }
            }
        }
    }
}
