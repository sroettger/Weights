/**
 * Weights — Persistent AI Coach State (v7: Tare-Aware Mechanical 1RM + Step-Aware Progression)
 */

import { GYM_MACHINES, getMachineById } from './floor.js';
import {
  totalMechanicalKg,
  estimate1RM,
  resolveMachineE1rm,
  snapMachineLoadKg,
  canUseZeroPlates,
} from './science.js';
import { generateSyncDeviceId, generateEphemeralSecret } from './sync.js';
import { createDefaultFingerTraining, normalizeFingerTraining } from './hangboard.js';

export const APP_VERSION = 'v56';

export const DEFAULT_GOOGLE_CLIENT_ID =
  '686596967939-eoestqpnd71j460chmvigjkn15u46mm2.apps.googleusercontent.com';

export const STORAGE_KEY = 'weights_ai_coach_v11';
const LEGACY_KEYS = [
  'weights_ai_coach_v10',
  'weights_ai_coach_v9',
  'weights_ai_coach_v8',
  'weights_ai_coach_v7',
  'weights_ai_coach_v6',
  'weights_ai_coach_v5',
];

let onSaveListener = null;
export function setSaveStateListener(fn) {
  onSaveListener = typeof fn === 'function' ? fn : null;
}

function buildSeedLifts(now) {
  const day = 86400000;
  const seed = {
    m_calf: { weight: 54, reps: 12, daysAgo: 3 },
    m_leg_ext: { weight: 36, reps: 12, daysAgo: 3 },
    m_leg_press: { weight: 12.5, reps: 8, daysAgo: 3 },
    m_leg_curl: { weight: 36, reps: 10, daysAgo: 3 },
    m_lower_back: { weight: 25.3, reps: 12, daysAgo: 3 },
    m_low_row: { weight: 34.3, reps: 10, daysAgo: 5 },
    m_lat_pull: { weight: 39, reps: 10, daysAgo: 5 },
    m_chest_press: { weight: 36, reps: 10, daysAgo: 5 },
    m_smith_incline: { weight: 7.5, reps: 8, daysAgo: 5 },
    m_butterfly: { weight: 29.3, reps: 12, daysAgo: 5 },
    m_reverse_fly: { weight: 22.5, reps: 12, daysAgo: 5 },
  };

  const lifts = {};
  for (const m of GYM_MACHINES) {
    if (m.loadType === 'cardio' || m.loadType === 'bodyweight') continue;
    const s = seed[m.id];
    if (s) {
      const snappedW = snapMachineLoadKg(m, s.weight);
      const totalKg = totalMechanicalKg(m, snappedW);
      const e1rm = estimate1RM(totalKg, s.reps, 2);
      const ts = now - s.daysAgo * day;
      lifts[m.id] = {
        e1rm,
        tareKg: m.tareKg || 0,
        lastWeight: snappedW,
        lastWorkingKg: snappedW,
        lastRepMax: s.reps,
        progressionState: 'hold',
        lastReps: [s.reps, s.reps, s.reps],
        lastAt: ts,
        history: [{ date: ts, e1rm, weightKg: snappedW }],
      };
    }
  }
  return lifts;
}

