/**
 * Weights — AI-First Strength & Cardio Coach Controller (Station Deck UI)
 */

import {
  loadState,
  saveState,
  setSaveStateListener,
  createDefaultState,
  buildPersonalizedInitialLifts,
  reconcileWorkoutHistoryAndLastAt,
  encodeSharePayload,
  decodeSharePayload,
  DEFAULT_GOOGLE_CLIENT_ID,
} from './state.js';
import {
  GYM_MACHINES,
  getMachineById,
  getEffectiveMachineSpec,
  getEffectivePos,
  getEffectiveFloorDims,
  buildFloorDiffSummary,
} from './floor.js';
import {
  estimateMaxHrFromAge,
  nudgeWeightKg,
  evaluateHrRestBrake,
  getSelectableGoalsForUi,
  applySelectedGoals,
  hasAthleteGoal,
  isClimberAthlete,
} from './science.js';
import {
  createDynamicSession,
  getActiveStep,
  getCurrentSetInfo,
  recordLiftSetAndAdapt,
  applyLiftCalibration,
  rerouteBusyStation,
  swapStepToMachine,
  applyPainProtection,
  compressRemainingSession,
  applyFormAdjustment,
  swapBriefingStep,
  removeBriefingStep,
  appendExtensionStepToSession,
  applyPreWorkoutFeedback,
  completeCurrentStep,
  finalizeSessionToPlan,
  buildPartnerSyncPayload,
  buildSyncedPartnerSession,
  buildTemporaryGroupSnapshot,
  adaptSessionForTemporaryGroup,
  restoreSoloSessionFromGroup,
  evaluatePartnerRestAdjustment,
} from './planner.js';
import { feedback } from './audio.js';
import { RestTimer } from './timer.js';
import { WearableManager, GOOGLE_HEALTH_SCOPE_LIST } from './wearable.js';
import {
  hasDriveAppDataScope,
  hasGoogleHealthScope,
  isPureGoogleHealthScope,
  migrateMixedGoogleAuth,
  fetchGoogleUserProfile,
  pullCloudStateFromDrive,
  pushCloudStateToDrive,
  buildCloudPayloadFromState,
  computeCloudPayloadDigest,
  mergeCloudAndLocalState,
} from './cloud-sync.js';
import {
  OnlineFriendEngine,
  generateSyncDeviceId,
  generateEphemeralSecret,
  normalizeFriendEmail,
  deriveEmailPairSecret,
} from './sync.js';
import {
  HANGBOARD_PROTOCOLS,
  normalizeFingerTraining,
  buildHangboardWorkoutPlan,
  finalizeHangboardWorkout,
  MotherboardBleManager,
} from './hangboard.js';
import {
  renderDeckSegments,
  renderHeaderLeft,
  renderHeaderHrPill,
  renderCoachStage,
  renderGoalModalBody,
  renderFloorModalBody,
  renderPainModalBody,
  renderPlanModalBody,
  renderWearableModalBody,
  renderFormModalBody,
  renderSettingsModalBody,
  renderTweakModalBody,
  renderPartnerModalBody,
  renderOptionsModalBody,
  renderExtendModalBody,
  renderHangboardModalBody,
} from './ui.js';

