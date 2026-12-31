package com.tsuro.weights.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tsuro.weights.data.AiCoachPrefs
import com.tsuro.weights.data.GeminiCoachClient
import com.tsuro.weights.data.GeminiModelOption
import com.tsuro.weights.data.GoogleCloudSyncClient
import com.tsuro.weights.data.HealthConnectManager
import com.tsuro.weights.data.HealthConnectUiState
import com.tsuro.weights.data.LivePartnerSnapshot
import com.tsuro.weights.data.WeightsRepository
import com.tsuro.weights.domain.AiProgressReport
import com.tsuro.weights.domain.FloorCatalog
import com.tsuro.weights.domain.FormCoachEngine
import com.tsuro.weights.domain.HangboardEngine
import com.tsuro.weights.domain.HangboardInterval
import com.tsuro.weights.domain.PlanChangeProposal
import com.tsuro.weights.domain.PlannerEngine
import com.tsuro.weights.domain.ProgressAnalytics
import com.tsuro.weights.domain.SessionTweakEngine
import com.tsuro.weights.model.SessionTweaks
import com.tsuro.weights.domain.ScienceEngine
import com.tsuro.weights.hardware.BleHeartRateManager
import com.tsuro.weights.hardware.LiveHrSnapshot
import com.tsuro.weights.hardware.MotherboardBleManager
import com.tsuro.weights.hardware.MotherboardSnapshot
import com.tsuro.weights.hardware.SoundAndHaptics
import com.tsuro.weights.model.CardioHrPoint
import com.tsuro.weights.model.FloorOverride
import com.tsuro.weights.model.FormNote
import com.tsuro.weights.model.FriendEntry
import com.tsuro.weights.model.MetricTrendPoint
import com.tsuro.weights.model.OAuthTokenState
import com.tsuro.weights.model.TimedHrSample
import com.tsuro.weights.model.TimerState
import com.tsuro.weights.model.WeightsJson
import com.tsuro.weights.model.WeightsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.round
import kotlin.math.roundToInt

class WeightsViewModel(application: Application) : AndroidViewModel(application) {
    val repository = WeightsRepository.getInstance(application.applicationContext)
    val healthConnect = HealthConnectManager(application.applicationContext)
    val bleHr = BleHeartRateManager(application.applicationContext)
    val motherboardBle = MotherboardBleManager(application.applicationContext)
    val soundAndHaptics = SoundAndHaptics(application.applicationContext)

    private val _state = MutableStateFlow(repository.createDefaultWeightsState())
    val state: StateFlow<WeightsState> = _state.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val modalBackStack = ArrayDeque<String>()
    private val _activeModal = MutableStateFlow<String?>(null)
    val activeModal: StateFlow<String?> = _activeModal.asStateFlow()

    private val _modalFromSettings = MutableStateFlow(false)
    val modalFromSettings: StateFlow<Boolean> = _modalFromSettings.asStateFlow()

    private val _inspectedStepIndex = MutableStateFlow<Int?>(null)
    val inspectedStepIndex: StateFlow<Int?> = _inspectedStepIndex.asStateFlow()

    private val _inspectedTab = MutableStateFlow("setup")
    val inspectedTab: StateFlow<String> = _inspectedTab.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    private val _pendingFriendInvite = MutableStateFlow<FriendEntry?>(null)
    val pendingFriendInvite: StateFlow<FriendEntry?> = _pendingFriendInvite.asStateFlow()

    private val _healthSyncBusy = MutableStateFlow(false)
    private val _cloudSyncBusy = MutableStateFlow(false)
    val syncBusy: StateFlow<Boolean> = combine(_healthSyncBusy, _cloudSyncBusy) { h, c -> h || c }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val wipeGeneration = AtomicLong(0L)
    private val persistChannel = Channel<Triple<WeightsState, Boolean, Long>>(Channel.UNLIMITED)

    private val aiPrefs = AiCoachPrefs(application.applicationContext)
    private val geminiCoach = GeminiCoachClient()

    private val _coachBusy = MutableStateFlow(false)
    val coachBusy: StateFlow<Boolean> = _coachBusy.asStateFlow()

    /** Gemini key present? (key itself never leaves device-local prefs) */
    private val _aiKeySet = MutableStateFlow(aiPrefs.apiKey.isNotBlank())
    val aiKeySet: StateFlow<Boolean> = _aiKeySet.asStateFlow()

    private val _aiModel = MutableStateFlow(aiPrefs.model)
    val aiModel: StateFlow<String> = _aiModel.asStateFlow()

    private val _aiAvailableModels = MutableStateFlow<List<GeminiModelOption>>(emptyList())
    val aiAvailableModels: StateFlow<List<GeminiModelOption>> = _aiAvailableModels.asStateFlow()

    private val _aiModelsLoading = MutableStateFlow(false)
    val aiModelsLoading: StateFlow<Boolean> = _aiModelsLoading.asStateFlow()

    private val _aiModelsError = MutableStateFlow<String?>(null)
    val aiModelsError: StateFlow<String?> = _aiModelsError.asStateFlow()

    private val _timerRemainingSec = MutableStateFlow(0)
    val timerRemainingSec: StateFlow<Int> = _timerRemainingSec.asStateFlow()

    private val _healthConnectUi = MutableStateFlow(HealthConnectUiState())
    val healthConnectUi: StateFlow<HealthConnectUiState> = _healthConnectUi.asStateFlow()

    private val _partnerLiveSnapshots = MutableStateFlow<List<LivePartnerSnapshot>>(emptyList())
    val partnerLiveSnapshots: StateFlow<List<LivePartnerSnapshot>> = _partnerLiveSnapshots.asStateFlow()

    private val _progressReport = MutableStateFlow<AiProgressReport?>(null)
    val progressReport: StateFlow<AiProgressReport?> = _progressReport.asStateFlow()

    private val _progressReportBusy = MutableStateFlow(false)
    val progressReportBusy: StateFlow<Boolean> = _progressReportBusy.asStateFlow()

    private val _progressReportError = MutableStateFlow<String?>(null)
    val progressReportError: StateFlow<String?> = _progressReportError.asStateFlow()

    private val _appliedProposalIds = MutableStateFlow<Set<String>>(emptySet())
    val appliedProposalIds: StateFlow<Set<String>> = _appliedProposalIds.asStateFlow()

    val liveHr: StateFlow<LiveHrSnapshot> = bleHr.live
    val motherboard: StateFlow<MotherboardSnapshot> = motherboardBle.live

    var isAppForegrounded: Boolean = true
    private var toastJob: Job? = null
    private var aiModelsJob: Job? = null
    private var cloudSyncJob: Job? = null
    private var healthSyncJob: Job? = null
    private var coachJob: Job? = null
    private var partnerPollJob: Job? = null
    private var partnerPollInFlight: Boolean = false
    private var lastTickedSecond: Int = -1
    private var lastVo2SegmentKey: String = ""
    private var lastVo2SegTickSecond: Int = -1
    private var lastRecordedCardioSec: Int = -1
    private var lastPartnerPublishAtMs: Long = 0L
    private var lastPartnerPublishFailed: Boolean = false

    init {
        bleHr.isRestingProvider = {
            _state.value.timer.running && _state.value.timer.mode == "rest"
        }

        // Single serialized persistence worker so rapid taps / 1Hz telemetry never clobber newer state or post-wipe state
        viewModelScope.launch {
            for ((snapshot, touchUpdatedAt, gen) in persistChannel) {
                if (gen != wipeGeneration.get()) continue
                runCatching {
                    repository.persistState(snapshot, touchUpdatedAt = touchUpdatedAt)
                }
            }
        }

        viewModelScope.launch {
            val initial = repository.loadInitialState()
            _state.value = initial
            _loaded.value = true
            refreshTimerDisplay()
            refreshHealthConnectState(autoSyncIfStale = true)
            if (initial.friends.isNotEmpty()) {
                refreshPartnerSnapshots()
            }
            // Auto-pull cloud backup on boot if signed in with a non-expired token
            if (!WeightsRepository.isTokenExpired(initial.cloudSync.auth)) {
                syncCloudNow(silent = true)
            }
        }

        // Record deduplicated 1 Hz live BPM samples (with real timestamps) into active workout session
        viewModelScope.launch {
            var announcedConnectedDevice = ""
            var lastRecordedHrTs = 0L
            bleHr.live.collect { snap ->
                if (snap.status == "disconnected") {
                    announcedConnectedDevice = ""
                }
                if (snap.status == "connected") {
                    val targetType = when {
                        BleHeartRateManager.isLikelyGarminName(snap.deviceName) -> "garmin_venu_4s"
                        BleHeartRateManager.isLikelyFitbitName(snap.deviceName) -> "fitbit_air"
                        else -> null
                    }
                    if (targetType != null && _state.value.wearable.deviceType != targetType) {
                        val cur = _state.value
                        commit(cur.copy(wearable = cur.wearable.copy(deviceType = targetType)), touchUpdatedAt = false)
                    }
                }
                val bpm = snap.bpm ?: return@collect
                if (snap.status == "connected" && announcedConnectedDevice != snap.deviceName) {
                    announcedConnectedDevice = snap.deviceName
                    if (_activeModal.value == null) {
                        showToast("♥ ${snap.deviceName.ifBlank { "Watch" }} connected")
                    }
                }
                val sampleTs = System.currentTimeMillis()
                if (sampleTs - lastRecordedHrTs < 850L) return@collect
                val s = _state.value
                val sess = s.activeSession ?: return@collect
                if (sess.phase == "active" || sess.phase == "resting") {
                    lastRecordedHrTs = sampleTs
                    val samples = (sess.bpmSamples + bpm).takeLast(3600)
                    val timed = (sess.hrSamples + TimedHrSample(timestampMs = sampleTs, bpm = bpm)).takeLast(7200)
                    _state.value = s.copy(activeSession = sess.copy(bpmSamples = samples, hrSamples = timed))
                }
            }
        }

        // Drift-free 250ms wall-clock rest & cardio timer loop + asymmetric HR rest brake
        viewModelScope.launch {
            while (isActive) {
                delay(250L)
                tickWallClockTimer()
            }
        }

        // Partner sync poll (4s during Partner Mode, 6s on briefing/modal) + 20s heartbeat & retry on failed publish
        viewModelScope.launch {
            while (isActive) {
                val intervalMs = if (_state.value.partner.enabled) 4_000L else 6_000L
                delay(intervalMs)
                val cur = _state.value
                val phase = cur.activeSession?.phase
                val shouldPoll = isAppForegrounded &&
                    cur.friends.isNotEmpty() &&
                    (cur.partner.enabled || _activeModal.value == "partner" || phase == "briefing")
                if (shouldPoll) {
                    refreshPartnerSnapshots()
                }
                val now = System.currentTimeMillis()
                val shouldHeartbeat = isAppForegrounded &&
                    cur.partner.enabled &&
                    cur.friends.isNotEmpty() &&
                    (phase == "active" || phase == "resting") &&
                    (lastPartnerPublishFailed || now - lastPartnerPublishAtMs >= 20_000L)
                if (shouldHeartbeat) {
                    broadcastPartnerSnapshot(cur)
                }
            }
        }
    }

    fun buildCloudOAuthUrl(
        loginHint: String = "",
        selectAccount: Boolean = false,
        forceConsent: Boolean = false,
    ): String {
        val (url, nonce) = GoogleCloudSyncClient.buildCloudOAuthUrlWithState(
            clientId = _state.value.wearable.googleHealthClientId,
            loginHint = loginHint,
            selectAccount = selectAccount,
            forceConsent = forceConsent,
        )
        repository.savePendingOAuthState(nonce)
        return url
    }

    fun showToast(message: String) {
        if (message.isBlank()) return
        toastJob?.cancel()
        _toast.value = message
        toastJob = viewModelScope.launch {
            delay(2600L)
            _toast.value = null
        }
    }

    fun quickConnectWatchFromHeader() {
        bleHr.startConnect(
            preferredDeviceType = _state.value.wearable.deviceType,
            onFailed = { openModal("wearable") },
        )
    }

    fun openModal(name: String, fromSettings: Boolean = false, stepIndex: Int? = null, initialTab: String = "setup") {
        val current = _activeModal.value
        if (current != null && current != name) {
            if (fromSettings || current == "progress" || current == "settings" || current == "checkin" || current == "tweak") {
                if (modalBackStack.lastOrNull() != current) {
                    modalBackStack.addLast(current)
                }
            } else {
                modalBackStack.clear()
            }
        } else if (current == null) {
            modalBackStack.clear()
        }
        _modalFromSettings.value = modalBackStack.lastOrNull() == "settings" || fromSettings
        if (stepIndex != null) _inspectedStepIndex.value = stepIndex
        _inspectedTab.value = initialTab
        _activeModal.value = name
        if (name == "wearable") {
            bleHr.seedKnownDevicesIfPermitted(_state.value.wearable.deviceType)
            refreshHealthConnectState(autoSyncIfStale = false)
        } else if (name == "partner") {
            refreshPartnerSnapshots()
        } else if (name == "settings" && aiPrefs.apiKey.isNotBlank() && _aiAvailableModels.value.isEmpty() && !_aiModelsLoading.value) {
            fetchAvailableAiModels()
        }
    }

    fun closeModal() {
        val previous = if (modalBackStack.isNotEmpty()) modalBackStack.removeLast() else null
        if (previous != null) {
            _modalFromSettings.value = modalBackStack.lastOrNull() == "settings"
            _activeModal.value = previous
        } else if (_modalFromSettings.value && _activeModal.value != "settings") {
            _modalFromSettings.value = false
            _activeModal.value = "settings"
        } else {
            _modalFromSettings.value = false
            _activeModal.value = null
        }
    }

    fun dismissAllModals() {
        modalBackStack.clear()
        _modalFromSettings.value = false
        _activeModal.value = null
    }

    fun onAppForegrounded() {
        isAppForegrounded = true
        soundAndHaptics.cancelRestNotification()
        refreshTimerDisplay()
        if (_loaded.value) {
            refreshHealthConnectState(autoSyncIfStale = true)
            if (_state.value.friends.isNotEmpty()) {
                refreshPartnerSnapshots()
                if (_state.value.partner.enabled && _state.value.activeSession?.phase in setOf("active", "resting")) {
                    broadcastPartnerSnapshot(_state.value)
                }
            }
        }
    }

