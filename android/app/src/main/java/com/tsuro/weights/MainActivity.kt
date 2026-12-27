package com.tsuro.weights

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.tsuro.weights.data.HealthConnectManager
import com.tsuro.weights.ui.WeightsViewModel
import com.tsuro.weights.ui.screens.ActiveDeckStage
import com.tsuro.weights.ui.screens.BriefingStage
import com.tsuro.weights.ui.screens.DeckTopChrome
import com.tsuro.weights.ui.screens.HangboardCoachScreen
import com.tsuro.weights.ui.screens.OnboardingStage
import com.tsuro.weights.ui.screens.ProgressScreen
import com.tsuro.weights.ui.screens.SummaryStage
import com.tsuro.weights.ui.screens.WeightsModalRouter
import com.tsuro.weights.ui.screens.Zone2CoachScreen
import com.tsuro.weights.ui.screens.launchBrowserOrCustomTab
import com.tsuro.weights.ui.theme.LocalDeckColors
import com.tsuro.weights.ui.theme.WeightsTheme

class MainActivity : ComponentActivity() {
    private val viewModel: WeightsViewModel by viewModels()
    private var updateReadyToInstall by mutableStateOf(false)
    private var updatePromptedThisSession = false
    private var appUpdateManager: AppUpdateManager? = null
    private var pendingBleTarget: String? = null // "watch" | "motherboard"

    private val installStateListener = InstallStateUpdatedListener { state ->
        if (state.installStatus() == InstallStatus.DOWNLOADED) {
            updateReadyToInstall = true
        }
    }