// Bounce Android native OAuth callbacks (`state=andr_gc_*` / `state=andr_gh_*`) into `com.tsuro.weights`
(function bounceAndroidNativeOAuth() {
  const rawParams =
    (window.location.hash || '').replace(/^#/, '') ||
    (window.location.search || '').replace(/^\?/, '');
  if (rawParams && /(?:^|&)state=andr_g[ch]_/.test(rawParams)) {
    window.history.replaceState({}, document.title, window.location.pathname);
    window.location.replace(`weights://auth-callback?${rawParams}`);
  }
})();

const state = loadState();
if (migrateMixedGoogleAuth(state)) {
  saveState(state, { touchUpdatedAt: false, skipCloudHook: true });
}

let activeModal = null; // 'settings' | 'tweak' | 'partner' | 'options' | 'extend' | 'goal' | 'floor' | 'pain' | 'plan' | 'wearable' | 'form' | 'hangboard'
let modalFromSettings = false;
let editFloorPins = false;
let selectedFloorEditId = null;
let draggingMachineId = null;
let didDragPin = false;
let onboardingDraft = null;
let pendingPartnerWorkout = null;
let formUi = { tab: 'guide', machineId: null, stepIndex: null, query: '', rawText: '' };
let partnerUi = { addTab: 'qr', scanningQr: false };
let hangboardSession = null;
let hangboardTimerId = null;
let hangboardLastTickSec = null;
let lastMbStatus = 'disconnected';
let qrScanStream = null;
let qrScanFrameId = null;
let toastTimer = null;

const mainEl = document.getElementById('app-main');
const deckSegmentsEl = document.getElementById('deck-segments');
const headerLeftSlotEl = document.getElementById('header-left-slot');
const headerHrSlotEl = document.getElementById('header-hr-slot');
const modalBackdropEl = document.getElementById('modal-backdrop');
const modalBackBtnEl = document.getElementById('modal-back-btn');
const modalTitleEl = document.getElementById('modal-title');
const modalBodyEl = document.getElementById('modal-body');
const toastEl = document.getElementById('toast');

function showToast(msg) {
  if (!msg) return;
  toastEl.textContent = msg;
  toastEl.classList.add('is-visible');
  window.clearTimeout(toastTimer);
  toastTimer = window.setTimeout(() => {
    toastEl.classList.remove('is-visible');
  }, 2400);
}

function applyTheme() {
  document.documentElement.setAttribute('data-theme', state.settings.theme);
  const metaTheme = document.querySelector('meta[name="theme-color"]');
  if (metaTheme) {
    metaTheme.setAttribute('content', state.settings.theme === 'light' ? '#f4f3ee' : '#0d1115');
  }
}

function ensureOnboardingDraft() {
  if (!onboardingDraft) {
    const hasCustomProfile = Boolean(
      state.athlete?.onboarded && state.athlete?.name && state.athlete.name !== 'You'
    );
    const prefillName =
      state.athlete?.name && state.athlete.name !== 'You' ? state.athlete.name : '';
    const initGoals = hasCustomProfile
      ? getSelectableGoalsForUi(state.athlete)
      : ['hypertrophy', 'fat_loss'];
    const draft = {
      name: prefillName,
      bodyweightKg: state.athlete?.bodyweightKg || 65,
      age: state.athlete?.age || 33,
      goal: 'hypertrophy',
      goals: initGoals,
      focusAreas: hasCustomProfile && Array.isArray(state.athlete?.focusAreas)
        ? [...state.athlete.focusAreas]
        : ['glutes', 'core'],
      cardioGoal: hasCustomProfile
        ? state.athlete?.cardioGoal || 'cardio_health'
        : 'fat_burn',
      daysPerWeek: state.athlete?.daysPerWeek || 3,
      targetMinutes: state.athlete?.targetMinutes || 45,
      experience: state.athlete?.experience || 'moderate',
      climberMode: hasCustomProfile ? isClimberAthlete(state.athlete) : false,
    };
    applySelectedGoals(draft, initGoals);
    onboardingDraft = draft;
  }
  return onboardingDraft;
}

function syncOnboardingInputsFromDom() {
  const d = ensureOnboardingDraft();
  const nameIn = mainEl.querySelector('#ob-name');
  const bwIn = mainEl.querySelector('#ob-bw');
  const ageIn = mainEl.querySelector('#ob-age');
  if (nameIn) d.name = nameIn.value;
  if (bwIn && Number.isFinite(parseFloat(bwIn.value))) d.bodyweightKg = parseFloat(bwIn.value);
  if (ageIn && Number.isFinite(parseInt(ageIn.value, 10))) d.age = parseInt(ageIn.value, 10);
  return d;
}

function isBriefingSessionStale(sess, athlete, now = Date.now()) {
  if (!sess || sess.phase !== 'briefing' || sess.tempGroup?.groupSecret) return false;
  // Never expire an already-started workout paused on Overview (< 6h old)
  if (sess.startedAt && now - Number(sess.startedAt) < 6 * 3600_000) return false;
  const createdAt = Number(sess.createdAt) || 0;
  if (!createdAt) return true;
  if (now - createdAt > 3 * 3600_000) return true;
  if (new Date(createdAt).toDateString() !== new Date(now).toDateString()) return true;
  const lastW = Number(athlete?.lastWorkoutAt) || 0;
  if (
    sess.splitId === 'cardio_core' &&
    String(sess.splitReason || '').includes('ago') &&
    (!lastW || now - lastW >= 20 * 3600_000)
  ) {
    return true;
  }
  return false;
}

function ensureSession() {
  if (
    !state.activeSession ||
    !Array.isArray(state.activeSession.steps) ||
    !state.activeSession.steps.length ||
    isBriefingSessionStale(state.activeSession, state.athlete)
  ) {
    state.activeSession = createDynamicSession(state, {
      liveWearable: wearable?.getSnapshot?.() || null,
    });
    saveState(state, { touchUpdatedAt: false, skipCloudHook: true });
  }
  return state.activeSession;
}

// ============================================================================
// Wearable + Drift-Free Timer
// ============================================================================

const wearable = new WearableManager(
  () => ({
    deviceType: state.wearable.deviceType,
    restingHr: state.athlete.baselineRhr || state.athlete.todayRhr || 58,
    maxHr: state.athlete.maxHr || 188,
    bodyweightKg: state.athlete.bodyweightKg || 70,
  }),
  (snap) => {
    // Note: Live exercising RMSSD drops sharply from vagal withdrawal, so never overwrite resting `todayHrv` here.
    syncWearableUI(snap);
  }
);

const restTimer = new RestTimer(
  () => state.timer,
  (tSnap, shouldPersist) => {
    if (shouldPersist) saveState(state);
    renderStageOnly();
  },
  () => feedback.playCountdownTick(state.settings.sound),
  (tSnap) => {
    feedback.playRestDone(state.settings.sound);
    const sess = state.activeSession;
    if (sess && tSnap.mode === 'rest' && sess.phase === 'resting') {
      sess.phase = 'active';
      restTimer.stop();
      saveState(state);
      renderAll();
      showToast('Rest done · Ready for next set');
    } else if (sess && (tSnap.mode === 'warmup' || tSnap.mode === 'cardio')) {
      // Keep the user on the Warm-up / Cardio card in completed (+overtime) state
      // so they explicitly tap "Next Station →" instead of mistaking the next lift's warm-up set for confirming cardio warm-up!
      saveState(state);
      renderAll();
      showToast(
        tSnap.mode === 'warmup'
          ? 'Warm-up time up · Tap Next Station when ready'
          : 'Cardio time up · Tap Finish when ready'
      );
    }
  },
  (tSnap) => {
    if (state.settings.hrAutoExtendRest) {
      const wSnap = wearable.getSnapshot();
      const isLive = wSnap.status === 'connected' || wSnap.status === 'simulating';
      if (isLive && wSnap.bpm) {
        const brake = evaluateHrRestBrake({
          liveBpm: wSnap.bpm,
          athlete: state.athlete,
          elapsedSec: tSnap.elapsedSec,
          extensionsSoFar: tSnap.hrExtensions,
        });
        if (brake) {
          showToast(brake.reason);
          return brake;
        }
      }
    }

    // Partner timeout pacing: wait slightly if partner is still on the shared machine or finishing their station
    if (
      partnerGroupEngine?.mode === 'grouped' &&
      state.activeSession?.tempGroupPeerSnap &&
      (tSnap.hrExtensions || 0) < 2
    ) {
      const waitAdj = evaluatePartnerRestAdjustment(
        state.activeSession,
        state.activeSession.tempGroupPeerSnap,
        tSnap
      );
      if (waitAdj && waitAdj.deltaSec > 0) {
        showToast(waitAdj.reason);
        return { extendSec: waitAdj.deltaSec, reason: waitAdj.reason };
      }
    }
    return null;
  }
);

function syncHeader() {
  const sess = ensureSession();
  const wSnap = wearable.getSnapshot();
  if (deckSegmentsEl) {
    deckSegmentsEl.innerHTML = renderDeckSegments(sess, state);
  }
  if (headerLeftSlotEl) {
    headerLeftSlotEl.innerHTML = renderHeaderLeft(state, sess, wSnap);
  }
  if (headerHrSlotEl) {
    headerHrSlotEl.innerHTML = renderHeaderHrPill(wSnap, state);
  }
}

function syncWearableUI(snap) {
  const sess = ensureSession();
  if (headerHrSlotEl) {
    headerHrSlotEl.innerHTML = renderHeaderHrPill(snap, state);
  }
  if (headerLeftSlotEl) {
    headerLeftSlotEl.innerHTML = renderHeaderLeft(state, sess, snap);
  }

  if (state.athlete?.onboarded !== false && (sess.phase === 'active' || sess.phase === 'resting')) {
    renderStageOnly();
  }

  const focusedInsideModal = modalBodyEl.contains(document.activeElement) && document.activeElement?.tagName === 'INPUT';
  if (activeModal === 'wearable' && !focusedInsideModal) {
    modalBodyEl.innerHTML = renderWearableModalBody(state, snap);
  } else if (activeModal === 'settings') {
    modalBodyEl.innerHTML = renderSettingsModalBody(state, sess, snap);
  }
}

function getMyDisplayName() {
  if (state.athlete?.name && state.athlete.name !== 'You') return state.athlete.name;
  if (state.cloudSync?.name) return state.cloudSync.name;
  const em = state.cloudSync?.email || state.partnerSync?.localEmail || '';
  if (em.includes('@')) return em.split('@')[0];
  return 'Friend';
}

function getMyEmail() {
  return normalizeFriendEmail(state.cloudSync?.email || state.partnerSync?.localEmail || '');
}

function syncFriendEngineIdentity() {
  if (!state.partnerSync) {
    state.partnerSync = {
      deviceId: generateSyncDeviceId(),
      myInviteSecret: generateEphemeralSecret(14),
      localEmail: '',
    };
  }
  if (!state.partnerSync.myInviteSecret) {
    state.partnerSync.myInviteSecret = generateEphemeralSecret(14);
  }
  void partnerGroupEngine.syncIdentityAndFriends({
    deviceId: state.partnerSync.deviceId,
    myName: getMyDisplayName(),
    myEmail: getMyEmail(),
    myInviteSecret: state.partnerSync.myInviteSecret,
    friends: state.friends || [],
  });
}

function upsertFriendRecord({ pairSecret, name, email = '', rotateQr = false, silent = false }) {
  if (!pairSecret) return null;
  if (!Array.isArray(state.friends)) state.friends = [];
  const normEmail = normalizeFriendEmail(email);
  const cleanName =
    String(name || '').trim() ||
    (normEmail ? normEmail.split('@')[0].replace(/^\w/, (c) => c.toUpperCase()) : 'Friend');

  let existing = state.friends.find(
    (f) => f.pairSecret === pairSecret || (normEmail && normalizeFriendEmail(f.email) === normEmail)
  );
  if (existing) {
    existing.pairSecret = pairSecret;
    if (cleanName && cleanName !== 'Friend') existing.name = cleanName;
    if (normEmail) existing.email = normEmail;
  } else {
    existing = {
      id: `fr_${pairSecret.replace(/[^a-zA-Z0-9]/g, '').slice(0, 12)}_${Date.now().toString(36).slice(-3)}`,
      name: cleanName,
      email: normEmail,
      pairSecret,
      addedAt: Date.now(),
    };
    state.friends.push(existing);
  }

  if (rotateQr) {
    state.partnerSync.myInviteSecret = generateEphemeralSecret(14);
  }

  saveState(state);
  syncFriendEngineIdentity();
  renderAll();
  if (!silent) {
    showToast(`✓ Added ${existing.name} to Friends`);
  }
  return existing;
}

function stopQrScanner() {
  partnerUi.scanningQr = false;
  if (qrScanFrameId) {
    cancelAnimationFrame(qrScanFrameId);
    qrScanFrameId = null;
  }
  if (qrScanStream) {
    try {
      qrScanStream.getTracks().forEach((t) => t.stop());
    } catch {}
    qrScanStream = null;
  }
}

let prevPartnerMode = 'off';
const partnerGroupEngine = new OnlineFriendEngine({
  onStateChange: (pSnap) => {
    const justJoined = prevPartnerMode !== 'grouped' && pSnap.mode === 'grouped';
    prevPartnerMode = pSnap.mode;
    const sess = state.activeSession;
    if (pSnap.mode === 'grouped' && sess) {
      sess.tempGroup = {
        groupSecret: partnerGroupEngine.groupSecret,
        peerName: pSnap.peerName || 'Friend',
        friendId: pSnap.activeFriendId || '',
        joinedAt: sess.tempGroup?.joinedAt || Date.now(),
      };
      saveState(state);
      if (justJoined) {
        const mySnap = buildTemporaryGroupSnapshot(state, sess);
        if (mySnap) partnerGroupEngine.publishGroupSnapshot(mySnap, { immediate: true });
      }
    }
    if (state.athlete?.onboarded !== false) {
      renderStageOnly();
      const typingInModal =
        modalBodyEl.contains(document.activeElement) && document.activeElement?.tagName === 'INPUT';
      if (
        (activeModal === 'partner' || activeModal === 'settings' || activeModal === 'tweak') &&
        !typingInModal
      ) {
        refreshOpenModal();
      }
    }
  },
  onFriendPaired: ({ pairSecret, name, email, wasMyQrInvite, silent }) => {
    upsertFriendRecord({
      pairSecret,
      name,
      email,
      rotateQr: Boolean(wasMyQrInvite),
      silent: Boolean(silent),
    });
  },
  onFriendRequestReceived: ({ fromName }) => {
    showToast(`👋 Friend request from ${fromName}`);
  },
  onPeerGroupSnapshot: (peerMsg) => {
    if (state.athlete?.onboarded === false) return;
    const sess = ensureSession();
    const hadPartnerBefore = Boolean(sess.livePartnerName);
    const res = adaptSessionForTemporaryGroup(state, sess, peerMsg);
    if (sess.tempGroup && res.peerName) {
      sess.tempGroup.peerName = res.peerName;
    }
    saveState(state);

    if (res.changed) {
      syncHeader();
      renderStageOnly();
      const typingInModal =
        modalBodyEl.contains(document.activeElement) && document.activeElement?.tagName === 'INPUT';
      if (
        (activeModal === 'partner' || activeModal === 'settings' || activeModal === 'tweak') &&
        !typingInModal
      ) {
        refreshOpenModal();
      }
      if (res.routeChanged) {
        const snap = buildTemporaryGroupSnapshot(state, sess);
        if (snap) partnerGroupEngine.publishGroupSnapshot(snap, { immediate: true });
      }
      if (!hadPartnerBefore && res.active) {
        showToast(`👥 Training session started with ${res.peerName}`);
      }
    }
  },
  onGroupEnded: (endedBy, reason) => {
    const sess = state.activeSession;
    if (sess) {
      restoreSoloSessionFromGroup(state, sess);
      saveState(state);
    }
    renderAll();
    showToast(
      reason === 'finished'
        ? `${endedBy} finished workout · Shared session ended`
        : `${endedBy} left shared session`
    );
  },
});

function renderStageOnly() {
  const sess = ensureSession();
  mainEl.innerHTML = renderCoachStage(
    state,
    sess,
    restTimer.getSnapshot(),
    wearable.getSnapshot(),
    state.athlete?.onboarded === false ? ensureOnboardingDraft() : null,
    partnerGroupEngine.getSnapshot()
  );
}

function renderAll({ immediateSync = false } = {}) {
  syncHeader();
  renderStageOnly();
  if (activeModal) refreshOpenModal();
  syncHistoryDepth();
  if (
    partnerGroupEngine.mode === 'grouped' &&
    state.athlete?.onboarded !== false &&
    state.activeSession
  ) {
    const snap = buildTemporaryGroupSnapshot(state, state.activeSession);
    if (snap) partnerGroupEngine.publishGroupSnapshot(snap, { immediate: immediateSync });
  }
}

// ============================================================================
// Modals & Browser Back-Button History Stack
// ============================================================================

const MODAL_PARENT_LABELS = {
  settings: '‹ Settings',
  options: '‹ Options',
  tweak: '‹ Customize',
  form: '‹ Setup',
};

let modalStack = []; // [{ type, title, formUiSnap? }]
let workoutNavActive = false;
let coldBootedInWorkout = false;
let appBooted = false;
let actualBrowserDepth = 0;
let historySyncInFlight = false;
let historySyncFallbackTimer = null;

function syncWorkoutNavState() {
  const inWorkout =
    state.athlete?.onboarded !== false &&
    Boolean(state.activeSession) &&
    state.activeSession.phase !== 'briefing';
  if (!inWorkout) {
    coldBootedInWorkout = false;
    workoutNavActive = false;
  } else if (appBooted && !coldBootedInWorkout) {
    workoutNavActive = true;
  }
}

function getDesiredHistoryDepth() {
  return (workoutNavActive ? 1 : 0) + modalStack.length;
}

function syncHistoryDepth() {
  syncWorkoutNavState();
  if (!appBooted || !window.history?.pushState) return;
  if (historySyncInFlight) return;
  const desired = getDesiredHistoryDepth();

  if (actualBrowserDepth < desired) {
    while (actualBrowserDepth < desired) {
      actualBrowserDepth += 1;
      try {
        window.history.pushState({ weightsNav: true, depth: actualBrowserDepth }, '');
      } catch {
        break;
      }
    }
  } else if (actualBrowserDepth > desired) {
    const delta = desired - actualBrowserDepth;
    historySyncInFlight = true;
    window.clearTimeout(historySyncFallbackTimer);
    historySyncFallbackTimer = window.setTimeout(() => {
      if (historySyncInFlight) {
        historySyncInFlight = false;
        actualBrowserDepth = getDesiredHistoryDepth();
      }
    }, 400);
    try {
      window.history.go(delta);
    } catch {
      window.clearTimeout(historySyncFallbackTimer);
      historySyncInFlight = false;
      actualBrowserDepth = desired;
    }
  }
}

function initBrowserHistory() {
  const curState = window.history?.state;
  const restoredDepth =
    curState && curState.weightsNav && Number.isInteger(curState.depth) && curState.depth >= 0
      ? curState.depth
      : 0;
  actualBrowserDepth = restoredDepth;
  if (restoredDepth === 0 && window.history?.replaceState) {
    try {
      window.history.replaceState({ weightsNav: true, depth: 0 }, '');
    } catch {
      // Ignore history state errors
    }
  }
  appBooted = true;
  syncHistoryDepth();
}

const motherboardBle = new MotherboardBleManager((mbSnap) => {
  handleMotherboardUpdate(mbSnap);
});

function ensureHangboardSession(requestedProto = null) {
  if (!hangboardSession || requestedProto) {
    hangboardSession = buildHangboardWorkoutPlan(state.athlete, requestedProto);
  }
  return hangboardSession;
}

function stopHangboardLoop() {
  if (hangboardTimerId) {
    window.clearInterval(hangboardTimerId);
    hangboardTimerId = null;
  }
  hangboardLastTickSec = null;
}

function pauseHangboardSession() {
  stopHangboardLoop();
  if (hangboardSession && hangboardSession.phase !== 'summary') {
    hangboardSession.phase = 'armed';
    hangboardSession.phaseEndTime = null;
    hangboardSession.autoTimerMode = false;
    hangboardSession.aboveThresholdSince = null;
  }
  void motherboardBle.setLed('off');
}

function startHangboardIntervalNow() {
  const hb = ensureHangboardSession();
  const cur = hb.intervals[hb.currentIndex];
  if (!cur) return;
  const now = Date.now();
  if (!hb.startedAt) hb.startedAt = now;
  hb.phase = 'hanging';
  hb.phaseStartedAt = now;
  hb.phaseDurationSec = cur.hangSec;
  hb.phaseEndTime = now + cur.hangSec * 1000;
  hb.aboveThresholdSince = null;
  hb.repSamples = [];
  hangboardLastTickSec = null;
  feedback.vibrate(35);
  if (state.settings.sound) {
    feedback.playTone(880, 0.14, 0, 0.16, 'triangle');
  }
  ensureHangboardLoop();
  if (activeModal === 'hangboard') refreshOpenModal();
}

function completeCurrentHangRep(skipped = false) {
  const hb = hangboardSession;
  if (!hb) return;
  const cur = hb.intervals[hb.currentIndex];
  if (!cur) return;
  const now = Date.now();

  if (!skipped) {
    cur.done = true;
    const samples = hb.repSamples || [];
    if (samples.length > 0) {
      const steady = samples.filter((s) => s.t - (hb.phaseStartedAt || 0) >= 350);
      const pool = steady.length >= 2 ? steady : samples;
      cur.peakKg = Math.round(Math.max(...samples.map((s) => s.kg)) * 10) / 10;
      cur.meanKg = Math.round((pool.reduce((a, s) => a + s.kg, 0) / pool.length) * 10) / 10;
      cur.leftPct = Math.round(pool.reduce((a, s) => a + s.leftPct, 0) / pool.length);
    }
    feedback.playRestDone(state.settings.sound);
  }
  hb.repSamples = [];
  hb.aboveThresholdSince = null;
  void motherboardBle.setLed('off');

  const nextIdx = hb.currentIndex + 1;
  if (nextIdx >= hb.intervals.length) {
    stopHangboardLoop();
    hb.phase = 'summary';
    hb.phaseEndTime = null;
    if (activeModal === 'hangboard') refreshOpenModal();
    return;
  }

  hb.currentIndex = nextIdx;
  if (!skipped && cur.restSec > 0) {
    hb.phase = 'resting';
    hb.phaseStartedAt = now;
    hb.phaseDurationSec = cur.restSec;
    hb.phaseEndTime = now + cur.restSec * 1000;
    hangboardLastTickSec = null;
    ensureHangboardLoop();
  } else if (hb.autoTimerMode && motherboardBle.status !== 'connected') {
    hb.phase = 'prep';
    hb.phaseStartedAt = now;
    hb.phaseDurationSec = 3;
    hb.phaseEndTime = now + 3000;
    hangboardLastTickSec = null;
    ensureHangboardLoop();
  } else {
    stopHangboardLoop();
    hb.phase = 'armed';
    hb.phaseEndTime = null;
    if (motherboardBle.status === 'connected') {
      void motherboardBle.setLed('orange');
    }
  }
  if (activeModal === 'hangboard') refreshOpenModal();
}

function updateHangboardLiveDom() {
  if (activeModal !== 'hangboard' || !hangboardSession || hangboardSession.phase === 'summary') return;
  const cur = hangboardSession.intervals[hangboardSession.currentIndex];
  if (!cur) return;
  const mb = motherboardBle.getSnapshot();
  const isBleLive = mb.status === 'connected';
  const bw = Math.max(40, Number(state.athlete?.bodyweightKg) || 70);
  const unit = state.settings?.unit === 'lb' ? 'lb' : 'kg';
  const toU = (kg) =>
    unit === 'lb' ? `${Math.round((Number(kg) || 0) * 2.20462)}` : `${Math.round((Number(kg) || 0) * 10) / 10}`;

  const timerEl = modalBodyEl.querySelector('#hb-timer-val');
  if (timerEl) {
    const remMs = hangboardSession.phaseEndTime
      ? Math.max(0, hangboardSession.phaseEndTime - Date.now())
      : cur.hangSec * 1000;
    timerEl.textContent =
      hangboardSession.phase === 'hanging'
        ? `${(remMs / 1000).toFixed(1)}s`
        : hangboardSession.phase === 'resting' || hangboardSession.phase === 'prep'
        ? `${Math.ceil(remMs / 1000)}s`
        : `${cur.hangSec}s`;
  }

  if (!isBleLive) return;

  const meterMaxKg = Math.max(bw * 1.15, cur.targetKg * 1.45, 50);
  const curPct = Math.min(100, Math.max(0, ((Number(mb.currentKg) || 0) / meterMaxKg) * 100));
  const inZone = mb.currentKg >= cur.minKg && (cur.uncappedTop || mb.currentKg <= cur.maxKg + 2);
  const overZone = !cur.uncappedTop && mb.currentKg > cur.maxKg + 5;

  const forceEl = modalBodyEl.querySelector('#hb-force-val');
  if (forceEl) {
    forceEl.textContent = `${toU(mb.currentKg)} ${unit} (${Math.round((mb.currentKg / bw) * 100)}% BW)`;
  }

  const fillEl = modalBodyEl.querySelector('#hb-meter-fill');
  if (fillEl) {
    fillEl.style.width = `${curPct.toFixed(1)}%`;
    fillEl.classList.toggle('is-in-zone', inZone);
    fillEl.classList.toggle('is-over-zone', overZone);
  }

  const cardEl = modalBodyEl.querySelector('#hb-gauge-card');
  if (cardEl && hangboardSession.phase === 'hanging') {
    cardEl.classList.toggle('is-in-zone', inZone);
  }

  const hintEl = modalBodyEl.querySelector('#hb-zone-hint');
  if (hintEl && hangboardSession.phase === 'hanging') {
    hintEl.textContent = overZone
      ? 'Ease off slightly ↓ — keep hold submaximal!'
      : inZone
      ? '✓ Locked in green target zone — hold steady!'
      : 'Pull slightly harder ↑ into green zone';
  }

  const lrTextEl = modalBodyEl.querySelector('#hb-lr-text');
  const lrFillEl = modalBodyEl.querySelector('#hb-lr-left-fill');
  if (lrTextEl) lrTextEl.textContent = `L ${mb.leftPct}% · R ${100 - mb.leftPct}%`;
  if (lrFillEl) lrFillEl.style.width = `${mb.leftPct}%`;
}

function handleMotherboardUpdate(mbSnap) {
  const statusChanged = mbSnap.status !== lastMbStatus;
  lastMbStatus = mbSnap.status;

  if (activeModal !== 'hangboard') return;
  const hb = ensureHangboardSession();

  if (statusChanged) {
    if (mbSnap.status === 'connected' && hb.phase === 'armed') {
      void motherboardBle.setLed('orange');
    }
    refreshOpenModal();
    return;
  }

  if (mbSnap.status !== 'connected' || hb.phase === 'summary') return;

  const cur = hb.intervals[hb.currentIndex];
  if (!cur) return;
  const now = Date.now();

  if (hb.phase === 'armed') {
    const triggerThresholdKg = Math.max(7, Math.round(cur.minKg * 0.55));
    if (mbSnap.currentKg >= triggerThresholdKg) {
      if (!hb.aboveThresholdSince) {
        hb.aboveThresholdSince = now;
      } else if (now - hb.aboveThresholdSince >= 140) {
        startHangboardIntervalNow();
        return;
      }
    } else {
      hb.aboveThresholdSince = null;
    }
  } else if (hb.phase === 'hanging') {
    hb.repSamples.push({ t: now, kg: mbSnap.currentKg, leftPct: mbSnap.leftPct });
    const overZone = !cur.uncappedTop && mbSnap.currentKg > cur.maxKg + 5;
    const inZone = mbSnap.currentKg >= cur.minKg && (cur.uncappedTop || mbSnap.currentKg <= cur.maxKg + 2);
    void motherboardBle.setLed(overZone ? 'red' : inZone ? 'green' : 'orange');
  }

  updateHangboardLiveDom();
}

function tickHangboard() {
  if (!hangboardSession || !hangboardSession.phaseEndTime) {
    stopHangboardLoop();
    return;
  }
  const now = Date.now();
  const remMs = hangboardSession.phaseEndTime - now;
  const remCeil = Math.ceil(remMs / 1000);

  if (remMs > 0 && remCeil <= 3 && remCeil >= 1 && hangboardLastTickSec !== remCeil) {
    hangboardLastTickSec = remCeil;
    if (hangboardSession.phase === 'prep' || hangboardSession.phase === 'resting' || remCeil === 1) {
      feedback.playCountdownTick(state.settings.sound);
    }
  }

  if (remMs <= 0) {
    if (hangboardSession.phase === 'prep') {
      startHangboardIntervalNow();
    } else if (hangboardSession.phase === 'hanging') {
      completeCurrentHangRep(false);
    } else if (hangboardSession.phase === 'resting') {
      if (motherboardBle.status === 'connected' && !hangboardSession.autoTimerMode) {
        stopHangboardLoop();
        hangboardSession.phase = 'armed';
        hangboardSession.phaseEndTime = null;
        feedback.playLogConfirm(state.settings.sound);
        void motherboardBle.setLed('orange');
        if (activeModal === 'hangboard') refreshOpenModal();
      } else {
        hangboardSession.phase = 'prep';
        hangboardSession.phaseStartedAt = now;
        hangboardSession.phaseDurationSec = 3;
        hangboardSession.phaseEndTime = now + 3000;
        hangboardLastTickSec = null;
        if (activeModal === 'hangboard') refreshOpenModal();
      }
    }
    return;
  }

  updateHangboardLiveDom();
}

function ensureHangboardLoop() {
  if (hangboardTimerId) return;
  hangboardTimerId = window.setInterval(tickHangboard, 80);
}

function applyActiveModalUi() {
  const top = modalStack[modalStack.length - 1] || null;
  if (!top) {
    stopQrScanner();
    if (activeModal === 'hangboard') {
      pauseHangboardSession();
    }
    activeModal = null;
    modalFromSettings = false;
    editFloorPins = false;
    draggingMachineId = null;
    if (modalBackBtnEl) modalBackBtnEl.hidden = true;
    modalBackdropEl.classList.remove('is-open');
    modalBackdropEl.setAttribute('aria-hidden', 'true');
    return;
  }

  if (activeModal === 'partner' && top.type !== 'partner') {
    stopQrScanner();
  }
  if (activeModal === 'hangboard' && top.type !== 'hangboard') {
    pauseHangboardSession();
  }
  if (top.type === 'form' && top.formUiSnap) {
    formUi = { ...top.formUiSnap };
  }
  activeModal = top.type;
  const parent = modalStack.length >= 2 ? modalStack[modalStack.length - 2] : null;
  modalFromSettings = Boolean(parent);
  if (modalBackBtnEl) {
    modalBackBtnEl.hidden = !parent;
    if (parent) {
      modalBackBtnEl.textContent = MODAL_PARENT_LABELS[parent.type] || '‹ Back';
    }
  }
  modalTitleEl.textContent = top.title;
  refreshOpenModal();
  modalBackdropEl.classList.add('is-open');
  modalBackdropEl.setAttribute('aria-hidden', 'false');
}

function openModal(type, title, { fromSettings = false } = {}) {
  const curTop = modalStack[modalStack.length - 1] || null;
  if (curTop && curTop.type === 'form') {
    curTop.formUiSnap = { ...formUi };
  }

  if (type === 'settings') {
    modalStack = [{ type, title }];
  } else if (curTop && curTop.type === type) {
    curTop.title = title;
  } else if (
    curTop &&
    (fromSettings || Boolean(MODAL_PARENT_LABELS[curTop.type])) &&
    modalStack.length === 1
  ) {
    modalStack.push({ type, title });
  } else if (modalStack.length >= 2) {
    modalStack[modalStack.length - 1] = { type, title };
  } else {
    modalStack = [{ type, title }];
  }

  applyActiveModalUi();
  syncHistoryDepth();
}

function popParentModal() {
  editFloorPins = false;
  draggingMachineId = null;
  if (modalStack.length >= 2) {
    modalStack.pop();
    applyActiveModalUi();
    syncHistoryDepth();
  } else {
    openModal('settings', 'Settings');
  }
}

function refreshOpenModal() {
  const sess = ensureSession();
  const wSnap = wearable.getSnapshot();
  const pSnap = partnerGroupEngine.getSnapshot();
  if (activeModal === 'settings') {
    modalBodyEl.innerHTML = renderSettingsModalBody(state, sess, wSnap);
  } else if (activeModal === 'tweak') {
    modalBodyEl.innerHTML = renderTweakModalBody(state, sess, pSnap);
  } else if (activeModal === 'partner') {
    modalBodyEl.innerHTML = renderPartnerModalBody(state, sess, pSnap, partnerUi);
  } else if (activeModal === 'options') {
    modalBodyEl.innerHTML = renderOptionsModalBody(state, sess);
  } else if (activeModal === 'extend') {
    modalBodyEl.innerHTML = renderExtendModalBody(state, sess);
  } else if (activeModal === 'goal') {
    modalBodyEl.innerHTML = renderGoalModalBody(state);
  } else if (activeModal === 'floor') {
    modalBodyEl.innerHTML = renderFloorModalBody(state, sess, editFloorPins, selectedFloorEditId);
  } else if (activeModal === 'pain') {
    modalBodyEl.innerHTML = renderPainModalBody(state);
  } else if (activeModal === 'plan') {
    modalBodyEl.innerHTML = renderPlanModalBody(state, sess);
  } else if (activeModal === 'wearable') {
    modalBodyEl.innerHTML = renderWearableModalBody(state, wSnap);
  } else if (activeModal === 'form') {
    modalBodyEl.innerHTML = renderFormModalBody(state, sess, formUi);
  } else if (activeModal === 'hangboard') {
    modalBodyEl.innerHTML = renderHangboardModalBody(
      state,
      ensureHangboardSession(),
      motherboardBle.getSnapshot()
    );
  }
}

function closeModal() {
  modalStack = [];
  applyActiveModalUi();
  syncHistoryDepth();
}

function rebuildBriefingSession(overrides = {}) {
  const prevSplit = overrides.splitOverride || state.activeSession?.splitId;
  const prevDur = overrides.durationMin || state.activeSession?.durationTargetMin || state.athlete.targetMinutes;
  const keepGroup = state.activeSession?.tempGroup || null;
  const keepPeerSnap = state.activeSession?.tempGroupPeerSnap || null;
  restTimer.stop();
  const nextSess = createDynamicSession(state, {
    splitOverride: overrides.useRecommended ? null : prevSplit,
    durationMin: prevDur,
    liveWearable: wearable.getSnapshot(),
  });
  if (keepGroup && partnerGroupEngine.mode === 'grouped') {
    nextSess.tempGroup = keepGroup;
    if (keepPeerSnap) {
      adaptSessionForTemporaryGroup(state, nextSess, keepPeerSnap);
    }
  }
  state.activeSession = nextSess;
  saveState(state);
  renderAll({ immediateSync: true });
}

async function copyTextToClipboard(text, label) {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text);
    } else {
      const ta = document.createElement('textarea');
      ta.value = text;
      document.body.appendChild(ta);
      ta.select();
      document.execCommand('copy');
      ta.remove();
    }
    showToast(`Copied ${label}`);
  } catch {
    showToast(`Could not copy ${label}`);
  }
}