export function upgradeLiftsMap(rawLifts = {}, fallbackLifts = {}) {
  const merged = { ...fallbackLifts, ...(rawLifts || {}) };
  const out = {};
  for (const [id, rec] of Object.entries(merged)) {
    const m = getMachineById(id);
    if (!m || !rec) continue;
    if (m.loadType === 'bodyweight') {
      out[id] = {
        ...rec,
        e1rm: 0,
        repBonus: Math.max(0, Math.min(12, Number(rec.repBonus) || 0)),
        progressionState: rec.progressionState || 'hold',
        calibrated: true,
      };
      continue;
    }
    const allowZero = canUseZeroPlates(m);
    const legacyTare =
      m.loadType === 'stack' && (Number(rec.tareKg) || 0) > 0 ? Number(rec.tareKg) : 0;
    const rawWorkVal = rec.lastWorkingKg ?? rec.lastWeight;
    const hasExplicitZeroWork =
      allowZero && rawWorkVal !== null && rawWorkVal !== undefined && Number(rawWorkVal) === 0;
    const baseWorkNum = hasExplicitZeroWork
      ? 0
      : Number(rawWorkVal ?? m.baselineWorkKg) || m.baselineWorkKg;
    const rawLastWork =
      legacyTare > 0 && rawWorkVal !== null && rawWorkVal !== undefined
        ? legacyTare + 2 * Math.max(0, Number(rawWorkVal) || 0)
        : baseWorkNum;
    const lastWork = snapMachineLoadKg(m, rawLastWork, { allowZero });
    const lastRep = Number(rec.lastRepMax ?? rec.lastReps?.[0] ?? m.baselineReps) || m.baselineReps;
    let upgradedE1rm = resolveMachineE1rm(m, rec);
    if (m.loadType === 'plate_per_side' && rec.tareKg !== (m.tareKg || 0)) {
      upgradedE1rm = estimate1RM(totalMechanicalKg(m, lastWork), lastRep, 2);
    }
    const hasRealHistory = Array.isArray(rec.history) && rec.history.length >= 2;
    const rawLastWVal = rec.lastWeight ?? lastWork;
    const hasExplicitZeroLast =
      allowZero && rawLastWVal !== null && rawLastWVal !== undefined && Number(rawLastWVal) === 0;
    const resolvedLastW = hasExplicitZeroLast
      ? 0
      : legacyTare > 0 && rec.lastWeight !== null && rec.lastWeight !== undefined
      ? legacyTare + 2 * Math.max(0, Number(rec.lastWeight) || 0)
      : Number(rawLastWVal) || lastWork;
    out[id] = {
      ...rec,
      e1rm: upgradedE1rm,
      tareKg: m.tareKg || 0,
      lastWeight: snapMachineLoadKg(m, resolvedLastW, { allowZero }),
      lastWorkingKg: lastWork,
      lastRepMax: lastRep,
      progressionState: rec.progressionState || 'hold',
      calibrated: Boolean(rec.calibrated || hasRealHistory),
    };
  }
  return out;
}

/**
 * Upgrade any in-progress activeSession in place so mid-workout page reloads immediately
 * display exact Matrix pin + dial settings and migrate retired Face Pull (`m_cable_pull`)
 * steps cleanly to Reverse Butterfly (`m_reverse_fly`) without losing logged sets!
 */
function upgradeActiveSessionLoads(session) {
  if (!session || !Array.isArray(session.steps)) return null;
  if (Array.isArray(session.busyIds)) {
    session.busyIds = session.busyIds.map((id) => (id === 'm_cable_pull' ? 'm_reverse_fly' : id));
  }
  for (const st of session.steps) {
    if (!st) continue;
    if (st.partner?.stationId === 'm_cable_pull') {
      st.partner.stationId = 'm_reverse_fly';
    }
    const wasFacePull = st.stationId === 'm_cable_pull';
    if (wasFacePull) {
      st.stationId = 'm_reverse_fly';
    }
    if (st.type !== 'lift' || !Array.isArray(st.sets)) continue;
    const m = getMachineById(st.stationId);
    if (!m || m.loadType === 'cardio' || m.loadType === 'bodyweight') continue;
    const allowZero = canUseZeroPlates(m);
    const wasLegacyPlateHipThrust =
      m.id === 'm_hip_thrust' && String(st.setup || '').includes('22.7 kg');
    const wasLegacyPlateCalf =
      m.id === 'm_calf' &&
      (String(st.zoneCode || '').startsWith('1') ||
        String(st.setup || '').includes('30.4 kg') ||
        /shoulder|stand/i.test(String(st.setup || '')));
    if (wasFacePull || wasLegacyPlateHipThrust || wasLegacyPlateCalf) {
      st.setup = m.setup;
      st.cue = m.cue;
      st.zoneCode = m.id === 'm_hip_thrust' ? '2C' : m.id === 'm_calf' ? '2A' : '2B';
    }
    for (const s of st.sets) {
      if (wasLegacyPlateHipThrust && Number.isFinite(Number(s.weightKg))) {
        s.weightKg = 22.7 + 2 * Math.max(0, Number(s.weightKg) || 0);
      } else if (wasLegacyPlateCalf && Number.isFinite(Number(s.weightKg))) {
        s.weightKg = 30.4 + 2 * Math.max(0, Number(s.weightKg) || 0);
      } else if (wasFacePull && !s.done && Number.isFinite(Number(s.weightKg))) {
        s.weightKg = s.kind === 'warmup' ? 13.5 : Math.max(18, Number(s.weightKg) || 22.5);
      }
      if (Number(s.weightKg) > 0 || allowZero) {
        s.weightKg = snapMachineLoadKg(m, s.weightKg, {
          mainPinOnly: s.kind === 'warmup',
          allowZero,
        });
      }
    }
  }
  return session;
}

