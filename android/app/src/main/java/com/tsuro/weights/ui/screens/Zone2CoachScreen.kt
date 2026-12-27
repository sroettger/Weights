package com.tsuro.weights.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsuro.weights.domain.ProgressAnalytics
import com.tsuro.weights.domain.ScienceEngine
import com.tsuro.weights.model.CardioHrPoint
import com.tsuro.weights.model.TimedHrSample
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.ui.WeightsViewModel
import com.tsuro.weights.ui.theme.LocalDeckColors
import com.tsuro.weights.ui.theme.TabularMonoStyle
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

private data class Zone2ModalityOption(
    val id: String,
    val emoji: String,
    val label: String,
    val tip: String,
    val supportsSpeed: Boolean,
)

private val ZONE2_MODALITIES = listOf(
    Zone2ModalityOption("treadmill", "🏃", "Incline Walk / Run", "8–12% incline at 5.2–6.0 km/h or easy jog · zero joint pounding", true),
    Zone2ModalityOption("bike", "🚴", "Indoor Bike", "Steady 75–85 RPM · ideal for podcasts or watching a show", false),
    Zone2ModalityOption("outdoor_run", "🌲", "Outdoor Run / Walk", "Jog easy; walk 30–60s whenever HR drifts above your Zone 2 cap", true),
    Zone2ModalityOption("elliptical", "🌀", "Elliptical / Ascent", "Low-impact full-body steady rhythm · easy to hold exact HR", false),
    Zone2ModalityOption("rower", "🛶", "Concept2 Rower", "Relaxed 18–22 spm aerobic paddle · easy nasal breathing", false),
    Zone2ModalityOption("climbmill", "🪜", "Stair Climber", "Level 5–8 steady steps · great climbing leg endurance", false),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Zone2CoachScreen(
    state: WeightsState,
    viewModel: WeightsViewModel,
    onRequestBleWatchConnect: () -> Unit,
) {
    val c = LocalDeckColors.current
    val liveHr by viewModel.liveHr.collectAsState()
    val z2Summary = remember(state) { ProgressAnalytics.computeZone2Summary(state) }
    val z2MinBpm = z2Summary.z2MinBpm
    val z2MaxBpm = z2Summary.z2MaxBpm
    val z2MidBpm = (z2MinBpm + z2MaxBpm) / 2.0

    val remainingWeekly = (z2Summary.weeklyTargetMin - z2Summary.thisWeekZone2Min).coerceAtLeast(0)
    val defaultDurationMin = remember {
        when {
            remainingWeekly in 20..50 -> ((remainingWeekly + 2) / 5) * 5
            remainingWeekly > 50 -> 40
            else -> 35
        }
    }

    var selectedModality by remember { mutableStateOf(ZONE2_MODALITIES.first()) }
    var targetMinutes by remember { mutableIntStateOf(defaultDurationMin) }
    var eyesFreeAudio by remember { mutableStateOf(true) }
    var speedKmh by remember {
        mutableDoubleStateOf(
            ScienceEngine.defaultZone2TreadmillKmh(state.athlete).coerceIn(4.5, 13.0),
        )
    }

    var running by remember { mutableStateOf(false) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var z2BankedSec by remember { mutableIntStateOf(0) }
    var vo2BankedSec by remember { mutableIntStateOf(0) }
    var startedAtMs by remember { mutableLongStateOf(0L) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var showTargetPicker by remember { mutableStateOf(false) }

    val hrTrace = remember { mutableStateListOf<CardioHrPoint>() }
    val timedSamples = remember { mutableStateListOf<TimedHrSample>() }

    // Eyes-free audio zone guard state (15s drift debounce + 45s cooldown)
    var outZoneStreakSec by remember { mutableIntStateOf(0) }
    var lastAlertElapsedSec by remember { mutableIntStateOf(-999) }
    var wasOutOfZone by remember { mutableStateOf(false) }

    val targetSec = targetMinutes * 60
    val remainingSec = (targetSec - elapsedSec).coerceAtLeast(0)
    val liveBpm = liveHr.bpm

    val onRequestClose: () -> Unit = {
        if (elapsedSec >= 30) {
            confirmDiscard = true
        } else {
            viewModel.closeModal()
        }
    }
    BackHandler(onBack = onRequestClose)

    // 1-second timer, HR trace recorder & eyes-free audio/haptic zone guard
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        if (startedAtMs == 0L) startedAtMs = System.currentTimeMillis()
        while (running) {
            delay(1000L)
            elapsedSec += 1
            val bpm = viewModel.liveHr.value.bpm
            if (bpm != null && bpm in 40..225) {
                val nowMs = System.currentTimeMillis()
                if (elapsedSec % 2 == 0 || hrTrace.isEmpty()) {
                    hrTrace.add(CardioHrPoint(sec = elapsedSec, bpm = bpm))
                    if (hrTrace.size > 900) hrTrace.removeAt(0)
                }
                if (elapsedSec % 5 == 0 || timedSamples.isEmpty()) {
                    timedSamples.add(TimedHrSample(timestampMs = nowMs, bpm = bpm))
                }
                val inZ2 = bpm in (z2MinBpm - 3)..(z2MaxBpm + 4)
                if (inZ2) z2BankedSec += 1
                val rhr = state.athlete.baselineRhr.coerceIn(38, 105)
                val mhr = max(rhr + 45, state.athlete.maxHr)
                val vo2MinBpm = (rhr + 0.85 * (mhr - rhr)).roundToInt()
                if (bpm >= vo2MinBpm) vo2BankedSec += 1

                // Eyes-free audio/haptic zone cues (skip first 60s cardiac-lag ramp)
                if (eyesFreeAudio && elapsedSec >= 60) {
                    val tooHigh = bpm > z2MaxBpm + 4
                    val tooLow = bpm < z2MinBpm - 4
                    if (tooHigh || tooLow) {
                        outZoneStreakSec += 1
                        if (outZoneStreakSec >= 15 && elapsedSec - lastAlertElapsedSec >= 45) {
                            if (tooHigh) {
                                viewModel.soundAndHaptics.playZone2TooHigh(state.settings.sound)
                            } else {
                                viewModel.soundAndHaptics.playZone2TooLow(state.settings.sound)
                            }
                            lastAlertElapsedSec = elapsedSec
                            wasOutOfZone = true
                        }
                    } else {
                        if (wasOutOfZone && inZ2) {
                            viewModel.soundAndHaptics.playZone2InZone(state.settings.sound)
                            wasOutOfZone = false
                        }
                        outZoneStreakSec = 0
                    }
                }
            }
            if (elapsedSec >= targetSec) {
                viewModel.soundAndHaptics.playRestComplete(
                    soundEnabled = state.settings.sound,
                    stationTitle = "Zone 2 Complete · ${selectedModality.label}",
                    showBackgroundAlert = false,
                )
                running = false
            }
        }
    }

    val zoneStatus = when {
        liveBpm == null -> "no_hr"
        elapsedSec < 60 && running -> if (liveBpm > z2MaxBpm + 5) "high" else "ramp"
        liveBpm > z2MaxBpm + 4 -> "high"
        liveBpm < z2MinBpm - 3 -> "low"
        else -> "in_zone"
    }
    val statusColor = when (zoneStatus) {
        "in_zone" -> c.success
        "high" -> c.danger
        "low" -> c.warning
        "ramp" -> c.teal
        else -> c.textSecondary
    }
    val statusHeadline = when (zoneStatus) {
        "in_zone" -> "✓ IN ZONE 2 · CRUISE & ENJOY YOUR PODCAST"
        "high" -> "↓ TOO HIGH ($liveBpm bpm) · EASE PACE OR WALK 30s"
        "low" -> "↑ TOO LOW ($liveBpm bpm) · BUMP INCLINE OR SPEED"
        "ramp" -> "RAMPING UP · HOLD STEADY (CARDIAC LAG)"
        else -> "TARGET $z2MinBpm–$z2MaxBpm BPM · CONVERSATIONAL PACE"
    }

    val avgBpm = remember(hrTrace.size) {
        hrTrace.takeIf { it.isNotEmpty() }?.map { it.bpm }?.average()?.roundToInt()
    }
    val peakBpm = remember(hrTrace.size) {
        hrTrace.maxOfOrNull { it.bpm }
    }
    val liveEfficiencyKmh = if (selectedModality.supportsSpeed && avgBpm != null && avgBpm in 90..195) {
        round((speedKmh * (z2MidBpm / avgBpm.toDouble())) * 100.0) / 100.0
    } else {
        null
    }

    fun finishAndSave(manualFullMinutes: Int? = null) {
        running = false
        val durMin = manualFullMinutes ?: max(1, (elapsedSec / 60.0).roundToInt())
        val bankedMin = when {
            manualFullMinutes != null -> (manualFullMinutes * 0.85).roundToInt().coerceAtLeast(1)
            hrTrace.size >= 5 -> max(1, (z2BankedSec / 60.0).roundToInt()).coerceAtMost(durMin)
            else -> durMin
        }
        val vo2Min = if (hrTrace.size >= 5) (vo2BankedSec / 60.0).roundToInt() else 0
        val startMs = if (startedAtMs > 0L) startedAtMs else System.currentTimeMillis() - durMin * 60_000L
        viewModel.completeStandaloneZone2Session(
            modality = selectedModality.id,
            label = selectedModality.label,
            durationMin = durMin,
            zone2Min = bankedMin,
            vo2Min = vo2Min,
            avgBpm = avgBpm,
            peakBpm = peakBpm,
            avgKmh = if (selectedModality.supportsSpeed) speedKmh else null,
            startedAtMs = startMs,
            timedHrSamples = timedSamples.toList(),
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    TextButton(
                        onClick = onRequestClose,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text("← Back", color = c.textSecondary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Zone 2 · RHR Builder",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp,
                            color = c.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Target $z2MinBpm–$z2MaxBpm bpm (60–70% HRR) · RHR ${state.athlete.todayRhr} bpm",
                            fontSize = 11.sp,
                            color = c.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // Live Watch HR Quick-Connect Pill
                Surface(
                    shape = CircleShape,
                    color = if (liveBpm != null) c.successSoft else c.surface2,
                    border = BorderStroke(1.dp, if (liveBpm != null) c.success else c.borderStrong),
                    modifier = Modifier.clickable { onRequestBleWatchConnect() },
                ) {
                    Text(
                        text = if (liveBpm != null) "♥ $liveBpm" else "♥ Watch",
                        style = TabularMonoStyle,
                        fontSize = 12.sp,
                        color = if (liveBpm != null) c.success else c.textSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            // Weekly Zone 2 Target Progress Bar
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = c.surface1,
                border = BorderStroke(1.dp, c.teal.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val liveAddedMin = (z2BankedSec / 60.0).roundToInt()
                    val projectedWeek = z2Summary.thisWeekZone2Min + liveAddedMin
                    val target = z2Summary.weeklyTargetMin.coerceAtLeast(1)
                    val pct = (projectedWeek.toFloat() / target.toFloat()).coerceIn(0f, 1f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "THIS WEEK: $projectedWeek / ${z2Summary.weeklyTargetMin} min ZONE 2",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (projectedWeek >= z2Summary.weeklyTargetMin && z2Summary.weeklyTargetMin > 0) c.success else c.teal,
                        )
                        Text(
                            text = "Goal ✎",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showTargetPicker = !showTargetPicker }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(c.surface3),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(pct)
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(if (pct >= 1f) c.success else c.teal),
                        )
                    }
                    Text(
                        text = "Tracked separately from gym visits · Outside runs/rides auto-sync from Health Connect",
                        fontSize = 10.sp,
                        color = c.textMuted,
                    )

                    if (showTargetPicker) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(60, 90, 120, 150, 180).forEach { mins ->
                                val active = z2Summary.weeklyTargetMin == mins
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (active) c.teal else c.surface2,
                                    border = BorderStroke(1.dp, if (active) c.teal else c.borderStrong),
                                    modifier = Modifier.clickable {
                                        viewModel.setWeeklyZone2Target(mins)
                                        showTargetPicker = false
                                    },
                                ) {
                                    Text(
                                        text = "${mins}m/wk",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (active) c.accentFg else c.text,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Modality Picker
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                ZONE2_MODALITIES.forEach { opt ->
                    val active = opt.id == selectedModality.id
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) c.accent else c.surface1,
                        border = BorderStroke(1.dp, if (active) c.accent else c.borderStrong),
                        modifier = Modifier.clickable { selectedModality = opt },
                    ) {
                        Text(
                            text = "${opt.emoji} ${opt.label}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) c.accentFg else c.text,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            // Duration presets (when not yet running or before finishing)
            if (!running && elapsedSec == 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    listOf(20, 30, 40, 50, 60).forEach { mins ->
                        val active = targetMinutes == mins
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = if (active) c.teal else c.surface1,
                            border = BorderStroke(1.dp, if (active) c.teal else c.borderStrong),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { targetMinutes = mins },
                        ) {
                            Text(
                                text = "${mins}m",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (active) c.accentFg else c.textSecondary,
                                modifier = Modifier.padding(vertical = 8.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
            }

            // Main Live Zone 2 Cockpit Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = c.surface1,
                border = BorderStroke(if (running) 2.dp else 1.dp, if (running) statusColor else c.borderStrong),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Status Pill
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = statusColor.copy(alpha = 0.16f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = statusHeadline,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }

                    // Timer + Live BPM Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("REMAINING", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = c.textMuted)
                            Text(
                                text = String.format(java.util.Locale.US, "%02d:%02d", remainingSec / 60, remainingSec % 60),
                                style = TabularMonoStyle,
                                fontSize = 46.sp,
                                fontWeight = FontWeight.Black,
                                color = c.text,
                            )
                            Text(
                                text = "Elapsed ${elapsedSec / 60}m ${elapsedSec % 60}s · Banked ${String.format(java.util.Locale.US, "%.1f", z2BankedSec / 60.0)}m Z2",
                                style = TabularMonoStyle,
                                fontSize = 11.sp,
                                color = c.teal,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("LIVE HR", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = c.textMuted)
                            Text(
                                text = liveBpm?.toString() ?: "—",
                                style = TabularMonoStyle,
                                fontSize = 40.sp,
                                fontWeight = FontWeight.Black,
                                color = statusColor,
                            )
                            Text(
                                text = if (avgBpm != null) "Avg $avgBpm · Zone $z2MinBpm–$z2MaxBpm" else "Zone $z2MinBpm–$z2MaxBpm bpm",
                                style = TabularMonoStyle,
                                fontSize = 11.sp,
                                color = c.textSecondary,
                            )
                        }
                    }

                    // Live Zone 2 HR Band Graph
                    Zone2LiveHrChart(
                        points = hrTrace,
                        targetMinBpm = z2MinBpm,
                        targetMaxBpm = z2MaxBpm,
                        totalSec = max(targetSec, elapsedSec),
                        lineColor = statusColor,
                    )

                    Text(
                        text = selectedModality.tip,
                        fontSize = 11.sp,
                        color = c.textSecondary,
                    )

                    // Optional Treadmill / Run Speed & Efficiency Row
                    if (selectedModality.supportsSpeed) {
                        Surface(
                            shape = RoundedCornerShape(11.dp),
                            color = c.surface2,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("SPEED & EFFICIENCY", fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                                    Text(
                                        text = "${ScienceEngine.formatKgNumber(speedKmh)} km/h (${ScienceEngine.formatPaceMinPerKm(speedKmh)})",
                                        style = TabularMonoStyle,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = c.text,
                                    )
                                    if (liveEfficiencyKmh != null) {
                                        Text(
                                            text = "Efficiency: ${ScienceEngine.formatKgNumber(liveEfficiencyKmh)} km/h @ ${z2MidBpm.roundToInt()} bpm",
                                            fontSize = 10.sp,
                                            color = c.teal,
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = { speedKmh = (speedKmh - 0.5).coerceAtLeast(3.5) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                        modifier = Modifier.height(36.dp),
                                    ) { Text("-0.5", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                    OutlinedButton(
                                        onClick = { speedKmh = (speedKmh + 0.5).coerceAtMost(16.0) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                        modifier = Modifier.height(36.dp),
                                    ) { Text("+0.5", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                }
                            }
                        }
                    }

                    // Eyes-Free Audio Guard Toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.surface2)
                            .clickable { eyesFreeAudio = !eyesFreeAudio }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("🔔 Eyes-Free Zone Guard", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.text)
                            Text("Gentle chime only if HR drifts out of Zone 2 for 15s (podcast-friendly)", fontSize = 10.sp, color = c.textMuted)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(checked = eyesFreeAudio, onCheckedChange = { eyesFreeAudio = it })
                    }
                }
            }

            // Primary Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { running = !running },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (running) c.warning else c.accent,
                        contentColor = c.accentFg,
                    ),
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(50.dp),
                ) {
                    Text(
                        text = when {
                            running -> "Pause"
                            elapsedSec > 0 -> "Resume"
                            else -> "Start ${targetMinutes}m Zone 2 →"
                        },
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                    )
                }
                if (elapsedSec >= 60) {
                    Button(
                        onClick = { finishAndSave() },
                        colors = ButtonDefaults.buttonColors(containerColor = c.success, contentColor = c.accentFg),
                        shape = RoundedCornerShape(13.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                    ) {
                        Text("Finish & Save", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    }
                } else {
                    OutlinedButton(
                        onClick = { finishAndSave(manualFullMinutes = targetMinutes) },
                        shape = RoundedCornerShape(13.dp),
                        modifier = Modifier
                            .weight(0.95f)
                            .height(50.dp),
                    ) {
                        Text("Log ${targetMinutes}m Now", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = c.teal)
                    }
                }
            }

            if (running || elapsedSec > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { targetMinutes = (targetMinutes + 5).coerceAtMost(90) },
                        modifier = Modifier.weight(1f),
                    ) { Text("+5 min", fontWeight = FontWeight.Bold) }
                    if (liveHr.status == "disconnected") {
                        OutlinedButton(
                            onClick = { viewModel.bleHr.startSimulation(state.wearable.deviceType) },
                            modifier = Modifier.weight(1f),
                        ) { Text("Demo HR", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            containerColor = c.surface1,
            title = { Text("Leave Zone 2 session?", color = c.text, fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "You have ${elapsedSec / 60}m ${elapsedSec % 60}s recorded. Save it to your weekly Zone 2 total or discard?",
                    color = c.textSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        finishAndSave()
                    },
                ) { Text("Save & Close", color = c.success, fontWeight = FontWeight.ExtraBold) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmDiscard = false }) { Text("Keep Going", color = c.textSecondary) }
                    TextButton(
                        onClick = {
                            confirmDiscard = false
                            viewModel.closeModal()
                        },
                    ) { Text("Discard", color = c.danger, fontWeight = FontWeight.Bold) }
                }
            },
        )
    }
}

@Composable
private fun Zone2LiveHrChart(
    points: List<CardioHrPoint>,
    targetMinBpm: Int,
    targetMaxBpm: Int,
    totalSec: Int,
    lineColor: Color,
) {
    val c = LocalDeckColors.current
    val yMin = min(targetMinBpm - 24, (points.minOfOrNull { it.bpm } ?: targetMinBpm) - 6).coerceAtLeast(50)
    val yMax = max(targetMaxBpm + 20, (points.maxOfOrNull { it.bpm } ?: targetMaxBpm) + 6).coerceAtMost(210)
    val yRange = (yMax - yMin).coerceAtLeast(25).toFloat()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(112.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.surface2),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            val w = size.width
            val h = size.height
            fun yFor(bpm: Int): Float = h * (1f - ((bpm - yMin).toFloat() / yRange).coerceIn(0f, 1f))

            // Shaded green Zone 2 band
            val bandTop = yFor(targetMaxBpm)
            val bandBottom = yFor(targetMinBpm)
            drawRect(
                color = c.success.copy(alpha = 0.16f),
                topLeft = Offset(0f, bandTop),
                size = Size(w, (bandBottom - bandTop).coerceAtLeast(4f)),
            )
            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            drawLine(
                color = c.success.copy(alpha = 0.55f),
                start = Offset(0f, bandTop),
                end = Offset(w, bandTop),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dash,
            )
            drawLine(
                color = c.success.copy(alpha = 0.55f),
                start = Offset(0f, bandBottom),
                end = Offset(w, bandBottom),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dash,
            )

            if (points.size >= 2) {
                val maxX = max(totalSec, points.last().sec).coerceAtLeast(60).toFloat()
                val path = Path()
                points.forEachIndexed { idx, pt ->
                    val x = (pt.sec.toFloat() / maxX).coerceIn(0f, 1f) * w
                    val y = yFor(pt.bpm)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                val last = points.last()
                val lx = (last.sec.toFloat() / maxX).coerceIn(0f, 1f) * w
                val ly = yFor(last.bpm)
                drawCircle(color = lineColor, radius = 4.5.dp.toPx(), center = Offset(lx, ly))
            }
        }
        if (points.size < 2) {
            Text(
                text = "Zone 2 band $targetMinBpm–$targetMaxBpm bpm · Connect watch for live HR curve",
                fontSize = 11.sp,
                color = c.textMuted,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}