async function shareOrCopyUrl({ url, title, text, copyLabel }) {
  if (navigator.share) {
    try {
      await navigator.share({ title, text, url });
      showToast(`Shared ${copyLabel}`);
      return;
    } catch (err) {
      if (err?.name === 'AbortError') return;
    }
  }
  await copyTextToClipboard(url, copyLabel);
}

function getBaseShareUrl() {
  if (window.location?.origin && window.location.origin !== 'null' && !window.location.protocol.startsWith('file')) {
    return window.location.origin + window.location.pathname;
  }
  return 'https://sroettger.github.io/Weights/';
}

function consumeFriendInviteToken(friendTokenEnc) {
  const data = decodeSharePayload(friendTokenEnc);
  if (!data || !data.s || String(data.s).length < 6) return false;
  if (data.s === state.partnerSync?.myInviteSecret) {
    showToast('That is your own Friend QR code');
    return false;
  }
  const added = upsertFriendRecord({
    pairSecret: String(data.s),
    name: String(data.n || 'Friend'),
    email: String(data.e || ''),
    rotateQr: false,
    silent: false,
  });
  if (added) {
    void partnerGroupEngine.announceFriendPair(added.pairSecret);
    if (state.athlete?.onboarded !== false) {
      openModal('partner', 'Friends & Shared Workouts');
    }
    return true;
  }
  return false;
}