export function buildPersonalizedInitialLifts(bodyweightKg = 68, experience = 'moderate') {
  const bw = Math.max(35, Math.min(180, Number(bodyweightKg) || 68));
  const bwFactor = Math.max(0.65, Math.min(1.4, bw / 70));
  const expFactor =
    experience === 'beginner' ? 0.62 : experience === 'experienced' ? 1.0 : 0.82;
  const mult = bwFactor * expFactor;

  const lifts = {};
  for (const m of GYM_MACHINES) {
    if (m.loadType === 'cardio' || m.loadType === 'bodyweight') continue;
    const baseTotal = totalMechanicalKg(m, m.baselineWorkKg || 25);
    const targetTotal = baseTotal * mult;
    const allowZero = canUseZeroPlates(m);
    const rawDisplayed =
      m.loadType === 'plate_per_side'
        ? Math.max(0, (targetTotal - (Number(m.tareKg) || 0)) / 2)
        : Math.max(4.5, targetTotal);
    const snappedW = snapMachineLoadKg(m, rawDisplayed, { allowZero });
    const baseReps = m.baselineReps || 10;
    const e1rm = estimate1RM(totalMechanicalKg(m, snappedW), baseReps, 2);
    lifts[m.id] = {
      e1rm,
      tareKg: m.tareKg || 0,
      lastWeight: snappedW,
      lastWorkingKg: snappedW,
      lastRepMax: baseReps,
      progressionState: 'hold',
      calibrated: false,
      history: [],
    };
  }
  return lifts;
}

export function encodeSharePayload(obj) {
  const json = JSON.stringify(obj);
  const bytes = new TextEncoder().encode(json);
  let bin = '';
  for (let i = 0; i < bytes.length; i += 1) {
    bin += String.fromCharCode(bytes[i]);
  }
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export function decodeSharePayload(rawStr) {
  try {
    if (!rawStr) return null;
    const b64 = String(rawStr).replace(/-/g, '+').replace(/_/g, '/');
    const padded = b64 + '==='.slice((b64.length + 3) % 4);
    const bin = atob(padded);
    const bytes = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i += 1) {
      bytes[i] = bin.charCodeAt(i);
    }
    return JSON.parse(new TextDecoder().decode(bytes));
  } catch {
    return null;
  }
}

