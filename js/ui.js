/**
 * Weights — Overhauled Clean UI Renderers
 * Plain-English + German gym stickers + Inline Machine Diagrams + 1-Tap Rep Logging
 */

import { MATRIX_CATALOG } from './matrix-catalog.js';
import {
  GYM_MACHINES,
  getMachineById,
  getGermanMachineName,
  getEffectivePos,
  getEffectiveFloorDims,
  getEffectiveMachineSpec,
  buildFloorDiffSummary,
  getZoneInfo,
  renderFloorPlanSvg,
} from './floor.js';
import {
  GOAL_PROFILES,
  SELECTABLE_GOALS,
  CARDIO_PROFILES,
  FOCUS_AREAS,
  PAIN_LOCATIONS,
  MESOCYCLE_WEEKS,
  STANDARD_MESO_WEEKS,
  getSelectableGoalsForUi,
  hasAthleteGoal,
  isClimberAthlete,
  describeAthleteGoals,
  getMesocyclePhase,
  computeRelativePullInfo,
  getHrBand,
  getStepLabel,
  buildRepChoices,
  formatLoad,
  formatRepRange,
  formatDurationShort,
  formatRelativeDays,
  describeSetEffortTarget,
  describeWeekEffortSummary,
} from './science.js';
import {
  SPLIT_TEMPLATES,
  getAvailableSplitsForAthlete,
  getActiveStep,
  getCurrentSetInfo,
  buildStationSwapProposals,
  buildSessionExtensionOptions,
} from './planner.js';
import { renderQrCodeSvg } from './qr.js';
import { encodeSharePayload, APP_VERSION } from './state.js';
import {
  getMachineGuide,
  diagnoseMachineIssue,
  renderFormDiagramSvg,
} from './form-coach.js';
import { WEARABLE_PRESETS, GOOGLE_HEALTH_SCOPE_LIST } from './wearable.js';
import {
  HANGBOARD_PROTOCOLS,
  normalizeFingerTraining,
  getCollagenWindowStatus,
  recommendFingerProtocol,
  getHangboardOverviewBadge,
} from './hangboard.js';