function consumeShareHash() {
  const rawHash = String(window.location.hash || '').replace(/^#/, '');
  if (!rawHash) return;
  const params = new URLSearchParams(rawHash);
  const friendEnc = params.get('fr');
  const inviteEnc = params.get('invite');
  const partnerWorkoutEnc = params.get('partner_workout');
  if (!friendEnc && !inviteEnc && !partnerWorkoutEnc) return;

  if (window.history?.replaceState) {
    const cleanUrl = window.location.pathname + window.location.search;
    try {
      window.history.replaceState(window.history.state, document.title, cleanUrl);
    } catch {
      // Ignore history state errors
    }
  }

  if (friendEnc) {
    consumeFriendInviteToken(friendEnc);
  }

  if (inviteEnc) {
    const data = decodeSharePayload(inviteEnc);
    if (data) {
      if (data.ghCid) {
        state.wearable.googleHealthClientId = String(data.ghCid);
      }
      if (data.ghSec) {
        state.wearable.googleHealthClientSecret = String(data.ghSec);
      }
      saveState(state);
      renderAll();
      showToast(
        data.ghCid
          ? 'Google Health setup credentials imported!'
          : 'Welcome! Build your custom plan below.'
      );
    }
  }

  if (partnerWorkoutEnc) {
    const payload = decodeSharePayload(partnerWorkoutEnc);
    if (payload && Array.isArray(payload.steps)) {
      if (state.athlete?.onboarded === false) {
        pendingPartnerWorkout = payload;
        renderAll();
      } else {
        const synced = buildSyncedPartnerSession(state, payload, wearable.getSnapshot());
        if (synced) {
          restTimer.stop();
          state.activeSession = synced;
          saveState(state);
          if (activeModal) closeModal();
          renderAll();
        }
      }
    }
  }
}

let cloudPushTimer = null;
let cloudSyncInFlight = false;
let lastCloudDigest = computeCloudPayloadDigest(buildCloudPayloadFromState(state));

function startGoogleSignIn({ promptMode = 'auto' } = {}) {
  if (state.athlete?.onboarded === false) {
    syncOnboardingInputsFromDom();
  }
  const clientId =
    String(state.wearable?.googleHealthClientId || DEFAULT_GOOGLE_CLIENT_ID).trim() ||
    DEFAULT_GOOGLE_CLIENT_ID;
  const clientSecret = String(state.wearable?.googleHealthClientSecret || '').trim();
  const redirectUri = window.location.origin + window.location.pathname;
  const loginHint = String(state.cloudSync?.email || '').trim();
  const hasExistingRefreshToken = Boolean(state.cloudSync?.auth?.refreshToken);

  WearableManager.startGoogleHealthOAuth({
    clientId,
    clientSecret,
    redirectUri,
    purpose: 'cloud',
    includeCloudSync: true,
    loginHint,
    promptMode,
    hasExistingRefreshToken,
  })
    .then((authUrl) => {
      window.location.href = authUrl;
    })
    .catch((err) => {
      showToast(err?.message || 'Could not start Google Sign-In');
    });
}

function startGoogleHealthConnect({ promptMode = 'auto' } = {}) {
  const clientId =
    String(state.wearable?.googleHealthClientId || DEFAULT_GOOGLE_CLIENT_ID).trim() ||
    DEFAULT_GOOGLE_CLIENT_ID;
  const clientSecret = String(state.wearable?.googleHealthClientSecret || '').trim();
  const redirectUri = window.location.origin + window.location.pathname;
  const loginHint =
    promptMode === 'select_account' ? '' : String(state.cloudSync?.email || '').trim();
  const hasExistingRefreshToken = Boolean(state.wearable?.googleHealthAuth?.refreshToken);

  WearableManager.startGoogleHealthOAuth({
    clientId,
    clientSecret,
    redirectUri,
    purpose: 'health',
    includeCloudSync: false,
    loginHint,
    promptMode,
    hasExistingRefreshToken,
  })
    .then((authUrl) => {
      window.location.href = authUrl;
    })
    .catch((err) => {
      showToast(err?.message || 'Could not start Google Health OAuth');
    });
}

async function syncGoogleAccountAndCloud({ silent = false, pushOnly = false } = {}) {
  if (cloudSyncInFlight) return false;
  const token = await WearableManager.ensureValidCloudToken(state.cloudSync, state.wearable);
  if (!token) {
    if (!silent) {
      startGoogleSignIn({ promptMode: 'auto' });
    }
    return false;
  }

  const grantedScope = String(state.cloudSync?.auth?.scope || '');
  const canUseDrive = hasDriveAppDataScope(grantedScope);

  cloudSyncInFlight = true;
  try {
    if (pushOnly) {
      if (!canUseDrive || state.athlete?.onboarded === false) return false;
      const payload = buildCloudPayloadFromState(state);
      const digest = computeCloudPayloadDigest(payload);
      if (digest === lastCloudDigest) return true;
      const pushed = await pushCloudStateToDrive(token, payload, state.cloudSync?.driveFileId);
      if (pushed.ok) {
        lastCloudDigest = digest;
        state.cloudSync.driveFileId = pushed.fileId || state.cloudSync.driveFileId || '';
        state.cloudSync.lastSyncedAt = Date.now();
        state.cloudSync.lastError = '';
        state.cloudSync.driveApiEnableUrl = '';
        saveState(state, { touchUpdatedAt: false, skipCloudHook: true });
        if (activeModal === 'settings') refreshOpenModal();
        return true;
      }
      if (pushed.status === 401 && state.cloudSync?.auth) {
        state.cloudSync.auth.accessToken = '';
        state.cloudSync.auth.expiresAt = 0;
        saveState(state, { touchUpdatedAt: false, skipCloudHook: true });
      } else {
        state.cloudSync.lastError = pushed.message || 'Cloud sync failed';
        state.cloudSync.driveApiEnableUrl = pushed.enableUrl || '';
        saveState(state, { touchUpdatedAt: false, skipCloudHook: true });
        if (activeModal === 'settings') refreshOpenModal();
      }
      return false;
    }

    const userProfile = await fetchGoogleUserProfile(token).catch((err) => {
      if (err?.status === 401 && state.cloudSync?.auth) {
        state.cloudSync.auth.accessToken = '';
        state.cloudSync.auth.expiresAt = 0;
      }
      return null;
    });

    if (!canUseDrive) {
      if (userProfile) {
        state.cloudSync = {
          ...(state.cloudSync || {}),
          sub: userProfile.sub || state.cloudSync?.sub || '',
          email: userProfile.email || state.cloudSync?.email || '',
          name: userProfile.name || state.cloudSync?.name || '',
          picture: userProfile.picture || state.cloudSync?.picture || '',
          lastError: 'Authorize Google Drive backup in Settings to sync across devices',
        };
        saveState(state, { touchUpdatedAt: false, skipCloudHook: true });
        renderAll();
      }
      if (!silent) {
        showToast('Signed in · Authorize Cloud Backup in Settings to sync workouts');
      }
      return false;
    }

    const pulled = await pullCloudStateFromDrive(token, state.cloudSync?.driveFileId);
    if (!pulled.ok) {
      if (userProfile) {
        state.cloudSync.sub = userProfile.sub || state.cloudSync.sub || '';
        state.cloudSync.email = userProfile.email || state.cloudSync.email || '';
        state.cloudSync.name = userProfile.name || state.cloudSync.name || '';
        state.cloudSync.picture = userProfile.picture || state.cloudSync.picture || '';
      }
      state.cloudSync.lastError = pulled.message || 'Cloud sync unavailable';
      state.cloudSync.driveApiEnableUrl = pulled.enableUrl || '';
      saveState(state, { touchUpdatedAt: false, skipCloudHook: true });
      renderAll();
      if (!silent) showToast(pulled.message || 'Cloud sync failed');
      return false;
    }

    const mergedRes = mergeCloudAndLocalState(state, pulled.payload, userProfile);
    Object.assign(state, mergedRes.state);
    if (pulled.fileId) state.cloudSync.driveFileId = pulled.fileId;

    if (state.athlete?.onboarded === false && userProfile?.name) {
      const d = ensureOnboardingDraft();
      if (!d.name) d.name = userProfile.name;
    }

    if (mergedRes.restoredFromCloud) {
      onboardingDraft = null;
    }

    if (mergedRes.shouldRebuildBriefing && state.athlete?.onboarded !== false) {
      state.activeSession = createDynamicSession(state, {
        liveWearable: wearable.getSnapshot(),
      });
    }

    const curPayload = buildCloudPayloadFromState(state);
    const curDigest = computeCloudPayloadDigest(curPayload);
    const pulledDigest = computeCloudPayloadDigest(pulled.payload);

    if (
      state.athlete?.onboarded !== false &&
      (mergedRes.needsInitialUpload || curDigest !== pulledDigest)
    ) {
      const pushed = await pushCloudStateToDrive(
        token,
        curPayload,
        state.cloudSync.driveFileId
      );
      if (pushed.ok) {
        state.cloudSync.driveFileId = pushed.fileId || state.cloudSync.driveFileId || '';
        lastCloudDigest = curDigest;
      }
    } else {
      lastCloudDigest = curDigest;
    }

    state.cloudSync.lastSyncedAt = Date.now();
    state.cloudSync.lastError = '';
    state.cloudSync.driveApiEnableUrl = '';
    saveState(state, { touchUpdatedAt: false, skipCloudHook: true });
    applyTheme();
    renderAll();

    if (!silent) {
      const who = state.cloudSync.name || state.cloudSync.email || 'Google';
      if (state.athlete?.onboarded === false) {
        showToast(`Signed in as ${who} · Choose your goals below`);
      } else if (mergedRes.restoredFromCloud) {
        showToast(`☁️ Restored ${who}'s plan & workout history`);
      } else {
        showToast(`☁️ Cloud synced (${who})`);
      }
    }
    return true;
  } finally {
    cloudSyncInFlight = false;
  }
}

function scheduleCloudPush({ immediate = false } = {}) {
  const auth = state.cloudSync?.auth;
  if (!auth || !hasDriveAppDataScope(auth.scope) || state.athlete?.onboarded === false) return;
  const hasValidOrRefresh =
    Boolean(auth.refreshToken) || (auth.accessToken && Number(auth.expiresAt) > Date.now() + 15000);
  if (!hasValidOrRefresh) return;

  const nextDigest = computeCloudPayloadDigest(buildCloudPayloadFromState(state));
  if (nextDigest === lastCloudDigest) return;

  if (cloudPushTimer) {
    clearTimeout(cloudPushTimer);
    cloudPushTimer = null;
  }
  if (immediate) {
    void syncGoogleAccountAndCloud({ silent: true, pushOnly: true });
  } else {
    cloudPushTimer = setTimeout(() => {
      cloudPushTimer = null;
      void syncGoogleAccountAndCloud({ silent: true, pushOnly: true });
    }, 1500);
  }
}

setSaveStateListener(() => {
  scheduleCloudPush({ immediate: false });
});

document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible') {
    if ('serviceWorker' in navigator && window.location.protocol.startsWith('http')) {
      navigator.serviceWorker
        .getRegistration()
        .then((reg) => reg?.update().catch(() => {}))
        .catch(() => {});
    }
    if (state.athlete?.onboarded !== false) {
      if (isBriefingSessionStale(state.activeSession, state.athlete)) {
        ensureSession();
        renderAll();
      } else if (document.activeElement?.tagName !== 'INPUT') {
        renderStageOnly();
      }
    }
    const auth = state.cloudSync?.auth;
    const hasToken =
      Boolean(auth?.refreshToken) ||
      (auth?.accessToken && Number(auth.expiresAt) > Date.now() + 60_000);
    const sinceCloud = Date.now() - (Number(state.cloudSync?.lastSyncedAt) || 0);
    if (hasToken && hasDriveAppDataScope(auth?.scope) && sinceCloud > 5 * 60_000) {
      void syncGoogleAccountAndCloud({ silent: true });
    }
  }
});

async function syncGoogleHealthNow({ silent = false, allowInteractiveConnect = false, openModalOnError = false } = {}) {
  try {
    const token = await WearableManager.ensureValidGoogleHealthToken(state.wearable);
    if (!token) {
      if (allowInteractiveConnect && !silent) {
        startGoogleHealthConnect({ promptMode: 'auto' });
        return null;
      }
      if (!silent) showToast('Session expired — tap Connect Google Health');
      return null;
    }
    const summary = await WearableManager.fetchGoogleHealthSummary(token, {
      localHistory: state.history,
      uploadedSessionIds: state.wearable.uploadedSessionIds || {},
    });
    state.wearable.googleHealthSummary = summary;
    state.wearable.googleHealthLastError = null;
    WearableManager.applySummaryToAthlete(state.athlete, summary);
    if (state.athlete.baselineRhr) state.wearable.restingHr = state.athlete.baselineRhr;

    if (!state.activeSession || (state.activeSession.phase === 'briefing' && !state.activeSession.startedAt)) {
      state.activeSession = createDynamicSession(state, {
        liveWearable: wearable.getSnapshot(),
      });
    }
    saveState(state);
    renderAll();

    if (!silent) {
      const bits = [];
      if (summary.sleep?.lastNightHours) bits.push(`Sleep ${summary.sleep.lastNightHours}h`);
      if (summary.restingHr) bits.push(`RHR ${summary.restingHr}`);
      if (summary.hrvMs) bits.push(`HRV ${summary.hrvMs}ms`);
      showToast(bits.length ? `Google Health · ${bits.join(' · ')}` : 'Google Health synced');
    }
    return summary;
  } catch (err) {
    if (err?.status === 401 || err?.reason === 'DISALLOWED_OAUTH_SCOPES') {
      state.wearable.googleHealthAuth = null;
      state.wearable.googleHealthLastError = null;
      saveState(state);
      renderAll();
      if (allowInteractiveConnect && !silent) {
        startGoogleHealthConnect({ promptMode: 'auto' });
        return null;
      }
    } else {
      state.wearable.googleHealthLastError = {
        reason: err?.reason || '',
        message: err?.message || 'Google Health sync failed',
        signupUrl: err?.signupUrl || 'https://fitbit.google.com/auth/signup',
        at: Date.now(),
      };
      saveState(state, { touchUpdatedAt: false, skipCloudHook: true });
      renderAll();
      if (openModalOnError && !silent && state.athlete?.onboarded !== false) {
        openModal('wearable', 'Google Health & Watch HR');
      }
    }
    if (!silent) {
      showToast(err?.message ? `Sync failed: ${err.message}` : 'Google Health sync failed');
    }
    return null;
  }
}

async function pushSessionToGoogleHealth(historyEntry, { silent = false } = {}) {
  if (!historyEntry) return false;
  if (!state.wearable.uploadedSessionIds) state.wearable.uploadedSessionIds = {};
  if (state.wearable.uploadedSessionIds[historyEntry.id]) {
    if (!silent) showToast('Already logged in Google Health');
    return true;
  }

  try {
    const token = await WearableManager.ensureValidGoogleHealthToken(state.wearable);
    if (!token) {
      if (!silent) showToast('Reconnect Google Health to push workouts');
      return false;
    }
    const res = await WearableManager.pushWorkoutToGoogleHealth(token, historyEntry, {
      startedAt: historyEntry.startedAt,
      bodyweightKg: state.athlete.bodyweightKg || 70,
    });
    state.wearable.uploadedSessionIds[historyEntry.id] = res.name || true;
    saveState(state);
    if (activeModal) refreshOpenModal();
    if (!silent) showToast('Workout logged to Google Health');
    return true;
  } catch (err) {
    if (err?.reason === 'DISALLOWED_OAUTH_SCOPES') {
      state.wearable.googleHealthAuth = null;
      saveState(state);
    }
    if (!silent) {
      showToast(err?.message || 'Could not write workout to Google Health');
    }
    return false;
  }
}

// ============================================================================
// Event Delegation
// ============================================================================

