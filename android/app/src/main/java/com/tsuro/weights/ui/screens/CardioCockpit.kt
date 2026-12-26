package com.tsuro.weights.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsuro.weights.domain.ScienceEngine
import com.tsuro.weights.model.CardioHrPoint
import com.tsuro.weights.model.TimerState
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.model.WorkoutStep
import com.tsuro.weights.ui.WeightsViewModel
import com.tsuro.weights.ui.theme.LocalDeckColors
import com.tsuro.weights.ui.theme.StationDeckColors
import com.tsuro.weights.ui.theme.TabularMonoStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private fun formatClockMmSs(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
}

@Composable
fun CardioLiveCockpit(
    state: WeightsState,
    step: WorkoutStep,
    timerRemainingSec: Int,
    viewModel: WeightsViewModel,
    modifier: Modifier = Modifier,
) {
    val c = LocalDeckColors.current
    val liveHr by viewModel.liveHr.collectAsState()
    val timer = state.timer
    val timerMatchesStep = timer.stepId.isBlank() || timer.stepId == step.id
    val isThisTimerActive = timerMatchesStep && timer.running && (timer.mode == "cardio" || timer.mode == "warmup")
    val isThisTimerDone = timerMatchesStep && timer.notifiedComplete && (timer.mode == "cardio" || timer.mode == "warmup")
    val totalDur = if (isThisTimerActive) max(60, timer.durationSec) else max(60, step.durationSec)
    val elapsedSec = when {
        isThisTimerActive -> (totalDur - timerRemainingSec).coerceIn(0, totalDur)
        isThisTimerDone -> totalDur
        else -> 0
    }
    val rhr = state.athlete.todayRhr.takeIf { it in 38..105 } ?: state.athlete.baselineRhr.coerceIn(40, 100)
    val maxHr = max(rhr + 45, state.athlete.maxHr)

    val timeline = remember(step.cardioMode, totalDur, elapsedSec, rhr, maxHr) {
        ScienceEngine.buildCardioTimeline(
            cardioMode = step.cardioMode,
            totalDurationSec = totalDur,
            elapsedSec = elapsedSec,
            restingHr = rhr,
            maxHr = maxHr,
        )
    }
    val liveBpm = liveHr.bpm?.takeIf { it > 35 }
    val guidance = remember(step, state.athlete, timeline, liveBpm, isThisTimerActive, timer.paused) {
        ScienceEngine.evaluateCardioPaceGuidance(
            step = step,
            athlete = state.athlete,
            timeline = timeline,
            liveBpm = liveBpm,
            timerRunning = isThisTimerActive && !timer.paused,
        )
    }

    val isVo2 = step.cardioMode == "vo2_4x3"
    val vo2SummaryLabel = remember(timeline.segments) {
        val workSegs = timeline.segments.filter { it.kind == "work" }
        val recSegs = timeline.segments.filter { it.kind == "recovery" }
        fun fmtMin(sec: Int): String = if (sec % 60 == 0) "${sec / 60}m" else String.format(Locale.US, "%.1fm", sec / 60.0)
        if (workSegs.isEmpty()) {
            ""
        } else {
            val wStr = "${workSegs.size}×${fmtMin(workSegs.first().durationSec)}"
            val rStr = recSegs.firstOrNull()?.let { " + ${recSegs.size}×${fmtMin(it.durationSec)}" }.orEmpty()
            wStr + rStr
        }
    }
    val seg = timeline.currentSegment
    val segAccent = when {
        timeline.isPreWorkRampWindow && isThisTimerActive -> c.warning
        seg.kind == "recovery" -> c.teal
        seg.kind == "work" -> if (c.isDark) Color(0xFFF97316) else Color(0xFFEA580C)
        else -> c.accent
    }
    val guidanceColor = when (guidance.status) {
        "in_zone" -> c.success
        "ramping" -> c.teal
        "recovery" -> c.teal
        "slow_down" -> c.danger
        "ramp_belt_now", "speed_up", "speed_up_small" -> c.warning
        else -> c.accent
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 1. INTERVAL COUNTDOWN & VO2 TIMELINE CARD
        Surface(
            shape = RoundedCornerShape(13.dp),
            color = c.surface2,
            border = BorderStroke(1.5.dp, segAccent.copy(alpha = 0.75f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val badgeLabel = when {
                            timer.paused && isThisTimerActive -> "⏸ PAUSED · ${seg.label}"
                            timeline.isPreWorkRampWindow && isThisTimerActive -> "⚡ NEXT PUSH IN ${timeline.remainingInSegmentSec}s"
                            seg.kind == "work" -> "🔥 ${seg.label}"
                            seg.kind == "recovery" -> "💨 ${seg.label}"
                            else -> seg.label
                        }
                        Text(
                            text = badgeLabel,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            color = segAccent,
                            letterSpacing = 0.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val primaryClock = when {
                                isThisTimerDone -> "00:00"
                                isThisTimerActive -> formatClockMmSs(timeline.remainingInSegmentSec)
                                else -> formatClockMmSs(seg.durationSec)
                            }
                            Text(
                                text = primaryClock,
                                style = TabularMonoStyle,
                                fontSize = 36.sp,
                                fontWeight = FontWeight.Black,
                                color = if (isThisTimerDone || (guidance.status == "in_zone" && seg.kind == "work")) c.success else c.text,
                                lineHeight = 38.sp,
                            )
                            val subClock = when {
                                isThisTimerDone -> "completed · tap Finish below"
                                isThisTimerActive && isVo2 -> "interval left · ${formatClockMmSs(timeline.remainingTotalSec)} total"
                                isVo2 && vo2SummaryLabel.isNotBlank() -> "per push · ${formatClockMmSs(totalDur)} total ($vo2SummaryLabel)"
                                isVo2 -> "per push · ${formatClockMmSs(totalDur)} total"
                                else -> if (isThisTimerActive) "remaining" else "target duration"
                            }
                            Text(
                                text = subClock,
                                fontSize = 11.sp,
                                color = c.textSecondary,
                                modifier = Modifier.padding(bottom = 5.dp),
                            )
                        }
                    }

                    // Live BPM + % HRR Readout
                    Column(horizontalAlignment = Alignment.End) {
                        if (liveBpm != null) {
                            val zoneInfo = ScienceEngine.computeHrZone(liveBpm, rhr, maxHr)
                            val bpmColor = when {
                                liveBpm > seg.targetMaxBpm + 4 -> c.danger
                                liveBpm in seg.targetMinBpm..seg.targetMaxBpm -> c.success
                                seg.kind == "recovery" -> c.teal
                                else -> c.warning
                            }
                            Text(
                                text = "♥ $liveBpm",
                                style = TabularMonoStyle,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Black,
                                color = bpmColor,
                            )
                            Text(
                                text = "${zoneInfo.pctHrr}% HRR · ${seg.targetMinBpm}–${seg.targetMaxBpm}",
                                style = TabularMonoStyle,
                                fontSize = 10.sp,
                                color = c.textSecondary,
                            )
                        } else {
                            Text(
                                text = "Target HR",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.textMuted,
                            )
                            Text(
                                text = "${seg.targetMinBpm}–${seg.targetMaxBpm} bpm",
                                style = TabularMonoStyle,
                                fontSize = 14.sp,
                                color = c.accent,
                            )
                        }
                    }
                }

                // Segmented 4×3m + 3×2m Interval Timeline Bar
                if (timeline.segments.size > 1) {
                    Vo2IntervalTimelineBar(
                        timeline = timeline,
                        isRunning = isThisTimerActive || isThisTimerDone,
                        workColor = if (c.isDark) Color(0xFFF97316) else Color(0xFFEA580C),
                        recColor = c.teal,
                        doneColor = c.success,
                    )
                }
            }
        }

        // 2. REAL-TIME SPEED / PACE FEEDBACK CARD ("HOW FAST SHOULD I RUN?")
        Surface(
            shape = RoundedCornerShape(13.dp),
            color = guidanceColor.copy(alpha = if (c.isDark) 0.16f else 0.11f),
            border = BorderStroke(1.5.dp, guidanceColor.copy(alpha = 0.85f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = if (step.stationId == "c_treadmill") "PACE & TREADMILL SPEED COACH" else "INTENSITY & PACE COACH",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = guidanceColor,
                    letterSpacing = 0.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (step.stationId == "c_treadmill") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Base ${ScienceEngine.formatKgNumber(guidance.baseWorkKmh)} km/h",
                            style = TabularMonoStyle,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.textSecondary,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SmallSpeedNudgePill(label = "−0.5", c = c) {
                                viewModel.nudgeCardioSpeedKmh(-0.5, isVo2 = isVo2)
                            }
                            SmallSpeedNudgePill(label = "+0.5", c = c) {
                                viewModel.nudgeCardioSpeedKmh(+0.5, isVo2 = isVo2)
                            }
                        }
                    }
                }

                Text(
                    text = guidance.headline,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    color = if (c.isDark) c.text else guidanceColor,
                    lineHeight = 19.sp,
                )
                Text(
                    text = guidance.subtext,
                    fontSize = 11.sp,
                    color = c.textSecondary,
                    lineHeight = 15.sp,
                )
            }
        }

        // 3. LIVE HEART RATE TELEMETRY GRAPH (with 4x3m Interval Columns & Target Zone Band)
        Surface(
            shape = RoundedCornerShape(13.dp),
            color = c.surface2,
            border = BorderStroke(1.dp, c.borderStrong),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isVo2) {
                            val prefix = vo2SummaryLabel.substringBefore(" +").ifBlank { "VO₂" }
                            "HR GRAPH · $prefix VO₂"
                        } else {
                            "LIVE HEART RATE GRAPH"
                        },
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = c.textMuted,
                        letterSpacing = 0.4.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val zoneLabel = if (isVo2) "VO₂ ≥${timeline.workTargetMinBpm}" else "In Zone"
                    val peakBpm = step.cardioHrTrace.maxOfOrNull { it.bpm }
                        ?: state.activeSession?.bpmSamples?.takeLast(60)?.maxOrNull()
                    val statsText = buildString {
                        append("$zoneLabel: ${formatClockMmSs(guidance.vo2SecondsBanked)}")
                        if (peakBpm != null && peakBpm > 0) {
                            append(" · Peak $peakBpm")
                        }
                    }
                    Text(
                        text = statsText,
                        style = TabularMonoStyle,
                        fontSize = 10.sp,
                        maxLines = 1,
                        color = if (guidance.vo2SecondsBanked > 0) c.success else c.textSecondary,
                    )
                }

                val preStartRolling = state.activeSession?.bpmSamples?.takeLast(90).orEmpty()
                Vo2HeartRateGraphCanvas(
                    trace = step.cardioHrTrace,
                    preStartSamples = preStartRolling,
                    liveBpm = liveBpm,
                    timeline = timeline,
                    totalDurationSec = totalDur,
                    timerStarted = isThisTimerActive || step.cardioHrTrace.isNotEmpty(),
                    restingHr = rhr,
                    maxHr = maxHr,
                    c = c,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 132.dp)
                        .height(138.dp),
                )
            }
        }
    }
}