export function esc(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

export function formatClock(sec) {
  const s = Math.max(0, Math.round(Number(sec) || 0));
  const m = Math.floor(s / 60);
  const r = s % 60;
  return `${String(m).padStart(2, '0')}:${String(r).padStart(2, '0')}`;
}

export function renderLiveHrStrip(wearableSnap, hrBand = null, state = null) {
  const isLive = wearableSnap.status === 'connected' || wearableSnap.status === 'simulating';
  const isConnecting = wearableSnap.status === 'connecting';
  if (!isLive) {
    const devType = state?.wearable?.deviceType || wearableSnap?.preset?.id || 'fitbit_air';
    const shortName = devType === 'garmin_venu_4s' ? 'Garmin' : 'Fitbit';
    return `
      <button type="button" class="live-hr-strip" data-action="${
        isConnecting ? 'open-wearable-modal' : 'wearable-quick-connect'
      }">
        <span class="live-hr-left">
          <span class="live-hr-bpm" style="color:var(--text-secondary);">♥</span>
          <span class="live-hr-zone">${
            isConnecting
              ? esc(wearableSnap.connectingStage || `Pairing ${shortName}…`)
              : `Tap to connect ${shortName} live HR`
          }</span>
        </span>
        <span class="chip ${isConnecting ? 'is-warn' : 'is-prime'}">${
          isConnecting ? 'Pairing…' : 'Connect'
        }</span>
      </button>
    `;
  }

  const bpm = wearableSnap.bpm;
  let cue = bpm ? `${wearableSnap.zone.label}` : 'Acquiring pulse…';
  if (bpm && hrBand) {
    if (bpm < hrBand.min) cue = `Target ${hrBand.min}–${hrBand.max} · Speed up slightly`;
    else if (bpm > hrBand.max) cue = `Target ${hrBand.min}–${hrBand.max} · Ease pace`;
    else cue = `In target zone (${hrBand.min}–${hrBand.max})`;
  }

  let waveSvg = '';
  const samples = wearableSnap.samples || [];
  if (samples.length >= 2) {
    const vals = samples.map((x) => x.bpm);
    const min = Math.min(...vals, 80);
    const max = Math.max(...vals, 155);
    const span = max - min || 1;
    const pts = vals
      .map(
        (v, i) =>
          `${(2 + (i / Math.max(1, vals.length - 1)) * 74).toFixed(1)},${(
            20 -
            ((v - min) / span) * 16
          ).toFixed(1)}`
      )
      .join(' ');
    const [lx, ly] = pts.split(' ').pop().split(',');
    waveSvg = `<svg width="78" height="22" viewBox="0 0 78 22" aria-hidden="true"><polyline fill="none" stroke="${wearableSnap.zone.color}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" points="${pts}" /><circle cx="${lx}" cy="${ly}" r="2.5" fill="${wearableSnap.zone.color}" /></svg>`;
  }

  return `
    <button type="button" class="live-hr-strip" data-action="open-wearable-modal">
      <span class="live-hr-left">
        <span class="live-hr-bpm" style="color:${wearableSnap.zone.color};">${bpm ?? '--'}</span>
        <span class="live-hr-zone">bpm · ${esc(cue)}</span>
      </span>
      ${waveSvg}
    </button>
  `;
}

export function renderDeckSegments(session, state = null) {
  if (state?.athlete?.onboarded === false) return '';
  if (!session?.steps?.length) return '';
  const isBriefing = session.phase === 'briefing';
  const isSummary = session.phase === 'summary';
  const hasProgress = Boolean(session.startedAt);

  return session.steps
    .map((st, idx) => {
      const m = getMachineById(st.stationId);
      let cls = 'deck-seg';
      if (isSummary || st.done) cls += ' is-done';
      else if ((!isBriefing || hasProgress) && idx === session.currentStepIndex) cls += ' is-active';
      return `<span class="${cls}" title="${idx + 1}. ${esc(m?.name || '')}"></span>`;
    })
    .join('');
}

export function renderHeaderLeft(state, session, wearableSnap) {
  const isOnboarding = state?.athlete?.onboarded === false;
  const inWorkout = !isOnboarding && session && (session.phase === 'active' || session.phase === 'resting');
  if (inWorkout) {
    return `<button type="button" class="deck-back-btn" data-action="return-to-briefing">‹ Overview</button>`;
  }
  const ghAuth = state.wearable?.googleHealthAuth;
  const isGhSynced = Boolean(ghAuth?.refreshToken || (ghAuth?.accessToken && Number(ghAuth.expiresAt) > Date.now()));
  const isBleLive = wearableSnap?.status === 'connected' || wearableSnap?.status === 'simulating';
  const customName =
    !isOnboarding && state.athlete?.name && state.athlete.name !== 'You'
      ? ` · ${state.athlete.name}`
      : '';
  return `
    <span class="deck-brand">
      <span class="deck-sync-dot ${isGhSynced || isBleLive ? 'is-synced' : ''}"></span>
      <span class="brand-name-text">Weights${esc(customName)}</span>
    </span>
  `;
}

export function renderHeaderHrPill(wearableSnap, state = null) {
  if (state?.athlete?.onboarded === false) return '';
  const isLive = wearableSnap?.status === 'connected' || wearableSnap?.status === 'simulating';
  if (isLive) {
    return `
      <button type="button" class="deck-hr-pill" data-action="open-wearable-modal" aria-label="Heart Rate Sensor">
        ♥ ${wearableSnap.bpm ?? '…'} bpm
      </button>
    `;
  }
  if (wearableSnap?.status === 'connecting') {
    return `
      <button type="button" class="deck-hr-pill is-connecting" data-action="open-wearable-modal" aria-label="Pairing Heart Rate Sensor">
        ♥ Pairing…
      </button>
    `;
  }
  const devType = state?.wearable?.deviceType || wearableSnap?.preset?.id || 'fitbit_air';
  const shortName = devType === 'garmin_venu_4s' ? 'Garmin' : 'Fitbit';
  const label = wearableSnap?.canReconnect ? `♥ Reconnect ${shortName}` : `♥ Connect ${shortName}`;
  return `
    <button type="button" class="deck-hr-pill is-idle" data-action="wearable-quick-connect" aria-label="Connect ${esc(
      shortName
    )} Heart Rate">
      ${esc(label)}
    </button>
  `;
}

export function renderCoachStage(
  state,
  session,
  timerSnap,
  wearableSnap,
  onboardingDraft = null,
  partnerSnap = null
) {
  if (state?.athlete?.onboarded === false) {
    return renderOnboardingStage(state, onboardingDraft);
  }
  if (!session) return '';

  if (session.phase === 'briefing') {
    return renderBriefingStage(state, session, partnerSnap, timerSnap);
  }
  if (session.phase === 'summary') {
    return renderSummaryStage(state, session, wearableSnap);
  }
  return renderActiveDeckStage(state, session, timerSnap, wearableSnap);
}

export function renderOnboardingStage(state, draft = null) {
  const d = draft || {
    name: state.athlete?.name && state.athlete.name !== 'You' ? state.athlete.name : '',
    bodyweightKg: state.athlete?.bodyweightKg || 65,
    age: state.athlete?.age || 33,
    goal: 'hypertrophy',
    goals: ['hypertrophy', 'fat_loss'],
    focusAreas: ['glutes', 'core'],
    cardioGoal: 'fat_burn',
    daysPerWeek: 3,
    targetMinutes: 45,
    experience: 'moderate',
    climberMode: false,
  };

  const cloudEmail = String(state.cloudSync?.email || '').trim();
  const selectedGoals = getSelectableGoalsForUi(d);
  const goalSummary = describeAthleteGoals({ ...d, goals: selectedGoals, goal: selectedGoals[0] });
  const isBalancedFocus = !Array.isArray(d.focusAreas) || d.focusAreas.length === 0;
  const isClimberDraft = Boolean(d.climberMode);

  const expLevels = [
    { id: 'beginner', label: 'New / Light' },
    { id: 'moderate', label: 'Moderate' },
    { id: 'experienced', label: 'Experienced' },
  ];

  return `
    <form id="onboarding-form" class="onboard-form">
      <div class="onboard-card">
        <div class="deck-status-row">
          <span class="deck-status-pill">● Custom Coach Setup</span>
          ${
            cloudEmail
              ? `<span class="mono" style="color:var(--accent-green);font-size:0.74rem;">✓ ${esc(cloudEmail)}</span>`
              : `<button type="button" class="deck-foot-link is-walk" data-action="google-signin">☁️ Sign in with Google →</button>`
          }
        </div>

        <div>
          <h2 class="deck-station-title">Build Your Custom Plan</h2>
          <div class="deck-station-sub">${
            cloudEmail
              ? 'Choose one or more goals below — your plan &amp; workouts auto-sync across devices.'
              : 'Pick one or combine goals below, or sign in with Google above to restore a plan.'
          }</div>
        </div>

        <div class="field-grid-3">
          <div class="field">
            <label for="ob-name">First Name</label>
            <input id="ob-name" name="name" class="field-input" type="text" placeholder="e.g. Anna" value="${esc(d.name || '')}" />
          </div>
          <div class="field">
            <label for="ob-bw">Weight (kg)</label>
            <input id="ob-bw" name="bodyweightKg" class="field-input mono" type="number" step="0.5" min="35" max="180" value="${d.bodyweightKg || 65}" />
          </div>
          <div class="field">
            <label for="ob-age">Age</label>
            <input id="ob-age" name="age" class="field-input mono" type="number" min="14" max="95" value="${d.age || 33}" />
          </div>
        </div>

        <div class="sheet-section" style="gap:6px;">
          <div style="display:flex;align-items:baseline;justify-content:space-between;gap:8px;">
            <span class="sheet-label">Training Goals</span>
            <span class="mono" style="font-size:0.68rem;color:${goalSummary.isMulti ? 'var(--accent-green)' : 'var(--text-muted)'};font-weight:${goalSummary.isMulti ? '700' : '500'};">${esc(goalSummary.badge)}</span>
          </div>
          <div class="option-grid-2">
            ${SELECTABLE_GOALS.map((g) => {
              const isSel = selectedGoals.includes(g.id);
              return `
                <button type="button" class="option-card ${isSel ? 'is-selected' : ''}" data-action="onboard-set-goal" data-goal="${g.id}" aria-pressed="${isSel}">
                  <div class="option-card-head">
                    <strong>${esc(g.short)}</strong>
                    <span class="option-check" aria-hidden="true">✓</span>
                  </div>
                  <span>${esc(g.tagline)}</span>
                </button>`;
            }).join('')}
          </div>
        </div>

        <div class="sheet-section" style="gap:6px;">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
            <span class="sheet-label">Priority Areas</span>
            <button type="button" class="deck-foot-link ${isClimberDraft ? 'is-walk' : ''}" style="font-size:0.68rem;padding:0;" data-action="onboard-toggle-climber" aria-pressed="${isClimberDraft}">
              🧗 Climber mode: ${isClimberDraft ? 'On' : 'Off'}
            </button>
          </div>
          <div class="pill-row">
            <button type="button" class="seg-btn ${isBalancedFocus ? 'is-active' : ''}" data-action="onboard-toggle-focus" data-area="balanced">Full Body</button>
            ${FOCUS_AREAS.map((f) => {
              const on = (d.focusAreas || []).includes(f.id);
              return `<button type="button" class="seg-btn ${on ? 'is-active' : ''}" data-action="onboard-toggle-focus" data-area="${f.id}">${esc(f.label)}</button>`;
            }).join('')}
          </div>
        </div>

        <div class="field-grid-2">
          <div class="sheet-section" style="gap:5px;">
            <span class="sheet-label">Days / Week</span>
            <div class="seg-row">
              ${[2, 3, 4]
                .map(
                  (n) => `<button type="button" class="seg-btn ${d.daysPerWeek === n ? 'is-active' : ''}" style="flex:1;text-align:center;" data-action="onboard-set-days" data-days="${n}">${n}d</button>`
                )
                .join('')}
            </div>
          </div>

          <div class="sheet-section" style="gap:5px;">
            <span class="sheet-label">Session Length</span>
            <div class="seg-row">
              ${[30, 45, 60]
                .map(
                  (m) => `<button type="button" class="seg-btn ${d.targetMinutes === m ? 'is-active' : ''}" style="flex:1;text-align:center;" data-action="onboard-set-mins" data-min="${m}">${m}m</button>`
                )
                .join('')}
            </div>
          </div>
        </div>

        <div class="sheet-section" style="gap:5px;">
          <span class="sheet-label">Starting Weights Calibration</span>
          <div class="seg-row">
            ${expLevels
              .map(
                (lv) => `<button type="button" class="seg-btn ${d.experience === lv.id ? 'is-active' : ''}" style="flex:1;text-align:center;" data-action="onboard-set-exp" data-exp="${lv.id}">${esc(lv.label)}</button>`
              )
              .join('')}
          </div>
        </div>
      </div>

      <button type="submit" id="finish-onboarding-btn" class="btn btn-primary cta-giant">
        Build My Custom Plan →
      </button>
    </form>
  `;
}

export const PREWORKOUT_FEEDBACK_CHIPS = [
  { label: 'Tired today', text: 'low energy today' },
  { label: 'Feel strong', text: 'feeling strong push hard' },
  { label: 'Grip / wrists tired', text: 'grip forearms tired' },
  { label: '+ Glutes', text: 'more glutes' },
  { label: '+ Core', text: 'more core' },
  { label: 'Skip cardio', text: 'skip cardio' },
];

function renderBriefingStage(state, session, partnerSnap = null, timerSnap = null) {
  const athlete = state.athlete;
  const unit = state.settings.unit;
  const meso = getMesocyclePhase(session.mesoWeek || athlete.mesocycle?.week || 1, athlete);
  const goalDesc = describeAthleteGoals(athlete);
  const rd = session.readiness;
  const isWarn = rd.tier !== 'prime' && rd.tier !== 'ready';
  const ghAuth = state.wearable?.googleHealthAuth;
  const hasActiveHealthToken = Boolean(
    ghAuth?.refreshToken || (ghAuth?.accessToken && Number(ghAuth.expiresAt) > Date.now())
  );
  const isGhSynced = Boolean(hasActiveHealthToken && state.wearable?.googleHealthSummary);
  const cloudEmail = String(state.cloudSync?.email || '').trim();
  const cloudAuth = state.cloudSync?.auth;
  const hasActiveCloudToken = Boolean(
    cloudAuth?.refreshToken || (cloudAuth?.accessToken && Number(cloudAuth.expiresAt) > Date.now())
  );
  const hasDriveScope = String(cloudAuth?.scope || '').includes('drive.appdata');
  const needsGoogleSignIn = !cloudEmail;
  const needsQuickTokenRefresh =
    Boolean(cloudEmail) &&
    (!hasDriveScope || !hasActiveCloudToken) &&
    Date.now() - (Number(state.cloudSync?.lastSyncedAt) || 0) > 6 * 3600 * 1000;

  const statusText = isGhSynced ? `Google Health Synced · ${rd.label}` : `${rd.label}${rd.summary ? ` · ${rd.summary}` : ''}`;
  const phaseLabel =
    hasAthleteGoal(athlete, 'max_strength') && !goalDesc.isMulti
      ? `${meso.name} (W${meso.week}/8)`
      : `${goalDesc.short} · ${meso.name}`;

  const subParts = [];
  if (session.feedbackNote) {
    subParts.push(`Adjusted: ${session.feedbackNote}`);
  } else {
    if (isGhSynced && rd.summary) subParts.push(rd.summary);
    const rawReason = String(session.splitReason || phaseLabel);
    const liveReason = athlete.lastWorkoutAt
      ? rawReason.replace(
          /^Last workout [^·]+·\s*/,
          `Last workout ${formatRelativeDays(athlete.lastWorkoutAt)} · `
        )
      : rawReason.replace(/^Last workout [^·]+·\s*/, '');
    subParts.push(liveReason);
    if (isGhSynced) subParts.push(phaseLabel);
  }

  const hasStartedProgress = Boolean(session.startedAt);

  const rowsHtml = session.steps
    .map((st, idx) => {
      const m = getEffectiveMachineSpec(getMachineById(st.stationId), state.floorOverrides);
      const isCurStep = hasStartedProgress && !st.done && idx === session.currentStepIndex;
      let rxRight = '';
      if (st.done) {
        rxRight = '✓ Done';
      } else if (st.type === 'warmup') {
        rxRight =
          isCurStep && timerSnap?.running && timerSnap.mode === 'warmup'
            ? timerSnap.overtime
              ? '✓ Time up · Tap Resume'
              : `⏱ ${formatClock(timerSnap.remainingSec)} left`
            : `${Math.round(st.durationSec / 60)}m warm-up`;
      } else if (st.type === 'cardio') {
        const isVo2 = String(st.protocol || '').startsWith('vo2');
        rxRight =
          isCurStep && timerSnap?.running && timerSnap.mode === 'cardio'
            ? timerSnap.overtime
              ? '✓ Time up · Tap Resume'
              : `⏱ ${formatClock(timerSnap.remainingSec)} left`
            : `${Math.round(st.durationSec / 60)}m ${isVo2 ? 'VO₂' : 'Zone 2'}`;
      } else {
        const work = st.sets.filter((s) => s.kind === 'work');
        const fw = work.find((s) => !s.done) || work[0] || {};
        const repStr = formatRepRange(fw.repMin, fw.repMax, fw.targetReps);
        const loadTxt =
          m?.loadType === 'bodyweight' ? 'BW' : formatLoad(m, fw.weightKg || 0, unit).primary;
        rxRight = `${work.length} × ${repStr} · ${loadTxt}`;
      }
      const shareTag = st.sharedMachine ? ' 🔄' : '';

      return `
        <button type="button" class="deck-set-row ${st.done ? 'is-done' : isCurStep ? 'is-active' : ''}" data-action="open-form-modal-for" data-machine-id="${esc(
          st.stationId
        )}" data-step-index="${idx}">
          <span class="deck-set-left">
            <span class="deck-set-title">${idx + 1}. ${esc(compactStationName(m))}${shareTag}</span>
          </span>
          <span class="deck-set-right ${st.done ? 'is-done' : isCurStep ? 'is-active' : ''}">${esc(rxRight)}</span>
        </button>
      `;
    })
    .join('');

  const pMode = partnerSnap?.mode || (session.tempGroup ? 'grouped' : 'off');
  const sessionInvites = partnerSnap?.sessionInvites || [];
  const friendRequests = partnerSnap?.friendRequests || [];
  const invitingName = partnerSnap?.invitingFriend?.name || 'Friend';
  const groupPeer = session.livePartnerName || partnerSnap?.peerName || session.tempGroup?.peerName || 'Friend';

  let footHtml = '';
  if (pMode === 'grouped') {
    footHtml = `
      <div class="deck-card-foot">
        <button type="button" class="deck-foot-link is-walk" data-action="open-partner-modal">
          👥 Training w/ ${esc(groupPeer)} · Shared Plan
        </button>
        <button type="button" class="deck-foot-link" data-action="leave-partner-group">
          Leave
        </button>
      </div>
    `;
  } else if (pMode === 'inviting') {
    footHtml = `
      <div class="deck-card-foot">
        <button type="button" class="deck-foot-link is-walk" data-action="open-partner-modal">
          ⏳ Waiting for ${esc(invitingName)} to join…
        </button>
        <button type="button" class="deck-foot-link" data-action="leave-partner-group">
          Cancel
        </button>
      </div>
    `;
  } else if (sessionInvites.length > 0) {
    const inv = sessionInvites[0];
    footHtml = `
      <div class="deck-card-foot">
        <button type="button" class="deck-foot-link is-walk" data-action="accept-friend-session" data-friend-id="${esc(inv.friendId)}">
          👥 Join ${esc(inv.friendName)}'s Workout →
        </button>
        <button type="button" class="deck-foot-link" data-action="dismiss-friend-session" data-friend-id="${esc(inv.friendId)}">
          Dismiss
        </button>
      </div>
    `;
  } else {
    const reqBadge = friendRequests.length > 0 ? ` (${friendRequests.length})` : '';
    const hbBadge = getHangboardOverviewBadge(state.athlete);
    const hasCloudFoot = Boolean(needsGoogleSignIn || needsQuickTokenRefresh);
    const friendLbl = hbBadge && hasCloudFoot ? `👥 Friend${reqBadge}` : `👥 Train w/ Friend${reqBadge}`;
    const hbLbl =
      hbBadge && hasCloudFoot
        ? hbBadge.doneToday
          ? '✓ Fingers'
          : '🧗 5.5m'
        : hbBadge?.label || '';
    footHtml = `
      <div class="deck-card-foot">
        <button type="button" class="deck-foot-link ${friendRequests.length > 0 ? 'is-walk' : ''}" data-action="open-partner-modal">
          ${esc(friendLbl)}
        </button>
        ${
          hbBadge
            ? `<button type="button" class="deck-foot-link ${hbBadge.doneToday ? '' : 'is-walk'}" title="${esc(
                hbBadge.title
              )}" data-action="open-hangboard-modal">${esc(hbLbl)}</button>`
            : ''
        }
        ${
          needsGoogleSignIn
            ? `<button type="button" class="deck-foot-link is-walk" data-action="google-signin">${
                hbBadge ? '☁️ Sign in →' : '☁️ Sign in with Google →'
              }</button>`
            : needsQuickTokenRefresh
            ? `<button type="button" class="deck-foot-link is-walk" data-action="google-quick-sync">🔄 Sync Cloud →</button>`
            : ''
        }
      </div>
    `;
  }

  return `
    <section class="deck-stage">
      <div class="deck-card">
        <div class="deck-status-row">
          <span class="deck-status-pill ${isWarn ? 'is-warn' : ''}">● ${esc(statusText)}</span>
          <span class="mono" style="color:var(--text-secondary);">~${session.estimatedMin} min</span>
        </div>

        <div style="flex-shrink:0;">
          <h2 class="deck-station-title">${esc(session.splitName)}</h2>
          <div class="deck-station-sub">${esc(subParts.join(' · '))}</div>
        </div>

        <div class="deck-sets-list">
          ${rowsHtml}
        </div>

        ${footHtml}
      </div>

      <div class="deck-arrive-actions">
        <button type="button" class="deck-tweak-btn" data-action="open-tweak-modal">Tweak</button>
        <button type="button" id="start-session-btn" class="btn btn-primary cta-giant" style="flex:1;" data-action="${
          hasStartedProgress ? 'resume-session' : 'start-session'
        }">
          ${hasStartedProgress ? 'Resume Workout →' : 'Start Workout'}
        </button>
      </div>
    </section>
  `;
}

function compactStationName(m) {
  if (!m) return '';
  if (m.id === 'm_abs_mat') return 'Hollow Leg Lowers';
  if (m.id === 'm_low_row') return 'Low Cable Row';
  if (m.id === 'm_lat_pull') return 'Lat Pulldown (Wide)';
  if (m.id === 'm_pullup') return 'Lat Pulldown (Close V)';
  if (m.name && m.name.includes(' · ')) return m.name.split(' · ')[0];
  return m.name || m.shortName || '';
}

function renderActiveDeckStage(state, session, timerSnap, wearableSnap) {
  const step = getActiveStep(session);
  if (!step) return '';
  const machine = getEffectiveMachineSpec(getMachineById(step.stationId), state.floorOverrides);
  const unit = state.settings.unit;
  const isResting = session.phase === 'resting' && timerSnap.running;
  const info = step.type === 'lift' ? getCurrentSetInfo(step) : null;
  const walkM = Math.round(Number(step.walkMeters) || 0);

  const isTransitionToNewStation =
    isResting &&
    ((step.type === 'lift' && step.sets.every((s) => !s.done)) || step.type === 'cardio');

  const partnerHtml = step.partner
    ? step.partner.shared
      ? `
        <div class="partner-strip">
          <span>🔄 Share w/ <strong>${esc(step.partner.name)}</strong> · ${esc(
            step.partner.prescription
          )}</span>
          <span class="partner-strip-meta">Alternate</span>
        </div>
      `
      : `
        <div class="partner-strip">
          <span>👥 ${esc(step.partner.name)}: <strong>${esc(step.partner.stationName)}</strong> · ${esc(
            step.partner.prescription
          )}</span>
          <span class="partner-strip-meta">${Math.round(step.partner.distanceM)}m</span>
        </div>
      `
    : '';

  const walkLabel = walkM > 0 ? `📍 Walk ${walkM}m · Setup & Map` : '📍 Setup & Map';
  const defaultGuideTab =
    walkM >= 4 && (!info || info.arrayIndex === 0) ? 'map' : 'guide';

  // Card header subtitle + optional +/- weight steppers
  let subHardwareLine = machine.gymLabel || '';
  let nudgeBtnsHtml = '';

  if (step.type === 'lift' && info) {
    const loadInfo = formatLoad(machine, info.set.weightKg, unit);
    const stepLbl = getStepLabel(machine, unit);
    if (machine.loadType !== 'bodyweight') {
      subHardwareLine = `${machine.gymLabel ? `${machine.gymLabel} · ` : ''}${loadInfo.sub}`;
      nudgeBtnsHtml = `
        <div class="deck-nudge-pair">
          <button type="button" class="deck-nudge-btn" data-action="nudge-load" data-dir="-1" aria-label="Decrease weight by ${esc(
            stepLbl
          )}" title="−${esc(stepLbl)}">−</button>
          <button type="button" class="deck-nudge-btn" data-action="nudge-load" data-dir="1" aria-label="Increase weight by ${esc(
            stepLbl
          )}" title="+${esc(stepLbl)}">+</button>
        </div>
      `;
    } else {
      subHardwareLine = `${machine.gymLabel ? `${machine.gymLabel} · ` : ''}${machine.setup || step.setup}`;
    }
  } else {
    subHardwareLine = `${machine.gymLabel ? `${machine.gymLabel} · ` : ''}${
      step.type === 'lift' ? machine.setup || step.setup : step.setup
    }`;
  }

  const pinnedStepCue = state.athlete?.formNotes?.[machine.id]?.pinnedCue || '';
  const cueText =
    step.liveNote || (step.type === 'lift' ? pinnedStepCue || machine.cue || step.cue : step.cue);
  const cueHtml = cueText
    ? `<div class="deck-station-cue ${step.liveNote ? 'is-adapted' : ''}">${esc(cueText)}</div>`
    : '';

  // Inline Set Checklist inside Station Card
  let setsListHtml = '';
  if (step.type === 'lift') {
    let workCounter = 0;
    const totalWorkCount = step.sets.filter((x) => x.kind === 'work').length;
    setsListHtml = `
      <div class="deck-sets-list">
        ${step.sets
          .map((s, idx) => {
            const isWarm = s.kind === 'warmup';
            if (!isWarm) workCounter += 1;
            const rowTitle = isWarm
              ? `Warm-up Set${s.warmupTotal > 1 ? ` ${s.warmupIndex}` : ''}`
              : `Set ${workCounter}`;
            const loadTxt =
              machine.loadType === 'bodyweight'
                ? 'Bodyweight'
                : formatLoad(machine, s.weightKg, unit).primary;
            const isCurrent = info && idx === info.arrayIndex;

            let rightTxt = '';
            let rightCls = 'deck-set-right';
            let rowCls = 'deck-set-row';

            if (s.done) {
              rowCls += ' is-done';
              rightCls += ' is-done';
              rightTxt = `✓ ${s.actualReps || s.targetReps} reps`;
            } else {
              const rowEffort = isWarm
                ? null
                : describeSetEffortTarget({
                    athlete: state.athlete,
                    session,
                    machine,
                    set: s,
                    workNumber: workCounter,
                    totalWorkSets: totalWorkCount,
                  });
              const workLabel = `${formatRepRange(s.repMin, s.repMax, s.targetReps)} reps${
                rowEffort?.rowBadge || ''
              }`;
              if (isCurrent) {
                rowCls += ' is-active';
                if (!isResting) rightCls += ' is-active';
              }
              rightTxt = isWarm ? `${s.targetReps} easy reps` : workLabel;
            }

            return `
              <div class="${rowCls}">
                <span class="deck-set-left">
                  <span class="deck-set-title">${esc(rowTitle)} ·</span>
                  <span class="deck-set-load">${esc(loadTxt)}</span>
                </span>
                <span class="${rightCls}">${esc(rightTxt)}</span>
              </div>
            `;
          })
          .join('')}
      </div>
    `;
  } else {
    const band = step.hrBand;
    const blockTitle =
      step.type === 'warmup'
        ? 'Easy Progressive Warm-up'
        : step.heroLabel ||
          (String(step.protocol || '').startsWith('vo2') ? 'VO₂ Intervals' : 'Steady Zone 2');
    setsListHtml = `
      <div class="deck-sets-list">
        <div class="deck-set-row is-active">
          <span class="deck-set-title">${esc(blockTitle)}</span>
          <span class="deck-set-right is-active">${band.min}–${band.max} bpm</span>
        </div>
        ${renderLiveHrStrip(wearableSnap, band, state)}
      </div>
    `;
  }

  // First-exposure 1-tap calibration bar (shown once on Rest right after Set 1 of an uncalibrated weighted machine)
  const showCalibration =
    isResting &&
    !isTransitionToNewStation &&
    step.type === 'lift' &&
    info &&
    !info.isWarmup &&
    info.workNumber === 2 &&
    machine.loadType !== 'bodyweight' &&
    machine.loadType !== 'cardio' &&
    !state.athlete.lifts?.[step.stationId]?.calibrated &&
    !session.isDeload;

  const calSteps = machine.stackMode === 'ultra_standard' ? 4 : 2;
  const calibrationHtml = showCalibration
    ? `
      <div class="list-card" style="flex-direction:column;align-items:stretch;gap:7px;">
        <span class="spec-tile-sub" style="font-weight:700;">First time tracking ${esc(
          machine.shortName
        )} — how did Set 1 feel?</span>
        <div class="seg-row">
          <button type="button" class="seg-btn" data-action="calibrate-lift" data-calibrate="easy">Too Light (+${calSteps})</button>
          <button type="button" class="seg-btn is-active" data-action="calibrate-lift" data-calibrate="good">Spot On</button>
          <button type="button" class="seg-btn" data-action="calibrate-lift" data-calibrate="hard">Too Heavy (−${calSteps})</button>
        </div>
      </div>
    `
    : '';

  // Bottom Dock: Rest Countdown vs Timed Block vs Rep Keys
  let dockHtml = '';
  if (isResting) {
    const timeStr = timerSnap.overtime
      ? `+${formatClock(timerSnap.overtimeSec)}`
      : formatClock(timerSnap.remainingSec);
    const hrNote = wearableSnap.bpm ? ` · ♥ ${wearableSnap.bpm}` : '';
    const restTitle = timerSnap.hrReason
      ? timerSnap.hrReason
      : isTransitionToNewStation && walkM > 0
      ? `Walk ${walkM}m to ${machine.shortName}${hrNote}`
      : `Next: ${
          step.type === 'cardio'
            ? 'Cardio'
            : info?.isWarmup
            ? `Warm-up Set${info.set.warmupTotal > 1 ? ` ${info.set.warmupIndex}` : ''}`
            : `Set ${info?.workNumber || 1}`
        }${hrNote}`;

    dockHtml = `
      <div class="deck-dock is-resting">
        <div class="deck-rest-row">
          <div>
            <div class="deck-dock-label">${esc(restTitle)}</div>
            <div class="deck-rest-clock">${timeStr}</div>
          </div>
          <div class="deck-rest-btns">
            <button type="button" class="btn btn-secondary btn-sm mono" data-action="timer-adjust" data-delta="-15">-15s</button>
            <button type="button" class="btn btn-secondary btn-sm mono" data-action="timer-adjust" data-delta="30">+30s</button>
            <button type="button" class="btn btn-primary btn-sm" style="min-height:42px;padding:0 12px;" data-action="end-rest-now">
              Next Set →
            </button>
          </div>
        </div>
        <div class="rest-progress-track" style="margin-top:2px;">
          <div class="rest-progress-fill" style="width:${Math.round(timerSnap.progress * 100)}%;background:var(--success);"></div>
        </div>
      </div>
    `;
  } else if (step.type === 'warmup' || step.type === 'cardio') {
    const isRunningThis = timerSnap.running && timerSnap.mode === step.type;
    const displaySec = isRunningThis ? timerSnap.remainingSec : step.durationSec;

    if (isRunningThis && timerSnap.overtime) {
      const nextUndoneStep =
        session.steps.slice(session.currentStepIndex + 1).find((s) => !s.done) ||
        session.steps.find((s, idx) => idx !== session.currentStepIndex && !s.done) ||
        null;
      const nextMachine = nextUndoneStep ? getMachineById(nextUndoneStep.stationId) : null;
      const doneCtaLabel = nextMachine
        ? `Next Station: ${nextMachine.shortName} →`
        : 'Finish Workout →';
      dockHtml = `
        <div class="deck-dock is-resting">
          <div class="deck-dock-label">
            <span>✓ ${step.type === 'warmup' ? 'Cardio warm-up complete' : 'Cardio block complete'} (+${formatClock(timerSnap.overtimeSec)})</span>
            <button type="button" class="deck-foot-link mono" data-action="timer-adjust" data-delta="60">+1m</button>
          </div>
          <button type="button" class="btn btn-success cta-giant" data-action="complete-timed-step">
            ${esc(doneCtaLabel)}
          </button>
        </div>
      `;
    } else if (isRunningThis) {
      dockHtml = `
        <div class="deck-dock is-resting">
          <div class="deck-rest-row">
            <div>
              <div class="deck-dock-label">${step.type === 'warmup' ? 'Cardio warm-up' : 'Cardio running'}</div>
              <div class="deck-rest-clock">${formatClock(displaySec)}</div>
            </div>
            <div class="deck-rest-btns">
              <button type="button" class="btn btn-secondary btn-sm mono" data-action="timer-adjust" data-delta="-60">-1m</button>
              <button type="button" class="btn btn-secondary btn-sm mono" data-action="timer-adjust" data-delta="60">+1m</button>
              <button type="button" class="btn btn-primary btn-sm" style="min-height:42px;padding:0 12px;" data-action="complete-timed-step">
                Next →
              </button>
            </div>
          </div>
          <div class="rest-progress-track" style="margin-top:2px;">
            <div class="rest-progress-fill" style="width:${Math.round(timerSnap.progress * 100)}%;background:var(--success);"></div>
          </div>
        </div>
      `;
    } else {
      dockHtml = `
        <div class="deck-dock">
          <div class="deck-dock-label">
            <span>${step.type === 'warmup' ? 'Cardio warm-up' : 'Ready for cardio'}</span>
            <button type="button" class="deck-foot-link" data-action="complete-timed-step">Skip ›</button>
          </div>
          <button type="button" class="btn btn-primary cta-giant" data-action="start-timed-step">
            Start ${formatClock(step.durationSec)} Timer
          </button>
        </div>
      `;
    }
  } else if (info) {
    const curSet = info.set;
    if (info.isWarmup) {
      const curLoadStr =
        machine.loadType === 'bodyweight'
          ? ''
          : formatLoad(machine, curSet.weightKg, unit).primary;
      const nextSetAfterWarmup = step.sets[info.arrayIndex + 1] || null;
      const nextLoadAfterWarmup =
        nextSetAfterWarmup && machine.loadType !== 'bodyweight'
          ? formatLoad(machine, nextSetAfterWarmup.weightKg, unit).primary
          : '';
      const setLabel =
        curSet.warmupTotal > 1
          ? `Warm-up Set ${curSet.warmupIndex}/${curSet.warmupTotal}`
          : 'Warm-up Set';
      const btnLabel = curLoadStr
        ? `Log ${curSet.targetReps} Reps @ ${curLoadStr}`
        : `Log ${curSet.targetReps} Prep Reps`;
      dockHtml = `
        <div class="deck-dock">
          <div class="deck-dock-label">
            <span>${esc(`${machine.shortName} · ${setLabel}`)}</span>
            <span>${nextLoadAfterWarmup ? `Next: ${esc(nextLoadAfterWarmup)}` : 'Easy speed'}</span>
          </div>
          <button type="button" class="btn btn-primary cta-giant" data-action="log-reps" data-reps="${curSet.targetReps}">
            ${esc(btnLabel)}
          </button>
        </div>
      `;
    } else {
      const repChoices = buildRepChoices(curSet.repMin, curSet.repMax);
      const effort = describeSetEffortTarget({
        athlete: state.athlete,
        session,
        machine,
        set: curSet,
        workNumber: info.workNumber,
        totalWorkSets: info.totalWorkSets,
      });
      dockHtml = `
        <div class="deck-dock">
          <div class="deck-dock-label">
            <span>Tap reps · Set ${info.workNumber}/${info.totalWorkSets}</span>
            <span style="${effort.highlight ? 'color:var(--accent);font-weight:800;' : ''}">${esc(
              effort.dockCue
            )}</span>
          </div>
          <div class="deck-rep-grid">
            ${repChoices
              .map((c) => {
                const isMid = c.reps === curSet.targetReps;
                const cls = isMid
                  ? 'deck-rep-key is-mid'
                  : c.zone === 'target'
                  ? 'deck-rep-key is-target'
                  : 'deck-rep-key';
                return `
                  <button type="button" class="${cls}" data-action="log-reps" data-reps="${c.reps}">
                    ${esc(c.label)}
                  </button>`;
              })
              .join('')}
          </div>
        </div>
      `;
    }
  }

  return `
    <section class="deck-stage">
      <div class="deck-card">
        <div class="deck-card-head">
          <div style="min-width:0;">
            <h2 class="deck-station-title">${esc(machine.name)}</h2>
            <div class="deck-station-sub">${esc(subHardwareLine)}</div>
          </div>
          ${nudgeBtnsHtml}
        </div>

        ${cueHtml}
        ${setsListHtml}
        ${partnerHtml}

        <div class="deck-card-foot">
          <button type="button" class="deck-foot-link ${walkM >= 4 ? 'is-walk' : ''}" data-action="open-form-modal" data-tab="${defaultGuideTab}">
            ${esc(walkLabel)}
          </button>
          <button type="button" class="deck-foot-link" data-action="open-options-modal">
            Busy / Swap ⋯
          </button>
        </div>
      </div>

      <div class="deck-bottom-stack">
        ${calibrationHtml}
        ${dockHtml}
      </div>
    </section>
  `;
}

function renderSummaryStage(state, session, wearableSnap) {
  const unit = state.settings.unit;
  const liftSteps = session.steps.filter(
    (st) => st.type === 'lift' && st.sets.some((s) => s.kind === 'work' && s.done)
  );
  const cardioSteps = session.steps.filter((st) => st.type === 'cardio' && st.done);
  const totalSets = liftSteps.reduce(
    (sum, st) => sum + st.sets.filter((s) => s.kind === 'work' && s.done).length,
    0
  );
  const totalCardioMin = cardioSteps.reduce(
    (sum, st) => sum + Math.max(1, Math.round((st.durationSec || 0) / 60)),
    0
  );

  return `
    <section class="deck-stage">
      <div class="deck-card">
        <div class="deck-status-row">
          <span class="deck-status-pill">● Workout Complete</span>
          <span class="mono" style="color:var(--text-secondary);">${esc(
            session.mesoName || `W${session.mesoWeek}`
          )}</span>
        </div>

        <div>
          <h2 class="deck-station-title">${esc(session.splitName)}</h2>
          <div class="deck-station-sub">${totalSets} working sets${
            totalCardioMin > 0 ? ` · ${totalCardioMin}m cardio` : ''
          } completed${
            wearableSnap.avgBpm
              ? ` · Avg ${wearableSnap.avgBpm} bpm · Peak ${wearableSnap.peakBpm} bpm`
              : ''
          }</div>
        </div>

        <div class="deck-sets-list">
          ${liftSteps
            .map((st) => {
              const m = getMachineById(st.stationId);
              const done = st.sets.filter((s) => s.kind === 'work' && s.done);
              const topW = Math.max(...done.map((s) => s.weightKg || 0));
              const repsList = done.map((s) => s.actualReps || s.targetReps).join(', ');
              const loadStr =
                m.loadType === 'bodyweight' ? 'BW' : formatLoad(m, topW, unit).primary;
              return `
                <div class="deck-set-row">
                  <span class="deck-set-left">
                    <span class="deck-set-title">${esc(compactStationName(m))}</span>
                  </span>
                  <span class="deck-set-right ${st.e1rmGain > 0 ? 'is-done' : ''}">
                    ${esc(`${loadStr} · [${repsList}]`)}${st.e1rmGain > 0 ? ' ↑' : ''}
                  </span>
                </div>
              `;
            })
            .join('')}
          ${cardioSteps
            .map((st) => {
              const m = getMachineById(st.stationId);
              const cMin = Math.max(1, Math.round((st.durationSec || 0) / 60));
              const pLabel = String(st.protocol || '').startsWith('vo2')
                ? 'VO₂ Intervals'
                : 'Zone 2';
              return `
                <div class="deck-set-row">
                  <span class="deck-set-left">
                    <span class="deck-set-title">${esc(compactStationName(m))}</span>
                  </span>
                  <span class="deck-set-right is-done">
                    ${esc(`${cMin}m · ${pLabel}`)}
                  </span>
                </div>
              `;
            })
            .join('')}
        </div>
      </div>

      <div class="deck-arrive-actions">
        <button type="button" class="deck-tweak-btn" data-action="open-extend-modal">
          + Extend
        </button>
        <button type="button" class="btn btn-primary cta-giant" style="flex:1;" data-action="finish-and-save-session">
          Save &amp; Finish
        </button>
      </div>
    </section>
  `;
}

// ============================================================================
// Modal Renderers
// ============================================================================

export function renderGoalModalBody(state) {
  const a = state.athlete;
  const curMeso = getMesocyclePhase(a.mesocycle?.week || 1, a);
  const curWeek = curMeso.week;
  const relPull = computeRelativePullInfo(a);
  const displayName = a.name && a.name !== 'You' ? a.name : '';
  const selectedGoals = getSelectableGoalsForUi(a);
  const goalSummary = describeAthleteGoals({ ...a, goals: selectedGoals, goal: selectedGoals[0] });
  const usesStrengthBlock = hasAthleteGoal(a, 'max_strength');
  const isBalancedFocus = !Array.isArray(a.focusAreas) || a.focusAreas.length === 0;

  return `
    <form id="goal-form" class="sheet-section" style="gap:14px;">
      <div class="sheet-section">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
          <span class="sheet-label">Athlete Profile</span>
          <button type="button" class="deck-foot-link is-walk" data-action="start-onboarding-wizard">Re-run Setup Wizard</button>
        </div>
        <div class="field-grid-3">
          <div class="field">
            <label for="in-athlete-name">First Name</label>
            <input id="in-athlete-name" name="athleteName" class="field-input" type="text" placeholder="e.g. Stefan" value="${esc(displayName)}" />
          </div>
          <div class="field">
            <label for="in-bw">Bodyweight (kg)</label>
            <input id="in-bw" name="bodyweightKg" class="field-input mono" type="number" step="0.5" min="35" max="180" value="${a.bodyweightKg || 70}" />
          </div>
          <div class="field">
            <label for="in-age">Age</label>
            <input id="in-age" name="age" class="field-input mono" type="number" min="14" max="95" value="${a.age || 34}" />
          </div>
        </div>
      </div>

      <div class="sheet-section">
        <div style="display:flex;align-items:baseline;justify-content:space-between;gap:8px;">
          <span class="sheet-label">Training Goals</span>
          <span class="mono" style="font-size:0.7rem;color:${goalSummary.isMulti ? 'var(--accent-green)' : 'var(--text-muted)'};font-weight:${goalSummary.isMulti ? '700' : '500'};">${esc(goalSummary.badge)}</span>
        </div>
        <div class="option-grid-2">
          ${SELECTABLE_GOALS.map((g) => {
            const isSel = selectedGoals.includes(g.id);
            return `
              <button type="button" class="option-card ${isSel ? 'is-selected' : ''}" data-action="set-athlete-goal" data-goal="${g.id}" aria-pressed="${isSel}">
                <div class="option-card-head">
                  <strong>${esc(g.short)}</strong>
                  <span class="option-check" aria-hidden="true">✓</span>
                </div>
                <span>${esc(g.tagline)}</span>
              </button>`;
          }).join('')}
        </div>
      </div>

      ${
        usesStrengthBlock
          ? `
        <div class="sheet-section">
          <span class="sheet-label">8-Week Strength &amp; Neural Block</span>
          <div class="option-grid-2">
            <button type="button" class="option-card ${curMeso.block === 1 ? 'is-selected' : ''}" data-action="set-meso-block" data-block="1">
              <strong>Block 1 · Base (W1–W4)</strong>
              <span>8–10 → 6–8 reps · Muscle &amp; tendon base</span>
            </button>
            <button type="button" class="option-card ${curMeso.block === 2 ? 'is-selected' : ''}" data-action="set-meso-block" data-block="2">
              <strong>Block 2 · Max Neural (W5–W8)</strong>
              <span>3–7 reps · Peak force, lean build</span>
            </button>
          </div>
          <div class="seg-row" style="margin-top:4px;">
            ${Object.values(MESOCYCLE_WEEKS)
              .map(
                (w) => `
                <button type="button" class="seg-btn ${curWeek === w.week ? 'is-active' : ''}" data-action="set-meso-week" data-week="${w.week}">
                  ${esc(w.name)}
                </button>`
              )
              .join('')}
          </div>
          <div class="spec-tile-sub" style="margin-top:3px;">${esc(
            describeWeekEffortSummary(a, curWeek)
          )}</div>
          <div style="margin-top:4px;display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;">
            <button type="button" class="seg-btn ${a.inSeasonNeuralOnly ? 'is-active' : ''}" data-action="toggle-in-season">
              Peak Maintenance (W5–W8 Only): ${a.inSeasonNeuralOnly ? 'On' : 'Off'}
            </button>
            <span class="chip is-prime" title="Estimated 1RM vertical pull relative to bodyweight">Pull ${relPull.ratio}× BW (${relPull.pullE1rmKg} kg)</span>
          </div>
        </div>
      `
          : `
        <div class="sheet-section">
          <span class="sheet-label">5-Week Progressive &amp; Deload Cycle</span>
          <div class="seg-row">
            ${Object.values(STANDARD_MESO_WEEKS)
              .map(
                (w) => `
                <button type="button" class="seg-btn ${curWeek === w.week ? 'is-active' : ''}" data-action="set-meso-week" data-week="${w.week}">
                  ${esc(w.name)}
                </button>`
              )
              .join('')}
          </div>
          <div class="spec-tile-sub" style="margin-top:3px;">${esc(
            describeWeekEffortSummary(a, curWeek)
          )}</div>
        </div>
      `
      }

      <div class="sheet-section">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;">
          <span class="sheet-label">Priority Body Areas</span>
          <button type="button" class="seg-btn ${isClimberAthlete(a) ? 'is-active' : ''}" style="padding:4px 9px;font-size:0.72rem;" data-action="toggle-climber-mode" aria-pressed="${isClimberAthlete(a)}">
            🧗 Climber / Grip-Safe: ${isClimberAthlete(a) ? 'On' : 'Off'}
          </button>
        </div>
        <div class="pill-row">
          <button type="button" class="seg-btn ${isBalancedFocus ? 'is-active' : ''}" data-action="toggle-focus-area" data-area="balanced">Full Body</button>
          ${FOCUS_AREAS.map((f) => {
            const on = (a.focusAreas || []).includes(f.id);
            return `<button type="button" class="seg-btn ${on ? 'is-active' : ''}" data-action="toggle-focus-area" data-area="${f.id}">${esc(f.label)}</button>`;
          }).join('')}
        </div>
      </div>

      <div class="sheet-section">
        <span class="sheet-label">Cardiovascular Goal</span>
        <div class="seg-row">
          ${Object.values(CARDIO_PROFILES)
            .map(
              (c) => `
              <button type="button" class="seg-btn ${a.cardioGoal === c.id ? 'is-active' : ''}" data-action="set-cardio-goal" data-cardio="${c.id}">
                ${esc(c.name)}
              </button>`
            )
            .join('')}
        </div>
      </div>

      <div class="sheet-section">
        <span class="sheet-label">Weekly Cadence &amp; Recovery Baseline</span>
        <div class="field-grid-2">
          <div class="field">
            <label for="in-days">Gym days/wk</label>
            <input id="in-days" name="daysPerWeek" class="field-input mono" type="number" min="2" max="6" value="${a.daysPerWeek || 3}" />
          </div>
          <div class="field">
            <label for="in-rhr">Today RHR</label>
            <input id="in-rhr" name="todayRhr" class="field-input mono" type="number" min="35" max="110" value="${a.todayRhr || 58}" />
          </div>
          <div class="field">
            <label for="in-hrv">Today HRV (ms)</label>
            <input id="in-hrv" name="todayHrv" class="field-input mono" type="number" min="15" max="180" placeholder="Optional" value="${a.todayHrv || ''}" />
          </div>
          <div class="field">
            <label for="in-base-hrv">Base HRV (ms)</label>
            <input id="in-base-hrv" name="baselineHrv" class="field-input mono" type="number" min="15" max="180" value="${a.baselineHrv || 58}" />
          </div>
        </div>
      </div>

      <button type="submit" class="btn btn-primary" style="width:100%;">Save &amp; Update Workout</button>
    </form>
  `;
}

export function renderFloorModalBody(state, session, editPins = false, selectedEditId = null) {
  const step = getActiveStep(session);
  const routeIds = session ? session.steps.map((s) => s.stationId) : [];
  const completedIds = session ? session.steps.filter((s) => s.done).map((s) => s.stationId) : [];
  const overrides = state.floorOverrides || {};
  const diffText = buildFloorDiffSummary(overrides);
  const hasChanges = Boolean(diffText);

  const selId = selectedEditId || step?.stationId || GYM_MACHINES[0].id;
  const baseSel = getMachineById(selId) || GYM_MACHINES[0];
  const effSel = getEffectiveMachineSpec(baseSel, overrides);
  const effPos = getEffectivePos(baseSel, overrides);
  const dims = getEffectiveFloorDims(overrides);

  const editInspectorHtml = editPins
    ? `
      <div class="list-card" style="flex-direction:column;align-items:stretch;gap:10px;">
        <span class="sheet-label">Edit Machine Type &amp; Spot</span>
        <div class="field">
          <label for="floor-station-select">Station on Floor</label>
          <select id="floor-station-select" class="field-input">
            ${GYM_MACHINES.map((gm) => {
              const p = getEffectivePos(gm, overrides);
              const sp = getEffectiveMachineSpec(gm, overrides);
              return `<option value="${gm.id}" ${gm.id === baseSel.id ? 'selected' : ''}>${esc(gm.name)} · ${esc(sp.matrixCode || '')} (${p.x}, ${p.y}m)</option>`;
            }).join('')}
          </select>
        </div>

        <div class="field">
          <label for="floor-matrix-select">Official Matrix Fitness Model (world.matrixfitness.com)</label>
          <select id="floor-matrix-select" class="field-input">
            ${MATRIX_CATALOG.map(
              (mc) =>
                `<option value="${mc.code}" ${effSel.matrixCode === mc.code ? 'selected' : ''}>${esc(mc.code)} — ${esc(mc.name)} (${mc.widthM}×${mc.depthM}m${
                  mc.tareKg ? `, ${mc.tareKg}kg tare` : ''
                })</option>`
            ).join('')}
          </select>
        </div>

        <div class="field-grid-2">
          <div class="field">
            <label for="floor-pos-x">East–West X (m)</label>
            <input id="floor-pos-x" class="field-input mono" type="number" step="0.1" min="0.5" max="${dims.width}" value="${effPos.x}" />
          </div>
          <div class="field">
            <label for="floor-pos-y">North–South Y (m)</label>
            <input id="floor-pos-y" class="field-input mono" type="number" step="0.1" min="0.5" max="${dims.height}" value="${effPos.y}" />
          </div>
        </div>

        <div class="field">
          <label for="floor-note-input">Layout Note (optional)</label>
          <input id="floor-note-input" class="field-input" type="text" placeholder="e.g. rotated 90° facing mirror, next to pillar..." value="${esc(effSel.note || '')}" />
        </div>
      </div>

      <div class="list-card" style="flex-direction:column;align-items:stretch;gap:8px;">
        <span class="sheet-label">Room Dimensions (meters)</span>
        <div class="field-grid-2">
          <div class="field">
            <label for="floor-sec1-w">Sec 1 Width (m)</label>
            <input id="floor-sec1-w" class="field-input mono" type="number" step="0.2" min="7" max="20" value="${dims.sec1Width}" />
          </div>
          <div class="field">
            <label for="floor-sec1-d">Sec 1 Depth (m)</label>
            <input id="floor-sec1-d" class="field-input mono" type="number" step="0.2" min="10" max="30" value="${dims.sec1Depth}" />
          </div>
          <div class="field">
            <label for="floor-room-w">Total Gym W (m)</label>
            <input id="floor-room-w" class="field-input mono" type="number" step="0.5" min="16" max="50" value="${dims.width}" />
          </div>
          <div class="field">
            <label for="floor-room-h">Total Gym D (m)</label>
            <input id="floor-room-h" class="field-input mono" type="number" step="0.5" min="12" max="36" value="${dims.height}" />
          </div>
        </div>
      </div>
    `
    : '';

  return `
    <div class="sheet-section">
      <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;">
        <span class="spec-tile-sub">${
          editPins ? 'Tap or drag any pin · Pick Matrix model below' : 'All 3 gym wings & Matrix models photo-verified'
        }</span>
        <div style="display:flex;gap:6px;flex-wrap:wrap;">
          <button type="button" class="btn ${editPins ? 'btn-primary' : 'btn-secondary'} btn-sm" data-action="toggle-floor-edit">
            ${editPins ? 'Done' : 'Edit Layout'}
          </button>
          <a href="./studio.html" target="_blank" rel="noopener" class="btn btn-secondary btn-sm" style="text-decoration:none;">Studio ↗</a>
          ${
            hasChanges
              ? `<button type="button" class="btn btn-secondary btn-sm" data-action="copy-floor-diff">Copy Diff</button>
                 <button type="button" class="btn btn-secondary btn-sm" data-action="reset-floor-pins">Reset</button>`
              : ''
          }
        </div>
      </div>

      <div id="floor-modal-svg-wrap" class="floor-card">
        ${renderFloorPlanSvg({
          activeId: step?.stationId || null,
          partnerId: step?.partner?.stationId || null,
          routeIds,
          completedIds,
          busyIds: session?.busyIds || [],
          floorOverrides: overrides,
          selectedEditId: editPins ? baseSel.id : null,
          interactive: editPins,
        })}
      </div>

      ${
        !editPins && effSel
          ? `
        <div class="list-card" style="padding:8px 11px;gap:8px;">
          <div>
            <strong style="font-size:0.86rem;">${esc(effSel.name)}</strong>
            <div class="spec-tile-sub">${effSel.gymLabel ? `${esc(effSel.gymLabel)} · ` : ''}(${effPos.x}m, ${effPos.y}m)</div>
          </div>
          <span class="chip mono">${esc(effSel.matrixCode || '')}</span>
        </div>`
          : ''
      }

      ${editInspectorHtml}

      ${
        hasChanges && editPins
          ? `<button type="button" class="btn btn-primary" data-action="copy-floor-diff">Copy Proposed Changes for Chat</button>`
          : ''
      }

      <div class="pill-row">
        <span class="chip">🟠 Current</span>
        ${state.partner?.enabled ? `<span class="chip">🔵 Partner</span>` : ''}
        <span class="chip">🟢 Done</span>
        <span class="chip">🩵 Windows / Mirror</span>
      </div>
    </div>
  `;
}

export function renderPainModalBody(state) {
  const activeFlags = Object.keys(state.athlete.jointFlags || {}).filter(
    (k) => state.athlete.jointFlags[k] && Date.now() - state.athlete.jointFlags[k] < 7 * 86400000
  );

  return `
    <div class="sheet-section">
      <span class="spec-tile-sub">Tap any area that hurts or feels strained — the Coach swaps out high-stress exercises for 7 days.</span>
      <div class="option-grid-2">
        ${PAIN_LOCATIONS.map(
          (loc) => `
          <button type="button" class="option-card ${activeFlags.includes(loc.id) ? 'is-selected' : ''}" data-action="report-pain" data-joint="${loc.id}">
            <strong>${esc(loc.label)}</strong>
            <span>${activeFlags.includes(loc.id) ? 'Protected (7 days)' : 'Swap stressful exercises'}</span>
          </button>`
        ).join('')}
      </div>
      ${
        activeFlags.length
          ? `<button type="button" class="btn btn-secondary btn-sm" data-action="clear-pain-flags">Clear Protected Areas</button>`
          : ''
      }
    </div>
  `;
}

export function renderPlanModalBody(state, session) {
  const unit = state.settings.unit;

  return `
    <div class="sheet-section">
      <div style="display:flex;align-items:center;justify-content:space-between;">
        <span class="sheet-label">Today's Exercises</span>
        <div style="display:flex;gap:6px;">
          <button type="button" class="btn btn-secondary btn-sm" data-action="compress-time">Short on Time</button>
          <button type="button" class="btn btn-secondary btn-sm" data-action="regenerate-session">Reset Today</button>
        </div>
      </div>

      ${(session?.steps || [])
        .map((st, idx) => {
          const m = getMachineById(st.stationId);
          const isCur = idx === session.currentStepIndex && session.phase !== 'summary';
          let spec = '';
          if (st.type === 'warmup' || st.type === 'cardio') {
            spec = `${Math.round(st.durationSec / 60)} min`;
          } else {
            const work = st.sets.filter((s) => s.kind === 'work');
            const fw = work[0] || {};
            spec = `${work.length} × ${formatRepRange(fw.repMin, fw.repMax, fw.targetReps)} @ ${formatLoad(m, fw.weightKg || 0, unit).primary}`;
          }
          return `
            <button type="button" class="list-card ${isCur ? 'is-current' : ''}" style="width:100%;text-align:left;" data-action="jump-step" data-index="${idx}">
              <div>
                <strong style="font-size:0.86rem;">${idx + 1}. ${esc(m?.name || '')}</strong>
                <div class="spec-tile-sub">${esc(spec)}</div>
              </div>
              <span class="chip ${st.done ? 'is-prime' : ''}">${st.done ? 'Done' : isCur ? 'Now' : 'Go'}</span>
            </button>
          `;
        })
        .join('')}
    </div>

    ${(() => {
      const visibleHistory = (state.history || []).filter(
        (h) => h && !(state.athlete?.onboarded && h.id === 'hist_seed_1')
      );
      if (!visibleHistory.length) return '';
      return `
      <div class="sheet-section">
        <span class="sheet-label">Recent Workouts</span>
        ${visibleHistory
          .slice(0, 6)
          .map((h) => {
            const isUploaded = Boolean(state.wearable?.uploadedSessionIds?.[h.id]);
            const canPush = Boolean(
              state.wearable?.googleHealthAuth?.accessToken || state.wearable?.googleHealthAuth?.refreshToken
            );
            const dateLabel = h.date
              ? new Date(h.date).toLocaleDateString(undefined, { month: 'short', day: 'numeric' })
              : '';
            return `
            <div class="list-card">
              <div style="min-width:0;">
                <strong style="font-size:0.84rem;">${esc(h.splitName)}</strong>
                <div class="spec-tile-sub">${dateLabel ? `${esc(dateLabel)} (${formatRelativeDays(h.date)})` : formatRelativeDays(h.date)} · ${esc(h.mesoName || `W${h.mesoWeek}`)} · ${h.totalSets} sets · ${h.durationMin}m${
              h.avgBpm ? ` · ♥ ${h.avgBpm}` : ''
            }</div>
              </div>
              <div style="display:flex;align-items:center;gap:6px;flex-shrink:0;">
                ${
                  isUploaded
                    ? `<span class="chip is-prime" title="Logged to Google Health">✓ Health</span>`
                    : canPush
                    ? `<button type="button" class="btn btn-secondary btn-sm" data-action="gh-push-session" data-session-id="${esc(h.id)}">Push</button>`
                    : ''
                }
                <button type="button" class="btn btn-secondary btn-sm" style="padding:4px 8px;" data-action="delete-history-session" data-session-id="${esc(h.id)}" title="Delete workout entry">×</button>
              </div>
            </div>`;
          })
          .join('')}
      </div>
    `;
    })()}

    <div class="sheet-section">
      <span class="sheet-label">Preferences</span>
      <div class="pill-row">
        <button type="button" class="seg-btn ${state.settings.hrAutoExtendRest ? 'is-active' : ''}" data-action="toggle-setting" data-key="hrAutoExtendRest">
          Smart HR Rest: ${state.settings.hrAutoExtendRest ? 'On' : 'Off'}
        </button>
        <button type="button" class="seg-btn ${state.settings.sound ? 'is-active' : ''}" data-action="toggle-setting" data-key="sound">
          Sound: ${state.settings.sound ? 'On' : 'Off'}
        </button>
        <button type="button" class="seg-btn" data-action="toggle-theme">
          Theme: ${state.settings.theme === 'light' ? 'Light' : 'Dark'}
        </button>
        <button type="button" class="seg-btn" data-action="toggle-unit">
          Unit: ${esc(state.settings.unit.toUpperCase())}
        </button>
      </div>
      <button type="button" class="btn btn-danger btn-sm" style="margin-top:4px;" data-action="reset-all">Reset All Data</button>
    </div>
  `;
}

export function renderWearableModalBody(state, snap) {
  const isLive = snap.status === 'connected' || snap.status === 'simulating';
  const isConnecting = snap.status === 'connecting';
  const deviceType = state.wearable?.deviceType || 'fitbit_air';
  const preset = WEARABLE_PRESETS[deviceType] || WEARABLE_PRESETS.fitbit_air;
  const gh = state.wearable?.googleHealthSummary;
  const ghAuth = state.wearable?.googleHealthAuth;
  const hasRefresh = Boolean(ghAuth?.refreshToken);
  const hasValidToken = Boolean(ghAuth?.accessToken && Number(ghAuth.expiresAt) > Date.now());
  const isGhConnected = hasRefresh || hasValidToken;
  const hasGhCreds = Boolean(state.wearable?.googleHealthClientId);
  const autoWrite = state.wearable?.googleHealthAutoWrite !== false;
  const redirectUri =
    typeof window !== 'undefined' && window.location?.origin && window.location.origin !== 'null'
      ? window.location.origin + window.location.pathname
      : 'https://sroettger.github.io/Weights/';

  const stats = [
    `${snap.bpm ?? '--'} bpm`,
    `${snap.zone.label}`,
    `Avg ${snap.avgBpm ?? '--'}`,
    `Peak ${snap.peakBpm ?? '--'}`,
  ];
  if (snap.hrvMs) stats.push(`HRV ${snap.hrvMs} ms`);
  if (snap.batteryPct !== null && snap.batteryPct !== undefined) stats.push(`${snap.batteryPct}%`);

  const statusSub = isConnecting
    ? snap.connectingStage || 'Connecting Bluetooth Heart Rate…'
    : isLive
    ? snap.bpm
      ? stats.join(' · ')
      : 'Connected · Acquiring wrist pulse…'
    : 'Live Bluetooth Heart Rate';

  const sleepPartsPrefix = gh?.sleep?.segmentCount > 1 ? `${gh.sleep.segmentCount} parts · ` : '';
  const sleepSub = gh?.sleep
    ? `${sleepPartsPrefix}${gh.sleep.efficiencyPct ? `${gh.sleep.efficiencyPct}% eff · ` : ''}${
        gh.sleep.deepMin ? `Deep ${gh.sleep.deepMin}m · REM ${gh.sleep.remMin}m` : `7d avg ${gh.sleep.avgHours7d}h`
      }`
    : 'Syncs sleep duration & Deep/REM stages';

  const ghGridHtml = gh
    ? `
      <div class="option-grid-2">
        <div class="list-card" style="flex-direction:column;align-items:flex-start;gap:2px;">
          <span class="spec-tile-sub">Last Sleep</span>
          <strong class="mono" style="font-size:0.96rem;">${gh.sleep ? `${gh.sleep.lastNightHours} h` : '--'}</strong>
          <span class="spec-tile-sub">${esc(sleepSub)}</span>
        </div>
        <div class="list-card" style="flex-direction:column;align-items:flex-start;gap:2px;">
          <span class="spec-tile-sub">${gh.rhrSource === 'sleep_hr' ? 'RHR (Sleep HR) · HRV' : 'RHR · HRV'}</span>
          <strong class="mono" style="font-size:0.96rem;">${gh.restingHr ?? '--'} bpm · ${gh.hrvMs ?? '--'} ms</strong>
          <span class="spec-tile-sub">28d base: ${gh.baselineRhr28d ?? state.athlete.baselineRhr} bpm · ${gh.baselineHrv28d ?? state.athlete.baselineHrv} ms</span>
        </div>
        <div class="list-card" style="flex-direction:column;align-items:flex-start;gap:2px;">
          <span class="spec-tile-sub">Active Zone Min</span>
          <strong class="mono" style="font-size:0.96rem;">${gh.todayAzm ?? '--'} today · ${gh.weeklyAzm ?? '--'}/wk</strong>
          <span class="spec-tile-sub">${gh.recentSteps ? `${gh.recentSteps.toLocaleString()} steps today` : '150+/wk cardio target'}</span>
        </div>
        <div class="list-card" style="flex-direction:column;align-items:flex-start;gap:2px;">
          <span class="spec-tile-sub">VO₂ Max &amp; 72h Activity</span>
          <strong class="mono" style="font-size:0.96rem;">${gh.vo2Max ? `VO₂ ${gh.vo2Max}` : 'VO₂ --'}</strong>
          <span class="spec-tile-sub">${
            gh.hoursSinceClimbing !== null && gh.hoursSinceClimbing !== undefined
              ? `Grip sport ${Math.round(gh.hoursSinceClimbing)}h ago (${gh.climbingMin72h}m)`
              : gh.cardioMin72h
              ? `${gh.cardioMin72h}m cardio in last 72h`
              : 'No external workouts <72h'
          }</span>
        </div>
      </div>
      ${
        gh.sleep && !gh.restingHr
          ? `
        <div class="spec-tile-sub" style="padding:8px 10px;border-radius:10px;background:rgba(255,255,255,0.04);line-height:1.4;">
          <strong>Sleep synced, RHR missing?</strong> In <strong>Google Health → Connections → Partner apps → Manage Health Connect → Manage data and access → Health</strong>, enable <strong>Heart rate</strong> &amp; <strong>Resting heart rate</strong> (+ background access), then tap <strong>Sync</strong>.
        </div>`
          : ''
      }
      ${
        Array.isArray(gh.recentWorkouts) && gh.recentWorkouts.length
          ? `
        <div style="display:flex;flex-direction:column;gap:6px;">
          <span class="spec-tile-sub" style="font-weight:700;">Last 72h Google Health Workouts</span>
          ${gh.recentWorkouts
            .slice(0, 4)
            .map(
              (w) => `
            <div class="list-card" style="padding:8px 10px;">
              <div>
                <strong style="font-size:0.82rem;">${esc(w.label)}</strong>
                <div class="spec-tile-sub">${formatRelativeDays(w.startMs)} · ${w.durationMin}m${w.kcal ? ` · ${w.kcal} kcal` : ''}${w.avgHr ? ` · ♥ ${w.avgHr}` : ''}</div>
              </div>
              <span class="chip ${w.isClimbing ? 'is-warn' : w.fromWeights ? 'is-prime' : ''}">${
                w.fromWeights ? '✓ Weights' : w.isClimbing ? 'Grip Load' : 'Synced'
              }</span>
            </div>`
            )
            .join('')}
        </div>`
          : ''
      }
    `
    : '';

  return `
    <div class="sheet-section" style="gap:12px;">
      <div class="option-grid-2">
        <button type="button" class="seg-btn ${deviceType === 'fitbit_air' ? 'is-active' : ''}" data-action="set-wearable-device" data-device="fitbit_air">Fitbit Air</button>
        <button type="button" class="seg-btn ${deviceType === 'garmin_venu_4s' ? 'is-active' : ''}" data-action="set-wearable-device" data-device="garmin_venu_4s">Garmin Venu 4s</button>
      </div>

      <div class="list-card">
        <div>
          <strong style="font-size:0.9rem;">
            ${
              snap.status === 'connected'
                ? esc(snap.deviceName)
                : snap.status === 'simulating'
                ? esc(snap.deviceName || `${preset.label} (Demo)`)
                : isConnecting
                ? `Pairing ${esc(snap.deviceName || preset.shortLabel)}…`
                : `${esc(preset.label)} · Not Connected`
            }
          </strong>
          <div class="spec-tile-sub">${esc(statusSub)}</div>
        </div>
        ${
          isLive
            ? `<button type="button" class="btn btn-danger btn-sm" data-action="wearable-disconnect">Stop</button>`
            : isConnecting
            ? `<button type="button" class="btn btn-secondary btn-sm" data-action="wearable-disconnect">Cancel</button>`
            : ''
        }
      </div>

      ${snap.errorMessage ? `<div class="cue-line is-adapted">${esc(snap.errorMessage)}</div>` : ''}

      ${
        snap.canReconnect
          ? `
        <div class="option-grid-2">
          <button type="button" class="btn btn-primary" data-action="wearable-reconnect-ble">Retry ${esc(snap.deviceName || preset.shortLabel)}</button>
          <button type="button" class="btn btn-secondary" data-action="wearable-connect-ble">Scan Again</button>
        </div>
        <button type="button" class="btn btn-secondary btn-sm" data-action="wearable-simulate">Simulate HR (Demo)</button>
      `
          : `
        <div class="option-grid-2">
          <button type="button" class="btn btn-primary" data-action="wearable-connect-ble" ${isConnecting ? 'disabled' : ''}>${esc(preset.connectLabel)}</button>
          <button type="button" class="btn btn-secondary" data-action="${snap.status === 'simulating' ? 'wearable-disconnect' : 'wearable-simulate'}">${snap.status === 'simulating' ? 'Stop Demo' : 'Simulate HR'}</button>
        </div>
      `
      }

      <div class="list-card" style="flex-direction:column;align-items:flex-start;">
        <span class="sheet-label">${esc(preset.stepsTitle)}</span>
        <ol class="setup-steps">
          ${preset.steps.map((s) => `<li>${s}</li>`).join('')}
        </ol>
      </div>

      <form id="wearable-hr-form" class="sheet-section">
        <div class="field-grid-3">
          <div class="field">
            <label for="w-rhr">Resting HR</label>
            <input id="w-rhr" name="restingHr" class="field-input mono" type="number" min="35" max="110" value="${state.athlete.baselineRhr || 58}" />
          </div>
          <div class="field">
            <label for="w-mhr">Max HR</label>
            <input id="w-mhr" name="maxHr" class="field-input mono" type="number" min="120" max="220" value="${state.athlete.maxHr || 188}" />
          </div>
          <div class="field">
            <label for="w-hrv">Base HRV (ms)</label>
            <input id="w-hrv" name="baselineHrv" class="field-input mono" type="number" min="15" max="180" value="${state.athlete.baselineHrv || 58}" />
          </div>
        </div>
        <button type="submit" class="btn btn-secondary btn-sm">Save HR &amp; HRV Settings</button>
      </form>

      <div class="sheet-section" style="gap:10px;">
        ${(() => {
          const ghErr = state.wearable?.googleHealthLastError || null;
          const isUnlinked = ghErr?.reason === 'ACCOUNT_NOT_LINKED';
          const isTrulyLinked = isGhConnected && !isUnlinked;
          const signupHref = ghErr?.signupUrl || 'https://fitbit.google.com/auth/signup';
          return `
            <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;">
              <div>
                <span class="sheet-label">Google Health API v4 · Two-Way Sync</span>
                <div class="spec-tile-sub">
                  ${
                    isUnlinked
                      ? 'Authorized Google account does not have a Google Health cloud profile yet'
                      : isTrulyLinked
                      ? `${hasRefresh ? 'PKCE Auto-Refresh Active' : 'Connected (1h token)'}${
                          gh?.syncedAt ? ` · Synced ${formatRelativeDays(gh.syncedAt)}` : ''
                        }`
                      : 'Sync Sleep, 28d RHR/HRV, Activity/AZM/VO₂ & write workouts back'
                  }
                </div>
              </div>
              <span class="chip ${isUnlinked ? 'is-warn' : isTrulyLinked ? 'is-prime' : ''}">${
                isUnlinked ? 'Profile Needed' : hasRefresh ? 'Auto-Sync' : isTrulyLinked ? 'Connected' : 'Not Linked'
              }</span>
            </div>

            ${
              ghErr
                ? `
              <div class="list-card" style="flex-direction:column;align-items:flex-start;gap:8px;border-color:rgba(245,158,11,0.45);background:rgba(245,158,11,0.08);">
                <strong style="font-size:0.84rem;color:var(--accent-amber);">${
                  isUnlinked
                    ? 'Why sync stopped: Google Health cloud profile not set up yet'
                    : esc(ghErr.message || 'Google Health sync error')
                }</strong>
                ${
                  isUnlinked
                    ? `
                  <div class="spec-tile-sub" style="line-height:1.45;">
                    Google's cloud API (<code>health.googleapis.com/v4</code>) requires a free <strong>Google Health (Fitbit)</strong> cloud profile on this Google account (Android's local <em>Health Connect</em> settings alone don't sync to the web):<br/>
                    <strong>1.</strong> Open the <strong>Google Health / Fitbit</strong> app (or tap Activate below) and choose <strong>Sign in with Google</strong> using the same email.<br/>
                    <strong>2.</strong> Using <strong>Garmin / Samsung / Apple Health</strong>? Inside the Google Health app, tap <strong>Connections → Health Connect (or Apple Health)</strong> so watch data bridges to Google's cloud.
                  </div>
                  <div class="pill-row">
                    <a class="btn btn-primary btn-sm" href="${esc(signupHref)}" target="_blank" rel="noopener noreferrer">1. Activate Google Health Profile ↗</a>
                    <button type="button" class="btn btn-secondary btn-sm" data-action="gh-sync-now">2. Retry Sync</button>
                    <button type="button" class="btn btn-secondary btn-sm" data-action="gh-switch-account">Switch Google Account</button>
                  </div>
                `
                    : `
                  <div class="pill-row">
                    <button type="button" class="btn btn-primary btn-sm" data-action="gh-sync-now">Retry Sync</button>
                    <button type="button" class="btn btn-secondary btn-sm" data-action="gh-reconsent">Permissions</button>
                    <button type="button" class="btn btn-secondary btn-sm" data-action="gh-switch-account">Switch Account</button>
                  </div>
                `
                }
              </div>
            `
                : ''
            }

            ${
              isGhConnected
                ? `
              <div class="pill-row">
                <button type="button" class="btn btn-primary btn-sm" data-action="gh-sync-now">Sync Now</button>
                <button type="button" class="seg-btn ${autoWrite ? 'is-active' : ''}" data-action="gh-toggle-autowrite">
                  Auto-Push Workouts: ${autoWrite ? 'On' : 'Off'}
                </button>
                <button type="button" class="btn btn-secondary btn-sm" data-action="gh-switch-account">Switch Account</button>
                <button type="button" class="btn btn-secondary btn-sm" data-action="gh-reconsent" title="Re-check Google Health permission boxes">Permissions</button>
                <button type="button" class="btn btn-secondary btn-sm" data-action="gh-disconnect">Disconnect</button>
              </div>
            `
                : `
              <div style="display:flex;flex-direction:column;gap:6px;">
                <div class="pill-row">
                  <button type="button" class="btn btn-primary" style="flex:1;" data-action="gh-quick-connect">
                    ${gh?.syncedAt ? 'Reconnect Google Health →' : 'Connect Google Health →'}
                  </button>
                  <button type="button" class="btn btn-secondary btn-sm" data-action="gh-switch-account">Pick Account</button>
                </div>
                <div class="spec-tile-sub">
                  Optional: pulls Sleep, RHR &amp; HRV from your Google Health / Fitbit cloud profile. (Workout backup &amp; shared friend sessions already work via Google Sign-In!)
                </div>
              </div>
            `
            }
          `;
        })()}

        ${ghGridHtml}

        <details class="list-card" style="flex-direction:column;align-items:stretch;gap:8px;">
          <summary style="cursor:pointer;font-size:0.82rem;font-weight:700;">
            Advanced OAuth Client Override (Optional)
          </summary>
          <div class="spec-tile-sub">
            Built-in Google OAuth Client ID is pre-configured out of the box. Optional: enter a Client Secret below only if you want offline PKCE refresh tokens on this device.
          </div>

          <form id="google-health-form" style="display:flex;flex-direction:column;gap:8px;margin-top:4px;">
            <div class="field">
              <label for="gh-client-id">OAuth Client ID (or paste downloaded Google JSON)</label>
              <input id="gh-client-id" name="clientId" class="field-input mono" type="text" placeholder="...apps.googleusercontent.com" value="${esc(state.wearable.googleHealthClientId || '')}" />
            </div>
            <div class="field">
              <label for="gh-client-secret">Client Secret (optional — enables offline refresh)</label>
              <input id="gh-client-secret" name="clientSecret" class="field-input mono" type="password" autocomplete="off" placeholder="GOCSPX-... (optional)" value="${esc(state.wearable.googleHealthClientSecret || '')}" />
            </div>
            <button type="submit" class="btn btn-secondary btn-sm">
              Save &amp; Re-Authenticate
            </button>
          </form>
        </details>
      </div>
    </div>
  `;
}

/**
 * Unified Machine Guide + Form Issue + Joint Pain Modal
 * Eliminates competing "How to Use", "Form / Issue", and "Pain" buttons!
 */
export function renderFormModalBody(state, session, formUi = {}) {
  const step = getActiveStep(session);
  const machineId = formUi.machineId || step?.stationId || 'm_ab_crunch';
  const baseMachine = getMachineById(machineId) || GYM_MACHINES[0];
  const machine = getEffectiveMachineSpec(baseMachine, state.floorOverrides);
  const guide = getMachineGuide(machine.id);
  const tab = formUi.tab || 'guide'; // 'guide' | 'map' | 'fix' | 'pain'
  const unit = state.settings.unit;
  const stepLbl = getStepLabel(machine, unit);
  const pinnedCue = state.athlete.formNotes?.[machine.id]?.pinnedCue || '';
  const canSwapInBriefing =
    session?.phase === 'briefing' &&
    Number.isFinite(formUi.stepIndex) &&
    session.steps[formUi.stepIndex]?.stationId === machine.id;

  const diagnosis = formUi.query ? diagnoseMachineIssue(machine, formUi.query) : null;
  const swapMachine = diagnosis?.swapId ? getMachineById(diagnosis.swapId) : null;

  const tabsHtml = `
    <div class="seg-row">
      <button type="button" class="seg-btn ${tab === 'guide' ? 'is-active' : ''}" data-action="set-form-tab" data-tab="guide">Setup</button>
      <button type="button" class="seg-btn ${tab === 'map' ? 'is-active' : ''}" data-action="set-form-tab" data-tab="map">Gym Map</button>
      <button type="button" class="seg-btn ${tab === 'fix' ? 'is-active' : ''}" data-action="set-form-tab" data-tab="fix">Form Fix</button>
      <button type="button" class="seg-btn ${tab === 'pain' ? 'is-active' : ''}" data-action="set-form-tab" data-tab="pain">Joint Pain</button>
    </div>
  `;

  if (tab === 'pain') {
    return `
      <div class="sheet-section" style="gap:12px;">
        ${tabsHtml}
        ${renderPainModalBody(state)}
      </div>
    `;
  }

  const germanName = getGermanMachineName(machine);
  const stationSelectHtml = `
    <select id="form-station-select" class="field-input" style="height:38px;font-size:0.83rem;">
      ${GYM_MACHINES.map(
        (m) => `<option value="${m.id}" ${m.id === machine.id ? 'selected' : ''}>${esc(m.name)}</option>`
      ).join('')}
    </select>
  `;

  if (tab === 'map') {
    const routeIds = session ? session.steps.map((s) => s.stationId) : [];
    const completedIds = session ? session.steps.filter((s) => s.done).map((s) => s.stationId) : [];
    const zone = getZoneInfo(machine.zone);
    const pos = getEffectivePos(baseMachine, state.floorOverrides);

    return `
      <div class="sheet-section" style="gap:12px;">
        ${tabsHtml}
        ${stationSelectHtml}

        <div class="floor-card">
          ${renderFloorPlanSvg({
            activeId: machine.id,
            partnerId: step?.partner?.stationId || null,
            routeIds,
            completedIds,
            busyIds: session?.busyIds || [],
            floorOverrides: state.floorOverrides || {},
            interactive: false,
          })}
        </div>

        <div class="list-card" style="flex-direction:column;align-items:flex-start;gap:4px;">
          <strong style="font-size:0.88rem;">${esc(machine.name)} · ${esc(zone?.name || zone?.label || 'Gym Floor')}</strong>
          <div class="spec-tile-sub">${germanName ? `${esc(germanName)} · ` : ''}${esc(machine.matrixCode || '')} · (${pos.x}m, ${pos.y}m)</div>
          <div class="spec-tile-sub">${esc(machine.setup || '')}</div>
        </div>

        <div class="option-grid-2">
          <button type="button" class="btn btn-secondary" data-action="open-floor-modal">Full Floor Editor</button>
          <button type="button" class="btn btn-primary" data-action="set-form-tab" data-tab="guide">Setup Steps →</button>
        </div>
      </div>
    `;
  }

  if (tab === 'guide') {
    const pivotHeading = ['m_calf', 'm_abs_mat', 'c_treadmill', 'c_climbmill'].includes(machine.id)
      ? 'Key Setup:'
      : 'Seat &amp; Pivot:';
    return `
      <div class="sheet-section" style="gap:12px;">
        ${tabsHtml}
        ${stationSelectHtml}

        <div class="form-diagram-box">
          ${renderFormDiagramSvg(machine)}
        </div>

        <div class="cue-line is-adapted">
          <span><strong>${pivotHeading}</strong> ${esc(guide.pivot)}</span>
        </div>

        <div class="list-card" style="flex-direction:column;align-items:flex-start;gap:6px;">
          <div style="display:flex;align-items:baseline;justify-content:space-between;gap:8px;width:100%;">
            <span class="sheet-label">Step-by-Step Setup</span>
            ${germanName ? `<span class="spec-tile-sub">${esc(germanName)}</span>` : ''}
          </div>
          <ol class="setup-steps">
            ${guide.steps.map((s) => `<li>${esc(s)}</li>`).join('')}
          </ol>
        </div>

        <div class="feel-avoid-grid">
          <div class="feel-box">Should feel: ${esc(guide.feel)}</div>
          <div class="avoid-box">Avoid: ${esc(guide.avoid)}</div>
        </div>

        ${
          pinnedCue
            ? `
            <div class="list-card">
              <div>
                <span class="sheet-label">Your Saved Reminder</span>
                <div style="font-size:0.81rem;font-weight:700;">${esc(pinnedCue)}</div>
              </div>
              <button type="button" class="btn btn-secondary btn-sm" data-action="clear-pinned-cue" data-machine-id="${machine.id}">Clear</button>
            </div>`
            : ''
        }

        ${(() => {
          const canEditStep =
            canSwapInBriefing && !session.steps[formUi.stepIndex]?.done;
          if (!canEditStep) return '';
          const swapProposals = buildStationSwapProposals(
            state,
            session,
            formUi.stepIndex,
            { forBusy: true, limit: 3 }
          );
          if (!swapProposals.length) return '';
          return `
            <div class="sheet-section" style="gap:6px;">
              <span class="sheet-label">Busy? Swap ${esc(machine.shortName)} to Open Machine</span>
              <div class="settings-menu-group">
                ${swapProposals
                  .map(
                    (p) => `
                  <button type="button" class="settings-menu-row" data-action="swap-step-to" data-step-index="${formUi.stepIndex}" data-machine-id="${esc(p.stationId)}">
                    <span class="settings-menu-left">
                      <span class="settings-menu-title">${esc(p.name)}</span>
                      <span class="settings-menu-sub">${esc(p.matchLabel)} · ${p.walkMeters}m · <strong>${esc(p.prescription)}</strong></span>
                    </span>
                    <span class="settings-menu-chev" style="font-size:0.78rem;font-weight:700;color:var(--accent);">Swap ›</span>
                  </button>`
                  )
                  .join('')}
              </div>
            </div>
          `;
        })()}

        <div class="option-grid-2">
          ${
            canSwapInBriefing &&
            session?.startedAt &&
            !session.steps[formUi.stepIndex]?.done &&
            formUi.stepIndex !== session.currentStepIndex
              ? `<button type="button" class="btn btn-secondary" data-action="jump-step" data-index="${formUi.stepIndex}">Jump Here Now →</button>`
              : canSwapInBriefing && !session.steps[formUi.stepIndex]?.done
              ? `<button type="button" class="btn btn-secondary" data-action="briefing-swap-step" data-index="${formUi.stepIndex}">Quick Swap ↻</button>`
              : `<button type="button" class="btn btn-secondary" data-action="set-form-tab" data-tab="fix">Feels Awkward?</button>`
          }
          <button type="button" class="btn btn-primary" data-action="confirm-guide-seen" data-machine-id="${machine.id}">Got It</button>
        </div>
      </div>
    `;
  }

  return `
    <div class="sheet-section" style="gap:12px;">
      ${tabsHtml}
      ${stationSelectHtml}

      <div class="sheet-section">
        <span class="sheet-label">What feels off on ${esc(machine.name)}?</span>
        <div class="pill-row">
          ${guide.issues
            .map(
              (iss) => `
              <button type="button" class="seg-btn ${diagnosis?.id === iss.id ? 'is-active' : ''}" data-action="select-form-issue" data-issue="${iss.id}">
                ${esc(iss.chip)}
              </button>`
            )
            .join('')}
        </div>
      </div>

      <form id="form-issue-form" class="sheet-section">
        <span class="sheet-label">Or describe it in your own words</span>
        <div style="display:flex;gap:8px;">
          <input id="form-issue-input" name="issueText" class="field-input" type="text" placeholder="e.g. puts too much weight on lats instead..." value="${esc(formUi.rawText || '')}" />
          <button type="submit" class="btn btn-primary btn-sm">Fix</button>
        </div>
      </form>

      ${
        diagnosis
          ? `
          <div class="diagnosis-card">
            <div>
              <span class="sheet-label" style="color:var(--accent);">Why That Happens</span>
              <p class="diagnosis-cause" style="margin:4px 0 0;">${esc(diagnosis.cause)}</p>
            </div>

            <div>
              <span class="sheet-label">How to Fix It Now</span>
              <ol class="setup-steps" style="margin-top:4px;">
                ${diagnosis.fixes.map((f) => `<li>${esc(f)}</li>`).join('')}
              </ol>
            </div>

            <div class="sheet-section" style="gap:7px;margin-top:2px;">
              ${
                machine.loadType !== 'bodyweight' && machine.loadType !== 'cardio' && diagnosis.suggestDropLoad
                  ? `
                  <button type="button" class="btn btn-primary" data-action="apply-form-fix" data-cue="${esc(diagnosis.pinCue)}" data-drop="true">
                    Save Reminder &amp; Lower −${esc(stepLbl)}
                  </button>
                  <button type="button" class="btn btn-secondary btn-sm" data-action="apply-form-fix" data-cue="${esc(diagnosis.pinCue)}" data-drop="false">
                    Save Reminder Only
                  </button>
                `
                  : `
                  <button type="button" class="btn btn-primary" data-action="apply-form-fix" data-cue="${esc(diagnosis.pinCue)}" data-drop="false">
                    Save Reminder to ${esc(machine.shortName)}
                  </button>
                `
              }
              ${
                swapMachine
                  ? `
                  <button type="button" class="btn btn-secondary btn-sm" data-action="apply-form-swap" data-swap-id="${swapMachine.id}">
                    Swap to ${esc(swapMachine.name)} Instead
                  </button>
                `
                  : ''
              }
            </div>
          </div>
        `
          : `<div class="cue-line"><span>Tap an issue above or type what feels wrong — Coach will adjust setup, lower the pin, or swap the exercise.</span></div>`
      }
    </div>
  `;
}

/**
 * Station Deck Settings Hub — houses all advanced configuration cleanly behind ⚙
 */
export function renderSettingsModalBody(state, session, wearableSnap) {
  const a = state.athlete;
  const p = state.partner;
  const goalDesc = describeAthleteGoals(a);
  const meso = getMesocyclePhase(a.mesocycle?.week || 1, a);
  const activeFlags = Object.keys(a.jointFlags || {}).filter(
    (k) => a.jointFlags[k] && Date.now() - a.jointFlags[k] < 7 * 86400000
  );

  const ghAuth = state.wearable?.googleHealthAuth;
  const isGhConnected = Boolean(
    ghAuth?.refreshToken || (ghAuth?.accessToken && Number(ghAuth.expiresAt) > Date.now())
  );
  const isBleLive = wearableSnap?.status === 'connected' || wearableSnap?.status === 'simulating';

  const wearableSubParts = [];
  if (isGhConnected) wearableSubParts.push('Google Health Auto-Sync');
  if (isBleLive) wearableSubParts.push(`Live HR ${wearableSnap.bpm ?? '--'} bpm`);
  const wearableSub = wearableSubParts.length
    ? wearableSubParts.join(' · ')
    : 'Connect Google Health PKCE or Bluetooth HR watch';

  const painSub = activeFlags.length
    ? `${activeFlags.length} area${activeFlags.length > 1 ? 's' : ''} protected for 7 days`
    : 'All joints clear · Tap to protect strained areas';

  const inGroup = Boolean(session?.tempGroup || session?.livePartnerName);
  const friendCount = Array.isArray(state.friends) ? state.friends.length : 0;
  const namePrefix = a.name && a.name !== 'You' ? `${a.name} · ` : '';
  const progSub = `${namePrefix}${goalDesc.short} · W${meso.week}/${meso.totalWeeks || 8} · ${a.bodyweightKg || 70} kg`;
  const partnerSub = inGroup
    ? `Training together with ${session.livePartnerName || session.tempGroup?.peerName || 'Friend'}`
    : friendCount > 0
    ? `${friendCount} friend${friendCount === 1 ? '' : 's'} saved · Start an online shared session`
    : 'Add friends by QR code or email to train together';

  const cloud = state.cloudSync || {};
  const isSignedIn = Boolean(cloud.email);
  const hasDriveScope =
    String(cloud.auth?.scope || '').includes('drive.appdata') || Boolean(cloud.lastSyncedAt);
  const cloudSyncedText = cloud.lastSyncedAt
    ? `Synced ${formatRelativeDays(cloud.lastSyncedAt)}`
    : 'Not synced yet';

  const accountSectionHtml = isSignedIn
    ? `
      <div class="sheet-section">
        <span class="sheet-label">Google Account &amp; Cloud Sync</span>
        <div class="list-card" style="flex-direction:column;align-items:stretch;gap:8px;">
          <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
            <div style="min-width:0;">
              <strong style="font-size:0.88rem;">${esc(cloud.name || cloud.email)}</strong>
              <div class="spec-tile-sub" style="word-break:break-all;">${esc(cloud.email)} · ${esc(cloudSyncedText)}</div>
            </div>
            <span class="chip ${cloud.lastError ? 'is-warn' : 'is-prime'}">${
        cloud.lastError ? 'Setup Needed' : 'Cloud Active'
      }</span>
          </div>

          ${
            cloud.driveApiEnableUrl
              ? `
            <div class="cue-line is-adapted" style="flex-direction:column;align-items:flex-start;gap:6px;">
              <span>1-time setup: Enable <strong>Google Drive API</strong> in your Cloud project so workouts save to <code>appDataFolder</code>:</span>
              <a href="${esc(cloud.driveApiEnableUrl)}" target="_blank" rel="noopener noreferrer" class="btn btn-primary btn-sm" style="text-decoration:none;">
                Enable Google Drive API ↗
              </a>
            </div>`
              : cloud.lastError
              ? `<div class="cue-line"><span>${esc(cloud.lastError)}</span></div>`
              : ''
          }

          <div class="pill-row">
            ${
              !hasDriveScope
                ? `<button type="button" class="btn btn-primary btn-sm" data-action="google-signin">Authorize Cloud Backup →</button>`
                : `<button type="button" class="btn btn-primary btn-sm" data-action="google-sync-now">Sync Now</button>`
            }
            <button type="button" class="btn btn-secondary btn-sm" data-action="google-switch-account">Switch Account</button>
            <button type="button" class="btn btn-secondary btn-sm" data-action="google-signout">Sign Out</button>
          </div>
        </div>
      </div>
    `
    : `
      <div class="sheet-section">
        <span class="sheet-label">Google Account &amp; Cloud Sync</span>
        <div class="list-card" style="flex-direction:column;align-items:stretch;gap:8px;">
          <div class="spec-tile-sub">
            Sign in with Google to automatically store and sync your custom plan, lift weights, and workout history across phones &amp; laptops (plus connect Google Health).
          </div>
          <button type="button" class="btn btn-primary" data-action="google-signin">
            ☁️ Sign in with Google →
          </button>
        </div>
      </div>
    `;

  return `
    <div class="sheet-section" style="gap:14px;">
      ${accountSectionHtml}

      <div class="sheet-section">
        <span class="sheet-label">Coaching &amp; Health</span>
        <div class="settings-menu-group">
          <button type="button" class="settings-menu-row" data-action="open-goal-modal">
            <span class="settings-menu-left">
              <span class="settings-menu-title">Training Program &amp; Profile</span>
              <span class="settings-menu-sub">${esc(progSub)}</span>
            </span>
            <span class="settings-menu-chev">›</span>
          </button>

          <button type="button" class="settings-menu-row" data-action="open-partner-modal">
            <span class="settings-menu-left">
              <span class="settings-menu-title">Friends &amp; Shared Workouts</span>
              <span class="settings-menu-sub ${inGroup ? 'is-good' : ''}">${esc(partnerSub)}</span>
            </span>
            <span class="settings-menu-chev">›</span>
          </button>

          <button type="button" class="settings-menu-row" data-action="open-wearable-modal">
            <span class="settings-menu-left">
              <span class="settings-menu-title">Google Health &amp; Watch HR</span>
              <span class="settings-menu-sub ${isGhConnected || isBleLive ? 'is-good' : ''}">${esc(wearableSub)}</span>
            </span>
            <span class="settings-menu-chev">›</span>
          </button>

          <button type="button" class="settings-menu-row" data-action="open-pain-modal">
            <span class="settings-menu-left">
              <span class="settings-menu-title">Joint Pain Protection</span>
              <span class="settings-menu-sub">${esc(painSub)}</span>
            </span>
            <span class="settings-menu-chev">›</span>
          </button>

          ${
            isClimberAthlete(state.athlete)
              ? `<button type="button" class="settings-menu-row" data-action="open-hangboard-modal">
                  <span class="settings-menu-left">
                    <span class="settings-menu-title">🧗 Beastmaker · Morning Fingers</span>
                    <span class="settings-menu-sub">5.5m Tendon Submax (45%) + 1×/wk Max · Motherboard BLE</span>
                  </span>
                  <span class="settings-menu-chev">›</span>
                </button>`
              : ''
          }
        </div>
      </div>

      <div class="sheet-section">
        <span class="sheet-label">Gym &amp; History</span>
        <div class="settings-menu-group">
          <button type="button" class="settings-menu-row" data-action="open-plan-modal">
            <span class="settings-menu-left">
              <span class="settings-menu-title">Workout Queue &amp; History</span>
              <span class="settings-menu-sub">${state.history.length} logged session${
    state.history.length === 1 ? '' : 's'
  } · Jump station or reset today</span>
            </span>
            <span class="settings-menu-chev">›</span>
          </button>

          <button type="button" class="settings-menu-row" data-action="open-floor-modal">
            <span class="settings-menu-left">
              <span class="settings-menu-title">Manegg Motion Floor Map</span>
              <span class="settings-menu-sub">21 Matrix stations · Pin layout &amp; Studio</span>
            </span>
            <span class="settings-menu-chev">›</span>
          </button>
        </div>
      </div>

      <div class="sheet-section">
        <span class="sheet-label">Quick Preferences</span>
        <div class="pill-row">
          <button type="button" class="seg-btn" data-action="toggle-theme">
            Theme: ${state.settings.theme === 'light' ? 'Light' : 'Dark'}
          </button>
          <button type="button" class="seg-btn" data-action="toggle-unit">
            Units: ${esc(state.settings.unit.toUpperCase())}
          </button>
          <button type="button" class="seg-btn ${state.settings.sound ? 'is-active' : ''}" data-action="toggle-setting" data-key="sound">
            Sound: ${state.settings.sound ? 'On' : 'Off'}
          </button>
          <button type="button" class="seg-btn ${state.settings.hrAutoExtendRest ? 'is-active' : ''}" data-action="toggle-setting" data-key="hrAutoExtendRest">
            Smart HR Rest: ${state.settings.hrAutoExtendRest ? 'On' : 'Off'}
          </button>
        </div>
        <div style="display:flex;align-items:center;justify-content:space-between;margin-top:4px;">
          <button type="button" class="btn btn-danger btn-sm" data-action="reset-all">
            Reset All Data
          </button>
          <span class="spec-tile-sub mono" style="opacity:0.6;">Weights ${esc(APP_VERSION)}</span>
        </div>
      </div>
    </div>
  `;
}

/**
 * Customize Today ("Tweak") Sheet — keeps Arrive screen clean while giving 1-tap session control
 */
export function renderTweakModalBody(state, session, partnerSnap = null) {
  const curDur = session?.durationTargetMin || state.athlete.targetMinutes || 45;
  const curSplit = session?.splitId || 'upper_push_pull';
  const liftCount = (session?.steps || []).filter((s) => s.type === 'lift').length;
  const pMode = partnerSnap?.mode || (session?.tempGroup ? 'grouped' : 'off');
  const peerLabel = session?.livePartnerName || partnerSnap?.peerName || 'Partner';

  return `
    <div class="sheet-section" style="gap:14px;">
      <div class="sheet-section">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;">
          <span class="sheet-label">Session Duration</span>
          <div style="display:flex;gap:6px;flex-wrap:wrap;">
            ${
              isClimberAthlete(state.athlete)
                ? `<button type="button" class="seg-btn" style="padding:5px 10px;" data-action="open-hangboard-modal">
                    🧗 5.5m Home
                  </button>`
                : ''
            }
            ${
              pMode === 'grouped'
                ? `<button type="button" class="seg-btn is-active" style="padding:5px 10px;" data-action="open-partner-modal">
                    👥 Training w/ ${esc(peerLabel)}
                  </button>`
                : pMode === 'inviting'
                ? `<button type="button" class="seg-btn is-active" style="padding:5px 10px;" data-action="leave-partner-group">
                    ⏳ Waiting… (Cancel)
                  </button>`
                : `<button type="button" class="seg-btn" style="padding:5px 10px;" data-action="open-partner-modal">
                    👥 Train w/ Friend
                  </button>`
            }
          </div>
        </div>
        <div class="seg-row">
          ${[30, 45, 60]
            .map(
              (m) => `
              <button type="button" class="seg-btn ${curDur === m ? 'is-active' : ''}" data-action="select-duration" data-min="${m}">
                ${m} min
              </button>`
            )
            .join('')}
        </div>
      </div>

      <div class="sheet-section">
        <span class="sheet-label">Workout Split</span>
        <div class="option-grid-2">
          ${getAvailableSplitsForAthlete(state.athlete)
            .map(
              (sp) => `
              <button type="button" class="option-card ${curSplit === sp.id ? 'is-selected' : ''}" data-action="select-split" data-split="${sp.id}">
                <strong>${esc(sp.short || sp.name)}</strong>
                <span>${esc(sp.name)}</span>
              </button>`
            )
            .join('')}
        </div>
      </div>

      <div class="sheet-section">
        <span class="sheet-label">How Do You Feel Today?</span>
        <div class="pill-row">
          ${PREWORKOUT_FEEDBACK_CHIPS.map(
            (c) => `
              <button type="button" class="seg-btn" data-action="apply-briefing-chip" data-feedback="${esc(c.text)}">
                ${esc(c.label)}
              </button>`
          ).join('')}
        </div>
        <form id="briefing-feedback-form" style="display:flex;gap:8px;margin-top:4px;">
          <input name="feedback" class="field-input" type="text" placeholder="e.g. tired legs, tight shoulder, more glutes..." />
          <button type="submit" class="btn btn-secondary btn-sm">Adjust</button>
        </form>
        ${
          session?.feedbackNote
            ? `<div class="cue-line is-adapted"><span>Adjusted: ${esc(session.feedbackNote)}</span></div>`
            : ''
        }
      </div>

      <div class="sheet-section">
        <div style="display:flex;align-items:center;justify-content:space-between;">
          <span class="sheet-label">Swap or Remove Stations</span>
          <button type="button" class="deck-foot-link" data-action="regenerate-session">Reset Default</button>
        </div>
        ${(session?.steps || [])
          .map((st, idx) => {
            const m = getMachineById(st.stationId);
            const canRemove = st.type === 'cardio' || (st.type === 'lift' && liftCount > 2);
            return `
              <div class="list-card" style="padding:8px 10px;">
                <div style="min-width:0;">
                  <strong style="font-size:0.84rem;">${idx + 1}. ${esc(m?.name || '')}</strong>
                  <div class="spec-tile-sub">${esc(m?.gymLabel || st.type)}</div>
                </div>
                <div style="display:flex;gap:6px;flex-shrink:0;">
                  <button type="button" class="btn btn-secondary btn-sm" style="padding:4px 9px;" data-action="briefing-swap-step" data-index="${idx}" title="Swap station">↻</button>
                  ${
                    canRemove
                      ? `<button type="button" class="btn btn-secondary btn-sm" style="padding:4px 9px;" data-action="briefing-remove-step" data-index="${idx}" title="Remove station">×</button>`
                      : ''
                  }
                </div>
              </div>
            `;
          })
          .join('')}
        <button type="button" class="btn btn-secondary btn-sm" style="align-self:flex-start;" data-action="open-extend-modal">
          + Add Station or Cardio…
        </button>
      </div>

      <button type="button" class="btn btn-primary" style="width:100%;" data-action="close-modal">Done</button>
    </div>
  `;
}

/**
 * Friends & Online Shared Workout Sheet — add friends by QR Code or Email & start a shared session
 */
export function renderPartnerModalBody(state, session, partnerSnap = null, partnerUi = {}) {
  const a = state.athlete;
  const myName = a.name && a.name !== 'You' ? a.name : state.cloudSync?.name || 'Friend';
  const myEmail = String(state.cloudSync?.email || state.partnerSync?.localEmail || '').trim();
  const signedInEmail = String(state.cloudSync?.email || '').trim();
  const friends = Array.isArray(state.friends) ? state.friends : [];
  const pMode = partnerSnap?.mode || (session?.tempGroup ? 'grouped' : 'off');
  const sessionInvites = partnerSnap?.sessionInvites || [];
  const friendRequests = partnerSnap?.friendRequests || [];
  const invitingName = partnerSnap?.invitingFriend?.name || 'Friend';
  const peerLabel =
    session?.livePartnerName || partnerSnap?.peerName || session?.tempGroup?.peerName || 'Friend';
  const peerEstMin = session?.tempGroupPeerSnap?.estimatedMin;
  const addTab = partnerUi.addTab === 'email' ? 'email' : 'qr';
  const scanningQr = Boolean(partnerUi.scanningQr);

  const baseUrl =
    typeof window !== 'undefined' &&
    window.location?.origin &&
    window.location.origin !== 'null' &&
    !window.location.protocol.startsWith('file')
      ? window.location.origin + window.location.pathname
      : 'https://sroettger.github.io/Weights/';

  const qrToken = encodeSharePayload({
    v: 1,
    s: state.partnerSync?.myInviteSecret || 'WGTFRIEND28',
    n: myName,
    e: signedInEmail || myEmail || '',
  });
  const qrUrl = `${baseUrl}#fr=${qrToken}`;
  const qrSvg = renderQrCodeSvg(qrUrl, { pixelSize: 176 });

  const activeSessionHtml =
    pMode === 'grouped'
      ? `
      <div class="list-card" style="flex-direction:column;align-items:stretch;gap:9px;">
        <div>
          <span class="sheet-label">Active Shared Session</span>
          <div class="spec-tile-sub" style="margin-top:3px;">
            ● Training online with <strong>${esc(peerLabel)}</strong> for this workout. Both plans are adapted for matched time, shared pin-stack stations, nearby machines, and synced rest timers.
          </div>
        </div>
        <button type="button" class="btn btn-secondary btn-sm" style="align-self:flex-start;" data-action="leave-partner-group">
          Leave Shared Session (Restore Solo Plan)
        </button>
        ${
          session?.steps?.some((s) => s.partner)
            ? `
          <div class="sheet-section" style="gap:5px;margin-top:4px;">
            <span class="sheet-label">Shared Plan (~${session.estimatedMin}m${
                peerEstMin ? ` vs ~${peerEstMin}m` : ''
              })</span>
            ${session.steps
              .map((st, idx) => {
                const myM = getMachineById(st.stationId);
                const shared = Boolean(st.partner?.shared);
                const relation = shared
                  ? `🔄 Share ${compactStationName(myM)} (alternate sets)`
                  : `${compactStationName(myM)} ↔ ${st.partner?.stationName || 'Nearby'} · ${Math.round(
                      st.partner?.distanceM || 0
                    )}m`;
                return `
                  <div class="list-card" style="padding:7px 10px;">
                    <div style="min-width:0;">
                      <strong style="font-size:0.8rem;">${idx + 1}. ${esc(relation)}</strong>
                      <div class="spec-tile-sub">${esc(peerLabel)}: ${esc(st.partner?.prescription || '')}</div>
                    </div>
                  </div>
                `;
              })
              .join('')}
          </div>`
            : ''
        }
      </div>
    `
      : pMode === 'inviting'
      ? `
      <div class="list-card" style="flex-direction:column;align-items:stretch;gap:8px;">
        <div>
          <span class="sheet-label">Invite Sent</span>
          <div class="spec-tile-sub" style="margin-top:3px;">
            ⏳ Waiting for <strong>${esc(invitingName)}</strong> to tap <strong>Join Workout</strong> in their app…
          </div>
        </div>
        <button type="button" class="btn btn-secondary btn-sm" style="align-self:flex-start;" data-action="leave-partner-group">
          Cancel Invite
        </button>
      </div>
    `
      : '';

  const incomingInvitesHtml = sessionInvites
    .map(
      (inv) => `
      <div class="list-card" style="flex-direction:column;align-items:stretch;gap:8px;border-color:var(--accent-green);">
        <div>
          <strong style="font-size:0.88rem;">👥 ${esc(inv.friendName)} invited you to train together!</strong>
          <div class="spec-tile-sub">Join to align workout duration, share pin-stack machines &amp; sync rest timers for this session.</div>
        </div>
        <div class="pill-row">
          <button type="button" class="btn btn-primary btn-sm" data-action="accept-friend-session" data-friend-id="${esc(inv.friendId)}">
            Join Shared Workout →
          </button>
          <button type="button" class="btn btn-secondary btn-sm" data-action="dismiss-friend-session" data-friend-id="${esc(inv.friendId)}">
            Dismiss
          </button>
        </div>
      </div>`
    )
    .join('');

  const incomingReqsHtml = friendRequests
    .map(
      (req) => `
      <div class="list-card" style="padding:9px 11px;">
        <div style="min-width:0;">
          <strong style="font-size:0.84rem;">👋 ${esc(req.fromName)}</strong>
          <div class="spec-tile-sub">${esc(req.fromEmail)} wants to add you as a friend</div>
        </div>
        <div style="display:flex;gap:6px;flex-shrink:0;">
          <button type="button" class="btn btn-primary btn-sm" data-action="accept-friend-request" data-email="${esc(req.fromEmail)}" data-name="${esc(req.fromName)}">Accept</button>
          <button type="button" class="btn btn-secondary btn-sm" data-action="dismiss-friend-request" data-email="${esc(req.fromEmail)}">×</button>
        </div>
      </div>`
    )
    .join('');

  const friendsListHtml = friends.length
    ? friends
        .map((f) => {
          const hasInviteFromF = sessionInvites.some((i) => i.friendId === f.id);
          const isActiveWithF = pMode === 'grouped' && partnerSnap?.activeFriendId === f.id;
          return `
            <div class="list-card" style="padding:9px 11px;">
              <div style="min-width:0;">
                <strong style="font-size:0.86rem;">${esc(f.name || 'Friend')}</strong>
                <div class="spec-tile-sub">${esc(f.email || 'Paired via QR code')}</div>
              </div>
              <div style="display:flex;gap:6px;align-items:center;flex-shrink:0;">
                ${
                  isActiveWithF
                    ? `<span class="chip is-prime">In Session</span>`
                    : hasInviteFromF
                    ? `<button type="button" class="btn btn-primary btn-sm" data-action="accept-friend-session" data-friend-id="${esc(f.id)}">Join →</button>`
                    : `<button type="button" class="btn btn-primary btn-sm" data-action="start-friend-session" data-friend-id="${esc(f.id)}">Start Session →</button>`
                }
                <button type="button" class="btn btn-secondary btn-sm" style="padding:4px 8px;" data-action="remove-friend" data-friend-id="${esc(f.id)}" title="Remove friend">×</button>
              </div>
            </div>
          `;
        })
        .join('')
    : `<div class="list-card"><div class="spec-tile-sub">No friends added yet. Add your partner or gym buddy below via QR code or email.</div></div>`;

  const addFriendBodyHtml =
    addTab === 'qr'
      ? `
        <div style="display:flex;flex-direction:column;align-items:center;gap:10px;padding-top:4px;">
          ${qrSvg}
          <div class="spec-tile-sub" style="text-align:center;">
            Have your friend scan this QR code with their phone camera (or share your invite link) to add each other.
          </div>
          ${
            scanningQr
              ? `
              <div style="width:100%;display:flex;flex-direction:column;gap:6px;align-items:center;">
                <video id="qr-scan-video" playsinline muted style="width:100%;max-width:240px;border-radius:10px;background:#000;"></video>
                <button type="button" class="btn btn-secondary btn-sm" data-action="stop-qr-scanner">Close Camera</button>
              </div>`
              : ''
          }
          <div class="pill-row" style="justify-content:center;">
            <button type="button" class="btn btn-secondary btn-sm" data-action="share-friend-qr-link">
              📲 Share Invite Link ↗
            </button>
            ${
              !scanningQr && typeof window !== 'undefined' && 'BarcodeDetector' in window
                ? `<button type="button" class="btn btn-secondary btn-sm" data-action="start-qr-scanner">📷 Scan QR</button>`
                : ''
            }
          </div>
        </div>
      `
      : `
        <form id="add-friend-email-form" style="display:flex;flex-direction:column;gap:8px;margin-top:4px;">
          ${
            signedInEmail
              ? `<div class="spec-tile-sub">Adding from your Google account: <strong>${esc(signedInEmail)}</strong></div>`
              : `
              <div class="field">
                <label for="af-my-email">Your Email (or sign in with Google)</label>
                <input id="af-my-email" name="myEmail" class="field-input" type="email" required placeholder="you@gmail.com" value="${esc(myEmail)}" />
              </div>`
          }
          <div class="field-grid-2">
            <div class="field">
              <label for="af-email">Friend's Email</label>
              <input id="af-email" name="friendEmail" class="field-input" type="email" required placeholder="partner@gmail.com" />
            </div>
            <div class="field">
              <label for="af-name">Friend's Name (optional)</label>
              <input id="af-name" name="friendName" class="field-input" type="text" placeholder="e.g. Anna" />
            </div>
          </div>
          <button type="submit" class="btn btn-primary btn-sm">
            + Add Friend by Email
          </button>
        </form>
      `;

  return `
    <div class="sheet-section" style="gap:14px;">
      ${activeSessionHtml}
      ${incomingInvitesHtml}
      ${incomingReqsHtml}

      <div class="sheet-section" style="gap:7px;">
        <span class="sheet-label">Your Friends</span>
        ${friendsListHtml}
      </div>

      <div class="list-card" style="flex-direction:column;align-items:stretch;gap:10px;">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
          <span class="sheet-label">Add a Friend</span>
          <div class="seg-row" style="width:auto;">
            <button type="button" class="seg-btn ${addTab === 'qr' ? 'is-active' : ''}" style="padding:4px 10px;" data-action="set-friend-add-tab" data-tab="qr">QR Code</button>
            <button type="button" class="seg-btn ${addTab === 'email' ? 'is-active' : ''}" style="padding:4px 10px;" data-action="set-friend-add-tab" data-tab="email">By Email</button>
          </div>
        </div>
        ${addFriendBodyHtml}
      </div>
    </div>
  `;
}