document.addEventListener('click', (event) => {
  const btn = event.target.closest('[data-action]');
  if (!btn) return;
  const action = btn.dataset.action;
  const sess = ensureSession();

  switch (action) {
    case 'open-settings-modal':
      editFloorPins = false;
      openModal('settings', 'Settings');
      break;
    case 'back-to-settings':
      popParentModal();
      break;
    case 'open-tweak-modal':
      openModal('tweak', 'Customize Today');
      break;
    case 'open-options-modal':
      openModal('options', 'Station Options');
      break;
    case 'open-extend-modal':
      openModal('extend', 'Extend Workout');
      break;
    case 'extend-session': {
      const kind = btn.dataset.kind || 'lift';
      const stationId = btn.dataset.machineId || '';
      const minutes = parseInt(btn.dataset.minutes, 10) || 10;
      const protocol = btn.dataset.protocol || 'zone2';
      const wasSummary = sess.phase === 'summary';
      if (wasSummary) {
        restTimer.stop();
        if (state.settings.wakeLock) feedback.setWakeLock(true);
      }
      const msg = appendExtensionStepToSession(state, sess, {
        kind,
        stationId,
        minutes,
        protocol,
      });
      closeModal();
      saveState(state);
      renderAll({ immediateSync: true });
      if (msg) showToast(msg);
      break;
    }
    case 'open-goal-modal':
      openModal('goal', 'Program & Profile', { fromSettings: activeModal === 'settings' });
      break;
    case 'open-partner-modal':
      openModal('partner', 'Friends & Shared Workouts', { fromSettings: activeModal === 'settings' });
      break;
    case 'open-floor-modal':
      openModal('floor', 'Manegg Motion Floor Map', { fromSettings: activeModal === 'settings' });
      break;
    case 'open-pain-modal':
      openModal('pain', 'Joint Pain Protection', { fromSettings: activeModal === 'settings' });
      break;
    case 'open-plan-modal':
      openModal('plan', 'Queue & History', { fromSettings: activeModal === 'settings' });
      break;
    case 'open-wearable-modal':
      openModal('wearable', 'Google Health & Watch HR', { fromSettings: activeModal === 'settings' });
      break;
    case 'open-hangboard-modal': {
      const hb = ensureHangboardSession();
      if (motherboardBle.status === 'connected' && hb.phase === 'armed') {
        void motherboardBle.setLed('orange');
      }
      openModal('hangboard', 'Morning Finger Session', {
        fromSettings: activeModal === 'settings' || activeModal === 'tweak',
      });
      break;
    }
    case 'hb-connect-ble': {
      feedback.ensureAudio();
      void motherboardBle.connect().then(() => {
        if (activeModal === 'hangboard') refreshOpenModal();
      });
      break;
    }
    case 'hb-disconnect-ble': {
      motherboardBle.disconnect();
      if (activeModal === 'hangboard') refreshOpenModal();
      break;
    }
    case 'hb-tare-ble': {
      motherboardBle.tare();
      showToast('Motherboard zeroed (0.0 kg)');
      if (activeModal === 'hangboard') refreshOpenModal();
      break;
    }
    case 'hb-select-protocol': {
      const proto = btn.dataset.protocol;
      if (proto && HANGBOARD_PROTOCOLS[proto]) {
        pauseHangboardSession();
        hangboardSession = buildHangboardWorkoutPlan(state.athlete, proto);
        if (motherboardBle.status === 'connected') {
          void motherboardBle.setLed('orange');
        }
        refreshOpenModal();
      }
      break;
    }
    case 'hb-nudge-target': {
      const hb = ensureHangboardSession();
      const dir = Number(btn.dataset.dir) >= 0 ? 1 : -1;
      const stepDelta = state.settings.unit === 'lb' ? dir * (2 / 2.20462) : dir * 1.0;
      state.athlete.fingerTraining = normalizeFingerTraining(
        state.athlete.fingerTraining,
        state.athlete.bodyweightKg
      );
      state.athlete.fingerTraining.targetOffsetKg =
        Math.round(((state.athlete.fingerTraining.targetOffsetKg || 0) + stepDelta) * 2) / 2;
      for (let i = hb.currentIndex; i < hb.intervals.length; i += 1) {
        const it = hb.intervals[i];
        const halfBand = it.uncappedTop ? 0 : Math.max(2, (it.maxKg - it.minKg) / 2);
        it.targetKg = Math.max(5, Math.round((it.targetKg + stepDelta) * 2) / 2);
        it.minKg = Math.max(4, Math.round((it.targetKg - (halfBand || 2.5)) * 2) / 2);
        if (!it.uncappedTop) {
          it.maxKg = Math.round((it.targetKg + halfBand) * 2) / 2;
        }
      }
      saveState(state, { skipCloudHook: true });
      refreshOpenModal();
      break;
    }
    case 'hb-start-auto': {
      feedback.ensureAudio();
      const hb = ensureHangboardSession();
      hb.autoTimerMode = true;
      const now = Date.now();
      if (!hb.startedAt) hb.startedAt = now;
      hb.phase = 'prep';
      hb.phaseStartedAt = now;
      hb.phaseDurationSec = 3;
      hb.phaseEndTime = now + 3000;
      hangboardLastTickSec = null;
      ensureHangboardLoop();
      refreshOpenModal();
      break;
    }
    case 'hb-pause-auto': {
      pauseHangboardSession();
      refreshOpenModal();
      break;
    }
    case 'hb-skip-step': {
      const hb = ensureHangboardSession();
      if (hb.phase === 'resting') {
        const now = Date.now();
        if (motherboardBle.status === 'connected' && !hb.autoTimerMode) {
          stopHangboardLoop();
          hb.phase = 'armed';
          hb.phaseEndTime = null;
          void motherboardBle.setLed('orange');
        } else {
          hb.phase = 'prep';
          hb.phaseStartedAt = now;
          hb.phaseDurationSec = 3;
          hb.phaseEndTime = now + 3000;
          hangboardLastTickSec = null;
          ensureHangboardLoop();
        }
        refreshOpenModal();
      } else {
        // If skipping while hanging, record completed rep; if armed/prep in timer mode, allow quick-mark of work rep or skip warmup
        const cur = hb.intervals[hb.currentIndex];
        const markDone = hb.phase === 'hanging' || (!hb.autoTimerMode && cur?.kind === 'work' && motherboardBle.status !== 'connected');
        completeCurrentHangRep(!markDone);
      }
      break;
    }
    case 'hb-reset-session': {
      pauseHangboardSession();
      hangboardSession = buildHangboardWorkoutPlan(state.athlete, hangboardSession?.protocolId || null);
      if (motherboardBle.status === 'connected') {
        void motherboardBle.setLed('orange');
      }
      refreshOpenModal();
      break;
    }
    case 'hb-save-session': {
      pauseHangboardSession();
      const res = finalizeHangboardWorkout(state, hangboardSession);
      hangboardSession = null;
      closeModal();
      saveState(state);
      renderAll({ immediateSync: true });
      showToast(res?.note || 'Morning finger session saved');
      break;
    }

    // Onboarding wizard actions
    case 'start-onboarding-wizard': {
      state.athlete.onboarded = false;
      onboardingDraft = null;
      saveState(state);
      closeModal();
      renderAll();
      break;
    }
    case 'onboard-set-goal': {
      const d = syncOnboardingInputsFromDom();
      const clicked = btn.dataset.goal || 'hypertrophy';
      const cur = new Set(getSelectableGoalsForUi(d));
      if (cur.has(clicked)) {
        if (cur.size > 1) cur.delete(clicked);
      } else {
        cur.add(clicked);
      }
      applySelectedGoals(d, [...cur]);
      if (hasAthleteGoal(d, 'endurance')) {
        d.cardioGoal = 'cardio_health';
      } else if (hasAthleteGoal(d, 'fat_loss')) {
        d.cardioGoal = 'fat_burn';
      } else {
        d.cardioGoal = 'cardio_health';
      }
      renderStageOnly();
      break;
    }
    case 'onboard-toggle-focus': {
      const d = syncOnboardingInputsFromDom();
      const area = btn.dataset.area;
      if (area === 'balanced') {
        d.focusAreas = [];
      } else {
        const cur = new Set(d.focusAreas || []);
        if (cur.has(area)) {
          cur.delete(area);
        } else {
          cur.add(area);
        }
        d.focusAreas = [...cur];
      }
      renderStageOnly();
      break;
    }
    case 'onboard-set-days': {
      const d = syncOnboardingInputsFromDom();
      d.daysPerWeek = parseInt(btn.dataset.days, 10) || 3;
      renderStageOnly();
      break;
    }
    case 'onboard-set-mins': {
      const d = syncOnboardingInputsFromDom();
      d.targetMinutes = parseInt(btn.dataset.min, 10) || 45;
      renderStageOnly();
      break;
    }
    case 'onboard-set-exp': {
      const d = syncOnboardingInputsFromDom();
      d.experience = btn.dataset.exp || 'moderate';
      renderStageOnly();
      break;
    }
    case 'onboard-toggle-climber': {
      const d = syncOnboardingInputsFromDom();
      d.climberMode = !d.climberMode;
      renderStageOnly();
      break;
    }

    // Online Friends & Shared Workout Session actions
    case 'start-friend-session': {
      const fid = btn.dataset.friendId;
      const friend = (state.friends || []).find((f) => f.id === fid);
      if (friend) {
        syncFriendEngineIdentity();
        void partnerGroupEngine.startSessionWithFriend(friend);
        showToast(`Sent workout invite to ${friend.name}`);
      }
      break;
    }
    case 'accept-friend-session': {
      const fid = btn.dataset.friendId;
      if (fid) {
        syncFriendEngineIdentity();
        void partnerGroupEngine.acceptSessionInvite(fid);
      }
      break;
    }
    case 'dismiss-friend-session': {
      const fid = btn.dataset.friendId;
      if (fid) {
        partnerGroupEngine.dismissSessionInvite(fid);
      }
      break;
    }
    case 'accept-friend-request': {
      const fromEmail = normalizeFriendEmail(btn.dataset.email || '');
      const fromName = String(btn.dataset.name || '').trim();
      const myEmail = getMyEmail();
      if (fromEmail && myEmail) {
        const pairSecret = deriveEmailPairSecret(myEmail, fromEmail);
        partnerGroupEngine.dismissFriendRequest(fromEmail);
        const added = upsertFriendRecord({
          pairSecret,
          name: fromName,
          email: fromEmail,
        });
        if (added) {
          void partnerGroupEngine.announceFriendPair(pairSecret);
        }
      }
      break;
    }
    case 'dismiss-friend-request': {
      partnerGroupEngine.dismissFriendRequest(btn.dataset.email || '');
      break;
    }
    case 'remove-friend': {
      const fid = btn.dataset.friendId;
      const target = (state.friends || []).find((f) => f.id === fid);
      if (target) {
        if (partnerGroupEngine.activeFriendId === fid && partnerGroupEngine.mode !== 'off') {
          void partnerGroupEngine.leaveGroup({ notifyPeer: true });
          restoreSoloSessionFromGroup(state, sess);
        }
        state.friends = (state.friends || []).filter((f) => f.id !== fid);
        saveState(state);
        syncFriendEngineIdentity();
        renderAll();
        showToast(`Removed ${target.name}`);
      }
      break;
    }
    case 'set-friend-add-tab': {
      stopQrScanner();
      partnerUi.addTab = btn.dataset.tab === 'email' ? 'email' : 'qr';
      refreshOpenModal();
      break;
    }
    case 'share-friend-qr-link': {
      syncFriendEngineIdentity();
      const qrToken = encodeSharePayload({
        v: 1,
        s: state.partnerSync.myInviteSecret,
        n: getMyDisplayName(),
        e: getMyEmail(),
      });
      const url = `${getBaseShareUrl()}#fr=${qrToken}`;
      void shareOrCopyUrl({
        url,
        title: 'Weights — Add Me as a Friend',
        text: `Tap to add ${getMyDisplayName()} as a workout friend in Weights:`,
        copyLabel: 'Friend Invite Link',
      });
      break;
    }
    case 'start-qr-scanner': {
      if (!('BarcodeDetector' in window) || !navigator.mediaDevices?.getUserMedia) {
        showToast('Point your phone Camera app directly at your friend’s QR code');
        break;
      }
      partnerUi.scanningQr = true;
      refreshOpenModal();
      navigator.mediaDevices
        .getUserMedia({ video: { facingMode: 'environment' } })
        .then((stream) => {
          if (!partnerUi.scanningQr) {
            stream.getTracks().forEach((t) => t.stop());
            return;
          }
          qrScanStream = stream;
          const video = modalBodyEl.querySelector('#qr-scan-video');
          if (!video) return;
          video.srcObject = stream;
          void video.play();
          const detector = new window.BarcodeDetector({ formats: ['qr_code'] });
          const scanLoop = () => {
            if (!partnerUi.scanningQr || !video) return;
            detector
              .detect(video)
              .then((codes) => {
                for (const c of codes || []) {
                  const raw = String(c.rawValue || '');
                  const m = raw.match(/[#?&]fr=([A-Za-z0-9_-]+)/);
                  if (m?.[1]) {
                    stopQrScanner();
                    consumeFriendInviteToken(m[1]);
                    refreshOpenModal();
                    return;
                  }
                }
                if (partnerUi.scanningQr) {
                  qrScanFrameId = requestAnimationFrame(scanLoop);
                }
              })
              .catch(() => {
                if (partnerUi.scanningQr) {
                  qrScanFrameId = requestAnimationFrame(scanLoop);
                }
              });
          };
          qrScanFrameId = requestAnimationFrame(scanLoop);
        })
        .catch(() => {
          stopQrScanner();
          refreshOpenModal();
          showToast('Camera permission denied — use your phone Camera app instead');
        });
      break;
    }
    case 'stop-qr-scanner': {
      stopQrScanner();
      refreshOpenModal();
      break;
    }
    case 'leave-partner-group': {
      const wasGrouped = partnerGroupEngine.mode === 'grouped' || Boolean(sess.tempGroup);
      void partnerGroupEngine.leaveGroup({ notifyPeer: wasGrouped });
      restoreSoloSessionFromGroup(state, sess);
      saveState(state);
      renderAll();
      showToast(wasGrouped ? 'Left shared session · Solo plan restored' : 'Workout invite cancelled');
      break;
    }
    case 'share-device-invite': {
      const url = getBaseShareUrl();
      void shareOrCopyUrl({
        url,
        title: 'Weights — AI Gym Coach',
        text: 'Open Weights to build your custom plan & sign in with Google:',
        copyLabel: 'App Link',
      });
      break;
    }
    case 'google-signin':
    case 'google-quick-sync': {
      startGoogleSignIn({ promptMode: 'auto' });
      break;
    }
    case 'gh-quick-connect': {
      startGoogleHealthConnect({ promptMode: 'auto' });
      break;
    }
    case 'gh-reconsent': {
      startGoogleHealthConnect({ promptMode: 'consent' });
      break;
    }
    case 'gh-switch-account': {
      startGoogleHealthConnect({ promptMode: 'select_account' });
      break;
    }
    case 'google-sync-now': {
      showToast('Syncing with Google Cloud…');
      void syncGoogleAccountAndCloud({ silent: false }).then((ok) => {
        if (ok && isPureGoogleHealthScope(state.wearable?.googleHealthAuth?.scope)) {
          void syncGoogleHealthNow({ silent: true });
        }
      });
      break;
    }
    case 'google-switch-account': {
      startGoogleSignIn({ promptMode: 'select_account' });
      break;
    }
    case 'google-signout': {
      state.cloudSync = {
        auth: null,
        sub: '',
        email: '',
        name: '',
        picture: '',
        driveFileId: '',
        lastSyncedAt: 0,
        lastError: '',
        driveApiEnableUrl: '',
      };
      state.wearable.googleHealthAuth = null;
      saveState(state, { touchUpdatedAt: false, skipCloudHook: true });
      renderAll();
      showToast('Signed out of Google · Local data kept on this device');
      break;
    }
    case 'open-form-modal': {
      const curSt = getActiveStep(sess);
      formUi = {
        tab: btn.dataset.tab || 'guide',
        machineId: curSt?.stationId || 'm_ab_crunch',
        stepIndex: sess.currentStepIndex,
        query: '',
        rawText: '',
      };
      openModal('form', 'Station Setup & Map');
      break;
    }
    case 'open-form-modal-for': {
      const sIdx = btn.dataset.stepIndex !== undefined ? parseInt(btn.dataset.stepIndex, 10) : null;
      formUi = {
        tab: btn.dataset.tab || 'guide',
        machineId: btn.dataset.machineId || 'm_ab_crunch',
        stepIndex: Number.isFinite(sIdx) ? sIdx : null,
        query: '',
        rawText: '',
      };
      openModal('form', 'Station Setup & Map');
      break;
    }
    case 'set-form-tab': {
      formUi.tab = btn.dataset.tab || 'guide';
      refreshOpenModal();
      break;
    }
    case 'select-form-issue': {
      formUi.query = btn.dataset.issue || '';
      formUi.rawText = '';
      refreshOpenModal();
      break;
    }
    case 'confirm-guide-seen': {
      const mId = btn.dataset.machineId || formUi.machineId;
      if (mId) {
        if (!state.athlete.formNotes) state.athlete.formNotes = {};
        state.athlete.formNotes[mId] = {
          ...(state.athlete.formNotes[mId] || {}),
          seenGuide: true,
        };
        saveState(state);
      }
      closeModal();
      renderStageOnly();
      break;
    }
    case 'clear-pinned-cue': {
      const mId = btn.dataset.machineId || formUi.machineId;
      if (mId && state.athlete.formNotes?.[mId]) {
        delete state.athlete.formNotes[mId].pinnedCue;
        const curSt = getActiveStep(sess);
        if (curSt && curSt.stationId === mId) {
          const m = getMachineById(mId);
          curSt.cue = m?.cue || '';
          curSt.liveNote = '';
        }
        saveState(state);
        refreshOpenModal();
        renderStageOnly();
      }
      break;
    }
    case 'apply-form-fix': {
      const cue = btn.dataset.cue || '';
      const dropLoad = btn.dataset.drop === 'true';
      const curSt = getActiveStep(sess);
      if (curSt && (!formUi.machineId || formUi.machineId === curSt.stationId)) {
        const msg = applyFormAdjustment(
          sess,
          state.athlete,
          { pinCue: cue, dropLoad },
          state.floorOverrides,
          state.settings.unit
        );
        saveState(state);
        closeModal();
        renderAll();
        showToast(msg);
      } else if (formUi.machineId) {
        if (!state.athlete.formNotes) state.athlete.formNotes = {};
        state.athlete.formNotes[formUi.machineId] = {
          ...(state.athlete.formNotes[formUi.machineId] || {}),
          seenGuide: true,
          pinnedCue: cue,
        };
        saveState(state);
        closeModal();
        showToast('Reminder saved for machine');
      }
      break;
    }
    case 'apply-form-swap': {
      const swapToId = btn.dataset.swapId;
      const msg = applyFormAdjustment(
        sess,
        state.athlete,
        { swapToId, rememberSwap: true },
        state.floorOverrides
      );
      saveState(state);
      closeModal();
      renderAll();
      showToast(msg);
      break;
    }
    case 'close-modal':
      closeModal();
      break;

    // Briefing & Station Deck overview controls
    case 'return-to-briefing': {
      sess.phase = 'briefing';
      saveState(state);
      renderAll();
      break;
    }
    case 'resume-session': {
      feedback.ensureAudio();
      if (state.settings.wakeLock) feedback.setWakeLock(true);
      void wearable.tryAutoConnectGrantedDevice();
      const tSnap = restTimer.getSnapshot();
      sess.phase = tSnap.running && tSnap.mode === 'rest' ? 'resting' : 'active';
      if (!sess.startedAt) sess.startedAt = Date.now();
      saveState(state);
      renderAll();
      break;
    }
    case 'briefing-swap-step': {
      const idx = parseInt(btn.dataset.index, 10);
      const msg = swapBriefingStep(state, sess, idx);
      if (activeModal === 'form' && sess.steps[idx]) {
        formUi.machineId = sess.steps[idx].stationId;
        formUi.query = '';
        formUi.rawText = '';
      }
      saveState(state);
      renderAll();
      if (msg) showToast(msg);
      break;
    }
    case 'briefing-remove-step': {
      const idx = parseInt(btn.dataset.index, 10);
      const msg = removeBriefingStep(state, sess, idx);
      saveState(state);
      renderAll();
      if (msg) showToast(msg);
      break;
    }
    case 'apply-briefing-chip': {
      const fb = btn.dataset.feedback || '';
      const msg = applyPreWorkoutFeedback(state, sess, fb, wearable.getSnapshot());
      saveState(state);
      renderAll();
      if (msg) showToast(msg);
      break;
    }
    case 'select-split': {
      const splitId = btn.dataset.split;
      restTimer.stop();
      state.activeSession = createDynamicSession(state, {
        splitOverride: splitId,
        durationMin: sess.durationTargetMin,
        liveWearable: wearable.getSnapshot(),
      });
      saveState(state);
      renderAll();
      break;
    }
    case 'select-duration': {
      const mins = parseInt(btn.dataset.min, 10) || 45;
      state.athlete.targetMinutes = mins;
      restTimer.stop();
      state.activeSession = createDynamicSession(state, {
        splitOverride: sess.splitId,
        durationMin: mins,
        liveWearable: wearable.getSnapshot(),
      });
      saveState(state);
      renderAll();
      break;
    }
    case 'toggle-partner-quick': {
      state.partner.enabled = !state.partner.enabled;
      rebuildBriefingSession();
      showToast(state.partner.enabled ? 'Partner mode on' : 'Solo mode');
      break;
    }
    case 'start-session': {
      feedback.ensureAudio();
      if (state.settings.wakeLock) feedback.setWakeLock(true);
      void wearable.tryAutoConnectGrantedDevice();
      if (sess.startedAt) {
        const tSnap = restTimer.getSnapshot();
        sess.phase = tSnap.running && tSnap.mode === 'rest' ? 'resting' : 'active';
      } else {
        restTimer.stop();
        wearable.resetSessionMetrics();
        sess.startedAt = Date.now();
        sess.phase = 'active';
        sess.currentStepIndex = 0;
      }
      saveState(state);
      renderAll();
      break;
    }

    // Timed Warm-up / Cardio controls
    case 'start-timed-step': {
      feedback.ensureAudio();
      const step = getActiveStep(sess);
      if (step && (step.type === 'warmup' || step.type === 'cardio')) {
        restTimer.start(step.durationSec, { mode: step.type, label: step.type });
        saveState(state);
        renderStageOnly();
      }
      break;
    }
    case 'complete-timed-step': {
      restTimer.stop();
      completeCurrentStep(sess, state.athlete);
      if (activeModal === 'options') closeModal();
      saveState(state);
      renderAll();
      break;
    }

    // Strength station controls (1-tap rep logging!)
    case 'nudge-load': {
      const dir = Number(btn.dataset.dir ?? btn.dataset.delta ?? 1) >= 0 ? 1 : -1;
      const step = getActiveStep(sess);
      const info = getCurrentSetInfo(step);
      if (step && info) {
        const machine = getEffectiveMachineSpec(getMachineById(step.stationId), state.floorOverrides);
        for (let i = info.arrayIndex; i < step.sets.length; i += 1) {
          const s = step.sets[i];
          if (!s.done && s.kind === info.set.kind) {
            s.weightKg = nudgeWeightKg(machine, s.weightKg, dir, state.settings.unit);
          }
        }
        if (info.isWarmup && dir > 0) {
          const minWorkKg = nudgeWeightKg(machine, info.set.weightKg, +1, state.settings.unit);
          for (let i = info.arrayIndex + 1; i < step.sets.length; i += 1) {
            const s = step.sets[i];
            if (!s.done && s.kind === 'work' && (Number(s.weightKg) || 0) < minWorkKg) {
              s.weightKg = minWorkKg;
            }
          }
        }
        saveState(state);
        renderStageOnly();
      }
      break;
    }
    case 'log-reps': {
      feedback.ensureAudio();
      feedback.playSetComplete(state.settings.sound);
      const actualReps = parseInt(btn.dataset.reps, 10) || 8;
      const outcome = recordLiftSetAndAdapt(
        sess,
        state.athlete,
        { actualReps },
        state.settings.unit
      );
      if (outcome) {
        if (outcome.coachBanner) showToast(outcome.coachBanner);
        if (!outcome.finishedSession && outcome.restSec > 0) {
          let restDur = outcome.restSec;
          let partnerPaceNote = '';
          const peerSnap = sess.tempGroupPeerSnap;
          if (
            partnerGroupEngine.mode === 'grouped' &&
            peerSnap &&
            peerSnap.phase !== 'summary' &&
            Number(peerSnap.stepIdx) > (sess.currentStepIndex || 0) &&
            restDur >= 85
          ) {
            restDur = Math.max(65, restDur - 15);
            partnerPaceNote = `⚡ −15s rest · ${peerSnap.name || 'Partner'} ready for next station`;
          }
          restTimer.start(restDur, { mode: 'rest', label: 'Rest' });
          if (partnerPaceNote) state.timer.hrReason = partnerPaceNote;
        } else {
          restTimer.stop();
        }
      }
      saveState(state);
      renderAll({ immediateSync: true });
      break;
    }

    // Rest timer & 1-tap first-exposure calibration controls
    case 'calibrate-lift': {
      const level = btn.dataset.calibrate || 'good';
      const msg = applyLiftCalibration(sess, state.athlete, level, state.settings.unit);
      saveState(state);
      renderStageOnly();
      if (msg) showToast(msg);
      break;
    }
    case 'timer-adjust': {
      const delta = parseInt(btn.dataset.delta, 10) || 0;
      restTimer.adjust(delta);
      break;
    }
    case 'end-rest-now': {
      restTimer.stop();
      sess.phase = 'active';
      saveState(state);
      renderAll({ immediateSync: true });
      break;
    }

    // Live Coach Adaptation Triggers
    case 'swap-step-to': {
      const targetMachineId = btn.dataset.machineId || '';
      const rawStepIdx = parseInt(btn.dataset.stepIndex, 10);
      const stepIdx = Number.isFinite(rawStepIdx) ? rawStepIdx : sess.currentStepIndex;
      if (stepIdx === sess.currentStepIndex && sess.phase !== 'briefing') {
        restTimer.stop();
      }
      const msg = swapStepToMachine(state, sess, stepIdx, targetMachineId, {
        markCurrentBusy: Boolean(sess.startedAt),
      });
      if (activeModal === 'options') {
        closeModal();
      } else if (activeModal === 'form') {
        if (sess.phase === 'briefing') {
          formUi.machineId = targetMachineId;
          formUi.query = '';
          formUi.rawText = '';
          closeModal();
        } else {
          closeModal();
        }
      }
      saveState(state);
      renderAll({ immediateSync: true });
      if (msg) showToast(msg);
      break;
    }
    case 'machine-busy': {
      restTimer.stop();
      const msg = rerouteBusyStation(sess, state.athlete, state.floorOverrides);
      if (activeModal === 'options') closeModal();
      saveState(state);
      renderAll({ immediateSync: true });
      showToast(msg);
      break;
    }
    case 'report-pain': {
      const joint = btn.dataset.joint;
      restTimer.stop();
      const msg = applyPainProtection(sess, state.athlete, joint, state.floorOverrides);
      saveState(state);
      closeModal();
      renderAll({ immediateSync: true });
      showToast(msg);
      break;
    }
    case 'clear-pain-flags': {
      state.athlete.jointFlags = {};
      saveState(state);
      refreshOpenModal();
      showToast('Protected areas cleared');
      break;
    }
    case 'compress-time': {
      const msg = compressRemainingSession(sess);
      saveState(state);
      closeModal();
      renderAll({ immediateSync: true });
      showToast(msg);
      break;
    }
    case 'skip-step': {
      restTimer.stop();
      completeCurrentStep(sess, state.athlete);
      if (activeModal === 'options') closeModal();
      saveState(state);
      renderAll({ immediateSync: true });
      showToast('Skipped exercise');
      break;
    }
    case 'finish-and-save-session': {
      restTimer.stop();
      feedback.setWakeLock(false);
      if (partnerGroupEngine.mode !== 'off') {
        void partnerGroupEngine.leaveGroup({ notifyPeer: true });
      }
      finalizeSessionToPlan(state, sess, wearable.getSnapshot());
      const justSaved = state.history[0] || null;
      // Next workout always starts 100% solo and independent!
      state.activeSession = createDynamicSession(state, { liveWearable: wearable.getSnapshot() });
      saveState(state);
      scheduleCloudPush({ immediate: true });
      renderAll();
      showToast('Workout saved · Next session ready');
      if (
        justSaved &&
        state.wearable?.googleHealthAutoWrite !== false &&
        hasGoogleHealthScope(state.wearable?.googleHealthAuth?.scope) &&
        (state.wearable?.googleHealthAuth?.accessToken || state.wearable?.googleHealthAuth?.refreshToken)
      ) {
        void pushSessionToGoogleHealth(justSaved, { silent: false });
      }
      break;
    }

    // Goal & 8-Week Block modal controls
    case 'set-athlete-goal': {
      const nextGoal = btn.dataset.goal || 'hypertrophy';
      const cur = new Set(getSelectableGoalsForUi(state.athlete));
      if (cur.has(nextGoal)) {
        if (cur.size > 1) cur.delete(nextGoal);
      } else {
        cur.add(nextGoal);
      }
      if (typeof state.athlete.climberMode !== 'boolean') {
        state.athlete.climberMode = isClimberAthlete(state.athlete);
      }
      applySelectedGoals(state.athlete, [...cur]);
      if (hasAthleteGoal(state.athlete, 'endurance')) {
        state.athlete.cardioGoal = 'cardio_health';
      } else if (hasAthleteGoal(state.athlete, 'fat_loss') && state.athlete.cardioGoal !== 'minimal') {
        state.athlete.cardioGoal = 'fat_burn';
      }
      if (!hasAthleteGoal(state.athlete, 'max_strength') && state.athlete.mesocycle.week > 5) {
        state.athlete.mesocycle.week = ((state.athlete.mesocycle.week - 1) % 5) + 1;
      }
      if (sess.phase === 'briefing' && !sess.startedAt) rebuildBriefingSession({ useRecommended: true });
      else saveState(state);
      refreshOpenModal();
      break;
    }
    case 'toggle-climber-mode': {
      state.athlete.climberMode = !isClimberAthlete(state.athlete);
      hangboardSession = null;
      if (sess.phase === 'briefing' && !sess.startedAt) {
        rebuildBriefingSession({ useRecommended: true });
      } else {
        saveState(state);
        renderStageOnly();
      }
      refreshOpenModal();
      break;
    }
    case 'set-meso-block': {
      const blk = parseInt(btn.dataset.block, 10) || 1;
      state.athlete.mesocycle.week = blk === 2 ? 5 : 1;
      state.athlete.mesocycle.sessionInWeek = 1;
      if (sess.phase === 'briefing' && !sess.startedAt) rebuildBriefingSession();
      else saveState(state);
      refreshOpenModal();
      break;
    }
    case 'set-meso-week': {
      const w = parseInt(btn.dataset.week, 10) || 1;
      state.athlete.mesocycle.week = w;
      state.athlete.mesocycle.sessionInWeek = 1;
      if (sess.phase === 'briefing' && !sess.startedAt) rebuildBriefingSession();
      else saveState(state);
      refreshOpenModal();
      break;
    }
    case 'toggle-in-season': {
      state.athlete.inSeasonNeuralOnly = !state.athlete.inSeasonNeuralOnly;
      if (state.athlete.inSeasonNeuralOnly && state.athlete.mesocycle.week < 5) {
        state.athlete.mesocycle.week = 5;
        state.athlete.mesocycle.sessionInWeek = 1;
      }
      if (sess.phase === 'briefing' && !sess.startedAt) rebuildBriefingSession();
      else saveState(state);
      refreshOpenModal();
      break;
    }
    case 'toggle-focus-area': {
      const area = btn.dataset.area;
      if (area === 'balanced') {
        state.athlete.focusAreas = [];
      } else {
        const cur = new Set(state.athlete.focusAreas || []);
        if (cur.has(area)) {
          cur.delete(area);
        } else {
          cur.add(area);
        }
        state.athlete.focusAreas = [...cur];
      }
      if (sess.phase === 'briefing' && !sess.startedAt) rebuildBriefingSession({ useRecommended: true });
      else saveState(state);
      refreshOpenModal();
      break;
    }
    case 'set-cardio-goal': {
      state.athlete.cardioGoal = btn.dataset.cardio;
      if (sess.phase === 'briefing' && !sess.startedAt) rebuildBriefingSession();
      else saveState(state);
      refreshOpenModal();
      break;
    }
    case 'toggle-partner-mode': {
      const myNameIn = modalBodyEl.querySelector('#pf-my-name');
      const pNameIn = modalBodyEl.querySelector('#pf-partner-name');
      if (myNameIn && myNameIn.value.trim()) state.athlete.name = myNameIn.value.trim();
      if (pNameIn && pNameIn.value.trim()) state.partner.name = pNameIn.value.trim();
      state.partner.enabled = !state.partner.enabled;
      if (sess.phase === 'briefing' && !sess.startedAt) {
        rebuildBriefingSession();
      } else {
        saveState(state);
        refreshOpenModal();
      }
      break;
    }
    case 'toggle-partner-area': {
      const area = btn.dataset.area;
      const cur = new Set(state.partner.focusAreas || []);
      if (cur.has(area)) {
        if (cur.size > 1) cur.delete(area);
      } else {
        cur.add(area);
      }
      state.partner.focusAreas = [...cur];
      saveState(state);
      refreshOpenModal();
      break;
    }

    // Floor calibration & propose-changes controls
    case 'toggle-floor-edit': {
      editFloorPins = !editFloorPins;
      if (editFloorPins && !selectedFloorEditId) {
        selectedFloorEditId = getActiveStep(sess)?.stationId || GYM_MACHINES[0].id;
      }
      refreshOpenModal();
      break;
    }
    case 'copy-floor-diff': {
      const diff = buildFloorDiffSummary(state.floorOverrides);
      if (!diff) {
        showToast('No layout edits yet');
        break;
      }
      if (navigator.clipboard?.writeText) {
        navigator.clipboard
          .writeText(diff)
          .then(() => showToast('Copied proposed changes — paste in chat!'))
          .catch(() => showToast('Could not access clipboard'));
      } else {
        const ta = document.createElement('textarea');
        ta.value = diff;
        document.body.appendChild(ta);
        ta.select();
        document.execCommand('copy');
        ta.remove();
        showToast('Copied proposed changes — paste in chat!');
      }
      break;
    }
    case 'reset-floor-pins': {
      state.floorOverrides = {};
      saveState(state);
      refreshOpenModal();
      renderStageOnly();
      showToast('Floor map reset');
      break;
    }

    // Plan queue & settings modal controls
    case 'jump-step': {
      const idx = parseInt(btn.dataset.index, 10);
      if (Number.isFinite(idx) && sess.steps[idx]) {
        restTimer.stop();
        sess.currentStepIndex = idx;
        if (!sess.startedAt) sess.startedAt = Date.now();
        sess.phase = 'active';
        saveState(state);
        closeModal();
        renderAll();
      }
      break;
    }
    case 'regenerate-session': {
      modalStack = [];
      applyActiveModalUi();
      rebuildBriefingSession({ useRecommended: true });
      showToast('Fresh workout generated');
      break;
    }
    case 'toggle-setting': {
      const key = btn.dataset.key;
      if (key in state.settings) {
        state.settings[key] = !state.settings[key];
        saveState(state);
        refreshOpenModal();
      }
      break;
    }
    case 'toggle-theme': {
      state.settings.theme = state.settings.theme === 'light' ? 'dark' : 'light';
      applyTheme();
      saveState(state);
      refreshOpenModal();
      break;
    }
    case 'toggle-unit': {
      state.settings.unit = state.settings.unit === 'lb' ? 'kg' : 'lb';
      saveState(state);
      refreshOpenModal();
      renderStageOnly();
      break;
    }
    case 'reset-all': {
      if (window.confirm('Reset profile & workout history to defaults?')) {
        restTimer.stop();
        const savedGhCid = state.wearable?.googleHealthClientId || '';
        const savedGhSec = state.wearable?.googleHealthClientSecret || '';
        Object.assign(state, createDefaultState());
        state.wearable.googleHealthClientId = savedGhCid;
        state.wearable.googleHealthClientSecret = savedGhSec;
        onboardingDraft = null;
        state.activeSession = createDynamicSession(state);
        saveState(state);
        applyTheme();
        closeModal();
        renderAll();
        showToast('Reset complete');
      }
      break;
    }

    // Wearable actions
    case 'set-wearable-device': {
      const dev = btn.dataset.device;
      if (dev === 'garmin_venu_4s' || dev === 'fitbit_air') {
        state.wearable.deviceType = dev;
        saveState(state);
        syncWearableUI(wearable.getSnapshot());
      }
      break;
    }
    case 'wearable-quick-connect': {
      const canReuse = Boolean(wearable.getSnapshot().canReconnect);
      wearable.connectBle({ reuseDevice: canReuse }).then((ok) => {
        const snap = wearable.getSnapshot();
        if (ok) {
          if (snap.detectedType && snap.detectedType !== state.wearable.deviceType) {
            state.wearable.deviceType = snap.detectedType;
            saveState(state);
            syncWearableUI(wearable.getSnapshot());
          }
          showToast(`${snap.deviceName || 'Watch'} connected`);
        } else if (snap.status === 'error') {
          openModal('wearable', 'Watch HR & Google Health');
        }
      });
      break;
    }
    case 'wearable-connect-ble':
    case 'wearable-reconnect-ble': {
      const reuseDevice = action === 'wearable-reconnect-ble';
      wearable.connectBle({ reuseDevice }).then((ok) => {
        if (ok) {
          const snap = wearable.getSnapshot();
          if (snap.detectedType && snap.detectedType !== state.wearable.deviceType) {
            state.wearable.deviceType = snap.detectedType;
            saveState(state);
            syncWearableUI(wearable.getSnapshot());
          }
          showToast(`${snap.deviceName || 'Watch'} connected`);
        }
      });
      break;
    }
    case 'wearable-simulate': {
      wearable.startSimulation(() => restTimer.getSnapshot().running && restTimer.getSnapshot().mode === 'rest');
      showToast('Demo HR active');
      break;
    }
    case 'wearable-disconnect': {
      const wasConnecting = wearable.getSnapshot().status === 'connecting';
      wearable.disconnect();
      showToast(wasConnecting ? 'Pairing cancelled' : 'Watch disconnected');
      break;
    }

    // Google Health API v4 actions
    case 'gh-sync-now': {
      showToast('Syncing Google Health…');
      void syncGoogleHealthNow({ silent: false, allowInteractiveConnect: true });
      break;
    }
    case 'gh-toggle-autowrite': {
      state.wearable.googleHealthAutoWrite = state.wearable.googleHealthAutoWrite === false;
      saveState(state);
      refreshOpenModal();
      showToast(
        state.wearable.googleHealthAutoWrite
          ? 'Auto-push workouts to Google Health: On'
          : 'Auto-push workouts: Off'
      );
      break;
    }
    case 'gh-push-session': {
      const sid = btn.dataset.sessionId;
      const entry = state.history.find((h) => h.id === sid);
      if (entry) {
        void pushSessionToGoogleHealth(entry, { silent: false });
      }
      break;
    }
    case 'delete-history-session': {
      const sid = btn.dataset.sessionId;
      if (sid) {
        if (!Array.isArray(state.deletedHistoryIds)) state.deletedHistoryIds = [];
        if (!state.deletedHistoryIds.includes(sid)) state.deletedHistoryIds.push(sid);
        state.history = (state.history || []).filter((h) => h && h.id !== sid);
        reconcileWorkoutHistoryAndLastAt(state);
        if (sess && sess.phase === 'briefing' && !sess.startedAt) {
          state.activeSession = createDynamicSession(state, {
            liveWearable: wearable.getSnapshot(),
          });
        }
        saveState(state);
        scheduleCloudPush({ immediate: true });
        renderAll();
        refreshOpenModal();
        showToast('Removed workout from history');
      }
      break;
    }
    case 'gh-copy-redirect': {
      const uri = window.location.origin + window.location.pathname;
      void copyTextToClipboard(uri, 'Redirect URI');
      break;
    }
    case 'gh-copy-scopes': {
      void copyTextToClipboard(GOOGLE_HEALTH_SCOPE_LIST.join('\n'), '4 Google Health scopes');
      break;
    }
    case 'gh-disconnect': {
      state.wearable.googleHealthAuth = null;
      state.wearable.googleHealthLastError = null;
      saveState(state);
      refreshOpenModal();
      showToast('Google Health disconnected');
      break;
    }

    default:
      break;
  }
});

mainEl.addEventListener('submit', (event) => {
  if (event.target.id === 'onboarding-form') {
    event.preventDefault();
    const d = syncOnboardingInputsFromDom();
    const fd = new FormData(event.target);
    const cleanName = String(fd.get('name') || d.name || '').trim();
    const bw = Math.min(180, Math.max(35, Math.round((parseFloat(String(fd.get('bodyweightKg'))) || d.bodyweightKg || 65) * 2) / 2));
    const age = Math.min(95, Math.max(14, parseInt(String(fd.get('age')), 10) || d.age || 33));
    const maxHr = estimateMaxHrFromAge(age);

    const selectedGoals = getSelectableGoalsForUi(d);
    const nextAthlete = {
      ...state.athlete,
      onboarded: true,
      name: cleanName || 'You',
      bodyweightKg: bw,
      age,
      maxHr,
      experience: d.experience || 'moderate',
      climberMode: Boolean(d.climberMode),
      cardioGoal:
        d.cardioGoal ||
        (selectedGoals.includes('fat_loss') && !selectedGoals.includes('endurance')
          ? 'fat_burn'
          : 'cardio_health'),
      focusAreas: Array.isArray(d.focusAreas) ? [...d.focusAreas] : ['glutes', 'core'],
      daysPerWeek: d.daysPerWeek || 3,
      targetMinutes: d.targetMinutes || 45,
      lastWorkoutAt: null,
      lastSplitId: null,
      lastUpperSplitId: null,
      mesocycle: { week: 1, sessionInWeek: 1, totalCompleted: 0 },
      lifts: buildPersonalizedInitialLifts(bw, d.experience || 'moderate'),
    };
    applySelectedGoals(nextAthlete, selectedGoals);
    state.athlete = nextAthlete;
    state.wearable.maxHr = maxHr;
    state.history = [];
    onboardingDraft = null;

    if (pendingPartnerWorkout) {
      state.activeSession = buildSyncedPartnerSession(state, pendingPartnerWorkout, wearable.getSnapshot());
      pendingPartnerWorkout = null;
    } else {
      state.activeSession = createDynamicSession(state, {
        durationMin: state.athlete.targetMinutes,
        liveWearable: wearable.getSnapshot(),
      });
    }
    saveState(state);
    scheduleCloudPush({ immediate: true });
    renderAll();
    showToast(cleanName ? `Welcome ${cleanName} · Custom plan ready!` : 'Custom plan ready!');
    return;
  }

  if (event.target.id === 'briefing-feedback-form') {
    event.preventDefault();
    const fd = new FormData(event.target);
    const raw = String(fd.get('feedback') || '').trim();
    if (raw) {
      const sess = ensureSession();
      const msg = applyPreWorkoutFeedback(state, sess, raw, wearable.getSnapshot());
      saveState(state);
      renderAll();
      if (msg) showToast(msg);
    }
  }
});

modalBodyEl.addEventListener('submit', (event) => {
  event.preventDefault();
  const fd = new FormData(event.target);

  if (event.target.id === 'briefing-feedback-form') {
    const raw = String(fd.get('feedback') || '').trim();
    if (raw) {
      const sess = ensureSession();
      const msg = applyPreWorkoutFeedback(state, sess, raw, wearable.getSnapshot());
      saveState(state);
      renderAll();
      if (msg) showToast(msg);
    }
    return;
  }

  if (event.target.id === 'goal-form') {
    const prevAge = state.athlete.age || 34;
    const prevAutoMaxHr = estimateMaxHrFromAge(prevAge);
    const aName = String(fd.get('athleteName') || '').trim();
    state.athlete.name = aName || 'You';
    state.athlete.daysPerWeek = Math.min(6, Math.max(2, parseInt(String(fd.get('daysPerWeek')), 10) || 3));
    const bwVal = parseFloat(String(fd.get('bodyweightKg')));
    if (Number.isFinite(bwVal)) {
      state.athlete.bodyweightKg = Math.min(180, Math.max(35, Math.round(bwVal * 2) / 2));
    }
    const ageVal = parseInt(String(fd.get('age')), 10);
    if (Number.isFinite(ageVal)) {
      const clampedAge = Math.min(95, Math.max(14, ageVal));
      state.athlete.age = clampedAge;
      if (!state.athlete.maxHr || state.athlete.maxHr === 188 || state.athlete.maxHr === prevAutoMaxHr) {
        const predictedMhr = estimateMaxHrFromAge(clampedAge);
        state.athlete.maxHr = predictedMhr;
        state.wearable.maxHr = predictedMhr;
      }
    }
    state.athlete.todayRhr = Math.min(110, Math.max(35, parseInt(String(fd.get('todayRhr')), 10) || 58));
    const hrvRaw = String(fd.get('todayHrv') || '').trim();
    state.athlete.todayHrv = hrvRaw ? Math.min(180, Math.max(15, parseInt(hrvRaw, 10))) : null;
    const baseHrvRaw = String(fd.get('baselineHrv') || '').trim();
    if (baseHrvRaw) {
      state.athlete.baselineHrv = Math.min(180, Math.max(15, parseInt(baseHrvRaw, 10) || 58));
    }

    modalStack = [];
    applyActiveModalUi();
    rebuildBriefingSession({ useRecommended: true });
    showToast('Plan & workout updated');
    return;
  }

  if (event.target.id === 'add-friend-email-form') {
    const rawMyEmail = String(fd.get('myEmail') || state.cloudSync?.email || state.partnerSync?.localEmail || '').trim();
    const rawFriendEmail = String(fd.get('friendEmail') || '').trim();
    const rawFriendName = String(fd.get('friendName') || '').trim();

    const myNorm = normalizeFriendEmail(rawMyEmail);
    const friendNorm = normalizeFriendEmail(rawFriendEmail);
    if (!myNorm) {
      showToast('Enter your email or Sign in with Google first');
      return;
    }
    if (!friendNorm || friendNorm === myNorm) {
      showToast('Enter a valid friend email address');
      return;
    }
    if (!state.cloudSync?.email) {
      state.partnerSync.localEmail = myNorm;
    }
    const pairSecret = deriveEmailPairSecret(myNorm, friendNorm);
    const added = upsertFriendRecord({
      pairSecret,
      name: rawFriendName,
      email: friendNorm,
    });
    if (added) {
      syncFriendEngineIdentity();
      void partnerGroupEngine.announceFriendPair(pairSecret, { targetEmail: friendNorm });
    }
    return;
  }

  if (event.target.id === 'wearable-hr-form') {
    const rhr = Math.min(110, Math.max(35, parseInt(String(fd.get('restingHr')), 10) || 58));
    const mhr = Math.min(220, Math.max(120, parseInt(String(fd.get('maxHr')), 10) || 188));
    const baseHrvRaw = String(fd.get('baselineHrv') || '').trim();
    const prevBase = state.athlete.baselineRhr;
    state.athlete.baselineRhr = rhr;
    if (!state.athlete.todayRhr || state.athlete.todayRhr === prevBase) {
      state.athlete.todayRhr = rhr;
    }
    state.athlete.maxHr = mhr;
    if (baseHrvRaw) {
      state.athlete.baselineHrv = Math.min(180, Math.max(15, parseInt(baseHrvRaw, 10) || 58));
    }
    state.wearable.restingHr = rhr;
    state.wearable.maxHr = mhr;
    saveState(state);
    syncWearableUI(wearable.getSnapshot());
    showToast('HR & HRV settings saved');
    return;
  }

  if (event.target.id === 'form-issue-form') {
    const raw = String(fd.get('issueText') || '').trim();
    if (raw) {
      formUi.rawText = raw;
      formUi.query = raw;
      refreshOpenModal();
    }
    return;
  }

  if (event.target.id === 'google-health-form') {
    let clientId = String(fd.get('clientId') || '').trim();
    let clientSecret = String(fd.get('clientSecret') || '').trim();

    const parsedJson = WearableManager.parseOAuthClientJson(clientId);
    if (parsedJson) {
      clientId = parsedJson.clientId;
      if (parsedJson.clientSecret) clientSecret = parsedJson.clientSecret;
    }

    state.wearable.googleHealthClientId = clientId;
    state.wearable.googleHealthClientSecret = clientSecret;
    saveState(state);

    if (!clientId) {
      showToast('Enter OAuth Client ID or paste Google JSON');
      return;
    }

    const redirectUri = window.location.origin + window.location.pathname;
    WearableManager.startGoogleHealthOAuth({
      clientId,
      clientSecret,
      redirectUri,
      purpose: 'health',
      includeCloudSync: false,
      loginHint: String(state.cloudSync?.email || '').trim(),
      promptMode: 'consent',
    })
      .then((authUrl) => {
        window.location.href = authUrl;
      })
      .catch((err) => {
        showToast(err?.message || 'Could not start Google OAuth');
      });
  }
});

modalBodyEl.addEventListener('input', (event) => {
  if (event.target.id === 'gh-client-id') {
    const parsed = WearableManager.parseOAuthClientJson(event.target.value);
    if (parsed) {
      event.target.value = parsed.clientId;
      const secEl = modalBodyEl.querySelector('#gh-client-secret');
      if (secEl && parsed.clientSecret) secEl.value = parsed.clientSecret;
      state.wearable.googleHealthClientId = parsed.clientId;
      if (parsed.clientSecret) state.wearable.googleHealthClientSecret = parsed.clientSecret;
      saveState(state);
      showToast('Extracted Client ID & Secret from JSON');
    }
  }
});

modalBodyEl.addEventListener('change', (event) => {
  const id = event.target.id;
  if (id === 'form-station-select') {
    formUi.machineId = event.target.value;
    formUi.stepIndex = null;
    formUi.query = '';
    formUi.rawText = '';
    refreshOpenModal();
    return;
  }

  if (id === 'floor-station-select') {
    selectedFloorEditId = event.target.value;
    refreshOpenModal();
    return;
  }

  if (id === 'floor-matrix-select' || id === 'floor-pos-x' || id === 'floor-pos-y' || id === 'floor-note-input') {
    const sess = ensureSession();
    const selId = selectedFloorEditId || getActiveStep(sess)?.stationId || GYM_MACHINES[0].id;
    selectedFloorEditId = selId;
    const baseM = getMachineById(selId) || GYM_MACHINES[0];
    const curOv = { ...(state.floorOverrides[selId] || {}) };
    const curPos = getEffectivePos(baseM, state.floorOverrides);

    if (id === 'floor-matrix-select') {
      curOv.matrixCode = event.target.value;
    } else if (id === 'floor-pos-x') {
      curOv.x = Math.round((parseFloat(event.target.value) || curPos.x) * 10) / 10;
      curOv.y = curPos.y;
    } else if (id === 'floor-pos-y') {
      curOv.x = curPos.x;
      curOv.y = Math.round((parseFloat(event.target.value) || curPos.y) * 10) / 10;
    } else if (id === 'floor-note-input') {
      curOv.note = String(event.target.value || '').trim();
    }

    state.floorOverrides[selId] = curOv;
    saveState(state);
    refreshOpenModal();
    renderStageOnly();
    return;
  }

  if (id === 'floor-sec1-w' || id === 'floor-sec1-d' || id === 'floor-room-w' || id === 'floor-room-h') {
    const curDims = getEffectiveFloorDims(state.floorOverrides);
    const nextRoom = { ...(state.floorOverrides.__room || curDims) };
    if (id === 'floor-sec1-w') nextRoom.sec1Width = parseFloat(event.target.value) || curDims.sec1Width;
    if (id === 'floor-sec1-d') nextRoom.sec1Depth = parseFloat(event.target.value) || curDims.sec1Depth;
    if (id === 'floor-room-w') nextRoom.width = parseFloat(event.target.value) || curDims.width;
    if (id === 'floor-room-h') nextRoom.height = parseFloat(event.target.value) || curDims.height;
    state.floorOverrides.__room = nextRoom;
    saveState(state);
    refreshOpenModal();
    renderStageOnly();
  }
});

modalBodyEl.addEventListener('pointerdown', (e) => {
  if (!editFloorPins) return;
  const pin = e.target.closest('[data-fp-machine]');
  if (!pin) return;
  draggingMachineId = pin.dataset.fpMachine;
  selectedFloorEditId = draggingMachineId;
  didDragPin = false;
  pin.setPointerCapture?.(e.pointerId);
});

modalBodyEl.addEventListener('pointermove', (e) => {
  if (!editFloorPins || !draggingMachineId) return;
  const svg = modalBodyEl.querySelector('.floor-svg');
  if (!svg) return;
  const rect = svg.getBoundingClientRect();
  if (!rect.width || !rect.height) return;

  didDragPin = true;
  const dims = getEffectiveFloorDims(state.floorOverrides);
  const normX = Math.max(0.03, Math.min(0.97, (e.clientX - rect.left) / rect.width));
  const normY = Math.max(0.04, Math.min(0.96, (e.clientY - rect.top) / rect.height));
  state.floorOverrides[draggingMachineId] = {
    ...(state.floorOverrides[draggingMachineId] || {}),
    x: Math.round(normX * dims.width * 10) / 10,
    y: Math.round(normY * dims.height * 10) / 10,
  };
  refreshOpenModal();
});

window.addEventListener('pointerup', () => {
  if (draggingMachineId) {
    const m = getMachineById(draggingMachineId);
    const moved = didDragPin;
    draggingMachineId = null;
    didDragPin = false;
    saveState(state);
    refreshOpenModal();
    renderStageOnly();
    if (m && moved) showToast(`Moved ${m.shortName}`);
  }
});

modalBackdropEl.addEventListener('click', (e) => {
  if (e.target === modalBackdropEl) closeModal();
});

document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape' && activeModal) closeModal();
});