@Composable
private fun SmallSpeedNudgePill(
    label: String,
    c: StationDeckColors,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = c.surface1,
        border = BorderStroke(1.dp, c.borderStrong),
        modifier = Modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 36.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = label,
                style = TabularMonoStyle,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                color = c.text,
            )
        }
    }
}

@Composable
private fun Vo2IntervalTimelineBar(
    timeline: ScienceEngine.CardioTimelineSnapshot,
    isRunning: Boolean,
    workColor: Color,
    recColor: Color,
    doneColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        timeline.segments.forEach { seg ->
            val weight = seg.durationSec.toFloat().coerceAtLeast(1f)
            val isWork = seg.kind == "work"
            val baseColor = if (isWork) workColor else recColor
            val isPast = isRunning && timeline.elapsedTotalSec >= seg.endSec
            val isCurrent = seg.index == timeline.currentSegment.index && isRunning
            val fillRatio = when {
                isPast -> 1f
                isCurrent -> (timeline.elapsedInSegmentSec.toFloat() / seg.durationSec.toFloat()).coerceIn(0.05f, 1f)
                else -> 0f
            }

            Box(
                modifier = Modifier
                    .weight(weight)
                    .height(if (isWork) 12.dp else 7.dp)
                    .clip(CircleShape)
                    .background(baseColor.copy(alpha = if (isWork) 0.24f else 0.18f)),
            ) {
                if (fillRatio > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fillRatio)
                            .background(if (isPast) doneColor else baseColor),
                    )
                }
            }
        }
    }
}

