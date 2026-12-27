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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsuro.weights.data.HealthConnectManager
import com.tsuro.weights.domain.AiProgressReport
import com.tsuro.weights.domain.AreaProgressSummary
import com.tsuro.weights.domain.FingerProgressSummary
import com.tsuro.weights.domain.LiftProgressSeries
import com.tsuro.weights.domain.PlanChangeProposal
import com.tsuro.weights.domain.ProgressAnalytics
import com.tsuro.weights.domain.ScienceEngine
import com.tsuro.weights.domain.TrendPoint
import com.tsuro.weights.domain.Vo2ProgressSummary
import com.tsuro.weights.domain.WeeklyFrequencySummary
import com.tsuro.weights.domain.Zone2ProgressSummary
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.ui.WeightsViewModel
import com.tsuro.weights.ui.theme.LocalDeckColors
import com.tsuro.weights.ui.theme.TabularMonoStyle
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

@Composable
fun ProgressScreen(
    fromSettings: Boolean,
    state: WeightsState,
    viewModel: WeightsViewModel,
    onRequestHealthConnect: () -> Unit,
) {
    val c = LocalDeckColors.current
    val snapshot = remember(state.athlete, state.history, state.settings.unit, state.wearable.googleHealthSummary) {
        ProgressAnalytics.computeSnapshot(state)
    }
    val report by viewModel.progressReport.collectAsState()
    val reportBusy by viewModel.progressReportBusy.collectAsState()
    val reportError by viewModel.progressReportError.collectAsState()
    val appliedIds by viewModel.appliedProposalIds.collectAsState()
    val aiKeySet by viewModel.aiKeySet.collectAsState()
    val aiModel by viewModel.aiModel.collectAsState()
    val hcUi by viewModel.healthConnectUi.collectAsState()
    val syncBusy by viewModel.syncBusy.collectAsState()

    var selectedAreaId by remember { mutableStateOf("all") }
    var selectedLiftId by remember { mutableStateOf<String?>(null) }
    var showLogVo2Dialog by remember { mutableStateOf(false) }

    val activeArea = snapshot.areas.firstOrNull { it.areaId == selectedAreaId }
        ?: snapshot.areas.firstOrNull()
    val activeLift = selectedLiftId?.let { id -> activeArea?.lifts?.firstOrNull { it.stationId == id } }

    val onClose: () -> Unit = { viewModel.closeModal() }
    BackHandler(onBack = onClose)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top Chrome
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.surface1,
                    border = BorderStroke(1.dp, c.borderStrong),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onClose),
                ) {
                    Text(
                        text = if (fromSettings) "‹ Settings" else "‹ Back",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.text,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    )
                }

                Text(
                    text = "Progress & Coach",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.text,
                )

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.surface1,
                    border = BorderStroke(1.dp, c.borderStrong),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !syncBusy) {
                            if (hcUi.hasAnyReadPermission) {
                                viewModel.syncHealthConnectNow(silent = false)
                            } else {
                                onRequestHealthConnect()
                            }
                        },
                ) {
                    Text(
                        text = if (syncBusy) "Syncing…" else "↻ Health",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.teal,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            }
            HorizontalDivider(color = c.border)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 1. AI Progress Coach & Plan Proposals
                AiProgressCoachCard(
                    report = report,
                    busy = reportBusy,
                    errorText = reportError,
                    aiKeySet = aiKeySet,
                    aiModel = aiModel,
                    appliedIds = appliedIds,
                    onRunAnalysis = { viewModel.runProgressAnalysis() },
                    onApplyProposals = { selected -> viewModel.applyProgressProposals(selected) },
                    onOpenSettings = { viewModel.openModal("settings") },
                )

                // 2. Weekly Training Frequency
                WeeklyFrequencyCard(frequency = snapshot.frequency)

                // 3. Strength Progress by Muscle Area
                if (activeArea != null) {
                    StrengthByAreaCard(
                        areas = snapshot.areas,
                        selectedArea = activeArea,
                        selectedLift = activeLift,
                        onSelectArea = { id ->
                            selectedAreaId = id
                            selectedLiftId = null
                        },
                        onSelectLift = { liftId ->
                            selectedLiftId = if (selectedLiftId == liftId) null else liftId
                        },
                    )
                }

                // 4. Zone 2 Aerobic Base & RHR Correlation
                Zone2AerobicProgressCard(
                    zone2 = snapshot.zone2,
                    rhrCurrent = snapshot.vo2.rhrCurrent,
                    onStartZone2 = { viewModel.openModal("zone2") },
                    onSetTargetMin = { viewModel.setWeeklyZone2Target(it) },
                )

                // 5. VO2max & Cardio Fitness
                Vo2MaxProgressCard(
                    vo2 = snapshot.vo2,
                    hasHcVo2Perm = hcUi.grantedPermissions.contains(HealthConnectManager.PERM_READ_VO2_MAX),
                    hcAvailable = hcUi.isAvailable,
                    onLogManualVo2 = { showLogVo2Dialog = true },
                    onRequestHcPermissions = onRequestHealthConnect,
                )

                // 5. Dedicated Home Finger & Tendon Training Card (completely separate from gym visits)
                if (ScienceEngine.isClimberAthlete(state.athlete) || snapshot.finger.totalSessions > 0) {
                    FingerTendonProgressCard(
                        finger = snapshot.finger,
                        unit = state.settings.unit,
                        onOpenHangboard = { viewModel.openModal("hangboard") },
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }

    if (showLogVo2Dialog) {
        LogVo2MaxDialog(
            initialValue = snapshot.vo2.headlineVo2Max,
            onDismiss = { showLogVo2Dialog = false },
            onSave = { v ->
                showLogVo2Dialog = false
                viewModel.logManualVo2Max(v)
            },
        )
    }
}

@Composable
private fun AiProgressCoachCard(
    report: AiProgressReport?,
    busy: Boolean,
    errorText: String?,
    aiKeySet: Boolean,
    aiModel: String,
    appliedIds: Set<String>,
    onRunAnalysis: () -> Unit,
    onApplyProposals: (List<PlanChangeProposal>) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val c = LocalDeckColors.current
    val selectedMap = remember(report?.generatedAtMs) {
        mutableStateMapOf<String, Boolean>().apply {
            report?.proposals?.forEach { p -> put(p.id, true) }
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.surface1,
        border = BorderStroke(1.dp, if (report != null) c.accent.copy(alpha = 0.65f) else c.borderStrong),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI TRAINING PLAN REVIEW",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = c.accent,
                    )
                    Text(
                        text = if (aiKeySet) "Gemini · $aiModel" else "Smart Local Coach (add Gemini key for deep AI)",
                        fontSize = 11.sp,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = onOpenSettings,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = if (aiKeySet) "Model" else "Add Key",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.teal,
                    )
                }
            }

            Button(
                onClick = onRunAnalysis,
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        color = c.accentFg,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (aiKeySet) "Analyzing with $aiModel…" else "Analyzing progress…",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text(
                        text = if (report == null) "✨ Analyze Progress & Propose Plan Changes" else "✨ Re-run AI Analysis",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                    )
                }
            }

            if (busy && aiKeySet) {
                Text(
                    text = "Deep progress reviews can take 10–45s on reasoning models.",
                    fontSize = 11.sp,
                    color = c.textMuted,
                )
            }

            if (!errorText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.surface2,
                    border = BorderStroke(1.dp, c.warning.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = errorText,
                            fontSize = 11.sp,
                            color = c.warning,
                            modifier = Modifier.weight(1f),
                        )
                        if (aiKeySet) {
                            TextButton(
                                onClick = onOpenSettings,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) {
                                Text("Switch", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = c.teal)
                            }
                        }
                    }
                }
            }

            if (report != null) {
                HorizontalDivider(color = c.border)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = c.accentSoft,
                        border = BorderStroke(1.dp, c.accent),
                        modifier = Modifier.size(46.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = report.grade,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Black,
                                color = c.accent,
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = report.headline,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = c.text,
                        )
                        Text(
                            text = if (report.fromGemini) "Powered by Gemini AI" else "Local analytics review",
                            fontSize = 11.sp,
                            color = c.textMuted,
                        )
                    }
                }

                if (report.summary.isNotBlank()) {
                    Text(
                        text = report.summary,
                        fontSize = 12.sp,
                        color = c.textSecondary,
                        lineHeight = 17.sp,
                    )
                }

                if (report.wins.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        report.wins.forEach { win ->
                            Text(
                                text = "✓ $win",
                                fontSize = 12.sp,
                                color = c.success,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }

                if (report.watchouts.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        report.watchouts.forEach { w ->
                            Text(
                                text = "⚠ $w",
                                fontSize = 12.sp,
                                color = c.warning,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }

                if (report.proposals.isNotEmpty()) {
                    HorizontalDivider(color = c.border)
                    Text(
                        text = "PROPOSED PLAN CHANGES (${report.proposals.size})",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = c.teal,
                    )
                    report.proposals.forEach { prop ->
                        val isApplied = prop.id in appliedIds
                        val checked = selectedMap[prop.id] ?: true
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isApplied) c.successSoft else if (checked) c.surface2 else c.bg,
                            border = BorderStroke(
                                1.dp,
                                when {
                                    isApplied -> c.success.copy(alpha = 0.65f)
                                    checked -> c.teal.copy(alpha = 0.65f)
                                    else -> c.border
                                },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !isApplied) { selectedMap[prop.id] = !checked },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Checkbox(
                                    checked = isApplied || checked,
                                    onCheckedChange = if (isApplied) null else { v -> selectedMap[prop.id] = v },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = if (isApplied) c.success else c.teal,
                                        checkmarkColor = c.bg,
                                    ),
                                    modifier = Modifier.size(22.dp),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = prop.title,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = c.text,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (isApplied) {
                                            Text(
                                                text = "✓ Applied",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = c.success,
                                            )
                                        }
                                    }
                                    if (prop.diffLabel.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = c.tealSoft,
                                        ) {
                                            Text(
                                                text = prop.diffLabel,
                                                style = TabularMonoStyle,
                                                fontSize = 11.sp,
                                                color = c.teal,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    if (prop.reason.isNotBlank()) {
                                        Text(
                                            text = prop.reason,
                                            fontSize = 11.sp,
                                            color = c.textSecondary,
                                            lineHeight = 15.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val pendingSelected = report.proposals.filter { it.id !in appliedIds && (selectedMap[it.id] ?: true) }
                    if (pendingSelected.isNotEmpty()) {
                        Button(
                            onClick = { onApplyProposals(pendingSelected) },
                            colors = ButtonDefaults.buttonColors(containerColor = c.teal, contentColor = c.bg),
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp),
                        ) {
                            Text(
                                text = "Apply ${pendingSelected.size} Selected Change${if (pendingSelected.size == 1) "" else "s"} to Plan",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeeklyFrequencyCard(frequency: WeeklyFrequencySummary) {
    val c = LocalDeckColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.surface1,
        border = BorderStroke(1.dp, c.borderStrong),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("GYM VISITS PER WEEK", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                    Text(
                        text = "${ScienceEngine.formatKgNumber(frequency.avgLiftsPerWeek4w)} gym / wk",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        color = c.text,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = if (frequency.thisWeekLifts >= frequency.targetDaysPerWeek) c.successSoft else c.surface2,
                    border = BorderStroke(1.dp, if (frequency.thisWeekLifts >= frequency.targetDaysPerWeek) c.success else c.borderStrong),
                ) {
                    Text(
                        text = "This wk: ${frequency.thisWeekLifts}/${frequency.targetDaysPerWeek}",
                        style = TabularMonoStyle,
                        fontSize = 12.sp,
                        color = if (frequency.thisWeekLifts >= frequency.targetDaysPerWeek) c.success else c.text,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
            }

            // 8-week gym visit bar chart
            val maxY = max(
                frequency.targetDaysPerWeek + 1,
                (frequency.weeks.maxOfOrNull { it.liftSessions } ?: 3) + 1,
            ).coerceAtLeast(4)

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(124.dp),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val topPad = 14.dp.toPx()
                        val bottomPad = 6.dp.toPx()
                        val plotH = (h - topPad - bottomPad).coerceAtLeast(10f)
                        val count = frequency.weeks.size.coerceAtLeast(1)
                        val slotW = w / count
                        val barW = (slotW * 0.56f).coerceIn(10.dp.toPx(), 28.dp.toPx())

                        // Baseline
                        drawLine(
                            color = c.borderStrong,
                            start = Offset(0f, topPad + plotH),
                            end = Offset(w, topPad + plotH),
                            strokeWidth = 1.dp.toPx(),
                        )

                        // Target dashed line
                        val targetFrac = (frequency.targetDaysPerWeek.toFloat() / maxY.toFloat()).coerceIn(0f, 1f)
                        val targetY = topPad + plotH * (1f - targetFrac)
                        drawLine(
                            color = c.warning.copy(alpha = 0.75f),
                            start = Offset(0f, targetY),
                            end = Offset(w, targetY),
                            strokeWidth = 1.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                        )

                        frequency.weeks.forEachIndexed { idx, bucket ->
                            val cx = slotW * (idx + 0.5f)
                            val frac = (bucket.liftSessions.toFloat() / maxY.toFloat()).coerceIn(0f, 1f)
                            val barH = if (bucket.liftSessions > 0) max(6.dp.toPx(), plotH * frac) else 2.dp.toPx()
                            val barColor = when {
                                bucket.liftSessions >= frequency.targetDaysPerWeek -> c.success
                                bucket.isCurrentWeek && bucket.liftSessions > 0 -> c.accent
                                bucket.liftSessions > 0 -> c.accent.copy(alpha = 0.85f)
                                else -> c.surface3
                            }
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(cx - barW / 2f, topPad + plotH - barH),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                            )
                        }
                    }
                }

                // Bar values & week labels row
                Row(modifier = Modifier.fillMaxWidth()) {
                    frequency.weeks.forEach { b ->
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "${b.liftSessions}",
                                style = TabularMonoStyle,
                                fontSize = 11.sp,
                                color = if (b.liftSessions >= frequency.targetDaysPerWeek) c.success else c.text,
                            )
                            Text(
                                text = b.label,
                                fontSize = 9.sp,
                                color = if (b.isCurrentWeek) c.accent else c.textMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Compact gym KPI strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProgressMiniKpi("Streak", "${frequency.activeWeekStreak} wk", c.accent, Modifier.weight(1f))
                ProgressMiniKpi("Total Gym", "${frequency.totalLiftSessions}", c.text, Modifier.weight(1f))
                ProgressMiniKpi("Cardio/wk", "${frequency.avgCardioMinPerWeek4w}m", c.teal, Modifier.weight(1f))
            }
            Text(
                text = "Dashed line = ${frequency.targetDaysPerWeek}/wk gym target · Excludes home finger/tendon sessions",
                fontSize = 10.sp,
                color = c.textMuted,
            )
        }
    }
}

@Composable
private fun FingerTendonProgressCard(
    finger: FingerProgressSummary,
    unit: String,
    onOpenHangboard: () -> Unit,
) {
    val c = LocalDeckColors.current
    val unitLabel = if (unit == "lb") "lb" else "kg"
    val formatForce: (Double) -> String = { kg ->
        val display = if (unit == "lb") kg * 2.2046226218 else kg
        "${ScienceEngine.formatKgNumber(display)} $unitLabel"
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.surface1,
        border = BorderStroke(1.dp, c.teal.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "🧗 FINGER & TENDON · BEASTMAKER 2000",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = c.teal,
                    )
                    Text(
                        text = "${ScienceEngine.formatKgNumber(finger.avgSessionsPerWeek4w)} sessions / wk",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Black,
                        color = c.text,
                    )
                    Text(
                        text = "Tracked separately from gym visits",
                        fontSize = 11.sp,
                        color = c.textMuted,
                    )
                }
                OutlinedButton(
                    onClick = onOpenHangboard,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(9.dp),
                ) {
                    Text("Open Board →", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = c.teal)
                }
            }

            // Separate 8-week finger/tendon frequency bar chart
            val maxY = max(4, (finger.weeks.maxOfOrNull { it.totalSessions } ?: 3) + 1)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val topPad = 10.dp.toPx()
                        val bottomPad = 6.dp.toPx()
                        val plotH = (h - topPad - bottomPad).coerceAtLeast(10f)
                        val count = finger.weeks.size.coerceAtLeast(1)
                        val slotW = w / count
                        val barW = (slotW * 0.54f).coerceIn(10.dp.toPx(), 26.dp.toPx())

                        drawLine(
                            color = c.borderStrong,
                            start = Offset(0f, topPad + plotH),
                            end = Offset(w, topPad + plotH),
                            strokeWidth = 1.dp.toPx(),
                        )

                        finger.weeks.forEachIndexed { idx, bucket ->
                            val cx = slotW * (idx + 0.5f)
                            val total = bucket.totalSessions
                            val frac = (total.toFloat() / maxY.toFloat()).coerceIn(0f, 1f)
                            val totalBarH = if (total > 0) max(6.dp.toPx(), plotH * frac) else 2.dp.toPx()
                            val baseColor = if (total > 0) c.teal else c.surface3
                            drawRoundRect(
                                color = baseColor,
                                topLeft = Offset(cx - barW / 2f, topPad + plotH - totalBarH),
                                size = Size(barW, totalBarH),
                                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                            )
                            // Highlight max-strength sessions at top of stacked bar in warning/gold
                            if (bucket.maxSessions > 0 && total > 0) {
                                val maxH = (totalBarH * (bucket.maxSessions.toFloat() / total.toFloat())).coerceAtLeast(4.dp.toPx())
                                drawRoundRect(
                                    color = c.warning,
                                    topLeft = Offset(cx - barW / 2f, topPad + plotH - totalBarH),
                                    size = Size(barW, maxH),
                                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx()),
                                )
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    finger.weeks.forEach { b ->
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "${b.totalSessions}",
                                style = TabularMonoStyle,
                                fontSize = 11.sp,
                                color = if (b.totalSessions > 0) c.teal else c.textMuted,
                            )
                            Text(
                                text = b.label,
                                fontSize = 9.sp,
                                color = if (b.isCurrentWeek) c.teal else c.textMuted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Finger KPI strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProgressMiniKpi("This wk", "${finger.thisWeekSessions}", c.teal, Modifier.weight(1f))
                ProgressMiniKpi("Streak", "${finger.activeWeekStreak} wk", c.teal, Modifier.weight(1f))
                ProgressMiniKpi("Total", "${finger.totalSessions}", c.text, Modifier.weight(1f))
                ProgressMiniKpi("Sub/Max", "${finger.submaxTotal}/${finger.maxTotal}", c.warning, Modifier.weight(1.1f))
            }

            // 20mm Edge MVC & Peak Force Curve
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProgressMiniKpi("2H 20mm MVC", formatForce(finger.mvc2HandKg), c.accent, Modifier.weight(1.15f))
                ProgressMiniKpi("Left 1-Arm", formatForce(finger.mvcLeftKg), c.text, Modifier.weight(1f))
                ProgressMiniKpi("Right 1-Arm", formatForce(finger.mvcRightKg), c.text, Modifier.weight(1f))
            }

            if (finger.peakForcePoints.size >= 2) {
                val deltaStr = finger.deltaPeakKg?.let { d ->
                    val displayDelta = if (unit == "lb") d * 2.2046226218 else d
                    " (${if (displayDelta >= 0) "+" else ""}${ScienceEngine.formatKgNumber(displayDelta)} $unitLabel)"
                }.orEmpty()
                Text(
                    text = "PEAK PULL FORCE OVER TIME$deltaStr",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.textMuted,
                )
                TrendLineChart(
                    points = finger.peakForcePoints,
                    lineColor = c.teal,
                    valueFormatter = formatForce,
                    showZeroBaseline = false,
                )
            }

            Text(
                text = "Teal = submax tendon hangs · Gold = max-strength hangs",
                fontSize = 10.sp,
                color = c.textMuted,
            )
        }
    }
}

@Composable
private fun StrengthByAreaCard(
    areas: List<AreaProgressSummary>,
    selectedArea: AreaProgressSummary,
    selectedLift: LiftProgressSeries?,
    onSelectArea: (String) -> Unit,
    onSelectLift: (String) -> Unit,
) {
    val c = LocalDeckColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.surface1,
        border = BorderStroke(1.dp, c.borderStrong),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (selectedLift != null) "LIFT PROGRESSION (${selectedLift.unitLabel.uppercase()})" else "STRENGTH BY AREA (% VS START)",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = c.textMuted,
                    )
                    Text(
                        text = selectedLift?.name ?: "${selectedArea.label} Strength",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (selectedLift != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = c.surface2,
                        border = BorderStroke(1.dp, c.borderStrong),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelectLift(selectedLift.stationId) },
                    ) {
                        Text(
                            text = "← Area View",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.teal,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                } else {
                    val delta = selectedArea.avgDeltaPct
                    if (delta != null) {
                        val pos = delta >= 0.0
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (pos) c.successSoft else c.warningSoft,
                        ) {
                            Text(
                                text = "${if (pos) "+" else ""}${ScienceEngine.formatKgNumber(delta)}%",
                                style = TabularMonoStyle,
                                fontSize = 12.sp,
                                color = if (pos) c.success else c.warning,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // Area filter chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                areas.forEach { area ->
                    val active = area.areaId == selectedArea.areaId
                    val deltaTag = area.avgDeltaPct?.let {
                        " ${if (it >= 0) "+" else ""}${ScienceEngine.formatKgNumber(it)}%"
                    }.orEmpty()
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = if (active) c.accent else c.surface2,
                        border = BorderStroke(1.dp, if (active) c.accent else c.borderStrong),
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .clickable { onSelectArea(area.areaId) },
                    ) {
                        Text(
                            text = "${area.label}$deltaTag",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) c.accentFg else c.textSecondary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // Line Chart (either selected lift's e1RM or area composite % curve)
            val chartPoints = selectedLift?.points ?: selectedArea.compositePoints
            val isPercent = selectedLift == null
            if (chartPoints.size >= 2) {
                TrendLineChart(
                    points = chartPoints,
                    lineColor = if (selectedLift != null) c.teal else c.accent,
                    valueFormatter = { v ->
                        if (isPercent) "${if (v >= 0) "+" else ""}${ScienceEngine.formatKgNumber(v)}%"
                        else "${ScienceEngine.formatKgNumber(v)} ${selectedLift?.unitLabel ?: "kg"}"
                    },
                    showZeroBaseline = isPercent,
                )
            } else if (chartPoints.size == 1) {
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = c.surface2,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (selectedLift != null) {
                            "1 logged session (${ScienceEngine.formatKgNumber(chartPoints.first().value)} ${selectedLift.unitLabel}). Log one more session to plot the curve."
                        } else {
                            "1 baseline data point so far in ${selectedArea.label}. Complete another workout to see your trend line."
                        },
                        fontSize = 12.sp,
                        color = c.textSecondary,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = c.surface2,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No lifts logged in ${selectedArea.label} yet.",
                        fontSize = 12.sp,
                        color = c.textSecondary,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            // Per-lift tappable rows
            if (selectedArea.lifts.isNotEmpty()) {
                Text(
                    text = "TAP A LIFT TO INSPECT ITS WEIGHT CURVE (${selectedArea.lifts.size})",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.textMuted,
                )
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    selectedArea.lifts.forEach { lift ->
                        val isSelected = selectedLift?.stationId == lift.stationId
                        val deltaPos = lift.deltaValue >= 0.05
                        val deltaNeg = lift.deltaValue <= -0.05
                        Surface(
                            shape = RoundedCornerShape(11.dp),
                            color = if (isSelected) c.tealSoft else c.surface2,
                            border = BorderStroke(1.dp, if (isSelected) c.teal else c.border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
                                .clickable { onSelectLift(lift.stationId) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = lift.name,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = c.text,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val sub = buildString {
                                        append("Now: ${lift.latestWorkingDisplay}")
                                        if (lift.sessionsCount >= 2) {
                                            append(" · e1RM ${ScienceEngine.formatKgNumber(lift.firstValue)}→${ScienceEngine.formatKgNumber(lift.latestValue)} ${lift.unitLabel}")
                                        } else {
                                            append(" · e1RM ${ScienceEngine.formatKgNumber(lift.latestValue)} ${lift.unitLabel}")
                                        }
                                    }
                                    Text(
                                        text = sub,
                                        fontSize = 11.sp,
                                        color = c.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    if (lift.sessionsCount >= 2) {
                                        val pillColor = when {
                                            deltaPos -> c.success
                                            deltaNeg -> c.warning
                                            else -> c.textSecondary
                                        }
                                        val sign = if (lift.deltaPct >= 0) "+" else ""
                                        Text(
                                            text = "$sign${ScienceEngine.formatKgNumber(lift.deltaPct)}%",
                                            style = TabularMonoStyle,
                                            fontSize = 13.sp,
                                            color = pillColor,
                                        )
                                    } else {
                                        Text(
                                            text = "Base",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = c.textMuted,
                                        )
                                    }
                                    Text(
                                        text = "${lift.sessionsCount}× · ${if (lift.daysSinceLast == 0) "today" else "${lift.daysSinceLast}d ago"}",
                                        fontSize = 10.sp,
                                        color = c.textMuted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Vo2MaxProgressCard(
    vo2: Vo2ProgressSummary,
    hasHcVo2Perm: Boolean,
    hcAvailable: Boolean,
    onLogManualVo2: () -> Unit,
    onRequestHcPermissions: () -> Unit,
) {
    val c = LocalDeckColors.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.surface1,
        border = BorderStroke(1.dp, c.borderStrong),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("VO₂MAX & CARDIO FITNESS", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.teal)
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = vo2.headlineVo2Max?.let { ScienceEngine.formatKgNumber(it) } ?: "—",
                            style = TabularMonoStyle,
                            fontSize = 30.sp,
                            color = c.text,
                        )
                        Text(
                            text = "ml/kg/min",
                            fontSize = 12.sp,
                            color = c.textSecondary,
                            modifier = Modifier.padding(bottom = 5.dp),
                        )
                        if (vo2.deltaVo2 != null && abs(vo2.deltaVo2) >= 0.1) {
                            val pos = vo2.deltaVo2 > 0
                            Text(
                                text = "${if (pos) "+" else ""}${ScienceEngine.formatKgNumber(vo2.deltaVo2)}",
                                style = TabularMonoStyle,
                                fontSize = 13.sp,
                                color = if (pos) c.success else c.warning,
                                modifier = Modifier.padding(bottom = 5.dp),
                            )
                        }
                    }
                    Text(
                        text = "${vo2.fitnessTier} · Source: ${vo2.sourceLabel}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.teal,
                    )
                }

                OutlinedButton(
                    onClick = onLogManualVo2,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(9.dp),
                ) {
                    Text("+ Log Watch", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = c.accent)
                }
            }

            if (vo2.trendPoints.size >= 2) {
                TrendLineChart(
                    points = vo2.trendPoints,
                    lineColor = c.teal,
                    valueFormatter = { v -> ScienceEngine.formatKgNumber(v) },
                    showZeroBaseline = false,
                )
            }
            Text(
                text = vo2.trendSourceNote,
                fontSize = 11.sp,
                color = c.textSecondary,
            )

            if (hcAvailable && !hasHcVo2Perm) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.tealSoft,
                    border = BorderStroke(1.dp, c.teal.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onRequestHcPermissions() },
                ) {
                    Text(
                        text = "⌚ Enable Health Connect VO₂max read permission to import watch scores automatically →",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.teal,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }

            // Cardio telemetry tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProgressMiniKpi(
                    label = "RHR (base)",
                    value = "${vo2.rhrCurrent} (${vo2.rhrBaseline})",
                    valueColor = if (vo2.rhrCurrent <= vo2.rhrBaseline) c.success else c.warning,
                    modifier = Modifier.weight(1f),
                )
                ProgressMiniKpi(
                    label = "HRV ms",
                    value = vo2.hrvCurrent?.let { ScienceEngine.formatKgNumber(it) } ?: ScienceEngine.formatKgNumber(vo2.hrvBaseline),
                    valueColor = c.text,
                    modifier = Modifier.weight(1f),
                )
                ProgressMiniKpi(
                    label = "30d Cardio",
                    value = "${vo2.cardioMin30d}m · ${vo2.vo2Sessions30d} VO₂",
                    valueColor = c.teal,
                    modifier = Modifier.weight(1.2f),
                )
            }

            // Secondary VO2 signals transparency row
            val signals = buildList {
                vo2.hcVo2Max?.let { add("HC: ${ScienceEngine.formatKgNumber(it)}") }
                vo2.manualVo2Max?.let { add("Watch: ${ScienceEngine.formatKgNumber(it)}") }
                vo2.paceImpliedVo2Max?.let { add("Pace (${ScienceEngine.formatKgNumber(vo2.vo2TreadmillKmh)} km/h): ${ScienceEngine.formatKgNumber(it)}") }
                vo2.uthHrRatioVo2Max?.let { add("RHR/MaxHR: ${ScienceEngine.formatKgNumber(it)}") }
            }
            if (signals.isNotEmpty()) {
                Text(
                    text = "Signals: ${signals.joinToString(" · ")}",
                    fontSize = 10.sp,
                    color = c.textMuted,
                )
            }
        }
    }
}

@Composable
private fun ProgressMiniKpi(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val c = LocalDeckColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = c.surface2,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label, fontSize = 10.sp, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = TabularMonoStyle, fontSize = 12.sp, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TrendLineChart(
    points: List<TrendPoint>,
    lineColor: Color,
    valueFormatter: (Double) -> String,
    showZeroBaseline: Boolean,
) {
    val c = LocalDeckColors.current
    if (points.size < 2) return
    val rawMin = points.minOf { it.value }.let { if (showZeroBaseline) min(it, 0.0) else it }
    val rawMax = points.maxOf { it.value }.let { if (showZeroBaseline) max(it, 0.0) else it }
    val span = (rawMax - rawMin).takeIf { it > 0.5 } ?: max(2.0, abs(rawMax) * 0.15)
    val yMin = rawMin - span * 0.12
    val yMax = rawMax + span * 0.12
    val yRange = (yMax - yMin).coerceAtLeast(1.0)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Peak ${valueFormatter(points.maxOf { it.value })}",
                style = TabularMonoStyle,
                fontSize = 10.sp,
                color = c.textMuted,
            )
            Text(
                text = "Latest ${valueFormatter(points.last().value)}",
                style = TabularMonoStyle,
                fontSize = 10.sp,
                color = lineColor,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(c.surface2)
                .padding(horizontal = 10.dp, vertical = 10.dp),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val minT = points.first().dateMs
                val maxT = points.last().dateMs
                val tSpan = (maxT - minT).coerceAtLeast(1L)

                // Horizontal gridlines
                for (step in 0..2) {
                    val gy = h * (step / 2f)
                    drawLine(
                        color = c.border,
                        start = Offset(0f, gy),
                        end = Offset(w, gy),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                // 0% dashed baseline when plotting % deltas
                if (showZeroBaseline && yMin < 0.0 && yMax > 0.0) {
                    val zeroY = h * (1f - ((0.0 - yMin) / yRange).toFloat())
                    drawLine(
                        color = c.textMuted.copy(alpha = 0.5f),
                        start = Offset(0f, zeroY),
                        end = Offset(w, zeroY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                    )
                }

                val coords = points.mapIndexed { idx, pt ->
                    val x = if (maxT > minT) {
                        w * ((pt.dateMs - minT).toFloat() / tSpan.toFloat())
                    } else {
                        w * (idx.toFloat() / (points.size - 1).coerceAtLeast(1).toFloat())
                    }
                    val y = h * (1f - ((pt.value - yMin) / yRange).toFloat()).coerceIn(0f, 1f)
                    Offset(x, y)
                }

                val strokePath = Path().apply {
                    moveTo(coords.first().x, coords.first().y)
                    for (i in 1 until coords.size) {
                        lineTo(coords[i].x, coords[i].y)
                    }
                }
                val fillPath = Path().apply {
                    addPath(strokePath)
                    lineTo(coords.last().x, h)
                    lineTo(coords.first().x, h)
                    close()
                }

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0.02f)),
                        startY = 0f,
                        endY = h,
                    ),
                )
                drawPath(
                    path = strokePath,
                    color = lineColor,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                coords.forEachIndexed { idx, pt ->
                    val isLast = idx == coords.lastIndex
                    drawCircle(
                        color = if (isLast) c.bg else lineColor,
                        radius = if (isLast) 4.5.dp.toPx() else 3.dp.toPx(),
                        center = pt,
                    )
                    if (isLast) {
                        drawCircle(
                            color = lineColor,
                            radius = 4.5.dp.toPx(),
                            center = pt,
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                }
            }
        }

        // Start / Mid / End date labels
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(points.first().label, fontSize = 10.sp, color = c.textMuted)
            if (points.size >= 3) {
                Text(points[points.size / 2].label, fontSize = 10.sp, color = c.textMuted)
            }
            Text(points.last().label, fontSize = 10.sp, color = c.textMuted)
        }
    }
}

@Composable
private fun LogVo2MaxDialog(
    initialValue: Double?,
    onDismiss: () -> Unit,
    onSave: (Double) -> Unit,
) {
    val c = LocalDeckColors.current
    var text by remember { mutableStateOf(initialValue?.let { ScienceEngine.formatKgNumber(it) } ?: "42") }
    val parsed = text.trim().replace(',', '.').toDoubleOrNull()
    val valid = parsed != null && parsed in 20.0..90.0

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface1,
        title = { Text("Log Watch VO₂max", fontWeight = FontWeight.ExtraBold, color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter your Garmin Venu / Fitbit Cardio Fitness VO₂max score (ml/kg/min) to track it on your chart.",
                    fontSize = 12.sp,
                    color = c.textSecondary,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("VO₂max (ml/kg/min)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (valid && parsed != null) onSave(parsed) },
                enabled = valid,
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = c.textSecondary)
            }
        },
    )
}

@Composable
private fun Zone2AerobicProgressCard(
    zone2: Zone2ProgressSummary,
    rhrCurrent: Int,
    onStartZone2: () -> Unit,
    onSetTargetMin: (Int) -> Unit,
) {
    val c = LocalDeckColors.current
    var showTargetPicker by remember { mutableStateOf(false) }
    val targetMet = zone2.thisWeekZone2Min >= zone2.weeklyTargetMin
    val progressPct = if (zone2.weeklyTargetMin > 0) {
        (zone2.thisWeekZone2Min.toFloat() / zone2.weeklyTargetMin.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = c.surface1,
        border = BorderStroke(1.dp, if (targetMet) c.success.copy(alpha = 0.65f) else c.borderStrong),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ZONE 2 AEROBIC BASE · RHR ENGINE",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = c.teal,
                    )
                    Text(
                        text = "${zone2.thisWeekZone2Min} / ${zone2.weeklyTargetMin} min",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        color = if (targetMet) c.success else c.text,
                    )
                    Text(
                        text = "Target HR ${zone2.z2MinBpm}–${zone2.z2MaxBpm} bpm · RHR $rhrCurrent bpm",
                        fontSize = 11.sp,
                        color = c.textSecondary,
                    )
                }
                Button(
                    onClick = onStartZone2,
                    colors = ButtonDefaults.buttonColors(containerColor = c.teal, contentColor = c.bg),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text("Start Z2 →", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                }
            }

            // Weekly progress bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(c.surface2),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressPct)
                        .height(8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (targetMet) c.success else c.teal),
                )
            }

            // KPI strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProgressMiniKpi(
                    label = "This wk",
                    value = "${zone2.thisWeekZone2Min}m",
                    valueColor = if (targetMet) c.success else c.teal,
                    modifier = Modifier.weight(1f),
                )
                ProgressMiniKpi(
                    label = "Target",
                    value = "${zone2.weeklyTargetMin}m ✎",
                    valueColor = c.text,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showTargetPicker = !showTargetPicker },
                )
                ProgressMiniKpi(
                    label = "4w avg",
                    value = "${zone2.avgZone2MinPerWeek4w}m/wk",
                    valueColor = c.text,
                    modifier = Modifier.weight(1f),
                )
                ProgressMiniKpi(
                    label = "Streak",
                    value = "${zone2.activeWeekStreak}w",
                    valueColor = if (zone2.activeWeekStreak >= 2) c.success else c.textSecondary,
                    modifier = Modifier.weight(1f),
                )
            }

            // Inline weekly Zone 2 target selector
            if (showTargetPicker) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Weekly goal:", fontSize = 11.sp, color = c.textMuted)
                    listOf(60, 90, 120, 150, 180).forEach { mins ->
                        val selected = zone2.weeklyTargetMin == mins
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) c.tealSoft else c.surface2,
                            border = BorderStroke(1.dp, if (selected) c.teal else c.border),
                            modifier = Modifier.clickable {
                                onSetTargetMin(mins)
                                showTargetPicker = false
                            },
                        ) {
                            Text(
                                text = "${mins}m",
                                style = TabularMonoStyle,
                                fontSize = 11.sp,
                                color = if (selected) c.teal else c.textSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }

            // 8-week Zone 2 stacked bar chart (teal = outdoor/standalone/HC, accent = gym finishers)
            if (zone2.weeks.isNotEmpty()) {
                val maxBarMin = max(
                    zone2.weeklyTargetMin.toFloat() * 1.15f,
                    (zone2.weeks.maxOfOrNull { it.zone2Min } ?: 0).toFloat() * 1.15f,
                ).coerceAtLeast(60f)

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "8-WEEK ZONE 2 VOLUME",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = c.textMuted,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(c.teal))
                                Text("Outside/Solo", fontSize = 10.sp, color = c.textMuted)
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(c.accent))
                                Text("Gym Finisher", fontSize = 10.sp, color = c.textMuted)
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(112.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(c.surface2)
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val count = zone2.weeks.size.coerceAtLeast(1)
                            val slotW = w / count
                            val barW = (slotW * 0.56f).coerceIn(8.dp.toPx(), 26.dp.toPx())

                            // Target dashed line
                            val targetY = h * (1f - (zone2.weeklyTargetMin.toFloat() / maxBarMin).coerceIn(0f, 1f))
                            drawLine(
                                color = c.success.copy(alpha = 0.65f),
                                start = Offset(0f, targetY),
                                end = Offset(w, targetY),
                                strokeWidth = 1.2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                            )

                            zone2.weeks.forEachIndexed { idx, wk ->
                                val cx = slotW * idx + slotW / 2f
                                val x = cx - barW / 2f
                                val totalH = h * (wk.zone2Min.toFloat() / maxBarMin).coerceIn(0f, 1f)
                                val outsideH = h * (wk.outsideZone2Min.toFloat() / maxBarMin).coerceIn(0f, 1f)
                                val gymH = (totalH - outsideH).coerceAtLeast(0f)

                                if (wk.zone2Min <= 0) {
                                    drawRoundRect(
                                        color = c.border,
                                        topLeft = Offset(x, h - 3.dp.toPx()),
                                        size = Size(barW, 3.dp.toPx()),
                                        cornerRadius = CornerRadius(2.dp.toPx()),
                                    )
                                } else {
                                    // Bottom segment: gym finishers (accent)
                                    if (gymH > 0.5f) {
                                        drawRoundRect(
                                            color = if (wk.isCurrentWeek) c.accent else c.accent.copy(alpha = 0.72f),
                                            topLeft = Offset(x, h - gymH),
                                            size = Size(barW, gymH),
                                            cornerRadius = CornerRadius(3.dp.toPx()),
                                        )
                                    }
                                    // Top segment: outside/standalone Zone 2 (teal)
                                    if (outsideH > 0.5f) {
                                        drawRoundRect(
                                            color = if (wk.isCurrentWeek) c.teal else c.teal.copy(alpha = 0.78f),
                                            topLeft = Offset(x, h - gymH - outsideH),
                                            size = Size(barW, outsideH),
                                            cornerRadius = CornerRadius(3.dp.toPx()),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        zone2.weeks.forEach { wk ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = if (wk.zone2Min > 0) "${wk.zone2Min}" else "·",
                                    style = TabularMonoStyle,
                                    fontSize = 10.sp,
                                    color = if (wk.zone2Min >= zone2.weeklyTargetMin) c.success
                                    else if (wk.isCurrentWeek) c.teal
                                    else c.textSecondary,
                                )
                                Text(
                                    text = wk.label,
                                    fontSize = 9.sp,
                                    color = if (wk.isCurrentWeek) c.text else c.textMuted,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // Paired 28-day Resting HR Trend (direct Zone 2 -> RHR feedback loop)
            if (zone2.rhrTrendPoints.size >= 2) {
                HorizontalDivider(color = c.border)
                val delta = zone2.rhrDeltaBpm
                val deltaGood = delta != null && delta <= 0.0
                val deltaLabel = delta?.let {
                    val sign = if (it > 0) "+" else ""
                    "${sign}${ScienceEngine.formatKgNumber(it)} bpm"
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "RESTING HR TREND (LOWER = BETTER)",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = c.textMuted,
                        )
                        if (deltaLabel != null) {
                            Text(
                                text = deltaLabel,
                                style = TabularMonoStyle,
                                fontSize = 11.sp,
                                color = if (deltaGood) c.success else c.warning,
                            )
                        }
                    }
                    TrendLineChart(
                        points = zone2.rhrTrendPoints,
                        lineColor = if (deltaGood) c.success else c.teal,
                        valueFormatter = { "${it.toInt()} bpm" },
                        showZeroBaseline = false,
                    )
                }
            }

            // Aerobic Efficiency Trend (speed normalized to Zone 2 midpoint HR)
            if (zone2.efficiencyPoints.size >= 2) {
                HorizontalDivider(color = c.border)
                val effDelta = zone2.deltaEfficiencyKmh
                val effGood = effDelta != null && effDelta >= 0.0
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "AEROBIC EFFICIENCY (KM/H @ Z2 HR)",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = c.textMuted,
                        )
                        if (effDelta != null) {
                            val sign = if (effDelta >= 0) "+" else ""
                            Text(
                                text = "${sign}${ScienceEngine.formatKgNumber(effDelta)} km/h",
                                style = TabularMonoStyle,
                                fontSize = 11.sp,
                                color = if (effGood) c.success else c.warning,
                            )
                        }
                    }
                    TrendLineChart(
                        points = zone2.efficiencyPoints,
                        lineColor = c.teal,
                        valueFormatter = { "${ScienceEngine.formatKgNumber(it)} km/h" },
                        showZeroBaseline = false,
                    )
                }
            }

            // Recent unified cardio sessions (Health Connect outdoor + standalone app + gym finishers)
            if (zone2.recentLogs.isNotEmpty()) {
                HorizontalDivider(color = c.border)
                Text(
                    text = "RECENT AEROBIC SESSIONS (AUTO-SYNCED FROM WATCH & APP)",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.textMuted,
                )
                val dateFmt = remember { java.text.SimpleDateFormat("MMM d", java.util.Locale.US) }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    zone2.recentLogs.take(4).forEach { log ->
                        val sourceBadge = when (log.source) {
                            "hc" -> "HC"
                            "gym_finisher" -> "Gym"
                            else -> "Solo"
                        }
                        val badgeColor = when (log.source) {
                            "hc" -> c.teal
                            "gym_finisher" -> c.accent
                            else -> c.success
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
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
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = badgeColor.copy(alpha = 0.16f),
                                    ) {
                                        Text(
                                            text = sourceBadge,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = badgeColor,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = log.label.ifBlank { log.modality.replace('_', ' ') },
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = c.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = buildString {
                                                append(dateFmt.format(java.util.Date(log.date)))
                                                append(" · ${log.durationMin}m total")
                                                log.avgBpm?.let { append(" · avg $it bpm") }
                                            },
                                            fontSize = 10.sp,
                                            color = c.textMuted,
                                        )
                                    }
                                }
                                Text(
                                    text = "+${log.zone2Min}m Z2",
                                    style = TabularMonoStyle,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (log.zone2Min >= 20) c.success else c.teal,
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "Outdoor runs, hikes, rides, and brisk walks synced via Health Connect automatically count here — or tap Start Z2 for guided live HR coaching.",
                    fontSize = 11.sp,
                    color = c.textMuted,
                    lineHeight = 15.sp,
                )
            }
        }
    }
}

