/**
 * Weights — Overhauled Clean UI Renderers
 * Plain-English + German gym stickers + Inline Machine Diagrams + 1-Tap Rep Logging
 */

import { MATRIX_CATALOG } from './matrix-catalog.js';
import {
  GYM_MACHINES,
  getMachineById,
  getEffectivePos,
  getEffectiveFloorDims,
  getEffectiveMachineSpec,
  buildFloorDiffSummary,
  getZoneInfo,
  renderFloorPlanSvg,
} from './floor.js';
import {
  GOAL_PROFILES,
  CARDIO_PROFILES,
  FOCUS_AREAS,
  PAIN_LOCATIONS,
  MESOCYCLE_WEEKS,
  STANDARD_MESO_WEEKS,
  getMesocyclePhase,
  computeRelativePullInfo,
  getHrBand,
  getStepLabel,
  buildRepChoices,
  formatLoad,
  formatRepRange,
  formatDurationShort,
  formatRelativeDays,
} from './science.js';
import {
  SPLIT_TEMPLATES,
  getActiveStep,
  getCurrentSetInfo,
  getLocalDateKey,
  isPeerSnapshotActiveToday,
} from './planner.js';
import {
  getMachineGuide,
  diagnoseMachineIssue,
  renderFormDiagramSvg,
} from './form-coach.js';
import { WEARABLE_PRESETS, GOOGLE_HEALTH_SCOPE_LIST } from './wearable.js';
import { formatRoomCode } from './sync.js';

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

