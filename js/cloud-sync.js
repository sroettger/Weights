/**
 * Weights — Google Sign-In & Cross-Device Cloud Sync via Google Drive `appDataFolder` (v27)
 *
 * Stores each user's workout history, personalized lift 1RMs, calibration state, mesocycle progress,
 * settings, and floor overrides inside their own private hidden Google Drive `appDataFolder`
 * (`weights_coach_state_v1.json`) — 100% serverless, zero external database, zero shared secrets in git.
 */

import {
  createDefaultState,
  upgradeLiftsMap,
  reconcileWorkoutHistoryAndLastAt,
  DEFAULT_GOOGLE_CLIENT_ID,
} from './state.js';
import { normalizeFingerTraining } from './hangboard.js';

export const GOOGLE_CLOUD_SCOPES = [
  'openid',
  'email',
  'profile',
  'https://www.googleapis.com/auth/drive.appdata',
].join(' ');

export const CLOUD_STATE_FILENAME = 'weights_coach_state_v1.json';
const GCP_PROJECT_NUMBER = '686596967939';
export const DEFAULT_DRIVE_API_ENABLE_URL = `https://console.cloud.google.com/apis/library/drive.googleapis.com?project=${GCP_PROJECT_NUMBER}`;

export function hasDriveAppDataScope(scopeStr = '') {
  return String(scopeStr || '').includes('drive.appdata');
}

export function hasGoogleHealthScope(scopeStr = '') {
  return String(scopeStr || '').includes('googlehealth');
}

/**
 * Google Health API v4 (`health.googleapis.com/v4`) rejects tokens with HTTP 403 `DISALLOWED_OAUTH_SCOPES`
 * if ANY non-`googlehealth.*` scope (like `drive.appdata`, `openid`, `email`, `profile`, or `fitness.*`)
 * is present on the access token.
 */
export function isPureGoogleHealthScope(scopeStr = '') {
  const parts = String(scopeStr || '')
    .trim()
    .split(/\s+/)
    .filter(Boolean);
  if (!parts.length) return false;
  return parts.every((s) => s.startsWith('https://www.googleapis.com/auth/googlehealth.'));
}

/**
 * Migrate legacy v27–v29 unified tokens stored in `wearable.googleHealthAuth` so:
 * 1) `cloudSync.auth` retains the `drive.appdata` / `openid` token seamlessly, and
 * 2) tainted mixed-scope tokens are cleared from `wearable.googleHealthAuth` so Health API never gets 403.
 */
export function migrateMixedGoogleAuth(state) {
  if (!state || typeof state !== 'object') return false;
  const ghAuth = state.wearable?.googleHealthAuth;
  if (!ghAuth) return false;
  if (isPureGoogleHealthScope(ghAuth.scope)) return false;

  if (!state.cloudSync) state.cloudSync = {};
  const hasCloudScopes =
    hasDriveAppDataScope(ghAuth.scope) ||
    /\b(openid|email|profile)\b/.test(String(ghAuth.scope || ''));
  if (hasCloudScopes && !state.cloudSync.auth?.accessToken && !state.cloudSync.auth?.refreshToken) {
    state.cloudSync.auth = {
      ...ghAuth,
      purpose: 'cloud',
    };
  }
  state.wearable.googleHealthAuth = null;
  return true;
}

export async function fetchGoogleUserProfile(accessToken) {
  if (!accessToken) return null;
  const res = await fetch('https://openidconnect.googleapis.com/v1/userinfo', {
    headers: { Authorization: `Bearer ${accessToken}` },
  });
  if (!res.ok) {
    if (res.status === 401) {
      const err = new Error('Google session expired');
      err.status = 401;
      throw err;
    }
    return null;
  }
  const j = await res.json().catch(() => null);
  if (!j || (!j.sub && !j.email)) return null;
  return {
    sub: String(j.sub || j.email || ''),
    email: String(j.email || ''),
    name: String(j.given_name || j.name || '').trim(),
    fullName: String(j.name || '').trim(),
    picture: String(j.picture || ''),
  };
}