/**
 * Mid-Workout Station Options ("Busy / Pain ⋯") Sheet
 */
export function renderOptionsModalBody(state, session) {
  const step = getActiveStep(session);
  const machine = getMachineById(step?.stationId) || GYM_MACHINES[0];
  const isLift = step?.type === 'lift';
  const proposals = session
    ? buildStationSwapProposals(state, session, session.currentStepIndex, {
        forBusy: true,
        limit: 3,
      })
    : [];

  const curIdx = Number(session?.currentStepIndex) || 0;
  const busySet = new Set(session?.busyIds || []);
  const aheadLifts = (session?.steps || [])
    .map((st, i) => ({ st, i }))
    .filter(
      ({ st, i }) =>
        i > curIdx && !st.done && st.type === 'lift' && !busySet.has(st.stationId)
    );
  const nextPlannedMachine =
    isLift && aheadLifts.length > 0
      ? getMachineById(aheadLifts[0].st.stationId)
      : null;

  return `
    <div class="sheet-section" style="gap:12px;">
      ${
        proposals.length > 0
          ? `
        <div class="sheet-section" style="gap:6px;">
          <span class="sheet-label">${esc(machine.shortName)} Busy? Swap to Open Machine</span>
          <div class="settings-menu-group">
            ${proposals
              .map(
                (p) => `
              <button type="button" class="settings-menu-row" data-action="swap-step-to" data-machine-id="${esc(p.stationId)}">
                <span class="settings-menu-left">
                  <span class="settings-menu-title">${esc(p.name)}</span>
                  <span class="settings-menu-sub">${esc(p.matchLabel)} · ${p.walkMeters}m walk · <strong>${esc(p.prescription)}</strong></span>
                </span>
                <span class="settings-menu-chev" style="font-size:0.78rem;font-weight:700;color:var(--accent);">Swap ›</span>
              </button>`
              )
              .join('')}
          </div>
        </div>
      `
          : ''
      }

      <div class="sheet-section" style="gap:6px;">
        <span class="sheet-label">Other Options</span>
        <div class="settings-menu-group">
          ${
            nextPlannedMachine
              ? `
            <button type="button" class="settings-menu-row" data-action="machine-busy">
              <span class="settings-menu-left">
                <span class="settings-menu-title">Save ${esc(machine.shortName)} for later</span>
                <span class="settings-menu-sub">Do ${esc(nextPlannedMachine.shortName)} first &amp; come back after</span>
              </span>
              <span class="settings-menu-chev">›</span>
            </button>
          `
              : ''
          }

          ${
            isLift
              ? `
            <button type="button" class="settings-menu-row" data-action="open-form-modal" data-tab="fix">
              <span class="settings-menu-left">
                <span class="settings-menu-title">Feels awkward / wrong muscle</span>
                <span class="settings-menu-sub">Troubleshoot seat setup, lower pin, or swap</span>
              </span>
              <span class="settings-menu-chev">›</span>
            </button>
          `
              : ''
          }

          <button type="button" class="settings-menu-row" data-action="open-pain-modal">
            <span class="settings-menu-left">
              <span class="settings-menu-title">Joint or tendon pain</span>
              <span class="settings-menu-sub">Protect area for 7 days &amp; swap stressful lifts</span>
            </span>
            <span class="settings-menu-chev">›</span>
          </button>

          <button type="button" class="settings-menu-row" data-action="open-extend-modal">
            <span class="settings-menu-left">
              <span class="settings-menu-title">+ Extend workout</span>
              <span class="settings-menu-sub">Add a bonus exercise, core finisher, or cardio block</span>
            </span>
            <span class="settings-menu-chev">›</span>
          </button>

          <button type="button" class="settings-menu-row" data-action="compress-time">
            <span class="settings-menu-left">
              <span class="settings-menu-title">Short on time</span>
              <span class="settings-menu-sub">Trims remaining accessory volume to finish faster</span>
            </span>
            <span class="settings-menu-chev">›</span>
          </button>

          <button type="button" class="settings-menu-row" data-action="skip-step">
            <span class="settings-menu-left">
              <span class="settings-menu-title">Skip ${esc(machine.shortName)}</span>
              <span class="settings-menu-sub">Mark station done and move to next step</span>
            </span>
            <span class="settings-menu-chev">›</span>
          </button>
        </div>
      </div>
    </div>
  `;
}