@Composable
private fun Vo2HeartRateGraphCanvas(
    trace: List<CardioHrPoint>,
    preStartSamples: List<Int>,
    liveBpm: Int?,
    timeline: ScienceEngine.CardioTimelineSnapshot,
    totalDurationSec: Int,
    timerStarted: Boolean,
    restingHr: Int,
    maxHr: Int,
    c: StationDeckColors,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val axisStyle = remember(c.textMuted) {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = c.textMuted,
        )
    }

    val allBpms = buildList {
        trace.forEach { add(it.bpm) }
        if (!timerStarted) preStartSamples.forEach { add(it) }
        if (liveBpm != null) add(liveBpm)
    }

    val yMin = min(
        (restingHr + 25).coerceAtMost(timeline.workTargetMinBpm - 32),
        (allBpms.minOrNull() ?: 110) - 6,
    ).coerceIn(45, 130)
    val yMax = max(
        max(maxHr, timeline.workTargetMaxBpm + 8),
        (allBpms.maxOrNull() ?: timeline.workTargetMaxBpm) + 5,
    ).coerceIn(yMin + 35, 220)

    val workColTint = if (c.isDark) Color(0x16F97316) else Color(0x14EA580C)
    val targetBandFill = c.success.copy(alpha = if (c.isDark) 0.17f else 0.13f)
    val targetBandLine = c.success.copy(alpha = 0.65f)
    val vo2CurveColor = if (c.isDark) Color(0xFFF97316) else Color(0xFFEA580C)

    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(c.surface1),
    ) {
        val rightAxisPad = 28.dp.toPx()
        val topPad = 8.dp.toPx()
        val bottomPad = 14.dp.toPx()
        val leftPad = 6.dp.toPx()
        val plotW = (size.width - leftPad - rightAxisPad).coerceAtLeast(10f)
        val plotH = (size.height - topPad - bottomPad).coerceAtLeast(10f)

        fun bpmToY(bpm: Double): Float {
            val frac = ((bpm - yMin) / (yMax - yMin).toDouble()).toFloat().coerceIn(0f, 1f)
            return topPad + plotH * (1f - frac)
        }

        fun secToX(sec: Double): Float {
            val frac = (sec / max(1, totalDurationSec).toDouble()).toFloat().coerceIn(0f, 1f)
            return leftPad + plotW * frac
        }

        // 1. Background 4x3m Work Interval Columns
        if (timeline.segments.size > 1) {
            timeline.segments.forEach { seg ->
                val x0 = secToX(seg.startSec.toDouble())
                val x1 = secToX(seg.endSec.toDouble())
                if (seg.kind == "work") {
                    drawRect(
                        color = workColTint,
                        topLeft = Offset(x0, topPad),
                        size = Size((x1 - x0).coerceAtLeast(1f), plotH),
                    )
                }
                val labelLayout = textMeasurer.measure(seg.shortLabel, axisStyle)
                val cx = (x0 + x1) / 2f - labelLayout.size.width / 2f
                if (x1 - x0 >= labelLayout.size.width + 2f) {
                    drawText(
                        textLayoutResult = labelLayout,
                        topLeft = Offset(cx, topPad + plotH + 1.dp.toPx()),
                    )
                }
            }
        } else {
            val startLbl = textMeasurer.measure("0m", axisStyle)
            val endLbl = textMeasurer.measure("${totalDurationSec / 60}m", axisStyle)
            drawText(startLbl, topLeft = Offset(leftPad, topPad + plotH + 1.dp.toPx()))
            drawText(endLbl, topLeft = Offset(leftPad + plotW - endLbl.size.width, topPad + plotH + 1.dp.toPx()))
        }

        // 2. Shaded Target Heart-Rate Band (Z4-Z5 for VO2max, Z2 for Zone 2)
        val yBandTop = bpmToY(timeline.workTargetMaxBpm.toDouble())
        val yBandBot = bpmToY(timeline.workTargetMinBpm.toDouble())
        drawRect(
            color = targetBandFill,
            topLeft = Offset(leftPad, yBandTop),
            size = Size(plotW, (yBandBot - yBandTop).coerceAtLeast(3f)),
        )
        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        drawLine(
            color = targetBandLine,
            start = Offset(leftPad, yBandTop),
            end = Offset(leftPad + plotW, yBandTop),
            strokeWidth = 1.4f,
            pathEffect = dash,
        )
        drawLine(
            color = targetBandLine,
            start = Offset(leftPad, yBandBot),
            end = Offset(leftPad + plotW, yBandBot),
            strokeWidth = 1.4f,
            pathEffect = dash,
        )

        // Right-hand BPM Axis Labels
        val maxLbl = textMeasurer.measure("${timeline.workTargetMaxBpm}", axisStyle)
        val minLbl = textMeasurer.measure("${timeline.workTargetMinBpm}", axisStyle)
        val lowAxisBpm = ((yMin + 5) / 10) * 10
        val lowLbl = textMeasurer.measure("$lowAxisBpm", axisStyle)
        drawText(maxLbl, topLeft = Offset(leftPad + plotW + 3.dp.toPx(), (yBandTop - maxLbl.size.height / 2f).coerceAtLeast(0f)))
        drawText(minLbl, topLeft = Offset(leftPad + plotW + 3.dp.toPx(), (yBandBot - minLbl.size.height / 2f).coerceAtMost(topPad + plotH - minLbl.size.height)))
        val yLow = bpmToY(lowAxisBpm.toDouble())
        if (yLow - yBandBot > 14.dp.toPx()) {
            drawText(lowLbl, topLeft = Offset(leftPad + plotW + 3.dp.toPx(), yLow - lowLbl.size.height / 2f))
        }

        // 3. Ghost Ideal Pacer Curve across 4x3m intervals (guides cardiac kinetics visually!)
        if (timeline.segments.size > 1) {
            val ghostPath = Path()
            val midWorkBpm = (timeline.workTargetMinBpm + timeline.workTargetMaxBpm) / 2.0
            val baseStartBpm = (restingHr + 0.55 * (maxHr - restingHr))
            ghostPath.moveTo(secToX(0.0), bpmToY(baseStartBpm))
            timeline.segments.forEach { seg ->
                if (seg.kind == "work") {
                    val rampReachSec = min(seg.endSec.toDouble(), seg.startSec + 60.0)
                    ghostPath.lineTo(secToX(rampReachSec), bpmToY(midWorkBpm))
                    ghostPath.lineTo(secToX(seg.endSec.toDouble()), bpmToY(midWorkBpm + 2.0))
                } else {
                    val valleyBpm = (seg.targetMinBpm + seg.targetMaxBpm) / 2.0
                    ghostPath.lineTo(secToX(seg.endSec.toDouble()), bpmToY(valleyBpm))
                }
            }
            drawPath(
                path = ghostPath,
                color = c.textMuted.copy(alpha = if (trace.isEmpty()) 0.42f else 0.22f),
                style = Stroke(width = 1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)),
            )
        }

        // 4. Vertical "NOW" Playhead Cursor when timer is active
        if (timerStarted && timeline.elapsedTotalSec in 1 until totalDurationSec) {
            val nowX = secToX(timeline.elapsedTotalSec.toDouble())
            drawLine(
                color = c.textSecondary.copy(alpha = 0.45f),
                start = Offset(nowX, topPad),
                end = Offset(nowX, topPad + plotH),
                strokeWidth = 1.3.dp.toPx(),
            )
        }

        // 5. Live Heart Rate Curve (either elapsed-second trace or pre-start rolling preview)
        val plotPoints: List<Offset> = when {
            timerStarted && trace.isNotEmpty() -> {
                val base = trace.map { Offset(secToX(it.sec.toDouble()), bpmToY(it.bpm.toDouble())) }.toMutableList()
                if (liveBpm != null && timeline.elapsedTotalSec > trace.last().sec) {
                    base += Offset(secToX(timeline.elapsedTotalSec.toDouble()), bpmToY(liveBpm.toDouble()))
                }
                base
            }
            !timerStarted && preStartSamples.isNotEmpty() -> {
                val n = preStartSamples.size
                preStartSamples.mapIndexed { idx, bpm ->
                    val frac = if (n <= 1) 1f else idx.toFloat() / (n - 1).toFloat()
                    Offset(leftPad + plotW * frac, bpmToY(bpm.toDouble()))
                }
            }
            liveBpm != null -> {
                val x = if (timerStarted) secToX(timeline.elapsedTotalSec.toDouble()) else leftPad + plotW * 0.5f
                listOf(Offset(x, bpmToY(liveBpm.toDouble())))
            }
            else -> emptyList()
        }

        if (plotPoints.size >= 2) {
            val linePath = Path().apply {
                moveTo(plotPoints.first().x, plotPoints.first().y)
                for (i in 1 until plotPoints.size) {
                    lineTo(plotPoints[i].x, plotPoints[i].y)
                }
            }
            val fillPath = Path().apply {
                addPath(linePath)
                lineTo(plotPoints.last().x, topPad + plotH)
                lineTo(plotPoints.first().x, topPad + plotH)
                close()
            }
            val activeStrokeColor = if (timeline.segments.size > 1) vo2CurveColor else c.accent
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(activeStrokeColor.copy(alpha = 0.30f), activeStrokeColor.copy(alpha = 0.02f)),
                    startY = topPad,
                    endY = topPad + plotH,
                ),
            )
            drawPath(
                path = linePath,
                color = activeStrokeColor,
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        // Glowing live BPM tip dot
        plotPoints.lastOrNull()?.let { tip ->
            val tipColor = if (liveBpm != null && liveBpm >= timeline.workTargetMinBpm) c.success else vo2CurveColor
            drawCircle(color = tipColor.copy(alpha = 0.28f), radius = 6.dp.toPx(), center = tip)
            drawCircle(color = tipColor, radius = 3.3.dp.toPx(), center = tip)
        }
    }
}