    fun onAppBackgrounded() {
        isAppForegrounded = false
    }

    private fun commit(next: WeightsState, touchUpdatedAt: Boolean = true) {
        val now = System.currentTimeMillis()
        val gen = wipeGeneration.get()
        val seq = maxOf(_state.value.localMutationSeq, next.localMutationSeq) + 1L
        val stamped = next.copy(
            updatedAt = if (touchUpdatedAt) now else next.updatedAt,
            localMutationSeq = seq,
        )
        _state.value = stamped
        persistChannel.trySend(Triple(stamped, touchUpdatedAt, gen))
    }

    private fun refreshTimerDisplay() {
        val t = _state.value.timer
        if (!t.running) {
            _timerRemainingSec.value = 0
            return
        }
        val remMs = if (t.paused) {
            t.pausedRemainingMs ?: 0L
        } else {
            max(0L, (t.endTime ?: 0L) - System.currentTimeMillis())
        }
        _timerRemainingSec.value = ceil(remMs / 1000.0).toInt()
    }

    private fun tickWallClockTimer() {
        val s = _state.value
        val t = s.timer
        if (!t.running || t.paused) return
        val now = System.currentTimeMillis()
        val end = t.endTime ?: return
        val signedRemMs = end - now
        val signedRemSec = ceil(signedRemMs / 1000.0).toInt()
        val remMs = max(0L, signedRemMs)
        val remSec = ceil(remMs / 1000.0).toInt()
        _timerRemainingSec.value = remSec

        if (remSec in 1..3 && remSec != lastTickedSecond) {
            lastTickedSecond = remSec
            soundAndHaptics.playCountdownTick(s.settings.sound)
        }

        var workingState = s

        // 1 Hz Cardio / VO2max HR Trace Recording & 4x3m Interval Transition Chimes
        if (t.mode == "cardio" || t.mode == "warmup") {
            val sess = workingState.activeSession
            val stepIdx = sess?.currentStepIndex ?: -1
            val activeStep = sess?.steps?.getOrNull(stepIdx)
            if (sess != null && activeStep != null && (activeStep.type == "cardio" || activeStep.type == "warmup")) {
                val totalDur = max(60, t.durationSec)
                val elapsedSec = (totalDur - remSec).coerceIn(0, totalDur)
                val liveBpm = bleHr.live.value.bpm

                if (elapsedSec != lastRecordedCardioSec) {
                    lastRecordedCardioSec = elapsedSec
                    if (liveBpm != null && liveBpm in 38..225) {
                        val prevTrace = activeStep.cardioHrTrace
                        val nextTrace = if (prevTrace.isNotEmpty() && prevTrace.last().sec >= elapsedSec) {
                            prevTrace.dropLast(1) + CardioHrPoint(sec = elapsedSec, bpm = liveBpm)
                        } else {
                            (prevTrace + CardioHrPoint(sec = elapsedSec, bpm = liveBpm)).takeLast(1800)
                        }
                        val nextSteps = sess.steps.toMutableList().also {
                            it[stepIdx] = activeStep.copy(cardioHrTrace = nextTrace)
                        }
                        workingState = workingState.copy(activeSession = sess.copy(steps = nextSteps))
                        if (remMs > 0L) {
                            if (elapsedSec % 15 == 0) {
                                commit(workingState, touchUpdatedAt = false)
                            } else {
                                _state.value = workingState
                            }
                        }
                    }
                }

                if (activeStep.cardioMode == "vo2_4x3" && remSec > 0) {
                    val rhr = workingState.athlete.todayRhr.takeIf { it in 38..105 }
                        ?: workingState.athlete.baselineRhr.coerceIn(40, 100)
                    val tl = ScienceEngine.buildCardioTimeline(
                        cardioMode = activeStep.cardioMode,
                        totalDurationSec = totalDur,
                        elapsedSec = elapsedSec,
                        restingHr = rhr,
                        maxHr = workingState.athlete.maxHr,
                    )
                    if (tl.remainingInSegmentSec in 1..3 && remSec > 3 && tl.remainingInSegmentSec != lastVo2SegTickSecond) {
                        lastVo2SegTickSecond = tl.remainingInSegmentSec
                        soundAndHaptics.playCountdownTick(workingState.settings.sound)
                    } else if (tl.remainingInSegmentSec > 3) {
                        lastVo2SegTickSecond = -1
                    }

                    val segKey = "${activeStep.id}:${tl.currentSegment.index}"
                    if (lastVo2SegmentKey.isEmpty()) {
                        lastVo2SegmentKey = segKey
                    } else if (lastVo2SegmentKey != segKey) {
                        val sameStep = lastVo2SegmentKey.startsWith("${activeStep.id}:")
                        lastVo2SegmentKey = segKey
                        lastVo2SegTickSecond = -1
                        if (sameStep) {
                            if (tl.currentSegment.kind == "work") {
                                soundAndHaptics.playGripSwitchAlert(workingState.settings.sound)
                                showToast("🔥 ${tl.currentSegment.label}")
                            } else {
                                soundAndHaptics.playRestComplete(
                                    soundEnabled = workingState.settings.sound,
                                    stationTitle = tl.currentSegment.label,
                                    showBackgroundAlert = !isAppForegrounded,
                                )
                                showToast("💨 ${tl.currentSegment.label}")
                            }
                        }
                    }
                }
            }
        }

        // Asymmetric HR Rest Brake near timer completion (skip if returning from background long after expiry or during L→R switch)
        if (t.mode == "rest" && signedRemSec in -3..1 && t.label != "Switch sides") {
            val elapsedSec = (((now - (t.startedAt ?: now)) / 1000.0).roundToInt()).coerceAtLeast(0)
            val (shouldExtend, reason) = ScienceEngine.evaluateHrRestBrake(
                liveBpm = bleHr.live.value.bpm,
                elapsedRestSec = elapsedSec,
                remainingRestSec = remSec,
                hrExtensions = t.hrExtensions,
                restingHr = workingState.athlete.baselineRhr,
                maxHr = workingState.athlete.maxHr,
                autoExtendEnabled = workingState.settings.hrAutoExtendRest,
            )
            if (shouldExtend) {
                lastTickedSecond = -1
                val extended = t.copy(
                    durationSec = t.durationSec + 15,
                    endTime = now + 15_000L,
                    hrExtensions = t.hrExtensions + 1,
                    hrReason = reason,
                )
                commit(workingState.copy(timer = extended), touchUpdatedAt = false)
                showToast(reason)
                return
            }
        }

        if (remMs <= 0L && !t.notifiedComplete) {
            lastTickedSecond = -1
            lastVo2SegmentKey = ""
            lastVo2SegTickSecond = -1
            lastRecordedCardioSec = -1
            val activeStep = workingState.activeSession?.steps?.getOrNull(workingState.activeSession.currentStepIndex)
            soundAndHaptics.playRestComplete(
                soundEnabled = workingState.settings.sound,
                stationTitle = activeStep?.stationName ?: "Next Set Ready",
                showBackgroundAlert = !isAppForegrounded,
            )
            if (t.mode == "rest") {
                val cleared = TimerState(running = false)
                val nextSession = workingState.activeSession?.copy(phase = "active")
                val next = workingState.copy(timer = cleared, activeSession = nextSession)
                commit(next, touchUpdatedAt = false)
                if (next.partner.enabled) broadcastPartnerSnapshot(next)
            } else {
                // Warm-up or Cardio timer hit 0:00 -> keep complete state visible until user taps Next Station
                val finishedTimer = t.copy(running = false, notifiedComplete = true)
                commit(workingState.copy(timer = finishedTimer), touchUpdatedAt = false)
            }
        }
    }

    // =========================================================================
    // Onboarding & Profile
    // =========================================================================

    fun completeOnboarding(
        name: String,
        bodyweightKg: Double,
        age: Int,
        goals: List<String>,
        focusAreas: List<String>,
        climberMode: Boolean,
        cardioGoal: String,
        daysPerWeek: Int,
        targetMinutes: Int,
        experience: String,
    ) {
        val cleanGoals = goals.filter { ScienceEngine.GOAL_PROFILES.containsKey(it) }.ifEmpty { listOf("max_strength") }
        val primaryGoal = ScienceEngine.derivePrimaryGoalId(cleanGoals)
        val maxHr = ScienceEngine.estimateMaxHrFromAge(age)
        val cur = _state.value
        val freshLifts = ScienceEngine.buildPersonalizedInitialLifts(bodyweightKg, experience)
        // Preserve already-calibrated real lift history if re-running setup wizard on an existing profile
        val preservedCalibrated = cur.athlete.lifts.filterValues { it.calibrated }
        val mergedLifts = freshLifts + preservedCalibrated
        val updatedAthlete = cur.athlete.copy(
            onboarded = true,
            name = name.trim().ifBlank { "Athlete" },
            bodyweightKg = bodyweightKg.coerceIn(35.0, 180.0),
            age = age.coerceIn(14, 90),
            experience = experience,
            goal = primaryGoal,
            goals = cleanGoals,
            climberMode = climberMode,
            cardioGoal = cardioGoal,
            focusAreas = focusAreas,
            daysPerWeek = daysPerWeek.coerceIn(2, 6),
            targetMinutes = targetMinutes.coerceIn(25, 90),
            maxHr = maxHr,
            fingerTraining = HangboardEngine.normalizeFingerTraining(cur.athlete.fingerTraining, bodyweightKg),
            lifts = mergedLifts,
        )
        val interim = cur.copy(
            athlete = updatedAthlete,
            wearable = cur.wearable.copy(maxHr = maxHr),
        )
        val session = PlannerEngine.createDynamicSession(interim)
        commit(interim.copy(activeSession = session))
        showToast("Program calibrated for ${updatedAthlete.name}")
    }

    fun cancelOnboarding() {
        val cur = _state.value
        commit(cur.copy(athlete = cur.athlete.copy(onboarded = true)), touchUpdatedAt = false)
    }

    fun updateProgramAndProfile(
        name: String,
        bodyweightKg: Double,
        age: Int,
        goals: List<String>,
        focusAreas: List<String>,
        climberMode: Boolean,
        cardioGoal: String,
        daysPerWeek: Int,
        targetMinutes: Int,
        mesoWeek: Int,
        inSeasonNeuralOnly: Boolean,
        todayRhr: Int,
        todayHrv: Double?,
        favoriteStationIds: List<String>? = null,
    ) {
        val cur = _state.value
        val cleanGoals = goals.filter { ScienceEngine.GOAL_PROFILES.containsKey(it) }.ifEmpty { listOf("max_strength") }
        val cleanFavs = (favoriteStationIds ?: cur.athlete.favoriteStationIds)
            .distinct()
            .filter { id -> FloorCatalog.getMachineById(id)?.let { it.loadType != "cardio" } == true }
        val nextAth = cur.athlete.copy(
            name = name.trim().ifBlank { cur.athlete.name },
            bodyweightKg = bodyweightKg.coerceIn(35.0, 180.0),
            age = age.coerceIn(14, 90),
            goal = ScienceEngine.derivePrimaryGoalId(cleanGoals),
            goals = cleanGoals,
            climberMode = climberMode,
            cardioGoal = cardioGoal,
            focusAreas = focusAreas,
            favoriteStationIds = cleanFavs,
            daysPerWeek = daysPerWeek.coerceIn(2, 6),
            targetMinutes = targetMinutes.coerceIn(25, 90),
            inSeasonNeuralOnly = inSeasonNeuralOnly,
            todayRhr = todayRhr.coerceIn(35, 115),
            todayHrv = todayHrv,
            mesocycle = cur.athlete.mesocycle.copy(week = mesoWeek.coerceAtLeast(1)),
        )
        var nextState = cur.copy(athlete = nextAth)
        val sess = nextState.activeSession
        if (sess == null || (sess.phase == "briefing" && sess.startedAt == null)) {
            nextState = regenerateBriefingKeepingTweaks(nextState)
        }
        commit(nextState)
        closeModal()
        showToast("Updated training program")
    }

    fun toggleFavoriteMachine(machineId: String) {
        val machine = FloorCatalog.getMachineById(machineId) ?: return
        if (machine.loadType == "cardio") return
        val cur = _state.value
        val existing = cur.athlete.favoriteStationIds
        val added = machine.id !in existing
        val updatedFavs = if (added) (existing + machine.id).distinct() else existing.filterNot { it == machine.id }
        var nextState = cur.copy(athlete = cur.athlete.copy(favoriteStationIds = updatedFavs))
        val sess = nextState.activeSession
        if (sess == null || (sess.phase == "briefing" && sess.startedAt == null)) {
            nextState = regenerateBriefingKeepingTweaks(nextState)
        }
        commit(nextState)
        showToast(
            if (added) "★ Favorited ${machine.shortName} · will rotate into matching workouts"
            else "Removed ${machine.shortName} from favorites",
        )
    }

    fun rerunOnboardingWizard() {
        val cur = _state.value
        dismissAllModals()
        commit(cur.copy(athlete = cur.athlete.copy(onboarded = false)))
    }

    // =========================================================================
    // Briefing & Active Station Deck Flow
    // =========================================================================

    fun startOrResumeWorkout() {
        val cur = _state.value
        val sess = cur.activeSession ?: PlannerEngine.createDynamicSession(cur)
        val now = System.currentTimeMillis()
        val nextPhase = if (cur.timer.running && cur.timer.mode == "rest") "resting" else "active"
        val next = cur.copy(
            activeSession = sess.copy(
                startedAt = sess.startedAt ?: now,
                phase = nextPhase,
            ),
        )
        commit(next)
        broadcastPartnerSnapshot(next)
    }

