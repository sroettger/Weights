package com.tsuro.weights.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsuro.weights.data.GeminiCoachClient
import com.tsuro.weights.data.GoogleCloudSyncClient
import com.tsuro.weights.domain.FloorCatalog
import com.tsuro.weights.domain.FormCoachEngine
import com.tsuro.weights.domain.GymMachine
import com.tsuro.weights.domain.PlannerEngine
import com.tsuro.weights.domain.ScienceEngine
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.ui.WeightsViewModel
import com.tsuro.weights.ui.components.FormPostureDiagramCanvas
import com.tsuro.weights.ui.components.ManeggFloorMapCanvas
import com.tsuro.weights.ui.theme.LocalDeckColors
import com.tsuro.weights.ui.theme.TabularMonoStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

fun launchBrowserOrCustomTab(context: Context, url: String) {
    runCatching {
        CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
    }.onFailure {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

fun sharePlainText(context: Context, title: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(send, title)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeightsModalRouter(
    modalName: String,
    fromSettings: Boolean,
    state: WeightsState,
    viewModel: WeightsViewModel,
    onRequestBleWatchConnect: () -> Unit,
    onRequestHealthConnect: () -> Unit,
    onOpenHealthConnectSettings: () -> Unit,
) {
    val c = LocalDeckColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val title = when (modalName) {
        "settings" -> "Settings & Cloud Sync"
        "checkin" -> "Pre-Workout Check-in"
        "tweak" -> "Customize Today's Session"
        "options" -> "Busy / Swap / Time Options"
        "extend" -> "Extend Workout"
        "form" -> "Station Setup, Map & Form Fix"
        "goal" -> "Training Program & Profile"
        "plan" -> "Workout Queue & History"
        "floor" -> "Manegg Motion 2D Floor Map"
        "pain" -> "7-Day Joint Pain Protection"
        "wearable" -> "Watch BLE HR & Health Connect"
        "partner" -> "Friends & Partner Co-Location"
        else -> "Weights"
    }

    ModalBottomSheet(
        onDismissRequest = { viewModel.closeModal() },
        sheetState = sheetState,
        containerColor = c.bg,
        contentColor = c.text,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (fromSettings && modalName != "settings") {
                        TextButton(
                            onClick = { viewModel.closeModal() },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        ) {
                            Text("‹ Settings", color = c.accent, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    Text(
                        text = title,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                TextButton(onClick = { viewModel.dismissAllModals() }) {
                    Text("Done", color = c.textSecondary, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            HorizontalDivider(color = c.border)

            when (modalName) {
                "settings" -> SettingsHubSheet(state, viewModel)
                "checkin" -> PreWorkoutCheckinSheet(state, viewModel)
                "tweak" -> TweakTodaySheet(state, viewModel)
                "options" -> StationOptionsSheet(state, viewModel)
                "extend" -> ExtendWorkoutSheet(state, viewModel)
                "form" -> StationFormAndMapSheet(state, viewModel)
                "goal" -> ProgramAndProfileSheet(state, viewModel)
                "plan" -> QueueAndHistorySheet(state, viewModel)
                "floor" -> FullFloorMapSheet(state, viewModel)
                "pain" -> JointPainSheet(state, viewModel)
                "wearable" -> WearableAndHealthSheet(
                    state = state,
                    viewModel = viewModel,
                    onRequestBleWatchConnect = onRequestBleWatchConnect,
                    onRequestHealthConnect = onRequestHealthConnect,
                    onOpenHealthConnectSettings = onOpenHealthConnectSettings,
                )
                "partner" -> PartnerAndFriendsSheet(state, viewModel)
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreWorkoutCheckinSheet(state: WeightsState, viewModel: WeightsViewModel) {
    val c = LocalDeckColors.current
    val sess = state.activeSession ?: return
    val tw = sess.tweaks
    val intent = remember(state.athlete, state.history, sess.id, sess.mesoWeek, sess.isDeload, sess.splitId) {
        PlannerEngine.describeSessionIntent(state, sess)
    }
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
    val partnerPlanDiffers = activePartnerSnap != null &&
        activePartnerSnap.planStationIds.isNotEmpty() && (
        activePartnerSnap.planStationIds != myPlanIds ||
            (activePartnerSnap.planSetCounts.isNotEmpty() && mySetCounts != activePartnerSnap.planSetCounts) ||
            (activePartnerSnap.estimatedMin > 0 && abs(sess.estimatedMin - activePartnerSnap.estimatedMin) >= 10)
        )

    var skipDeload by remember(sess.id) { mutableStateOf(false) }
    var energyMode by remember(sess.id) {
        mutableStateOf(
            when {
                tw.tired -> "tired"
                tw.feelStrong -> "strong"
                else -> "normal"
            },
        )
    }
    val initialDur: Int? = remember(sess.id, tw.durationMin) { tw.durationMin }
    val initialEffectiveDur = initialDur ?: sess.durationTargetMin
    var selectedDurationMin by remember(sess.id, tw.durationMin) { mutableStateOf<Int?>(initialDur) }
    var cardioChoice by remember(sess.id) {
        mutableStateOf(
            when {
                tw.skipCardio -> "skip"
                tw.cardioMode == "zone2" -> "zone2"
                tw.cardioMode == "vo2_4x3" -> "vo2_4x3"
                else -> "auto"
            },
        )
    }
    val selectedJoints = remember(sess.id) { mutableStateListOf<String>().also { it.addAll(tw.avoidJoints) } }
    var partnerSyncMode by remember(sess.id, activePartnerSnap?.planVersion) {
        mutableStateOf(
            when {
                !partnerPlanDiffers -> "none"
                activePartnerSnap?.sharedTimeMin != null -> "partner_sets"
                state.partner.enabled -> "fit_time"
                else -> "none"
            },
        )
    }

    val effectiveTimeChip = selectedDurationMin ?: sess.durationTargetMin
    val hasChanges = skipDeload ||
        effectiveTimeChip != initialEffectiveDur ||
        energyMode != (if (tw.tired) "tired" else if (tw.feelStrong) "strong" else "normal") ||
        cardioChoice != (if (tw.skipCardio) "skip" else tw.cardioMode ?: "auto") ||
        selectedJoints.toSet() != tw.avoidJoints.toSet() ||
        partnerSyncMode != "none"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        // 1. Plain-English Today's Intent Card
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, if (intent.canSkipDeload && !skipDeload) c.warning else c.borderStrong),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (skipDeload) "SKIPPING DELOAD → ${intent.nextNonDeloadLabel.uppercase()}" else intent.headline.uppercase(),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (intent.canSkipDeload && !skipDeload) c.warning else c.accent,
                    )
                    Text(
                        text = "${sess.splitName} · ~${sess.estimatedMin}m · $myTotalSets sets",
                        style = TabularMonoStyle,
                        fontSize = 11.sp,
                        color = c.textSecondary,
                    )
                }
                Text(
                    text = if (skipDeload) {
                        "Moving straight into ${intent.nextNonDeloadLabel} with full working loads and normal set volume."
                    } else {
                        intent.why
                    },
                    fontSize = 12.sp,
                    color = c.text,
                )
                Text(
                    text = if (skipDeload) "Leave 1–2 reps in reserve · hit top reps to step up next time." else intent.effortRule,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.teal,
                )
            }
        }

        // 2. Deload vs Normal Choice (shown on Deload weeks)
        if (intent.canSkipDeload) {
            Text("DELOAD CHECK", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.warning)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                DeckChip(
                    label = "✓ Quick Deload (~${sess.estimatedMin}m)",
                    selected = !skipDeload,
                ) { skipDeload = false }
                DeckChip(
                    label = "⚡ Feel Fresh · Skip to ${intent.nextNonDeloadLabel}",
                    selected = skipDeload,
                ) { skipDeload = true }
            }
        }

        // 3. Energy / Intensity Today
        Text("HOW DO YOU FEEL TODAY?", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            DeckChip("Normal", energyMode == "normal") { energyMode = "normal" }
            DeckChip("😴 Tired (shorter + Z2)", energyMode == "tired") { energyMode = "tired" }
            DeckChip("🔥 Feeling Strong (+1 step)", energyMode == "strong") { energyMode = "strong" }
        }

        // 4. Max Time Available
        Text("TIME AVAILABLE", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (intent.canSkipDeload && !skipDeload) {
                DeckChip("Auto (~${sess.estimatedMin}m)", selectedDurationMin == null) { selectedDurationMin = null }
            }
            listOf(30, 45, 60, 75, 90).forEach { mins ->
                val isSelected = if (intent.canSkipDeload && !skipDeload) {
                    selectedDurationMin == mins
                } else {
                    effectiveTimeChip == mins
                }
                DeckChip("${mins} min", isSelected) { selectedDurationMin = mins }
            }
        }

        // 5. Partner Pacing Alignment (unified right inside Check-in when partner is live & differs)
        if (partnerPlanDiffers && activePartnerSnap != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = c.tealSoft,
                border = BorderStroke(1.dp, c.teal),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        text = "👥 PARTNER PACING · ${activePartnerSnap.friendName.uppercase()}",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = c.teal,
                    )
                    Text(
                        text = "You: $myTotalSets sets (~${sess.estimatedMin}m) · ${activePartnerSnap.friendName}: ${if (partnerTotalSets > 0) "$partnerTotalSets sets" else "${activePartnerSnap.planStationIds.size} stations"}${if (activePartnerSnap.estimatedMin > 0) " (~${activePartnerSnap.estimatedMin}m)" else ""}",
                        style = TabularMonoStyle,
                        fontSize = 11.sp,
                        color = c.text,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val fitMin = selectedDurationMin ?: activePartnerSnap.sharedTimeMin ?: sess.durationTargetMin
                        DeckChip("Fit ${fitMin}m (equal sets)", partnerSyncMode == "fit_time") {
                            if (selectedDurationMin == null) selectedDurationMin = fitMin
                            partnerSyncMode = "fit_time"
                        }
                        if (partnerTotalSets > 0) {
                            DeckChip("Match ${activePartnerSnap.friendName} ($partnerTotalSets)", partnerSyncMode == "partner_sets") {
                                partnerSyncMode = "partner_sets"
                            }
                        }
                        DeckChip("3 sets each", partnerSyncMode == "fixed_3") { partnerSyncMode = "fixed_3" }
                        DeckChip("Keep mine", partnerSyncMode == "none") { partnerSyncMode = "none" }
                    }
                }
            }
        }

        // 6. Cardio & Soreness Quick Chips
        Text("CARDIO FINISHER", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            DeckChip("Auto", cardioChoice == "auto") { cardioChoice = "auto" }
            DeckChip("Zone 2", cardioChoice == "zone2") { cardioChoice = "zone2" }
            DeckChip("VO₂ 4×3", cardioChoice == "vo2_4x3") { cardioChoice = "vo2_4x3" }
            DeckChip("Skip Cardio", cardioChoice == "skip") { cardioChoice = "skip" }
        }

        Text("ANYTHING SORE TODAY?", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("fingers" to "Grip / Fingers", "shoulder" to "Shoulder", "lower_back" to "Lower Back", "knee" to "Knee").forEach { (id, label) ->
                val active = id in selectedJoints
                DeckChip(label, active) {
                    if (active) selectedJoints.remove(id) else selectedJoints.add(id)
                }
            }
        }

        // 7. Bottom CTA Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = {
                    if (hasChanges) {
                        viewModel.applyPreWorkoutCheckin(
                            skipDeload = skipDeload,
                            durationMin = selectedDurationMin,
                            energyMode = energyMode,
                            cardioChoice = cardioChoice,
                            avoidJoints = selectedJoints.toList(),
                            partnerSnap = activePartnerSnap,
                            partnerSyncMode = partnerSyncMode,
                            startImmediately = false,
                        )
                    } else {
                        viewModel.openModal("tweak")
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(0.42f)
                    .height(48.dp),
            ) {
                Text(
                    text = if (hasChanges) "Apply & Review" else "More / AI",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = c.text,
                )
            }
            Button(
                onClick = {
                    viewModel.applyPreWorkoutCheckin(
                        skipDeload = skipDeload,
                        durationMin = selectedDurationMin,
                        energyMode = energyMode,
                        cardioChoice = cardioChoice,
                        avoidJoints = selectedJoints.toList(),
                        partnerSnap = activePartnerSnap,
                        partnerSyncMode = partnerSyncMode,
                        startImmediately = true,
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(0.58f)
                    .height(48.dp),
            ) {
                Text(
                    text = if (hasChanges) "Apply & Let's Go →" else "Let's Go →",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                )
            }
        }
    }
}

@Composable
private fun SettingsHubSheet(state: WeightsState, viewModel: WeightsViewModel) {
    val c = LocalDeckColors.current
    val context = LocalContext.current
    val syncBusy by viewModel.syncBusy.collectAsState()
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Google Account & Drive appDataFolder Cloud Sync Card
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, c.borderStrong),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("GOOGLE DRIVE CLOUD SYNC & LIVE MIRROR", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                val signedIn = !state.cloudSync.auth?.accessToken.isNullOrBlank()
                val hasMirrorScope = GoogleCloudSyncClient.hasDriveFileScope(state.cloudSync.auth)
                if (signedIn) {
                    Text(
                        text = "✓ ${state.cloudSync.email.ifBlank { "Google Account Connected" }}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = c.success,
                    )
                    if (hasMirrorScope) {
                        val mirrorStatus = when {
                            state.cloudSync.mirrorLastError.isNotBlank() ->
                                "⚠ Mirror error: ${state.cloudSync.mirrorLastError}"
                            state.cloudSync.mirrorLastSyncedAt > 0L ->
                                "✓ Live mirror: Drive / ${GoogleCloudSyncClient.DRIVE_MIRROR_FOLDER_NAME} / ${GoogleCloudSyncClient.DRIVE_MIRROR_FILENAME}"
                            else ->
                                "Live mirror enabled — tap Sync Now to create Drive / ${GoogleCloudSyncClient.DRIVE_MIRROR_FOLDER_NAME} / ${GoogleCloudSyncClient.DRIVE_MIRROR_FILENAME}"
                        }
                        Text(
                            text = mirrorStatus,
                            fontSize = 11.sp,
                            color = if (state.cloudSync.mirrorLastError.isNotBlank()) c.warning else c.teal,
                        )
                    } else {
                        Text(
                            text = "Grant Drive file access once to auto-mirror today's plan & history to Drive / ${GoogleCloudSyncClient.DRIVE_MIRROR_FOLDER_NAME} / ${GoogleCloudSyncClient.DRIVE_MIRROR_FILENAME}.",
                            fontSize = 11.sp,
                            color = c.textSecondary,
                        )
                        OutlinedButton(
                            onClick = {
                                val url = viewModel.buildCloudOAuthUrl(
                                    loginHint = state.cloudSync.email,
                                    forceConsent = true,
                                )
                                launchBrowserOrCustomTab(context, url)
                            },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("Enable Drive Live Mirror", fontWeight = FontWeight.Bold, color = c.teal)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.syncCloudNow(silent = false) },
                            enabled = !syncBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(if (syncBusy) "Syncing…" else "Sync Now", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = { viewModel.signOutGoogleCloud() }, shape = RoundedCornerShape(10.dp)) {
                            Text("Sign Out", color = c.textSecondary)
                        }
                    }
                } else {
                    Text(
                        text = "Sync workouts, calibrated loads, and an auto-updated Drive / ${GoogleCloudSyncClient.DRIVE_MIRROR_FOLDER_NAME} / ${GoogleCloudSyncClient.DRIVE_MIRROR_FILENAME} live mirror.",
                        fontSize = 12.sp,
                        color = c.textSecondary,
                    )
                    Button(
                        onClick = {
                            val url = viewModel.buildCloudOAuthUrl()
                            launchBrowserOrCustomTab(context, url)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("☁️ Sign in with Google", fontWeight = FontWeight.ExtraBold)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { sharePlainText(context, "Weights Backup JSON", viewModel.exportBackupJson()) },
                        shape = RoundedCornerShape(9.dp),
                    ) {
                        Text("Export JSON", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { showImportDialog = true },
                        shape = RoundedCornerShape(9.dp),
                    ) {
                        Text("Import JSON", fontSize = 12.sp)
                    }
                }
            }
        }

        // Menu Navigation Rows
        val gymHistoryCount = state.history.count { !it.isFingerSession && it.id != "hist_seed_1" }
        SettingsNavGroup(
            items = listOf(
                "📈 Progress, VO₂max & AI Plan Review" to { viewModel.openModal("progress", fromSettings = true) },
                "🎯 Training Program & Profile" to { viewModel.openModal("goal", fromSettings = true) },
                "⌚ Watch BLE HR & Health Connect" to { viewModel.openModal("wearable", fromSettings = true) },
                "👥 Friends & Partner Co-Location" to { viewModel.openModal("partner", fromSettings = true) },
                "🩹 7-Day Joint Pain Protection" to { viewModel.openModal("pain", fromSettings = true) },
                "🧗 Beastmaker 2000 · Morning Fingers" to { viewModel.openModal("hangboard", fromSettings = true) },
                "📋 Gym Queue & History ($gymHistoryCount)" to { viewModel.openModal("plan", fromSettings = true) },
                "🗺️ Manegg Motion 2D Floor Editor" to { viewModel.openModal("floor", fromSettings = true) },
            ),
        )

        // Quick Preferences
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, c.borderStrong),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("PREFERENCES", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                PrefToggleRow("Dark Theme", state.settings.theme == "dark") { viewModel.toggleTheme() }
                PrefToggleRow("Display Units in Pounds (lb)", state.settings.unit == "lb") { viewModel.toggleUnits() }
                PrefToggleRow("Audio Chimes & Countdown Ticks", state.settings.sound) { viewModel.toggleSound() }
                PrefToggleRow("Keep Gym Screen Awake", state.settings.wakeLock) { viewModel.toggleWakeLock() }
                PrefToggleRow("Smart HR Rest Brake (+15s > 60% HRR)", state.settings.hrAutoExtendRest) { viewModel.toggleHrAutoExtendRest() }
            }
        }

        AiCoachSettingsCard(viewModel)

        // Privacy Policy & Mandatory In-App Account/Data Deletion
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, c.borderStrong),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("PRIVACY & DATA CONTROL", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                TextButton(
                    onClick = { launchBrowserOrCustomTab(context, "https://sroettger.github.io/Weights/privacy/") },
                ) {
                    Text("Privacy Policy & Data Safety →", color = c.teal, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = c.dangerSoft, contentColor = c.danger),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Delete Account & All Local Data", fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Account & Local Data?") },
            text = { Text("This clears your Google OAuth tokens, workout history, calibrated lift 1RMs, and local SQLite state on this device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        viewModel.deleteAllAccountAndLocalData()
                    },
                ) {
                    Text("Delete Everything", color = c.danger, fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Weights JSON Backup") },
            text = {
                OutlinedTextField(
                    value = importText,
                    onValueChange = { importText = it },
                    placeholder = { Text("Paste exported JSON payload…") },
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (viewModel.importBackupJson(importText)) {
                            showImportDialog = false
                        }
                    },
                ) { Text("Import", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun SettingsNavGroup(items: List<Pair<String, () -> Unit>>) {
    val c = LocalDeckColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = c.surface1,
        border = BorderStroke(1.dp, c.borderStrong),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            items.forEachIndexed { idx, (label, action) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { action() }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                    Text("›", fontSize = 18.sp, color = c.textMuted)
                }
                if (idx < items.lastIndex) {
                    HorizontalDivider(color = c.border)
                }
            }
        }
    }
}

@Composable
private fun PrefToggleRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    val c = LocalDeckColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 13.sp, color = c.text, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = { onToggle() })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TweakTodaySheet(state: WeightsState, viewModel: WeightsViewModel) {
    val c = LocalDeckColors.current
    val sess = state.activeSession ?: return
    val tw = sess.tweaks
    val coachBusy by viewModel.coachBusy.collectAsState()
    val aiKeySet by viewModel.aiKeySet.collectAsState()
    var noteInput by remember { mutableStateOf("") }

    val liftSteps = sess.steps.filter { it.type == "lift" }
    val workSetCount = liftSteps.sumOf { st -> PlannerEngine.countWorkRounds(st) }
    val chosenMin = tw.durationMin ?: state.athlete.targetMinutes
    val cardioChoice = when {
        tw.skipCardio -> "skip"
        else -> tw.cardioMode ?: "auto"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---- Live summary ----
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, c.borderStrong),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "~${sess.estimatedMin} min · ${liftSteps.size} stations · $workSetCount work sets",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp,
                    color = c.text,
                    style = TabularMonoStyle,
                )
                Text("${sess.splitCode} · ${sess.splitName}", fontSize = 12.sp, color = c.textSecondary)
                val tweakLines = sess.adaptations
                if (tweakLines.isNotEmpty()) {
                    Text(tweakLines.joinToString(" · "), fontSize = 11.sp, color = c.accent)
                }
            }
        }

        // ---- Coach ----
        Text("TELL THE COACH", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = noteInput,
                onValueChange = { noteInput = it },
                placeholder = { Text("e.g. only 35 min, knee tight, add glutes", fontSize = 13.sp) },
                maxLines = 3,
                enabled = !coachBusy,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    viewModel.askCoach(noteInput)
                    noteInput = ""
                },
                enabled = !coachBusy && noteInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
            ) {
                if (coachBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accentFg)
                } else {
                    Text("Ask", fontWeight = FontWeight.Bold)
                }
            }
        }
        Text(
            if (aiKeySet) "✨ Gemini coach · understands free text" else "Offline parser · add a Gemini API key in Settings for free-form AI",
            fontSize = 11.sp,
            color = c.textMuted,
        )
        if (tw.coachReply.isNotBlank()) {
            Surface(shape = RoundedCornerShape(12.dp), color = c.accentSoft, modifier = Modifier.fillMaxWidth()) {
                Text(tw.coachReply, fontSize = 13.sp, color = c.text, modifier = Modifier.padding(10.dp))
            }
        }

        // ---- Energy & joints ----
        Text("HOW DO YOU FEEL?", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            DeckChip(label = if (tw.tired) "✓ Tired · shorter + Zone 2" else "😴 Tired", selected = tw.tired) { viewModel.toggleTired() }
            DeckChip(label = if (tw.feelStrong) "✓ Strong · +1 load step" else "💪 Feel strong", selected = tw.feelStrong) { viewModel.toggleFeelStrong() }
            listOf("fingers" to "✋ Grip / wrists", "knee" to "🦵 Knee", "shoulder" to "Shoulder", "lower_back" to "Lower back").forEach { (id, label) ->
                val on = id in tw.avoidJoints
                DeckChip(label = if (on) "✓ $label" else label, selected = on) { viewModel.toggleTweakJoint(id) }
            }
        }
        Text(
            "Joint chips swap stressful stations for today only. Tired keeps loads, but shortens the session ~25% and turns VO₂max into Zone 2.",
            fontSize = 11.sp,
            color = c.textMuted,
        )

        // ---- Duration ----
        Text("TIME AVAILABLE", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf(20, 30, 45, 60, 75, 90).forEach { mins ->
                DeckChip(label = "$mins min", selected = chosenMin == mins) { viewModel.setTweakDuration(mins) }
            }
        }
        if (tw.tired) {
            Text("Tired: $chosenMin → ${sess.durationTargetMin} min target", fontSize = 11.sp, color = c.textMuted)
        }

        // ---- Cardio ----
        Text("CARDIO FINISHER", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("auto" to "Auto", "zone2" to "Zone 2", "vo2_4x3" to "VO₂max", "skip" to "Skip").forEach { (id, label) ->
                DeckChip(label = label, selected = cardioChoice == id) { viewModel.setCardioChoice(id) }
            }
        }
        if (tw.tired && cardioChoice == "vo2_4x3") {
            Text("Tired overrides VO₂max → Zone 2 today", fontSize = 11.sp, color = c.textMuted)
        }

        // ---- Focus ----
        Text("FOCUS AREAS (TAP TO ADD / REMOVE)", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf(
                "m_hip_thrust" to "Glutes",
                "m_ab_crunch" to "Core",
                "m_leg_ext" to "Quads",
                "m_low_row" to "Back",
                "m_chest_press" to "Chest",
                "m_shoulder_press" to "Shoulders",
            ).forEach { (id, label) ->
                val step = sess.steps.firstOrNull { it.stationId == id }
                val present = step != null || id in tw.addedStationIds
                DeckChip(label = if (present) "✓ $label" else "+ $label", selected = present) {
                    viewModel.toggleTweakFocusStation(id)
                }
            }
        }

        // ---- Split ----
        Text("SPLIT", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            DeckChip(label = "Auto (scheduled)", selected = tw.splitId == null) { viewModel.setTweakSplit(null) }
            PlannerEngine.SPLIT_TEMPLATES.values.forEach { tpl ->
                DeckChip(
                    label = "${tpl.code} · ${tpl.name.substringBefore(" ·")}",
                    selected = tw.splitId == tpl.id,
                    onClick = { viewModel.setTweakSplit(tpl.id) },
                )
            }
        }

        // ---- Stations ----
        Text("TODAY'S STATIONS", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        sess.steps.forEachIndexed { idx, st ->
            val machine = FloorCatalog.getMachineById(st.stationId)
            val work = st.sets.filter { it.kind == "work" }
            val workRounds = PlannerEngine.countWorkRounds(st)
            val isUni = PlannerEngine.isUnilateralStep(st)
            val first = work.firstOrNull()
            val prescription = when (st.type) {
                "warmup", "cardio" -> "${(st.durationSec / 60).coerceAtLeast(1)} min · ${st.targetHrZone}"
                else -> if (machine?.loadType == "bodyweight") {
                    "$workRounds × ${first?.targetReps ?: 12}${if (isUni) " L/R" else ""} BW"
                } else {
                    val reps = if (first != null && first.repMin != first.repMax) "${first.repMin}–${first.repMax}" else "${first?.targetReps ?: 8}"
                    val sideTag = if (isUni) " L/R" else ""
                    "$workRounds × $reps$sideTag @ ${ScienceEngine.formatSetLoadDisplay(machine, first?.weightKg ?: 0.0, state.settings.unit)}"
                }
            }
            val canMoveUp = !st.done && idx > 0 && !sess.steps[idx - 1].done
            val canMoveDown = !st.done && idx < sess.steps.lastIndex && !sess.steps[idx + 1].done
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (st.done) c.successSoft else c.surface2)
                    .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${idx + 1}. ${st.stationName}${if (st.stationId in tw.addedStationIds && st.type == "lift") " · added" else ""}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.text,
                    )
                    Text(prescription, fontSize = 12.sp, color = c.textSecondary, style = TabularMonoStyle)
                }
                if (!st.done) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (st.type == "lift") {
                            val canAdd = workRounds < 8
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = c.surface1,
                                border = BorderStroke(1.dp, if (canAdd) c.accent.copy(alpha = 0.6f) else c.border),
                                modifier = Modifier.clickable(enabled = canAdd) { viewModel.addSetToStep(idx) },
                            ) {
                                Text(
                                    "+1",
                                    color = if (canAdd) c.accent else c.textMuted.copy(alpha = 0.35f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = c.surface1,
                            border = BorderStroke(1.dp, c.border),
                            modifier = Modifier.clickable(enabled = canMoveUp) { viewModel.moveStep(idx, idx - 1) },
                        ) {
                            Text(
                                "↑",
                                color = if (canMoveUp) c.text else c.textMuted.copy(alpha = 0.35f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = c.surface1,
                            border = BorderStroke(1.dp, c.border),
                            modifier = Modifier.clickable(enabled = canMoveDown) { viewModel.moveStep(idx, idx + 1) },
                        ) {
                            Text(
                                "↓",
                                color = if (canMoveDown) c.text else c.textMuted.copy(alpha = 0.35f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(7.dp),
                            color = c.surface1,
                            border = BorderStroke(1.dp, c.borderStrong),
                            modifier = Modifier.clickable { viewModel.openModal("options", stepIndex = idx) },
                        ) {
                            Text(
                                "⇄",
                                color = c.warning,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        if (st.type != "warmup") {
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = c.surface1,
                                border = BorderStroke(1.dp, c.border),
                                modifier = Modifier.clickable { viewModel.removeStepAt(idx) },
                            ) {
                                Text(
                                    "✕",
                                    color = c.danger,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        val removedIds = tw.removedStationIds
        if (removedIds.isNotEmpty() || tw.skipCardio) {
            Text("REMOVED · TAP TO RESTORE", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                removedIds.forEach { id ->
                    val name = FloorCatalog.getMachineById(id)?.shortName ?: id
                    DeckChip(label = "↺ $name", selected = false) { viewModel.restoreTweakStation(id) }
                }
                if (tw.skipCardio) {
                    DeckChip(label = "↺ Cardio", selected = false) { viewModel.setCardioChoice("auto") }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { viewModel.openModal("extend") },
                shape = RoundedCornerShape(11.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("+ Bonus station…", color = c.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            OutlinedButton(
                onClick = { viewModel.resetTweaks() },
                enabled = !tw.isDefault,
                shape = RoundedCornerShape(11.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text("Reset tweaks", color = if (tw.isDefault) c.textMuted else c.danger, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiCoachSettingsCard(viewModel: WeightsViewModel) {
    val c = LocalDeckColors.current
    val context = LocalContext.current
    val aiKeySet by viewModel.aiKeySet.collectAsState()
    val aiModel by viewModel.aiModel.collectAsState()
    val availableModels by viewModel.aiAvailableModels.collectAsState()
    val modelsLoading by viewModel.aiModelsLoading.collectAsState()
    val modelsError by viewModel.aiModelsError.collectAsState()

    var keyInput by remember { mutableStateOf("") }
    var modelInput by remember(aiModel) { mutableStateOf(aiModel) }
    var modelSearch by remember { mutableStateOf("") }
    var showAllModels by remember { mutableStateOf(false) }

    LaunchedEffect(aiKeySet) {
        if (aiKeySet && availableModels.isEmpty() && !modelsLoading && modelsError == null) {
            viewModel.fetchAvailableAiModels()
        }
    }

    val canFetchModels = !modelsLoading && (aiKeySet || keyInput.isNotBlank())
    val normalizedQuery = modelSearch.trim().lowercase()
    val filteredModels = remember(availableModels, normalizedQuery) {
        if (normalizedQuery.isEmpty()) availableModels
        else availableModels.filter { opt ->
            opt.id.lowercase().contains(normalizedQuery) ||
                opt.displayName.lowercase().contains(normalizedQuery) ||
                opt.description.lowercase().contains(normalizedQuery)
        }
    }
    val visibleModels = remember(filteredModels, showAllModels, normalizedQuery, aiModel) {
        if (showAllModels || normalizedQuery.isNotEmpty() || filteredModels.size <= 8) {
            filteredModels
        } else {
            val head = filteredModels.take(8)
            val selected = filteredModels.firstOrNull { it.id == aiModel }
            if (selected != null && head.none { it.id == selected.id }) head + selected else head
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = c.surface1,
        border = BorderStroke(1.dp, c.borderStrong),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("AI COACH · GEMINI", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
            Text(
                if (aiKeySet) "✓ API key saved on this device · Active model: $aiModel"
                else "Paste your own Gemini API key to load your available models and let the coach understand free text. Without a key an offline parser is used.",
                fontSize = 12.sp,
                color = if (aiKeySet) c.success else c.textSecondary,
            )
            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                label = { Text(if (aiKeySet) "Replace API key" else "Gemini API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        viewModel.saveAiSettings(keyInput.takeIf { it.isNotBlank() }, modelInput)
                        keyInput = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { viewModel.fetchAvailableAiModels(keyInput.takeIf { it.isNotBlank() }) },
                    enabled = canFetchModels,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    if (modelsLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = c.accent,
                        )
                        Spacer(Modifier.size(6.dp))
                        Text("Loading…", color = c.textSecondary)
                    } else {
                        Text(
                            if (availableModels.isEmpty()) "Load models" else "↻ Refresh models",
                            color = if (canFetchModels) c.teal else c.textMuted,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                if (aiKeySet) {
                    OutlinedButton(
                        onClick = {
                            viewModel.clearAiKey()
                            modelSearch = ""
                            showAllModels = false
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Remove key", color = c.textSecondary)
                    }
                }
            }

            if (modelsError != null) {
                Text(modelsError!!, fontSize = 12.sp, color = c.danger)
            }

            if (availableModels.isNotEmpty()) {
                HorizontalDivider(color = c.border)
                Text(
                    "MODELS AVAILABLE FOR YOUR KEY (${availableModels.size})",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = c.textMuted,
                )
                if (availableModels.none { it.id == aiModel }) {
                    Text(
                        "Current model \"$aiModel\" wasn't listed for this key — tap a model below to switch.",
                        fontSize = 11.sp,
                        color = c.warning,
                    )
                }
                if (availableModels.size > 6) {
                    OutlinedTextField(
                        value = modelSearch,
                        onValueChange = { modelSearch = it },
                        label = { Text("Filter models (e.g. flash, pro, 2.5, 3.8)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (visibleModels.isEmpty()) {
                    Text(
                        "No models match \"$modelSearch\".",
                        fontSize = 12.sp,
                        color = c.textMuted,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        visibleModels.forEach { opt ->
                            val isSelected = opt.id == aiModel
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) c.accentSoft else c.surface2,
                                border = BorderStroke(
                                    if (isSelected) 1.5.dp else 1.dp,
                                    if (isSelected) c.accent else c.border,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        modelInput = opt.id
                                        if (keyInput.isNotBlank()) {
                                            viewModel.saveAiSettings(keyInput, opt.id)
                                            keyInput = ""
                                        } else {
                                            viewModel.selectAiModel(opt.id)
                                        }
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            opt.displayName,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) c.accent else c.text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            opt.id,
                                            style = TabularMonoStyle,
                                            fontSize = 11.sp,
                                            color = c.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (opt.description.isNotBlank() && opt.description != opt.displayName) {
                                            Text(
                                                opt.description,
                                                fontSize = 11.sp,
                                                color = c.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Text(
                                        if (isSelected) "✓ Active" else "Select",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) c.accent else c.textMuted,
                                    )
                                }
                            }
                        }
                    }
                    if (normalizedQuery.isEmpty() && filteredModels.size > 8) {
                        TextButton(
                            onClick = { showAllModels = !showAllModels },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                        ) {
                            Text(
                                if (showAllModels) "Show fewer models" else "Show all ${filteredModels.size} models",
                                color = c.teal,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    GeminiCoachClient.SUGGESTED_MODELS.forEach { m ->
                        DeckChip(label = m, selected = modelInput == m) {
                            modelInput = m
                            if (aiKeySet && keyInput.isBlank()) {
                                viewModel.selectAiModel(m)
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = modelInput,
                onValueChange = { modelInput = it },
                label = { Text("Custom model ID") },
                singleLine = true,
                trailingIcon = {
                    val trimmed = modelInput.trim().removePrefix("models/")
                    if (trimmed.isNotBlank() && trimmed != aiModel) {
                        TextButton(
                            onClick = {
                                if (keyInput.isNotBlank()) {
                                    viewModel.saveAiSettings(keyInput, trimmed)
                                    keyInput = ""
                                } else {
                                    viewModel.selectAiModel(trimmed)
                                }
                            },
                        ) {
                            Text("Apply", color = c.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = { launchBrowserOrCustomTab(context, "https://aistudio.google.com/apikey") }) {
                Text("Get a free key in Google AI Studio →", color = c.teal, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Text(
                "The key stays in private storage on this phone. It isn't included in Drive sync, partner sync or Android backups.",
                fontSize = 11.sp,
                color = c.textMuted,
            )
        }
    }
}

private val STATION_CATEGORIES = listOf(
    "All",
    "Push",
    "Pull",
    "Legs & Glutes",
    "Arms",
    "Core",
    "Free Weights",
    "Cables",
    "Cardio",
)

private fun machineMatchesCategory(m: GymMachine, category: String): Boolean = when (category) {
    "All" -> true
    "Cardio" -> m.loadType == "cardio"
    "Push" -> m.loadType != "cardio" && (
        m.movement in setOf("horiz_push", "vert_push", "lateral_raise") ||
            m.muscles.keys.any { it in setOf("chest", "shoulders") }
        )
    "Pull" -> m.loadType != "cardio" && (
        m.movement in setOf("horiz_pull", "vert_pull", "scapular") ||
            m.muscles.keys.any { it in setOf("lats", "upper_back", "rear_delt") }
        )
    "Legs & Glutes" -> m.loadType != "cardio" && (
        m.movement in setOf("squat", "hinge", "knee_ext", "knee_flex", "calf", "hip_add", "hip_abd") ||
            m.muscles.keys.any { it in setOf("quads", "hamstrings", "glutes", "calves", "adductors") }
        )
    "Arms" -> m.loadType != "cardio" && (
        m.movement in setOf("elbow_flex", "elbow_ext") ||
            m.muscles.keys.any { it in setOf("biceps", "triceps", "forearms") }
        )
    "Core" -> m.loadType != "cardio" && (
        m.movement == "core" || m.muscles.containsKey("core") || m.muscles.containsKey("lower_back")
        )
    "Free Weights" -> m.loadType in setOf("plate_per_side", "plate_held", "dumbbell", "bodyweight")
    "Cables" -> m.zoneCode == "M2" || m.matrixCode in setOf("MG-5STACK", "MG-924", "VS-VFT")
    else -> true
}

private fun machineMatchesQuery(m: GymMachine, query: String): Boolean {
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return true
    val haystack = "${m.name} ${m.shortName} ${m.matrixCode} ${m.gymLabel} ${m.muscleTag} zone ${m.zoneCode} ${m.loadType}".lowercase()
    return tokens.all { haystack.contains(it) }
}

private fun machineLoadBadge(m: GymMachine): String = when (m.loadType) {
    "cardio" -> "Cardio"
    "dumbbell" -> "DB"
    "plate_per_side" -> "Plates"
    "plate_held" -> "BW+Plate"
    "bodyweight" -> "BW"
    else -> "Stack"
}

@Composable
private fun PartnerScopeToggleBar(
    partnerName: String,
    applyToPartner: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    val c = LocalDeckColors.current
    val labelName = partnerName.ifBlank { "Partner" }
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = if (applyToPartner) c.tealSoft else c.surface2,
        border = BorderStroke(1.dp, if (applyToPartner) c.teal else c.borderStrong),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (applyToPartner) c.teal else c.surface1,
                    border = BorderStroke(1.dp, if (applyToPartner) c.teal else c.borderStrong),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelect(true) },
                ) {
                    Text(
                        text = "👥 Both (You + $labelName)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (applyToPartner) c.bg else c.textSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (!applyToPartner) c.accent else c.surface1,
                    border = BorderStroke(1.dp, if (!applyToPartner) c.accent else c.borderStrong),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelect(false) },
                ) {
                    Text(
                        text = "👤 Only for me",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (!applyToPartner) c.bg else c.textSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
            Text(
                text = if (applyToPartner) {
                    "Updates $labelName's phone automatically with their own weights."
                } else {
                    "Only changes your own workout (won't sync or prompt $labelName)."
                },
                fontSize = 11.sp,
                color = if (applyToPartner) c.teal else c.textSecondary,
            )
        }
    }
}

@Composable
private fun StationOptionsSheet(state: WeightsState, viewModel: WeightsViewModel) {
    val c = LocalDeckColors.current
    val sess = state.activeSession ?: return
    val idx = viewModel.inspectedStepIndex.collectAsState().value ?: sess.currentStepIndex
    val step = sess.steps.getOrNull(idx) ?: return
    val currentMachine = FloorCatalog.getMachineById(step.stationId)
    val isCardioStep = step.type == "cardio" || step.type == "warmup" || currentMachine?.loadType == "cardio"
    val proposals = remember(
        sess.id,
        step.stationId,
        sess.tweaks,
        sess.busyIds,
        state.athlete.jointFlags,
        state.athlete.favoriteStationIds,
        idx,
    ) { PlannerEngine.buildStationSwapProposals(state, idx) }
    val proposalById = remember(proposals) { proposals.associateBy { it.machine.id } }
    val recommendedIds = remember(proposals) { proposals.map { it.machine.id }.toSet() }
    val inPlanIds = remember(sess.steps) { sess.steps.map { it.stationId }.toSet() }
    val canMoveUp = !step.done && idx > 0 && !sess.steps[idx - 1].done
    val canMoveDown = !step.done && idx < sess.steps.lastIndex && !sess.steps[idx + 1].done
    var swapViewMode by remember(step.id) { mutableStateOf("list") } // "list" | "map"
    var mapPickedId by remember(step.id) { mutableStateOf(proposals.firstOrNull()?.machine?.id) }
    var swapQuery by remember(step.id) { mutableStateOf("") }
    var swapCategory by remember(step.id) { mutableStateOf(if (isCardioStep) "Cardio" else "All") }
    var applyToPartner by remember(step.id, state.partner.enabled) { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "STEP ${idx + 1}/${sess.steps.size} · ${step.stationName.uppercase()}",
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                color = c.warning,
                modifier = Modifier.weight(1f),
            )
            if (!isCardioStep && currentMachine != null) {
                val isFav = currentMachine.id in state.athlete.favoriteStationIds
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isFav) c.warningSoft else c.surface2,
                    border = BorderStroke(1.dp, if (isFav) c.warning else c.borderStrong),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { viewModel.toggleFavoriteMachine(currentMachine.id) },
                ) {
                    Text(
                        text = if (isFav) "★ Favorited" else "☆ Favorite",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isFav) c.warning else c.textSecondary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
        }

        if (state.partner.enabled) {
            PartnerScopeToggleBar(
                partnerName = state.partner.name,
                applyToPartner = applyToPartner,
                onSelect = { applyToPartner = it },
            )
        }

        // Reorder & Busy Deferral Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { viewModel.moveStep(idx, idx - 1, syncToPartner = applyToPartner) },
                enabled = canMoveUp,
                shape = RoundedCornerShape(11.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    "↑ Move Earlier",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (canMoveUp) c.text else c.textMuted,
                )
            }
            OutlinedButton(
                onClick = { viewModel.moveStep(idx, idx + 1, syncToPartner = applyToPartner) },
                enabled = canMoveDown,
                shape = RoundedCornerShape(11.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    "↓ Move Later",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (canMoveDown) c.text else c.textMuted,
                )
            }
        }

        if (sess.phase != "briefing" && idx == sess.currentStepIndex) {
            Button(
                onClick = { viewModel.rerouteBusyCurrentStation(syncToPartner = applyToPartner) },
                colors = ButtonDefaults.buttonColors(containerColor = c.warning, contentColor = c.bg),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (state.partner.enabled && applyToPartner) {
                        "Machine Busy? Route Both to Next →"
                    } else {
                        "Machine Busy? Save for Later & Route Next →"
                    },
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }

        // Swap Picker Mode Toggle: List vs Interactive Gym Floor Map
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("list" to "📋 Swap List", "map" to "🗺️ Pick on Map").forEach { (mode, label) ->
                val selected = swapViewMode == mode
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = if (selected) c.accentSoft else c.surface2,
                    border = BorderStroke(1.dp, if (selected) c.accent else c.borderStrong),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .clickable { swapViewMode = mode },
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (selected) c.accent else c.textSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp),
                    )
                }
            }
        }

        if (swapViewMode == "map") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                STATION_CATEGORIES.forEach { cat ->
                    DeckChip(
                        label = cat,
                        selected = swapCategory == cat,
                        onClick = { swapCategory = cat },
                    )
                }
            }

            val dimmedIds = remember(step.stationId, swapCategory) {
                if (swapCategory == "All") {
                    emptySet()
                } else {
                    FloorCatalog.GYM_MACHINES
                        .filter { it.id != step.stationId && !machineMatchesCategory(it, swapCategory) }
                        .map { it.id }
                        .toSet()
                }
            }

            ManeggFloorMapCanvas(
                activeStationId = step.stationId,
                busyStationIds = sess.busyIds.toSet(),
                selectedStationId = mapPickedId ?: step.stationId,
                recommendedStationIds = recommendedIds,
                inPlanStationIds = inPlanIds - step.stationId,
                dimmedStationIds = dimmedIds,
                previewWalkToStationId = mapPickedId?.takeIf { it != step.stationId },
                floorOverrides = state.floorOverrides,
                onSelectStation = { tappedId -> mapPickedId = tappedId },
            )

            // Compact map legend
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("● Current", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = c.accent)
                Text("● Recommended", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = c.success)
                Text("● Selected", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = c.warning)
                Text("○ In plan", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = c.teal)
            }

            val pickedMachine = mapPickedId?.takeIf { it != step.stationId }?.let { FloorCatalog.getMachineById(it) }
            if (pickedMachine == null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = c.surface1,
                    border = BorderStroke(1.dp, c.borderStrong),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (mapPickedId == step.stationId) {
                                "That's your current station (${step.stationName}). Tap any other machine pin on the map to swap."
                            } else {
                                "Tap any machine pin on the Manegg Motion map to preview distance and swap."
                            },
                            fontSize = 12.sp,
                            color = c.textSecondary,
                        )
                        if (proposals.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                proposals.take(4).forEach { prop ->
                                    DeckChip(
                                        label = "★ ${prop.machine.shortName} (${prop.walkMeters}m)",
                                        selected = false,
                                        onClick = { mapPickedId = prop.machine.id },
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val walk = FloorCatalog.walkingDistanceMeters(step.stationId, pickedMachine.id, state.floorOverrides)
                val alreadyInPlan = pickedMachine.id in inPlanIds
                val propMatch = proposalById[pickedMachine.id]
                val pickedPos = FloorCatalog.getEffectivePos(pickedMachine.id, state.floorOverrides)
                val nearbyAtSpot = remember(pickedMachine.id, swapCategory, state.floorOverrides, step.stationId) {
                    FloorCatalog.GYM_MACHINES
                        .filter { m ->
                            m.id != step.stationId &&
                                (swapCategory == "All" || machineMatchesCategory(m, swapCategory))
                        }
                        .map { m ->
                            val p = FloorCatalog.getEffectivePos(m.id, state.floorOverrides)
                            m to kotlin.math.hypot(p.x - pickedPos.x, p.y - pickedPos.y)
                        }
                        .filter { (_, dist) -> dist <= 1.8 }
                        .sortedBy { it.second }
                        .map { it.first }
                }

                Surface(
                    shape = RoundedCornerShape(13.dp),
                    color = c.surface1,
                    border = BorderStroke(1.5.dp, c.warning.copy(alpha = 0.75f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(pickedMachine.name, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = c.text)
                                    if (alreadyInPlan) {
                                        Surface(shape = RoundedCornerShape(5.dp), color = c.tealSoft) {
                                            Text(
                                                text = "In plan",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = c.teal,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "Walk ${walk}m · Zone ${pickedMachine.zoneCode} · ${pickedMachine.matrixCode} · ${pickedMachine.muscleTag} · ${machineLoadBadge(pickedMachine)}",
                                    fontSize = 11.sp,
                                    color = c.textSecondary,
                                )
                            }
                            if (propMatch != null) {
                                Surface(shape = RoundedCornerShape(7.dp), color = c.successSoft) {
                                    Text(
                                        text = "★ ${propMatch.prescriptionPreview}",
                                        style = TabularMonoStyle,
                                        fontSize = 11.sp,
                                        color = c.success,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }

                        if (nearbyAtSpot.size > 1) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "MACHINES AT THIS SPOT",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = c.textMuted,
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    nearbyAtSpot.forEach { near ->
                                        DeckChip(
                                            label = near.shortName,
                                            selected = near.id == pickedMachine.id,
                                            onClick = { mapPickedId = near.id },
                                        )
                                    }
                                }
                            }
                        }

                        Button(
                            onClick = { viewModel.swapStepStation(idx, pickedMachine.id, syncToPartner = applyToPartner) },
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                            shape = RoundedCornerShape(11.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp),
                        ) {
                            Text(
                                text = if (state.partner.enabled && applyToPartner) {
                                    "⇄ Swap Both to ${pickedMachine.shortName}"
                                } else {
                                    "⇄ Swap to ${pickedMachine.shortName}"
                                },
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
            }
        } else {
            if (proposals.isNotEmpty()) {
                Text("TOP RECOMMENDED SWAPS", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                proposals.forEach { prop ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = c.surface1,
                        border = BorderStroke(1.dp, c.borderStrong),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.swapStepStation(idx, prop.machine.id, syncToPartner = applyToPartner) },
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(prop.machine.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = c.text)
                                Text(
                                    "Walk ${prop.walkMeters}m · ${prop.machine.matrixCode} · ${prop.machine.muscleTag}",
                                    fontSize = 11.sp,
                                    color = c.textSecondary,
                                )
                            }
                            Text(prop.prescriptionPreview, style = TabularMonoStyle, fontSize = 12.sp, color = c.accent)
                        }
                    }
                }
            }

            HorizontalDivider(color = c.border)
            Text(
                text = "OR SWAP WITH ANY MACHINE (${FloorCatalog.GYM_MACHINES.size - 1})",
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                color = c.teal,
            )
            OutlinedTextField(
                value = swapQuery,
                onValueChange = { swapQuery = it },
                placeholder = { Text("Search any machine, Matrix code, or muscle…", fontSize = 13.sp) },
                singleLine = true,
                trailingIcon = if (swapQuery.isNotEmpty()) {
                    {
                        TextButton(onClick = { swapQuery = "" }) {
                            Text("✕", color = c.textSecondary, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                STATION_CATEGORIES.forEach { cat ->
                    DeckChip(
                        label = cat,
                        selected = swapCategory == cat,
                        onClick = { swapCategory = cat },
                    )
                }
            }

            val allCandidates = remember(step.stationId, swapCategory, swapQuery, state.floorOverrides) {
                FloorCatalog.GYM_MACHINES
                    .filter { m ->
                        m.id != step.stationId &&
                            machineMatchesCategory(m, swapCategory) &&
                            machineMatchesQuery(m, swapQuery)
                    }
                    .sortedBy { m -> FloorCatalog.walkingDistanceMeters(step.stationId, m.id, state.floorOverrides) }
            }
            if (allCandidates.isEmpty()) {
                Text("No matching machines for \"$swapQuery\"", fontSize = 12.sp, color = c.textSecondary)
            } else {
                allCandidates.forEach { m ->
                    val walk = FloorCatalog.walkingDistanceMeters(step.stationId, m.id, state.floorOverrides)
                    val alreadyInPlan = m.id in inPlanIds
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = c.surface2,
                        border = BorderStroke(1.dp, if (alreadyInPlan) c.teal.copy(alpha = 0.5f) else c.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.swapStepStation(idx, m.id, syncToPartner = applyToPartner) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(m.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = c.text)
                                    if (alreadyInPlan) {
                                        Surface(shape = RoundedCornerShape(5.dp), color = c.tealSoft) {
                                            Text(
                                                text = "In plan",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = c.teal,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    "${m.matrixCode} · Zone ${m.zoneCode} · ${walk}m · ${m.muscleTag} · ${machineLoadBadge(m)}",
                                    fontSize = 11.sp,
                                    color = c.textSecondary,
                                )
                            }
                            Text(
                                if (state.partner.enabled && applyToPartner) "Swap Both" else "Swap",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = c.accent,
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = c.border)
        OutlinedButton(
            onClick = { viewModel.openModal("form", stepIndex = idx, initialTab = "fix") },
            shape = RoundedCornerShape(11.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Feels Awkward / Wrong Muscle (Form Fix)", color = c.text)
        }
        OutlinedButton(
            onClick = { viewModel.openModal("pain") },
            shape = RoundedCornerShape(11.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Joint or Tendon Pain Protection", color = c.warning)
        }
        OutlinedButton(
            onClick = { viewModel.compressShortOnTime(syncToPartner = applyToPartner) },
            shape = RoundedCornerShape(11.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("⏱️ Short on Time (Trim Remaining Sets & Rest)", color = c.teal)
        }
        OutlinedButton(
            onClick = { viewModel.openModal("extend") },
            shape = RoundedCornerShape(11.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("+ Add Station / Extend Workout", color = c.accent)
        }
        TextButton(
            onClick = {
                viewModel.dismissAllModals()
                viewModel.skipStepAt(idx)
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Skip ${step.stationName}", color = c.danger)
        }
    }
}

@Composable
private fun ExtendWorkoutSheet(state: WeightsState, viewModel: WeightsViewModel) {
    val c = LocalDeckColors.current
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var applyToPartner by remember(state.partner.enabled) { mutableStateOf(true) }
    val inPlanIds = remember(state.activeSession?.steps) {
        state.activeSession?.steps?.map { it.stationId }?.toSet().orEmpty()
    }
    val matchingMachines = remember(query, selectedCategory) {
        FloorCatalog.GYM_MACHINES.filter { m ->
            machineMatchesCategory(m, selectedCategory) && machineMatchesQuery(m, query)
        }
    }
    val matchingLifts = remember(matchingMachines) { matchingMachines.filter { it.loadType != "cardio" } }
    val matchingCardio = remember(matchingMachines) { matchingMachines.filter { it.loadType == "cardio" } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (state.partner.enabled) {
            PartnerScopeToggleBar(
                partnerName = state.partner.name,
                applyToPartner = applyToPartner,
                onSelect = { applyToPartner = it },
            )
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search ${FloorCatalog.GYM_MACHINES.size} machines (e.g. G7-S33, biceps, dumbbell, bike…)", fontSize = 13.sp) },
            singleLine = true,
            trailingIcon = if (query.isNotEmpty()) {
                {
                    TextButton(onClick = { query = "" }) {
                        Text("✕", color = c.textSecondary, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            STATION_CATEGORIES.forEach { cat ->
                DeckChip(
                    label = cat,
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                )
            }
        }

        // Quick cardio finishers when viewing All with no search filter
        if (selectedCategory == "All" && query.isBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("QUICK CARDIO FINISHERS", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                Text(
                    text = "All ${FloorCatalog.GYM_MACHINES.count { it.loadType == "cardio" }} cardio →",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.teal,
                    modifier = Modifier.clickable { selectedCategory = "Cardio" },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.extendWorkoutWith("c_bike", 10, syncToPartner = applyToPartner) }, modifier = Modifier.weight(1f)) {
                    Text("+10m Z2 Bike", fontSize = 12.sp)
                }
                OutlinedButton(onClick = { viewModel.extendWorkoutWith("c_treadmill", 12, syncToPartner = applyToPartner) }, modifier = Modifier.weight(1f)) {
                    Text("+12m VO₂ Run", fontSize = 12.sp)
                }
            }
        }

        // Full Cardio section when Cardio tab is selected or search matches cardio machines
        if (matchingCardio.isNotEmpty() && (selectedCategory == "Cardio" || query.isNotBlank())) {
            Text("CARDIO MACHINES (${matchingCardio.size})", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
            matchingCardio.forEach { m ->
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = c.surface1,
                    border = BorderStroke(1.dp, c.borderStrong),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(m.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = c.text)
                            Text("${m.matrixCode} · Zone ${m.zoneCode} · ${m.muscleTag}", fontSize = 11.sp, color = c.textSecondary)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { viewModel.extendWorkoutWith(m.id, 10, syncToPartner = applyToPartner) },
                                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(9.dp),
                            ) {
                                Text("+10m Z2", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = c.teal)
                            }
                            OutlinedButton(
                                onClick = { viewModel.extendWorkoutWith(m.id, 12, syncToPartner = applyToPartner) },
                                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(9.dp),
                            ) {
                                Text("+12m VO₂", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = c.accent)
                            }
                        }
                    }
                }
            }
        }

        if (matchingLifts.isNotEmpty()) {
            Text(
                text = "MANEGG MOTION STATIONS (${matchingLifts.size})",
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                color = c.textMuted,
            )
            matchingLifts.forEach { m ->
                val alreadyInPlan = m.id in inPlanIds
                Surface(
                    shape = RoundedCornerShape(11.dp),
                    color = c.surface1,
                    border = BorderStroke(1.dp, if (alreadyInPlan) c.teal.copy(alpha = 0.55f) else c.borderStrong),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.extendWorkoutWith(m.id, syncToPartner = applyToPartner) },
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(m.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = c.text)
                                if (alreadyInPlan) {
                                    Surface(shape = RoundedCornerShape(5.dp), color = c.tealSoft) {
                                        Text(
                                            text = "In plan",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = c.teal,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                "${m.matrixCode} · Zone ${m.zoneCode} · ${m.muscleTag} · ${machineLoadBadge(m)}",
                                fontSize = 11.sp,
                                color = c.textSecondary,
                            )
                        }
                        Text("+ Add", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = c.accent)
                    }
                }
            }
        }

        if (matchingLifts.isEmpty() && matchingCardio.isEmpty()) {
            Text(
                text = "No Manegg Motion stations match \"$query\".",
                fontSize = 13.sp,
                color = c.textSecondary,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StationFormAndMapSheet(state: WeightsState, viewModel: WeightsViewModel) {
    val c = LocalDeckColors.current
    val sess = state.activeSession
    val stepIdx = viewModel.inspectedStepIndex.collectAsState().value ?: sess?.currentStepIndex ?: 0
    val initialTab by viewModel.inspectedTab.collectAsState()
    var tab by remember(initialTab) { mutableStateOf(initialTab) } // "setup" | "map" | "fix" | "pain"

    val step = sess?.steps?.getOrNull(stepIdx)
    val prevStep = sess?.steps?.getOrNull(stepIdx - 1)
    val machineId = step?.stationId ?: "m_lat_pull"
    val machine = FloorCatalog.getMachineById(machineId)
    val guide = remember(machineId) { FormCoachEngine.getGuideForMachine(machineId) }
    var selectedIssueId by remember(machineId) { mutableStateOf(guide.issues.first().id) }
    var customSymptom by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Text(machine?.name ?: "Station Guide", fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, color = c.text)
        Text("Zone ${machine?.zoneCode ?: ""} · ${machine?.gymLabel ?: ""}", fontSize = 12.sp, color = c.textSecondary)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            listOf("setup" to "Setup", "map" to "Gym Map", "fix" to "Form Fix", "pain" to "Joint Pain").forEach { (id, lbl) ->
                DeckChip(label = lbl, selected = tab == id, onClick = { tab = id })
            }
        }

        when (tab) {
            "setup" -> {
                FormPostureDiagramCanvas(pattern = guide.diagramPattern)
                Surface(shape = RoundedCornerShape(12.dp), color = c.surface2, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("SEAT & PIVOT RULE", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.warning)
                        Text(guide.pivot, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                        guide.steps.forEachIndexed { i, s ->
                            Text("${i + 1}. $s", fontSize = 12.sp, color = c.textSecondary)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = RoundedCornerShape(11.dp), color = c.successSoft, modifier = Modifier.weight(1f)) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("SHOULD FEEL", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.success)
                            Text(guide.feel, fontSize = 12.sp, color = c.text)
                        }
                    }
                    Surface(shape = RoundedCornerShape(11.dp), color = c.warningSoft, modifier = Modifier.weight(1f)) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("AVOID", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.warning)
                            Text(guide.avoid, fontSize = 12.sp, color = c.text)
                        }
                    }
                }
            }
            "map" -> {
                val liveSnaps by viewModel.partnerLiveSnapshots.collectAsState()
                val livePartnerId = liveSnaps
                    .filter { System.currentTimeMillis() - it.timestampMs < 45 * 60_000L }
                    .firstOrNull { state.partner.pairSecret.isBlank() || it.pairSecret == state.partner.pairSecret }
                    ?.stationId
                    ?.takeIf { it.isNotBlank() }
                val dist = FloorCatalog.walkingDistanceMeters(prevStep?.stationId, machineId, state.floorOverrides)
                if (dist > 0) {
                    Text("📍 Corridor Walk Route: ${dist}m from ${prevStep?.stationName ?: "entrance"}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.accent)
                }
                ManeggFloorMapCanvas(
                    activeStationId = machineId,
                    previousStationId = prevStep?.stationId,
                    partnerStationId = livePartnerId ?: step?.partner?.stationId,
                    busyStationIds = sess?.busyIds?.toSet().orEmpty(),
                    floorOverrides = state.floorOverrides,
                )
            }
            "fix" -> {
                Text("TAP SYMPTOM OR DESCRIBE WHAT FEELS OFF", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    guide.issues.forEach { iss ->
                        DeckChip(
                            label = iss.chip,
                            selected = selectedIssueId == iss.id && customSymptom.isBlank(),
                            onClick = {
                                customSymptom = ""
                                selectedIssueId = iss.id
                            },
                        )
                    }
                }
                OutlinedTextField(
                    value = customSymptom,
                    onValueChange = { customSymptom = it },
                    placeholder = { Text("Or describe sensation (e.g. forearms burning, knee pinch)…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val activeIssue = remember(machineId, selectedIssueId, customSymptom) {
                    FormCoachEngine.diagnoseIssue(machineId, customSymptom.ifBlank { selectedIssueId })
                }
                Surface(shape = RoundedCornerShape(13.dp), color = c.surface1, border = BorderStroke(1.dp, c.borderStrong), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("WHY THAT HAPPENS", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.warning)
                        Text(activeIssue.cause, fontSize = 13.sp, color = c.text)
                        Text("HOW TO FIX IT NOW", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.accent)
                        activeIssue.fixes.forEachIndexed { i, fx ->
                            Text("${i + 1}. $fx", fontSize = 12.sp, color = c.textSecondary)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    viewModel.applyFormFix(machineId, activeIssue.pinCue, activeIssue.suggestDropLoad)
                                    viewModel.dismissAllModals()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(if (activeIssue.suggestDropLoad) "Pin Cue & −1 Step" else "Pin Cue", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            activeIssue.swapId?.let { swapId ->
                                val altName = FloorCatalog.getMachineById(swapId)?.shortName ?: "Alternative"
                                OutlinedButton(
                                    onClick = {
                                        viewModel.applyFormFix(machineId, activeIssue.pinCue, false, preferSwapId = swapId)
                                        viewModel.dismissAllModals()
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Swap → $altName", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
            "pain" -> {
                JointPainControls(state, viewModel)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProgramAndProfileSheet(state: WeightsState, viewModel: WeightsViewModel) {
    val c = LocalDeckColors.current
    val ath = state.athlete
    val isLb = state.settings.unit == "lb"
    val initialBwDisplay = if (isLb) ath.bodyweightKg * 2.2046226218 else ath.bodyweightKg
    var name by remember { mutableStateOf(ath.name) }
    var bwText by remember { mutableStateOf(ScienceEngine.formatKgNumber(initialBwDisplay)) }
    var ageText by remember { mutableStateOf(ath.age.toString()) }
    val goals = remember { mutableStateListOf<String>().also { it.addAll(ScienceEngine.normalizeAthleteGoals(ath)) } }
    val focus = remember { mutableStateListOf<String>().also { it.addAll(ath.focusAreas) } }
    val favorites = remember { mutableStateListOf<String>().also { it.addAll(ath.favoriteStationIds) } }
    var showFavPicker by remember { mutableStateOf(false) }
    var favQuery by remember { mutableStateOf("") }
    var favCategory by remember { mutableStateOf("All") }
    var climber by remember { mutableStateOf(ScienceEngine.isClimberAthlete(ath)) }
    var cardioGoal by remember { mutableStateOf(ath.cardioGoal) }
    var days by remember { mutableIntStateOf(ath.daysPerWeek) }
    var mins by remember { mutableIntStateOf(ath.targetMinutes) }
    var mesoWeek by remember { mutableIntStateOf(ath.mesocycle.week) }
    var neuralOnly by remember { mutableStateOf(ath.inSeasonNeuralOnly) }
    var rhrText by remember { mutableStateOf(ath.todayRhr.toString()) }
    var hrvText by remember { mutableStateOf(ath.todayHrv?.let { ScienceEngine.formatKgNumber(it) }.orEmpty()) }
    var confirmRerunWizard by remember { mutableStateOf(false) }

    val uses8Week = goals.contains("max_strength")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.weight(1.2f))
            OutlinedTextField(value = bwText, onValueChange = { bwText = it }, label = { Text(if (isLb) "BW lb" else "BW kg") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(0.8f))
            OutlinedTextField(value = ageText, onValueChange = { ageText = it }, label = { Text("Age") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(0.7f))
        }

        Text("ACTIVE GOALS", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            ScienceEngine.SELECTABLE_GOAL_IDS.forEach { gid ->
                val gp = ScienceEngine.GOAL_PROFILES.getValue(gid)
                val on = goals.contains(gid)
                DeckChip(
                    label = gp.short,
                    selected = on,
                    onClick = {
                        if (on && goals.size > 1) goals.remove(gid)
                        else if (!on) goals.add(gid)
                    },
                )
            }
        }

        PrefToggleRow("🧗 Climber / Grip-Sport Periodization", climber) { climber = !climber }

        Text(if (uses8Week) "8-WEEK STRENGTH MACROCYCLE (BLOCK 1 BASE → BLOCK 2 NEURAL)" else "5-WEEK MESOCYCLE (4:1 WORK:DELOAD)", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val maxW = if (uses8Week) 8 else 5
            for (w in 1..maxW) {
                val ph = if (uses8Week) ScienceEngine.MESOCYCLE_WEEKS.getValue(w) else ScienceEngine.STANDARD_MESO_WEEKS.getValue(w)
                DeckChip(label = ph.name, selected = ((mesoWeek - 1) % maxW) + 1 == w, onClick = { mesoWeek = w })
            }
        }
        if (uses8Week) {
            PrefToggleRow("In-Season Neural Maintenance Only (W5–W8)", neuralOnly) { neuralOnly = !neuralOnly }
        }

        Text("PRIORITY FOCUS AREAS", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            DeckChip("Full Body", focus.isEmpty()) { focus.clear() }
            ScienceEngine.FOCUS_AREAS.forEach { fa ->
                val on = focus.contains(fa.id)
                DeckChip(fa.label, on) { if (on) focus.remove(fa.id) else focus.add(fa.id) }
            }
        }

        Text("FAVORITE MACHINES (ROTATED INTO ROUTINES)", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        if (favorites.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                favorites.toList().forEach { fid ->
                    val label = FloorCatalog.getMachineById(fid)?.shortName ?: fid
                    DeckChip(label = "★ $label ✕", selected = true) { favorites.remove(fid) }
                }
            }
        } else {
            Text(
                text = "Star machines you want rotated into matching workouts (e.g. Hip Abductor, Glute Kickback, Lateral Raise).",
                fontSize = 11.sp,
                color = c.textSecondary,
            )
        }
        OutlinedButton(
            onClick = { showFavPicker = !showFavPicker },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (showFavPicker) "Hide Machine Picker ▲" else "+ Pick Favorite Machines (${favorites.size} selected) ▼",
                color = c.teal,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
            )
        }
        if (showFavPicker) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = c.surface1,
                border = BorderStroke(1.dp, c.borderStrong),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = favQuery,
                        onValueChange = { favQuery = it },
                        placeholder = { Text("Search machine (e.g. Abductor, Kickback, Lat…)", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        STATION_CATEGORIES.filter { it != "Cardio" }.forEach { cat ->
                            DeckChip(label = cat, selected = favCategory == cat) { favCategory = cat }
                        }
                    }
                    val favCandidates = remember(favCategory, favQuery) {
                        FloorCatalog.GYM_MACHINES.filter { m ->
                            m.loadType != "cardio" &&
                                machineMatchesCategory(m, favCategory) &&
                                machineMatchesQuery(m, favQuery)
                        }
                    }
                    val visibleCandidates = if (favQuery.isBlank() && favCategory == "All") favCandidates.take(12) else favCandidates
                    visibleCandidates.forEach { m ->
                        val isStarred = favorites.contains(m.id)
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = if (isStarred) c.warningSoft else c.surface2,
                            border = BorderStroke(1.dp, if (isStarred) c.warning else c.border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isStarred) favorites.remove(m.id) else favorites.add(m.id)
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(m.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = c.text)
                                    Text("${m.muscleTag} · ${m.matrixCode}", fontSize = 11.sp, color = c.textSecondary)
                                }
                                Text(
                                    text = if (isStarred) "★" else "☆",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isStarred) c.warning else c.textMuted,
                                )
                            }
                        }
                    }
                    if (favQuery.isBlank() && favCategory == "All" && favCandidates.size > 12) {
                        Text(
                            text = "Use a category chip or search above to filter all ${favCandidates.size} lift stations.",
                            fontSize = 11.sp,
                            color = c.textMuted,
                        )
                    }
                }
            }
        }

        Text("TRAINING SCHEDULE & SESSION LENGTH", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            listOf(2, 3, 4, 5, 6).forEach { d ->
                DeckChip(label = "${d}d/wk", selected = days == d, onClick = { days = d })
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            listOf(30, 45, 60, 75, 90).forEach { m ->
                DeckChip(label = "${m} min", selected = mins == m, onClick = { mins = m })
            }
        }

        Text("CARDIO TARGET", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf(
                "cardio_health" to "VO₂max + Z2",
                "fat_burn" to "Zone 2 Burn",
                "minimal" to "Minimal Cardio",
            ).forEach { (id, lbl) ->
                DeckChip(label = lbl, selected = cardioGoal == id, onClick = { cardioGoal = id })
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = rhrText, onValueChange = { rhrText = it }, label = { Text("Today RHR (bpm)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            OutlinedTextField(value = hrvText, onValueChange = { hrvText = it }, label = { Text("Today HRV (ms)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
        }

        Button(
            onClick = {
                val parsedBw = bwText.trim().replace(',', '.').toDoubleOrNull()
                val bwKg = when {
                    parsedBw == null || parsedBw <= 0.0 -> ath.bodyweightKg
                    isLb -> (parsedBw / 2.2046226218).coerceIn(35.0, 220.0)
                    else -> parsedBw.coerceIn(35.0, 220.0)
                }
                viewModel.updateProgramAndProfile(
                    name = name,
                    bodyweightKg = bwKg,
                    age = ageText.trim().toIntOrNull() ?: ath.age,
                    goals = goals.toList(),
                    focusAreas = focus.toList(),
                    climberMode = climber,
                    cardioGoal = cardioGoal,
                    daysPerWeek = days,
                    targetMinutes = mins,
                    mesoWeek = mesoWeek,
                    inSeasonNeuralOnly = neuralOnly,
                    todayRhr = rhrText.trim().toIntOrNull() ?: ath.todayRhr,
                    todayHrv = hrvText.trim().replace(',', '.').toDoubleOrNull(),
                    favoriteStationIds = favorites.toList(),
                )
            },
            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Save Program & Rebuild Plan", fontWeight = FontWeight.ExtraBold)
        }

        TextButton(onClick = { confirmRerunWizard = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Re-run Initial Setup Wizard", color = c.textSecondary)
        }
    }

    if (confirmRerunWizard) {
        AlertDialog(
            onDismissRequest = { confirmRerunWizard = false },
            containerColor = c.surface1,
            title = { Text("Re-run setup wizard?", color = c.text, fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "This re-opens the onboarding wizard to update your profile and rebuild today's plan. Your workout history and calibrated machine weights will be preserved.",
                    color = c.textSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRerunWizard = false
                        viewModel.rerunOnboardingWizard()
                    },
                ) {
                    Text("Open Wizard", color = c.accent, fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRerunWizard = false }) {
                    Text("Cancel", color = c.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun QueueAndHistorySheet(state: WeightsState, viewModel: WeightsViewModel) {
    val c = LocalDeckColors.current
    val fmt = remember { SimpleDateFormat("MMM d · HH:mm", Locale.US) }
    var editingHistoryEntry by remember { mutableStateOf<com.tsuro.weights.model.WorkoutHistoryEntry?>(null) }
    var confirmResetToday by remember { mutableStateOf(false) }
    var confirmDeleteHistoryId by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmDeleteFingerId by remember { mutableStateOf<Pair<String, String>?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        state.activeSession?.let { sess ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("TODAY'S WORKOUT QUEUE", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                TextButton(onClick = { confirmResetToday = true }) {
                    Text("Reset Today", color = c.warning, fontSize = 12.sp)
                }
            }
            sess.steps.forEachIndexed { idx, st ->
                val canMoveUp = !st.done && idx > 0 && !sess.steps[idx - 1].done
                val canMoveDown = !st.done && idx < sess.steps.lastIndex && !sess.steps[idx + 1].done
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (idx == sess.currentStepIndex) c.surface3 else c.surface2)
                        .clickable { viewModel.jumpToStep(idx) }
                        .padding(horizontal = 11.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${idx + 1}. ${st.stationName}",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = c.text,
                        modifier = Modifier.weight(1f),
                    )
                    if (st.done) {
                        Text(
                            text = if (st.type == "lift") "✓ Done · Edit" else "✓ Done",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.success,
                        )
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = c.surface1,
                                border = BorderStroke(1.dp, c.border),
                                modifier = Modifier.clickable(enabled = canMoveUp) { viewModel.moveStep(idx, idx - 1) },
                            ) {
                                Text(
                                    "↑",
                                    color = if (canMoveUp) c.text else c.textMuted.copy(alpha = 0.35f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = c.surface1,
                                border = BorderStroke(1.dp, c.border),
                                modifier = Modifier.clickable(enabled = canMoveDown) { viewModel.moveStep(idx, idx + 1) },
                            ) {
                                Text(
                                    "↓",
                                    color = if (canMoveDown) c.text else c.textMuted.copy(alpha = 0.35f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = c.surface1,
                                border = BorderStroke(1.dp, c.borderStrong),
                                modifier = Modifier.clickable { viewModel.openModal("options", stepIndex = idx) },
                            ) {
                                Text(
                                    "⇄",
                                    color = c.warning,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                            Text("Jump →", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = c.accent)
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = c.border)
        val gymHistory = remember(state.history) {
            state.history.filter { !it.isFingerSession && it.id != "hist_seed_1" }
        }
        val fingerLogs = remember(state.athlete.fingerTraining.recentLogs, state.history) {
            com.tsuro.weights.domain.ProgressAnalytics.collectUnifiedFingerLogs(state)
        }
        var historyTab by remember { mutableStateOf("gym") }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DeckChip(
                label = "🏋️ Gym Workouts (${gymHistory.size})",
                selected = historyTab == "gym",
                onClick = { historyTab = "gym" },
            )
            if (fingerLogs.isNotEmpty() || ScienceEngine.isClimberAthlete(state.athlete)) {
                DeckChip(
                    label = "🧗 Finger / Tendon (${fingerLogs.size})",
                    selected = historyTab == "finger",
                    onClick = { historyTab = "finger" },
                )
            }
        }

        if (historyTab == "gym") {
            if (gymHistory.isEmpty()) {
                Text("Completed gym workouts will appear here.", fontSize = 13.sp, color = c.textSecondary)
            } else {
                gymHistory.take(30).forEach { h ->
                    Surface(shape = RoundedCornerShape(12.dp), color = c.surface1, border = BorderStroke(1.dp, c.borderStrong), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(h.splitName, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = c.text, modifier = Modifier.weight(1f))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (h.highlights.isNotEmpty()) {
                                        Text(
                                            text = "✎ Edit",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = c.accent,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { editingHistoryEntry = h }
                                                .padding(horizontal = 4.dp, vertical = 2.dp),
                                        )
                                    }
                                    Text(
                                        text = "×",
                                        fontSize = 18.sp,
                                        color = c.textMuted,
                                        modifier = Modifier
                                            .clickable { confirmDeleteHistoryId = h.id to h.splitName }
                                            .padding(horizontal = 4.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Text(
                                text = "${fmt.format(Date(h.date))} · ${h.mesoName} · ${h.durationMin}m · ${h.totalSets} sets",
                                style = TabularMonoStyle,
                                fontSize = 11.sp,
                                color = c.textSecondary,
                            )
                            h.highlights.forEach { hl ->
                                Text("• ${hl.name}: ${hl.summary}", fontSize = 12.sp, color = c.textSecondary)
                            }
                        }
                    }
                }
            }
        } else {
            if (fingerLogs.isEmpty()) {
                Text("Completed Beastmaker finger & tendon sessions will appear here separately from gym workouts.", fontSize = 13.sp, color = c.textSecondary)
            } else {
                fingerLogs.take(30).forEach { log ->
                    Surface(shape = RoundedCornerShape(12.dp), color = c.surface1, border = BorderStroke(1.dp, c.teal.copy(alpha = 0.45f)), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    text = "🧗 ${log.protocolName.ifBlank { "Beastmaker Hang" }}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = c.text,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "×",
                                    fontSize = 18.sp,
                                    color = c.textMuted,
                                    modifier = Modifier
                                        .clickable { confirmDeleteFingerId = log.id to log.protocolName.ifBlank { "Beastmaker Hang" } }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }
                            val unitLbl = if (state.settings.unit == "lb") "lb" else "kg"
                            val fmtForce: (Double) -> String = { kg ->
                                val v = if (state.settings.unit == "lb") kg * 2.2046226218 else kg
                                "${ScienceEngine.formatKgNumber(v)} $unitLbl"
                            }
                            val metrics = buildList {
                                add(fmt.format(Date(log.date)))
                                if (log.completedIntervals > 0) add("${log.completedIntervals} pulls")
                                log.peak2HandKg?.let { add("Peak ${fmtForce(it)}") }
                                log.meanWorkKg?.let { add("Avg ${fmtForce(it)}") }
                                if (log.steppedUp) add("▲ Stepped up")
                            }.joinToString(" · ")
                            Text(
                                text = metrics,
                                style = TabularMonoStyle,
                                fontSize = 11.sp,
                                color = c.teal,
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmResetToday) {
        AlertDialog(
            onDismissRequest = { confirmResetToday = false },
            containerColor = c.surface1,
            title = { Text("Reset today's workout?", color = c.text, fontWeight = FontWeight.ExtraBold) },
            text = { Text("Any sets logged in today's active session will be cleared and a fresh workout will be built.", color = c.textSecondary, fontSize = 13.sp) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmResetToday = false
                        viewModel.resetTodaySession()
                    },
                ) {
                    Text("Reset Today", color = c.danger, fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetToday = false }) { Text("Cancel", color = c.textSecondary) }
            },
        )
    }

    confirmDeleteHistoryId?.let { (histId, label) ->
        AlertDialog(
            onDismissRequest = { confirmDeleteHistoryId = null },
            containerColor = c.surface1,
            title = { Text("Delete workout?", color = c.text, fontWeight = FontWeight.ExtraBold) },
            text = { Text("Remove \"$label\" from your history? This cannot be undone.", color = c.textSecondary, fontSize = 13.sp) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteHistoryId = null
                        viewModel.deleteHistoryItem(histId)
                    },
                ) {
                    Text("Delete", color = c.danger, fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteHistoryId = null }) { Text("Cancel", color = c.textSecondary) }
            },
        )
    }

    confirmDeleteFingerId?.let { (logId, label) ->
        AlertDialog(
            onDismissRequest = { confirmDeleteFingerId = null },
            containerColor = c.surface1,
            title = { Text("Delete finger session?", color = c.text, fontWeight = FontWeight.ExtraBold) },
            text = { Text("Remove \"$label\" from your hangboard logs?", color = c.textSecondary, fontSize = 13.sp) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteFingerId = null
                        viewModel.deleteFingerLog(logId)
                    },
                ) {
                    Text("Delete", color = c.danger, fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteFingerId = null }) { Text("Cancel", color = c.textSecondary) }
            },
        )
    }

    val editEntry = editingHistoryEntry
    if (editEntry != null) {
        EditHistoryWorkoutDialog(
            entry = editEntry,
            state = state,
            onDismiss = { editingHistoryEntry = null },
            onSave = { edits ->
                editingHistoryEntry = null
                viewModel.editHistoryWorkout(editEntry.id, edits)
            },
        )
    }
}

@Composable
private fun EditHistoryWorkoutDialog(
    entry: com.tsuro.weights.model.WorkoutHistoryEntry,
    state: WeightsState,
    onDismiss: () -> Unit,
    onSave: (List<PlannerEngine.EditableHistoryLift>) -> Unit,
) {
    val c = LocalDeckColors.current
    val unit = state.settings.unit
    val editableList = remember(entry.id) {
        mutableStateListOf<PlannerEngine.EditableHistoryLift>().apply {
            entry.highlights.forEach { hl ->
                add(PlannerEngine.parseHighlightForEdit(hl, state.athlete.lifts))
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface1,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("EDIT RECORDED WORKOUT", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.accent)
                Text(entry.splitName, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = c.text)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Adjust any weight or set reps below. Lift progression, Progress charts, and upcoming weights recalculate automatically.",
                    fontSize = 11.sp,
                    color = c.textSecondary,
                )
                editableList.forEachIndexed { idx, item ->
                    val machine = item.stationId.takeIf { it.isNotBlank() }?.let { FloorCatalog.getMachineById(it) }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = c.surface2,
                        border = BorderStroke(1.dp, c.borderStrong),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(item.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = c.text)

                            if (!item.isBodyweight) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val nextW = if (machine != null) {
                                                ScienceEngine.nudgeWeightKg(machine, item.weightKg, -1)
                                            } else {
                                                (item.weightKg - 2.5).coerceAtLeast(0.0)
                                            }
                                            editableList[idx] = item.copy(weightKg = nextW)
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text("−", fontWeight = FontWeight.Black, color = c.text)
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = c.surface1,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = ScienceEngine.formatSetLoadDisplay(machine, item.weightKg, unit),
                                            style = TabularMonoStyle,
                                            fontSize = 13.sp,
                                            color = c.accent,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val nextW = if (machine != null) {
                                                ScienceEngine.nudgeWeightKg(machine, item.weightKg, +1)
                                            } else {
                                                item.weightKg + 2.5
                                            }
                                            editableList[idx] = item.copy(weightKg = nextW)
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text("+", fontWeight = FontWeight.Black, color = c.text)
                                    }
                                }
                            }

                            // Per-set reps rows
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                item.reps.forEachIndexed { sIdx, repVal ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Set ${sIdx + 1}",
                                            style = TabularMonoStyle,
                                            fontSize = 12.sp,
                                            color = c.textSecondary,
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(7.dp),
                                                color = c.surface1,
                                                border = BorderStroke(1.dp, c.borderStrong),
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(7.dp))
                                                    .clickable {
                                                        val nextReps = item.reps.toMutableList().also {
                                                            it[sIdx] = (repVal - 1).coerceAtLeast(0)
                                                        }
                                                        editableList[idx] = item.copy(reps = nextReps)
                                                    },
                                            ) {
                                                Text(
                                                    "−",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Black,
                                                    color = c.text,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                                )
                                            }
                                            Text(
                                                text = "$repVal reps",
                                                style = TabularMonoStyle,
                                                fontSize = 13.sp,
                                                color = c.text,
                                                modifier = Modifier.width(62.dp),
                                                textAlign = TextAlign.Center,
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(7.dp),
                                                color = c.surface1,
                                                border = BorderStroke(1.dp, c.borderStrong),
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(7.dp))
                                                    .clickable {
                                                        val nextReps = item.reps.toMutableList().also {
                                                            it[sIdx] = (repVal + 1).coerceAtMost(100)
                                                        }
                                                        editableList[idx] = item.copy(reps = nextReps)
                                                    },
                                            ) {
                                                Text(
                                                    "+",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Black,
                                                    color = c.text,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                                )
                                            }
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (item.reps.size < 8) {
                                        Text(
                                            text = "+ Add set",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = c.teal,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable {
                                                    val lastR = item.reps.lastOrNull() ?: item.repMax
                                                    editableList[idx] = item.copy(reps = item.reps + lastR)
                                                }
                                                .padding(horizontal = 4.dp, vertical = 2.dp),
                                        )
                                    }
                                    if (item.reps.size > 1) {
                                        Text(
                                            text = "− Remove set",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = c.textMuted,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable {
                                                    editableList[idx] = item.copy(reps = item.reps.dropLast(1))
                                                }
                                                .padding(horizontal = 4.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(editableList.toList()) },
                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("Save Changes", fontWeight = FontWeight.ExtraBold)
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
private fun FullFloorMapSheet(state: WeightsState, viewModel: WeightsViewModel) {
    val c = LocalDeckColors.current
    var editPins by remember { mutableStateOf(false) }
    var confirmResetLayout by remember { mutableStateOf(false) }
    var draftOverrides by remember(state.floorOverrides) { mutableStateOf(state.floorOverrides) }
    var pendingDragCommit by remember { mutableStateOf<Triple<String, Double, Double>?>(null) }
    var selectedId by remember {
        mutableStateOf(
            state.activeSession?.steps?.getOrNull(state.activeSession.currentStepIndex)?.stationId ?: "m_lat_pull",
        )
    }
    val selectedMachine = FloorCatalog.getMachineById(selectedId)
    val pos = FloorCatalog.getEffectivePos(selectedId, draftOverrides)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState(), enabled = !editPins)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("28m × 18m U-Shaped Floor Plan", fontSize = 12.sp, color = c.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DeckChip(label = if (editPins) "✓ Dragging Pins" else "Edit Layout", selected = editPins, onClick = { editPins = !editPins })
                if (draftOverrides.isNotEmpty()) {
                    TextButton(onClick = { confirmResetLayout = true }) { Text("Reset", color = c.warning, fontSize = 12.sp) }
                }
            }
        }

        ManeggFloorMapCanvas(
            activeStationId = state.activeSession?.steps?.getOrNull(state.activeSession.currentStepIndex)?.stationId,
            selectedStationId = selectedId,
            floorOverrides = draftOverrides,
            editMode = editPins,
            onSelectStation = { selectedId = it },
            onDragStationMeters = { id, x, y ->
                selectedId = id
                draftOverrides = draftOverrides + (id to com.tsuro.weights.model.FloorOverride(x = x, y = y))
                pendingDragCommit = Triple(id, x, y)
            },
            onDragEnd = {
                pendingDragCommit?.let { (id, x, y) ->
                    viewModel.updateStationCoordinates(id, x, y)
                }
                pendingDragCommit = null
            },
        )

        selectedMachine?.let { m ->
            Surface(shape = RoundedCornerShape(12.dp), color = c.surface1, border = BorderStroke(1.dp, c.borderStrong), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(m.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = c.text)
                        Text("(${ScienceEngine.formatKgNumber(pos.x)}m, ${ScienceEngine.formatKgNumber(pos.y)}m)", style = TabularMonoStyle, fontSize = 11.sp, color = c.accent)
                    }
                    Text("Zone ${m.zoneCode} · ${m.gymLabel}", fontSize = 12.sp, color = c.textSecondary)
                    Text(m.setup, fontSize = 12.sp, color = c.textSecondary)
                }
            }
        }
    }

    if (confirmResetLayout) {
        AlertDialog(
            onDismissRequest = { confirmResetLayout = false },
            containerColor = c.surface1,
            title = { Text("Reset floor layout?", color = c.text, fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "All custom station pin positions will be restored to the default Manegg Motion floor map.",
                    color = c.textSecondary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmResetLayout = false
                        pendingDragCommit = null
                        viewModel.resetFloorLayout()
                    },
                ) {
                    Text("Reset Layout", color = c.danger, fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetLayout = false }) {
                    Text("Cancel", color = c.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun JointPainSheet(state: WeightsState, viewModel: WeightsViewModel) {
    Column(modifier = Modifier.padding(16.dp)) {
        JointPainControls(state, viewModel)
    }
}

@Composable
private fun JointPainControls(state: WeightsState, viewModel: WeightsViewModel) {
    val c = LocalDeckColors.current
    val active = PlannerEngine.activePainJoints(state.athlete)
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(
            text = "Toggling a joint activates 7-day protection and automatically swaps high-stress stations (>0.30 stress) across your workout.",
            fontSize = 12.sp,
            color = c.textSecondary,
        )
        ScienceEngine.PAIN_LOCATIONS.forEach { (id, label) ->
            val on = active.contains(id)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (on) c.warningSoft else c.surface1,
                border = BorderStroke(1.dp, if (on) c.warning else c.borderStrong),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.toggleJointPainFlag(id) },
            ) {
                Row(
                    modifier = Modifier.padding(13.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = if (on) c.warning else c.text)
                    Text(if (on) "Protected (7d) ✓" else "Normal", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (on) c.warning else c.textMuted)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WearableAndHealthSheet(
    state: WeightsState,
    viewModel: WeightsViewModel,
    onRequestBleWatchConnect: () -> Unit,
    onRequestHealthConnect: () -> Unit,
    onOpenHealthConnectSettings: () -> Unit,
) {
    val c = LocalDeckColors.current
    val hr by viewModel.liveHr.collectAsState()
    val hcUi by viewModel.healthConnectUi.collectAsState()
    val syncBusy by viewModel.syncBusy.collectAsState()
    var rhrText by remember(state.athlete.baselineRhr) { mutableStateOf(state.athlete.baselineRhr.toString()) }
    var maxHrText by remember(state.athlete.maxHr) { mutableStateOf(state.athlete.maxHr.toString()) }
    var hrvText by remember(state.athlete.baselineHrv) { mutableStateOf(ScienceEngine.formatKgNumber(state.athlete.baselineHrv)) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DeckChip("Fitbit Air", state.wearable.deviceType == "fitbit_air") { viewModel.setWearableDeviceType("fitbit_air") }
            DeckChip("Garmin Venu 4s", state.wearable.deviceType == "garmin_venu_4s") { viewModel.setWearableDeviceType("garmin_venu_4s") }
        }

        Surface(shape = RoundedCornerShape(14.dp), color = c.surface1, border = BorderStroke(1.dp, c.borderStrong), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("LIVE BLE HEART RATE (0x180D)", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                val statusHeadline = when {
                    hr.bpm != null -> "♥ ${hr.bpm} bpm · ${hr.deviceName.ifBlank { "Live" }}"
                    hr.status == "connecting" -> "Connecting · ${hr.deviceName.ifBlank { "Scanning…" }}"
                    hr.status == "connected" -> "Connected · ${hr.deviceName.ifBlank { "Watch" }} (waiting for pulse…)"
                    else -> "Status: disconnected"
                }
                Text(
                    text = statusHeadline,
                    style = TabularMonoStyle,
                    fontSize = 18.sp,
                    color = when {
                        hr.bpm != null -> c.success
                        hr.status == "connected" || hr.status == "connecting" -> c.warning
                        else -> c.text
                    },
                )
                if (hr.stageHint.isNotBlank()) Text(hr.stageHint, fontSize = 12.sp, color = c.warning)
                if (hr.errorMessage.isNotBlank()) Text(hr.errorMessage, fontSize = 12.sp, color = c.warning)

                val guideText = if (state.wearable.deviceType == "garmin_venu_4s") {
                    "Garmin Venu 4s: Settings → Health & Wellness → Wrist Heart Rate → Broadcast Heart Rate → press the top-right button so 'Broadcasting' is active."
                } else {
                    "Fitbit Air: Fitbit / Health app → Fitbit Air → Share heart rate → Always visible."
                }
                Text(guideText, fontSize = 12.sp, color = c.textSecondary)

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onRequestBleWatchConnect,
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                    ) {
                        Text(if (hr.status == "connecting") "Scanning…" else "Pair Watch BLE", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = { viewModel.bleHr.startSimulation(state.wearable.deviceType) }) {
                        Text("Simulate HR")
                    }
                    if (hr.status != "disconnected") {
                        TextButton(onClick = { viewModel.bleHr.disconnect() }) { Text("Stop", color = c.danger) }
                    }
                }

                if (hr.bpm == null && hr.discoveredDevices.isNotEmpty()) {
                    Text(
                        text = "DETECTED WATCHES (TAP TO CONNECT DIRECTLY)",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = c.textMuted,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        hr.discoveredDevices.take(5).forEach { dev ->
                            val isLiveHrAdv = dev.source == "live_ble" && dev.advertisesHrService
                            val sourceBadge = when {
                                isLiveHrAdv -> "BLE HR Broadcast ✓"
                                dev.source == "connected_gatt" -> "Phone GATT link"
                                dev.source == "bonded" -> "Paired watch"
                                dev.rssi != null -> "BLE ${dev.rssi} dBm"
                                else -> "BLE"
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = c.surface2,
                                border = BorderStroke(1.dp, if (isLiveHrAdv) c.success else c.borderStrong),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.bleHr.connectToAddress(dev.address) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "⌚ ${dev.name}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = c.text,
                                    )
                                    Text(
                                        text = sourceBadge,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isLiveHrAdv) c.success else c.accent,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Biometrics & HR Zones
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = rhrText, onValueChange = { rhrText = it }, label = { Text("Resting HR") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            OutlinedTextField(value = maxHrText, onValueChange = { maxHrText = it }, label = { Text("Max HR") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            OutlinedTextField(value = hrvText, onValueChange = { hrvText = it }, label = { Text("Base HRV") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
        }
        OutlinedButton(
            onClick = {
                viewModel.updateBiometrics(
                    restingHr = rhrText.trim().toIntOrNull() ?: state.athlete.baselineRhr,
                    maxHr = maxHrText.trim().toIntOrNull() ?: state.athlete.maxHr,
                    baselineHrv = hrvText.trim().replace(',', '.').toDoubleOrNull() ?: state.athlete.baselineHrv,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Save Karvonen HR Reserve Zones")
        }

        // Native On-Device Android Health Connect (Garmin Connect / Fitbit / Samsung Health / Oura)
        Surface(shape = RoundedCornerShape(14.dp), color = c.surface1, border = BorderStroke(1.dp, c.borderStrong), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("ANDROID HEALTH CONNECT (ON-DEVICE · ZERO OAUTH)", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)

                val grantedCount = hcUi.grantedPermissions.size
                val totalCount = com.tsuro.weights.data.HealthConnectManager.ALL_PERMISSIONS.size
                val summary = state.wearable.googleHealthSummary

                when {
                    hcUi.needsInstallOrUpdate -> {
                        Text(
                            text = "Health Connect needs to be installed or updated from Google Play on this Android version.",
                            fontSize = 12.sp,
                            color = c.warning,
                        )
                        Button(
                            onClick = onOpenHealthConnectSettings,
                            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                        ) {
                            Text("Install / Update Health Connect →", fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    !hcUi.isAvailable -> {
                        Text(
                            text = "Health Connect is not supported on this device.",
                            fontSize = 12.sp,
                            color = c.textSecondary,
                        )
                    }
                    hcUi.hasAnyReadPermission || hcUi.hasWriteExercisePermission -> {
                        Text(
                            text = "✓ Health Connect Active ($grantedCount/$totalCount permissions granted)",
                            fontSize = 13.sp,
                            color = c.success,
                            fontWeight = FontWeight.Bold,
                        )
                        summary?.takeIf { it.syncedAt > 0L }?.let { s ->
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                s.todayRhr?.let { MetricPill("RHR $it bpm (base ${s.baselineRhr ?: state.athlete.baselineRhr})") }
                                s.todayHrv?.let { MetricPill("HRV ${ScienceEngine.formatKgNumber(it)} ms") }
                                s.sleepHours?.let { MetricPill("Sleep ${ScienceEngine.formatKgNumber(it)}h") }
                                s.stepsToday?.let { MetricPill("$it steps") }
                                if (s.climbingMin72h > 0) MetricPill("🧗 ${s.climbingMin72h}m climb (72h)")
                                if (s.cardioMin72h > 0) MetricPill("🏃 ${s.cardioMin72h}m cardio (72h)")
                            }
                        }

                        PrefToggleRow(
                            label = "Auto-write completed workouts & HR",
                            checked = state.wearable.googleHealthAutoWrite,
                        ) {
                            viewModel.toggleHealthAutoWrite()
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { viewModel.syncHealthConnectNow(silent = false) },
                                enabled = !syncBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                            ) {
                                Text(if (syncBusy) "Syncing…" else "Sync Readiness Now", fontWeight = FontWeight.Bold)
                            }
                            if (!hcUi.allPermissionsGranted) {
                                OutlinedButton(onClick = onRequestHealthConnect) {
                                    Text("Grant All")
                                }
                            } else {
                                OutlinedButton(onClick = onOpenHealthConnectSettings) {
                                    Text("Settings")
                                }
                            }
                        }
                    }
                    else -> {
                        Text(
                            text = "Read 28-day RHR, HRV (RMSSD), Sleep, and recent Bouldering sessions directly on-device from Garmin Connect / Fitbit / Samsung Health — and auto-write completed Strength, Cardio, and Beastmaker workouts with zero OAuth login.",
                            fontSize = 12.sp,
                            color = c.textSecondary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onRequestHealthConnect,
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.accentFg),
                            ) {
                                Text("Connect Health Connect →", fontWeight = FontWeight.ExtraBold)
                            }
                            OutlinedButton(onClick = onOpenHealthConnectSettings) {
                                Text("Open HC")
                            }
                        }
                    }
                }

                if (hcUi.lastError.isNotBlank()) {
                    Text(hcUi.lastError, fontSize = 11.sp, color = c.warning)
                }
            }
        }
    }
}

@Composable
private fun MetricPill(text: String) {
    val c = LocalDeckColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = c.surface2,
        border = BorderStroke(1.dp, c.borderStrong),
    ) {
        Text(
            text = text,
            style = TabularMonoStyle,
            fontSize = 11.sp,
            color = c.text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PartnerAndFriendsSheet(state: WeightsState, viewModel: WeightsViewModel) {
    val c = LocalDeckColors.current
    val context = LocalContext.current
    val liveSnaps by viewModel.partnerLiveSnapshots.collectAsState()
    var invitePaste by remember { mutableStateOf("") }
    var myEmail by remember { mutableStateOf(state.partnerSync.localEmail.ifBlank { state.cloudSync.email }) }
    var friendName by remember { mutableStateOf("") }
    var friendEmail by remember { mutableStateOf("") }
    var showAddFriend by remember { mutableStateOf(state.friends.isEmpty()) }
    val myPlanIds = remember(state.activeSession?.steps) {
        state.activeSession?.steps?.map { it.stationId }.orEmpty()
    }
    val nowMs = System.currentTimeMillis()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Clear 3-step explanation of how 2-phone Partner Mode works
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = c.surface1,
            border = BorderStroke(1.dp, c.borderStrong),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("HOW 2-PHONE PARTNER MODE WORKS", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.teal)
                    if (state.friends.isNotEmpty()) {
                        TextButton(onClick = { viewModel.refreshPartnerSnapshots() }) {
                            Text("↻ Refresh", fontSize = 11.sp, color = c.teal, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Text(
                    text = "1. One person taps \"Broadcast My Workout\" to share today's station list & order.\n" +
                        "2. The other person taps \"Match Stations\" — both phones get the exact same machines in the same order, each with your own personalized weights.\n" +
                        "3. As you train, both phones auto-sync every 6s so you see each other's live station, set progress, rest countdown, and any swaps.",
                    fontSize = 12.sp,
                    color = c.textSecondary,
                )
                if (state.partner.enabled) {
                    Spacer(modifier = Modifier.height(2.dp))
                    OutlinedButton(
                        onClick = { viewModel.togglePartnerMode(false) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Exit Partner Mode (Back to Solo)", color = c.warning, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }

        // Paired Partners (Live Status + 1-Tap Broadcast or Match)
        if (state.friends.isNotEmpty()) {
            Text("PAIRED GYM PARTNERS", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
            val mySetCounts = state.activeSession?.steps
                ?.filter { it.type == "lift" }
                ?.associate { st -> st.stationId to PlannerEngine.countWorkRounds(st) }
                .orEmpty()
            val myTotalSets = mySetCounts.values.sum()
            val myEstMin = state.activeSession?.estimatedMin ?: state.athlete.targetMinutes
            state.friends.forEach { fr ->
                val snap = liveSnaps.firstOrNull { it.pairSecret == fr.pairSecret }
                val isFresh = snap != null && (nowMs - snap.timestampMs < 45 * 60_000L)
                val isActivePartner = state.partner.enabled &&
                    (state.partner.pairSecret == fr.pairSecret || state.partner.name.equals(fr.name, ignoreCase = true))
                val stationsMatch = isFresh && snap != null &&
                    snap.planStationIds.isNotEmpty() &&
                    snap.planStationIds == myPlanIds
                val setsMatch = snap == null || snap.planSetCounts.isEmpty() || mySetCounts == snap.planSetCounts
                val isMatched = stationsMatch && setsMatch

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isMatched) c.successSoft else c.surface1,
                    border = BorderStroke(
                        1.dp,
                        when {
                            isMatched -> c.success
                            isFresh || isActivePartner -> c.teal
                            else -> c.borderStrong
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("👥 ${fr.name}", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = c.text)
                                if (fr.email.isNotBlank()) {
                                    Text(fr.email, fontSize = 11.sp, color = c.textSecondary)
                                }
                            }
                            var confirmRemoveThisFriend by remember(fr.pairSecret) { mutableStateOf(false) }
                            TextButton(onClick = { confirmRemoveThisFriend = true }) {
                                Text("Remove", color = c.textMuted, fontSize = 11.sp)
                            }
                            if (confirmRemoveThisFriend) {
                                AlertDialog(
                                    onDismissRequest = { confirmRemoveThisFriend = false },
                                    containerColor = c.surface1,
                                    title = { Text("Remove ${fr.name}?", color = c.text, fontWeight = FontWeight.ExtraBold) },
                                    text = { Text("You will disconnect partner co-location with ${fr.name}. You can re-pair anytime via invite link.", color = c.textSecondary, fontSize = 13.sp) },
                                    confirmButton = {
                                        TextButton(
                                            onClick = {
                                                confirmRemoveThisFriend = false
                                                viewModel.removeFriend(fr.pairSecret)
                                            },
                                        ) {
                                            Text("Remove", color = c.danger, fontWeight = FontWeight.ExtraBold)
                                        }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { confirmRemoveThisFriend = false }) { Text("Cancel", color = c.textSecondary) }
                                    },
                                )
                            }
                        }

                        if (isFresh && snap != null) {
                            val ageMin = ((nowMs - snap.timestampMs) / 60_000L).toInt()
                            val ageStr = if (ageMin <= 0) "just now" else "${ageMin}m ago"
                            val curStationLabel = snap.stationName.ifBlank {
                                FloorCatalog.getMachineById(snap.stationId)?.shortName ?: "Step ${snap.stepIndex + 1}"
                            }
                            val setStr = if (snap.setsTotal > 0) " · Set ${snap.setsDone}/${snap.setsTotal}" else ""
                            val partnerTotalSets = snap.planSetCounts.values.sum()
                            val paceStr = buildString {
                                if (partnerTotalSets > 0) append(" · $partnerTotalSets sets")
                                if (snap.estimatedMin > 0) append(" (~${snap.estimatedMin}m)")
                            }
                            Text(
                                text = "● Live ($ageStr): ${snap.splitName.ifBlank { "Workout" }}$paceStr · On $curStationLabel$setStr",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isMatched) c.success else c.teal,
                            )

                            if (snap.planStationIds.isNotEmpty()) {
                                val stationNames = snap.planStationIds.mapIndexed { i, id ->
                                    val sc = snap.planSetCounts[id]?.let { " (${it}s)" } ?: ""
                                    "${i + 1}. ${FloorCatalog.getMachineById(id)?.shortName ?: id}$sc"
                                }.joinToString(" → ")
                                Text(
                                    text = stationNames,
                                    fontSize = 11.sp,
                                    color = c.textSecondary,
                                )
                            }

                            if (isMatched) {
                                Surface(
                                    shape = RoundedCornerShape(9.dp),
                                    color = c.success.copy(alpha = 0.16f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "✓ Synced: same ${myPlanIds.size} stations & $myTotalSets sets (~${myEstMin}m) · your own weights",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = c.success,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    )
                                }
                            } else if (snap.planStationIds.isNotEmpty()) {
                                Button(
                                    onClick = { viewModel.syncWorkoutToPartner(snap) },
                                    colors = ButtonDefaults.buttonColors(containerColor = c.teal, contentColor = c.bg),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    val setsLabel = if (partnerTotalSets > 0) " & $partnerTotalSets Sets" else ""
                                    Text(
                                        "Match ${fr.name}'s ${snap.planStationIds.size} Stations$setsLabel (My Weights) →",
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.sp,
                                    )
                                }
                                Text(
                                    text = "Or pick a shared max time (equalizes sets & broadcasts to ${fr.name}):",
                                    fontSize = 11.sp,
                                    color = c.textSecondary,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    listOf(30, 45, 60, 75).forEach { capMin ->
                                        DeckChip(label = "Fit ${capMin}m", selected = false) {
                                            viewModel.syncWorkoutToPartner(
                                                snap = snap,
                                                sharedMaxMinutes = capMin,
                                                matchPartnerSets = false,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = if (isActivePartner) {
                                    "📡 Broadcasting your ${myPlanIds.size} stations to ${fr.name}… Have ${fr.name} open Weights and tap Match."
                                } else {
                                    "Not active in the last 45m · Broadcast your workout so ${fr.name} can join your exact stations."
                                },
                                fontSize = 12.sp,
                                color = c.textSecondary,
                            )
                        }

                        if (!isMatched) {
                            OutlinedButton(
                                onClick = { viewModel.startPartnerSessionWithFriend(fr) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    if (isActivePartner) "↻ Re-Broadcast My Workout to ${fr.name}" else "Broadcast My Workout to ${fr.name} →",
                                    color = c.accent,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Pair a New Friend (Invite Link or Email — collapsed by default once you already have a partner)
        OutlinedButton(
            onClick = { showAddFriend = !showAddFriend },
            shape = RoundedCornerShape(11.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                if (showAddFriend) "Hide Pair New Friend ▲" else "+ Pair a New Gym Partner ▼",
                color = c.textSecondary,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
            )
        }

        if (showAddFriend) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = c.surface1,
                border = BorderStroke(1.dp, c.borderStrong),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("PAIR BY INVITE LINK (E2EE)", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                    OutlinedButton(
                        onClick = {
                            val link = GoogleCloudSyncClient.encodeFriendInvite(
                                name = state.athlete.name,
                                pairSecret = state.partnerSync.myInviteSecret,
                                email = state.cloudSync.email,
                            )
                            sharePlainText(context, "Train together on Weights", link)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Share My Invite Link", color = c.accent, fontWeight = FontWeight.Bold)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = invitePaste,
                            onValueChange = { invitePaste = it },
                            placeholder = { Text("Paste friend's #fr=... invite link") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                if (viewModel.addFriendFromInviteString(invitePaste)) {
                                    invitePaste = ""
                                }
                            },
                        ) { Text("Pair") }
                    }

                    HorizontalDivider(color = c.border)
                    Text("OR PAIR BY EMAIL (BOTH PHONES ENTER BOTH EMAILS)", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, color = c.textMuted)
                    OutlinedTextField(value = myEmail, onValueChange = { myEmail = it }, label = { Text("Your Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = friendName, onValueChange = { friendName = it }, label = { Text("Partner Name") }, singleLine = true, modifier = Modifier.weight(0.9f))
                        OutlinedTextField(value = friendEmail, onValueChange = { friendEmail = it }, label = { Text("Partner Email") }, singleLine = true, modifier = Modifier.weight(1.1f))
                    }
                    OutlinedButton(
                        onClick = {
                            if (viewModel.addFriendByEmail(myEmail, friendName, friendEmail)) {
                                friendName = ""
                                friendEmail = ""
                                showAddFriend = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Pair by Email") }
                }
            }
        }
    }
}