window.addEventListener('popstate', (event) => {
  const st = event.state;
  actualBrowserDepth =
    st && st.weightsNav && Number.isInteger(st.depth) && st.depth >= 0 ? st.depth : 0;

  if (historySyncInFlight) {
    window.clearTimeout(historySyncFallbackTimer);
    historySyncInFlight = false;
    syncHistoryDepth();
    return;
  }

  const baseDepth = workoutNavActive ? 1 : 0;

  if (actualBrowserDepth > baseDepth) {
    const targetModalLen = actualBrowserDepth - baseDepth;
    if (targetModalLen < modalStack.length) {
      editFloorPins = false;
      draggingMachineId = null;
      modalStack = modalStack.slice(0, targetModalLen);
      applyActiveModalUi();
      return;
    }
    syncHistoryDepth();
    return;
  }

  if (actualBrowserDepth === baseDepth && modalStack.length > 0) {
    modalStack = [];
    applyActiveModalUi();
    return;
  }

  if (actualBrowserDepth === 0 && workoutNavActive) {
    if (modalStack.length > 0) {
      modalStack = [];
      applyActiveModalUi();
    }
    workoutNavActive = false;
    if (state.activeSession && state.activeSession.phase !== 'briefing') {
      state.activeSession.phase = 'briefing';
      saveState(state);
      renderAll();
    }
    return;
  }

  if (actualBrowserDepth > getDesiredHistoryDepth()) {
    syncHistoryDepth();
  }
});

