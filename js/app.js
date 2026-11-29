/**
 * Weights — AI-First Strength & Cardio Coach Controller (Station Deck UI)
 */

import { loadState, saveState, createDefaultState } from './state.js';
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
} from './science.js';
import {
  createDynamicSession,
  getActiveStep,
  getCurrentSetInfo,
  recordLiftSetAndAdapt,
  applyLiftCalibration,
  rerouteBusyStation,
  applyPainProtection,
  compressRemainingSession,
  applyFormAdjustment,
  swapBriefingStep,
  removeBriefingStep,
  applyPreWorkoutFeedback,
  completeCurrentStep,
  finalizeSessionToPlan,
} from './planner.js';
import { feedback } from './audio.js';
import { RestTimer } from './timer.js';
import { WearableManager, GOOGLE_HEALTH_SCOPE_LIST } from './wearable.js';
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
  renderOptionsModalBody,
} from './ui.js';

const state = loadState();

let activeModal = null; // 'settings' | 'tweak' | 'options' | 'goal' | 'floor' | 'pain' | 'plan' | 'wearable' | 'form'
let modalFromSettings = false;
let editFloorPins = false;
let selectedFloorEditId = null;
let draggingMachineId = null;
let didDragPin = false;
let formUi = { tab: 'guide', machineId: null, stepIndex: null, query: '', rawText: '' };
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

function ensureSession() {
  if (!state.activeSession || !Array.isArray(state.activeSession.steps) || !state.activeSession.steps.length) {
    state.activeSession = createDynamicSession(state, {
      liveWearable: wearable?.getSnapshot?.() || null,
    });
    saveState(state);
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
      restTimer.stop();
      completeCurrentStep(sess, state.athlete);
      saveState(state);
      renderAll();
      showToast('Step complete');
    }
  },
  (tSnap) => {
    if (!state.settings.hrAutoExtendRest) return null;
    const wSnap = wearable.getSnapshot();
    const isLive = wSnap.status === 'connected' || wSnap.status === 'simulating';
    if (!isLive || !wSnap.bpm) return null;
    const brake = evaluateHrRestBrake({
      liveBpm: wSnap.bpm,
      athlete: state.athlete,
      elapsedSec: tSnap.elapsedSec,
      extensionsSoFar: tSnap.hrExtensions,
    });
    if (brake) showToast(brake.reason);
    return brake;
  }
);

function syncHeader() {
  const sess = ensureSession();
  const wSnap = wearable.getSnapshot();
  if (deckSegmentsEl) {
    deckSegmentsEl.innerHTML = renderDeckSegments(sess);
  }
  if (headerLeftSlotEl) {
    headerLeftSlotEl.innerHTML = renderHeaderLeft(state, sess, wSnap);
  }
  if (headerHrSlotEl) {
    headerHrSlotEl.innerHTML = renderHeaderHrPill(wSnap);
  }
}

function syncWearableUI(snap) {
  const sess = ensureSession();
  if (headerHrSlotEl) {
    headerHrSlotEl.innerHTML = renderHeaderHrPill(snap);
  }
  if (headerLeftSlotEl) {
    headerLeftSlotEl.innerHTML = renderHeaderLeft(state, sess, snap);
  }

  if (sess.phase === 'active' || sess.phase === 'resting') {
    renderStageOnly();
  }

  const focusedInsideModal = modalBodyEl.contains(document.activeElement) && document.activeElement?.tagName === 'INPUT';
  if (activeModal === 'wearable' && !focusedInsideModal) {
    modalBodyEl.innerHTML = renderWearableModalBody(state, snap);
  } else if (activeModal === 'settings') {
    modalBodyEl.innerHTML = renderSettingsModalBody(state, sess, snap);
  }
}

function renderStageOnly() {
  const sess = ensureSession();
  mainEl.innerHTML = renderCoachStage(
    state,
    sess,
    restTimer.getSnapshot(),
    wearable.getSnapshot()
  );
}

function renderAll() {
  syncHeader();
  renderStageOnly();
  if (activeModal) refreshOpenModal();
}

// ============================================================================
// Modals
// ============================================================================

function openModal(type, title, { fromSettings = false } = {}) {
  activeModal = type;
  modalFromSettings = Boolean(fromSettings);
  if (modalBackBtnEl) {
    modalBackBtnEl.hidden = !modalFromSettings;
  }
  modalTitleEl.textContent = title;
  refreshOpenModal();
  modalBackdropEl.classList.add('is-open');
  modalBackdropEl.setAttribute('aria-hidden', 'false');
}