    fun skipDeloadWeek(startImmediately: Boolean = false) {
        val cur = _state.value
        val curMeso = ScienceEngine.getMesocyclePhase(cur.athlete)
        if (!curMeso.deload) return
        val nextWeek = cur.athlete.mesocycle.week + 1
        val nextPhase = ScienceEngine.getMesocyclePhase(cur.athlete, nextWeek)
        val now = System.currentTimeMillis()
        val updatedAth = cur.athlete.copy(
            mesocycle = cur.athlete.mesocycle.copy(week = nextWeek, sessionInWeek = 1),
        )
        val base = cur.copy(athlete = updatedAth)
        val existingTweaks = cur.activeSession?.tweaks ?: SessionTweaks()
        val rebuilt = PlannerEngine.rebuildPreservingProgress(base, existingTweaks, nowMs = now)
        val finalSession = if (startImmediately && rebuilt.phase == "briefing") {
            rebuilt.copy(phase = "active", startedAt = rebuilt.startedAt ?: now)
        } else {
            rebuilt
        }
        val next = base.copy(activeSession = finalSession)
        dismissAllModals()
        commit(next)
        if (next.partner.enabled) broadcastPartnerSnapshot(next)
        showToast("Skipped deload → ${nextPhase.name}")
    }

    fun applyPreWorkoutCheckin(
        skipDeload: Boolean,
        durationMin: Int?,
        energyMode: String, // "normal" | "tired" | "strong"
        cardioChoice: String, // "auto" | "zone2" | "vo2_4x3" | "skip"
        avoidJoints: List<String>,
        partnerSnap: LivePartnerSnapshot? = null,
        partnerSyncMode: String = "none", // "none" | "fit_time" | "partner_sets" | "fixed_2" | "fixed_3" | "fixed_4"
        startImmediately: Boolean = true,
    ) {
        val cur = _state.value
        val now = System.currentTimeMillis()
        var working = cur

        val curMeso = ScienceEngine.getMesocyclePhase(working.athlete)
        if (skipDeload && curMeso.deload) {
            val nextWeek = working.athlete.mesocycle.week + 1
            working = working.copy(
                athlete = working.athlete.copy(
                    mesocycle = working.athlete.mesocycle.copy(week = nextWeek, sessionInWeek = 1),
                ),
            )
        }

        val nextSession = if (partnerSnap != null && partnerSyncMode != "none") {
            val fixedSets = when (partnerSyncMode) {
                "fixed_2" -> 2
                "fixed_3" -> 3
                "fixed_4" -> 4
                else -> null
            }
            val matchPartnerSets = partnerSyncMode == "partner_sets"
            val sharedMaxMin = if (matchPartnerSets) partnerSnap.sharedTimeMin else durationMin
            val isNewSharedPace = !matchPartnerSets || fixedSets != null
            val targetPlanVersion = if (isNewSharedPace) {
                max(now, partnerSnap.planVersion + 1L)
            } else {
                partnerSnap.planVersion.takeIf { it > 0L } ?: now
            }
            val targetPlanOrigin = if (isNewSharedPace) working.partnerSync.deviceId else partnerSnap.planOrigin
            val targetPlanNote = if (isNewSharedPace) {
                fixedSets?.let { "Set $it sets/lift together" } ?: "Set ${sharedMaxMin ?: durationMin}m shared pace"
            } else {
                partnerSnap.planChangeNote
            }
            working = working.copy(
                partner = working.partner.copy(
                    enabled = true,
                    name = partnerSnap.friendName,
                    pairSecret = partnerSnap.pairSecret,
                    syncedPlanVersion = targetPlanVersion,
                ),
            )
            val basePartnerSess = PlannerEngine.buildSyncedPartnerSession(
                state = working,
                partnerName = partnerSnap.friendName,
                pairSecret = partnerSnap.pairSecret,
                partnerSplitId = partnerSnap.splitId,
                partnerSplitName = partnerSnap.splitName,
                partnerStationIds = partnerSnap.planStationIds.ifEmpty { working.activeSession?.steps?.map { it.stationId }.orEmpty() },
                partnerSetCounts = partnerSnap.planSetCounts,
                sharedMaxMinutes = sharedMaxMin,
                fixedSetsPerLift = fixedSets,
                matchPartnerSets = matchPartnerSets,
                partnerCardioMode = if (cardioChoice in setOf("zone2", "vo2_4x3")) cardioChoice else partnerSnap.cardioMode,
                partnerCardioMin = partnerSnap.cardioMin,
                partnerPlanVersion = targetPlanVersion,
                partnerPlanOrigin = targetPlanOrigin,
                partnerPlanChangeNote = targetPlanNote,
                nowMs = now,
            )
            // Apply athlete-specific check-in tweaks (joint protection, energy load adjustment, skip cardio) on top of partner sync
            val cleanJoints = avoidJoints.distinct()
            var adjustedState = working.copy(
                activeSession = basePartnerSess.copy(
                    tweaks = basePartnerSess.tweaks.copy(
                        tired = energyMode == "tired",
                        feelStrong = energyMode == "strong",
                        skipCardio = cardioChoice == "skip",
                        cardioMode = cardioChoice.takeIf { it in setOf("zone2", "vo2_4x3") },
                        avoidJoints = cleanJoints,
                    ),
                ),
            )
            if (cleanJoints.isNotEmpty()) {
                val activePains = (PlannerEngine.activePainJoints(adjustedState.athlete, now) + cleanJoints).toSet()
                val curSteps = adjustedState.activeSession?.steps.orEmpty()
                curSteps.forEachIndexed { idx, step ->
                    if (!step.done && step.type == "lift") {
                        val m = FloorCatalog.getMachineById(step.stationId)
                        if (m != null && !PlannerEngine.isJointSafe(m, activePains)) {
                            val used = adjustedState.activeSession?.steps?.map { it.stationId }?.toSet().orEmpty()
                            val alt = PlannerEngine.findSafeAlternative(m, used, activePains)
                            if (alt != null) {
                                adjustedState = PlannerEngine.swapStepToMachine(adjustedState, idx, alt.id)
                            }
                        }
                    }
                }
            }
            var adjustedSess = adjustedState.activeSession ?: basePartnerSess
            if (cardioChoice == "skip") {
                val noCardio = adjustedSess.steps.filterNot { it.type == "cardio" && !it.done }
                if (noCardio.size != adjustedSess.steps.size && noCardio.isNotEmpty()) {
                    adjustedSess = adjustedSess.copy(
                        steps = noCardio,
                        currentStepIndex = adjustedSess.currentStepIndex.coerceIn(0, noCardio.lastIndex),
                        estimatedMin = (PlannerEngine.estimateSessionSeconds(noCardio) / 60.0).roundToInt(),
                    )
                }
            }
            if (energyMode == "tired" || energyMode == "strong") {
                val deltaStep = if (energyMode == "tired") -1 else 1
                val nudgedSteps = adjustedSess.steps.map { step ->
                    if (step.done || step.type != "lift") step
                    else {
                        val m = FloorCatalog.getMachineById(step.stationId)
                        if (m == null || m.loadType == "bodyweight") step
                        else step.copy(
                            sets = step.sets.map { s ->
                                if (s.done || s.kind != "work") s
                                else s.copy(weightKg = ScienceEngine.nudgeWeightKg(m, s.weightKg, deltaStep))
                            },
                        )
                    }
                }
                adjustedSess = adjustedSess.copy(steps = nudgedSteps)
            }
            adjustedSess
        } else {
            val before = working.activeSession ?: PlannerEngine.createDynamicSession(working, nowMs = now)
            val oldTw = before.tweaks
            val nextTw = oldTw.copy(
                durationMin = durationMin,
                tired = energyMode == "tired",
                feelStrong = energyMode == "strong",
                skipCardio = cardioChoice == "skip",
                cardioMode = when (cardioChoice) {
                    "zone2", "vo2_4x3" -> cardioChoice
                    else -> null
                },
                avoidJoints = avoidJoints.distinct(),
            )
            val needsRebuild = (skipDeload && curMeso.deload) || nextTw != oldTw
            if (needsRebuild) {
                PlannerEngine.rebuildPreservingProgress(working.copy(activeSession = before), nextTw, nowMs = now)
            } else {
                before
            }
        }

        val finalSession = if (startImmediately) {
            nextSession.copy(
                startedAt = nextSession.startedAt ?: now,
                phase = if (working.timer.running && working.timer.mode == "rest") "resting" else "active",
            )
        } else {
            nextSession
        }
        val next = working.copy(activeSession = finalSession)
        dismissAllModals()
        commit(next)
        broadcastPartnerSnapshot(next)
        if (!startImmediately) {
            showToast("Updated plan · ~${finalSession.estimatedMin} min")
        }
    }

    fun pauseBackToOverview() {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        val nextTimer = if (cur.timer.notifiedComplete) TimerState(running = false) else cur.timer
        commit(cur.copy(activeSession = sess.copy(phase = "briefing"), timer = nextTimer), touchUpdatedAt = false)
    }

    // =========================================================================
    // Session tweaks (persisted on the session, re-applied on every rebuild)
    // =========================================================================

    private fun applyTweaks(prefix: String? = null, transform: (SessionTweaks) -> SessionTweaks) {
        val cur = _state.value
        val before = cur.activeSession ?: PlannerEngine.createDynamicSession(cur)
        val base = cur.copy(activeSession = before)
        val nextTweaks = transform(before.tweaks)
        val rebuilt = PlannerEngine.rebuildPreservingProgress(base, nextTweaks)
        val diff = SessionTweakEngine.describeDiff(before, rebuilt)
        val next = stampSharedPlanEdit(
            state = base.copy(activeSession = rebuilt),
            note = prefix ?: diff,
            shareWithPartner = base.partner.enabled,
        )
        commit(next)
        if (next.partner.enabled) broadcastPartnerSnapshot(next)
        showToast(if (prefix != null) "$prefix · $diff" else diff)
    }

    /**
     * Rebuilds a not-yet-started briefing after non-user changes (Health Connect, profile, partner mode)
     * while keeping today's tweaks. Tweaks older than 6 h are considered yesterday's and dropped.
     */
    private fun regenerateBriefingKeepingTweaks(state: WeightsState): WeightsState {
        val sess = state.activeSession ?: return state.copy(activeSession = PlannerEngine.createDynamicSession(state))
        val now = System.currentTimeMillis()
        val fresh = now - sess.createdAt < 6 * 3_600_000L
        val tweaks = if (fresh) sess.tweaks else SessionTweaks()
        val rebuilt = PlannerEngine.rebuildPreservingProgress(state, tweaks, now)
        return state.copy(activeSession = if (fresh) rebuilt.copy(createdAt = sess.createdAt) else rebuilt)
    }

    fun setTweakDuration(minutes: Int) = applyTweaks("$minutes min") { it.copy(durationMin = minutes) }

    fun setTweakSplit(splitId: String?) = applyTweaks { it.copy(splitId = splitId) }

    fun toggleTired() = applyTweaks { t ->
        if (t.tired) t.copy(tired = false) else t.copy(tired = true, feelStrong = false)
    }

    fun toggleFeelStrong() = applyTweaks { t ->
        if (t.feelStrong) t.copy(feelStrong = false) else t.copy(feelStrong = true, tired = false)
    }

    fun toggleTweakJoint(jointId: String) = applyTweaks { t ->
        if (jointId in t.avoidJoints) t.copy(avoidJoints = t.avoidJoints - jointId) else t.copy(avoidJoints = t.avoidJoints + jointId)
    }

    /** choice: "auto" | "zone2" | "vo2_4x3" | "skip" */
    fun setCardioChoice(choice: String) = applyTweaks { t ->
        when (choice) {
            "skip" -> t.copy(skipCardio = true)
            "zone2", "vo2_4x3" -> t.copy(skipCardio = false, cardioMode = choice)
            else -> t.copy(skipCardio = false, cardioMode = null)
        }
    }

    fun addTweakStation(machineId: String) = applyTweaks { t ->
        t.copy(addedStationIds = (t.addedStationIds + machineId).distinct(), removedStationIds = t.removedStationIds - machineId)
    }

    fun toggleTweakFocusStation(machineId: String) {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        val existingIdx = sess.steps.indexOfFirst { it.stationId == machineId }
        val existing = sess.steps.getOrNull(existingIdx)
        val wasAdded = machineId in sess.tweaks.addedStationIds

        when {
            existing?.done == true -> {
                showToast("${existing.stationName} is already completed")
            }
            wasAdded -> {
                val label = FloorCatalog.getMachineById(machineId)?.shortName ?: machineId
                applyTweaks("Removed $label") { t ->
                    t.copy(
                        addedStationIds = t.addedStationIds - machineId,
                        customOrder = t.customOrder - machineId,
                    )
                }
            }
            existingIdx >= 0 -> {
                removeStepAt(existingIdx)
            }
            else -> {
                addTweakStation(machineId)
            }
        }
    }

    fun restoreTweakStation(machineId: String) {
        val cur = _state.value
        val mins = PlannerEngine.estimateStationMinutes(cur, machineId)
        applyTweaks { t ->
            t.copy(
                removedStationIds = t.removedStationIds - machineId,
                durationMin = t.durationMin?.let { (it + mins).coerceAtMost(PlannerEngine.MAX_SESSION_MIN) },
            )
        }
    }

    fun resetTweaks() = applyTweaks("Original plan") { SessionTweaks() }

    /**
     * ✕ on a station: remembered in tweaks (so rebuilds don't bring it back) and the time box shrinks by
     * that station's minutes, so the solver doesn't silently backfill it with something else.
     */
    fun removeStepAt(index: Int) {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        val step = sess.steps.getOrNull(index) ?: return
        if (step.done || step.type == "warmup") return
        val stepMin = (PlannerEngine.estimateSessionSeconds(listOf(step)) / 60.0).roundToInt()
        val chosen = sess.tweaks.durationMin ?: cur.athlete.targetMinutes
        val baseShrink = if (sess.tweaks.tired) (stepMin / PlannerEngine.TIRED_DURATION_FACTOR).roundToInt() else stepMin
        val nextDuration = (chosen - baseShrink).coerceAtLeast(PlannerEngine.MIN_SESSION_MIN)
        applyTweaks("Removed ${FloorCatalog.getMachineById(step.stationId)?.shortName ?: step.stationName}") { t ->
            if (step.type == "cardio") {
                t.copy(skipCardio = true, durationMin = nextDuration)
            } else {
                t.copy(
                    removedStationIds = (t.removedStationIds + step.stationId).distinct(),
                    addedStationIds = t.addedStationIds - step.stationId,
                    durationMin = nextDuration,
                )
            }
        }
    }