export function renderLiveHrStrip(wearableSnap, hrBand = null) {
  const isLive = wearableSnap.status === 'connected' || wearableSnap.status === 'simulating';
  if (!isLive) return '';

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
      return `<button type="button" class="${cls}" data-action="jump-step" data-index="${idx}" aria-label="Step ${idx + 1}: ${esc(
        m?.shortName || ''
      )}" title="${idx + 1}. ${esc(m?.name || '')}"></button>`;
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

export function renderHeaderHrPill(wearableSnap) {
  const isLive = wearableSnap?.status === 'connected' || wearableSnap?.status === 'simulating';
  if (!isLive) return '';
  return `
    <button type="button" class="deck-hr-pill" data-action="open-wearable-modal" aria-label="Heart Rate Sensor">
      ♥ ${wearableSnap.bpm ?? '--'} bpm
    </button>
  `;
}

export function renderCoachStage(state, session, timerSnap, wearableSnap, onboardingDraft = null) {
  if (state?.athlete?.onboarded === false) {
    return renderOnboardingStage(state, onboardingDraft);
  }
  if (!session) return '';

  if (session.phase === 'briefing') {
    return renderBriefingStage(state, session, wearableSnap);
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
    goal: 'body_focus',
    focusAreas: ['glutes', 'core'],
    cardioGoal: 'cardio_health',
    daysPerWeek: 3,
    targetMinutes: 45,
    experience: 'moderate',
  };

  const hasGhCreds = Boolean(state.wearable?.googleHealthClientId);
  const ghAuth = state.wearable?.googleHealthAuth;
  const isGhConnected = Boolean(ghAuth?.refreshToken || (ghAuth?.accessToken && Number(ghAuth.expiresAt) > Date.now()));
  const ps = state.partnerSync || {};
  const isRoomPaired = Boolean(ps.enabled && ps.roomCode);
  const linkedPartner = ps.peerName || '';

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
          <span class="mono" style="color:var(--text-secondary);">~20 sec</span>
        </div>

        <div>
          <h2 class="deck-station-title">Build Your Custom Plan</h2>
          <div class="deck-station-sub">Set your goals and profile so weights, exercises, and recovery adapt to you.</div>
        </div>

        ${
          hasGhCreds || isRoomPaired
            ? `<div class="deck-station-cue is-adapted">
                ${hasGhCreds && !isGhConnected ? '✓ Google Health OAuth ready · ' : ''}${
                isRoomPaired
                  ? `👥 Auto-sync paired${linkedPartner ? ` with ${esc(linkedPartner)}` : ''}`
                  : 'Tap below to personalize your workouts'
              }
              </div>`
            : ''
        }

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
          <span class="sheet-label">Primary Goal</span>
          <div class="option-grid-2">
            ${Object.values(GOAL_PROFILES)
              .map(
                (g) => `
                <button type="button" class="option-card ${d.goal === g.id ? 'is-selected' : ''}" data-action="onboard-set-goal" data-goal="${g.id}">
                  <strong>${esc(g.short)}</strong>
                  <span>${esc(g.tagline)}</span>
                </button>`
              )
              .join('')}
          </div>
        </div>

        <div class="sheet-section" style="gap:6px;">
          <span class="sheet-label">Priority Areas</span>
          <div class="pill-row">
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

function renderBriefingStage(state, session) {
  const athlete = state.athlete;
  const unit = state.settings.unit;
  const meso = getMesocyclePhase(session.mesoWeek || athlete.mesocycle?.week || 1, athlete.goal);
  const rd = session.readiness;
  const isWarn = rd.tier !== 'prime' && rd.tier !== 'ready';
  const ghAuth = state.wearable?.googleHealthAuth;
  const isGhSynced = Boolean(ghAuth?.refreshToken || (ghAuth?.accessToken && Number(ghAuth.expiresAt) > Date.now()));
  const hasGhCredsOnly = !isGhSynced && Boolean(state.wearable?.googleHealthClientId);

  const statusText = isGhSynced ? `Google Health Synced · ${rd.label}` : `${rd.label}${rd.summary ? ` · ${rd.summary}` : ''}`;
  const phaseLabel =
    athlete.goal === 'max_strength'
      ? `${meso.name} (W${meso.week}/8)`
      : `${GOAL_PROFILES[athlete.goal]?.short || 'Plan'} · ${meso.name}`;

  const subParts = [];
  if (session.feedbackNote) {
    subParts.push(`Adjusted: ${session.feedbackNote}`);
  } else {
    if (isGhSynced && rd.summary) subParts.push(rd.summary);
    subParts.push(session.splitReason || phaseLabel);
    if (isGhSynced) subParts.push(phaseLabel);
  }

  const hasStartedProgress =
    Boolean(session.startedAt) &&
    session.steps.some((st) => st.done || (Array.isArray(st.sets) && st.sets.some((s) => s.done)));

  const rowsHtml = session.steps
    .map((st, idx) => {
      const m = getEffectiveMachineSpec(getMachineById(st.stationId), state.floorOverrides);
      let rxRight = '';
      if (st.done) {
        rxRight = '✓ Done';
      } else if (st.type === 'warmup') {
        rxRight = `${Math.round(st.durationSec / 60)}m warm-up`;
      } else if (st.type === 'cardio') {
        const isVo2 = String(st.protocol || '').startsWith('vo2');
        rxRight = `${Math.round(st.durationSec / 60)}m ${isVo2 ? 'VO₂' : 'Zone 2'}`;
      } else {
        const work = st.sets.filter((s) => s.kind === 'work');
        const fw = work[0] || {};
        const repStr = formatRepRange(fw.repMin, fw.repMax, fw.targetReps);
        const loadTxt =
          m?.loadType === 'bodyweight' ? 'BW' : formatLoad(m, fw.weightKg || 0, unit).primary;
        rxRight = `${work.length} × ${repStr} · ${loadTxt}`;
      }

      return `
        <button type="button" class="deck-set-row ${st.done ? 'is-done' : ''}" data-action="open-form-modal-for" data-machine-id="${esc(
          st.stationId
        )}" data-step-index="${idx}">
          <span class="deck-set-left">
            <span class="deck-set-title">${idx + 1}. ${esc(compactStationName(m))}</span>
          </span>
          <span class="deck-set-right ${st.done ? 'is-done' : ''}">${esc(rxRight)}</span>
        </button>
      `;
    })
    .join('');

  const ps = state.partnerSync || {};
  const todayKey = getLocalDateKey();
  const isSoloToday = ps.soloDateKey === todayKey;
  const isLivePaired = isPeerSnapshotActiveToday(ps.lastPeerSnapshot, state);

  let footHtml = '';
  if (ps.enabled && ps.roomCode) {
    if (isSoloToday) {
      footHtml = `
        <div class="deck-card-foot">
          <button type="button" class="deck-foot-link" data-action="open-partner-modal">
            👥 Training solo today
          </button>
          <button type="button" class="deck-foot-link is-walk" data-action="toggle-solo-today">
            Rejoin ${esc(ps.peerName || 'Partner')} →
          </button>
        </div>
      `;
    } else if (isLivePaired) {
      footHtml = `
        <div class="deck-card-foot">
          <button type="button" class="deck-foot-link is-walk" data-action="open-partner-modal">
            👥 Auto-synced with ${esc(ps.peerName || 'Partner')}
          </button>
          <button type="button" class="deck-foot-link" data-action="toggle-solo-today">
            Solo Today
          </button>
        </div>
      `;
    } else {
      footHtml = `
        <div class="deck-card-foot">
          <button type="button" class="deck-foot-link" data-action="open-partner-modal">
            👥 Auto-sync ready${ps.peerName ? ` · ${esc(ps.peerName)}` : ''}
          </button>
          ${
            hasGhCredsOnly
              ? `<button type="button" class="deck-foot-link is-walk" data-action="gh-quick-connect">🔗 Connect Google Health →</button>`
              : `<button type="button" class="deck-foot-link" data-action="open-partner-modal">Status ›</button>`
          }
        </div>
      `;
    }
  } else if (hasGhCredsOnly) {
    footHtml = `
      <div class="deck-card-foot">
        <span class="spec-tile-sub">Google Health OAuth ready</span>
        <button type="button" class="deck-foot-link is-walk" data-action="gh-quick-connect">
          🔗 Connect Google Health →
        </button>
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
    ? `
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
      subHardwareLine = `${machine.gymLabel ? `${machine.gymLabel} · ` : ''}${step.setup}`;
    }
  } else {
    subHardwareLine = `${machine.gymLabel ? `${machine.gymLabel} · ` : ''}${step.setup}`;
  }

  const cueText = step.liveNote || step.cue;
  const cueHtml = cueText
    ? `<div class="deck-station-cue ${step.liveNote ? 'is-adapted' : ''}">${esc(cueText)}</div>`
    : '';

  // Inline Set Checklist inside Station Card
  let setsListHtml = '';
  if (step.type === 'lift') {
    let workCounter = 0;
    setsListHtml = `
      <div class="deck-sets-list">
        ${step.sets
          .map((s, idx) => {
            const isWarm = s.kind === 'warmup';
            if (!isWarm) workCounter += 1;
            const rowTitle = isWarm
              ? `Warm-up${s.warmupTotal > 1 ? ` ${s.warmupIndex}` : ''}`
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
            } else if (isCurrent) {
              rowCls += ' is-active';
              if (!isResting) rightCls += ' is-active';
              rightTxt = isWarm
                ? `${s.targetReps} easy reps`
                : `${formatRepRange(s.repMin, s.repMax, s.targetReps)} reps`;
            } else {
              rightTxt = isWarm
                ? `${s.targetReps} easy reps`
                : `${formatRepRange(s.repMin, s.repMax, s.targetReps)} reps`;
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
        ${renderLiveHrStrip(wearableSnap, band)}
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

  const calibrationHtml = showCalibration
    ? `
      <div class="list-card" style="flex-direction:column;align-items:stretch;gap:7px;">
        <span class="spec-tile-sub" style="font-weight:700;">First time tracking ${esc(
          machine.shortName
        )} — how did Set 1 feel?</span>
        <div class="seg-row">
          <button type="button" class="seg-btn" data-action="calibrate-lift" data-calibrate="easy">Too Light (+2)</button>
          <button type="button" class="seg-btn is-active" data-action="calibrate-lift" data-calibrate="good">Spot On</button>
          <button type="button" class="seg-btn" data-action="calibrate-lift" data-calibrate="hard">Too Heavy (−2)</button>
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
            ? 'Warm-up'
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

    if (isRunningThis) {
      dockHtml = `
        <div class="deck-dock is-resting">
          <div class="deck-rest-row">
            <div>
              <div class="deck-dock-label">${step.type === 'warmup' ? 'Warm-up running' : 'Cardio running'}</div>
              <div class="deck-rest-clock">${formatClock(displaySec)}</div>
            </div>
            <div class="deck-rest-btns">
              <button type="button" class="btn btn-secondary btn-sm mono" data-action="timer-adjust" data-delta="-60">-1m</button>
              <button type="button" class="btn btn-secondary btn-sm mono" data-action="timer-adjust" data-delta="60">+1m</button>
              <button type="button" class="btn btn-primary btn-sm" style="min-height:42px;padding:0 12px;" data-action="complete-timed-step">
                Done →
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
            <span>${step.type === 'warmup' ? 'Ready for warm-up' : 'Ready for cardio'}</span>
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
      const nextSetAfterWarmup = step.sets[info.arrayIndex + 1] || null;
      const nextLoadAfterWarmup = nextSetAfterWarmup
        ? formatLoad(machine, nextSetAfterWarmup.weightKg, unit).primary
        : '';
      dockHtml = `
        <div class="deck-dock">
          <div class="deck-dock-label">
            <span>Warm-up · ${curSet.targetReps} easy reps</span>
            <span>Light speed</span>
          </div>
          <button type="button" class="btn btn-primary cta-giant" data-action="log-reps" data-reps="${curSet.targetReps}">
            Warm-up Done${nextLoadAfterWarmup ? ` · Next ${esc(nextLoadAfterWarmup)}` : ''}
          </button>
        </div>
      `;
    } else {
      const repChoices = buildRepChoices(curSet.repMin, curSet.repMax);
      dockHtml = `
        <div class="deck-dock">
          <div class="deck-dock-label">
            <span>Tap reps completed for Set ${info.workNumber}</span>
            <span>${session.isDeload ? 'Deload · smooth speed' : 'Stop ~1–2 shy of failure'}</span>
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
            Busy / Pain ⋯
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
  const totalSets = liftSteps.reduce(
    (sum, st) => sum + st.sets.filter((s) => s.kind === 'work' && s.done).length,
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
          <div class="deck-station-sub">${totalSets} working sets completed${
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
        </div>
      </div>

      <button type="button" class="btn btn-primary cta-giant" data-action="finish-and-save-session">
        Save Workout &amp; Advance Plan
      </button>
    </section>
  `;
}

// ============================================================================
// Modal Renderers
// ============================================================================

export function renderGoalModalBody(state) {
  const a = state.athlete;
  const curMeso = getMesocyclePhase(a.mesocycle?.week || 1, a.goal);
  const curWeek = curMeso.week;
  const relPull = computeRelativePullInfo(a);
  const displayName = a.name && a.name !== 'You' ? a.name : '';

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
        <span class="sheet-label">Primary Training Goal</span>
        <div class="option-grid-2">
          ${Object.values(GOAL_PROFILES)
            .map(
              (g) => `
              <button type="button" class="option-card ${a.goal === g.id ? 'is-selected' : ''}" data-action="set-athlete-goal" data-goal="${g.id}">
                <strong>${esc(g.short)}</strong>
                <span>${esc(g.tagline)}</span>
              </button>`
            )
            .join('')}
        </div>
      </div>

      ${
        a.goal === 'max_strength'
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
        </div>
      `
      }

      <div class="sheet-section">
        <span class="sheet-label">Priority Body Areas</span>
        <div class="pill-row">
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
          editPins ? 'Tap or drag any pin · Pick Matrix model below' : 'Sec 1 & Middle Section Matrix models verified · Sec 3 preview'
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
                <div class="spec-tile-sub">${esc(m?.gymLabel || '')} · ${esc(spec)}</div>
              </div>
              <span class="chip ${st.done ? 'is-prime' : ''}">${st.done ? 'Done' : isCur ? 'Now' : 'Go'}</span>
            </button>
          `;
        })
        .join('')}
    </div>

    ${
      state.history.length
        ? `
      <div class="sheet-section">
        <span class="sheet-label">Recent Workouts</span>
        ${state.history
          .slice(0, 4)
          .map((h) => {
            const isUploaded = Boolean(state.wearable?.uploadedSessionIds?.[h.id]);
            const canPush = Boolean(
              state.wearable?.googleHealthAuth?.accessToken || state.wearable?.googleHealthAuth?.refreshToken
            );
            return `
            <div class="list-card">
              <div>
                <strong style="font-size:0.84rem;">${esc(h.splitName)}</strong>
                <div class="spec-tile-sub">${formatRelativeDays(h.date)} · ${esc(h.mesoName || `W${h.mesoWeek}`)} · ${h.totalSets} sets · ${h.durationMin}m${
              h.avgBpm ? ` · ♥ ${h.avgBpm}` : ''
            }</div>
              </div>
              ${
                isUploaded
                  ? `<span class="chip is-prime" title="Logged to Google Health">✓ Health</span>`
                  : canPush
                  ? `<button type="button" class="btn btn-secondary btn-sm" data-action="gh-push-session" data-session-id="${esc(h.id)}">Push</button>`
                  : ''
              }
            </div>`;
          })
          .join('')}
      </div>
    `
        : ''
    }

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

  const sleepSub = gh?.sleep
    ? `${gh.sleep.efficiencyPct ? `${gh.sleep.efficiencyPct}% eff · ` : ''}${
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
          <span class="spec-tile-sub">RHR · HRV</span>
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
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;">
          <div>
            <span class="sheet-label">Google Health API v4 · Two-Way Sync</span>
            <div class="spec-tile-sub">
              ${
                isGhConnected
                  ? `${hasRefresh ? 'PKCE Auto-Refresh Active' : 'Connected (1h token)'}${
                      gh?.syncedAt ? ` · Synced ${formatRelativeDays(gh.syncedAt)}` : ''
                    }`
                  : 'Sync Sleep, 28d RHR/HRV, Activity/AZM/VO₂ & write workouts back'
              }
            </div>
          </div>
          <span class="chip ${isGhConnected ? 'is-prime' : ''}">${
            hasRefresh ? 'Auto-Sync' : isGhConnected ? 'Connected' : 'Not Linked'
          }</span>
        </div>

        ${
          isGhConnected
            ? `
          <div class="pill-row">
            <button type="button" class="btn btn-primary btn-sm" data-action="gh-sync-now">Sync Now</button>
            <button type="button" class="seg-btn ${autoWrite ? 'is-active' : ''}" data-action="gh-toggle-autowrite">
              Auto-Push Workouts: ${autoWrite ? 'On' : 'Off'}
            </button>
            <button type="button" class="btn btn-secondary btn-sm" data-action="gh-disconnect">Disconnect</button>
          </div>
        `
            : ''
        }

        ${
          hasGhCreds
            ? `<button type="button" class="btn btn-secondary btn-sm" data-action="share-device-invite">
                📲 Share Setup &amp; Google Health Link for 2nd Phone ↗
              </button>`
            : ''
        }

        ${ghGridHtml}

        <details class="list-card" style="flex-direction:column;align-items:stretch;gap:8px;" ${isGhConnected ? '' : 'open'}>
          <summary style="cursor:pointer;font-size:0.82rem;font-weight:700;">
            ${isGhConnected ? 'OAuth Credentials & Setup Checklist' : '3-Min Google Cloud PKCE Setup Checklist'}
          </summary>

          <ol class="setup-steps" style="margin-top:6px;">
            <li>In <strong>Google Cloud Console → APIs &amp; Services → Library</strong>, enable <strong>Google Health API</strong>.</li>
            <li>
              In <strong>Google Auth Platform → Audience / Data Access</strong>, add these 4 scopes &amp; add each user's Gmail under <strong>Test Users</strong> (keep Publishing status in <strong>Testing</strong> mode):
              <div style="margin-top:4px;display:flex;align-items:center;gap:6px;flex-wrap:wrap;">
                <code class="mono" style="font-size:0.68rem;opacity:0.85;">sleep.readonly · activity_and_fitness (read+write) · health_metrics.readonly</code>
                <button type="button" class="btn btn-secondary btn-sm" style="padding:3px 8px;font-size:0.7rem;" data-action="gh-copy-scopes">Copy 4 Scopes</button>
              </div>
            </li>
            <li>
              In <strong>Credentials → Create OAuth client ID → Web application</strong>, add Authorized Redirect URI:
              <div style="margin-top:4px;display:flex;align-items:center;gap:6px;flex-wrap:wrap;">
                <code class="mono" style="font-size:0.7rem;word-break:break-all;">${esc(redirectUri)}</code>
                <button type="button" class="btn btn-secondary btn-sm" style="padding:3px 8px;font-size:0.7rem;" data-action="gh-copy-redirect">Copy URI</button>
              </div>
            </li>
          </ol>

          <form id="google-health-form" style="display:flex;flex-direction:column;gap:8px;margin-top:4px;">
            <div class="field">
              <label for="gh-client-id">OAuth Client ID (or paste downloaded Google JSON here)</label>
              <input id="gh-client-id" name="clientId" class="field-input mono" type="text" placeholder="...apps.googleusercontent.com or paste {&quot;web&quot;:...}" value="${esc(state.wearable.googleHealthClientId || '')}" />
            </div>
            <div class="field">
              <label for="gh-client-secret">Client Secret (enables permanent PKCE offline refresh)</label>
              <input id="gh-client-secret" name="clientSecret" class="field-input mono" type="password" autocomplete="off" placeholder="GOCSPX-... (auto-filled if you paste JSON above)" value="${esc(state.wearable.googleHealthClientSecret || '')}" />
            </div>
            <button type="submit" class="btn btn-primary btn-sm">
              ${isGhConnected ? 'Reconnect / Refresh Consent' : 'Connect Google Health (PKCE)'}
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

  const stationSelectHtml = `
    <select id="form-station-select" class="field-input" style="height:38px;font-size:0.83rem;">
      ${GYM_MACHINES.map(
        (m) =>
          `<option value="${m.id}" ${m.id === machine.id ? 'selected' : ''}>${esc(m.name)} (${esc(m.gymLabel || '')})</option>`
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
          <strong style="font-size:0.88rem;">${esc(machine.name)} · ${esc(zone?.label || 'Gym Floor')}</strong>
          <div class="spec-tile-sub">${esc(machine.matrixCode || '')}${machine.gymLabel ? ` · ${esc(machine.gymLabel)}` : ''} · (${pos.x}m, ${pos.y}m)</div>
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
    return `
      <div class="sheet-section" style="gap:12px;">
        ${tabsHtml}
        ${stationSelectHtml}

        <div class="form-diagram-box">
          ${renderFormDiagramSvg(machine)}
        </div>

        <div class="cue-line is-adapted">
          <span><strong>Seat &amp; Pivot:</strong> ${esc(guide.pivot)}</span>
        </div>

        <div class="list-card" style="flex-direction:column;align-items:flex-start;gap:6px;">
          <span class="sheet-label">Step-by-Step Setup</span>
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

        <div class="option-grid-2">
          ${
            canSwapInBriefing
              ? `<button type="button" class="btn btn-secondary" data-action="briefing-swap-step" data-index="${formUi.stepIndex}">Swap Exercise ↻</button>`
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
  const goal = GOAL_PROFILES[a.goal] || GOAL_PROFILES.max_strength;
  const meso = getMesocyclePhase(a.mesocycle?.week || 1, a.goal);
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

  const ps = state.partnerSync || {};
  const isPairedRoom = Boolean(ps.enabled && ps.roomCode);
  const isLiveToday = isPeerSnapshotActiveToday(ps.lastPeerSnapshot, state);
  const namePrefix = a.name && a.name !== 'You' ? `${a.name} · ` : '';
  const progSub = `${namePrefix}${goal.short} · W${meso.week}/${meso.totalWeeks || 8} · ${a.bodyweightKg || 70} kg`;
  const partnerSub = isLiveToday
    ? `Live synced with ${ps.peerName || 'Partner'} · Side-by-side plan active`
    : isPairedRoom
    ? `Auto-sync paired${ps.peerName ? ` (${ps.peerName})` : ''} · Syncs automatically at gym`
    : 'Pair phones once — shared workouts sync automatically';

  return `
    <div class="sheet-section" style="gap:14px;">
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
              <span class="settings-menu-title">Partner Auto-Sync</span>
              <span class="settings-menu-sub ${isPairedRoom ? 'is-good' : ''}">${esc(partnerSub)}</span>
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
              <span class="settings-menu-sub">20 Matrix stations · Pin layout &amp; Studio</span>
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
        <button type="button" class="btn btn-danger btn-sm" style="margin-top:4px;align-self:flex-start;" data-action="reset-all">
          Reset All Data
        </button>
      </div>
    </div>
  `;
}

/**
 * Customize Today ("Tweak") Sheet — keeps Arrive screen clean while giving 1-tap session control
 */
export function renderTweakModalBody(state, session) {
  const curDur = session?.durationTargetMin || state.athlete.targetMinutes || 45;
  const curSplit = session?.splitId || 'upper_push_pull';
  const liftCount = (session?.steps || []).filter((s) => s.type === 'lift').length;
  const ps = state.partnerSync || {};
  const isPairedRoom = Boolean(ps.enabled && ps.roomCode);
  const isSoloToday = ps.soloDateKey === getLocalDateKey();
  const isLiveToday = isPeerSnapshotActiveToday(ps.lastPeerSnapshot, state);

  return `
    <div class="sheet-section" style="gap:14px;">
      <div class="sheet-section">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;">
          <span class="sheet-label">Session Duration</span>
          <div style="display:flex;gap:6px;">
            ${
              isPairedRoom
                ? `<button type="button" class="seg-btn ${!isSoloToday ? 'is-active' : ''}" style="padding:5px 10px;" data-action="toggle-solo-today">
                    👥 ${isSoloToday ? 'Solo Today' : isLiveToday ? `Synced (${esc(ps.peerName || 'Partner')})` : 'Auto-Sync On'}
                  </button>`
                : `<button type="button" class="seg-btn" style="padding:5px 10px;" data-action="open-partner-modal">
                    👥 Pair Partner's Phone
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
          ${Object.values(SPLIT_TEMPLATES)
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
      </div>

      <button type="button" class="btn btn-primary" style="width:100%;" data-action="close-modal">Done</button>
    </div>
  `;
}

/**
 * Partner Auto-Sync Sheet — 1-time pairing; each person plans on their own phone and shared floor routes sync automatically
 */
export function renderPartnerModalBody(state, session) {
  const a = state.athlete;
  const ps = state.partnerSync || {};
  const myName = a.name && a.name !== 'You' ? a.name : '';
  const roomCode = formatRoomCode(ps.roomCode || '');
  const isPaired = Boolean(ps.enabled && roomCode);
  const isSoloToday = ps.soloDateKey === getLocalDateKey();
  const isLiveToday = isPeerSnapshotActiveToday(ps.lastPeerSnapshot, state);
  const hasGhCreds = Boolean(state.wearable?.googleHealthClientId);
  const peerLabel = ps.peerName || 'Partner';

  const pairedStepsHtml =
    isLiveToday && session?.steps?.some((s) => s.partner)
      ? `
      <div class="sheet-section" style="gap:5px;margin-top:4px;">
        <span class="sheet-label">Live Co-Routed Floor Plan (You ↔ ${esc(peerLabel)})</span>
        ${session.steps
          .map((st, idx) => {
            const myM = getMachineById(st.stationId);
            const partName = st.partner?.stationName || 'Nearby station';
            const dist = st.partner?.distanceM !== undefined ? ` · ${Math.round(st.partner.distanceM)}m apart` : '';
            return `
              <div class="list-card" style="padding:7px 10px;">
                <div style="min-width:0;">
                  <strong style="font-size:0.8rem;">${idx + 1}. ${esc(compactStationName(myM))} ↔ ${esc(partName)}</strong>
                  <div class="spec-tile-sub">${esc(peerLabel)}: ${esc(st.partner?.prescription || '')}${esc(dist)}</div>
                </div>
              </div>
            `;
          })
          .join('')}
      </div>
    `
      : '';

  return `
    <div class="sheet-section" style="gap:14px;">
      <div class="list-card" style="flex-direction:column;align-items:stretch;gap:8px;">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
          <div>
            <span class="sheet-label">Automatic Shared Plan Status</span>
            <div class="spec-tile-sub" style="margin-top:3px;">
              ${
                isLiveToday
                  ? `● Synced live with <strong>${esc(peerLabel)}</strong> (${esc(ps.lastPeerSnapshot?.splitName || 'Workout')}). Each phone uses its own goals &amp; weights while walking side-by-side.`
                  : isPaired && isSoloToday
                  ? `Paused for today — training solo. Resumes automatically next session.`
                  : isPaired
                  ? `● Paired${ps.peerName ? ` with <strong>${esc(ps.peerName)}</strong>` : ''} · Listening automatically. When you both open the app at the gym, your individual workouts align side-by-side.`
                  : `Each person plans &amp; tracks their own workout on their own phone. Pair once below so your phones coordinate nearby stations automatically.`
              }
            </div>
          </div>
        </div>

        ${
          isPaired
            ? `
            <div style="display:flex;gap:8px;flex-wrap:wrap;">
              <button type="button" class="btn ${isSoloToday ? 'btn-primary' : 'btn-secondary'} btn-sm" data-action="toggle-solo-today">
                ${isSoloToday ? `Rejoin ${esc(peerLabel)} Today` : 'Train Solo Today'}
              </button>
              <button type="button" class="btn btn-secondary btn-sm" data-action="unpair-partner-sync">
                Pause Auto-Sync
              </button>
            </div>
            ${pairedStepsHtml}
          `
            : ''
        }
      </div>

      <div class="list-card" style="flex-direction:column;align-items:stretch;gap:9px;">
        <div>
          <span class="sheet-label">1-Time Phone Pairing</span>
          <div class="spec-tile-sub" style="margin-top:3px;">
            Send a 1-time invite link to your partner's phone${
              hasGhCreds
                ? ' (also pre-fills your Google Health OAuth Client ID/Secret so she connects her Gmail in 1 tap)'
                : ''
            }, or enter the same Room Code on both phones once.
          </div>
        </div>

        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;padding:9px 11px;border-radius:11px;background:var(--surface-2);border:1px solid var(--border);">
          <div>
            <span class="spec-tile-sub" style="display:block;font-size:0.68rem;text-transform:uppercase;letter-spacing:0.05em;">Room Code</span>
            <strong class="mono" style="font-size:1.08rem;letter-spacing:0.06em;">${esc(roomCode)}</strong>
          </div>
          <div style="display:flex;gap:6px;">
            <button type="button" class="btn btn-secondary btn-sm" data-action="copy-room-code">Copy</button>
            ${
              !isPaired
                ? `<button type="button" class="btn btn-primary btn-sm" data-action="enable-partner-sync">Enable</button>`
                : ''
            }
          </div>
        </div>

        <button type="button" class="btn btn-primary" data-action="share-device-invite">
          📲 Send 1-Time Setup &amp; Pairing Invite ↗
        </button>

        <form id="join-room-form" style="display:flex;gap:8px;margin-top:2px;">
          <input id="in-join-room-code" name="roomCode" class="field-input mono" type="text" placeholder="Or enter partner's code (e.g. ABCD-EFGH)" autocomplete="off" style="text-transform:uppercase;" />
          <button type="submit" class="btn btn-secondary btn-sm" style="flex-shrink:0;">Pair Code</button>
        </form>
      </div>

      <form id="partner-name-form" style="display:flex;gap:8px;align-items:flex-end;">
        <div class="field" style="flex:1;">
          <label for="pf-my-name">Your First Name (shown on partner's phone)</label>
          <input id="pf-my-name" name="myName" class="field-input" type="text" placeholder="e.g. Stefan" value="${esc(myName)}" />
        </div>
        <button type="submit" class="btn btn-secondary btn-sm" style="height:40px;">Save Name</button>
      </form>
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

  return `
    <div class="sheet-section" style="gap:12px;">
      <span class="spec-tile-sub">Current station: <strong>${esc(machine.name)}</strong></span>

      <div class="settings-menu-group">
        ${
          isLift
            ? `
          <button type="button" class="settings-menu-row" data-action="machine-busy">
            <span class="settings-menu-left">
              <span class="settings-menu-title">Machine is busy — reroute me</span>
              <span class="settings-menu-sub">Swaps to nearest open equivalent on the floor</span>
            </span>
            <span class="settings-menu-chev">›</span>
          </button>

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
  `;
}