/**
 * Extend Workout Sheet — curated bonus exercises, cardio finishers & manual station picker
 */
export function renderExtendModalBody(state, session) {
  const opts = buildSessionExtensionOptions(state, session);
  const isSummary = session?.phase === 'summary';
  const introText = isSummary
    ? 'Still have energy? Pick a bonus exercise or cardio finisher — your completed sets stay saved.'
    : 'Add a bonus station or cardio block to the end of today’s workout.';

  return `
    <div class="sheet-section" style="gap:14px;">
      <span class="spec-tile-sub">${esc(introText)}</span>

      <div class="sheet-section" style="gap:7px;">
        <span class="sheet-label">Recommended Bonus Stations</span>
        ${opts.featuredLifts
          .map((opt) => {
            const m = getMachineById(opt.stationId);
            if (!m) return '';
            const badgeCls = opt.badge === 'Coach Pick' ? 'chip is-prime' : 'chip';
            return `
              <button type="button" class="list-card" style="width:100%;text-align:left;cursor:pointer;" data-action="extend-session" data-kind="lift" data-machine-id="${esc(m.id)}">
                <div style="min-width:0;">
                  <div style="display:flex;align-items:center;gap:6px;flex-wrap:wrap;">
                    <strong style="font-size:0.88rem;">${esc(m.name)}</strong>
                    ${opt.badge ? `<span class="${badgeCls}">${esc(opt.badge)}</span>` : ''}
                  </div>
                  <div class="spec-tile-sub">${esc(opt.reason)}</div>
                  <div class="mono" style="font-size:0.78rem;font-weight:700;color:var(--text);margin-top:2px;">
                    ${esc(opt.prescription)} · ~${opt.estMin}m
                  </div>
                </div>
                <span class="settings-menu-chev">+</span>
              </button>
            `;
          })
          .join('')}
      </div>

      <div class="sheet-section" style="gap:7px;">
        <span class="sheet-label">Cardio Finishers</span>
        ${opts.featuredCardio
          .map((opt) => {
            const m = getMachineById(opt.stationId);
            if (!m) return '';
            return `
              <button type="button" class="list-card" style="width:100%;text-align:left;cursor:pointer;" data-action="extend-session" data-kind="cardio" data-machine-id="${esc(m.id)}" data-minutes="${opt.minutes}" data-protocol="${esc(opt.protocol)}">
                <div style="min-width:0;">
                  <div style="display:flex;align-items:center;gap:6px;flex-wrap:wrap;">
                    <strong style="font-size:0.88rem;">${esc(opt.title)}</strong>
                    <span class="chip">${esc(opt.badge)}</span>
                  </div>
                  <div class="spec-tile-sub">${esc(m.name)} · ${esc(opt.reason)}</div>
                  <div class="mono" style="font-size:0.78rem;font-weight:700;color:var(--text);margin-top:2px;">
                    ${esc(opt.prescription)}
                  </div>
                </div>
                <span class="settings-menu-chev">+</span>
              </button>
            `;
          })
          .join('')}
      </div>

      <details class="list-card" style="flex-direction:column;align-items:stretch;gap:8px;">
        <summary style="cursor:pointer;font-size:0.85rem;font-weight:700;list-style:none;display:flex;align-items:center;justify-content:space-between;">
          <span>Pick Any Gym Machine (${opts.moreLifts.length + opts.allCardio.length})</span>
          <span class="settings-menu-chev">▾</span>
        </summary>
        <div style="display:flex;flex-direction:column;gap:6px;margin-top:8px;">
          ${opts.moreLifts
            .map((opt) => {
              const m = getMachineById(opt.stationId);
              if (!m) return '';
              return `
                <button type="button" class="list-card" style="width:100%;text-align:left;cursor:pointer;padding:8px 10px;" data-action="extend-session" data-kind="lift" data-machine-id="${esc(m.id)}">
                  <div style="min-width:0;">
                    <strong style="font-size:0.83rem;">${esc(m.name)}${opt.alreadyDoneToday ? ' (Done)' : ''}</strong>
                    <div class="spec-tile-sub">${esc(opt.prescription)}</div>
                  </div>
                  <span class="settings-menu-chev">+</span>
                </button>
              `;
            })
            .join('')}
          ${opts.allCardio
            .map((opt) => {
              const m = getMachineById(opt.stationId);
              if (!m) return '';
              return `
                <button type="button" class="list-card" style="width:100%;text-align:left;cursor:pointer;padding:8px 10px;" data-action="extend-session" data-kind="cardio" data-machine-id="${esc(m.id)}" data-minutes="${opt.minutes}" data-protocol="${esc(opt.protocol)}">
                  <div style="min-width:0;">
                    <strong style="font-size:0.83rem;">${esc(m.name)} · 10m Zone 2</strong>
                    <div class="spec-tile-sub">${esc(opt.prescription)}</div>
                  </div>
                  <span class="settings-menu-chev">+</span>
                </button>
              `;
            })
            .join('')}
        </div>
      </details>
    </div>
  `;
}