    /** Kept for older call sites: free-text feedback through the coach. */
    fun applyPreWorkoutFeeling(feedbackText: String) = askCoach(feedbackText)

    fun askCoach(text: String) {
        val note = text.trim()
        if (note.isEmpty() || _coachBusy.value) return
        coachJob = viewModelScope.launch {
            _coachBusy.value = true
            try {
                val snapshot = _state.value
                val snapSess = snapshot.activeSession ?: PlannerEngine.createDynamicSession(snapshot)
                val snapBase = snapshot.copy(activeSession = snapSess)
                val key = aiPrefs.apiKey
                var fallbackReason: String? = null
                val plan = if (key.isNotBlank()) {
                    runCatching {
                        geminiCoach.interpret(key, aiPrefs.model, note, SessionTweakEngine.buildCoachContext(snapBase))
                    }.getOrElse { err ->
                        if (err is CancellationException) throw err
                        fallbackReason = err.message ?: "Gemini unavailable"
                        SessionTweakEngine.parseFeedbackLocally(note, snapBase)
                    }
                } else {
                    SessionTweakEngine.parseFeedbackLocally(note, snapBase)
                }
                val reply = buildString {
                    append(plan.reply.ifBlank { "Updated today's plan." })
                    fallbackReason?.let { append(" (Offline parser used: $it)") }
                }

                // Re-read state: the user may have tapped other tweaks during the network call.
                val latest = _state.value
                val before = latest.activeSession ?: snapSess
                val base = latest.copy(activeSession = before)
                if (!plan.understood) {
                    commit(base.copy(activeSession = before.copy(tweaks = before.tweaks.copy(coachReply = reply))))
                    return@launch
                }
                val nextTweaks = SessionTweakEngine.applyPlan(before.tweaks, plan).copy(coachReply = reply)
                val rebuilt = PlannerEngine.rebuildPreservingProgress(base, nextTweaks)
                val diff = SessionTweakEngine.describeDiff(before, rebuilt)
                val next = stampSharedPlanEdit(
                    state = base.copy(activeSession = rebuilt.copy(feedbackNote = note)),
                    note = diff,
                    shareWithPartner = base.partner.enabled,
                )
                commit(next)
                if (next.partner.enabled) broadcastPartnerSnapshot(next)
                showToast(diff)
            } finally {
                _coachBusy.value = false
            }
        }
    }