function classifyDriveError(status, errJson) {
  const errObj = errJson?.error || {};
  const msg = String(errObj.message || `Drive HTTP ${status}`);
  const reasons = Array.isArray(errObj.errors)
    ? errObj.errors.map((e) => e?.reason || '')
    : [];
  const detailsReason = Array.isArray(errObj.details)
    ? errObj.details.map((d) => d?.reason || '')
    : [];
  const allReasons = [...reasons, ...detailsReason, String(errObj.status || '')].join(' ');

  if (status === 401) {
    return { ok: false, errorCode: 'unauthorized', status: 401, message: 'Google login expired' };
  }
  if (
    status === 403 &&
    (allReasons.includes('accessNotConfigured') ||
      allReasons.includes('SERVICE_DISABLED') ||
      msg.includes('has not been used in project') ||
      msg.includes('Drive API'))
  ) {
    const urlMatch = msg.match(/https:\/\/console\.(?:developers|cloud)\.google\.com\/[^\s"]+/);
    return {
      ok: false,
      errorCode: 'drive_api_disabled',
      status: 403,
      enableUrl: urlMatch ? urlMatch[0] : DEFAULT_DRIVE_API_ENABLE_URL,
      message: 'Enable Google Drive API once in Cloud Console for cross-device backup',
    };
  }
  if (
    status === 403 &&
    (allReasons.includes('insufficientPermissions') ||
      allReasons.includes('ACCESS_TOKEN_SCOPE_INSUFFICIENT') ||
      msg.toLowerCase().includes('insufficient authentication scopes'))
  ) {
    return {
      ok: false,
      errorCode: 'missing_drive_scope',
      status: 403,
      message: 'Sign in with Google once to grant cloud backup permission',
    };
  }
  return { ok: false, errorCode: 'drive_error', status, message: msg };
}

async function findCloudStateFile(accessToken) {
  const q = encodeURIComponent(`name='${CLOUD_STATE_FILENAME}' and trashed=false`);
  const url = `https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=${q}&orderBy=modifiedTime%20desc&pageSize=5&fields=files(id,name,modifiedTime)`;
  const res = await fetch(url, {
    headers: { Authorization: `Bearer ${accessToken}` },
  });
  if (!res.ok) {
    const errJson = await res.json().catch(() => ({}));
    return classifyDriveError(res.status, errJson);
  }
  const data = await res.json().catch(() => ({}));
  const files = Array.isArray(data.files) ? data.files : [];
  return { ok: true, file: files[0] || null, files };
}

export async function pullCloudStateFromDrive(accessToken, knownFileId = '') {
  if (!accessToken) return { ok: false, errorCode: 'unauthorized', message: 'Missing access token' };

  let fileId = String(knownFileId || '').trim();
  if (fileId) {
    const directRes = await fetch(
      `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(fileId)}?alt=media`,
      { headers: { Authorization: `Bearer ${accessToken}` } }
    );
    if (directRes.ok) {
      const payload = await directRes.json().catch(() => null);
      return { ok: true, fileId, payload };
    }
    if (directRes.status !== 404) {
      const errJson = await directRes.json().catch(() => ({}));
      return classifyDriveError(directRes.status, errJson);
    }
    fileId = '';
  }

  const found = await findCloudStateFile(accessToken);
  if (!found.ok) return found;
  if (!found.file?.id) {
    return { ok: true, fileId: '', payload: null };
  }

  const dlRes = await fetch(
    `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(found.file.id)}?alt=media`,
    { headers: { Authorization: `Bearer ${accessToken}` } }
  );
  if (!dlRes.ok) {
    const errJson = await dlRes.json().catch(() => ({}));
    return classifyDriveError(dlRes.status, errJson);
  }
  const payload = await dlRes.json().catch(() => null);
  return { ok: true, fileId: found.file.id, payload };
}

export async function pushCloudStateToDrive(accessToken, payload, knownFileId = '') {
  if (!accessToken || !payload) {
    return { ok: false, errorCode: 'unauthorized', message: 'Missing token or payload' };
  }
  const jsonBody = JSON.stringify(payload);
  let targetId = String(knownFileId || '').trim();

  if (!targetId) {
    const found = await findCloudStateFile(accessToken);
    if (!found.ok) return found;
    if (found.file?.id) targetId = found.file.id;
  }

  if (targetId) {
    const patchRes = await fetch(
      `https://www.googleapis.com/upload/drive/v3/files/${encodeURIComponent(targetId)}?uploadType=media&fields=id,modifiedTime`,
      {
        method: 'PATCH',
        headers: {
          Authorization: `Bearer ${accessToken}`,
          'Content-Type': 'application/json; charset=UTF-8',
        },
        body: jsonBody,
      }
    );
    if (patchRes.ok) {
      const meta = await patchRes.json().catch(() => ({}));
      return { ok: true, fileId: meta.id || targetId };
    }
    if (patchRes.status !== 404) {
      const errJson = await patchRes.json().catch(() => ({}));
      return classifyDriveError(patchRes.status, errJson);
    }
  }

  // Create new file in hidden appDataFolder via single atomic multipart/related upload
  const boundary = `weights_cloud_${Date.now().toString(36)}`;
  const metadata = JSON.stringify({
    name: CLOUD_STATE_FILENAME,
    parents: ['appDataFolder'],
    mimeType: 'application/json',
  });
  const multipartBody =
    `--${boundary}\r\n` +
    `Content-Type: application/json; charset=UTF-8\r\n\r\n` +
    `${metadata}\r\n` +
    `--${boundary}\r\n` +
    `Content-Type: application/json; charset=UTF-8\r\n\r\n` +
    `${jsonBody}\r\n` +
    `--${boundary}--`;

  const createRes = await fetch(
    'https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,modifiedTime',
    {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${accessToken}`,
        'Content-Type': `multipart/related; boundary=${boundary}`,
      },
      body: multipartBody,
    }
  );
  if (!createRes.ok) {
    const errJson = await createRes.json().catch(() => ({}));
    return classifyDriveError(createRes.status, errJson);
  }
  const created = await createRes.json().catch(() => ({}));
  return { ok: true, fileId: created.id || '' };
}

export function buildCloudPayloadFromState(state) {
  if (!state) return null;
  const realHistory = (state.history || []).filter((h) => h && h.id !== 'hist_seed_1');
  const historyToSave = realHistory.length ? realHistory.slice(0, 80) : [];

  return {
    schemaVersion: 1,
    updatedAt: Number(state.updatedAt) || Date.now(),
    accountSub: state.cloudSync?.sub || '',
    accountEmail: state.cloudSync?.email || '',
    settings: { ...(state.settings || {}) },
    athlete: {
      ...(state.athlete || {}),
      mesocycle: { ...(state.athlete?.mesocycle || {}) },
      fingerTraining: normalizeFingerTraining(
        state.athlete?.fingerTraining,
        state.athlete?.bodyweightKg
      ),
      lifts: { ...(state.athlete?.lifts || {}) },
      jointFlags: { ...(state.athlete?.jointFlags || {}) },
      formNotes: { ...(state.athlete?.formNotes || {}) },
    },
    floorOverrides: { ...(state.floorOverrides || {}) },
    friends: Array.isArray(state.friends)
      ? state.friends.map((f) => ({ ...f }))
      : [],
    deletedHistoryIds: Array.isArray(state.deletedHistoryIds)
      ? state.deletedHistoryIds.slice(-120)
      : [],
    history: historyToSave,
    wearablePrefs: {
      deviceType: state.wearable?.deviceType || 'fitbit_air',
      restingHr: state.wearable?.restingHr || 58,
      maxHr: state.wearable?.maxHr || 188,
      googleHealthAutoWrite: state.wearable?.googleHealthAutoWrite !== false,
      googleHealthClientId:
        state.wearable?.googleHealthClientId || DEFAULT_GOOGLE_CLIENT_ID,
      googleHealthClientSecret: state.wearable?.googleHealthClientSecret || '',
      uploadedSessionIds: { ...(state.wearable?.uploadedSessionIds || {}) },
    },
  };
}

export function computeCloudPayloadDigest(payload) {
  if (!payload) return '';
  return JSON.stringify({ ...payload, updatedAt: 0 });
}

function mergeFriendsLists(localFriends = [], cloudFriends = []) {
  const combined = [...(localFriends || []), ...(cloudFriends || [])].filter(
    (f) => f && f.pairSecret
  );
  const bySecret = new Map();
  for (const f of combined) {
    const prev = bySecret.get(f.pairSecret);
    if (!prev) {
      bySecret.set(f.pairSecret, { ...f });
    } else {
      bySecret.set(f.pairSecret, {
        ...prev,
        ...f,
        name: f.name && f.name !== 'Friend' ? f.name : prev.name,
        email: f.email || prev.email || '',
        addedAt: Math.min(Number(prev.addedAt) || Date.now(), Number(f.addedAt) || Date.now()),
      });
    }
  }
  return [...bySecret.values()];
}

function mergeHistories(localHist = [], cloudHist = []) {
  const combined = [...(localHist || []), ...(cloudHist || [])].filter(Boolean);
  const hasReal = combined.some((h) => h.id !== 'hist_seed_1');
  const seenIds = new Set();
  const seenFuzzy = new Set();
  const out = [];

  // Sort newest first before deduplicating
  combined.sort((a, b) => (Number(b.date) || 0) - (Number(a.date) || 0));

  for (const item of combined) {
    if (hasReal && item.id === 'hist_seed_1') continue;
    const idKey = String(item.id || '');
    const fuzzyKey = `${Math.round((Number(item.startedAt || item.date) || 0) / 60000)}_${item.splitName || ''}`;
    if (idKey && seenIds.has(idKey)) continue;
    if (seenFuzzy.has(fuzzyKey)) continue;
    if (idKey) seenIds.add(idKey);
    seenFuzzy.add(fuzzyKey);
    out.push(item);
  }
  return out.slice(0, 80);
}

function mergeLiftMaps(localLifts = {}, cloudLifts = {}, preferCloudOnTie = false) {
  const allIds = new Set([...Object.keys(cloudLifts || {}), ...Object.keys(localLifts || {})]);
  const rawMerged = {};

  for (const id of allIds) {
    const loc = localLifts?.[id];
    const cld = cloudLifts?.[id];
    if (loc && !cld) {
      rawMerged[id] = { ...loc };
      continue;
    }
    if (cld && !loc) {
      rawMerged[id] = { ...cld };
      continue;
    }

    const locAt = Number(loc.lastAt) || 0;
    const cldAt = Number(cld.lastAt) || 0;
    let winner;
    if (locAt !== cldAt) {
      winner = cldAt > locAt ? cld : loc;
    } else if (Boolean(cld.calibrated) !== Boolean(loc.calibrated)) {
      winner = cld.calibrated ? cld : loc;
    } else {
      winner = preferCloudOnTie ? cld : loc;
    }

    // Merge per-lift mini history deduplicated by minute
    const histCombined = [...(loc.history || []), ...(cld.history || [])].filter(Boolean);
    histCombined.sort((a, b) => (Number(a.date) || 0) - (Number(b.date) || 0));
    const dedupHist = [];
    const seenMin = new Set();
    for (const h of histCombined) {
      const mk = Math.round((Number(h.date) || 0) / 60000);
      if (mk && seenMin.has(mk)) continue;
      if (mk) seenMin.add(mk);
      dedupHist.push(h);
    }

    rawMerged[id] = {
      ...winner,
      calibrated: Boolean(loc.calibrated || cld.calibrated),
      history: dedupHist.slice(-12),
    };
  }

  return upgradeLiftsMap(rawMerged, {});
}

function mergeFingerTraining(localFt, cloudFt, bw = 70, preferCloudOnTie = false) {
  const loc = normalizeFingerTraining(localFt, bw);
  const cld = normalizeFingerTraining(cloudFt, bw);
  const locLast = Math.max(loc.lastSubmaxAt || 0, loc.lastMaxAt || 0);
  const cldLast = Math.max(cld.lastSubmaxAt || 0, cld.lastMaxAt || 0);
  const winner = cldLast !== locLast ? (cldLast > locLast ? cld : loc) : preferCloudOnTie ? cld : loc;

  const combinedLogs = [...(loc.recentLogs || []), ...(cld.recentLogs || [])].filter(Boolean);
  combinedLogs.sort((a, b) => (Number(b.date) || 0) - (Number(a.date) || 0));
  const seenIds = new Set();
  const dedupLogs = [];
  for (const item of combinedLogs) {
    const key = String(item.id || Math.round((Number(item.date) || 0) / 60000));
    if (seenIds.has(key)) continue;
    seenIds.add(key);
    dedupLogs.push(item);
  }

  return normalizeFingerTraining(
    {
      ...winner,
      calibrated2Hand: Boolean(loc.calibrated2Hand || cld.calibrated2Hand),
      calibrated1Arm: Boolean(loc.calibrated1Arm || cld.calibrated1Arm),
      mvc2Hand20mmKg:
        loc.calibrated2Hand && !cld.calibrated2Hand
          ? loc.mvc2Hand20mmKg
          : cld.calibrated2Hand && !loc.calibrated2Hand
          ? cld.mvc2Hand20mmKg
          : winner.mvc2Hand20mmKg,
      mvcLeft20mmKg:
        loc.calibrated1Arm && !cld.calibrated1Arm
          ? loc.mvcLeft20mmKg
          : cld.calibrated1Arm && !loc.calibrated1Arm
          ? cld.mvcLeft20mmKg
          : winner.mvcLeft20mmKg,
      mvcRight20mmKg:
        loc.calibrated1Arm && !cld.calibrated1Arm
          ? loc.mvcRight20mmKg
          : cld.calibrated1Arm && !loc.calibrated1Arm
          ? cld.mvcRight20mmKg
          : winner.mvcRight20mmKg,
      lastSubmaxAt: Math.max(loc.lastSubmaxAt || 0, cld.lastSubmaxAt || 0) || null,
      lastMaxAt: Math.max(loc.lastMaxAt || 0, cld.lastMaxAt || 0) || null,
      totalSessions: Math.max(loc.totalSessions || 0, cld.totalSessions || 0, dedupLogs.length),
      recentLogs: dedupLogs.slice(0, 20),
    },
    bw
  );
}

/**
 * Losslessly merge local device state and Google Drive `appDataFolder` cloud state.
 * - Isolates accounts if `localState.cloudSync.sub` belonged to a different Google user.
 * - Restores full profile + plan automatically when signing in on a fresh un-onboarded device.
 * - Unions workout history and selects per-machine freshest lift progression across active devices.
 */
export function mergeCloudAndLocalState(localState, cloudPayload, userProfile = null) {
  const defaults = createDefaultState();
  const prevSub = String(localState?.cloudSync?.sub || '').trim();
  const nextSub = String(userProfile?.sub || cloudPayload?.accountSub || prevSub).trim();
  const switchedAccount = Boolean(prevSub && nextSub && prevSub !== nextSub);

  // If a different Google user signed in on this browser, start from clean defaults before applying their cloud state
  const baseLocal = switchedAccount
    ? {
        ...defaults,
        partnerSync: { deviceId: localState?.partnerSync?.deviceId || defaults.partnerSync.deviceId },
        wearable: {
          ...defaults.wearable,
          googleHealthClientId:
            localState?.wearable?.googleHealthClientId || DEFAULT_GOOGLE_CLIENT_ID,
          googleHealthClientSecret: localState?.wearable?.googleHealthClientSecret || '',
          googleHealthAuth: null,
          googleHealthSummary: null,
        },
      }
    : localState;

  const nextCloudMeta = {
    ...defaults.cloudSync,
    ...(switchedAccount ? {} : baseLocal.cloudSync || {}),
    auth: localState?.cloudSync?.auth || null,
    sub: nextSub,
    email: userProfile?.email || cloudPayload?.accountEmail || baseLocal.cloudSync?.email || '',
    name: userProfile?.name || baseLocal.cloudSync?.name || '',
    picture: userProfile?.picture || baseLocal.cloudSync?.picture || '',
    lastError: '',
    driveApiEnableUrl: '',
  };

  // Case 1: No cloud backup exists yet for this Google account
  if (!cloudPayload || typeof cloudPayload !== 'object' || !cloudPayload.athlete) {
    const next = {
      ...baseLocal,
      cloudSync: nextCloudMeta,
    };
    if (
      next.athlete?.onboarded === false &&
      userProfile?.name &&
      (!next.athlete.name || next.athlete.name === 'You')
    ) {
      next.athlete = { ...next.athlete, name: userProfile.name };
    }
    return {
      state: next,
      restoredFromCloud: false,
      shouldRebuildBriefing: switchedAccount,
      needsInitialUpload: Boolean(next.athlete?.onboarded),
    };
  }

  const localRealHist = (baseLocal.history || []).filter((h) => h && h.id !== 'hist_seed_1');
  const isFreshLocalDevice = baseLocal.athlete?.onboarded === false && localRealHist.length === 0;

  // Case 2: Fresh un-onboarded device (e.g. laptop or new phone) signing into an existing cloud account
  if (isFreshLocalDevice) {
    const cAth = cloudPayload.athlete || {};
    const cWear = cloudPayload.wearablePrefs || {};
    const restored = {
      ...baseLocal,
      updatedAt: Number(cloudPayload.updatedAt) || Date.now(),
      settings: { ...defaults.settings, ...(cloudPayload.settings || {}) },
      athlete: {
        ...defaults.athlete,
        ...cAth,
        onboarded: cAth.onboarded ?? true,
        mesocycle: { ...defaults.athlete.mesocycle, ...(cAth.mesocycle || {}) },
        fingerTraining: normalizeFingerTraining(cAth.fingerTraining, cAth.bodyweightKg),
        lifts: upgradeLiftsMap(cAth.lifts || {}, {}),
        jointFlags: { ...(cAth.jointFlags || {}) },
        formNotes: { ...(cAth.formNotes || {}) },
      },
      floorOverrides: { ...(cloudPayload.floorOverrides || {}) },
      friends: mergeFriendsLists([], cloudPayload.friends || []),
      deletedHistoryIds: Array.isArray(cloudPayload.deletedHistoryIds)
        ? [...cloudPayload.deletedHistoryIds]
        : [],
      history: mergeHistories([], cloudPayload.history || []),
      wearable: {
        ...baseLocal.wearable,
        deviceType: cWear.deviceType || baseLocal.wearable.deviceType,
        restingHr: cWear.restingHr || cAth.baselineRhr || 58,
        maxHr: cWear.maxHr || cAth.maxHr || 188,
        googleHealthAutoWrite: cWear.googleHealthAutoWrite !== false,
        googleHealthClientId:
          baseLocal.wearable.googleHealthClientId ||
          cWear.googleHealthClientId ||
          DEFAULT_GOOGLE_CLIENT_ID,
        googleHealthClientSecret:
          baseLocal.wearable.googleHealthClientSecret || cWear.googleHealthClientSecret || '',
        uploadedSessionIds: {
          ...(baseLocal.wearable.uploadedSessionIds || {}),
          ...(cWear.uploadedSessionIds || {}),
        },
      },
      cloudSync: nextCloudMeta,
      activeSession: null,
    };
    reconcileWorkoutHistoryAndLastAt(restored);
    return {
      state: restored,
      restoredFromCloud: true,
      shouldRebuildBriefing: true,
      needsInitialUpload: false,
    };
  }

  // Case 3: Both local and cloud have active data for the same user -> smart timestamp & union merge
  const locUpd = Number(baseLocal.updatedAt) || 0;
  const cldUpd = Number(cloudPayload.updatedAt) || 0;
  const cloudNewer = cldUpd > locUpd;

  const locAth = baseLocal.athlete || defaults.athlete;
  const cldAth = cloudPayload.athlete || defaults.athlete;

  const locDone = locAth.onboarded === false ? 0 : Number(locAth.mesocycle?.totalCompleted) || 0;
  const cldDone = cldAth.onboarded === false ? 0 : Number(cldAth.mesocycle?.totalCompleted) || 0;
  const locLastW = locAth.onboarded === false ? 0 : Number(locAth.lastWorkoutAt) || 0;
  const cldLastW = cldAth.onboarded === false ? 0 : Number(cldAth.lastWorkoutAt) || 0;
  const cloudMesoAhead =
    cldDone > locDone || (cldDone === locDone && cldLastW > locLastW);

  const primaryAth = cloudNewer ? cldAth : locAth;
  const secondaryAth = cloudNewer ? locAth : cldAth;
  const mesoSource = cloudMesoAhead ? cldAth : locAth;

  const mergedJoints = { ...(secondaryAth.jointFlags || {}), ...(primaryAth.jointFlags || {}) };
  const mergedFormNotes = { ...(secondaryAth.formNotes || {}), ...(primaryAth.formNotes || {}) };
  const mergedLifts = mergeLiftMaps(
    locAth.onboarded === false ? {} : locAth.lifts,
    cldAth.onboarded === false ? {} : cldAth.lifts,
    cloudNewer
  );
  const mergedDeletedIds = [
    ...new Set([
      ...(Array.isArray(baseLocal.deletedHistoryIds) ? baseLocal.deletedHistoryIds : []),
      ...(Array.isArray(cloudPayload.deletedHistoryIds) ? cloudPayload.deletedHistoryIds : []),
    ]),
  ].slice(-120);
  const mergedHistory = mergeHistories(baseLocal.history, cloudPayload.history);
  const mergedFinger = mergeFingerTraining(
    locAth.onboarded === false ? null : locAth.fingerTraining,
    cldAth.onboarded === false ? null : cldAth.fingerTraining,
    primaryAth.bodyweightKg || 70,
    cloudNewer
  );

  const cWear = cloudPayload.wearablePrefs || {};
  const hasLiveMidWorkout =
    baseLocal.activeSession &&
    baseLocal.activeSession.phase !== 'summary' &&
    Boolean(baseLocal.activeSession.startedAt) &&
    Date.now() - (Number(baseLocal.activeSession.startedAt) || 0) < 6 * 3600 * 1000;

  const shouldRebuildBriefing =
    !hasLiveMidWorkout &&
    (cloudMesoAhead ||
      (cloudNewer &&
        (cldAth.goal !== locAth.goal ||
          JSON.stringify(cldAth.goals || []) !== JSON.stringify(locAth.goals || []) ||
          cldAth.climberMode !== locAth.climberMode ||
          cldAth.daysPerWeek !== locAth.daysPerWeek ||
          cldAth.targetMinutes !== locAth.targetMinutes ||
          JSON.stringify(cldAth.focusAreas) !== JSON.stringify(locAth.focusAreas))));

  const merged = {
    ...baseLocal,
    updatedAt: Math.max(locUpd, cldUpd, Date.now()),
    deletedHistoryIds: mergedDeletedIds,
    settings: cloudNewer
      ? { ...defaults.settings, ...(baseLocal.settings || {}), ...(cloudPayload.settings || {}) }
      : { ...defaults.settings, ...(cloudPayload.settings || {}), ...(baseLocal.settings || {}) },
    athlete: {
      ...defaults.athlete,
      ...secondaryAth,
      ...primaryAth,
      onboarded: Boolean(locAth.onboarded || cldAth.onboarded),
      mesocycle: { ...defaults.athlete.mesocycle, ...(mesoSource.mesocycle || {}) },
      lastWorkoutAt: Math.max(locLastW, cldLastW) || null,
      lastSplitId: mesoSource.lastSplitId || primaryAth.lastSplitId,
      lastUpperSplitId: mesoSource.lastUpperSplitId || primaryAth.lastUpperSplitId,
      fingerTraining: mergedFinger,
      lifts: mergedLifts,
      jointFlags: mergedJoints,
      formNotes: mergedFormNotes,
    },
    floorOverrides: cloudNewer
      ? { ...(baseLocal.floorOverrides || {}), ...(cloudPayload.floorOverrides || {}) }
      : { ...(cloudPayload.floorOverrides || {}), ...(baseLocal.floorOverrides || {}) },
    friends: mergeFriendsLists(baseLocal.friends, cloudPayload.friends),
    history: mergedHistory,
    wearable: {
      ...baseLocal.wearable,
      googleHealthClientId:
        baseLocal.wearable.googleHealthClientId ||
        cWear.googleHealthClientId ||
        DEFAULT_GOOGLE_CLIENT_ID,
      googleHealthClientSecret:
        baseLocal.wearable.googleHealthClientSecret || cWear.googleHealthClientSecret || '',
      uploadedSessionIds: {
        ...(cWear.uploadedSessionIds || {}),
        ...(baseLocal.wearable.uploadedSessionIds || {}),
      },
    },
    cloudSync: nextCloudMeta,
    activeSession: shouldRebuildBriefing ? null : baseLocal.activeSession,
  };

  reconcileWorkoutHistoryAndLastAt(merged);

  return {
    state: merged,
    restoredFromCloud: cloudNewer || cloudMesoAhead,
    shouldRebuildBriefing,
    needsInitialUpload: false,
  };
}
