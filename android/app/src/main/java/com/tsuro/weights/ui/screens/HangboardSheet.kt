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
import androidx.compose.foundation.layout.size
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
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.ui.WeightsViewModel
import com.tsuro.weights.ui.theme.LocalDeckColors
import com.tsuro.weights.ui.theme.StationDeckColors
import com.tsuro.weights.ui.theme.TabularMonoStyle
import kotlinx.coroutines.delay
import kotlin.math.max

private fun gripAccentColor(gripType: String, c: StationDeckColors): Color = when (gripType) {
    "front3_drag" -> if (c.isDark) Color(0xFF22D3EE) else Color(0xFF0284C7)
    "jug_warmup" -> c.success
    else -> if (c.isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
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
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var confirmDiscardExit by remember { mutableStateOf(false) }

    val closeScreenNow: () -> Unit = {
        viewModel.closeModal()
    }

    // Hide status & navigation bars in Landscape so the Beastmaker mount gets 100% full-bleed screen height
    DisposableEffect(isLandscape) {
        val window = (context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (isLandscape) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Turn off Motherboard LEDs when closing screen
    DisposableEffect(Unit) {
        onDispose {
            viewModel.motherboardBle.setLed("off")
        }
    }

    val mb by viewModel.motherboard.collectAsState()
    val rec = remember(state.athlete) { HangboardEngine.recommendFingerProtocol(state.athlete) }
    var selectedProtoId by rememberSaveable { mutableStateOf(rec.protocolId) }
    var pendingProtoSwitchId by remember { mutableStateOf<String?>(null) }
    var showDemoSlider by rememberSaveable { mutableStateOf(false) }

    val (proto, basePlan) = remember(state.athlete, selectedProtoId) {
        HangboardEngine.buildHangboardPlan(state.athlete, selectedProtoId)
    }
    var intervals by remember(selectedProtoId) {
        mutableStateOf(basePlan)
    }
    var stepIdx by rememberSaveable(selectedProtoId) { mutableIntStateOf(0) }
    var phase by rememberSaveable(selectedProtoId) { mutableStateOf("idle") } // "idle" | "prep" | "hang" | "rest" | "done"
    val onRequestClose: () -> Unit = {
        if (intervals.any { it.done } && phase != "done") {
            confirmDiscardExit = true
        } else {
            closeScreenNow()
        }
    }
    BackHandler(onBack = onRequestClose)
    var remainingSec by rememberSaveable(selectedProtoId) { mutableIntStateOf(0) }
    var pausedPhase by rememberSaveable(selectedProtoId) { mutableStateOf<String?>(null) }
    var pausedRemainingSec by rememberSaveable(selectedProtoId) { mutableIntStateOf(0) }
    var repPeakKg by remember { mutableDoubleStateOf(0.0) }
    var repSamplesSum by remember { mutableDoubleStateOf(0.0) }
    var repSamplesCount by remember { mutableIntStateOf(0) }

    // Preserve completed reps when nudging -1kg / +1kg mid-session
    LaunchedEffect(basePlan) {
        intervals = intervals.mapIndexed { idx, existing ->
            val updatedTemplate = basePlan.getOrNull(idx) ?: return@mapIndexed existing
            if (existing.done) {
                existing
            } else {
                existing.copy(
                    targetKg = updatedTemplate.targetKg,
                    minKg = updatedTemplate.minKg,
                    maxKg = updatedTemplate.maxKg,
                )
            }
        }
    }

    val currentStep = intervals.getOrNull(stepIdx)

    // Sample live force & drive Motherboard onboard Green / Orange / Red LEDs while hanging
    LaunchedEffect(mb.totalKg, phase, currentStep) {
        if (phase == "hang" && currentStep != null) {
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

    // Auto-start hang on sustained pull (>= 180ms debounce so chalking/brushing doesn't false-trigger).
    // Keyed on the boolean `isAboveTrigger` (NOT raw 30 Hz `mb.totalKg`) so continuous force jitter
    // never cancels the 180ms debounce timer!
    val autoTriggerKg = currentStep?.let { max(7.0, it.minKg * 0.55) } ?: Double.MAX_VALUE
    val isAboveTrigger = (phase == "idle" || phase == "prep") &&
        currentStep != null &&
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

    // 1s Interval Timer Loop:
    // CRITICAL UX: As soon as a "hang" finishes, stepIdx advances IMMEDIATELY to the upcoming step
    // while phase = "rest" (using the finished step's restSec) so the entire 20-90s rest period
    // previews the upcoming grip, fingers, and hold (e.g. switching to Front-3 Drag)!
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
                        // Only persist actual measured load-cell force (null when running timer-only without Motherboard)
                        val mean = if (repSamplesCount > 0) repSamplesSum / repSamplesCount else null
                        val peak = if (repPeakKg > 0.0) repPeakKg else null
                        val updated = intervals.toMutableList().also {
                            it[stepIdx] = st.copy(done = true, peakKg = peak, meanKg = mean)
                        }
                        intervals = updated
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
                        // stepIdx already points at the upcoming step!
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

    // Detect whether the upcoming step requires changing grip, hold edge, or hand
    val switchBanner = remember(stepIdx, phase, intervals) {
        val cur = intervals.getOrNull(stepIdx)
        val prev = if (stepIdx > 0) intervals.getOrNull(stepIdx - 1) else null
        if (cur == null || prev == null || phase == "hang" || phase == "done") {
            null
        } else {
            when {
                prev.gripType != cur.gripType -> {
                    val detail = if (cur.gripType == "front3_drag") " · INDEX+MID+RING (DROP PINKY)" else ""
                    "⇄ SWITCH GRIP NOW → ${cur.gripTitle}$detail"
                }
                prev.edgeMm != cur.edgeMm -> "⇄ MOVE HANDS → ${cur.holdLabel}"
                prev.hand != cur.hand -> {
                    val handLbl = when (cur.hand) {
                        "left" -> "LEFT HAND ONLY"
                        "right" -> "RIGHT HAND ONLY"
                        else -> "BOTH HANDS"
                    }
                    "⇄ SWITCH HAND → $handLbl"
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
            phase = "prep"
            remainingSec = 3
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
        // Leave skipped rep unlogged (done = false, no fabricated targetKg) and advance cleanly
        if (stepIdx < intervals.lastIndex) {
            stepIdx += 1
            phase = if (phase == "idle") "idle" else "prep"
            remainingSec = if (phase == "prep") 3 else 0
        } else {
            phase = "done"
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

    if (confirmDiscardExit) {
        AlertDialog(
            onDismissRequest = { confirmDiscardExit = false },
            containerColor = c.surface1,
            title = { Text("Discard unsaved session?", color = c.text, fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    text = "You have ${intervals.count { it.done }} completed interval(s) in ${proto.shortLabel} that haven't been saved yet.",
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
                ) {
                    Text("Discard & Close", color = c.danger, fontWeight = FontWeight.ExtraBold)
                }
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
                    text = "Switching to ${targetProto?.shortLabel ?: "another protocol"} will discard your ${intervals.count { it.done }} unsaved intervals from ${proto.shortLabel}.",
                    color = c.textSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val nextId = pendingProtoSwitchId
                        pendingProtoSwitchId = null
                        if (nextId != null) selectedProtoId = nextId
                    },
                ) {
                    Text("Switch", color = c.danger, fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingProtoSwitchId = null }) {
                    Text("Keep Session", color = c.textSecondary)
                }
            },
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = c.bg,
        contentColor = c.text,
    ) {
        if (isLandscape) {
            HangboardLandscapeCockpit(
                fromSettings = fromSettings,
                unit = unit,
                proto = proto,
                rec = rec,
                selectedProtoId = selectedProtoId,
                onSelectProto = onRequestSelectProto,
                intervals = intervals,
                stepIdx = stepIdx,
                currentStep = currentStep,
                phase = phase,
                pausedPhase = pausedPhase,
                pausedRemainingSec = pausedRemainingSec,
                remainingSec = remainingSec,
                switchBanner = switchBanner,
                mb = mb,
                showDemoSlider = showDemoSlider,
                onToggleDemoSlider = {
                    val next = !showDemoSlider
                    showDemoSlider = next
                    if (!next && mb.status == "simulating") {
                        viewModel.motherboardBle.disconnect()
                    }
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
                proto = proto,
                rec = rec,
                selectedProtoId = selectedProtoId,
                onSelectProto = onRequestSelectProto,
                intervals = intervals,
                stepIdx = stepIdx,
                currentStep = currentStep,
                phase = phase,
                pausedPhase = pausedPhase,
                pausedRemainingSec = pausedRemainingSec,
                remainingSec = remainingSec,
                switchBanner = switchBanner,
                mb = mb,
                showDemoSlider = showDemoSlider,
                onToggleDemoSlider = {
                    val next = !showDemoSlider
                    showDemoSlider = next
                    if (!next && mb.status == "simulating") {
                        viewModel.motherboardBle.disconnect()
                    }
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
// FULL-SCREEN LANDSCAPE COCKPIT (Clipped into Beastmaker Mount)
// ============================================================================

@Composable
private fun HangboardLandscapeCockpit(
    fromSettings: Boolean,
    unit: String,
    proto: HangboardProtocolSpec,
    rec: FingerRecommendation,
    selectedProtoId: String,
    onSelectProto: (String) -> Unit,
    intervals: List<HangboardInterval>,
    stepIdx: Int,
    currentStep: HangboardInterval?,
    phase: String,
    pausedPhase: String?,
    pausedRemainingSec: Int,
    remainingSec: Int,
    switchBanner: String?,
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
    val gripColor = gripAccentColor(currentStep?.gripType ?: "half_crimp", c)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .displayCutoutPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Ultra-compact Landscape Top Bar (Close | Protocol Chips | Motherboard BLE Pill)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = c.surface2,
                border = BorderStroke(1.dp, c.borderStrong),
                modifier = Modifier.clickable(onClick = onClose),
            ) {
                Text(
                    text = if (fromSettings) "‹ Settings" else "✕ Close",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.text,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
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
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }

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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Split 2-Column Cockpit: Left = Hand & BM2000 Board | Right = Giant Timer, Force & Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // LEFT PANE: Prominent Hand Position + 4-Finger Diagram + BM2000 20mm Inlay Board Schematic
            Column(
                modifier = Modifier
                    .weight(0.49f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (switchBanner != null) {
                    GripSwitchAlertBanner(text = switchBanner, accentColor = gripColor)
                }

                if (currentStep != null && phase != "done") {
                    HandPositionHeroCard(
                        step = currentStep,
                        phase = phase,
                        gripColor = gripColor,
                        compact = true,
                    )
                    BeastmakerHoldCard(
                        step = currentStep,
                        gripColor = gripColor,
                        compact = true,
                    )
                } else {
                    SessionCompleteSummaryCard(proto = proto, intervals = intervals, unit = unit)
                }
            }

            // RIGHT PANE: Step Strip + Giant Timer + Target Force Zone + Action Buttons
            Column(
                modifier = Modifier
                    .weight(0.51f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                StepProgressHeaderRow(
                    intervals = intervals,
                    stepIdx = stepIdx,
                    currentStep = currentStep,
                    phase = phase,
                    collagen = rec.collagen,
                    gripColor = gripColor,
                    onSelectStep = onSelectStep,
                )

                if (currentStep != null && phase != "done") {
                    TimerAndForceCockpitCard(
                        unit = unit,
                        step = currentStep,
                        phase = phase,
                        pausedPhase = pausedPhase,
                        pausedRemainingSec = pausedRemainingSec,
                        remainingSec = remainingSec,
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
// FULL-SCREEN PORTRAIT LAYOUT
// ============================================================================

@Composable
private fun HangboardPortraitFullScreen(
    fromSettings: Boolean,
    unit: String,
    proto: HangboardProtocolSpec,
    rec: FingerRecommendation,
    selectedProtoId: String,
    onSelectProto: (String) -> Unit,
    intervals: List<HangboardInterval>,
    stepIdx: Int,
    currentStep: HangboardInterval?,
    phase: String,
    pausedPhase: String?,
    pausedRemainingSec: Int,
    remainingSec: Int,
    switchBanner: String?,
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
    val gripColor = gripAccentColor(currentStep?.gripType ?: "half_crimp", c)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        // Portrait Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = c.surface2,
                    border = BorderStroke(1.dp, c.borderStrong),
                    modifier = Modifier.clickable(onClick = onClose),
                ) {
                    Text(
                        text = if (fromSettings) "‹ Settings" else "✕ Close",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = c.text,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Beastmaker 2000",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Rotate landscape in mount",
                        fontSize = 11.sp,
                        color = c.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            MotherboardCompactControls(
                unit = unit,
                mb = mb,
                showDemoSlider = showDemoSlider,
                onToggleDemoSlider = onToggleDemoSlider,
                onZeroTare = onZeroTare,
                onConnectOrDisconnectBle = onConnectOrDisconnectBle,
            )
        }

        // Scrollable Portrait Content
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            // Protocol selector row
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
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            val colMsg = if (rec.collagen.ready) {
                "✓ Collagen window ready · ${rec.reason}"
            } else {
                "⏳ Collagen refractory window: ${rec.collagen.hoursRemaining}h remaining until full 6h reset"
            }
            Text(
                text = colMsg,
                fontSize = 12.sp,
                color = if (rec.collagen.ready) c.success else c.warning,
                fontWeight = FontWeight.SemiBold,
            )

            StepProgressHeaderRow(
                intervals = intervals,
                stepIdx = stepIdx,
                currentStep = currentStep,
                phase = phase,
                collagen = null,
                gripColor = gripColor,
                onSelectStep = onSelectStep,
            )

            if (switchBanner != null) {
                GripSwitchAlertBanner(text = switchBanner, accentColor = gripColor)
            }

            if (currentStep != null && phase != "done") {
                HandPositionHeroCard(
                    step = currentStep,
                    phase = phase,
                    gripColor = gripColor,
                    compact = false,
                )

                BeastmakerHoldCard(
                    step = currentStep,
                    gripColor = gripColor,
                    compact = false,
                )

                TimerAndForceCockpitCard(
                    unit = unit,
                    step = currentStep,
                    phase = phase,
                    pausedPhase = pausedPhase,
                    pausedRemainingSec = pausedRemainingSec,
                    remainingSec = remainingSec,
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

        // Pinned Portrait Bottom Controls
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
// SHARED VISUAL BUILDING BLOCKS
// ============================================================================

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
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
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
                    text = "Demo",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (showDemoSlider) c.warning else c.textMuted,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
        }

        val connected = mb.status == "connected"
        val connecting = mb.status == "connecting"
        val batt = mb.batteryPct?.let { " $it%" }.orEmpty()
        val unitLbl = if (unit == "lb") "lb" else "kg"
        val label = when {
            connected -> "● BLE ${formatForceVal(mb.totalKg, unit)}$unitLbl$batt"
            connecting -> "◌ Scanning…"
            mb.status == "simulating" -> "● Sim ${formatForceVal(mb.totalKg, unit)}$unitLbl"
            else -> "Pair Motherboard"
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
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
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
        shape = RoundedCornerShape(11.dp),
        color = accentColor.copy(alpha = if (c.isDark) 0.24f else 0.16f),
        border = BorderStroke(2.dp, accentColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Black,
            color = if (c.isDark) c.text else accentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun HandPositionHeroCard(
    step: HangboardInterval,
    phase: String,
    gripColor: Color,
    compact: Boolean,
) {
    val c = LocalDeckColors.current
    val handBadge = when (step.hand) {
        "left" -> "LEFT HAND ONLY"
        "right" -> "RIGHT HAND ONLY"
        else -> "BOTH HANDS"
    }
    val postureRoleLabel = when (phase) {
        "rest" -> "UP NEXT · SET UP GRIP"
        "prep" -> "GET SET ON HOLDS"
        "hang" -> "ACTIVE GRIP POSITION"
        else -> "HAND POSITION"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = c.surface1,
        border = BorderStroke(2.dp, gripColor.copy(alpha = 0.85f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 11.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = postureRoleLabel,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = gripColor,
                    letterSpacing = 0.6.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (step.gripType == "half_crimp") {
                        Surface(
                            shape = CircleShape,
                            color = c.surface3,
                        ) {
                            Text(
                                text = "THUMB OFF",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = c.textSecondary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = if (step.hand == "both") c.surface3 else gripColor.copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, if (step.hand == "both") c.borderStrong else gripColor),
                    ) {
                        Text(
                            text = handBadge,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (step.hand == "both") c.text else gripColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Text(
                text = step.gripTitle,
                fontSize = if (compact) 20.sp else 23.sp,
                fontWeight = FontWeight.Black,
                color = gripColor,
                lineHeight = if (compact) 23.sp else 26.sp,
            )

            Text(
                text = step.fingersSubtitle,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = c.text,
            )

            FingerPositionDiagram(
                activeFingers = step.activeFingers,
                gripType = step.gripType,
                gripColor = gripColor,
                capsuleHeight = if (compact) 50.dp else 60.dp,
            )
        }
    }
}

@Composable
private fun FingerPositionDiagram(
    activeFingers: List<Boolean>,
    gripType: String,
    gripColor: Color,
    capsuleHeight: Dp,
) {
    val c = LocalDeckColors.current
    val names = listOf("INDEX", "MIDDLE", "RING", "PINKY")
    val jointTag = when (gripType) {
        "front3_drag" -> "OPEN"
        "jug_warmup" -> "JUG"
        else -> "90° PIP"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        names.forEachIndexed { i, fingerName ->
            val isOn = activeFingers.getOrElse(i) { true }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(capsuleHeight)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isOn) gripColor.copy(alpha = if (c.isDark) 0.20f else 0.14f)
                        else c.surface3.copy(alpha = 0.40f),
                    )
                    .border(
                        width = if (isOn) 2.dp else 1.dp,
                        color = if (isOn) gripColor else c.danger.copy(alpha = 0.55f),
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
                        text = if (isOn) jointTag else "OFF HOLD",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isOn) gripColor else c.danger,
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
                                .background(gripColor),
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

@Composable
private fun BeastmakerHoldCard(
    step: HangboardInterval,
    gripColor: Color,
    compact: Boolean,
) {
    val c = LocalDeckColors.current
    val holdDetail = when (step.edgeMm) {
        20 -> "Middle-outer deep 4-finger pockets w/ 20mm inlays (lower edge = 14mm)"
        14 -> "Bottom-outer small 14mm 4-finger edges (below big side pockets)"
        else -> "Top-outer 35mm jugs for relaxed warm-up pulls"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = c.surface1,
        border = BorderStroke(1.dp, c.borderStrong),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = if (compact) 7.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Beastmaker2000BoardCanvas(
                edgeMm = step.edgeMm,
                hand = step.hand,
                accentColor = gripColor,
                isDark = c.isDark,
                modifier = Modifier
                    .width(if (compact) 136.dp else 152.dp)
                    .height(if (compact) 68.dp else 78.dp),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = "BEASTMAKER 2000 HOLD",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.textMuted,
                    letterSpacing = 0.5.sp,
                )
                Text(
                    text = step.holdLabel,
                    fontSize = if (compact) 13.sp else 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.text,
                    lineHeight = 17.sp,
                )
                Text(
                    text = holdDetail,
                    fontSize = 11.sp,
                    color = c.textSecondary,
                    lineHeight = 14.sp,
                )
            }
        }
    }
}

/**
 * Schematic front view of the Beastmaker 2000 hangboard:
 * - Top row: Top Outer 35mm Jugs (L & R) + 45°/35°/20° center slopers
 * - Middle row: Big Side 4-Finger Pockets (L & R) with 20mm wooden inlay reducers + inner 2-finger pockets
 * - Bottom row: Lower Outer 14mm Small Edges (L & R) + inner small pockets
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
    val slotFill = if (isDark) Color(0xFF1D1610) else Color(0xFF8C7258)
    val inlayFill = if (isDark) Color(0xFF8B6843) else Color(0xFFEADBC4)

    val leftActive = hand == "both" || hand == "left"
    val rightActive = hand == "both" || hand == "right"

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val boardR = CornerRadius(w * 0.08f, w * 0.08f)
        val slotR = CornerRadius(w * 0.03f, w * 0.03f)

        // Outer wooden BM2000 board body
        drawRoundRect(
            color = woodFill,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = boardR,
        )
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
                // Glowing active bottom lip where fingers pull
                drawLine(
                    color = accentColor,
                    start = Offset(tl.x + 3f, tl.y + sz.height - 1.5f),
                    end = Offset(tl.x + sz.width - 3f, tl.y + sz.height - 1.5f),
                    strokeWidth = 3.8f,
                )
            }
        }

        // 1. TOP ROW: Top Outer Jugs (35mm) + Center Slopers
        drawHoldSlot(0.06f, 0.10f, 0.22f, 0.16f, active = edgeMm == 35 && leftActive)
        drawHoldSlot(0.32f, 0.11f, 0.11f, 0.13f, active = false)
        drawHoldSlot(0.45f, 0.10f, 0.10f, 0.14f, active = false)
        drawHoldSlot(0.57f, 0.11f, 0.11f, 0.13f, active = false)
        drawHoldSlot(0.72f, 0.10f, 0.22f, 0.16f, active = edgeMm == 35 && rightActive)

        // 2. MIDDLE ROW: Big Outer Side 4-Finger Pockets + 20mm Inlays!
        fun drawSidePocketWith20mmInlay(xFrac: Float, active: Boolean) {
            val tl = Offset(w * xFrac, h * 0.35f)
            val sz = Size(w * 0.24f, h * 0.29f)
            // Deep native pocket recess
            drawRoundRect(
                color = slotFill,
                topLeft = tl,
                size = sz,
                cornerRadius = slotR,
            )
            // Wooden 20mm inlay block inserted into pocket depth (upper half of pocket)
            val inlaySz = Size(sz.width - 4f, sz.height * 0.42f)
            drawRoundRect(
                color = if (active) accentColor.copy(alpha = 0.50f) else inlayFill,
                topLeft = Offset(tl.x + 2f, tl.y + 2f),
                size = inlaySz,
                cornerRadius = CornerRadius(w * 0.02f, w * 0.02f),
            )
            if (active) {
                // Highlight active 20mm reduced pocket & bottom pull lip
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.26f),
                    topLeft = tl,
                    size = sz,
                    cornerRadius = slotR,
                )
                drawRoundRect(
                    color = accentColor,
                    topLeft = tl,
                    size = sz,
                    cornerRadius = slotR,
                    style = Stroke(width = 3f),
                )
                drawLine(
                    color = accentColor,
                    start = Offset(tl.x + 3f, tl.y + sz.height - 1.5f),
                    end = Offset(tl.x + sz.width - 3f, tl.y + sz.height - 1.5f),
                    strokeWidth = 4.2f,
                )
            }
        }

        drawSidePocketWith20mmInlay(0.06f, active = edgeMm == 20 && leftActive)
        // Inner 2-finger & center pockets
        drawHoldSlot(0.34f, 0.40f, 0.09f, 0.20f, active = false)
        drawHoldSlot(0.46f, 0.42f, 0.08f, 0.18f, active = false)
        drawHoldSlot(0.57f, 0.40f, 0.09f, 0.20f, active = false)
        drawSidePocketWith20mmInlay(0.70f, active = edgeMm == 20 && rightActive)

        // 3. BOTTOM ROW: Lower Outer 14mm Small Edges (distinctly below the Big Side Pockets!)
        drawHoldSlot(0.07f, 0.75f, 0.22f, 0.13f, active = edgeMm == 14 && leftActive)
        drawHoldSlot(0.34f, 0.76f, 0.09f, 0.12f, active = false)
        drawHoldSlot(0.46f, 0.76f, 0.08f, 0.12f, active = false)
        drawHoldSlot(0.57f, 0.76f, 0.09f, 0.12f, active = false)
        drawHoldSlot(0.71f, 0.75f, 0.22f, 0.13f, active = edgeMm == 14 && rightActive)
    }
}

@Composable
private fun StepProgressHeaderRow(
    intervals: List<HangboardInterval>,
    stepIdx: Int,
    currentStep: HangboardInterval?,
    phase: String,
    collagen: CollagenStatus?,
    gripColor: Color,
    onSelectStep: (Int) -> Unit,
) {
    val c = LocalDeckColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val prefix = if (phase == "rest") "UP NEXT · " else ""
            val stepText = if (currentStep != null && phase != "done") {
                "$prefix${currentStep.blockLabel} (${stepIdx + 1}/${intervals.size})"
            } else {
                "All ${intervals.size} Intervals Complete"
            }
            Text(
                text = stepText,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp,
                color = gripColor,
            )
            if (collagen != null) {
                Text(
                    text = if (collagen.ready) "✓ 6h Collagen Ready" else "⏳ ${collagen.hoursRemaining}h to 6h reset",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (collagen.ready) c.success else c.warning,
                )
            }
        }

        // Segmented Step Bars (wrapped in tall 28dp hit target for chalky fingers)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            intervals.forEachIndexed { idx, item ->
                val itemAccent = gripAccentColor(item.gripType, c)
                val segColor = when {
                    item.done -> c.success
                    idx == stepIdx && phase != "done" -> itemAccent
                    else -> itemAccent.copy(alpha = 0.22f)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp)
                        .clickable { onSelectStep(idx) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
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
    step: HangboardInterval,
    phase: String,
    pausedPhase: String?,
    pausedRemainingSec: Int,
    remainingSec: Int,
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
    val inZone = mb.totalKg >= step.minKg && (step.uncappedTop || mb.totalKg <= step.maxKg)
    val overZone = !step.uncappedTop && mb.totalKg > step.maxKg
    val cardBorder = when {
        phase == "hang" && overZone -> c.danger
        phase == "hang" -> c.success
        phase == "prep" -> c.warning
        else -> c.borderStrong
    }

    val isPaused = phase == "idle" && pausedPhase != null && pausedRemainingSec > 0
    val phaseBadgeText = when {
        isPaused && pausedPhase == "rest" -> "PAUSED REST"
        isPaused && pausedPhase == "hang" -> "PAUSED PULL"
        isPaused -> "PAUSED"
        phase == "prep" -> "GET SET"
        phase == "hang" -> "PULL / HOLD"
        phase == "rest" -> "REST · UP NEXT"
        else -> "READY"
    }
    val phaseColor = when {
        isPaused -> c.warning
        phase == "hang" -> c.success
        phase == "prep" -> c.warning
        phase == "rest" -> gripColor
        else -> c.textSecondary
    }
    val timerDisplay = when {
        isPaused -> "${pausedRemainingSec}s"
        phase == "prep" || phase == "hang" || phase == "rest" -> "${remainingSec}s"
        else -> "${step.hangSec}s"
    }

    Surface(
        shape = RoundedCornerShape(15.dp),
        color = c.surface1,
        border = BorderStroke(if (phase == "hang") 2.dp else 1.dp, cardBorder),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (landscape) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = 13.dp, vertical = if (landscape) 9.dp else 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Giant Countdown + Target / Live Force Row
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
                            letterSpacing = 0.6.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = timerDisplay,
                        style = TabularMonoStyle,
                        fontSize = if (landscape) 50.sp else 54.sp,
                        fontWeight = FontWeight.Black,
                        color = if (phase == "hang") c.success else c.text,
                        lineHeight = if (landscape) 54.sp else 58.sp,
                    )
                    if (phase == "idle") {
                        Text(
                            text = "${step.hangSec}s pull · ${step.restSec}s rest",
                            fontSize = 11.sp,
                            color = c.textMuted,
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val maxStr = if (step.uncappedTop) "MAX" else formatForceVal(step.maxKg, unit)
                    Text(
                        text = "Target ${formatForceVal(step.minKg, unit)}–$maxStr $unitLbl",
                        style = TabularMonoStyle,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = c.accent,
                    )

                    if (mb.status == "connected" || mb.status == "simulating") {
                        val forceColor = when {
                            overZone -> c.danger
                            inZone -> c.success
                            else -> c.text
                        }
                        Text(
                            text = formatForceWithUnit(mb.totalKg, unit),
                            style = TabularMonoStyle,
                            fontSize = if (landscape) 26.sp else 28.sp,
                            fontWeight = FontWeight.Black,
                            color = forceColor,
                        )
                        val rPct = (100 - mb.leftPct).coerceIn(0, 100)
                        Text(
                            text = "L ${mb.leftPct}% · R $rPct%",
                            style = TabularMonoStyle,
                            fontSize = 11.sp,
                            color = c.textSecondary,
                        )
                    } else {
                        Text(
                            text = "~${formatForceWithUnit(step.targetKg, unit)}",
                            style = TabularMonoStyle,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textSecondary,
                        )
                    }

                    if (step.kind != "test") {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { onNudgeOffset(-1.0) },
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(38.dp),
                            ) {
                                Text(if (unit == "lb") "-2 lb" else "-1 kg", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { onNudgeOffset(+1.0) },
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(38.dp),
                            ) {
                                Text(if (unit == "lb") "+2 lb" else "+1 kg", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // High-visibility Target Zone Force Gauge Bar
            TargetZoneForceBar(
                liveKg = mb.totalKg,
                minKg = step.minKg,
                maxKg = step.maxKg,
                targetKg = step.targetKg,
                uncappedTop = step.uncappedTop,
                c = c,
            )

            Spacer(modifier = Modifier.height(5.dp))

            Text(
                text = step.cue,
                fontSize = 12.sp,
                color = c.textSecondary,
                maxLines = if (landscape) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (showDemoSlider) {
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
                            .height(28.dp),
                    )
                }
            }
        }
    }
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
            .height(16.dp)
            .clip(CircleShape),
    ) {
        val w = size.width
        val h = size.height
        val r = CornerRadius(h / 2f, h / 2f)

        // Base track
        drawRoundRect(color = c.surface3, size = Size(w, h), cornerRadius = r)

        // Shaded target zone window [minKg .. maxKg]
        val zoneStart = w * minRatio
        val zoneWidth = (w * (maxRatio - minRatio)).coerceAtLeast(4f)
        drawRect(
            color = c.success.copy(alpha = if (c.isDark) 0.25f else 0.20f),
            topLeft = Offset(zoneStart, 0f),
            size = Size(zoneWidth, h),
        )

        // Live force fill
        if (liveRatio > 0.005f) {
            drawRoundRect(
                color = fillColor,
                size = Size((w * liveRatio).coerceAtLeast(6f), h),
                cornerRadius = r,
            )
        }

        // Crisp target window boundary ticks
        drawLine(
            color = c.success,
            start = Offset(zoneStart, 0f),
            end = Offset(zoneStart, h),
            strokeWidth = 2.5f,
        )
        if (!uncappedTop) {
            val zoneEnd = w * maxRatio
            drawLine(
                color = c.success,
                start = Offset(zoneEnd, 0f),
                end = Offset(zoneEnd, h),
                strokeWidth = 2.5f,
            )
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
    val peak = intervals.mapNotNull { it.peakKg }.maxOrNull()
    Surface(
        shape = RoundedCornerShape(15.dp),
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
            Text(proto.name, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = c.text, textAlign = TextAlign.Center)
            val peakSuffix = peak?.let { " · Peak ${formatForceWithUnit(it, unit)}" }.orEmpty()
            Text(
                text = "$doneCount/${intervals.size} intervals logged$peakSuffix",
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
                        text = "Save Finger Session ($doneCount/${intervals.size} reps) ✓",
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
            "idle" -> {
                val idleBtnText = when {
                    hasPausedTimer && pausedPhase == "rest" -> "Resume Rest (${pausedRemainingSec}s) →"
                    hasPausedTimer && pausedPhase == "hang" -> "Resume Pull (${pausedRemainingSec}s) →"
                    hasPausedTimer -> "Resume (${pausedRemainingSec}s) →"
                    doneCount == 0 -> "Start Guided Timer →"
                    else -> "Next Rep (3s Prep) →"
                }
                Button(
                    onClick = onStartPrep,
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    Text(
                        text = idleBtnText,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                if (doneCount > 0) {
                    Button(
                        onClick = onSaveSession,
                        colors = ButtonDefaults.buttonColors(containerColor = c.success, contentColor = c.accentFg),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(44.dp),
                    ) {
                        Text("Save ($doneCount) ✓", fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
            "rest" -> {
                OutlinedButton(
                    onClick = onPause,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(0.35f)
                        .height(44.dp),
                ) {
                    Text("Pause", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onStartPrep,
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(0.65f)
                        .height(44.dp),
                ) {
                    Text("Skip Rest → 3s Prep ›", fontWeight = FontWeight.ExtraBold)
                }
            }
            else -> {
                // "prep" or "hang"
                OutlinedButton(
                    onClick = onPause,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(0.42f)
                        .height(44.dp),
                ) {
                    Text("Pause", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onSkipCurrentRep,
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(0.58f)
                        .height(44.dp),
                ) {
                    Text("Skip Rep ›", fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}