    fun fetchAvailableAiModels(overrideKey: String? = null) {
        val key = overrideKey?.trim()?.takeIf { it.isNotBlank() } ?: aiPrefs.apiKey
        if (key.isBlank()) {
            _aiModelsError.value = "Enter or save a Gemini API key first"
            return
        }
        aiModelsJob?.cancel()
        val job = viewModelScope.launch {
            _aiModelsLoading.value = true
            _aiModelsError.value = null
            try {
                val models = geminiCoach.listModels(key)
                _aiAvailableModels.value = models
                if (models.isEmpty()) {
                    _aiModelsError.value = "No generateContent models returned for this key"
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                _aiModelsError.value = err.message ?: "Could not load models"
            } finally {
                if (aiModelsJob == coroutineContext[Job]) {
                    _aiModelsLoading.value = false
                }
            }
        }
        aiModelsJob = job
    }

    fun selectAiModel(modelId: String) {
        val cleaned = modelId.trim().removePrefix("models/")
        if (cleaned.isBlank()) return
        aiPrefs.model = cleaned
        _aiModel.value = aiPrefs.model
        showToast("Gemini model: ${aiPrefs.model}")
    }

    fun saveAiSettings(apiKey: String?, model: String) {
        val hadKey = aiPrefs.apiKey
        if (apiKey != null) aiPrefs.apiKey = apiKey
        aiPrefs.model = model.trim().removePrefix("models/")
        _aiKeySet.value = aiPrefs.apiKey.isNotBlank()
        _aiModel.value = aiPrefs.model
        showToast(if (_aiKeySet.value) "Gemini coach ready (${aiPrefs.model})" else "Saved · coach uses the offline parser")
        if (apiKey != null && apiKey.isNotBlank() && (apiKey.trim() != hadKey || _aiAvailableModels.value.isEmpty())) {
            fetchAvailableAiModels(apiKey)
        }
    }

    fun clearAiKey() {
        aiModelsJob?.cancel()
        aiPrefs.apiKey = ""
        _aiKeySet.value = false
        _aiAvailableModels.value = emptyList()
        _aiModelsError.value = null
        _aiModelsLoading.value = false
        showToast("Removed Gemini API key from this device")
    }

    fun jumpToStep(index: Int) {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        if (index !in sess.steps.indices) return
        dismissAllModals()
        val next = cur.copy(
            timer = TimerState(running = false),
            activeSession = sess.copy(
                currentStepIndex = index,
                startedAt = sess.startedAt ?: System.currentTimeMillis(),
                phase = "active",
            ),
        )
        commit(next)
        broadcastPartnerSnapshot(next)
    }

    fun nudgeCurrentStationWeight(stepsDelta: Int) {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        val idx = sess.currentStepIndex
        val step = sess.steps.getOrNull(idx) ?: return
        val machine = FloorCatalog.getMachineById(step.stationId) ?: return

        val updatedStep = PlannerEngine.nudgeStepWeight(step, machine, stepsDelta)
        if (updatedStep == step) return
        val nextSteps = sess.steps.toMutableList().also { it[idx] = updatedStep }
        commit(cur.copy(activeSession = sess.copy(steps = nextSteps)))
    }

    fun skipCurrentWarmupSet() {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        val idx = sess.currentStepIndex
        val next = PlannerEngine.skipCurrentWarmupSet(cur, idx)
        if (next === cur || next == cur) return
        val settled = next.copy(timer = TimerState(running = false))
        commit(settled)
        broadcastPartnerSnapshot(settled)
        showToast("Skipped warm-up set")
    }

    fun addSetToCurrentStep() {
        val idx = _state.value.activeSession?.currentStepIndex ?: return
        addSetToStep(idx)
    }

    fun removeSetFromCurrentStep() {
        val idx = _state.value.activeSession?.currentStepIndex ?: return
        removeSetFromStep(idx)
    }

    fun addSetToStep(stepIndex: Int, syncToPartner: Boolean = true) {
        val cur = _state.value
        val added = PlannerEngine.addSetToStep(cur, stepIndex)
        if (added === cur || added == cur) return
        val step = added.activeSession?.steps?.getOrNull(stepIndex)
        val workRounds = step?.let { PlannerEngine.countWorkRounds(it) } ?: 0
        val shortName = step?.let { FloorCatalog.getMachineById(it.stationId)?.shortName ?: it.stationName } ?: "station"
        val next = stampSharedPlanEdit(
            state = added,
            note = "$workRounds sets on $shortName",
            shareWithPartner = syncToPartner && added.partner.enabled,
        )
        commit(next)
        broadcastPartnerSnapshot(next)
        if (step != null) {
            val uniTag = if (PlannerEngine.isUnilateralStep(step)) " (L+R)" else ""
            showToast("Added Set $workRounds$uniTag · ${step.stationName}")
        }
    }

    fun removeSetFromStep(stepIndex: Int, syncToPartner: Boolean = true) {
        val cur = _state.value
        val removed = PlannerEngine.removeUndoneSetFromStep(cur, stepIndex)
        if (removed === cur || removed == cur) return
        val step = removed.activeSession?.steps?.getOrNull(stepIndex)
        val workRounds = step?.let { PlannerEngine.countWorkRounds(it) } ?: 0
        val shortName = step?.let { FloorCatalog.getMachineById(it.stationId)?.shortName ?: it.stationName } ?: "station"
        val next = stampSharedPlanEdit(
            state = removed,
            note = "$workRounds sets on $shortName",
            shareWithPartner = syncToPartner && removed.partner.enabled,
        )
        commit(next)
        broadcastPartnerSnapshot(next)
        if (step != null) {
            val uniTag = if (PlannerEngine.isUnilateralStep(step)) " (L+R)" else ""
            showToast("$workRounds sets$uniTag · ${step.stationName}")
        }
    }

    fun logSetReps(actualReps: Int) {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        soundAndHaptics.playSetLogged(cur.settings.sound)
        val (updatedSession, loggedSet) = PlannerEngine.recordLiftSetAndAdapt(sess, actualReps, unit = cur.settings.unit)
        val now = System.currentTimeMillis()

        val nextTimer = if (loggedSet != null && updatedSession.phase == "resting") {
            lastTickedSecond = -1
            val curStep = updatedSession.steps.getOrNull(updatedSession.currentStepIndex)
            val nextUndone = curStep?.sets?.firstOrNull { !it.done }
            val isSideSwitch = loggedSet.side == "L" &&
                nextUndone?.side == "R" &&
                nextUndone.kind == loggedSet.kind &&
                nextUndone.setIndex == loggedSet.setIndex &&
                nextUndone.warmupIndex == loggedSet.warmupIndex
            val partnerExtra = if (!isSideSwitch && cur.partner.enabled && curStep?.partner?.shared == true) 20 else 0
            val restDur = loggedSet.restSec + partnerExtra
            TimerState(
                running = true,
                paused = false,
                mode = "rest",
                startedAt = now,
                durationSec = restDur,
                endTime = now + restDur * 1000L,
                label = if (isSideSwitch) "Switch sides" else "Rest",
            )
        } else {
            TimerState(running = false)
        }

        val nextState = cur.copy(activeSession = updatedSession, timer = nextTimer)
        commit(nextState)
        refreshTimerDisplay()
        broadcastPartnerSnapshot(nextState)
    }

    fun editRecordedSet(
        stepIndex: Int,
        setIndex: Int,
        newWeightKg: Double,
        newActualReps: Int,
        applyWeightToRemaining: Boolean = false,
    ) {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        val updatedSession = PlannerEngine.editLoggedSet(
            session = sess,
            stepIndex = stepIndex,
            setIndex = setIndex,
            newWeightKg = newWeightKg,
            newActualReps = newActualReps,
            applyWeightToRemaining = applyWeightToRemaining,
        )
        if (updatedSession == sess) return
        val nextState = cur.copy(activeSession = updatedSession)
        commit(nextState)
        broadcastPartnerSnapshot(nextState)
        val step = updatedSession.steps.getOrNull(stepIndex)
        val machine = step?.stationId?.let { FloorCatalog.getMachineById(it) }
        val loadStr = ScienceEngine.formatSetLoadDisplay(machine, newWeightKg, cur.settings.unit)
        showToast("Updated set: $newActualReps reps @ $loadStr")
    }

    fun unlogRecordedSet(stepIndex: Int, setIndex: Int) {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        val updatedSession = PlannerEngine.unlogSet(sess, stepIndex, setIndex)
        if (updatedSession == sess) return
        val nextState = cur.copy(
            activeSession = updatedSession,
            timer = TimerState(running = false),
        )
        commit(nextState)
        refreshTimerDisplay()
        broadcastPartnerSnapshot(nextState)
        showToast("Set un-logged — ready to re-record")
    }

    fun resumeNextUndoneStep() {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        val nextIdx = sess.steps.indexOfFirst { !it.done }
        val updated = if (nextIdx >= 0) {
            sess.copy(currentStepIndex = nextIdx, phase = "active")
        } else {
            sess.copy(phase = "summary")
        }
        commit(cur.copy(activeSession = updated, timer = TimerState(running = false)))
    }

    fun applyFirstExposureCalibration(stepsDelta: Int) {
        val next = PlannerEngine.applyFirstExposureCalibration(_state.value, stepsDelta)
        commit(next)
        showToast("Calibrated working weight")
    }

    fun startTimedStepClock() {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        val stepIdx = sess.currentStepIndex
        val step = sess.steps.getOrNull(stepIdx) ?: return
        val now = System.currentTimeMillis()
        lastTickedSecond = -1
        lastVo2SegmentKey = "${step.id}:0"
        lastVo2SegTickSecond = -1
        lastRecordedCardioSec = -1
        val nextSteps = if (step.cardioHrTrace.isNotEmpty()) {
            sess.steps.toMutableList().also { it[stepIdx] = step.copy(cardioHrTrace = emptyList()) }
        } else {
            sess.steps
        }
        val nextTimer = TimerState(
            running = true,
            paused = false,
            mode = step.type,
            stepId = step.id,
            startedAt = now,
            durationSec = step.durationSec,
            endTime = now + step.durationSec * 1000L,
            label = step.stationName,
        )
        commit(cur.copy(activeSession = sess.copy(steps = nextSteps), timer = nextTimer), touchUpdatedAt = false)
        refreshTimerDisplay()
    }

    fun togglePauseTimedStepClock() {
        val cur = _state.value
        val t = cur.timer
        if (!t.running || (t.mode != "warmup" && t.mode != "cardio")) return
        val now = System.currentTimeMillis()
        val nextTimer = if (t.paused) {
            val remMs = (t.pausedRemainingMs ?: (t.durationSec * 1000L)).coerceAtLeast(1000L)
            t.copy(
                paused = false,
                pausedRemainingMs = null,
                endTime = now + remMs,
            )
        } else {
            val remMs = max(0L, (t.endTime ?: now) - now)
            t.copy(
                paused = true,
                pausedRemainingMs = remMs,
            )
        }
        commit(cur.copy(timer = nextTimer), touchUpdatedAt = false)
        refreshTimerDisplay()
    }

    fun jumpCardioSegment(deltaSegments: Int = 1) {
        val cur = _state.value
        val t = cur.timer
        val sess = cur.activeSession ?: return
        val stepIdx = sess.currentStepIndex
        val step = sess.steps.getOrNull(stepIdx) ?: return
        if (!t.running || (t.mode != "cardio" && t.mode != "warmup")) return
        val now = System.currentTimeMillis()
        val remMs = if (t.paused) {
            t.pausedRemainingMs ?: 0L
        } else {
            max(0L, (t.endTime ?: now) - now)
        }
        val remSec = ceil(remMs / 1000.0).toInt()
        val totalDur = max(60, t.durationSec)
        val elapsedSec = (totalDur - remSec).coerceIn(0, totalDur)
        val rhr = cur.athlete.todayRhr.takeIf { it in 38..105 } ?: cur.athlete.baselineRhr.coerceIn(40, 100)
        val tl = ScienceEngine.buildCardioTimeline(
            cardioMode = step.cardioMode,
            totalDurationSec = totalDur,
            elapsedSec = elapsedSec,
            restingHr = rhr,
            maxHr = cur.athlete.maxHr,
        )
        val targetSeg = tl.segments.getOrNull(tl.currentSegment.index + deltaSegments)
        if (targetSeg == null) {
            completeTimedOrSkippedStep(skipped = false)
            return
        }
        val newRemSec = (totalDur - targetSeg.startSec).coerceAtLeast(1)
        lastTickedSecond = -1
        lastVo2SegTickSecond = -1
        lastVo2SegmentKey = "${step.id}:${targetSeg.index}"
        lastRecordedCardioSec = -1
        val nextTimer = if (t.paused) {
            t.copy(pausedRemainingMs = newRemSec * 1000L)
        } else {
            t.copy(endTime = now + newRemSec * 1000L)
        }
        val nextSteps = if (deltaSegments < 0 && step.cardioHrTrace.isNotEmpty()) {
            sess.steps.toMutableList().also {
                it[stepIdx] = step.copy(cardioHrTrace = step.cardioHrTrace.filter { pt -> pt.sec < targetSeg.startSec })
            }
        } else {
            sess.steps
        }
        commit(cur.copy(activeSession = sess.copy(steps = nextSteps), timer = nextTimer), touchUpdatedAt = false)
        refreshTimerDisplay()
        if (targetSeg.kind == "work") {
            soundAndHaptics.playGripSwitchAlert(cur.settings.sound)
        } else {
            soundAndHaptics.playRestComplete(cur.settings.sound, targetSeg.label, false)
        }
        showToast(targetSeg.label)
    }

    fun nudgeCardioSpeedKmh(deltaKmh: Double, isVo2: Boolean) {
        val cur = _state.value
        val base = if (isVo2) {
            ScienceEngine.defaultVo2TreadmillKmh(cur.athlete)
        } else {
            ScienceEngine.defaultZone2TreadmillKmh(cur.athlete)
        }
        val nextKmh = if (isVo2) {
            (round((base + deltaKmh) * 2.0) / 2.0).coerceIn(6.0, 22.0)
        } else {
            (round((base + deltaKmh) * 2.0) / 2.0).coerceIn(4.5, 16.0)
        }
        val nextAthlete = if (isVo2) {
            cur.athlete.copy(vo2TreadmillKmh = nextKmh)
        } else {
            cur.athlete.copy(zone2TreadmillKmh = nextKmh)
        }
        commit(cur.copy(athlete = nextAthlete))
    }

    fun adjustRunningTimer(deltaSec: Int) {
        val cur = _state.value
        val t = cur.timer
        if (!t.running) return
        val now = System.currentTimeMillis()
        val nextDur = max(15, t.durationSec + deltaSec)
        val nextTimer = if (t.paused) {
            val nextPausedRem = max(1000L, (t.pausedRemainingMs ?: 0L) + deltaSec * 1000L)
            t.copy(pausedRemainingMs = nextPausedRem, durationSec = nextDur)
        } else {
            val nextEnd = max(now + 1000L, (t.endTime ?: now) + deltaSec * 1000L)
            t.copy(endTime = nextEnd, durationSec = nextDur)
        }
        val next = cur.copy(timer = nextTimer)
        commit(next, touchUpdatedAt = false)
        refreshTimerDisplay()
        if (next.partner.enabled && t.mode == "rest") broadcastPartnerSnapshot(next)
    }

    fun skipRestTimer() {
        val cur = _state.value
        soundAndHaptics.cancelRestNotification()
        val next = cur.copy(
            timer = TimerState(running = false),
            activeSession = cur.activeSession?.copy(phase = "active"),
        )
        commit(next, touchUpdatedAt = false)
        refreshTimerDisplay()
        if (next.partner.enabled) broadcastPartnerSnapshot(next)
    }

    fun completeTimedOrSkippedStep(skipped: Boolean = false) {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        val idx = sess.currentStepIndex
        val step = sess.steps.getOrNull(idx) ?: return
        soundAndHaptics.cancelRestNotification()
        lastVo2SegmentKey = ""
        lastVo2SegTickSecond = -1
        lastRecordedCardioSec = -1
        val now = System.currentTimeMillis()
        val t = cur.timer
        val isThisTimer = (t.running || t.notifiedComplete) && (t.stepId.isBlank() || t.stepId == step.id)
        val actualSec = when {
            step.type != "cardio" && step.type != "warmup" -> null
            t.notifiedComplete && isThisTimer -> step.durationSec
            t.running && isThisTimer -> {
                val remMs = if (t.paused) (t.pausedRemainingMs ?: 0L) else max(0L, (t.endTime ?: now) - now)
                (t.durationSec - ceil(remMs / 1000.0).toInt()).coerceIn(0, t.durationSec)
            }
            skipped -> 0
            else -> step.durationSec
        }
        val patchedSteps = if (actualSec != null) {
            sess.steps.toMutableList().also { it[idx] = step.copy(completedActualSec = actualSec) }
        } else {
            sess.steps
        }
        val updated = PlannerEngine.completeCurrentStep(sess.copy(steps = patchedSteps))
        val next = cur.copy(activeSession = updated, timer = TimerState(running = false))
        commit(next)
        refreshTimerDisplay()
        broadcastPartnerSnapshot(next)
    }

    /** Skips a specific [stepIndex] (used by StationOptionsSheet), preserving briefing phase if not yet started. */
    fun skipStepAt(stepIndex: Int) {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        val step = sess.steps.getOrNull(stepIndex) ?: return
        if (sess.phase == "briefing" && sess.startedAt == null && step.type != "warmup") {
            removeStepAt(stepIndex)
            return
        }
        soundAndHaptics.cancelRestNotification()
        val nextSteps = sess.steps.toMutableList()
        nextSteps[stepIndex] = step.copy(
            done = true,
            completedActualSec = if (step.type == "cardio" || step.type == "warmup") 0 else step.completedActualSec,
        )
        val updatedSess = if (stepIndex == sess.currentStepIndex) {
            PlannerEngine.advanceToNextUndoneStepOrSummary(
                sess.copy(steps = nextSteps, lastStepDoneAt = System.currentTimeMillis()),
            )
        } else {
            val allDone = nextSteps.all { it.done }
            sess.copy(
                steps = nextSteps,
                phase = if (allDone) "summary" else sess.phase,
                completedAt = if (allDone) (sess.completedAt ?: System.currentTimeMillis()) else sess.completedAt,
            )
        }
        val clearTimer = stepIndex == sess.currentStepIndex || cur.timer.stepId == step.id
        val next = cur.copy(
            activeSession = updatedSess,
            timer = if (clearTimer) TimerState(running = false) else cur.timer,
        )
        commit(next)
        refreshTimerDisplay()
        broadcastPartnerSnapshot(next)
        showToast("Skipped ${step.stationName}")
    }

    fun rerouteBusyCurrentStation(syncToPartner: Boolean = true) {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        val oldStep = sess.steps.getOrNull(sess.currentStepIndex)
        val (nextSess, msg) = PlannerEngine.rerouteBusyStation(sess)
        dismissAllModals()
        val nextBase = cur.copy(activeSession = nextSess, timer = TimerState(running = false))
        val oldShort = oldStep?.let { FloorCatalog.getMachineById(it.stationId)?.shortName ?: it.stationName } ?: "station"
        val next = stampSharedPlanEdit(
            state = nextBase,
            note = "Deferred busy $oldShort",
            shareWithPartner = syncToPartner && nextBase.partner.enabled,
        )
        commit(next)
        if (next.partner.enabled) broadcastPartnerSnapshot(next)
        val partnerTag = if (syncToPartner && next.partner.enabled) " · updated for ${next.partner.name}" else ""
        showToast("$msg$partnerTag")
    }

    fun swapStepStation(stepIndex: Int, newMachineId: String, syncToPartner: Boolean = true) {
        val cur = _state.value
        val oldStep = cur.activeSession?.steps?.getOrNull(stepIndex)
        val swapped = PlannerEngine.swapStepToMachine(cur, stepIndex, newMachineId)
        val newMachine = FloorCatalog.getMachineById(newMachineId)
        val newShort = newMachine?.shortName ?: newMachineId
        val oldShort = oldStep?.let { FloorCatalog.getMachineById(it.stationId)?.shortName ?: it.stationName } ?: "station"
        val clearTimer = stepIndex == cur.activeSession?.currentStepIndex ||
            (oldStep != null && cur.timer.stepId == oldStep.id) ||
            cur.timer.notifiedComplete
        val next = stampSharedPlanEdit(
            state = if (clearTimer) swapped.copy(timer = TimerState(running = false)) else swapped,
            note = "Swapped $oldShort → $newShort",
            shareWithPartner = syncToPartner && swapped.partner.enabled,
        )
        dismissAllModals()
        commit(next)
        if (clearTimer) refreshTimerDisplay()
        if (next.partner.enabled) broadcastPartnerSnapshot(next)
        val name = newMachine?.name ?: newMachineId
        val partnerTag = if (syncToPartner && next.partner.enabled) " (for both)" else ""
        showToast("Swapped to $name$partnerTag")
    }

    fun moveStep(fromIndex: Int, toIndex: Int, syncToPartner: Boolean = true) {
        val cur = _state.value
        val movedStep = cur.activeSession?.steps?.getOrNull(fromIndex)
        val moved = PlannerEngine.moveStep(cur, fromIndex, toIndex)
        if (moved === cur) return
        if (_inspectedStepIndex.value == fromIndex) {
            _inspectedStepIndex.value = toIndex
        } else if (_inspectedStepIndex.value == toIndex) {
            _inspectedStepIndex.value = fromIndex
        }
        val shortName = movedStep?.let { FloorCatalog.getMachineById(it.stationId)?.shortName ?: it.stationName } ?: "station"
        val next = stampSharedPlanEdit(
            state = moved,
            note = "Reordered $shortName",
            shareWithPartner = syncToPartner && moved.partner.enabled,
        )
        commit(next)
        if (next.partner.enabled) broadcastPartnerSnapshot(next)
    }

    fun compressShortOnTime(syncToPartner: Boolean = true) {
        val cur = _state.value
        val sess = cur.activeSession ?: return
        dismissAllModals()
        val compressed = cur.copy(activeSession = PlannerEngine.compressRemainingSession(sess))
        val next = stampSharedPlanEdit(
            state = compressed,
            note = "Trimmed remaining sets (short on time)",
            shareWithPartner = syncToPartner && compressed.partner.enabled,
        )
        commit(next)
        if (next.partner.enabled) broadcastPartnerSnapshot(next)
        showToast("Trimmed sets & rest for quick finish")
    }

    fun extendWorkoutWith(stationId: String, customMinutes: Int? = null, syncToPartner: Boolean = true) {
        val added = PlannerEngine.appendExtensionStep(_state.value, stationId, customMinutes)
        val m = FloorCatalog.getMachineById(stationId)
        val shortName = m?.shortName ?: stationId
        val next = stampSharedPlanEdit(
            state = added,
            note = "Added $shortName",
            shareWithPartner = syncToPartner && added.partner.enabled,
        )
        dismissAllModals()
        commit(next)
        if (next.partner.enabled) broadcastPartnerSnapshot(next)
        val partnerTag = if (syncToPartner && next.partner.enabled) " (for both)" else ""
        showToast("Added $shortName$partnerTag")
    }

    fun saveAndFinishWorkout() {
        val cur = _state.value
        // Notify partner that we finished today's workout BEFORE replacing activeSession with tomorrow's briefing
        if (cur.partner.enabled && cur.friends.isNotEmpty()) {
            broadcastPartnerSnapshot(cur, phaseOverride = "finished")
        }
        val recordedBpms = cur.activeSession?.bpmSamples.orEmpty()
        val recordedTimedHr = cur.activeSession?.hrSamples.orEmpty()
        val finalizedRaw = PlannerEngine.finalizeSessionToPlan(cur)
        val finalized = finalizedRaw.copy(
            partner = finalizedRaw.partner.copy(syncedPlanVersion = 0L),
            timer = TimerState(running = false),
        )
        commit(finalized)
        refreshTimerDisplay()
        showToast("Workout saved · next session ready!")

        // Auto-write workout, HR curve & active kcal to Android Health Connect if enabled
        val latestEntry = finalized.history.firstOrNull()
        if (finalized.wearable.googleHealthAutoWrite && latestEntry != null) {
            viewModelScope.launch {
                val ok = healthConnect.writeWorkoutToHealthConnect(latestEntry, recordedBpms, recordedTimedHr)
                if (!ok) {
                    _healthConnectUi.value = _healthConnectUi.value.copy(
                        lastError = "Workout saved locally; Health Connect write skipped or failed",
                    )
                }
            }
        }
        // Trigger immediate Google Drive cloud push if signed in with a valid token
        if (!WeightsRepository.isTokenExpired(finalized.cloudSync.auth)) {
            syncCloudNow(silent = true)
        }
    }

    fun resetTodaySession() {
        val cur = _state.value
        dismissAllModals()
        commit(
            cur.copy(
                timer = TimerState(running = false),
                activeSession = PlannerEngine.createDynamicSession(cur),
            ),
        )
        showToast("Rebuilt today's workout briefing")
    }

    fun deleteHistoryItem(historyId: String) {
        val cur = _state.value
        val nextHist = cur.history.filterNot { it.id == historyId }
        val nextDeleted = (cur.deletedHistoryIds + historyId).distinct().takeLast(250)
        commit(cur.copy(history = nextHist, deletedHistoryIds = nextDeleted))
        showToast("Removed workout from history")
    }

    fun editHistoryWorkout(
        historyId: String,
        edits: List<PlannerEngine.EditableHistoryLift>,
    ) {
        val cur = _state.value
        val updated = PlannerEngine.editHistoryWorkout(cur, historyId, edits)
        if (updated == cur) return
        commit(updated)
        showToast("Updated workout log & lift progression")
    }

    // =========================================================================
    // Form Fix, Joint Pain & Floor Layout Overrides
    // =========================================================================

    fun applyFormFix(machineId: String, pinCue: String, dropLoadOneStep: Boolean, preferSwapId: String? = null) {
        val cur = _state.value
        val prevNote = cur.athlete.formNotes[machineId] ?: FormNote()
        val updatedNote = prevNote.copy(
            seenGuide = true,
            pinnedCue = pinCue,
            preferSwapId = preferSwapId ?: prevNote.preferSwapId,
        )
        val nextNotes = cur.athlete.formNotes + (machineId to updatedNote)
        var nextState = cur.copy(athlete = cur.athlete.copy(formNotes = nextNotes))

        val sess = nextState.activeSession
        if (sess != null) {
            val stepIdx = sess.steps.indexOfFirst { it.stationId == machineId && !it.done }
            if (stepIdx >= 0) {
                if (!preferSwapId.isNullOrBlank()) {
                    nextState = PlannerEngine.swapStepToMachine(nextState, stepIdx, preferSwapId)
                } else {
                    val m = FloorCatalog.getMachineById(machineId)
                    val st = sess.steps[stepIdx]
                    val nextSets = if (dropLoadOneStep && m != null && m.loadType != "bodyweight") {
                        st.sets.map { s ->
                            if (s.kind == "work" && !s.done) s.copy(weightKg = ScienceEngine.nudgeWeightKg(m, s.weightKg, -1))
                            else s
                        }
                    } else {
                        st.sets
                    }
                    val nextList = sess.steps.toMutableList().also {
                        it[stepIdx] = st.copy(cue = pinCue, sets = nextSets, adaptationBanner = "Pinned cue: $pinCue")
                    }
                    nextState = nextState.copy(activeSession = sess.copy(steps = nextList))
                }
            }
        }
        commit(nextState)
        showToast("Saved form cue")
    }

    fun toggleJointPainFlag(jointId: String) {
        val cur = _state.value
        val now = System.currentTimeMillis()
        val currentlyActive = PlannerEngine.activePainJoints(cur.athlete, now).contains(jointId)
        val nextFlags = if (currentlyActive) {
            cur.athlete.jointFlags - jointId
        } else {
            cur.athlete.jointFlags + (jointId to now)
        }
        var nextState = cur.copy(athlete = cur.athlete.copy(jointFlags = nextFlags))

        // Auto-swap unsafe remaining stations right away
        val sess = nextState.activeSession
        if (sess != null && !currentlyActive) {
            val activePains = PlannerEngine.activePainJoints(nextState.athlete, now)
            var mutated = nextState
            sess.steps.forEachIndexed { idx, step ->
                if (!step.done && step.type == "lift") {
                    val m = FloorCatalog.getMachineById(step.stationId)
                    if (m != null && !PlannerEngine.isJointSafe(m, activePains)) {
                        val used = mutated.activeSession?.steps?.map { it.stationId }?.toSet().orEmpty()
                        val alt = PlannerEngine.findSafeAlternative(m, used, activePains)
                        if (alt != null) {
                            mutated = PlannerEngine.swapStepToMachine(mutated, idx, alt.id)
                        }
                    }
                }
            }
            nextState = mutated
        }
        commit(nextState)
        showToast(if (currentlyActive) "Cleared $jointId protection" else "7-day $jointId protection active")
    }

    fun updateStationCoordinates(machineId: String, xMeters: Double, yMeters: Double) {
        val cur = _state.value
        val clampedX = (kotlin.math.round(xMeters * 20.0) / 20.0).coerceIn(0.9, 27.1)
        val clampedY = (kotlin.math.round(yMeters * 20.0) / 20.0).coerceIn(0.9, 17.1)
        val prev = cur.floorOverrides[machineId] ?: FloorOverride()
        val nextOverrides = cur.floorOverrides + (machineId to prev.copy(x = clampedX, y = clampedY))
        commit(cur.copy(floorOverrides = nextOverrides))
    }

    fun resetFloorLayout() {
        commit(_state.value.copy(floorOverrides = emptyMap()))
        showToast("Reset floor pins to verified Manegg Motion coordinates")
    }

    // =========================================================================
    // Preferences, Cloud Sync, Google Health, Friends & Hangboard
    // =========================================================================

    fun toggleTheme() {
        val cur = _state.value
        val nextTheme = if (cur.settings.theme == "light") "dark" else "light"
        commit(cur.copy(settings = cur.settings.copy(theme = nextTheme)))
    }

    fun toggleUnits() {
        val cur = _state.value
        val nextUnit = if (cur.settings.unit == "lb") "kg" else "lb"
        commit(cur.copy(settings = cur.settings.copy(unit = nextUnit)))
    }

    fun toggleSound() {
        val cur = _state.value
        commit(cur.copy(settings = cur.settings.copy(sound = !cur.settings.sound)))
    }

    fun toggleWakeLock() {
        val cur = _state.value
        commit(cur.copy(settings = cur.settings.copy(wakeLock = !cur.settings.wakeLock)))
    }

    fun toggleHrAutoExtendRest() {
        val cur = _state.value
        commit(cur.copy(settings = cur.settings.copy(hrAutoExtendRest = !cur.settings.hrAutoExtendRest)))
    }

    fun setWearableDeviceType(type: String) {
        val cur = _state.value
        commit(cur.copy(wearable = cur.wearable.copy(deviceType = type)))
    }

    fun updateBiometrics(restingHr: Int, maxHr: Int, baselineHrv: Double) {
        val cur = _state.value
        commit(
            cur.copy(
                athlete = cur.athlete.copy(
                    baselineRhr = restingHr.coerceIn(38, 105),
                    todayRhr = restingHr.coerceIn(38, 105),
                    maxHr = maxHr.coerceIn(130, 220),
                    baselineHrv = baselineHrv.coerceIn(15.0, 180.0),
                ),
                wearable = cur.wearable.copy(
                    restingHr = restingHr.coerceIn(38, 105),
                    maxHr = maxHr.coerceIn(130, 220),
                ),
            ),
        )
        showToast("Saved heart-rate zones & HRV baseline")
    }

    fun toggleHealthAutoWrite() {
        val cur = _state.value
        val nextVal = !cur.wearable.googleHealthAutoWrite
        commit(cur.copy(wearable = cur.wearable.copy(googleHealthAutoWrite = nextVal)))
    }

    fun onIncomingDeepLink(rawUri: String) {
        val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return
        if (uri.scheme != "weights") return

        // Always wait until Room initial state has finished loading so cold-start deep links never clobber user data!
        viewModelScope.launch {
            _loaded.first { it }
            when (uri.host) {
                "friend" -> {
                    val frParam = uri.getQueryParameter("fr") ?: uri.fragment ?: return@launch
                    val parsed = GoogleCloudSyncClient.decodeFriendInvite(frParam)
                    if (parsed != null) {
                        _pendingFriendInvite.value = parsed
                    } else {
                        showToast("Could not parse friend invite link")
                    }
                }
                "hangboard" -> {
                    openModal("hangboard")
                }
                "auth-callback" -> {
                    val mergedQuery = listOfNotNull(uri.encodedQuery, uri.encodedFragment).joinToString("&")
                    val helper = Uri.parse("weights://cb?$mergedQuery")
                    val accessToken = helper.getQueryParameter("access_token").orEmpty()
                    val returnedState = helper.getQueryParameter("state").orEmpty()
                    val scope = helper.getQueryParameter("scope").orEmpty()
                    val expiresIn = helper.getQueryParameter("expires_in")?.toLongOrNull() ?: 3590L
                    if (accessToken.isBlank()) {
                        showToast("Google authorization canceled")
                        return@launch
                    }
                    if (!repository.consumeAndValidateOAuthState(returnedState)) {
                        showToast("Rejected unverified sign-in callback — tap Sign In again")
                        return@launch
                    }
                    val tok = OAuthTokenState(
                        accessToken = accessToken,
                        expiresAt = System.currentTimeMillis() + expiresIn * 1000L,
                        scope = scope,
                        purpose = "cloud",
                    )
                    repository.saveCloudOAuthToken(tok)
                    val cur = _state.value
                    _state.value = cur.copy(cloudSync = cur.cloudSync.copy(auth = tok))
                    syncCloudNow(silent = false)
                }
            }
        }
    }

    fun confirmPendingFriendInvite() {
        val parsed = _pendingFriendInvite.value ?: return
        _pendingFriendInvite.value = null
        val cur = _state.value
        val updated = (cur.friends.filterNot { it.pairSecret == parsed.pairSecret } + parsed)
        val updatedDeleted = cur.deletedFriendSecrets.filterNot { it == parsed.pairSecret }
        commit(cur.copy(friends = updated, deletedFriendSecrets = updatedDeleted))
        refreshPartnerSnapshots()
        showToast("Paired with ${parsed.name}!")
    }

    fun dismissPendingFriendInvite() {
        _pendingFriendInvite.value = null
    }

    fun refreshHealthConnectState(autoSyncIfStale: Boolean = false) {
        if (repository.isFirebaseTestLab()) return
        viewModelScope.launch {
            val ui = healthConnect.getUiState()
            _healthConnectUi.value = ui
            if (autoSyncIfStale && ui.hasAnyReadPermission) {
                val lastAt = _state.value.wearable.googleHealthSummary?.syncedAt ?: 0L
                if (System.currentTimeMillis() - lastAt > 15 * 60_000L) {
                    syncHealthConnectNow(silent = true)
                }
            }
        }
    }

    fun onHealthConnectPermissionsResult(granted: Set<String>) {
        viewModelScope.launch {
            val ui = healthConnect.getUiState()
            _healthConnectUi.value = ui
            if (granted.isNotEmpty() || ui.hasAnyReadPermission || ui.hasWriteExercisePermission) {
                if (ui.hasAnyReadPermission) {
                    syncHealthConnectNow(silent = false)
                } else {
                    showToast("Health Connect workout write enabled")
                }
            } else {
                showToast("Grant Health Connect permissions in Settings to sync readiness")
            }
        }
    }

    fun syncHealthConnectNow(silent: Boolean = false) {
        if (_healthSyncBusy.value || repository.isFirebaseTestLab()) return
        healthSyncJob = viewModelScope.launch {
            _healthSyncBusy.value = true
            try {
                val ui = healthConnect.getUiState()
                _healthConnectUi.value = ui
                val hasExerciseRead = ui.grantedPermissions.contains(HealthConnectManager.PERM_READ_EXERCISE)
                val athNow = _state.value.athlete
                val res = healthConnect.readReadinessAndActivitySummary(
                    restingHr = athNow.baselineRhr,
                    maxHr = athNow.maxHr,
                )
                res.onSuccess { summary ->
                    val cur = _state.value
                    val mergedClimbAt = max(
                        cur.athlete.recentClimbingAt ?: 0L,
                        summary.recentClimbingAt ?: 0L,
                    ).takeIf { it > 0L }

                    val incomingVo2 = buildList {
                        addAll(summary.vo2MaxHistory)
                        val v = summary.vo2Max
                        if (v != null && v in 18.0..95.0 && none { it.value == v }) {
                            add(MetricTrendPoint(date = summary.syncedAt, value = v, source = "hc"))
                        }
                    }
                    val incomingRhr = buildList {
                        addAll(summary.rhrHistory)
                        val r = summary.todayRhr
                        if (r != null && r in 35..110 && isEmpty()) {
                            add(MetricTrendPoint(date = summary.syncedAt, value = r.toDouble(), source = "hc"))
                        }
                    }
                    val mergedVo2History = ProgressAnalytics.mergeMetricHistory(cur.athlete.vo2History, incomingVo2)
                    val mergedRhrHistory = ProgressAnalytics.mergeMetricHistory(cur.athlete.rhrHistory, incomingRhr)

                    // Merge imported external cardio sessions from Health Connect into athlete.zone2Logs
                    val tombstones = cur.deletedHistoryIds.toSet()
                    val mergedZone2Logs = if (hasExerciseRead && summary.recentCardioSessions.isNotEmpty()) {
                        (cur.athlete.zone2Logs + summary.recentCardioSessions)
                            .filter { it.date > 0L && (it.id.isBlank() || it.id !in tombstones) }
                            .sortedByDescending { it.date }
                            .fold(mutableListOf<com.tsuro.weights.model.CardioSessionLog>()) { acc, log ->
                                val dup = acc.any { ex ->
                                    (log.id.isNotBlank() && ex.id == log.id) ||
                                        abs(ex.date - log.date) < 20 * 60_000L
                                }
                                if (!dup) acc += log
                                acc
                            }
                            .take(120)
                    } else {
                        cur.athlete.zone2Logs
                    }

                    val nextAth = cur.athlete.copy(
                        todayRhr = summary.todayRhr ?: cur.athlete.todayRhr,
                        baselineRhr = summary.baselineRhr ?: cur.athlete.baselineRhr,
                        todayHrv = summary.todayHrv ?: cur.athlete.todayHrv,
                        baselineHrv = summary.baselineHrv ?: cur.athlete.baselineHrv,
                        baselineHrvSd = summary.baselineHrvSd ?: cur.athlete.baselineHrvSd,
                        sleepHours = summary.sleepHours ?: cur.athlete.sleepHours,
                        sleepAvg7d = summary.sleepAvg7d ?: cur.athlete.sleepAvg7d,
                        sleepEfficiency = summary.sleepEfficiency ?: cur.athlete.sleepEfficiency,
                        vo2Max = summary.vo2Max ?: cur.athlete.vo2Max,
                        recentClimbingAt = mergedClimbAt,
                        climbingMin72h = if (hasExerciseRead) summary.climbingMin72h else cur.athlete.climbingMin72h,
                        cardioMin72h = if (hasExerciseRead) summary.cardioMin72h else cur.athlete.cardioMin72h,
                        lastRecoveryAt = summary.syncedAt,
                        vo2History = mergedVo2History,
                        rhrHistory = mergedRhrHistory,
                        zone2Logs = mergedZone2Logs,
                    )
                    var nextState = cur.copy(
                        athlete = nextAth,
                        wearable = cur.wearable.copy(
                            restingHr = nextAth.baselineRhr,
                            googleHealthSummary = summary,
                        ),
                    )
                    val sess = nextState.activeSession
                    if (sess != null && sess.phase == "briefing" && sess.startedAt == null) {
                        // Refresh readiness-driven loads & Zone 2 finisher status while keeping today's tweaks.
                        nextState = regenerateBriefingKeepingTweaks(nextState)
                    }
                    commit(nextState, touchUpdatedAt = !silent)
                    if (!silent) {
                        val imported = summary.recentCardioSessions.size
                        val extra = if (imported > 0) " · $imported cardio sessions" else ""
                        showToast("Synced Readiness & Activity from Health Connect$extra")
                    }
                }.onFailure { err ->
                    _healthConnectUi.value = _healthConnectUi.value.copy(lastError = err.message.orEmpty())
                    if (!silent) {
                        showToast(err.message ?: "Health Connect sync failed")
                    }
                }
            } finally {
                _healthSyncBusy.value = false
            }
        }
    }

    fun setWeeklyZone2Target(minutes: Int) {
        val clean = minutes.coerceIn(0, 360)
        val cur = _state.value
        var nextState = cur.copy(
            athlete = cur.athlete.copy(weeklyZone2TargetMin = clean),
        )
        val sess = nextState.activeSession
        if (sess != null && sess.phase == "briefing" && sess.startedAt == null) {
            nextState = regenerateBriefingKeepingTweaks(nextState)
        }
        commit(nextState)
        showToast(if (clean == 0) "Weekly Zone 2 goal paused" else "Weekly Zone 2 goal set to $clean min/wk")
    }

    fun completeStandaloneZone2Session(
        modality: String,
        label: String,
        durationMin: Int,
        zone2Min: Int,
        vo2Min: Int = 0,
        avgBpm: Int? = null,
        peakBpm: Int? = null,
        avgKmh: Double? = null,
        startedAtMs: Long = System.currentTimeMillis() - durationMin.coerceAtLeast(1) * 60_000L,
        timedHrSamples: List<com.tsuro.weights.model.TimedHrSample> = emptyList(),
    ) {
        val cur = _state.value
        val now = System.currentTimeMillis()
        val ath = cur.athlete
        val rhr = ath.baselineRhr.coerceIn(38, 105)
        val mhr = max(rhr + 45, ath.maxHr)
        val z2MidBpm = rhr + 0.65 * (mhr - rhr)
        val effKmh = if (avgKmh != null && avgKmh in 3.0..20.0 && avgBpm != null && avgBpm in 90..195) {
            round((avgKmh * (z2MidBpm / avgBpm.toDouble())) * 100.0) / 100.0
        } else {
            null
        }
        val cleanDur = durationMin.coerceAtLeast(1)
        val cleanZ2 = zone2Min.coerceIn(0, cleanDur)
        val log = com.tsuro.weights.model.CardioSessionLog(
            id = "z2_${now}_${(1000..9999).random()}",
            date = now,
            durationMin = cleanDur,
            zone2Min = cleanZ2,
            vo2Min = vo2Min.coerceIn(0, cleanDur),
            modality = modality,
            label = label.ifBlank { "Zone 2 Aerobic Base" },
            source = "app",
            avgBpm = avgBpm,
            peakBpm = peakBpm,
            avgKmh = avgKmh?.let { round(it * 10.0) / 10.0 },
            efficiencyKmh = effKmh,
        )
        val nextLogs = (listOf(log) + ath.zone2Logs).take(120)
        val nextZ2Kmh = if (modality == "treadmill" && avgKmh != null && avgKmh in 4.0..16.0) {
            round(avgKmh * 10.0) / 10.0
        } else {
            ath.zone2TreadmillKmh
        }
        var nextState = cur.copy(
            athlete = ath.copy(
                zone2Logs = nextLogs,
                zone2TreadmillKmh = nextZ2Kmh,
            ),
        )
        val sess = nextState.activeSession
        if (sess != null && sess.phase == "briefing" && sess.startedAt == null) {
            nextState = regenerateBriefingKeepingTweaks(nextState)
        }
        commit(nextState)
        soundAndHaptics.playSetLogged(cur.settings.sound)
        closeModal()
        showToast("Saved ${cleanZ2}m Zone 2 (${log.label})")

        if (cur.wearable.googleHealthAutoWrite && !repository.isFirebaseTestLab()) {
            viewModelScope.launch {
                healthConnect.writeStandaloneZone2ToHealthConnect(log, startedAtMs, timedHrSamples)
            }
        }
    }

    fun deleteZone2Log(logId: String) {
        if (logId.isBlank()) return
        val cur = _state.value
        val nextLogs = cur.athlete.zone2Logs.filterNot { it.id == logId }
        val nextDeleted = (cur.deletedHistoryIds + logId).distinct().takeLast(250)
        val nextSummary = cur.wearable.googleHealthSummary?.let { s ->
            s.copy(recentCardioSessions = s.recentCardioSessions.filterNot { it.id == logId })
        }
        commit(
            cur.copy(
                athlete = cur.athlete.copy(zone2Logs = nextLogs),
                wearable = cur.wearable.copy(googleHealthSummary = nextSummary),
                deletedHistoryIds = nextDeleted,
            ),
        )
        showToast("Removed cardio session")
    }

    fun logManualVo2Max(vo2Max: Double) {
        val clean = round(vo2Max.coerceIn(20.0, 90.0) * 10.0) / 10.0
        val cur = _state.value
        val now = System.currentTimeMillis()
        val nextHistory = ProgressAnalytics.mergeMetricHistory(
            cur.athlete.vo2History,
            listOf(MetricTrendPoint(date = now, value = clean, source = "manual")),
        )
        val nextAth = cur.athlete.copy(vo2Max = clean, vo2History = nextHistory)
        commit(cur.copy(athlete = nextAth))
        showToast("Logged VO₂max: ${ScienceEngine.formatKgNumber(clean)} ml/kg/min")
    }

    fun runProgressAnalysis() {
        if (_progressReportBusy.value) return
        viewModelScope.launch {
            _progressReportBusy.value = true
            _progressReportError.value = null
            _appliedProposalIds.value = emptySet()
            try {
                val cur = _state.value
                val snap = ProgressAnalytics.computeSnapshot(cur)
                val key = aiPrefs.apiKey
                val report = if (key.isNotBlank()) {
                    val digest = ProgressAnalytics.buildProgressAnalysisDigest(cur, snap)
                    runCatching {
                        geminiCoach.analyzeProgress(key, aiPrefs.model, digest)
                    }.getOrElse { err ->
                        if (err is CancellationException) throw err
                        val reason = err.message?.trim().takeUnless { it.isNullOrBlank() } ?: "Gemini request failed"
                        _progressReportError.value = "$reason — showing local coach review"
                        ProgressAnalytics.buildOfflineProgressReport(cur, snap)
                    }
                } else {
                    ProgressAnalytics.buildOfflineProgressReport(cur, snap)
                }
                _progressReport.value = report
            } finally {
                _progressReportBusy.value = false
            }
        }
    }

    fun applyProgressProposals(proposals: List<PlanChangeProposal>) {
        if (proposals.isEmpty()) return
        val cur = _state.value
        val (updated, notes) = ProgressAnalytics.applyPlanProposals(cur, proposals)
        val stamped = stampSharedPlanEdit(
            state = updated,
            note = "AI plan update: ${notes.take(2).joinToString(", ")}",
            shareWithPartner = updated.partner.enabled,
        )
        commit(stamped)
        if (stamped.partner.enabled) broadcastPartnerSnapshot(stamped)
        _appliedProposalIds.value = _appliedProposalIds.value + proposals.map { it.id }
        val msg = if (notes.isNotEmpty()) {
            "Applied: ${notes.joinToString(" · ")}"
        } else {
            "Training plan already matches these settings"
        }
        showToast(msg)
    }

    fun syncCloudNow(silent: Boolean = false) {
        if (_cloudSyncBusy.value) return
        cloudSyncJob = viewModelScope.launch {
            _cloudSyncBusy.value = true
            try {
                val snapBefore = _state.value
                val res = repository.syncWithGoogleDriveNow(snapBefore)
                res.onSuccess { merged ->
                    // Never clobber foreground edits that occurred while Drive upload was in flight
                    val latestMem = _state.value
                    _state.value = if (latestMem.localMutationSeq > snapBefore.localMutationSeq) {
                        latestMem.copy(cloudSync = merged.cloudSync)
                    } else {
                        merged
                    }
                    if (!silent) {
                        val hasMirror = merged.cloudSync.mirrorFileId.isNotBlank() && merged.cloudSync.mirrorLastError.isBlank()
                        val msg = when {
                            hasMirror -> "Synced Google Drive backup & live mirror"
                            merged.cloudSync.mirrorLastError.isNotBlank() -> "Synced backup (mirror: ${merged.cloudSync.mirrorLastError})"
                            else -> "Synced with Google Drive backup"
                        }
                        showToast(msg)
                    }
                }.onFailure { err ->
                    val errText = err.message ?: "Cloud sync failed"
                    val latestMem = _state.value
                    _state.value = latestMem.copy(cloudSync = latestMem.cloudSync.copy(lastError = errText.take(120)))
                    if (!silent) showToast(errText)
                }
            } finally {
                _cloudSyncBusy.value = false
            }
        }
    }

    fun signOutGoogleCloud() {
        repository.saveCloudOAuthToken(null)
        val cur = _state.value
        commit(
            cur.copy(
                cloudSync = cur.cloudSync.copy(
                    auth = null,
                    sub = "",
                    email = "",
                    name = "",
                    driveFileId = "",
                    mirrorFolderId = "",
                    mirrorFileId = "",
                    mirrorLastSyncedAt = 0L,
                    mirrorLastError = "",
                ),
            ),
        )
        showToast("Signed out of Google Drive sync")
    }

    fun exportBackupJson(): String =
        WeightsJson.encodeToString(repository.cloudClient.buildCloudPayloadFromState(_state.value))

    fun importBackupJson(rawJson: String): Boolean {
        return runCatching {
            val payload = WeightsJson.decodeFromString<com.tsuro.weights.model.CloudPayload>(rawJson.trim())
            val merged = repository.cloudClient.mergeCloudAndLocalState(_state.value, payload)
            commit(merged)
            showToast("Imported backup (${merged.history.size} workouts)")
            true
        }.getOrElse {
            showToast("Invalid Weights JSON backup")
            false
        }
    }

    private fun stampSharedPlanEdit(
        state: WeightsState,
        note: String,
        shareWithPartner: Boolean = true,
    ): WeightsState {
        if (!shareWithPartner || !state.partner.enabled) return state
        val sess = state.activeSession ?: return state
        val now = System.currentTimeMillis()
        val rev = max(now, max(sess.planRevision, state.partner.syncedPlanVersion) + 1L)
        return state.copy(
            activeSession = sess.copy(
                planRevision = rev,
                planChangeOrigin = state.partnerSync.deviceId,
                planChangeNote = note,
            ),
            partner = state.partner.copy(syncedPlanVersion = rev),
        )
    }

    private fun broadcastPartnerSnapshot(state: WeightsState, phaseOverride: String? = null) {
        if (repository.isFirebaseTestLab() || state.friends.isEmpty()) return
        // Only broadcast live workout telemetry when Partner Mode is explicitly enabled for a specific friend
        if (!state.partner.enabled || state.partner.pairSecret.isBlank()) return
        val secret = state.partner.pairSecret
        viewModelScope.launch {
            val ok = repository.cloudClient.publishPartnerSnapshot(secret, state, phaseOverride = phaseOverride)
            if (ok) {
                lastPartnerPublishAtMs = System.currentTimeMillis()
                lastPartnerPublishFailed = false
            } else {
                lastPartnerPublishFailed = true
            }
        }
    }

    fun togglePartnerMode(enabled: Boolean, partnerName: String? = null, pairSecret: String? = null) {
        val cur = _state.value
        val matchedFriend = when {
            !pairSecret.isNullOrBlank() -> cur.friends.firstOrNull { it.pairSecret == pairSecret }
            !partnerName.isNullOrBlank() -> cur.friends.firstOrNull { it.name.equals(partnerName.trim(), ignoreCase = true) }
            cur.friends.size == 1 -> cur.friends.first()
            else -> null
        }
        val nextPartner = cur.partner.copy(
            enabled = enabled,
            name = partnerName?.trim()?.ifBlank { null } ?: matchedFriend?.name ?: cur.partner.name,
            pairSecret = if (enabled) (pairSecret ?: matchedFriend?.pairSecret ?: cur.partner.pairSecret) else "",
        )
        val interim = cur.copy(partner = nextPartner)
        val rebuilt = if (cur.activeSession == null || cur.activeSession.phase == "briefing") {
            regenerateBriefingKeepingTweaks(interim).activeSession
        } else {
            cur.activeSession
        }
        val next = interim.copy(activeSession = rebuilt)
        commit(next)
        if (enabled) {
            broadcastPartnerSnapshot(next)
            refreshPartnerSnapshots()
            showToast("Partner Mode ON · Broadcasting your plan to ${nextPartner.name}")
        } else {
            showToast("Solo mode active")
        }
    }

    fun startPartnerSessionWithFriend(friend: FriendEntry) {
        togglePartnerMode(enabled = true, partnerName = friend.name, pairSecret = friend.pairSecret)
    }

    fun syncWorkoutToPartner(
        snap: LivePartnerSnapshot,
        sharedMaxMinutes: Int? = null,
        fixedSetsPerLift: Int? = null,
        matchPartnerSets: Boolean = true,
        startImmediately: Boolean = false,
    ) {
        val cur = _state.value
        val now = System.currentTimeMillis()
        val effectiveSharedMin = sharedMaxMinutes ?: snap.sharedTimeMin
        val isNewSharedPace = sharedMaxMinutes != null || fixedSetsPerLift != null || !matchPartnerSets
        val targetPlanVersion = if (isNewSharedPace) {
            max(now, snap.planVersion + 1L)
        } else {
            snap.planVersion.takeIf { it > 0L } ?: now
        }
        val targetPlanOrigin = if (isNewSharedPace) cur.partnerSync.deviceId else snap.planOrigin
        val targetPlanNote = if (isNewSharedPace) {
            fixedSetsPerLift?.let { "Set $it sets/lift together" }
                ?: effectiveSharedMin?.let { "Set ${it}m shared pace" }
                ?: "Updated shared pace"
        } else {
            snap.planChangeNote
        }
        val builtSession = PlannerEngine.buildSyncedPartnerSession(
            state = cur,
            partnerName = snap.friendName,
            pairSecret = snap.pairSecret,
            partnerSplitId = snap.splitId,
            partnerSplitName = snap.splitName,
            partnerStationIds = snap.planStationIds.ifEmpty { cur.activeSession?.steps?.map { it.stationId }.orEmpty() },
            partnerSetCounts = snap.planSetCounts,
            sharedMaxMinutes = effectiveSharedMin,
            fixedSetsPerLift = fixedSetsPerLift,
            matchPartnerSets = matchPartnerSets,
            partnerCardioMode = snap.cardioMode,
            partnerCardioMin = snap.cardioMin,
            partnerPlanVersion = targetPlanVersion,
            partnerPlanOrigin = targetPlanOrigin,
            partnerPlanChangeNote = targetPlanNote,
            nowMs = now,
        )
        val syncedSession = if (startImmediately && builtSession.phase == "briefing") {
            builtSession.copy(
                phase = "active",
                startedAt = builtSession.startedAt ?: now,
            )
        } else {
            builtSession
        }
        val nextPartner = cur.partner.copy(
            enabled = true,
            name = snap.friendName,
            pairSecret = snap.pairSecret,
            syncedPlanVersion = targetPlanVersion,
        )
        val next = cur.copy(
            partner = nextPartner,
            activeSession = syncedSession,
        )
        dismissAllModals()
        commit(next)
        broadcastPartnerSnapshot(next)
        refreshPartnerSnapshots()
        val totalSets = syncedSession.steps.filter { it.type == "lift" }.sumOf { st -> PlannerEngine.countWorkRounds(st) }
        val timeNote = effectiveSharedMin?.let { " · ${it}m cap" } ?: ""
        showToast("Synced w/ ${snap.friendName}: $totalSets sets$timeNote (your weights)")
    }

    private fun maybeAutoApplyPartnerPlan(snaps: List<LivePartnerSnapshot>) {
        val cur = _state.value
        if (!cur.partner.enabled) return
        val activeSecret = cur.partner.pairSecret
        if (activeSecret.isBlank()) return
        // Security: never silently auto-apply remote plans over deterministic email-derived channels; require manual tap.
        if (activeSecret.startsWith("em_")) return
        val sess = cur.activeSession ?: return
        if (sess.phase == "summary") return
        // Strict match: never fall back to an unrelated friend!
        val snap = snaps.firstOrNull { it.pairSecret == activeSecret } ?: return
        if (!PlannerEngine.canAutoApplyPartnerPlan(sess, snap, cur.partnerSync.deviceId, cur.partner.syncedPlanVersion)) {
            return
        }
        val now = System.currentTimeMillis()
        val rebuilt = PlannerEngine.buildSyncedPartnerSession(
            state = cur,
            partnerName = snap.friendName,
            pairSecret = snap.pairSecret,
            partnerSplitId = snap.splitId,
            partnerSplitName = snap.splitName,
            partnerStationIds = snap.planStationIds,
            partnerSetCounts = snap.planSetCounts,
            sharedMaxMinutes = snap.sharedTimeMin,
            matchPartnerSets = true,
            partnerCardioMode = snap.cardioMode,
            partnerCardioMin = snap.cardioMin,
            partnerPlanVersion = snap.planVersion,
            partnerPlanOrigin = snap.planOrigin,
            partnerPlanChangeNote = snap.planChangeNote,
            nowMs = now,
        )
        val next = cur.copy(
            partner = cur.partner.copy(
                enabled = true,
                name = snap.friendName,
                pairSecret = snap.pairSecret,
                syncedPlanVersion = snap.planVersion,
            ),
            activeSession = rebuilt,
        )
        commit(next)
        broadcastPartnerSnapshot(next)
        val desc = snap.planChangeNote.ifBlank { "Updated shared stations" }
        showToast("🤝 ${snap.friendName}: $desc")
    }

    fun refreshPartnerSnapshots(userInitiated: Boolean = false) {
        val cur = _state.value
        if (cur.friends.isEmpty() || repository.isFirebaseTestLab()) return
        if (partnerPollInFlight) {
            if (!userInitiated) return
            partnerPollJob?.cancel()
        }
        if (userInitiated && cur.partner.enabled) {
            broadcastPartnerSnapshot(cur)
        }
        val job = viewModelScope.launch {
            partnerPollInFlight = true
            try {
                val polled = repository.cloudClient.pollFriendSnapshots(
                    friends = cur.friends,
                    localDeviceId = cur.partnerSync.deviceId,
                )
                val now = System.currentTimeMillis()
                val activeFriendSecrets = _state.value.friends.map { it.pairSecret }.toSet()
                val mergedBySecret = _partnerLiveSnapshots.value
                    .filter { it.pairSecret in activeFriendSecrets && now - it.timestampMs < 45 * 60_000L }
                    .associateBy { it.pairSecret }
                    .toMutableMap()
                for (snap in polled) {
                    if (snap.pairSecret !in activeFriendSecrets) continue
                    val existing = mergedBySecret[snap.pairSecret]
                    if (existing == null || snap.timestampMs >= existing.timestampMs) {
                        mergedBySecret[snap.pairSecret] = snap
                    }
                }
                val merged = mergedBySecret.values.sortedByDescending { it.timestampMs }
                _partnerLiveSnapshots.value = merged
                maybeAutoApplyPartnerPlan(merged)
                if (userInitiated) {
                    val pSnap = merged.firstOrNull { cur.partner.pairSecret.isNotBlank() && it.pairSecret == cur.partner.pairSecret }
                        ?: merged.firstOrNull()
                    if (pSnap != null) {
                        showToast("Refreshed ${pSnap.friendName}'s status")
                    } else {
                        showToast("Waiting for ${cur.partner.name.ifBlank { "partner" }} update…")
                    }
                }
            } finally {
                if (partnerPollJob == coroutineContext[Job]) {
                    partnerPollInFlight = false
                }
            }
        }
        partnerPollJob = job
    }

    fun addFriendFromInviteString(rawInvite: String): Boolean {
        val parsed = GoogleCloudSyncClient.decodeFriendInvite(rawInvite)
        if (parsed == null) {
            showToast("Could not parse friend invite link/code")
            return false
        }
        val cur = _state.value
        val updated = (cur.friends.filterNot { it.pairSecret == parsed.pairSecret } + parsed)
        val updatedDeleted = cur.deletedFriendSecrets.filterNot { it == parsed.pairSecret }
        commit(cur.copy(friends = updated, deletedFriendSecrets = updatedDeleted))
        refreshPartnerSnapshots()
        showToast("Paired with ${parsed.name}!")
        return true
    }

    fun addFriendByEmail(myEmail: String, friendName: String, friendEmail: String): Boolean {
        val secret = GoogleCloudSyncClient.deriveEmailPairSecret(myEmail, friendEmail)
        if (secret.isBlank()) {
            showToast("Enter two distinct valid email addresses")
            return false
        }
        val normFriend = GoogleCloudSyncClient.normalizeFriendEmail(friendEmail)
        val normMine = GoogleCloudSyncClient.normalizeFriendEmail(myEmail)
        val entry = FriendEntry(
            id = "fr_${secret.take(10)}",
            name = friendName.trim().ifBlank { normFriend.substringBefore("@") },
            email = normFriend,
            pairSecret = secret,
            addedAt = System.currentTimeMillis(),
        )
        val cur = _state.value
        commit(
            cur.copy(
                partnerSync = cur.partnerSync.copy(localEmail = normMine),
                friends = cur.friends.filterNot { it.pairSecret == secret } + entry,
                deletedFriendSecrets = cur.deletedFriendSecrets.filterNot { it == secret },
            ),
        )
        refreshPartnerSnapshots()
        showToast("Paired with ${entry.name} (use Invite Link for private E2EE)")
        return true
    }

    fun removeFriend(pairSecret: String) {
        val cur = _state.value
        val nextPartner = if (cur.partner.pairSecret == pairSecret) {
            cur.partner.copy(enabled = false, pairSecret = "")
        } else {
            cur.partner
        }
        val nextTombstones = (cur.deletedFriendSecrets + pairSecret).distinct().takeLast(60)
        commit(
            cur.copy(
                partner = nextPartner,
                friends = cur.friends.filterNot { it.pairSecret == pairSecret },
                deletedFriendSecrets = nextTombstones,
            ),
        )
        _partnerLiveSnapshots.value = _partnerLiveSnapshots.value.filterNot { it.pairSecret == pairSecret }
    }

    fun nudgeHangboardTargetOffset(deltaKg: Double) {
        val cur = _state.value
        val ft = cur.athlete.fingerTraining
        val nextFt = HangboardEngine.normalizeFingerTraining(
            ft.copy(targetOffsetKg = ft.targetOffsetKg + deltaKg),
            cur.athlete.bodyweightKg,
        )
        commit(cur.copy(athlete = cur.athlete.copy(fingerTraining = nextFt)))
    }

    fun setFingerInjuryConfig(
        injuredHand: String,
        injuredFinger: String = "none",
        injurySeverity: String = "slight_pain",
        rehabIntensityPct: Double? = null,
    ) {
        val cur = _state.value
        val ft = cur.athlete.fingerTraining
        val now = System.currentTimeMillis()
        val sevSpec = HangboardEngine.getInjurySeveritySpec(injurySeverity)
        val severityChanged = ft.injurySeverity != sevSpec.id
        val chosenPct = when {
            !sevSpec.allowsBoardLoad -> 0.0
            rehabIntensityPct != null -> rehabIntensityPct
            severityChanged -> sevSpec.defaultPct
            else -> ft.rehabIntensityPct
        }
        val nextOnset = when {
            injuredHand == "none" -> null
            ft.injuredHand == "none" || ft.injuryOnsetAt == null -> now
            else -> ft.injuryOnsetAt
        }
        val nextFt = HangboardEngine.normalizeFingerTraining(
            ft.copy(
                injuredHand = injuredHand,
                injuredFinger = if (injuredHand == "none") "none" else injuredFinger,
                injurySeverity = sevSpec.id,
                injuryOnsetAt = nextOnset,
                rehabIntensityPct = chosenPct,
            ),
            cur.athlete.bodyweightKg,
        )
        val nextFlags = cur.athlete.jointFlags.toMutableMap().apply {
            if (nextFt.injuredHand == "none") remove("fingers") else put("fingers", now)
        }
        commit(
            cur.copy(
                athlete = cur.athlete.copy(
                    fingerTraining = nextFt,
                    jointFlags = nextFlags,
                ),
            ),
        )
    }

    fun setHangboardWeightBelt(enabled: Boolean) {
        val cur = _state.value
        val ft = cur.athlete.fingerTraining
        val nextFt = HangboardEngine.normalizeFingerTraining(
            ft.copy(hasWeightBelt = enabled),
            cur.athlete.bodyweightKg,
        )
        commit(cur.copy(athlete = cur.athlete.copy(fingerTraining = nextFt)))
    }

    fun saveHangboardSession(protocolId: String, intervals: List<HangboardInterval>) {
        val finalized = HangboardEngine.finalizeHangboardWorkout(_state.value, protocolId, intervals)
        dismissAllModals()
        commit(finalized)
        showToast("Saved Beastmaker finger session!")

        // Finger/tendon hangs stay in their own tracker (not written to Health Connect as gym strength workouts)
        if (!WeightsRepository.isTokenExpired(finalized.cloudSync.auth)) {
            syncCloudNow(silent = true)
        }
    }

    fun deleteFingerLog(logId: String) {
        val cur = _state.value
        val ft = cur.athlete.fingerTraining
        val nextLogs = ft.recentLogs.filterNot { it.id == logId }
        val nextHistory = cur.history.filterNot { it.id == logId && it.isFingerSession }
        val nextDeleted = if (cur.history.any { it.id == logId }) {
            (cur.deletedHistoryIds + logId).distinct().takeLast(250)
        } else {
            cur.deletedHistoryIds
        }
        commit(
            cur.copy(
                athlete = cur.athlete.copy(
                    fingerTraining = ft.copy(
                        recentLogs = nextLogs,
                        totalSessions = max(0, ft.totalSessions - 1).coerceAtLeast(nextLogs.size),
                    ),
                ),
                history = nextHistory,
                deletedHistoryIds = nextDeleted,
            ),
        )
        showToast("Removed finger session")
    }

    fun deleteAllAccountAndLocalData() {
        viewModelScope.launch {
            wipeGeneration.incrementAndGet()
            cloudSyncJob?.cancel()
            healthSyncJob?.cancel()
            coachJob?.cancel()
            aiModelsJob?.cancel()
            partnerPollJob?.cancel()
            partnerPollInFlight = false
            _pendingFriendInvite.value = null
            bleHr.disconnect()
            motherboardBle.disconnect()
            soundAndHaptics.cancelRestNotification()
            val fresh = repository.wipeAllLocalAndAccountData()
            _state.value = fresh
            _aiKeySet.value = false
            _aiAvailableModels.value = emptyList()
            _aiModelsError.value = null
            _progressReport.value = null
            _progressReportError.value = null
            _partnerLiveSnapshots.value = emptyList()
            _appliedProposalIds.value = emptySet()
            _timerRemainingSec.value = 0
            dismissAllModals()
            showToast("All local data & keys deleted (remote Drive backup unaffected)")
        }
    }

    override fun onCleared() {
        persistChannel.close()
        bleHr.release()
        motherboardBle.release()
        soundAndHaptics.release()
        super.onCleared()
    }
}