window.addEventListener('hashchange', () => {
  consumeShareHash();
});

function syncViewportHeight() {
  const activeTag = document.activeElement?.tagName;
  const isEditingInput =
    activeTag === 'INPUT' || activeTag === 'TEXTAREA' || activeTag === 'SELECT';
  const vvH = window.visualViewport?.height || window.innerHeight;
  const rawH = isEditingInput ? window.innerHeight : Math.min(window.innerHeight, vvH);
  if (Number.isFinite(rawH) && rawH > 240) {
    document.documentElement.style.setProperty('--app-height', `${Math.floor(rawH)}px`);
  }
}

syncViewportHeight();
window.addEventListener('resize', syncViewportHeight, { passive: true });
window.addEventListener('orientationchange', () => setTimeout(syncViewportHeight, 80), {
  passive: true,
});
if (window.visualViewport) {
  window.visualViewport.addEventListener('resize', syncViewportHeight, { passive: true });
}

WearableManager.consumeOAuthRedirect(
  state.wearable,
  window.location.origin + window.location.pathname,
  state.cloudSync
)
  .then(async (auth) => {
    if (auth?.accessToken) {
      if (auth.purpose === 'health' && isPureGoogleHealthScope(auth.scope)) {
        state.wearable.googleHealthAuth = auth;
        saveState(state, { touchUpdatedAt: false, skipCloudHook: true });
        renderAll();
        await syncGoogleHealthNow({ silent: false, openModalOnError: true });
        return;
      }
      state.cloudSync.auth = auth;
      saveState(state, { touchUpdatedAt: false, skipCloudHook: true });
      await syncGoogleAccountAndCloud({ silent: false });
      syncFriendEngineIdentity();
      if (isPureGoogleHealthScope(state.wearable?.googleHealthAuth?.scope)) {
        void syncGoogleHealthNow({ silent: true });
      }
      return;
    }

    const hasCloudCreds =
      state.cloudSync?.auth?.refreshToken ||
      (state.cloudSync?.auth?.accessToken &&
        Number(state.cloudSync.auth.expiresAt) > Date.now() + 60_000);
    if (hasCloudCreds) {
      const lastCloud = Number(state.cloudSync?.lastSyncedAt) || 0;
      if (hasDriveAppDataScope(state.cloudSync?.auth?.scope) && Date.now() - lastCloud > 5 * 60_000) {
        await syncGoogleAccountAndCloud({ silent: true });
        syncFriendEngineIdentity();
      }
    }

    const hasHealthCreds =
      isPureGoogleHealthScope(state.wearable?.googleHealthAuth?.scope) &&
      (state.wearable?.googleHealthAuth?.refreshToken ||
        (state.wearable?.googleHealthAuth?.accessToken &&
          Number(state.wearable.googleHealthAuth.expiresAt) > Date.now() + 60_000));
    if (hasHealthCreds) {
      const lastGh = Number(state.wearable?.googleHealthSummary?.syncedAt) || 0;
      if (Date.now() - lastGh > 30 * 60_000) {
        void syncGoogleHealthNow({ silent: true });
      }
    }
  })
  .catch((err) => {
    showToast(err?.message || 'Google Sign-In failed');
  });

