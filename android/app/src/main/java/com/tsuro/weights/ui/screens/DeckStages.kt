package com.tsuro.weights.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsuro.weights.data.LivePartnerSnapshot
import com.tsuro.weights.domain.FloorCatalog
import com.tsuro.weights.domain.GymMachine
import com.tsuro.weights.domain.HangboardEngine
import com.tsuro.weights.domain.PlannerEngine
import com.tsuro.weights.domain.ScienceEngine
import com.tsuro.weights.hardware.LiveHrSnapshot
import com.tsuro.weights.model.LiftSet
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.model.WorkoutSession
import com.tsuro.weights.model.WorkoutStep
import com.tsuro.weights.ui.WeightsViewModel
import com.tsuro.weights.ui.theme.LocalDeckColors
import com.tsuro.weights.ui.theme.TabularMonoStyle
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DeckTopChrome(
    state: WeightsState,
    liveHr: LiveHrSnapshot,
    onBackToOverview: () -> Unit,
    onQuickConnectWatch: () -> Unit,
    onOpenWearable: () -> Unit,
    onOpenProgress: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val c = LocalDeckColors.current
    val sess = state.activeSession
    val inActiveDeck = sess != null && (sess.phase == "active" || sess.phase == "resting")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Segmented top progress bar (#deck-segments)
        if (sess != null && sess.steps.isNotEmpty() && state.athlete.onboarded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                sess.steps.forEachIndexed { idx, step ->
                    val segColor = when {
                        step.done -> c.success
                        inActiveDeck && idx == sess.currentStepIndex -> c.warning
                        else -> c.surface3
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(segColor),
                    )
                }
            }
        }

        // Minimal 36dp header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (inActiveDeck) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.surface1,
                    border = BorderStroke(1.dp, c.borderStrong),
                    modifier = Modifier.clickable { onBackToOverview() },
                ) {
                    Text(
                        text = "‹ Overview",
                        color = c.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    )
                }
            } else {
                val synced = !state.cloudSync.email.isBlank() || liveHr.bpm != null
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (synced) c.success else c.textMuted.copy(alpha = 0.5f)),
                    )
                    val titleSuffix = state.athlete.name.takeIf { state.athlete.onboarded && it.isNotBlank() && it != "You" }
                    Text(
                        text = if (titleSuffix != null) "Weights · $titleSuffix" else "Weights",
                        color = c.text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                    )
                }
            }

            // Center Live HR Pill (1-tap instant connect to last watch when idle; opens sheet when active or long-pressed)
            val hrZone = liveHr.bpm?.let {
                ScienceEngine.computeHrZone(it, state.athlete.baselineRhr, state.athlete.maxHr)
            }
            val hrBorder = when {
                liveHr.bpm != null && (hrZone?.zone ?: 1) >= 4 -> c.warning
                liveHr.bpm != null -> c.success
                liveHr.status == "connecting" || liveHr.status == "connected" -> c.warning
                else -> c.borderStrong
            }
            val shortWatch = if (state.wearable.deviceType == "garmin_venu_4s") "Garmin" else "Fitbit"
            Surface(
                shape = CircleShape,
                color = if (liveHr.bpm != null) c.successSoft else c.surface1,
                border = BorderStroke(1.dp, hrBorder),
                modifier = Modifier
                    .clip(CircleShape)
                    .combinedClickable(
                        onClick = {
                            if (liveHr.status == "disconnected") {
                                onQuickConnectWatch()
                            } else {
                                onOpenWearable()
                            }
                        },
                        onLongClick = { onOpenWearable() },
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    val pillText = when {
                        liveHr.bpm != null -> "♥ ${liveHr.bpm} bpm · Z${hrZone?.zone ?: 1}"
                        liveHr.status == "connecting" -> "♥ Pairing…"
                        liveHr.status == "connected" -> "♥ Locking…"
                        else -> "♥ $shortWatch HR"
                    }
                    Text(
                        text = pillText,
                        style = TabularMonoStyle,
                        fontSize = 12.sp,
                        color = if (liveHr.bpm != null) c.success else c.textSecondary,
                    )
                }
            }

            // Progress & Settings Buttons
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.athlete.onboarded && !inActiveDeck) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = c.surface1,
                        border = BorderStroke(1.dp, c.borderStrong),
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenProgress() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "📈",
                                fontSize = 16.sp,
                            )
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.surface1,
                    border = BorderStroke(1.dp, c.borderStrong),
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onOpenSettings() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings",
                            tint = c.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingStage(
    state: WeightsState,
    onStartGoogleRestore: () -> Unit,
    onCancel: (() -> Unit)? = null,
    onComplete: (
        name: String,
        bw: Double,
        age: Int,
        goals: List<String>,
        focus: List<String>,
        climber: Boolean,
        cardioGoal: String,
        days: Int,
        mins: Int,
        exp: String,
    ) -> Unit,
) {
    val c = LocalDeckColors.current
    val isLb = state.settings.unit == "lb"
    val initialBwDisplay = if (isLb) state.athlete.bodyweightKg * 2.2046226218 else state.athlete.bodyweightKg
    var name by remember { mutableStateOf(state.athlete.name.takeIf { it != "You" }.orEmpty()) }
    var bwText by remember { mutableStateOf(ScienceEngine.formatKgNumber(initialBwDisplay)) }
    var ageText by remember { mutableStateOf(state.athlete.age.toString()) }
    val selectedGoals = remember {
        mutableStateListOf<String>().also { list ->
            val current = ScienceEngine.normalizeAthleteGoals(state.athlete)
            list.addAll(current.ifEmpty { listOf("max_strength") })
        }
    }
    val selectedFocus = remember {
        mutableStateListOf<String>().also { list ->
            list.addAll(state.athlete.focusAreas.ifEmpty { listOf("pull", "core") })
        }
    }
    var climberMode by remember { mutableStateOf(state.athlete.climberMode ?: true) }
    var cardioGoal by remember { mutableStateOf(state.athlete.cardioGoal.ifBlank { "cardio_health" }) }
    var daysPerWeek by remember { mutableIntStateOf(state.athlete.daysPerWeek.coerceIn(2, 5)) }
    var targetMinutes by remember { mutableIntStateOf(state.athlete.targetMinutes.coerceIn(30, 90)) }
    var experience by remember { mutableStateOf(state.athlete.experience.ifBlank { "moderate" }) }

    val previewAthlete = state.athlete.copy(goals = selectedGoals.toList(), climberMode = climberMode)
    val goalDesc = ScienceEngine.describeAthleteGoals(previewAthlete)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, c.borderStrong),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Calibrate Your AI Coach", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = c.text)
                        Text("Manegg Motion · Matrix Stack & Periodization", fontSize = 12.sp, color = c.textSecondary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onCancel != null) {
                            TextButton(onClick = onCancel) {
                                Text("Cancel", color = c.textSecondary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        TextButton(onClick = onStartGoogleRestore) {
                            Text("☁️ Restore", color = c.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("First Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f),
                    )
                    OutlinedTextField(
                        value = bwText,
                        onValueChange = { bwText = it },
                        label = { Text(if (isLb) "BW (lb)" else "BW (kg)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(0.85f),
                    )
                    OutlinedTextField(
                        value = ageText,
                        onValueChange = { ageText = it },
                        label = { Text("Age") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.7f),
                    )
                }

                // Multi-Select Goals
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("PRIMARY GOALS", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                    Text(goalDesc.badge, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = c.accent)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (gid in ScienceEngine.SELECTABLE_GOAL_IDS) {
                        val gp = ScienceEngine.GOAL_PROFILES.getValue(gid)
                        val active = selectedGoals.contains(gid)
                        DeckChip(
                            label = "${gp.short} · ${gp.tagline.substringAfter("· ").ifEmpty { gp.tagline }}",
                            selected = active,
                            onClick = {
                                if (active && selectedGoals.size > 1) selectedGoals.remove(gid)
                                else if (!active) selectedGoals.add(gid)
                            },
                        )
                    }
                }

                // Climber Mode Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(c.surface2)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("🧗 Climber / Bouldering Mode", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = c.text)
                        Text("8-wk neural block · lean leg volume cap · Beastmaker coach", fontSize = 11.sp, color = c.textSecondary)
                    }
                    Switch(checked = climberMode, onCheckedChange = { climberMode = it })
                }

                // Priority Muscle Focus
                Text("PRIORITY FOCUS AREAS (EMPTY = FULL BODY)", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    DeckChip(
                        label = "Balanced Full Body",
                        selected = selectedFocus.isEmpty(),
                        onClick = { selectedFocus.clear() },
                    )
                    for (fa in ScienceEngine.FOCUS_AREAS) {
                        val on = selectedFocus.contains(fa.id)
                        DeckChip(
                            label = fa.label,
                            selected = on,
                            onClick = {
                                if (on) selectedFocus.remove(fa.id) else selectedFocus.add(fa.id)
                            },
                        )
                    }
                }

                // Days/Week, Session Minutes, Experience
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("DAYS / WK", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(2, 3, 4).forEach { d ->
                                DeckChip(label = "${d}d", selected = daysPerWeek == d, onClick = { daysPerWeek = d })
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("DURATION", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(30, 45, 60).forEach { m ->
                                DeckChip(label = "${m}m", selected = targetMinutes == m, onClick = { targetMinutes = m })
                            }
                        }
                    }
                }

                Text("EXPERIENCE (SCALES STARTING WEIGHTS)", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("beginner" to "New", "moderate" to "Moderate", "experienced" to "Experienced").forEach { (id, lbl) ->
                        DeckChip(label = lbl, selected = experience == id, onClick = { experience = id })
                    }
                }

                Text("CARDIO FINISHER", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("cardio_health" to "VO₂ + Zone 2", "fat_burn" to "Zone 2 Burn", "minimal" to "Warm-up Only").forEach { (id, lbl) ->
                        DeckChip(label = lbl, selected = cardioGoal == id, onClick = { cardioGoal = id })
                    }
                }

                Button(
                    onClick = {
                        val parsedBw = bwText.trim().replace(',', '.').toDoubleOrNull()
                        val bwKg = when {
                            parsedBw == null || parsedBw <= 0.0 -> state.athlete.bodyweightKg.coerceIn(35.0, 220.0)
                            isLb -> (parsedBw / 2.2046226218).coerceIn(35.0, 220.0)
                            else -> parsedBw.coerceIn(35.0, 220.0)
                        }
                        onComplete(
                            name.trim(),
                            bwKg,
                            ageText.trim().toIntOrNull() ?: state.athlete.age,
                            selectedGoals.toList(),
                            selectedFocus.toList(),
                            climberMode,
                            cardioGoal,
                            daysPerWeek,
                            targetMinutes,
                            experience,
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text("Build My Manegg Motion Plan →", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
fun BriefingStage(
    state: WeightsState,
    viewModel: WeightsViewModel,
) {
    val c = LocalDeckColors.current
    val sess = state.activeSession ?: return
    val readiness = sess.readiness
    val isClimber = ScienceEngine.isClimberAthlete(state.athlete)
    val fingerRec = remember(state.athlete) { HangboardEngine.recommendFingerProtocol(state.athlete) }
    val partnerSnaps by viewModel.partnerLiveSnapshots.collectAsState()
    val nowMs = System.currentTimeMillis()
    val activePartnerSnap = remember(partnerSnaps, state.partner) {
        val fresh = partnerSnaps.filter { nowMs - it.timestampMs < 45 * 60_000L }
        if (state.partner.pairSecret.isNotBlank()) {
            fresh.firstOrNull { it.pairSecret == state.partner.pairSecret }
        } else {
            fresh.maxByOrNull { it.timestampMs }
        }
    }
    val myPlanIds = remember(sess.steps) { sess.steps.map { it.stationId } }
    val mySetCounts = remember(sess.steps) {
        sess.steps.filter { it.type == "lift" }.associate { st -> st.stationId to PlannerEngine.countWorkRounds(st) }
    }
    val myTotalSets = remember(mySetCounts) { mySetCounts.values.sum() }
    val partnerTotalSets = remember(activePartnerSnap) { activePartnerSnap?.planSetCounts?.values?.sum() ?: 0 }
    val stationsMatch = activePartnerSnap != null &&
        activePartnerSnap.planStationIds.isNotEmpty() &&
        activePartnerSnap.planStationIds == myPlanIds
    val setsMatch = activePartnerSnap == null ||
        activePartnerSnap.planSetCounts.isEmpty() ||
        mySetCounts == activePartnerSnap.planSetCounts
    val planMatchesPartner = stationsMatch && setsMatch
    val timeDiffMin = if (activePartnerSnap != null && activePartnerSnap.estimatedMin > 0) {
        abs(sess.estimatedMin - activePartnerSnap.estimatedMin)
    } else {
        0
    }
    val hasBigPacingDiff = activePartnerSnap != null &&
        activePartnerSnap.planStationIds.isNotEmpty() &&
        (timeDiffMin >= 10 || (partnerTotalSets > 0 && abs(myTotalSets - partnerTotalSets) >= 2))
    var showPacingDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Readiness & Split Header Card
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, c.borderStrong),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val pillBg = when (readiness.status) {
                        "prime", "ready" -> c.successSoft
                        "fatigued" -> c.warningSoft
                        else -> c.dangerSoft
                    }
                    val pillFg = when (readiness.status) {
                        "prime", "ready" -> c.success
                        "fatigued" -> c.warning
                        else -> c.danger
                    }
                    Surface(shape = CircleShape, color = pillBg) {
                        Text(
                            text = "● ${readiness.label} (${readiness.score}) · ${readiness.summary.ifBlank { "Ready" }}",
                            color = pillFg,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Text(
                        text = "~${sess.estimatedMin} min · ${sess.mesoHeaderTag}",
                        style = TabularMonoStyle,
                        fontSize = 11.sp,
                        color = c.textSecondary,
                    )
                }

                Text(
                    text = "${sess.splitCode} · ${sess.splitName}",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp,
                    color = c.text,
                )
                val sessionIntent = remember(state.athlete, state.history, sess.id, sess.mesoWeek, sess.isDeload, sess.splitId) {
                    PlannerEngine.describeSessionIntent(state, sess)
                }
                Text(
                    text = "${sess.splitReason} · ${sessionIntent.why}",
                    fontSize = 12.sp,
                    color = c.textSecondary,
                )
                Text(
                    text = sessionIntent.effortRule,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (sessionIntent.canSkipDeload) c.warning else c.teal,
                )
                if (sessionIntent.canSkipDeload) {
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = c.warningSoft,
                        border = BorderStroke(1.dp, c.warning.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .clickable { viewModel.skipDeloadWeek(startImmediately = false) },
                    ) {
                        Text(
                            text = "⚡ Feel fresh? Skip Deload → ${sessionIntent.nextNonDeloadLabel}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.warning,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                if (sess.adaptations.isNotEmpty()) {
                    Text(
                        text = sess.adaptations.takeLast(3).joinToString("\n") { "✓ $it" },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.accent,
                    )
                }
            }
        }

        // Live 2-Phone Partner Sync Banner (shows immediately when your partner is active or Partner Mode is ON)
        val partnerFinished = activePartnerSnap != null &&
            (activePartnerSnap.phase == "finished" || activePartnerSnap.phase == "summary")
        if (activePartnerSnap != null || state.partner.enabled) {
            Surface(
                shape = RoundedCornerShape(13.dp),
                color = if (planMatchesPartner || partnerFinished) c.successSoft else c.tealSoft,
                border = BorderStroke(1.dp, if (planMatchesPartner || partnerFinished) c.success else c.teal),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.refreshPartnerSnapshots(userInitiated = true) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val headline = when {
                            partnerFinished && activePartnerSnap != null ->
                                "✅ ${activePartnerSnap.friendName} finished today's workout"
                            planMatchesPartner && activePartnerSnap != null ->
                                "🟢 Synced w/ ${activePartnerSnap.friendName} · Same ${myPlanIds.size} stations & $myTotalSets sets"
                            activePartnerSnap?.sharedTimeMin != null ->
                                "👥 ${activePartnerSnap.friendName} set shared ${activePartnerSnap.sharedTimeMin}m plan (${partnerTotalSets} sets)"
                            activePartnerSnap != null && hasBigPacingDiff ->
                                "⏱️ Pacing mismatch · ${activePartnerSnap.friendName}: ${partnerTotalSets} sets (~${activePartnerSnap.estimatedMin}m) vs You: $myTotalSets sets (~${sess.estimatedMin}m)"
                            activePartnerSnap != null ->
                                "👥 ${activePartnerSnap.friendName} is training · ${activePartnerSnap.splitName.ifBlank { "Workout" }}"
                            else ->
                                "👥 Partner Mode (${state.partner.name}) · Broadcasting ${myPlanIds.size} stations ($myTotalSets sets · ~${sess.estimatedMin}m)"
                        }
                        val sub = when {
                            partnerFinished && activePartnerSnap != null ->
                                "Completed ${activePartnerSnap.splitName.ifBlank { "workout" }} · Tap to refresh"
                            planMatchesPartner && activePartnerSnap != null -> {
                                val stLabel = activePartnerSnap.stationName.ifBlank { "Step ${activePartnerSnap.stepIndex + 1}" }
                                "Your own weights · ~${sess.estimatedMin}m · ${activePartnerSnap.friendName} is on $stLabel"
                            }
                            activePartnerSnap?.sharedTimeMin != null ->
                                "Tap Match to share exact stations & sets with your own weights"
                            activePartnerSnap != null && hasBigPacingDiff ->
                                "Pick a shared max time & equal sets so neither partner waits"
                            activePartnerSnap != null && activePartnerSnap.planStationIds.isNotEmpty() ->
                                "${activePartnerSnap.planStationIds.size} stations · Tap Match to share stations & sets (your weights)"
                            else ->
                                "Have ${state.partner.name} open Weights and tap Match"
                        }
                        Text(
                            text = headline,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (planMatchesPartner || partnerFinished) c.success else c.teal,
                        )
                        Text(
                            text = sub,
                            fontSize = 11.sp,
                            color = c.textSecondary,
                        )
                    }
                    if (activePartnerSnap != null && !partnerFinished && !planMatchesPartner && activePartnerSnap.planStationIds.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        val openPacingPrompt = hasBigPacingDiff && activePartnerSnap.sharedTimeMin == null
                        Button(
                            onClick = {
                                if (openPacingPrompt) {
                                    showPacingDialog = true
                                } else {
                                    viewModel.syncWorkoutToPartner(activePartnerSnap)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = c.teal, contentColor = c.bg),
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(9.dp),
                        ) {
                            Text(
                                if (openPacingPrompt) "Sync Pace →" else "Match →",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                    }
                }
            }
        }

        // Scrollable Station Preview List
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, c.borderStrong),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(sess.steps, key = { _, step -> step.id }) { idx, step ->
                    val canMoveUp = !step.done && idx > 0 && !sess.steps[idx - 1].done
                    val canMoveDown = !step.done && idx < sess.steps.lastIndex && !sess.steps[idx + 1].done
                    BriefingStepRow(
                        index = idx + 1,
                        step = step,
                        unit = state.settings.unit,
                        canMoveUp = canMoveUp,
                        canMoveDown = canMoveDown,
                        onMoveUp = { viewModel.moveStep(idx, idx - 1) },
                        onMoveDown = { viewModel.moveStep(idx, idx + 1) },
                        onAddSet = { viewModel.addSetToStep(idx) },
                        onRemoveSet = { viewModel.removeSetFromStep(idx) },
                        onSwap = { viewModel.openModal("options", stepIndex = idx) },
                        onClick = { viewModel.openModal("form", stepIndex = idx, initialTab = "setup") },
                    )
                }
            }
        }

        // Quick Shortcut Pills (Partner, Weekly Zone 2, Beastmaker Morning Fingers, Floor Map)
        val z2Summary = remember(state.athlete.zone2Logs, state.athlete.weeklyZone2TargetMin, state.history, state.wearable.googleHealthSummary) {
            com.tsuro.weights.domain.ProgressAnalytics.computeZone2Summary(state)
        }
        val z2Met = z2Summary.weeklyTargetMin > 0 && z2Summary.thisWeekZone2Min >= z2Summary.weeklyTargetMin
        val z2PillText = when {
            z2Met -> "✓ Z2 ${z2Summary.thisWeekZone2Min}m"
            z2Summary.weeklyTargetMin > 0 -> "❤️ Z2 ${z2Summary.thisWeekZone2Min}/${z2Summary.weeklyTargetMin}m"
            else -> "❤️ Zone 2"
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = if (state.partner.enabled) c.tealSoft else c.surface1,
                border = BorderStroke(1.dp, if (state.partner.enabled) c.teal else c.borderStrong),
                modifier = Modifier
                    .weight(0.95f)
                    .clickable { viewModel.openModal("partner") },
            ) {
                Text(
                    text = if (state.partner.enabled) "👥 ${state.partner.name}" else "👥 Partner",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.partner.enabled) c.teal else c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                )
            }

            Surface(
                shape = RoundedCornerShape(11.dp),
                color = if (z2Met) c.successSoft else c.surface1,
                border = BorderStroke(1.dp, if (z2Met) c.success else c.teal.copy(alpha = 0.6f)),
                modifier = Modifier
                    .weight(1.15f)
                    .clickable { viewModel.openModal("zone2") },
            ) {
                Text(
                    text = z2PillText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (z2Met) c.success else c.teal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                )
            }

            if (isClimber) {
                val doneToday = fingerRec.collagen.doneToday
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = if (doneToday) c.successSoft else c.surface1,
                    border = BorderStroke(1.dp, if (doneToday) c.success else c.borderStrong),
                    modifier = Modifier
                        .weight(1.0f)
                        .clickable { viewModel.openModal("hangboard") },
                ) {
                    Text(
                        text = if (doneToday) "✓ Fingers" else "🧗 Fingers",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (doneToday) c.success else c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(11.dp),
                color = c.surface1,
                border = BorderStroke(1.dp, c.borderStrong),
                modifier = Modifier
                    .weight(0.75f)
                    .clickable { viewModel.openModal("floor") },
            ) {
                Text(
                    text = "🗺️ Map",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                )
            }
        }

        // Bottom Dock CTA Bar (Tweak + Start / Resume Workout)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = { viewModel.openModal("tweak") },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, c.borderStrong),
                modifier = Modifier
                    .weight(0.36f)
                    .height(50.dp),
            ) {
                Text(if (sess.tweaks.isDefault) "Tweak" else "Tweak •", color = c.text, fontWeight = FontWeight.Bold)
            }

            val hasProgress = sess.startedAt != null || sess.steps.any { it.done || it.sets.any { s -> s.done } }
            Button(
                onClick = {
                    if (!hasProgress) {
                        viewModel.openModal("checkin")
                    } else {
                        viewModel.startOrResumeWorkout()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(0.64f)
                    .height(50.dp),
            ) {
                Text(
                    text = if (hasProgress) "Resume Workout →" else "Start Workout →",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                )
            }
        }
    }

    if (showPacingDialog && activePartnerSnap != null) {
        PartnerPacingDialog(
            myEstimatedMin = sess.estimatedMin,
            myTotalSets = myTotalSets,
            snap = activePartnerSnap,
            startOnConfirm = false,
            onDismiss = { showPacingDialog = false },
            onStartAnyway = {
                showPacingDialog = false
                viewModel.startOrResumeWorkout()
            },
            onApply = { sharedMaxMin, fixedSets, matchPartnerSets ->
                showPacingDialog = false
                viewModel.syncWorkoutToPartner(
                    snap = activePartnerSnap,
                    sharedMaxMinutes = sharedMaxMin,
                    fixedSetsPerLift = fixedSets,
                    matchPartnerSets = matchPartnerSets,
                    startImmediately = false,
                )
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartnerPacingDialog(
    myEstimatedMin: Int,
    myTotalSets: Int,
    snap: LivePartnerSnapshot,
    startOnConfirm: Boolean,
    onDismiss: () -> Unit,
    onStartAnyway: () -> Unit,
    onApply: (sharedMaxMin: Int?, fixedSets: Int?, matchPartnerSets: Boolean) -> Unit,
) {
    val c = LocalDeckColors.current
    val partnerTotalSets = snap.planSetCounts.values.sum()
    val partnerEstMin = snap.estimatedMin.takeIf { it > 0 } ?: myEstimatedMin
    val defaultSharedMin = remember(myEstimatedMin, partnerEstMin, snap.sharedTimeMin) {
        val raw = snap.sharedTimeMin ?: ((myEstimatedMin + partnerEstMin) / 2)
        listOf(30, 45, 60, 75, 90).minByOrNull { abs(it - raw) } ?: 60
    }
    var selectedMin by remember(snap.planVersion) { mutableIntStateOf(defaultSharedMin) }
    // "fit_time" | "partner_sets" | "fixed_2" | "fixed_3" | "fixed_4"
    var paceMode by remember(snap.planVersion) {
        mutableStateOf(if (snap.sharedTimeMin != null) "partner_sets" else "fit_time")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface1,
        title = {
            Text(
                text = "Sync Pacing w/ ${snap.friendName}",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                color = c.text,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = c.surface2,
                    border = BorderStroke(1.dp, c.borderStrong),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "You: $myTotalSets work sets (~${myEstimatedMin} min)",
                            style = TabularMonoStyle,
                            fontSize = 12.sp,
                            color = c.text,
                        )
                        Text(
                            text = "${snap.friendName}: ${if (partnerTotalSets > 0) "$partnerTotalSets work sets" else "${snap.planStationIds.size} stations"}${if (snap.estimatedMin > 0) " (~${snap.estimatedMin} min)" else ""}",
                            style = TabularMonoStyle,
                            fontSize = 12.sp,
                            color = c.teal,
                        )
                    }
                }

                Text(
                    text = "Set a shared max time & matching sets so you move through every station together (with your own weights).",
                    fontSize = 12.sp,
                    color = c.textSecondary,
                )

                Text("SHARED MAX TIME", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(30, 45, 60, 75, 90).forEach { mins ->
                        val active = paceMode != "partner_sets" && selectedMin == mins
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = if (active) c.accent else c.surface2,
                            border = BorderStroke(1.dp, if (active) c.accent else c.borderStrong),
                            modifier = Modifier.clickable {
                                selectedMin = mins
                                if (paceMode == "partner_sets") paceMode = "fit_time"
                            },
                        ) {
                            Text(
                                text = "${mins}m",
                                style = TabularMonoStyle,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) c.accentFg else c.text,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                Text("SETS PER STATION", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val modes = buildList {
                        add("fit_time" to "Auto-fit to ${selectedMin}m")
                        add("fixed_2" to "2 sets each")
                        add("fixed_3" to "3 sets each")
                        add("fixed_4" to "4 sets each")
                        if (partnerTotalSets > 0) {
                            add("partner_sets" to "Match ${snap.friendName} ($partnerTotalSets)")
                        }
                    }
                    modes.forEach { (id, label) ->
                        val active = paceMode == id
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = if (active) c.tealSoft else c.surface2,
                            border = BorderStroke(1.dp, if (active) c.teal else c.borderStrong),
                            modifier = Modifier.clickable { paceMode = id },
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (active) c.teal else c.textSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                Text(
                    text = "Your phone broadcasts the shared plan immediately — ${snap.friendName} just taps Match to sync to the exact same sets.",
                    fontSize = 11.sp,
                    color = c.textMuted,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (paceMode) {
                        "partner_sets" -> onApply(snap.sharedTimeMin, null, true)
                        "fixed_2" -> onApply(selectedMin, 2, false)
                        "fixed_3" -> onApply(selectedMin, 3, false)
                        "fixed_4" -> onApply(selectedMin, 4, false)
                        else -> onApply(selectedMin, null, false)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    if (startOnConfirm) "Sync & Start →" else "Apply & Broadcast →",
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = if (startOnConfirm) onStartAnyway else onDismiss) {
                Text(
                    if (startOnConfirm) "Start Anyway" else "Cancel",
                    color = c.textSecondary,
                )
            }
        },
    )
}

@Composable
private fun BriefingStepRow(
    index: Int,
    step: WorkoutStep,
    unit: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onAddSet: () -> Unit,
    onRemoveSet: () -> Unit,
    onSwap: () -> Unit,
    onClick: () -> Unit,
) {
    val c = LocalDeckColors.current
    val machine = FloorCatalog.getMachineById(step.stationId)
    val workSets = step.sets.filter { it.kind == "work" }
    val workRounds = PlannerEngine.countWorkRounds(step)
    val removableRounds = PlannerEngine.countRemovableWorkRounds(step)
    val isUni = PlannerEngine.isUnilateralStep(step)
    val firstWork = workSets.firstOrNull()

    val prescription = when (step.type) {
        "warmup", "cardio" -> "${(step.durationSec / 60).coerceAtLeast(1)} min · ${step.targetHrZone}"
        else -> {
            val sideTag = if (isUni) " L/R" else ""
            if (machine?.loadType == "bodyweight") {
                "$workRounds × ${firstWork?.targetReps ?: 12}$sideTag BW"
            } else {
                val repStr = if (firstWork != null && firstWork.repMin != firstWork.repMax) {
                    "${firstWork.repMin}–${firstWork.repMax}"
                } else {
                    "${firstWork?.targetReps ?: 8}"
                }
                "$workRounds × $repStr$sideTag @ ${ScienceEngine.formatSetLoadDisplay(machine, firstWork?.weightKg ?: 0.0, unit)}"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(if (step.done) c.successSoft else c.surface2)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (step.done) c.success else c.surface3),
                    contentAlignment = Alignment.Center,
                ) {
                    if (step.done) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = c.accentFg, modifier = Modifier.size(15.dp))
                    } else {
                        Text(index.toString(), style = TabularMonoStyle, fontSize = 12.sp, color = c.text)
                    }
                }
                Column {
                    Text(step.stationName, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = c.text)
                    Text(
                        text = "Zone ${step.zoneCode} · ${step.gymLabel}",
                        fontSize = 11.sp,
                        color = c.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (step.type == "lift" && step.rationale.isNotBlank()) {
                        val rationaleColor = when {
                            step.rationale.startsWith("▲") -> c.accent
                            step.rationale.startsWith("Deload") || step.rationale.startsWith("▼") -> c.warning
                            else -> c.textMuted
                        }
                        Text(
                            text = step.rationale,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = rationaleColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = prescription,
                style = TabularMonoStyle,
                fontSize = 12.sp,
                color = if (step.done) c.success else c.accent,
            )
        }

        if (!step.done) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (step.type == "lift") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val canRemove = removableRounds > 0
                        val canAdd = workRounds < 8
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = c.surface1,
                            border = BorderStroke(1.dp, c.border),
                            modifier = Modifier.clickable(enabled = canRemove) { onRemoveSet() },
                        ) {
                            Text(
                                text = "−",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (canRemove) c.text else c.textMuted.copy(alpha = 0.35f),
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = c.surface1,
                            border = BorderStroke(1.dp, if (canAdd) c.accent.copy(alpha = 0.6f) else c.border),
                            modifier = Modifier.clickable(enabled = canAdd) { onAddSet() },
                        ) {
                            Text(
                                text = "+ Set",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (canAdd) c.accent else c.textMuted.copy(alpha = 0.35f),
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                Row(
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = c.surface1,
                        border = BorderStroke(1.dp, c.border),
                        modifier = Modifier.clickable(enabled = canMoveUp) { onMoveUp() },
                    ) {
                        Text(
                            text = "↑",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (canMoveUp) c.text else c.textMuted.copy(alpha = 0.35f),
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(5.dp))
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = c.surface1,
                        border = BorderStroke(1.dp, c.border),
                        modifier = Modifier.clickable(enabled = canMoveDown) { onMoveDown() },
                    ) {
                        Text(
                            text = "↓",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (canMoveDown) c.text else c.textMuted.copy(alpha = 0.35f),
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = c.surface1,
                        border = BorderStroke(1.dp, c.borderStrong),
                        modifier = Modifier.clickable { onSwap() },
                    ) {
                        Text(
                            text = "⇄ Swap",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.warning,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ActiveDeckStage(
    state: WeightsState,
    timerRemainingSec: Int,
    viewModel: WeightsViewModel,
) {
    val c = LocalDeckColors.current
    val sess = state.activeSession ?: return
    val step = sess.steps.getOrNull(sess.currentStepIndex) ?: return
    val prevStep = sess.steps.getOrNull(sess.currentStepIndex - 1)
    val machine = FloorCatalog.getMachineById(step.stationId)
    val walkMeters = FloorCatalog.walkingDistanceMeters(prevStep?.stationId, step.stationId, state.floorOverrides)

    val nextSetIndex = step.sets.indexOfFirst { !it.done }
    val activeSet = step.sets.getOrNull(nextSetIndex)
    val isResting = state.timer.running && state.timer.mode == "rest"
    val partnerSnaps by viewModel.partnerLiveSnapshots.collectAsState()
    val activePartnerSnap = remember(partnerSnaps, state.partner, timerRemainingSec) {
        val now = System.currentTimeMillis()
        val fresh = partnerSnaps.filter { now - it.timestampMs < 45 * 60_000L }
        fresh.firstOrNull { state.partner.pairSecret.isNotBlank() && it.pairSecret == state.partner.pairSecret }
            ?: if (state.partner.enabled) fresh.maxByOrNull { it.timestampMs } else null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Main Station Deck Card
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, c.borderStrong),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                // Title + German Matrix Sticker + Load Pin Instruction
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "STEP ${sess.currentStepIndex + 1}/${sess.steps.size} · ZONE ${step.zoneCode}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = c.warning,
                        )
                        Text(
                            text = step.stationName,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 21.sp,
                            color = c.text,
                        )
                        Text(
                            text = step.gymLabel,
                            fontSize = 12.sp,
                            color = c.textSecondary,
                        )
                    }

                    // Physical Pin/Plate Step Nudgers (- / +)
                    if (step.type == "lift" && machine != null && machine.loadType != "bodyweight" && activeSet != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = c.surface2,
                                border = BorderStroke(1.dp, c.borderStrong),
                                modifier = Modifier
                                    .size(42.dp)
                                    .clickable { viewModel.nudgeCurrentStationWeight(-1) },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Remove, contentDescription = "Lighter", tint = c.text, modifier = Modifier.size(18.dp))
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = c.surface2,
                                border = BorderStroke(1.dp, c.borderStrong),
                                modifier = Modifier
                                    .size(42.dp)
                                    .clickable { viewModel.nudgeCurrentStationWeight(+1) },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Add, contentDescription = "Heavier", tint = c.text, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                // Exact Matrix Stack Pin + Dial / Plate Breakdown Banner
                if (step.type == "lift" && machine != null && activeSet != null) {
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = c.surface2,
                        border = BorderStroke(1.dp, c.borderStrong),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "🎯 ${ScienceEngine.describeMachineSetupLoad(machine, activeSet.weightKg, state.settings.unit)}",
                            style = TabularMonoStyle,
                            fontSize = 13.sp,
                            color = c.accent,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                        )
                    }
                }

                // Coach Cue or Live Adaptation Banner (hidden on Cardio/Warmup unless an adaptation banner is active, maximizing HR graph height)
                if (step.type == "lift" || step.adaptationBanner.isNotBlank()) {
                    val hasAdapt = step.adaptationBanner.isNotBlank()
                    val bannerText = if (hasAdapt) step.adaptationBanner else step.cue
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = if (hasAdapt) c.accentSoft else c.surface2.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (!hasAdapt && step.type == "lift" && step.rationale.isNotBlank()) {
                                val rColor = when {
                                    step.rationale.startsWith("▲") -> c.accent
                                    step.rationale.startsWith("Deload") || step.rationale.startsWith("▼") -> c.warning
                                    else -> c.teal
                                }
                                Text(
                                    text = step.rationale,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = rColor,
                                )
                            }
                            Text(
                                text = bannerText,
                                fontSize = 12.sp,
                                color = if (hasAdapt) c.accent else c.textSecondary,
                            )
                        }
                    }
                }

                // Live 2-Phone Partner Strip (real station, live rest countdown, tap to refresh, no false sync nags)
                if (state.partner.enabled || activePartnerSnap != null) {
                    val snap = activePartnerSnap
                    var liveNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
                    LaunchedEffect(snap?.restEndMs, snap?.timestampMs) {
                        liveNowMs = System.currentTimeMillis()
                        val endMs = snap?.restEndMs
                        if (endMs != null && endMs > liveNowMs) {
                            while (liveNowMs < endMs + 1000L) {
                                delay(1000L)
                                liveNowMs = System.currentTimeMillis()
                            }
                        }
                    }
                    val partnerFinished = snap != null && (snap.phase == "finished" || snap.phase == "summary")
                    val planDiverged = snap != null &&
                        PlannerEngine.hasPartnerPlanDiverged(sess, snap, state.partner.syncedPlanVersion)
                    val sameStation = snap != null && !partnerFinished &&
                        (snap.stationId == step.stationId || (snap.stationId.isBlank() && snap.stepIndex == sess.currentStepIndex))
                    val partnerStepInMyPlan = if (!partnerFinished && snap?.phase != "briefing") {
                        snap?.stationId?.takeIf { it.isNotBlank() }?.let { pid ->
                            sess.steps.indexOfFirst { it.stationId == pid && !it.done }.takeIf { it >= 0 }
                        }
                    } else {
                        null
                    }
                    val stripBg = when {
                        sameStation || partnerFinished -> c.successSoft
                        snap != null -> c.tealSoft
                        else -> c.surface2
                    }
                    val stripBorder = when {
                        sameStation || partnerFinished -> c.success.copy(alpha = 0.55f)
                        snap != null -> c.teal.copy(alpha = 0.55f)
                        else -> c.border
                    }
                    val stripFg = if (sameStation || partnerFinished) c.success else c.teal

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = stripBg,
                        border = BorderStroke(1.dp, stripBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { viewModel.refreshPartnerSnapshots(userInitiated = true) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val pText = if (snap != null) {
                                if (partnerFinished) {
                                    "✅ ${snap.friendName} finished workout"
                                } else {
                                    val restRem = snap.restEndMs?.let { ((it - liveNowMs) / 1000L).toInt() }?.takeIf { it > 0 }
                                    val restStr = restRem?.let { " · Resting ${it / 60}:${String.format(Locale.US, "%02d", it % 60)}" } ?: ""
                                    val setStr = if (snap.setsTotal > 0) " · Set ${snap.setsDone}/${snap.setsTotal}" else ""
                                    if (sameStation) {
                                        "🟢 ${snap.friendName} is here$setStr$restStr"
                                    } else {
                                        val pName = snap.stationName.ifBlank {
                                            FloorCatalog.getMachineById(snap.stationId)?.shortName ?: "Step ${snap.stepIndex + 1}"
                                        }
                                        val dist = if (snap.stationId.isNotBlank()) {
                                            FloorCatalog.walkingDistanceMeters(step.stationId, snap.stationId, state.floorOverrides)
                                        } else {
                                            0
                                        }
                                        val distStr = if (dist > 0) " (${dist}m)" else ""
                                        "🟡 ${snap.friendName}: $pName$distStr$setStr$restStr"
                                    }
                                }
                            } else {
                                val rx = step.partner?.prescription ?: "Work in together (+20s shared rest)"
                                "👥 w/ ${state.partner.name} · $rx · tap ↻"
                            }
                            Text(
                                text = pText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = stripFg,
                                modifier = Modifier.weight(1f),
                            )
                            if (planDiverged && snap != null) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = c.teal,
                                    modifier = Modifier.clickable { viewModel.syncWorkoutToPartner(snap) },
                                ) {
                                    Text(
                                        text = "Match",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = c.bg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            } else if (!sameStation && partnerStepInMyPlan != null) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = c.surface1,
                                    border = BorderStroke(1.dp, c.teal),
                                    modifier = Modifier.clickable { viewModel.jumpToStep(partnerStepInMyPlan) },
                                ) {
                                    Text(
                                        text = "Join →",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = c.teal,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Sets Checklist or Live Cardio / VO₂max Telemetry Cockpit
                var editingSetIdx by remember(step.id) { mutableStateOf<Int?>(null) }
                if (step.type == "lift") {
                    val workRounds = PlannerEngine.countWorkRounds(step)
                    val removableRounds = PlannerEngine.countRemovableWorkRounds(step)
                    val isUni = PlannerEngine.isUnilateralStep(step)
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(step.sets) { sIdx, set ->
                            DeckSetRow(
                                set = set,
                                isCurrent = sIdx == nextSetIndex,
                                machine = machine,
                                unit = state.settings.unit,
                                onClick = if (set.done) {
                                    { editingSetIdx = sIdx }
                                } else {
                                    null
                                },
                            )
                        }
                        item(key = "add_set_row") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val canAdd = workRounds < 8
                                Surface(
                                    shape = RoundedCornerShape(11.dp),
                                    color = c.surface2,
                                    border = BorderStroke(
                                        1.dp,
                                        if (canAdd) c.accent.copy(alpha = 0.55f) else c.border,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(11.dp))
                                        .clickable(enabled = canAdd) { viewModel.addSetToCurrentStep() },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            Icons.Default.Add,
                                            contentDescription = "Add set",
                                            tint = if (canAdd) c.accent else c.textMuted,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = if (isUni) "Add set (L+R)" else "Add set",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (canAdd) c.accent else c.textMuted,
                                        )
                                    }
                                }
                                if (removableRounds > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(11.dp),
                                        color = c.surface2,
                                        border = BorderStroke(1.dp, c.borderStrong),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(11.dp))
                                            .clickable { viewModel.removeSetFromCurrentStep() },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                Icons.Default.Remove,
                                                contentDescription = "Remove extra set",
                                                tint = c.textSecondary,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    CardioLiveCockpit(
                        state = state,
                        step = step,
                        timerRemainingSec = timerRemainingSec,
                        viewModel = viewModel,
                        modifier = Modifier.weight(1f),
                    )
                }

                val editTargetIdx = editingSetIdx
                val editTargetSet = editTargetIdx?.let { step.sets.getOrNull(it) }
                if (editTargetIdx != null && editTargetSet != null) {
                    val hasRemainingUndoneWork = editTargetSet.kind == "work" &&
                        step.sets.drop(editTargetIdx + 1).any { it.kind == "work" && !it.done }
                    EditRecordedSetDialog(
                        stationName = step.stationName,
                        set = editTargetSet,
                        machine = machine,
                        unit = state.settings.unit,
                        hasRemainingWorkSets = hasRemainingUndoneWork,
                        onDismiss = { editingSetIdx = null },
                        onSave = { newWeightKg, newReps, applyRemaining ->
                            editingSetIdx = null
                            viewModel.editRecordedSet(
                                stepIndex = sess.currentStepIndex,
                                setIndex = editTargetIdx,
                                newWeightKg = newWeightKg,
                                newActualReps = newReps,
                                applyWeightToRemaining = applyRemaining,
                            )
                        },
                        onUnlog = {
                            editingSetIdx = null
                            viewModel.unlogRecordedSet(sess.currentStepIndex, editTargetIdx)
                        },
                    )
                }

                // Station Card Footer Links (Walk Map & Setup | Busy / Swap)
                HorizontalDivider(color = c.border)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (walkMeters > 0) "📍 Walk ${walkMeters}m · Setup & Map" else "📍 Setup, Form Fix & Map",
                        color = c.teal,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                viewModel.openModal(
                                    name = "form",
                                    stepIndex = sess.currentStepIndex,
                                    initialTab = if (walkMeters > 0) "map" else "setup",
                                )
                            }
                            .padding(vertical = 4.dp, horizontal = 4.dp),
                    )
                    Text(
                        text = "Busy / Swap ⋯",
                        color = c.warning,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { viewModel.openModal("options", stepIndex = sess.currentStepIndex) }
                            .padding(vertical = 4.dp, horizontal = 4.dp),
                    )
                }
            }
        }

        // Contextual Bottom Action Dock (.deck-dock)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, if (isResting) c.success else c.borderStrong),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
        ) {
            when {
                isResting -> {
                    RestingDockContent(
                        state = state,
                        step = step,
                        remainingSec = timerRemainingSec,
                        onMinus15 = { viewModel.adjustRunningTimer(-15) },
                        onPlus30 = { viewModel.adjustRunningTimer(+30) },
                        onNextSet = { viewModel.skipRestTimer() },
                        onCalibrate = { delta -> viewModel.applyFirstExposureCalibration(delta) },
                    )
                }
                step.type == "warmup" || step.type == "cardio" -> {
                    CardioTimedDockContent(
                        step = step,
                        timer = state.timer,
                        onStart = { viewModel.startTimedStepClock() },
                        onTogglePause = { viewModel.togglePauseTimedStepClock() },
                        onSkipSegment = { viewModel.jumpCardioSegment(1) },
                        onAdjustMin = { deltaSec -> viewModel.adjustRunningTimer(deltaSec) },
                        onFinishStep = { viewModel.completeTimedOrSkippedStep(skipped = false) },
                        onSkipStep = { viewModel.completeTimedOrSkippedStep(skipped = true) },
                    )
                }
                activeSet != null && activeSet.kind == "warmup" -> {
                    WarmupSetDockContent(
                        set = activeSet,
                        machine = machine,
                        unit = state.settings.unit,
                        onLogWarmup = { viewModel.logSetReps(activeSet.targetReps) },
                        onSkipWarmup = { viewModel.skipCurrentWarmupSet() },
                    )
                }
                activeSet != null -> {
                    val isLastSet = nextSetIndex == step.sets.lastIndex
                    WorkingRepPickerDockContent(
                        stepId = step.id,
                        set = activeSet,
                        isLastSet = isLastSet,
                        onPickReps = { reps -> viewModel.logSetReps(reps) },
                    )
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "✓ All sets logged · Tap any set above to edit weight or reps",
                            fontSize = 12.sp,
                            color = c.textSecondary,
                        )
                        Button(
                            onClick = { viewModel.resumeNextUndoneStep() },
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                        ) {
                            Text("Continue Workout →", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckSetRow(
    set: LiftSet,
    isCurrent: Boolean,
    machine: com.tsuro.weights.domain.GymMachine?,
    unit: String,
    onClick: (() -> Unit)? = null,
) {
    val c = LocalDeckColors.current
    val bg = when {
        set.done -> c.successSoft
        isCurrent -> c.surface3
        else -> c.surface2
    }
    val borderColor = when {
        isCurrent -> c.warning
        set.done -> c.success.copy(alpha = 0.45f)
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(11.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val baseBadge = if (set.kind == "warmup") "WU ${set.warmupIndex}" else "SET ${set.setIndex}"
            val badgeText = if (set.side.isNotBlank()) "$baseBadge · ${set.side}" else baseBadge
            val badgeBg = when {
                set.kind == "warmup" -> c.warningSoft
                set.side == "L" -> c.tealSoft
                set.side == "R" -> c.accentSoft
                else -> c.surface1
            }
            val badgeFg = when {
                set.kind == "warmup" -> c.warning
                set.side == "L" -> c.teal
                set.side == "R" -> c.accent
                else -> c.textSecondary
            }
            Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                Text(
                    text = badgeText,
                    style = TabularMonoStyle,
                    fontSize = 10.sp,
                    color = badgeFg,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
            }
            val loadStr = ScienceEngine.formatSetLoadDisplay(machine, set.weightKg, unit)
            Text(loadStr, style = TabularMonoStyle, fontSize = 14.sp, color = c.text)
        }

        val rightLabel = when {
            set.done -> "✓ ${set.actualReps ?: set.targetReps} reps  ✎"
            set.kind == "warmup" -> "${set.targetReps} reps"
            set.repMin != set.repMax -> "${set.repMin}–${set.repMax} reps · RIR ${set.rir}"
            else -> "${set.targetReps} reps · RIR ${set.rir}"
        }
        val rightColor = when {
            set.done -> c.success
            isCurrent -> c.warning
            else -> c.textSecondary
        }
        Text(rightLabel, style = TabularMonoStyle, fontSize = 12.sp, color = rightColor)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditRecordedSetDialog(
    stationName: String,
    set: LiftSet,
    machine: com.tsuro.weights.domain.GymMachine?,
    unit: String,
    hasRemainingWorkSets: Boolean,
    onDismiss: () -> Unit,
    onSave: (newWeightKg: Double, newReps: Int, applyWeightToRemaining: Boolean) -> Unit,
    onUnlog: () -> Unit,
) {
    val c = LocalDeckColors.current
    val isBw = machine?.loadType == "bodyweight"
    val isLb = unit == "lb"
    fun kgToDisplay(kg: Double): Double = if (isLb) kg * 2.20462 else kg
    fun displayToKg(v: Double): Double = if (isLb) v / 2.20462 else v

    var weightKg by remember(set) { mutableStateOf(set.weightKg) }
    var reps by remember(set) { mutableIntStateOf(set.actualReps ?: set.targetReps) }
    var applyRemaining by remember(set) { mutableStateOf(hasRemainingWorkSets) }
    var manualWeightMode by remember(set) { mutableStateOf(false) }
    var manualWeightText by remember(set, unit) { mutableStateOf(ScienceEngine.formatKgNumber(kgToDisplay(set.weightKg))) }

    val baseBadge = if (set.kind == "warmup") "Warm-up ${set.warmupIndex}" else "Set ${set.setIndex}"
    val setLabel = if (set.side.isNotBlank()) "$baseBadge (${set.side})" else baseBadge
    val weightChanged = abs(weightKg - set.weightKg) > 0.01

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface1,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("EDIT $setLabel".uppercase(), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.accent)
                Text(stationName, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = c.text)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!isBw) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("WEIGHT", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                            Text(
                                text = if (manualWeightMode) "Use stepper" else "Type exact",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.teal,
                                modifier = Modifier.clickable {
                                    manualWeightMode = !manualWeightMode
                                    manualWeightText = ScienceEngine.formatKgNumber(kgToDisplay(weightKg))
                                },
                            )
                        }
                        if (manualWeightMode) {
                            OutlinedTextField(
                                value = manualWeightText,
                                onValueChange = { raw ->
                                    manualWeightText = raw
                                    raw.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0.0 }?.let { typed ->
                                        weightKg = kotlin.math.round(displayToKg(typed) * 100.0) / 100.0
                                    }
                                },
                                label = { Text("Weight ($unit${ScienceEngine.loadUnitSuffix(machine)})") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        weightKg = if (machine != null) {
                                            ScienceEngine.nudgeWeightKg(machine, weightKg, -1)
                                        } else {
                                            (weightKg - 2.5).coerceAtLeast(0.0)
                                        }
                                        manualWeightText = ScienceEngine.formatKgNumber(kgToDisplay(weightKg))
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    Text("−", fontSize = 18.sp, fontWeight = FontWeight.Black, color = c.text)
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = c.surface2,
                                    border = BorderStroke(1.dp, c.borderStrong),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
                                    ) {
                                        Text(
                                            text = ScienceEngine.formatSetLoadDisplay(machine, weightKg, unit),
                                            style = TabularMonoStyle,
                                            fontSize = 15.sp,
                                            color = c.text,
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        weightKg = if (machine != null) {
                                            ScienceEngine.nudgeWeightKg(machine, weightKg, +1)
                                        } else {
                                            weightKg + 2.5
                                        }
                                        manualWeightText = ScienceEngine.formatKgNumber(kgToDisplay(weightKg))
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                ) {
                                    Text("+", fontSize = 18.sp, fontWeight = FontWeight.Black, color = c.text)
                                }
                            }
                        }
                    }
                }

                // Reps stepper & quick rep chips
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("REPS COMPLETED", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { reps = (reps - 1).coerceAtLeast(0) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text("−", fontSize = 18.sp, fontWeight = FontWeight.Black, color = c.text)
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = c.surface2,
                            border = BorderStroke(1.dp, c.borderStrong),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 10.dp),
                            ) {
                                Text(
                                    text = "$reps reps",
                                    style = TabularMonoStyle,
                                    fontSize = 16.sp,
                                    color = c.accent,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { reps = (reps + 1).coerceAtMost(100) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text("+", fontSize = 18.sp, fontWeight = FontWeight.Black, color = c.text)
                        }
                    }

                    val quickStart = (set.repMin - 2).coerceAtLeast(1)
                    val quickEnd = (set.repMax + 2).coerceAtLeast(quickStart + 5)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        (quickStart..quickEnd).forEach { r ->
                            DeckChip(
                                label = "$r",
                                selected = reps == r,
                                onClick = { reps = r },
                            )
                        }
                    }
                }

                if (!isBw && hasRemainingWorkSets && weightChanged) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Also update remaining sets to ${ScienceEngine.formatSetLoadDisplay(machine, weightKg, unit)}",
                            fontSize = 12.sp,
                            color = c.textSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(checked = applyRemaining, onCheckedChange = { applyRemaining = it })
                    }
                }

                if (set.done) {
                    HorizontalDivider(color = c.border)
                    TextButton(
                        onClick = onUnlog,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Undo / Un-log This Set", color = c.danger, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(weightKg, reps, hasRemainingWorkSets && weightChanged && applyRemaining) },
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("Save", fontWeight = FontWeight.ExtraBold)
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
private fun RestingDockContent(
    state: WeightsState,
    step: WorkoutStep,
    remainingSec: Int,
    onMinus15: () -> Unit,
    onPlus30: () -> Unit,
    onNextSet: () -> Unit,
    onCalibrate: (Int) -> Unit,
) {
    val c = LocalDeckColors.current
    val totalDur = state.timer.durationSec.coerceAtLeast(1)
    val progress = (1f - (remainingSec.toFloat() / totalDur.toFloat())).coerceIn(0f, 1f)
    val mins = remainingSec / 60
    val secs = remainingSec % 60
    val clock = String.format(Locale.US, "%d:%02d", mins, secs)

    val isSideSwitch = state.timer.label == "Switch sides"
    val nextUndone = step.sets.firstOrNull { !it.done }
    val nextSideWord = when (nextUndone?.side) {
        "L" -> "Left"
        "R" -> "Right"
        else -> "Other Side"
    }

    val machine = FloorCatalog.getMachineById(step.stationId)
    val rec = state.athlete.lifts[step.stationId]
    val doneWork = step.sets.filter { it.kind == "work" && it.done }
    val doneWorkRounds = if (doneWork.any { it.side.isNotBlank() }) {
        doneWork.groupBy { it.setIndex }.count { (_, pair) -> pair.any { it.side == "R" } }
    } else {
        doneWork.size
    }
    val showFirstExposureCalibration =
        !isSideSwitch && machine != null && machine.loadType != "bodyweight" && doneWorkRounds == 1 &&
            rec?.calibrated != true && !step.calibrationShown

    Column(
        modifier = Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = if (isSideSwitch) "SWITCH SIDES → ${nextSideWord.uppercase()}" else "ATP-PCr RECOVERY REST",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (isSideSwitch) c.teal else c.success,
                )
                Text(clock, style = TabularMonoStyle, fontSize = 28.sp, color = c.text)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!isSideSwitch) {
                    OutlinedButton(
                        onClick = onMinus15,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("-15s", style = TabularMonoStyle, fontSize = 12.sp, color = c.text)
                    }
                    OutlinedButton(
                        onClick = onPlus30,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("+30s", style = TabularMonoStyle, fontSize = 12.sp, color = c.text)
                    }
                }
                Button(
                    onClick = onNextSet,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isSideSwitch) c.teal else c.accent,
                        contentColor = if (isSideSwitch) c.bg else c.accentFg,
                    ),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = if (isSideSwitch) "Start $nextSideWord →" else "Next Set →",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                    )
                }
            }
        }

        LinearProgressIndicator(
            progress = { progress },
            color = if (isSideSwitch) c.teal else c.success,
            trackColor = c.surface3,
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape),
        )

        if (state.timer.hrReason.isNotBlank()) {
            Text(state.timer.hrReason, fontSize = 11.sp, color = c.warning, fontWeight = FontWeight.SemiBold)
        }

        if (showFirstExposureCalibration) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = c.surface2,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("FIRST-SET CALIBRATION · HOW DID THAT WEIGHT FEEL?", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onCalibrate(+2) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        ) {
                            Text("Too Light (+2)", fontSize = 11.sp, color = c.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { onCalibrate(0) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        ) {
                            Text("Spot On ✓", fontSize = 11.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { onCalibrate(-2) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                        ) {
                            Text("Too Heavy (-2)", fontSize = 11.sp, color = c.warning, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WarmupSetDockContent(
    set: LiftSet,
    machine: GymMachine?,
    unit: String,
    onLogWarmup: () -> Unit,
    onSkipWarmup: () -> Unit,
) {
    val c = LocalDeckColors.current
    val sideWord = when (set.side) {
        "L" -> " · LEFT"
        "R" -> " · RIGHT"
        else -> ""
    }
    Column(
        modifier = Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "WARM-UP SET ${set.warmupIndex}/${set.warmupTotal}$sideWord · GROOVE & JOINT PREP",
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            color = c.warning,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onSkipWarmup,
                shape = RoundedCornerShape(13.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                modifier = Modifier.height(48.dp),
            ) {
                Text(
                    text = "Skip",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = c.textSecondary,
                )
            }
            Button(
                onClick = onLogWarmup,
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                shape = RoundedCornerShape(13.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Text(
                    text = "Log ${set.targetReps} WU${if (set.side.isNotBlank()) " (${set.side})" else ""} @ ${ScienceEngine.formatSetLoadDisplay(machine, set.weightKg, unit)}",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun WorkingRepPickerDockContent(
    stepId: String,
    set: LiftSet,
    isLastSet: Boolean,
    onPickReps: (Int) -> Unit,
) {
    val c = LocalDeckColors.current
    val choices = remember(set) { PlannerEngine.buildRepChoices(set) }
    val effortCue = remember(set, isLastSet) { PlannerEngine.describeSetEffortTarget(set, isLastSet) }
    var pickerMode by remember(stepId, set.setIndex, set.side, set.kind, set.done, set.weightKg) { mutableStateOf("main") }

    val lowChoice = choices.firstOrNull()
    val highChoice = choices.lastOrNull()
    val lowCap = lowChoice?.second ?: 1
    val highFloor = highChoice?.second ?: (set.targetReps + 3)
    val sideTag = when (set.side) {
        "L" -> " · LEFT"
        "R" -> " · RIGHT"
        else -> ""
    }

    Column(
        modifier = Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val title = when (pickerMode) {
                "low" -> "EXACT REPS (0–$lowCap) · SET ${set.setIndex}$sideTag"
                "high" -> "EXACT REPS ($highFloor+) · SET ${set.setIndex}$sideTag"
                else -> "TAP COMPLETED REPS · SET ${set.setIndex}$sideTag"
            }
            Text(
                text = title,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                color = when {
                    pickerMode == "low" -> c.warning
                    set.side == "L" -> c.teal
                    set.side == "R" -> c.accent
                    else -> c.textMuted
                },
            )
            if (pickerMode != "main") {
                Text(
                    text = "← Back",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.teal,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { pickerMode = "main" }
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            } else {
                Text(
                    text = effortCue,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (set.rir == 0 && isLastSet) c.warning else c.textSecondary,
                )
            }
        }

        when (pickerMode) {
            "low" -> {
                val exactLow = remember(lowCap) { (0..lowCap).toList() }
                val rows = remember(exactLow) {
                    if (exactLow.size <= 6) listOf(exactLow)
                    else exactLow.chunked((exactLow.size + 1) / 2)
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows.forEach { rowValues ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            rowValues.forEach { repVal ->
                                val isSevere = repVal <= set.repMin - 3
                                Surface(
                                    shape = RoundedCornerShape(11.dp),
                                    color = if (isSevere) c.danger.copy(alpha = 0.14f) else c.surface2,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSevere) c.danger.copy(alpha = 0.55f) else c.borderStrong,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .clickable {
                                            pickerMode = "main"
                                            onPickReps(repVal)
                                        },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = repVal.toString(),
                                            style = TabularMonoStyle,
                                            fontSize = 15.sp,
                                            color = if (isSevere) c.danger else c.text,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            "high" -> {
                val exactHigh = remember(highFloor) {
                    listOf(
                        highFloor,
                        highFloor + 1,
                        highFloor + 2,
                        highFloor + 3,
                        highFloor + 4,
                        highFloor + 5,
                        highFloor + 6,
                        highFloor + 8,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    exactHigh.chunked(4).forEach { rowValues ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            rowValues.forEach { repVal ->
                                Surface(
                                    shape = RoundedCornerShape(11.dp),
                                    color = c.surface2,
                                    border = BorderStroke(1.dp, c.accent.copy(alpha = 0.5f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .clickable {
                                            pickerMode = "main"
                                            onPickReps(repVal)
                                        },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = repVal.toString(),
                                            style = TabularMonoStyle,
                                            fontSize = 15.sp,
                                            color = c.accent,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    choices.forEach { (label, repValue) ->
                        val isLowOverflow = label.startsWith("≤")
                        val isHighOverflow = label.endsWith("+")
                        val isTargetMid = repValue == set.targetReps && !isLowOverflow && !isHighOverflow
                        val inWindow = repValue in set.repMin..set.repMax && !isLowOverflow && !isHighOverflow
                        val bg = when {
                            isTargetMid -> c.accent
                            inWindow -> c.surface3
                            else -> c.surface2
                        }
                        val fg = if (isTargetMid) c.accentFg else c.text
                        val border = if (isTargetMid) c.accent else c.borderStrong
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = bg,
                            border = BorderStroke(1.dp, border),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clickable {
                                    when {
                                        isLowOverflow -> pickerMode = "low"
                                        isHighOverflow -> pickerMode = "high"
                                        else -> onPickReps(repValue)
                                    }
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(label, style = TabularMonoStyle, fontSize = 15.sp, color = fg)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SummaryStage(
    state: WeightsState,
    onExtend: () -> Unit,
    onSaveFinish: () -> Unit,
    onEditSet: (stepIdx: Int, setIdx: Int, weightKg: Double, reps: Int) -> Unit = { _, _, _, _ -> },
    onUnlogSet: (stepIdx: Int, setIdx: Int) -> Unit = { _, _ -> },
) {
    val c = LocalDeckColors.current
    val sess: WorkoutSession = state.activeSession ?: return
    val totalWorkingSets = sess.steps.sumOf { st ->
        val doneWork = st.sets.filter { it.kind == "work" && it.done }
        if (doneWork.any { it.side.isNotBlank() }) doneWork.map { it.setIndex }.distinct().size else doneWork.size
    }
    val cardioMin = sess.steps.filter { it.type == "cardio" && it.done }.sumOf { it.completedActualSec ?: it.durationSec } / 60
    val avgBpm = sess.bpmSamples.takeIf { it.isNotEmpty() }?.average()?.toInt()
    val peakBpm = sess.bpmSamples.maxOrNull()

    var inspectingStepIdx by remember(sess.id) { mutableStateOf<Int?>(null) }
    var editingPair by remember(sess.id) { mutableStateOf<Pair<Int, Int>?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, c.borderStrong),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("SESSION COMPLETE · ${sess.mesoHeaderTag.uppercase()}", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.success)
                val completedSplitName = PlannerEngine.resolveDynamicSplitName(
                    baseSplitId = sess.splitId,
                    baseSplitName = PlannerEngine.SPLIT_TEMPLATES[sess.splitId]?.name ?: sess.splitName,
                    steps = sess.steps,
                    completedOnly = true,
                )
                Text(completedSplitName, fontWeight = FontWeight.ExtraBold, fontSize = 23.sp, color = c.text)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatBox("WORKING SETS", totalWorkingSets.toString(), Modifier.weight(1f))
                    StatBox("CARDIO MIN", "${cardioMin}m", Modifier.weight(1f))
                    StatBox("AVG / PEAK HR", if (avgBpm != null) "$avgBpm / $peakBpm" else "—", Modifier.weight(1f))
                }

                HorizontalDivider(color = c.border)
                Text("LOGGED STATIONS (TAP TO EDIT)", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val loggedPairs = sess.steps.mapIndexedNotNull { stepIdx, st ->
                        if (st.type == "lift" && st.sets.any { it.kind == "work" && it.done }) stepIdx to st else null
                    }
                    itemsIndexed(loggedPairs) { _, (stepIdx, st) ->
                        val doneSets = st.sets.filter { it.kind == "work" && it.done }
                        val repSummary = PlannerEngine.formatStepRepSummary(doneSets)
                        val w = doneSets.last().weightKg
                        val m = FloorCatalog.getMachineById(st.stationId)
                        val allTop = doneSets.all { (it.actualReps ?: 0) >= it.repMax }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(11.dp))
                                .background(c.surface2)
                                .clickable { inspectingStepIdx = stepIdx }
                                .padding(11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(st.stationName, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = c.text, modifier = Modifier.weight(1f))
                            Text(
                                text = "${ScienceEngine.formatSetLoadDisplay(m, w, state.settings.unit)} · $repSummary${if (allTop) " ↑" else ""}  ✎",
                                style = TabularMonoStyle,
                                fontSize = 12.sp,
                                color = if (allTop) c.success else c.textSecondary,
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onExtend,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, c.borderStrong),
                modifier = Modifier
                    .weight(0.36f)
                    .height(50.dp),
            ) {
                Text("+ Extend", color = c.text, fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = onSaveFinish,
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(0.64f)
                    .height(50.dp),
            ) {
                Text("Save & Finish ✓", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            }
        }
    }

    val inspIdx = inspectingStepIdx
    val inspStep = inspIdx?.let { sess.steps.getOrNull(it) }
    if (inspIdx != null && inspStep != null && editingPair == null) {
        val m = FloorCatalog.getMachineById(inspStep.stationId)
        AlertDialog(
            onDismissRequest = { inspectingStepIdx = null },
            containerColor = c.surface1,
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("TAP A SET TO EDIT", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.accent)
                    Text(inspStep.stationName, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = c.text)
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    inspStep.sets.forEachIndexed { sIdx, set ->
                        if (set.done) {
                            DeckSetRow(
                                set = set,
                                isCurrent = false,
                                machine = m,
                                unit = state.settings.unit,
                                onClick = { editingPair = inspIdx to sIdx },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectingStepIdx = null }) {
                    Text("Done", color = c.accent, fontWeight = FontWeight.Bold)
                }
            },
        )
    }

    val pair = editingPair
    if (pair != null) {
        val (stIdx, sIdx) = pair
        val st = sess.steps.getOrNull(stIdx)
        val set = st?.sets?.getOrNull(sIdx)
        if (st != null && set != null) {
            EditRecordedSetDialog(
                stationName = st.stationName,
                set = set,
                machine = FloorCatalog.getMachineById(st.stationId),
                unit = state.settings.unit,
                hasRemainingWorkSets = false,
                onDismiss = { editingPair = null },
                onSave = { newW, newReps, _ ->
                    editingPair = null
                    onEditSet(stIdx, sIdx, newW, newReps)
                },
                onUnlog = {
                    editingPair = null
                    inspectingStepIdx = null
                    onUnlogSet(stIdx, sIdx)
                },
            )
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    val c = LocalDeckColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(c.surface2)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(label, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        Text(value, style = TabularMonoStyle, fontSize = 16.sp, color = c.text)
    }
}

@Composable
fun DeckChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = LocalDeckColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) c.accentSoft else c.surface2,
        border = BorderStroke(1.dp, if (selected) c.accent else c.borderStrong),
        modifier = Modifier.clickable { onClick() },
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) c.accent else c.textSecondary,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        )
    }
}