export function createDefaultState(now = Date.now()) {
  const day = 86400000;
  return {
    version: 10,
    gymName: 'Manegg Motion',
    settings: {
      unit: 'kg',
      theme: 'dark',
      sound: true,
      wakeLock: true,
      hrAutoExtendRest: true,
    },
    athlete: {
      onboarded: false,
      name: 'You',
      bodyweightKg: 70,
      age: 34,
      experience: 'moderate',
      goal: 'max_strength',
      goals: ['max_strength'],
      cardioGoal: 'cardio_health',
      focusAreas: ['pull', 'core'],
      daysPerWeek: 3,
      targetMinutes: 45,
      baselineRhr: 58,
      todayRhr: 58,
      baselineHrv: 58,
      baselineHrvSd: null,
      todayHrv: null,
      sleepHours: null,
      sleepAvg7d: null,
      sleepEfficiency: null,
      vo2Max: null,
      todayAzm: null,
      weeklyAzm: null,
      recentClimbingAt: null,
      climbingMin72h: 0,
      cardioMin72h: 0,
      maxHr: 188,
      inSeasonNeuralOnly: false,
      lastWorkoutAt: now - 3 * day,
      lastSplitId: 'finger_safe_lower',
      jointFlags: {},
      formNotes: {},
      mesocycle: {
        week: 1,
        sessionInWeek: 1,
        totalCompleted: 1,
      },
      fingerTraining: createDefaultFingerTraining(70),
      lifts: buildSeedLifts(now),
    },
    partner: {
      enabled: false,
      name: 'Partner',
      bodyweightKg: 62,
      goal: 'body_focus',
      focusAreas: ['glutes', 'core'],
      cardioGoal: 'fat_burn',
      baselineRhr: 62,
      todayRhr: 62,
      maxHr: 190,
      jointFlags: {},
      mesocycle: { week: 1, sessionInWeek: 1, totalCompleted: 0 },
      lifts: {},
    },
    friends: [],
    partnerSync: {
      deviceId: generateSyncDeviceId(),
      myInviteSecret: generateEphemeralSecret(14),
      localEmail: '',
    },
    cloudSync: {
      auth: null,
      sub: '',
      email: '',
      name: '',
      picture: '',
      driveFileId: '',
      lastSyncedAt: 0,
      lastError: '',
      driveApiEnableUrl: '',
    },
    wearable: {
      deviceType: 'fitbit_air',
      restingHr: 58,
      maxHr: 188,
      googleHealthClientId: DEFAULT_GOOGLE_CLIENT_ID,
      googleHealthClientSecret: '',
      googleHealthAutoWrite: true,
      googleHealthAuth: null,
      googleHealthSummary: null,
      uploadedSessionIds: {},
    },
    updatedAt: 0,
    deletedHistoryIds: [],
    floorOverrides: {},
    activeSession: null,
    history: [
      {
        id: 'hist_seed_1',
        date: now - 3 * day,
        splitName: 'Lower Body, Posterior & Shoulders',
        mesoWeek: 1,
        mesoName: 'Base W1',
        durationMin: 42,
        totalSets: 11,
        avgBpm: 124,
        peakBpm: 152,
        estKcal: 285,
        highlights: [
          { name: '45° Sled Leg Press', summary: '2×9 @ 12.5 kg/side', e1rmGain: 0 },
          { name: 'Seated Leg Curl', summary: '3×10 @ 36 kg', e1rmGain: 0 },
        ],
      },
    ],
    timer: {
      running: false,
      paused: false,
      mode: 'rest',
      startedAt: null,
      durationSec: 120,
      endTime: null,
      pausedRemainingMs: null,
      label: 'Rest',
      hrExtensions: 0,
      hrReason: '',
      notifiedComplete: false,
    },
  };
}

/**
 * Self-heal workout history & `athlete.lastWorkoutAt`:
 * - Strips deleted session IDs and empty 0-set accidentally skipped workouts.
 * - Heals workouts left open on the Summary screen overnight and saved the next day (`date - startedAt > 4h`)
 *   so `h.date` and `athlete.lastWorkoutAt` reflect when the workout was actually performed!
 */