    private val updateFlowLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            updatePromptedThisSession = true
        }
    }

    private val requestNotifPerm = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Rest timer notification permission optional */ }

    private val requestBlePerms = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val ok = grants.values.all { it }
        if (ok) {
            when (pendingBleTarget) {
                "watch" -> viewModel.bleHr.startConnect(viewModel.state.value.wearable.deviceType)
                "watch_quick" -> viewModel.quickConnectWatchFromHeader()
                "motherboard" -> viewModel.motherboardBle.connect()
            }
        } else {
            viewModel.showToast("Bluetooth permission needed for live BLE sensors")
        }
        pendingBleTarget = null
    }

    private val requestHealthPerms = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { granted ->
        viewModel.onHealthConnectPermissionsResult(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            intent?.dataString?.let { viewModel.onIncomingDeepLink(it) }
        }

        appUpdateManager = runCatching {
            AppUpdateManagerFactory.create(applicationContext).also {
                it.registerListener(installStateListener)
            }
        }.getOrNull()
        checkPlayInAppUpdate(allowPrompt = true)

        setContent {
            val state by viewModel.state.collectAsState()
            val loaded by viewModel.loaded.collectAsState()
            val liveHr by viewModel.liveHr.collectAsState()
            val activeModal by viewModel.activeModal.collectAsState()
            val modalFromSettings by viewModel.modalFromSettings.collectAsState()
            val toast by viewModel.toast.collectAsState()
            val pendingFriendInvite by viewModel.pendingFriendInvite.collectAsState()
            val timerRemainingSec by viewModel.timerRemainingSec.collectAsState()
            val context = LocalContext.current

            // Sync status & navigation bar icon contrast with the app's light/dark theme toggle
            val isLightTheme = state.settings.theme == "light"
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = isLightTheme
                controller.isAppearanceLightNavigationBars = isLightTheme
            }

            // Sync screen wake lock with gym preference OR active Beastmaker finger session
            val keepScreenOn = state.settings.wakeLock || activeModal == "hangboard"
            LaunchedEffect(keepScreenOn) {
                if (keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            // Prompt notification permission once onboarded for rest timer alerts
            LaunchedEffect(state.athlete.onboarded) {
                if (state.athlete.onboarded &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    requestNotifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            val phase = state.activeSession?.phase ?: "briefing"
            // System Back gesture exits active workout to Today overview instead of abruptly exiting the app
            BackHandler(enabled = activeModal == null && state.athlete.onboarded && (phase == "active" || phase == "resting")) {
                viewModel.pauseBackToOverview()
            }

            WeightsTheme(themeMode = state.settings.theme) {
                val c = LocalDeckColors.current
                Surface(modifier = Modifier.fillMaxSize(), color = c.bg) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        if (loaded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .widthIn(max = 540.dp)
                                    .statusBarsPadding()
                                    .navigationBarsPadding(),
                            ) {
                                DeckTopChrome(
                                    state = state,
                                    liveHr = liveHr,
                                    onBackToOverview = { viewModel.pauseBackToOverview() },
                                    onQuickConnectWatch = { ensureBlePermissionsAndRun("watch_quick") },
                                    onOpenWearable = { viewModel.openModal("wearable") },
                                    onOpenProgress = { viewModel.openModal("progress") },
                                    onOpenSettings = { viewModel.openModal("settings") },
                                )

                                when {
                                    !state.athlete.onboarded -> {
                                        val canCancelWizard = state.athlete.lifts.values.any { it.calibrated } ||
                                            state.history.count { it.id != "hist_seed_1" } > 0
                                        OnboardingStage(
                                            state = state,
                                            onStartGoogleRestore = {
                                                val url = viewModel.buildCloudOAuthUrl()
                                                launchBrowserOrCustomTab(context, url)
                                            },
                                            onCancel = if (canCancelWizard) ({ viewModel.cancelOnboarding() }) else null,
                                            onComplete = { name, bw, age, goals, focus, climber, cardio, days, mins, exp ->
                                                viewModel.completeOnboarding(name, bw, age, goals, focus, climber, cardio, days, mins, exp)
                                            },
                                        )
                                    }
                                    phase == "summary" -> {
                                        SummaryStage(
                                            state = state,
                                            onExtend = { viewModel.openModal("extend") },
                                            onSaveFinish = { viewModel.saveAndFinishWorkout() },
                                            onEditSet = { stepIdx, setIdx, weightKg, reps ->
                                                viewModel.editRecordedSet(stepIdx, setIdx, weightKg, reps, applyWeightToRemaining = false)
                                            },
                                            onUnlogSet = { stepIdx, setIdx ->
                                                viewModel.unlogRecordedSet(stepIdx, setIdx)
                                            },
                                        )
                                    }
                                    phase == "active" || phase == "resting" -> {
                                        ActiveDeckStage(
                                            state = state,
                                            timerRemainingSec = timerRemainingSec,
                                            viewModel = viewModel,
                                        )
                                    }
                                    else -> {
                                        BriefingStage(state = state, viewModel = viewModel)
                                    }
                                }
                            }
                        }

                        // Full-screen Beastmaker 2000 Landscape & Portrait Cockpit (outside 540dp column & bottom sheet)
                        if (activeModal == "hangboard") {
                            HangboardCoachScreen(
                                fromSettings = modalFromSettings,
                                state = state,
                                viewModel = viewModel,
                                onRequestBlePermissionAndConnect = { ensureBlePermissionsAndRun("motherboard") },
                            )
                        }

                        // Full-screen Progress, VO2max & AI Training Plan Review Screen
                        if (activeModal == "progress") {
                            ProgressScreen(
                                fromSettings = modalFromSettings,
                                state = state,
                                viewModel = viewModel,
                                onRequestHealthConnect = { launchHealthConnectFlow() },
                            )
                        }

                        // Full-screen Standalone Zone 2 & RHR Builder Cockpit
                        if (activeModal == "zone2") {
                            Zone2CoachScreen(
                                state = state,
                                viewModel = viewModel,
                                onRequestBleWatchConnect = { ensureBlePermissionsAndRun("watch") },
                            )
                        }

                        // Floating Top Toast Pill rendered in a non-focusable Popup so it stays visible above ModalBottomSheets
                        if (!toast.isNullOrBlank()) {
                            Popup(
                                alignment = Alignment.TopCenter,
                                properties = PopupProperties(focusable = false),
                            ) {
                                AnimatedVisibility(
                                    visible = true,
                                    enter = fadeIn(),
                                    exit = fadeOut(),
                                    modifier = Modifier
                                        .statusBarsPadding()
                                        .padding(top = 52.dp, start = 20.dp, end = 20.dp),
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = c.surface3,
                                        border = BorderStroke(1.dp, c.borderStrong),
                                        shadowElevation = 6.dp,
                                    ) {
                                        Text(
                                            text = toast.orEmpty(),
                                            color = c.text,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // Play In-App Flexible Update Downloaded Banner
                        if (updateReadyToInstall) {
                            Surface(
                                shape = CircleShape,
                                color = c.surface2,
                                border = BorderStroke(1.dp, c.success),
                                shadowElevation = 6.dp,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("App update downloaded", color = c.text, fontSize = 13.sp)
                                    TextButton(
                                        onClick = {
                                            updateReadyToInstall = false
                                            runCatching { appUpdateManager?.completeUpdate() }
                                        },
                                    ) {
                                        Text("Restart", color = c.success, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }
                        }

                        // Bottom-Sheet Modal Router (keyed per modal so stacked sheets get a fresh SheetState)
                        activeModal?.takeIf { it != "hangboard" && it != "progress" && it != "zone2" }?.let { modal ->
                            key(modal) {
                                WeightsModalRouter(
                                    modalName = modal,
                                    fromSettings = modalFromSettings,
                                    state = state,
                                    viewModel = viewModel,
                                    onRequestBleWatchConnect = { ensureBlePermissionsAndRun("watch") },
                                    onRequestHealthConnect = { launchHealthConnectFlow() },
                                    onOpenHealthConnectSettings = { openHealthConnectSettings() },
                                )
                            }
                        }

                        // Confirmation dialog for incoming deep-link friend invites (never silently auto-add)
                        pendingFriendInvite?.let { invite ->
                            AlertDialog(
                                onDismissRequest = { viewModel.dismissPendingFriendInvite() },
                                containerColor = c.surface1,
                                title = { Text("Add Gym Friend?", color = c.text, fontWeight = FontWeight.ExtraBold) },
                                text = {
                                    val emailLine = invite.email.takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()
                                    Text(
                                        text = "Add ${invite.name} as a gym partner?$emailLine\n\nLive workout telemetry is only shared when you turn Partner Mode ON.",
                                        color = c.textSecondary,
                                        fontSize = 13.sp,
                                    )
                                },
                                confirmButton = {
                                    TextButton(onClick = { viewModel.confirmPendingFriendInvite() }) {
                                        Text("Add Friend", color = c.accent, fontWeight = FontWeight.ExtraBold)
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { viewModel.dismissPendingFriendInvite() }) {
                                        Text("Ignore", color = c.textSecondary)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun launchHealthConnectFlow() {
        val status = viewModel.healthConnect.getSdkStatus()
        if (status == HealthConnectClient.SDK_AVAILABLE) {
            runCatching {
                requestHealthPerms.launch(HealthConnectManager.ALL_PERMISSIONS)
            }.onFailure {
                openHealthConnectSettings()
            }
        } else {
            openHealthConnectSettings()
        }
    }

    private fun openHealthConnectSettings() {
        runCatching {
            startActivity(viewModel.healthConnect.buildOpenOrInstallIntent())
        }.onFailure {
            viewModel.showToast("Open System Settings → Health Connect to manage permissions")
        }
    }

    private fun ensureBlePermissionsAndRun(target: String) {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = required.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            when (target) {
                "watch" -> viewModel.bleHr.startConnect(viewModel.state.value.wearable.deviceType)
                "watch_quick" -> viewModel.quickConnectWatchFromHeader()
                "motherboard" -> viewModel.motherboardBle.connect()
            }
        } else {
            pendingBleTarget = target
            requestBlePerms.launch(missing.toTypedArray())
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onAppForegrounded()
    }

    override fun onStop() {
        viewModel.onAppBackgrounded()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        checkPlayInAppUpdate(allowPrompt = false)
    }

    override fun onDestroy() {
        runCatching { appUpdateManager?.unregisterListener(installStateListener) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.dataString?.let { viewModel.onIncomingDeepLink(it) }
    }

    private fun checkPlayInAppUpdate(allowPrompt: Boolean) {
        val manager = appUpdateManager ?: return
        manager.appUpdateInfo.addOnSuccessListener { info ->
            if (info.installStatus() == InstallStatus.DOWNLOADED) {
                updateReadyToInstall = true
                return@addOnSuccessListener
            }
            if (allowPrompt &&
                !updatePromptedThisSession &&
                info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
                info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
            ) {
                updatePromptedThisSession = true
                runCatching {
                    manager.startUpdateFlowForResult(
                        info,
                        updateFlowLauncher,
                        AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build(),
                    )
                }
            }
        }
    }
}