function refreshOpenModal() {
  const sess = ensureSession();
  const wSnap = wearable.getSnapshot();
  if (activeModal === 'settings') {
    modalBodyEl.innerHTML = renderSettingsModalBody(state, sess, wSnap);
  } else if (activeModal === 'tweak') {
    modalBodyEl.innerHTML = renderTweakModalBody(state, sess);
  } else if (activeModal === 'options') {
    modalBodyEl.innerHTML = renderOptionsModalBody(state, sess);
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
  }
}

function closeModal() {
  activeModal = null;
  modalFromSettings = false;
  editFloorPins = false;
  draggingMachineId = null;
  if (modalBackBtnEl) modalBackBtnEl.hidden = true;
  modalBackdropEl.classList.remove('is-open');
  modalBackdropEl.setAttribute('aria-hidden', 'true');
}

function rebuildBriefingSession(overrides = {}) {
  const prevSplit = overrides.splitOverride || state.activeSession?.splitId;
  const prevDur = overrides.durationMin || state.activeSession?.durationTargetMin || state.athlete.targetMinutes;
  restTimer.stop();
  state.activeSession = createDynamicSession(state, {
    splitOverride: overrides.useRecommended ? null : prevSplit,
    durationMin: prevDur,
    liveWearable: wearable.getSnapshot(),
  });
  saveState(state);
  renderAll();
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

async function syncGoogleHealthNow({ silent = false } = {}) {
  try {
    const token = await WearableManager.ensureValidGoogleHealthToken(state.wearable);
    if (!token) {
      if (!silent) showToast('Session expired — tap Reconnect below');
      return null;
    }
    const summary = await WearableManager.fetchGoogleHealthSummary(token, {
      localHistory: state.history,
      uploadedSessionIds: state.wearable.uploadedSessionIds || {},
    });
    state.wearable.googleHealthSummary = summary;
    WearableManager.applySummaryToAthlete(state.athlete, summary);
    if (state.athlete.baselineRhr) state.wearable.restingHr = state.athlete.baselineRhr;

    if (!state.activeSession || state.activeSession.phase === 'briefing') {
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
    if (err?.status === 401) {
      if (state.wearable.googleHealthAuth) {
        state.wearable.googleHealthAuth.accessToken = '';
        state.wearable.googleHealthAuth.expiresAt = 0;
        saveState(state);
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
    if (!silent) {
      const hint =
        err?.status === 403
          ? 'Enable activity_and_fitness.writeonly scope & Reconnect'
          : err?.message || 'Could not write workout to Google Health';
      showToast(hint);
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
      editFloorPins = false;
      openModal('settings', 'Settings');
      break;
    case 'open-tweak-modal':
      openModal('tweak', 'Customize Today');
      break;
    case 'open-options-modal':
      openModal('options', 'Station Options');
      break;
    case 'open-goal-modal':
      openModal('goal', 'Program & Profile', { fromSettings: activeModal === 'settings' });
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
      wearable.resetSessionMetrics();
      sess.startedAt = Date.now();
      sess.phase = 'active';
      sess.currentStepIndex = 0;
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
          restTimer.start(outcome.restSec, { mode: 'rest', label: 'Rest' });
        } else {
          restTimer.stop();
        }
      }
      saveState(state);
      renderAll();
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
      renderAll();
      break;
    }

    // Live Coach Adaptation Triggers
    case 'machine-busy': {
      restTimer.stop();
      const msg = rerouteBusyStation(sess, state.athlete, state.floorOverrides);
      if (activeModal === 'options') closeModal();
      saveState(state);
      renderAll();
      showToast(msg);
      break;
    }
    case 'report-pain': {
      const joint = btn.dataset.joint;
      restTimer.stop();
      const msg = applyPainProtection(sess, state.athlete, joint, state.floorOverrides);
      saveState(state);
      closeModal();
      renderAll();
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
      renderAll();
      showToast(msg);
      break;
    }
    case 'skip-step': {
      restTimer.stop();
      completeCurrentStep(sess, state.athlete);
      if (activeModal === 'options') closeModal();
      saveState(state);
      renderAll();
      showToast('Skipped exercise');
      break;
    }
    case 'finish-and-save-session': {
      restTimer.stop();
      feedback.setWakeLock(false);
      finalizeSessionToPlan(state, sess, wearable.getSnapshot());
      const justSaved = state.history[0] || null;
      state.activeSession = createDynamicSession(state, { liveWearable: wearable.getSnapshot() });
      saveState(state);
      renderAll();
      showToast('Workout saved · Next session ready');
      if (
        justSaved &&
        state.wearable?.googleHealthAutoWrite !== false &&
        (state.wearable?.googleHealthAuth?.accessToken || state.wearable?.googleHealthAuth?.refreshToken)
      ) {
        void pushSessionToGoogleHealth(justSaved, { silent: false });
      }
      break;
    }

    // Goal & 8-Week Block modal controls
    case 'set-athlete-goal': {
      const nextGoal = btn.dataset.goal;
      state.athlete.goal = nextGoal;
      if (nextGoal !== 'max_strength' && state.athlete.mesocycle.week > 5) {
        state.athlete.mesocycle.week = ((state.athlete.mesocycle.week - 1) % 5) + 1;
      }
      saveState(state);
      refreshOpenModal();
      break;
    }
    case 'set-meso-block': {
      const blk = parseInt(btn.dataset.block, 10) || 1;
      state.athlete.mesocycle.week = blk === 2 ? 5 : 1;
      state.athlete.mesocycle.sessionInWeek = 1;
      saveState(state);
      refreshOpenModal();
      break;
    }
    case 'set-meso-week': {
      const w = parseInt(btn.dataset.week, 10) || 1;
      state.athlete.mesocycle.week = w;
      state.athlete.mesocycle.sessionInWeek = 1;
      saveState(state);
      refreshOpenModal();
      break;
    }
    case 'toggle-in-season': {
      state.athlete.inSeasonNeuralOnly = !state.athlete.inSeasonNeuralOnly;
      if (state.athlete.inSeasonNeuralOnly && state.athlete.mesocycle.week < 5) {
        state.athlete.mesocycle.week = 5;
        state.athlete.mesocycle.sessionInWeek = 1;
      }
      saveState(state);
      refreshOpenModal();
      break;
    }
    case 'toggle-focus-area': {
      const area = btn.dataset.area;
      const cur = new Set(state.athlete.focusAreas || []);
      if (cur.has(area)) {
        if (cur.size > 1) cur.delete(area);
      } else {
        cur.add(area);
      }
      state.athlete.focusAreas = [...cur];
      saveState(state);
      refreshOpenModal();
      break;
    }
    case 'set-cardio-goal': {
      state.athlete.cardioGoal = btn.dataset.cardio;
      saveState(state);
      refreshOpenModal();
      break;
    }
    case 'toggle-partner-mode': {
      state.partner.enabled = !state.partner.enabled;
      saveState(state);
      refreshOpenModal();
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
        if (sess.phase === 'briefing') sess.startedAt = Date.now();
        sess.phase = 'active';
        saveState(state);
        closeModal();
        renderAll();
      }
      break;
    }
    case 'regenerate-session': {
      rebuildBriefingSession({ useRecommended: true });
      closeModal();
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
        Object.assign(state, createDefaultState());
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
      void syncGoogleHealthNow({ silent: false });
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

    if (state.partner.enabled) {
      state.partner.name = String(fd.get('partnerName') || 'Partner').trim() || 'Partner';
      state.partner.goal = String(fd.get('partnerGoal') || 'body_focus');
    }

    rebuildBriefingSession({ useRecommended: true });
    closeModal();
    showToast('Plan & workout updated');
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

WearableManager.consumeOAuthRedirect(
  state.wearable,
  window.location.origin + window.location.pathname
)
  .then((auth) => {
    if (auth?.accessToken) {
      state.wearable.googleHealthAuth = auth;
      saveState(state);
      void syncGoogleHealthNow({ silent: false });
      return;
    }
    // Auto-sync silently on launch if PKCE refresh token (or valid token) is stored and last sync > 30 min ago
    const hasCreds =
      state.wearable?.googleHealthAuth?.refreshToken ||
      (state.wearable?.googleHealthAuth?.accessToken &&
        Number(state.wearable.googleHealthAuth.expiresAt) > Date.now() + 60_000);
    const lastSynced = Number(state.wearable?.googleHealthSummary?.syncedAt) || 0;
    if (hasCreds && Date.now() - lastSynced > 30 * 60_000) {
      void syncGoogleHealthNow({ silent: true });
    }
  })
  .catch((err) => {
    showToast(err?.message || 'Google Health OAuth failed');
  });

// Boot
applyTheme();
ensureSession();
renderAll();
restTimer.init();

if ('serviceWorker' in navigator && window.location.protocol.startsWith('http')) {
  let reloadingSw = false;
  navigator.serviceWorker.addEventListener('controllerchange', () => {
    if (!reloadingSw && state.activeSession?.phase === 'briefing' && !restTimer.getSnapshot().running) {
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
