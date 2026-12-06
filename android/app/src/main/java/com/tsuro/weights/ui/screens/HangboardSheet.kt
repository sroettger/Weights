package com.tsuro.weights.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsuro.weights.domain.HangboardEngine
import com.tsuro.weights.domain.ScienceEngine
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.ui.WeightsViewModel
import com.tsuro.weights.ui.theme.LocalDeckColors
import com.tsuro.weights.ui.theme.TabularMonoStyle
import kotlinx.coroutines.delay
import kotlin.math.max

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HangboardCoachSheet(
    state: WeightsState,
    viewModel: WeightsViewModel,
    onRequestBlePermissionAndConnect: () -> Unit,
) {
    val c = LocalDeckColors.current
    val mb by viewModel.motherboard.collectAsState()
    val rec = remember(state.athlete) { HangboardEngine.recommendFingerProtocol(state.athlete) }
    var selectedProtoId by remember { mutableStateOf(rec.protocolId) }

    val (proto, basePlan) = remember(state.athlete, selectedProtoId) {
        HangboardEngine.buildHangboardPlan(state.athlete, selectedProtoId)
    }
    var intervals by remember(selectedProtoId) {
        mutableStateOf(basePlan)
    }
    var stepIdx by remember(selectedProtoId) { mutableIntStateOf(0) }
    var phase by remember(selectedProtoId) { mutableStateOf("idle") } // "idle" | "prep" | "hang" | "rest" | "done"
    var remainingSec by remember(selectedProtoId) { mutableIntStateOf(0) }
    var repPeakKg by remember { mutableDoubleStateOf(0.0) }
    var repSamplesSum by remember { mutableDoubleStateOf(0.0) }
    var repSamplesCount by remember { mutableIntStateOf(0) }
    var aboveThresholdSinceMs by remember { mutableLongStateOf(0L) }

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

    // Turn off Motherboard LEDs when closing sheet
    DisposableEffect(Unit) {
        onDispose {
            viewModel.motherboardBle.setLed("off")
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

    // Auto-start hang on sustained pull (>= 180ms debounce so chalking/brushing doesn't false-trigger)
    LaunchedEffect(mb.totalKg, phase, currentStep, mb.status) {
        if ((phase == "idle" || phase == "prep") && currentStep != null && mb.status != "disconnected") {
            val trigger = max(7.0, currentStep.minKg * 0.55)
            if (mb.totalKg >= trigger) {
                val nowElapsed = SystemClock.elapsedRealtime()
                if (aboveThresholdSinceMs == 0L) {
                    aboveThresholdSinceMs = nowElapsed
                    delay(185L)
                    if ((phase == "idle" || phase == "prep") && viewModel.motherboard.value.totalKg >= trigger) {
                        val liveForce = viewModel.motherboard.value.totalKg
                        aboveThresholdSinceMs = 0L
                        repPeakKg = liveForce
                        repSamplesSum = liveForce
                        repSamplesCount = 1
                        viewModel.soundAndHaptics.playSetLogged(state.settings.sound)
                        phase = "hang"
                        remainingSec = currentStep.hangSec
                    }
                } else if (nowElapsed - aboveThresholdSinceMs >= 180L) {
                    aboveThresholdSinceMs = 0L
                    repPeakKg = mb.totalKg
                    repSamplesSum = mb.totalKg
                    repSamplesCount = 1
                    viewModel.soundAndHaptics.playSetLogged(state.settings.sound)
                    phase = "hang"
                    remainingSec = currentStep.hangSec
                }
            } else {
                aboveThresholdSinceMs = 0L
            }
        } else {
            aboveThresholdSinceMs = 0L
        }
    }

    // 1s Interval Timer Loop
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
                        viewModel.soundAndHaptics.playRestComplete(
                            soundEnabled = state.settings.sound,
                            stationTitle = st.blockLabel,
                            showBackgroundAlert = false,
                        )
                        val mean = if (repSamplesCount > 0) repSamplesSum / repSamplesCount else st.targetKg
                        val peak = if (repPeakKg > 0.0) repPeakKg else st.targetKg
                        val updated = intervals.toMutableList().also {
                            it[stepIdx] = st.copy(done = true, peakKg = peak, meanKg = mean)
                        }
                        intervals = updated
                        if (st.restSec > 0 && stepIdx < updated.lastIndex) {
                            phase = "rest"
                            remainingSec = st.restSec
                        } else if (stepIdx < updated.lastIndex) {
                            stepIdx += 1
                            phase = "prep"
                            remainingSec = 3
                        } else {
                            phase = "done"
                        }
                    }
                    "rest" -> {
                        if (stepIdx < intervals.lastIndex) {
                            stepIdx += 1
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        // BLE Motherboard Bar
        Surface(
            shape = RoundedCornerShape(13.dp),
            color = c.surface2,
            border = BorderStroke(1.dp, c.borderStrong),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("BEASTMAKER 2000 · GRIPTONITE BLE", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                        val battSuffix = mb.batteryPct?.let { " · $it%" }.orEmpty()
                        val statusStr = when (mb.status) {
                            "connected" -> "● Connected (${mb.deviceName}$battSuffix)"
                            "connecting" -> "◌ Scanning for Motherboard…"
                            "simulating" -> "● Demo Force Gauge Active"
                            else -> "○ Timer-Only / BLE Disconnected"
                        }
                        Text(statusStr, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (mb.status == "connected") c.success else c.textSecondary)
                        if (mb.status == "connected" || mb.status == "simulating") {
                            val rPct = (100 - mb.leftPct).coerceIn(0, 100)
                            Text(
                                text = "Live ${ScienceEngine.formatKgNumber(mb.totalKg)} kg · Balance L ${mb.leftPct}% / R $rPct%",
                                style = TabularMonoStyle,
                                fontSize = 11.sp,
                                color = c.accent,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (mb.status == "connected") {
                            OutlinedButton(onClick = { viewModel.motherboardBle.zeroTare() }, shape = RoundedCornerShape(9.dp)) {
                                Text("Zero", fontSize = 12.sp)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                if (mb.status == "connected" || mb.status == "simulating") viewModel.motherboardBle.disconnect()
                                else onRequestBlePermissionAndConnect()
                            },
                            shape = RoundedCornerShape(9.dp),
                        ) {
                            Text(if (mb.status == "connected") "Disconnect" else "Pair BLE", fontSize = 12.sp)
                        }
                    }
                }
                if (mb.errorMessage.isNotBlank()) {
                    Text(mb.errorMessage, fontSize = 11.sp, color = c.warning)
                }
                // Optional Demo Pull Force Slider for testing target zones anywhere
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Demo kg:", fontSize = 11.sp, color = c.textMuted)
                    Slider(
                        value = mb.totalKg.toFloat(),
                        onValueChange = { viewModel.motherboardBle.setSimulatedForce(it.toDouble()) },
                        valueRange = 0f..110f,
                        modifier = Modifier.weight(1f),
                    )
                    Text("${ScienceEngine.formatKgNumber(mb.totalKg)} kg", style = TabularMonoStyle, fontSize = 12.sp, color = c.accent)
                }
            }
        }

        // Collagen Refractory Window Banner
        val colMsg = if (rec.collagen.ready) {
            "✓ Collagen window ready · ${rec.reason}"
        } else {
            "⏳ Collagen refractory window: ${rec.collagen.hoursRemaining}h remaining until full 6h reset"
        }
        Text(colMsg, fontSize = 12.sp, color = if (rec.collagen.ready) c.success else c.warning, fontWeight = FontWeight.SemiBold)

        // 4 Protocol Tabs
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            HangboardEngine.PROTOCOLS.values.forEach { p ->
                val star = if (p.id == rec.protocolId) "★ " else ""
                DeckChip(
                    label = "$star${p.shortLabel}",
                    selected = selectedProtoId == p.id,
                    onClick = { selectedProtoId = p.id },
                )
            }
        }

        // Active Interval Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, if (phase == "hang") c.success else c.borderStrong),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(proto.name, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = c.text)
                Text(proto.summary, fontSize = 12.sp, color = c.textSecondary)

                if (currentStep != null && phase != "done") {
                    Surface(shape = RoundedCornerShape(12.dp), color = c.surface2, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    text = "${currentStep.blockLabel} · Step ${stepIdx + 1}/${intervals.size}",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp,
                                    color = c.warning,
                                )
                                Text(
                                    text = "Target ${ScienceEngine.formatKgNumber(currentStep.minKg)}–${if (currentStep.uncappedTop) "MAX" else ScienceEngine.formatKgNumber(currentStep.maxKg)} kg",
                                    style = TabularMonoStyle,
                                    fontSize = 12.sp,
                                    color = c.accent,
                                )
                            }
                            Text(currentStep.gripLabel, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = c.text)
                            Text(currentStep.cue, fontSize = 12.sp, color = c.textSecondary)

                            // Live Force vs Target Band Bar
                            val inZone = mb.totalKg >= currentStep.minKg && (currentStep.uncappedTop || mb.totalKg <= currentStep.maxKg)
                            val overZone = !currentStep.uncappedTop && mb.totalKg > currentStep.maxKg
                            val gaugeColor = when {
                                overZone -> c.danger
                                inZone -> c.success
                                else -> c.warning
                            }
                            val ratio = (mb.totalKg / max(10.0, currentStep.targetKg * 1.25)).toFloat().coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { ratio },
                                color = gaugeColor,
                                trackColor = c.surface3,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(9.dp)
                                    .clip(CircleShape),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val bigReadout = when (phase) {
                                    "prep" -> "PREP ${remainingSec}s"
                                    "hang" -> "HANG ${remainingSec}s"
                                    "rest" -> "REST ${remainingSec}s"
                                    else -> "${currentStep.hangSec}s Hang / ${currentStep.restSec}s Rest"
                                }
                                Text(bigReadout, style = TabularMonoStyle, fontSize = 24.sp, color = if (phase == "hang") c.success else c.text)
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    OutlinedButton(onClick = { viewModel.nudgeHangboardTargetOffset(-1.0) }, shape = RoundedCornerShape(8.dp)) {
                                        Text("-1kg", fontSize = 11.sp)
                                    }
                                    OutlinedButton(onClick = { viewModel.nudgeHangboardTargetOffset(+1.0) }, shape = RoundedCornerShape(8.dp)) {
                                        Text("+1kg", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    // Step Dots
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        intervals.forEachIndexed { idx, item ->
                            val dotColor = when {
                                item.done -> c.success
                                idx == stepIdx -> c.warning
                                else -> c.surface3
                            }
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                                    .clickable {
                                        stepIdx = idx
                                        phase = "idle"
                                    },
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (phase == "idle") {
                            Button(
                                onClick = {
                                    phase = "prep"
                                    remainingSec = 3
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Start Guided Timer →", fontWeight = FontWeight.ExtraBold)
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    viewModel.motherboardBle.setLed("off")
                                    phase = "idle"
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(0.45f),
                            ) {
                                Text("Pause")
                            }
                            Button(
                                onClick = {
                                    viewModel.motherboardBle.setLed("off")
                                    val st = intervals[stepIdx]
                                    intervals = intervals.toMutableList().also {
                                        it[stepIdx] = st.copy(done = true, peakKg = st.targetKg, meanKg = st.targetKg)
                                    }
                                    if (stepIdx < intervals.lastIndex) {
                                        stepIdx += 1
                                        phase = "prep"
                                        remainingSec = 3
                                    } else {
                                        phase = "done"
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(0.55f),
                            ) {
                                Text("Skip Step ›", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (phase == "done" || intervals.any { it.done }) {
                    Button(
                        onClick = { viewModel.saveHangboardSession(proto.id, intervals) },
                        colors = ButtonDefaults.buttonColors(containerColor = c.success, contentColor = c.accentFg),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Save Finger Session (${intervals.count { it.done }}/${intervals.size} reps) ✓", fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}