export function reconcileWorkoutHistoryAndLastAt(state) {
  if (!state || !state.athlete) return state;
  const deletedSet = new Set(Array.isArray(state.deletedHistoryIds) ? state.deletedHistoryIds : []);
  state.deletedHistoryIds = [...deletedSet].slice(-120);

  if (!Array.isArray(state.history)) {
    state.history = [];
    return state;
  }

  const isOnboarded = Boolean(state.athlete.onboarded);
  const hasNonSeed = state.history.some((h) => h && h.id !== 'hist_seed_1');
  let didStripOrHeal = false;
  const cleaned = [];

  for (const rawH of state.history) {
    if (!rawH) continue;
    if (rawH.id && deletedSet.has(rawH.id)) {
      didStripOrHeal = true;
      continue;
    }
    if (rawH.id === 'hist_seed_1' && isOnboarded && (hasNonSeed || deletedSet.size > 0)) {
      continue;
    }
    const isEmptyGhost =
      rawH.id !== 'hist_seed_1' &&
      rawH.totalSets === 0 &&
      Array.isArray(rawH.highlights) &&
      rawH.highlights.length === 0 &&
      !/cardio/i.test(String(rawH.splitName || ''));
    if (isEmptyGhost) {
      didStripOrHeal = true;
      continue;
    }

    const h = { ...rawH };
    const startedMs = Number(h.startedAt) || 0;
    const dateMs = Number(h.date) || 0;
    if (startedMs > 0 && dateMs - startedMs > 4 * 3600000) {
      const estMin = Math.min(90, Math.max(25, (Number(h.totalSets) || 8) * 4 + 8));
      h.durationMin = estMin;
      h.date = startedMs + estMin * 60000;
      didStripOrHeal = true;
    }
    cleaned.push(h);
  }

  cleaned.sort((a, b) => (Number(b.date) || 0) - (Number(a.date) || 0));
  state.history = cleaned;

  const realStrength = cleaned.filter(
    (h) =>
      h.id !== 'hist_seed_1' &&
      !h.isFingerSession &&
      !/recovery|cardio\s*&\s*core/i.test(String(h.splitName || ''))
  );
  if (realStrength.length > 0) {
    state.athlete.lastWorkoutAt = Math.max(...realStrength.map((h) => Number(h.date) || 0));
  } else if ((didStripOrHeal || deletedSet.size > 0) && isOnboarded) {
    state.athlete.lastWorkoutAt = null;
  }

  return state;
}