@Composable
fun CardioTimedDockContent(
    step: WorkoutStep,
    timer: TimerState,
    onStart: () -> Unit,
    onTogglePause: () -> Unit,
    onSkipSegment: () -> Unit,
    onAdjustMin: (Int) -> Unit,
    onFinishStep: () -> Unit,
    onSkipStep: () -> Unit = onFinishStep,
) {
    val c = LocalDeckColors.current
    val isVo2 = step.cardioMode == "vo2_4x3"
    val timerMatchesStep = timer.stepId.isBlank() || timer.stepId == step.id
    val isRunning = timerMatchesStep && timer.running && (timer.mode == "warmup" || timer.mode == "cardio")
    val isDone = timerMatchesStep && timer.notifiedComplete && (timer.mode == "warmup" || timer.mode == "cardio")

    Column(
        modifier = Modifier.padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isRunning) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onTogglePause,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(0.28f)
                        .height(44.dp),
                ) {
                    Text(
                        text = if (timer.paused) "Resume" else "Pause",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (timer.paused) c.warning else c.text,
                    )
                }

                if (isVo2) {
                    OutlinedButton(
                        onClick = onSkipSegment,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(0.42f)
                            .height(44.dp),
                    ) {
                        Text(
                            text = "Next Interval ›",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.accent,
                            maxLines = 1,
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = { onAdjustMin(-60) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(0.21f)
                            .height(44.dp),
                    ) {
                        Text("-1m", style = TabularMonoStyle, fontSize = 12.sp, color = c.text)
                    }
                    OutlinedButton(
                        onClick = { onAdjustMin(+60) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier
                            .weight(0.21f)
                            .height(44.dp),
                    ) {
                        Text("+1m", style = TabularMonoStyle, fontSize = 12.sp, color = c.text)
                    }
                }

                Button(
                    onClick = onFinishStep,
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .weight(0.30f)
                        .height(44.dp),
                ) {
                    Text("Done →", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }
            }
        } else if (isDone) {
            Button(
                onClick = onFinishStep,
                colors = ButtonDefaults.buttonColors(containerColor = c.success, contentColor = c.accentFg),
                shape = RoundedCornerShape(13.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(
                    text = if (isVo2) "VO₂max Complete · Finish Workout →" else "Timer Complete · Next Station →",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                )
            }
        } else {
            val mins = (step.durationSec / 60).coerceAtLeast(1)
            val startLabel = when (step.cardioMode) {
                "vo2_4x3" -> "Start ${String.format(Locale.US, "%02d:00", mins)} VO₂ Intervals →"
                "warmup" -> "Start ${String.format(Locale.US, "%02d:00", mins)} Warm-up →"
                else -> "Start ${String.format(Locale.US, "%02d:00", mins)} Zone 2 →"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onSkipStep,
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier
                        .weight(0.28f)
                        .height(48.dp),
                ) {
                    Text("Skip ›", color = c.textSecondary, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onStart,
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier
                        .weight(0.72f)
                        .height(48.dp),
                ) {
                    Text(startLabel, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                }
            }
        }
    }
}