// Boot: sync online friend channels & resume an in-progress shared session if < 2.5h old
applyTheme();
syncFriendEngineIdentity();
const bootSess = ensureSession();
coldBootedInWorkout =
  state.athlete?.onboarded !== false &&
  Boolean(bootSess) &&
  bootSess.phase !== 'briefing';
if (bootSess?.tempGroup?.groupSecret) {
  const ageMs = Date.now() - (Number(bootSess.tempGroup.joinedAt) || 0);
  if (ageMs < 2.5 * 3600 * 1000 && bootSess.phase !== 'summary') {
    void partnerGroupEngine.joinTemporaryGroup({
      deviceId: state.partnerSync?.deviceId,
      myName: getMyDisplayName(),
      groupSecret: bootSess.tempGroup.groupSecret,
      peerName: bootSess.tempGroup.peerName || 'Friend',
      friendId: bootSess.tempGroup.friendId || '',
    });
  } else {
    restoreSoloSessionFromGroup(state, bootSess);
    saveState(state);
  }
}
consumeShareHash();
renderAll();
restTimer.init();
initBrowserHistory();

if ('serviceWorker' in navigator && window.location.protocol.startsWith('http')) {
  const hadController = Boolean(navigator.serviceWorker.controller);
  let reloadingSw = false;
  navigator.serviceWorker.addEventListener('controllerchange', () => {
    if (
      hadController &&
      !reloadingSw &&
      state.activeSession?.phase === 'briefing' &&
      !state.activeSession?.startedAt &&
      !restTimer.getSnapshot().running
    ) {
      reloadingSw = true;
      window.location.reload();
    }
  });
  window.addEventListener('load', () => {
    navigator.serviceWorker
      .register('./sw.js')
      .then((reg) => reg.update().catch(() => {}))
      .catch(() => {});
  });
}