export function loadState() {
  try {
    const defaults = createDefaultState();
    const raw = localStorage.getItem(STORAGE_KEY);

    if (!raw) {
      for (const oldKey of LEGACY_KEYS) {
        const legacyRaw = localStorage.getItem(oldKey);
        if (legacyRaw) {
          const legacy = JSON.parse(legacyRaw);
          const keepLiveSession = oldKey === 'weights_ai_coach_v10';
          const legWearable = { ...defaults.wearable, ...(legacy.wearable || {}) };
          if (!legWearable.googleHealthClientId) {
            legWearable.googleHealthClientId = DEFAULT_GOOGLE_CLIENT_ID;
          }
          return reconcileWorkoutHistoryAndLastAt({
            ...defaults,
            updatedAt: Number(legacy.updatedAt) || Date.now(),
            deletedHistoryIds: Array.isArray(legacy.deletedHistoryIds) ? legacy.deletedHistoryIds : [],
            settings: { ...defaults.settings, ...(legacy.settings || {}) },
            athlete: {
              ...defaults.athlete,
              ...(legacy.athlete || {}),
              onboarded: legacy.athlete?.onboarded ?? true,
              mesocycle: {
                ...defaults.athlete.mesocycle,
                ...(legacy.athlete?.mesocycle || {}),
              },
              fingerTraining: normalizeFingerTraining(
                legacy.athlete?.fingerTraining,
                legacy.athlete?.bodyweightKg || defaults.athlete.bodyweightKg
              ),
              lifts: upgradeLiftsMap(legacy.athlete?.lifts, defaults.athlete.lifts),
              jointFlags: { ...(legacy.athlete?.jointFlags || {}) },
              formNotes: { ...(legacy.athlete?.formNotes || {}) },
            },
            partner: {
              ...defaults.partner,
              ...(legacy.partner || {}),
              enabled: false,
              lifts: upgradeLiftsMap(legacy.partner?.lifts, {}),
            },
            friends: Array.isArray(legacy.friends) ? legacy.friends : [],
            partnerSync: {
              deviceId: legacy.partnerSync?.deviceId || defaults.partnerSync.deviceId,
              myInviteSecret:
                legacy.partnerSync?.myInviteSecret || defaults.partnerSync.myInviteSecret,
              localEmail: legacy.partnerSync?.localEmail || '',
            },
            cloudSync: { ...defaults.cloudSync, ...(legacy.cloudSync || {}) },
            wearable: legWearable,
            floorOverrides: keepLiveSession ? { ...(legacy.floorOverrides || {}) } : {},
            history: Array.isArray(legacy.history) ? legacy.history : defaults.history,
            activeSession: keepLiveSession ? upgradeActiveSessionLoads(legacy.activeSession) : null,
            timer: keepLiveSession ? { ...defaults.timer, ...(legacy.timer || {}) } : defaults.timer,
          });
        }
      }
      return defaults;
    }

    const parsed = JSON.parse(raw);
    const mergedWearable = { ...defaults.wearable, ...(parsed.wearable || {}) };
    if (!mergedWearable.googleHealthClientId) {
      mergedWearable.googleHealthClientId = DEFAULT_GOOGLE_CLIENT_ID;
    }
    return reconcileWorkoutHistoryAndLastAt({
      ...defaults,
      ...parsed,
      updatedAt: Number(parsed.updatedAt) || 0,
      deletedHistoryIds: Array.isArray(parsed.deletedHistoryIds) ? parsed.deletedHistoryIds : [],
      settings: { ...defaults.settings, ...(parsed.settings || {}) },
      athlete: {
        ...defaults.athlete,
        ...(parsed.athlete || {}),
        onboarded: parsed.athlete?.onboarded ?? true,
        mesocycle: { ...defaults.athlete.mesocycle, ...(parsed.athlete?.mesocycle || {}) },
        fingerTraining: normalizeFingerTraining(
          parsed.athlete?.fingerTraining,
          parsed.athlete?.bodyweightKg || defaults.athlete.bodyweightKg
        ),
        lifts: upgradeLiftsMap(parsed.athlete?.lifts, defaults.athlete.lifts),
        jointFlags: { ...(parsed.athlete?.jointFlags || {}) },
        formNotes: { ...(parsed.athlete?.formNotes || {}) },
      },
      partner: {
        ...defaults.partner,
        ...(parsed.partner || {}),
        enabled: false,
        lifts: upgradeLiftsMap(parsed.partner?.lifts, {}),
      },
      friends: Array.isArray(parsed.friends) ? parsed.friends : [],
      partnerSync: {
        deviceId: parsed.partnerSync?.deviceId || defaults.partnerSync.deviceId,
        myInviteSecret:
          parsed.partnerSync?.myInviteSecret || defaults.partnerSync.myInviteSecret,
        localEmail: parsed.partnerSync?.localEmail || '',
      },
      cloudSync: { ...defaults.cloudSync, ...(parsed.cloudSync || {}) },
      wearable: mergedWearable,
      floorOverrides: { ...(parsed.floorOverrides || {}) },
      activeSession: upgradeActiveSessionLoads(parsed.activeSession),
      timer: { ...defaults.timer, ...(parsed.timer || {}) },
    });
  } catch {
    return createDefaultState();
  }
}

export function saveState(state, { touchUpdatedAt = true, skipCloudHook = false } = {}) {
  try {
    if (touchUpdatedAt && state) {
      state.updatedAt = Date.now();
    }
    localStorage.setItem(STORAGE_KEY, JSON.stringify(state));
    if (!skipCloudHook && onSaveListener) {
      onSaveListener(state);
    }
  } catch {
    // Ignore storage quota errors
  }
}