/**
 * Beastmaker 2000 + Griptonite Motherboard Morning Finger Coach Sheet
 */
export function renderHangboardModalBody(state, hbSession, mbSnap = null) {
  const a = state.athlete || {};
  const bw = Math.max(40, Number(a.bodyweightKg) || 70);
  const unit = state.settings?.unit === 'lb' ? 'lb' : 'kg';
  const toU = (kg) =>
    unit === 'lb' ? `${Math.round((Number(kg) || 0) * 2.20462)}` : `${Math.round((Number(kg) || 0) * 10) / 10}`;
  const ft = normalizeFingerTraining(a.fingerTraining, bw);
  const rec = recommendFingerProtocol(a);
  const collagen = getCollagenWindowStatus(a);
  const mb = mbSnap || { status: 'disconnected', currentKg: 0, leftPct: 50, error: '' };
  const isBleLive = mb.status === 'connected';

  const curProtoId = hbSession?.protocolId || rec.protocolId;
  const protoMeta = HANGBOARD_PROTOCOLS[curProtoId] || HANGBOARD_PROTOCOLS.submax_daily;

  const bleBarHtml = isBleLive
    ? `
      <div class="hb-ble-bar is-live">
        <div style="min-width:0;">
          <strong style="font-size:0.82rem;color:var(--success);">● Motherboard Live${
            mb.batteryPct != null ? ` · ${mb.batteryPct}%` : ''
          }</strong>
          <div class="spec-tile-sub">Auto-triggers timer on pull &amp; drives board LED</div>
        </div>
        <div style="display:flex;gap:6px;flex-shrink:0;">
          <button type="button" class="btn btn-secondary btn-sm" style="padding:4px 9px;" data-action="hb-tare-ble">Zero</button>
          <button type="button" class="btn btn-secondary btn-sm" style="padding:4px 9px;" data-action="hb-disconnect-ble">×</button>
        </div>
      </div>
    `
    : `
      <div class="hb-ble-bar">
        <div style="min-width:0;">
          <strong style="font-size:0.82rem;">Beastmaker 2000 + Motherboard</strong>
          <div class="spec-tile-sub">${
            mb.error
              ? esc(mb.error)
              : mb.status === 'connecting'
              ? 'Press button under Beastmaker…'
              : 'Wake board &amp; tap Connect (or use Auto-Timer)'
          }</div>
        </div>
        <button type="button" class="btn btn-secondary btn-sm" style="flex-shrink:0;" data-action="hb-connect-ble" ${
          mb.status === 'connecting' ? 'disabled' : ''
        }>
          ${mb.status === 'connecting' ? 'Connecting…' : '📡 Connect BLE'}
        </button>
      </div>
    `;

  const protoTabsHtml = `
    <div class="seg-row" style="flex-wrap:wrap;">
      ${Object.values(HANGBOARD_PROTOCOLS)
        .map((p) => {
          const isRec = rec.protocolId === p.id;
          const isAct = curProtoId === p.id;
          return `<button type="button" class="seg-btn ${isAct ? 'is-active' : ''}" style="font-size:0.73rem;padding:6px 8px;" data-action="hb-select-protocol" data-protocol="${esc(
            p.id
          )}">${isRec ? '★ ' : ''}${esc(p.shortLabel)}</button>`;
        })
        .join('')}
    </div>
  `;

  if (!hbSession) return '';

  const doneWork = hbSession.intervals.filter(
    (it) => it.done && (it.kind === 'work' || it.kind === 'test')
  );

  if (hbSession.phase === 'summary') {
    const peaks = doneWork.map((it) => Number(it.peakKg) || it.targetKg);
    const means = doneWork.map((it) => Number(it.meanKg) || it.targetKg);
    const bestPeak = peaks.length ? Math.max(...peaks) : 0;
    const avgMean = means.length ? means.reduce((s, v) => s + v, 0) / means.length : 0;
    const hangSecDone = doneWork.reduce((s, it) => s + it.hangSec, 0);

    return `
      <div class="sheet-section" style="gap:12px;">
        ${bleBarHtml}
        <div class="hb-gauge-card is-in-zone">
          <div style="display:flex;align-items:center;justify-content:space-between;">
            <span class="deck-status-pill">✓ Session Complete</span>
            <span class="mono spec-tile-sub">${hangSecDone}s time under tension</span>
          </div>
          <h3 style="margin:0;font-size:1.05rem;">${esc(protoMeta.name)}</h3>
          <div class="spec-grid-3">
            <div class="spec-tile">
              <span class="spec-tile-lbl">Sets Done</span>
              <strong class="mono">${doneWork.length}</strong>
            </div>
            <div class="spec-tile">
              <span class="spec-tile-lbl">Avg Force</span>
              <strong class="mono">${toU(avgMean)} ${unit}</strong>
            </div>
            <div class="spec-tile">
              <span class="spec-tile-lbl">Peak (%BW)</span>
              <strong class="mono">${Math.round((bestPeak / bw) * 100)}%</strong>
            </div>
          </div>
          <div class="spec-tile-sub">${esc(protoMeta.scienceNote)}</div>
        </div>
        <div style="display:flex;gap:8px;">
          <button type="button" class="btn btn-secondary" data-action="hb-reset-session">Restart</button>
          <button type="button" class="btn btn-primary" style="flex:1;" data-action="hb-save-session">
            Save Finger Session ✓
          </button>
        </div>
      </div>
    `;
  }

  const cur = hbSession.intervals[hbSession.currentIndex] || hbSession.intervals[0];
  const now = Date.now();
  const remMs = hbSession.phaseEndTime ? Math.max(0, hbSession.phaseEndTime - now) : cur.hangSec * 1000;
  const timerStr =
    hbSession.phase === 'hanging'
      ? `${(remMs / 1000).toFixed(1)}s`
      : hbSession.phase === 'resting' || hbSession.phase === 'prep'
      ? `${Math.ceil(remMs / 1000)}s`
      : `${cur.hangSec}s`;

  const phaseLabel =
    hbSession.phase === 'hanging'
      ? `● PULL · ${cur.blockLabel}`
      : hbSession.phase === 'resting'
      ? `⏳ REST · Next: ${cur.blockLabel}`
      : hbSession.phase === 'prep'
      ? `⏱ GET SET · ${cur.blockLabel}`
      : `READY · ${cur.blockLabel}`;

  const meterMaxKg = Math.max(bw * 1.15, cur.targetKg * 1.45, 50);
  const zoneLeftPct = Math.min(92, Math.max(0, (cur.minKg / meterMaxKg) * 100));
  const zoneRightPct = cur.uncappedTop
    ? 100
    : Math.min(100, Math.max(zoneLeftPct + 4, (cur.maxKg / meterMaxKg) * 100));
  const curPct = Math.min(100, Math.max(0, ((Number(mb.currentKg) || 0) / meterMaxKg) * 100));
  const inZone =
    isBleLive &&
    mb.currentKg >= cur.minKg &&
    (cur.uncappedTop || mb.currentKg <= cur.maxKg + 2);
  const overZone = isBleLive && !cur.uncappedTop && mb.currentKg > cur.maxKg + 5;

  const targetBandStr = cur.uncappedTop
    ? `≥${toU(cur.minKg)} ${unit} (MAX)`
    : `${toU(cur.minKg)}–${toU(cur.maxKg)} ${unit}`;

  const triggerThresholdKg = Math.max(7, Math.round(cur.minKg * 0.55));
  const zoneHint = isBleLive
    ? hbSession.phase === 'resting'
      ? 'Shake out fingers & breathe · next pull auto-arms after rest'
      : hbSession.phase === 'hanging'
      ? overZone
        ? 'Ease off slightly ↓ — keep hold submaximal!'
        : inZone
        ? '✓ Locked in green target zone — hold steady!'
        : 'Pull slightly harder ↑ into green zone'
      : `Pull past ${toU(triggerThresholdKg)} ${unit} on Beastmaker to auto-start ${cur.hangSec}s timer`
    : hbSession.autoTimerMode
    ? 'Audio chimes active (3–2–1 ticks + start/release tones)'
    : 'Tap Start Auto-Timer below (or connect Motherboard BLE above)';

  const isRunningAuto =
    hbSession.phase === 'prep' ||
    hbSession.phase === 'hanging' ||
    (hbSession.phase === 'resting' && (hbSession.autoTimerMode || isBleLive));

  const collagenLine = !collagen.ready && collagen.hoursRemaining > 0
    ? `⏳ Collagen refractory: ~${collagen.hoursRemaining}h left of 6h window · ${hbSession.reason}`
    : `✓ ~${hbSession.estimatedMin} min total · ${hbSession.reason}`;

  return `
    <div class="sheet-section" style="gap:11px;">
      ${bleBarHtml}
      ${protoTabsHtml}
      <div class="spec-tile-sub" style="margin-top:-3px;">${esc(collagenLine)}</div>

      <div id="hb-gauge-card" class="hb-gauge-card ${
        hbSession.phase === 'hanging' ? (inZone ? 'is-in-zone' : 'is-hanging') : hbSession.phase === 'resting' ? 'is-resting' : ''
      }">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
          <span id="hb-phase-pill" class="deck-status-pill ${hbSession.phase === 'resting' ? '' : 'is-warn'}">${esc(
            phaseLabel
          )}</span>
          <span id="hb-timer-val" class="hb-timer-big mono">${esc(timerStr)}</span>
        </div>

        <div>
          <strong style="font-size:0.92rem;display:block;">${esc(cur.gripLabel)}</strong>
          <div class="spec-tile-sub">${esc(cur.cue)}</div>
        </div>

        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;">
          <div>
            <span class="spec-tile-lbl">${isBleLive ? 'Live Motherboard Force' : 'Target Pull Force'}</span>
            <div style="display:flex;align-items:baseline;gap:6px;">
              <strong id="hb-force-val" class="mono" style="font-size:1.45rem;">${
                isBleLive
                  ? `${toU(mb.currentKg)} ${unit} (${Math.round((mb.currentKg / bw) * 100)}% BW)`
                  : `${toU(cur.targetKg)} ${unit} (${Math.round((cur.targetKg / bw) * 100)}% BW)`
              }</strong>
            </div>
            <div class="spec-tile-sub mono">Target: ${toU(cur.targetKg)} ${unit} (${esc(targetBandStr)})</div>
          </div>
          <div style="display:flex;gap:6px;align-items:center;">
            <button type="button" class="btn btn-secondary btn-sm mono" style="padding:6px 11px;" data-action="hb-nudge-target" data-dir="-1" title="Lower target">−</button>
            <button type="button" class="btn btn-secondary btn-sm mono" style="padding:6px 11px;" data-action="hb-nudge-target" data-dir="1" title="Raise target">+</button>
          </div>
        </div>

        <div>
          <div class="hb-meter-track">
            <div class="hb-meter-zone" style="left:${zoneLeftPct.toFixed(1)}%;width:${(
              zoneRightPct - zoneLeftPct
            ).toFixed(1)}%;"></div>
            <div id="hb-meter-fill" class="hb-meter-fill ${
              inZone ? 'is-in-zone' : overZone ? 'is-over-zone' : ''
            }" style="width:${isBleLive ? curPct.toFixed(1) : '0'}%;"></div>
          </div>
          <div id="hb-zone-hint" class="spec-tile-sub" style="margin-top:4px;">${esc(zoneHint)}</div>
        </div>

        ${
          isBleLive && cur.hand === 'both'
            ? `
              <div>
                <div style="display:flex;justify-content:space-between;font-size:0.7rem;" class="mono spec-tile-sub">
                  <span id="hb-lr-text">L ${mb.leftPct}% · R ${100 - mb.leftPct}%</span>
                  <span>Left / Right Balance</span>
                </div>
                <div class="hb-lr-bar" style="margin-top:3px;">
                  <div id="hb-lr-left-fill" class="hb-lr-left" style="width:${mb.leftPct}%;"></div>
                </div>
              </div>
            `
            : ''
        }
      </div>

      <div style="display:flex;gap:8px;flex-wrap:wrap;">
        ${
          isRunningAuto
            ? `<button type="button" class="btn btn-secondary" style="flex:1;" data-action="hb-pause-auto">Pause</button>`
            : `<button type="button" class="btn btn-primary" style="flex:1;" data-action="hb-start-auto">
                ${isBleLive ? '▶ Start Timer (or Pull Board)' : '▶ Start Auto-Guided Timer'}
              </button>`
        }
        <button type="button" class="btn btn-secondary" data-action="hb-skip-step">
          ${hbSession.phase === 'resting' ? 'Skip Rest →' : 'Skip →'}
        </button>
        ${
          doneWork.length >= 1
            ? `<button type="button" class="btn btn-secondary" data-action="hb-save-session">Save (${doneWork.length})</button>`
            : ''
        }
      </div>

      <div class="hb-step-dots">
        ${hbSession.intervals
          .map((it, idx) => {
            const cls = it.done ? 'is-done' : idx === hbSession.currentIndex ? 'is-active' : '';
            return `<span class="hb-step-dot mono ${cls}">${it.done ? '✓ ' : ''}${esc(
              it.blockLabel
            )}</span>`;
          })
          .join('')}
      </div>

      <div class="spec-tile-sub mono" style="display:flex;justify-content:space-between;flex-wrap:wrap;gap:6px;">
        <span>20mm MVC: 2H ${toU(ft.mvc2Hand20mmKg)}${unit} · L ${toU(ft.mvcLeft20mmKg)}${unit} / R ${toU(
          ft.mvcRight20mmKg
        )}${unit}</span>
        <span>Sessions: ${ft.totalSessions || 0}</span>
      </div>
    </div>
  `;
}



