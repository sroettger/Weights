/**
 * Weights — Beastmaker 2000 + Griptonite Motherboard Morning Finger Coach
 *
 * Evidence base:
 *  - Gilmore, Klimek, Abrahamsson & Baar (2024, Sports Med Open, PMC11576708):
 *    Combining frequent ~10-min submaximal (~40–50% MVC, feet-on-floor) isometric hangs with
 *    ~1×/wk maximal hangs (85–90% MVC) produced additive finger strength gains (+5.8%, d = 0.79).
 *  - Paxton & Baar (2012 / 2017, PMC5371618): Tendon/ligament ERK1/2 collagen-synthesis signaling
 *    saturates within ~5–10 minutes of loading and requires ~6 hours refractory rest.
 *  - Bohm, Mersmann & Arampatzis (2015 / 2020, PMC4532714) & Hermans et al. (2022 RCT, PMC9092147):
 *    High mechanical strain (>=70–85% MVC) drives tendon Young's modulus stiffness & motor-unit recruitment.
 *  - Dr. Tyler Nelson (Camp4): Alternating 1-arm feet-on-floor recruitment pulls eliminate weight-belt
 *    setup, isolate L/R asymmetry, and halve total rest clock time for time-crunched mornings.
 *
 * Hardware protocol:
 *  - Direct Web Bluetooth GATT client for Griptonite Motherboard (Nordic UART 6e400001-... 30 Hz
 *    24-bit signed 3-load-cell stream + factory piecewise calibration 'C' + 'S30' + Green/Orange/Red LEDs).
 */

import { getMesocyclePhase, isClimberAthlete } from './science.js';

export const MOTHERBOARD_BLE = {
  UART_SERVICE: '6e400001-b5a3-f393-e0a9-e50e24dcca9e',
  UART_TX: '6e400002-b5a3-f393-e0a9-e50e24dcca9e',
  UART_RX: '6e400003-b5a3-f393-e0a9-e50e24dcca9e',
  LED_SERVICE: '10ababcd-15e1-28ff-de13-725bea03b127',
  LED_RED: '10ab1524-15e1-28ff-de13-725bea03b127',
  LED_GREEN: '10ab1525-15e1-28ff-de13-725bea03b127',
  BATTERY_SERVICE: '0000180f-0000-1000-8000-00805f9b34fb',
  BATTERY_LEVEL: '00002a19-0000-1000-8000-00805f9b34fb',
  DEVICE_SERVICE: '0000180a-0000-1000-8000-00805f9b34fb',
  PACKET_HEX_LEN: 32,
  SENSOR_COUNT: 3,
};

export const HANGBOARD_PROTOCOLS = {
  submax_daily: {
    id: 'submax_daily',
    shortLabel: 'Tendon 5.5m',
    name: 'Morning Tendon Submax (45%)',
    badge: 'Zero warm-up · Daily / 3–5× wk',
    summary:
      'Feet on floor · 6×10s 4-Finger Half-Crimp + 5×10s Front-3 Drag on BM2000 Side Pockets (20mm inlays) @ 40–45% MVC',
    scienceNote:
      'Stimulates epitenon collagen synthesis & stress-relaxation (Baar 2017; Gilmore et al. 2024) with zero CNS or evening bouldering/gym fatigue.',
    isMax: false,
    estMin: 5.5,
  },
  max_1arm: {
    id: 'max_1arm',
    shortLabel: 'Max 1-Arm 5.5m',
    name: '1-Arm Recruitment Pulls (88%)',
    badge: '1× / wk · Unlimited overload',
    summary:
      'Feet on floor · 2 ramp pairs + 3×5s Left / Right on BM2000 Side Pockets (20mm inlays) @ 88% MVC',
    scienceNote:
      'Alternating L/R 5s overcoming/yielding pulls give each forearm 75s+ PCr recovery in 5.5 min with zero weight belt and L/R balance tracking.',
    isMax: true,
    estMin: 5.5,
  },
  max_2hand: {
    id: 'max_2hand',
    shortLabel: 'Max 2-Hand 6m',
    name: '2-Hand Express Max Hangs (88%)',
    badge: '1× / wk · High strain',
    summary:
      '3 quick ramp pulls + 3×7s on BM2000 Side Pockets (20mm inlays) or Lower 14mm Edges @ 88% 2-hand MVC (90s rest)',
    scienceNote:
      'Hits >=85% MVC strain threshold for tendon Young’s modulus stiffness & motor-unit recruitment (Bohm & Arampatzis; Hermans 2022).',
    isMax: true,
    estMin: 6.0,
  },
  peak_test: {
    id: 'peak_test',
    shortLabel: 'Peak Test 2.5m',
    name: '5s Peak Force Calibration',
    badge: 'Benchmark · Auto-sets % targets',
    summary:
      '2 warm-up pulls + 5s Max 2-Hand, 5s Max Left & 5s Max Right on BM2000 Side Pockets (20mm inlays)',
    scienceNote:
      'Locks in your exact 2-hand and unilateral L/R 20mm MVC (kg & % BW) so both 45% Tendon and 88% Max targets match your real strength.',
    isMax: true,
    estMin: 2.5,
  },
};

function hbRoundHalf(v) {
  return Math.round((Number(v) || 0) * 2) / 2;
}

function hbClamp(v, lo, hi) {
  return Math.max(lo, Math.min(hi, v));
}

export function createDefaultFingerTraining(bodyweightKg = 70) {
  const bw = hbClamp(Number(bodyweightKg) || 70, 40, 150);
  return {
    enabled: true,
    preferredProtocol: 'auto', // 'auto' | 'submax_daily' | 'max_1arm' | 'max_2hand'
    lastMaxVariant: 'max_1arm',
    mvc2Hand20mmKg: hbRoundHalf(bw * 1.12),
    mvcLeft20mmKg: hbRoundHalf(bw * 0.58),
    mvcRight20mmKg: hbRoundHalf(bw * 0.58),
    calibrated2Hand: false,
    calibrated1Arm: false,
    targetOffsetKg: 0,
    streak1Arm: 0,
    streak2Hand: 0,
    lastSubmaxAt: null,
    lastMaxAt: null,
    totalSessions: 0,
    recentLogs: [],
  };
}

export function normalizeFingerTraining(raw, bodyweightKg = 70) {
  const base = createDefaultFingerTraining(bodyweightKg);
  if (!raw || typeof raw !== 'object') return base;
  return {
    ...base,
    ...raw,
    enabled: raw.enabled !== false,
    preferredProtocol: ['auto', 'submax_daily', 'max_1arm', 'max_2hand'].includes(raw.preferredProtocol)
      ? raw.preferredProtocol
      : 'auto',
    lastMaxVariant: raw.lastMaxVariant === 'max_2hand' ? 'max_2hand' : 'max_1arm',
    mvc2Hand20mmKg: hbClamp(hbRoundHalf(raw.mvc2Hand20mmKg || base.mvc2Hand20mmKg), 20, 220),
    mvcLeft20mmKg: hbClamp(hbRoundHalf(raw.mvcLeft20mmKg || base.mvcLeft20mmKg), 10, 130),
    mvcRight20mmKg: hbClamp(hbRoundHalf(raw.mvcRight20mmKg || base.mvcRight20mmKg), 10, 130),
    calibrated2Hand: Boolean(raw.calibrated2Hand),
    calibrated1Arm: Boolean(raw.calibrated1Arm),
    targetOffsetKg: hbClamp(hbRoundHalf(raw.targetOffsetKg || 0), -25, 25),
    streak1Arm: hbClamp(Math.round(Number(raw.streak1Arm) || 0), 0, 3),
    streak2Hand: hbClamp(Math.round(Number(raw.streak2Hand) || 0), 0, 3),
    lastSubmaxAt: Number(raw.lastSubmaxAt) > 0 ? Number(raw.lastSubmaxAt) : null,
    lastMaxAt: Number(raw.lastMaxAt) > 0 ? Number(raw.lastMaxAt) : null,
    totalSessions: Math.max(0, Math.round(Number(raw.totalSessions) || 0)),
    recentLogs: Array.isArray(raw.recentLogs) ? raw.recentLogs.slice(0, 20) : [],
  };
}

export function getCollagenWindowStatus(athlete, now = Date.now()) {
  const ft = normalizeFingerTraining(athlete?.fingerTraining, athlete?.bodyweightKg);
  const lastFingerAt = Math.max(ft.lastSubmaxAt || 0, ft.lastMaxAt || 0, Number(athlete?.recentClimbingAt) || 0);
  if (!lastFingerAt || now < lastFingerAt) {
    return { ready: true, hoursSince: null, hoursRemaining: 0, doneToday: false };
  }
  const hoursSince = (now - lastFingerAt) / 3600000;
  const lastFingerOnly = Math.max(ft.lastSubmaxAt || 0, ft.lastMaxAt || 0);
  const doneToday =
    lastFingerOnly > 0 && new Date(lastFingerOnly).toDateString() === new Date(now).toDateString();
  const hoursRemaining = Math.max(0, 6 - hoursSince);
  return {
    ready: hoursSince >= 6,
    hoursSince: Math.round(hoursSince * 10) / 10,
    hoursRemaining: Math.ceil(hoursRemaining * 10) / 10,
    doneToday,
  };
}

/**
 * Recommend today's optimal morning protocol for a 3×/wk boulderer:
 *  - 1×/week Max Recruitment (`max_1arm` or `max_2hand`) when >=5.5d since last Max session,
 *    not in Deload week (W4/W8), no active finger soreness flag, and no hard bouldering <18h ago.
 *  - Otherwise, 5.5m Daily Tendon Submax (45% MVC, zero warm-up).
 */
export function recommendFingerProtocol(athlete, now = Date.now()) {
  const ft = normalizeFingerTraining(athlete?.fingerTraining, athlete?.bodyweightKg);
  const meso = getMesocyclePhase(athlete?.mesocycle?.week || 1, athlete?.goal || 'max_strength');
  const fingerPainActive =
    athlete?.jointFlags?.fingers && now - Number(athlete.jointFlags.fingers) < 48 * 3600000;
  const climbedLast18h =
    athlete?.recentClimbingAt &&
    now >= Number(athlete.recentClimbingAt) &&
    now - Number(athlete.recentClimbingAt) < 18 * 3600000;
  const daysSinceMax = ft.lastMaxAt ? (now - ft.lastMaxAt) / 86400000 : 99;
  const collagen = getCollagenWindowStatus(athlete, now);

  if (ft.preferredProtocol !== 'auto' && HANGBOARD_PROTOCOLS[ft.preferredProtocol]) {
    return {
      protocolId: ft.preferredProtocol,
      reason: 'Pinned protocol preference',
      collagen,
      isDeload: Boolean(meso.deload),
    };
  }

  if (fingerPainActive) {
    return {
      protocolId: 'submax_daily',
      reason: 'Finger protection active · gentle 40–45% analgesia & collagen hold',
      collagen,
      isDeload: Boolean(meso.deload),
    };
  }

  if (meso.deload) {
    return {
      protocolId: 'submax_daily',
      reason: `${meso.name} deload · submax tendon nourishment only`,
      collagen,
      isDeload: true,
    };
  }

  if (!climbedLast18h && daysSinceMax >= 5.5) {
    const maxId = ft.lastMaxVariant === 'max_2hand' ? 'max_2hand' : 'max_1arm';
    return {
      protocolId: maxId,
      reason:
        ft.lastMaxAt == null
          ? '1×/wk neural peak slot open · 6m Max Recruitment'
          : `${Math.floor(daysSinceMax)}d since last Max pull · 1×/wk peak stimulus ready`,
      collagen,
      isDeload: false,
    };
  }

  return {
    protocolId: 'submax_daily',
    reason: climbedLast18h
      ? 'Bouldered <18h ago · 5.5m submax tendon recovery pulse'
      : '3×/wk bouldering base · 5.5m zero-fatigue tendon pulse (≥6h before climbing/gym)',
    collagen,
    isDeload: false,
  };
}

export function getHangboardOverviewBadge(athlete, now = Date.now()) {
  if (!isClimberAthlete(athlete)) return null;
  const ft = normalizeFingerTraining(athlete?.fingerTraining, athlete?.bodyweightKg);
  if (ft.enabled === false) return null;
  const rec = recommendFingerProtocol(athlete, now);
  if (rec.collagen.doneToday) {
    return {
      label: '✓ Fingers',
      title: 'Morning finger session logged today',
      protocolId: rec.protocolId,
      doneToday: true,
    };
  }
  const isMax = HANGBOARD_PROTOCOLS[rec.protocolId]?.isMax;
  return {
    label: isMax ? '🧗 5.5m Max' : '🧗 5.5m Fingers',
    title: rec.reason,
    protocolId: rec.protocolId,
    doneToday: false,
  };
}

/**
 * Build the complete step-by-step interval sequence for a given protocol.
 */
export function buildHangboardWorkoutPlan(athlete, requestedProtocolId = null, now = Date.now()) {
  const bw = hbClamp(Number(athlete?.bodyweightKg) || 70, 40, 150);
  const ft = normalizeFingerTraining(athlete?.fingerTraining, bw);
  const rec = recommendFingerProtocol(athlete, now);
  const protocolId =
    requestedProtocolId && HANGBOARD_PROTOCOLS[requestedProtocolId]
      ? requestedProtocolId
      : rec.protocolId;
  const proto = HANGBOARD_PROTOCOLS[protocolId];
  const meso = getMesocyclePhase(athlete?.mesocycle?.week || 1, athlete?.goal || 'max_strength');
  const isDeload = Boolean(meso.deload);
  const offset = ft.targetOffsetKg || 0;

  const intervals = [];
  const pushStep = (spec) => {
    const targetKg = Math.max(6, hbRoundHalf(spec.targetKg + offset));
    const bandHalf = spec.bandHalfKg ?? Math.max(2.5, hbRoundHalf(targetKg * 0.08));
    intervals.push({
      index: intervals.length,
      kind: spec.kind, // 'warmup' | 'work' | 'test'
      blockLabel: spec.blockLabel,
      gripLabel: spec.gripLabel,
      edgeMm: spec.edgeMm,
      hand: spec.hand || 'both', // 'both' | 'left' | 'right'
      hangSec: spec.hangSec,
      restSec: spec.restSec,
      targetKg,
      minKg: Math.max(4, hbRoundHalf(targetKg - bandHalf)),
      maxKg: spec.uncappedTop ? 999 : hbRoundHalf(targetKg + bandHalf),
      uncappedTop: Boolean(spec.uncappedTop),
      cue: spec.cue,
      done: false,
      peakKg: null,
      meanKg: null,
      leftPct: null,
    });
  };

  if (protocolId === 'submax_daily') {
    const mvc2 = ft.mvc2Hand20mmKg;
    const hcTarget = hbRoundHalf(mvc2 * 0.45);
    const dragTarget = hbRoundHalf(mvc2 * 0.4);
    for (let r = 1; r <= 6; r += 1) {
      pushStep({
        kind: 'work',
        blockLabel: `Half-Crimp ${r}/6`,
        gripLabel: 'BM2000 Big Side Pockets (20mm Inlays) · 4-Finger Half-Crimp',
        edgeMm: 20,
        hand: 'both',
        hangSec: 10,
        restSec: r === 6 ? 25 : 20,
        targetKg: hcTarget,
        bandHalfKg: Math.max(3, hbRoundHalf(mvc2 * 0.05)),
        cue: 'Feet stay on floor · smooth 45% forearm tension (90° PIP, thumb off, no pump!)',
      });
    }
    for (let r = 1; r <= 5; r += 1) {
      pushStep({
        kind: 'work',
        blockLabel: `Front-3 Drag ${r}/5`,
        gripLabel: 'BM2000 Big Side Pockets (20mm Inlays) · Front 3 Open Drag (Index·Middle·Ring, Pinky OFF)',
        edgeMm: 20,
        hand: 'both',
        hangSec: 10,
        restSec: r === 5 ? 0 : 20,
        targetKg: dragTarget,
        bandHalfKg: Math.max(3, hbRoundHalf(mvc2 * 0.05)),
        cue: 'Feet on floor · Index+Middle+Ring straight PIP, drop Pinky off hold',
      });
    }
  } else if (protocolId === 'max_1arm') {
    const workMult = isDeload ? 0.78 : 0.88;
    const workPairs = isDeload ? 2 : 3;
    const rampMults = [0.55, 0.75];
    rampMults.forEach((mult, idx) => {
      for (const hand of ['left', 'right']) {
        const baseMvc = hand === 'left' ? ft.mvcLeft20mmKg : ft.mvcRight20mmKg;
        const sideLbl = hand === 'left' ? 'Left Side Pocket (20mm Inlay)' : 'Right Side Pocket (20mm Inlay)';
        pushStep({
          kind: 'warmup',
          blockLabel: `Warm-up ${idx + 1}/2 (${hand === 'left' ? 'L' : 'R'})`,
          gripLabel: `BM2000 ${sideLbl} · 4-Finger Half-Crimp`,
          edgeMm: 20,
          hand,
          hangSec: 5,
          restSec: hand === 'left' ? 15 : idx === 0 ? 25 : 35,
          targetKg: baseMvc * mult,
          bandHalfKg: 3,
          cue: 'Feet planted · ramp tension smoothly over 1.5s, engage scapula',
        });
      }
    });
    for (let p = 1; p <= workPairs; p += 1) {
      for (const hand of ['left', 'right']) {
        const baseMvc = hand === 'left' ? ft.mvcLeft20mmKg : ft.mvcRight20mmKg;
        const isVeryLast = p === workPairs && hand === 'right';
        const sideLbl = hand === 'left' ? 'Left Side Pocket (20mm Inlay)' : 'Right Side Pocket (20mm Inlay)';
        pushStep({
          kind: 'work',
          blockLabel: `Set ${p}/${workPairs} · ${hand === 'left' ? 'Left' : 'Right'} Hand`,
          gripLabel: `BM2000 ${sideLbl} · 4-Finger Half-Crimp`,
          edgeMm: 20,
          hand,
          hangSec: 5,
          restSec: isVeryLast ? 0 : hand === 'left' ? 30 : 40,
          targetKg: baseMvc * workMult,
          bandHalfKg: 2.5,
          uncappedTop: false,
          cue: 'Feet on floor · 1s ramp into crisp 5s high-recruitment pull (90° PIP, no jerk)',
        });
      }
    }
  } else if (protocolId === 'max_2hand') {
    const mvc2 = ft.mvc2Hand20mmKg;
    const workMult = isDeload ? 0.78 : 0.88;
    const workSets = isDeload ? 2 : 3;
    const rawTarget = hbRoundHalf(mvc2 * workMult);
    // Without a weight belt, 2-hand downward force caps at 100% BW: if rawTarget >= 0.96*BW, cue BM2000 14mm edge!
    const use14mm = rawTarget >= bw * 0.96;
    const cappedTarget = Math.min(hbRoundHalf(bw * 0.98), rawTarget);

    pushStep({
      kind: 'warmup',
      blockLabel: 'Warm-up 1/3',
      gripLabel: 'BM2000 Top Outer Jugs (35mm) · Easy Open Grip',
      edgeMm: 35,
      hand: 'both',
      hangSec: 10,
      restSec: 25,
      targetKg: Math.min(bw * 0.75, mvc2 * 0.5),
      bandHalfKg: 4,
      cue: 'Feet lightly on floor · depress scapulae & warm finger flexors',
    });
    pushStep({
      kind: 'warmup',
      blockLabel: 'Warm-up 2/3',
      gripLabel: 'BM2000 Big Side Pockets (20mm Inlays) · 4-Finger Half-Crimp',
      edgeMm: 20,
      hand: 'both',
      hangSec: 7,
      restSec: 35,
      targetKg: Math.min(bw * 0.9, mvc2 * 0.7),
      bandHalfKg: 3.5,
      cue: 'Strict 90° PIP half-crimp · thumb relaxed off hold',
    });
    pushStep({
      kind: 'warmup',
      blockLabel: 'Warm-up 3/3',
      gripLabel: use14mm
        ? 'BM2000 Lower Outer 14mm Edges · 4-Finger Half-Crimp'
        : 'BM2000 Big Side Pockets (20mm Inlays) · 4-Finger Half-Crimp',
      edgeMm: use14mm ? 14 : 20,
      hand: 'both',
      hangSec: 5,
      restSec: 45,
      targetKg: cappedTarget * 0.9,
      bandHalfKg: 3,
      cue: '5s neural potentiation pull before working sets',
    });

    for (let s = 1; s <= workSets; s += 1) {
      pushStep({
        kind: 'work',
        blockLabel: `Max Set ${s}/${workSets}`,
        gripLabel: use14mm
          ? 'BM2000 Lower Outer 14mm Edges · 4-Finger Half-Crimp'
          : 'BM2000 Big Side Pockets (20mm Inlays) · 4-Finger Half-Crimp',
        edgeMm: use14mm ? 14 : 20,
        hand: 'both',
        hangSec: 7,
        restSec: s === workSets ? 0 : 90,
        targetKg: cappedTarget,
        bandHalfKg: 2.5,
        cue: use14mm
          ? 'Lower outer 14mm edges keep 88% intensity below 100% BW with zero weight belt!'
          : '20mm inlay side pockets · hold steady inside green target zone for 7s',
      });
    }
  } else {
    // peak_test: 2 warm-ups + 2-hand 20mm + Left 20mm + Right 20mm
    pushStep({
      kind: 'warmup',
      blockLabel: 'Warm-up 1/2',
      gripLabel: 'BM2000 Big Side Pockets (20mm Inlays) · 2-Hand Half-Crimp',
      edgeMm: 20,
      hand: 'both',
      hangSec: 7,
      restSec: 25,
      targetKg: bw * 0.55,
      bandHalfKg: 5,
      cue: 'Easy 55% BW warm-up pull with feet on floor',
    });
    pushStep({
      kind: 'warmup',
      blockLabel: 'Warm-up 2/2',
      gripLabel: 'BM2000 Big Side Pockets (20mm Inlays) · Recruitment Primer',
      edgeMm: 20,
      hand: 'both',
      hangSec: 5,
      restSec: 35,
      targetKg: bw * 0.78,
      bandHalfKg: 5,
      cue: 'Crisp 78% BW recruitment primer before 5s Peak pulls',
    });
    pushStep({
      kind: 'test',
      blockLabel: 'Peak 1/3 · 2-Hand',
      gripLabel: 'BM2000 Big Side Pockets (20mm Inlays) · 2-Hand Max Half-Crimp',
      edgeMm: 20,
      hand: 'both',
      hangSec: 5,
      restSec: 40,
      targetKg: Math.min(bw, ft.mvc2Hand20mmKg),
      bandHalfKg: 4,
      uncappedTop: true,
      cue: 'Smooth 1.5s ramp, then pull MAX for 3.5s (caps at 100% BW without belt)',
    });
    pushStep({
      kind: 'test',
      blockLabel: 'Peak 2/3 · Left Arm',
      gripLabel: 'BM2000 Left Side Pocket (20mm Inlay) · Left Max Half-Crimp',
      edgeMm: 20,
      hand: 'left',
      hangSec: 5,
      restSec: 35,
      targetKg: ft.mvcLeft20mmKg,
      bandHalfKg: 3,
      uncappedTop: true,
      cue: 'Feet planted on floor · ramp 1.5s, pull MAX downward with Left hand!',
    });
    pushStep({
      kind: 'test',
      blockLabel: 'Peak 3/3 · Right Arm',
      gripLabel: 'BM2000 Right Side Pocket (20mm Inlay) · Right Max Half-Crimp',
      edgeMm: 20,
      hand: 'right',
      hangSec: 5,
      restSec: 0,
      targetKg: ft.mvcRight20mmKg,
      bandHalfKg: 3,
      uncappedTop: true,
      cue: 'Feet planted on floor · ramp 1.5s, pull MAX downward with Right hand!',
    });
  }

  const totalSec = intervals.reduce((acc, it) => acc + it.hangSec + it.restSec, 0);

  return {
    id: `hb_${now}`,
    createdAt: now,
    startedAt: null,
    protocolId,
    protocolName: proto.name,
    isMax: proto.isMax,
    isDeload,
    reason: rec.protocolId === protocolId ? rec.reason : proto.summary,
    estimatedSec: totalSec,
    estimatedMin: Math.round((totalSec / 60) * 10) / 10,
    phase: 'armed', // 'armed' | 'prep' | 'hanging' | 'resting' | 'summary'
    autoTimerMode: false,
    currentIndex: 0,
    phaseStartedAt: null,
    phaseEndTime: null,
    phaseDurationSec: 0,
    aboveThresholdSince: null,
    repSamples: [],
    intervals,
    summaryNote: '',
  };
}

/**
 * Finalize a completed (or partially completed >=1 work/test rep) hangboard session:
 *  - Updates personal MVC benchmarks if exceeded or calibrated via `peak_test`
 *  - Advances 3-session tendon step-loading streaks (+1.5 kg 1-arm / +2.5 kg 2-hand)
 *  - Appends a non-interfering `isFingerSession: true` history card for Queue & History + Drive Sync
 */
export function finalizeHangboardWorkout(state, hbSession, now = Date.now()) {
  if (!state?.athlete || !hbSession) return null;
  const bw = hbClamp(Number(state.athlete.bodyweightKg) || 70, 40, 150);
  const ft = normalizeFingerTraining(state.athlete.fingerTraining, bw);
  const doneWork = hbSession.intervals.filter(
    (it) => it.done && (it.kind === 'work' || it.kind === 'test')
  );
  if (!doneWork.length) return null;

  const measuredPeaks = doneWork.map((it) => Number(it.peakKg) || 0).filter((v) => v > 0);
  const measuredMeans = doneWork.map((it) => Number(it.meanKg) || 0).filter((v) => v > 0);
  const peakKg = measuredPeaks.length
    ? hbRoundHalf(Math.max(...measuredPeaks))
    : hbRoundHalf(Math.max(...doneWork.map((it) => it.targetKg)));
  const meanKg = measuredMeans.length
    ? hbRoundHalf(measuredMeans.reduce((a, b) => a + b, 0) / measuredMeans.length)
    : hbRoundHalf(doneWork.reduce((a, b) => a + b.targetKg, 0) / doneWork.length);

  const bothBalances = doneWork
    .filter((it) => it.hand === 'both' && Number.isFinite(it.leftPct))
    .map((it) => it.leftPct);
  const avgLeftPct = bothBalances.length
    ? Math.round(bothBalances.reduce((a, b) => a + b, 0) / bothBalances.length)
    : 50;

  const notes = [];

  if (hbSession.protocolId === 'peak_test') {
    const t2 = doneWork.find((it) => it.hand === 'both' && Number(it.peakKg) > 10);
    const tL = doneWork.find((it) => it.hand === 'left' && Number(it.peakKg) > 8);
    const tR = doneWork.find((it) => it.hand === 'right' && Number(it.peakKg) > 8);
    if (t2) {
      // If athlete lifted off floor at ~100% BW, keep at least max(measured, previous)
      ft.mvc2Hand20mmKg = hbRoundHalf(Math.max(t2.peakKg, t2.peakKg >= bw * 0.97 ? ft.mvc2Hand20mmKg : 0));
      ft.calibrated2Hand = true;
    }
    if (tL) {
      ft.mvcLeft20mmKg = hbRoundHalf(tL.peakKg);
      ft.calibrated1Arm = true;
    }
    if (tR) {
      ft.mvcRight20mmKg = hbRoundHalf(tR.peakKg);
      ft.calibrated1Arm = true;
    }
    notes.push(
      `MVC calibrated · L ${ft.mvcLeft20mmKg} kg / R ${ft.mvcRight20mmKg} kg (${Math.round(
        ((ft.mvcLeft20mmKg + ft.mvcRight20mmKg) / bw) * 100
      )}% BW combined)`
    );
    ft.lastMaxAt = now;
  } else if (hbSession.protocolId === 'max_1arm') {
    ft.lastMaxVariant = 'max_1arm';
    ft.lastMaxAt = now;
    const leftPeaks = doneWork.filter((it) => it.hand === 'left' && it.peakKg > 0).map((it) => it.peakKg);
    const rightPeaks = doneWork.filter((it) => it.hand === 'right' && it.peakKg > 0).map((it) => it.peakKg);
    if (leftPeaks.length && Math.max(...leftPeaks) > ft.mvcLeft20mmKg) {
      ft.mvcLeft20mmKg = hbRoundHalf(Math.max(...leftPeaks));
      ft.calibrated1Arm = true;
    }
    if (rightPeaks.length && Math.max(...rightPeaks) > ft.mvcRight20mmKg) {
      ft.mvcRight20mmKg = hbRoundHalf(Math.max(...rightPeaks));
      ft.calibrated1Arm = true;
    }

    const totalWorkExpected = hbSession.intervals.filter((it) => it.kind === 'work').length;
    const allHitTarget =
      doneWork.length >= totalWorkExpected &&
      doneWork.every((it) => !it.meanKg || it.meanKg >= it.targetKg * 0.93);

    if (!hbSession.isDeload && allHitTarget) {
      ft.streak1Arm = (ft.streak1Arm || 0) + 1;
      if (ft.streak1Arm >= 3) {
        ft.streak1Arm = 0;
        const gap = ft.mvcRight20mmKg - ft.mvcLeft20mmKg;
        if (Math.abs(gap) >= 4) {
          // Close L/R imbalance: advance weaker hand +1.5 kg, stronger hand +0.5 kg
          if (gap > 0) {
            ft.mvcLeft20mmKg = hbRoundHalf(ft.mvcLeft20mmKg + 1.5);
            ft.mvcRight20mmKg = hbRoundHalf(ft.mvcRight20mmKg + 0.5);
          } else {
            ft.mvcRight20mmKg = hbRoundHalf(ft.mvcRight20mmKg + 1.5);
            ft.mvcLeft20mmKg = hbRoundHalf(ft.mvcLeft20mmKg + 0.5);
          }
          notes.push('3/3 tendon block complete · stepped up +1.5 kg on weaker hand to close L/R gap!');
        } else {
          ft.mvcLeft20mmKg = hbRoundHalf(ft.mvcLeft20mmKg + 1.5);
          ft.mvcRight20mmKg = hbRoundHalf(ft.mvcRight20mmKg + 1.5);
          notes.push('3/3 tendon block complete · stepped target up +1.5 kg/hand!');
        }
      } else {
        notes.push(`Tendon consolidation ${ft.streak1Arm}/3 before next +1.5 kg step`);
      }
    }
  } else if (hbSession.protocolId === 'max_2hand') {
    ft.lastMaxVariant = 'max_2hand';
    ft.lastMaxAt = now;
    if (peakKg > ft.mvc2Hand20mmKg) {
      ft.mvc2Hand20mmKg = peakKg;
      ft.calibrated2Hand = true;
    }
    const totalWorkExpected = hbSession.intervals.filter((it) => it.kind === 'work').length;
    const allHitTarget =
      doneWork.length >= totalWorkExpected &&
      doneWork.every((it) => !it.meanKg || it.meanKg >= it.targetKg * 0.93);
    if (!hbSession.isDeload && allHitTarget) {
      ft.streak2Hand = (ft.streak2Hand || 0) + 1;
      if (ft.streak2Hand >= 3) {
        ft.streak2Hand = 0;
        ft.mvc2Hand20mmKg = hbRoundHalf(ft.mvc2Hand20mmKg + 2.5);
        notes.push('3/3 tendon block complete · stepped 2-hand target up +2.5 kg!');
      } else {
        notes.push(`Tendon consolidation ${ft.streak2Hand}/3 before next +2.5 kg step`);
      }
    }
  } else {
    ft.lastSubmaxAt = now;
    notes.push('6h collagen synthesis window triggered · zero fatigue for evening climbing/gym');
  }

  ft.targetOffsetKg = 0;
  ft.totalSessions = (ft.totalSessions || 0) + 1;

  const actualMin = hbSession.startedAt
    ? Math.max(2, Math.min(25, Math.round((now - hbSession.startedAt) / 60000)))
    : Math.max(2, Math.round(hbSession.estimatedMin || 6));

  const logEntry = {
    id: hbSession.id || `hb_${now}`,
    date: now,
    protocol: hbSession.protocolId,
    durationMin: actualMin,
    peakKg,
    meanKg,
    leftPct: avgLeftPct,
    setsDone: doneWork.length,
  };
  ft.recentLogs = [logEntry, ...(ft.recentLogs || []).filter((l) => l.id !== logEntry.id)].slice(0, 20);
  state.athlete.fingerTraining = ft;

  const meso = getMesocyclePhase(state.athlete.mesocycle?.week || 1, state.athlete.goal || 'max_strength');
  const histEntry = {
    id: logEntry.id,
    startedAt: hbSession.startedAt || now - actualMin * 60000,
    date: now,
    isFingerSession: true,
    splitName: `🧗 ${HANGBOARD_PROTOCOLS[hbSession.protocolId]?.shortLabel || 'Beastmaker'} · Home`,
    mesoWeek: meso.week,
    mesoName: meso.name,
    durationMin: actualMin,
    totalSets: doneWork.length,
    highlights: [
      {
        name: 'Beastmaker 2000',
        summary: `${doneWork.length} reps · avg ${meanKg} kg (peak ${peakKg} kg · ${Math.round(
          (peakKg / bw) * 100
        )}% BW)`,
        e1rmGain: 0,
      },
    ],
  };

  state.history = [
    histEntry,
    ...(state.history || []).filter((h) => h.id !== 'hist_seed_1' && h.id !== histEntry.id),
  ].slice(0, 80);

  return {
    logEntry,
    histEntry,
    note: notes[0] || 'Morning finger session saved',
  };
}

// ============================================================================
// Griptonite Motherboard BLE Packet & Piecewise Calibration Parser
// ============================================================================

const DEFAULT_LINEAR_CALIBRATION = [
  [
    [0, 0, 0],
    [1, 100, 100000],
  ],
  [
    [0, 0, 0],
    [1, 100, 100000],
  ],
  [
    [0, 0, 0],
    [1, 100, 100000],
  ],
];

export function applyMotherboardSensorCalibration(sample, calibrationRows) {
  if (!Array.isArray(calibrationRows) || calibrationRows.length < 2) {
    return sample / 1000;
  }
  const zeroCalibration = Number(calibrationRows[0][2]) || 0;
  let sign = 1;
  let s = Number(sample) || 0;

  if (s < zeroCalibration) {
    sign = -1;
    s = -s;
  }

  let finalKg = 0;
  let matched = false;
  for (let i = 1; i < calibrationRows.length; i += 1) {
    const cStart = Number(calibrationRows[i - 1][2]) || 0;
    const cEnd = Number(calibrationRows[i][2]) || 0;
    if (s < cEnd || i === calibrationRows.length - 1) {
      const denom = cEnd - cStart;
      if (Math.abs(denom) > 1e-6) {
        finalKg =
          Number(calibrationRows[i - 1][1]) +
          ((s - cStart) / denom) * (Number(calibrationRows[i][1]) - Number(calibrationRows[i - 1][1]));
      } else {
        finalKg = Number(calibrationRows[i][1]) || 0;
      }
      matched = true;
      break;
    }
  }
  return matched ? sign * finalKg : 0;
}

/**
 * Decode a 32-hex-character streaming line from Griptonite Motherboard Nordic UART RX:
 *  - Bytes 0..1: sampleIndex (uint16 LE)
 *  - Bytes 2..3: battRaw (uint16 LE)
 *  - Bytes 4..6, 7..9, 10..12: 3 × 24-bit signed little-endian load-cell ADC samples (Left, Center, Right)
 *  - Center and Right sensors are inverted (`*= -1`) per Griptonite Motherboard hardware orientation.
 */
export function parseMotherboardHexPacket(
  hexLine,
  calibrationData = DEFAULT_LINEAR_CALIBRATION,
  tareOffsets = [0, 0, 0]
) {
  const clean = String(hexLine || '').trim();
  if (clean.length !== MOTHERBOARD_BLE.PACKET_HEX_LEN || !/^[0-9A-Fa-f]+$/.test(clean)) {
    return null;
  }
  const bytes = new Uint8Array(16);
  for (let i = 0; i < 16; i += 1) {
    bytes[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16);
  }
  const dv = new DataView(bytes.buffer);
  const sampleIndex = dv.getUint16(0, true);
  const battRaw = dv.getUint16(2, true);

  const rawForces = [0, 0, 0];
  for (let i = 0; i < 3; i += 1) {
    const off = 4 + 3 * i;
    let raw = (dv.getUint8(off) | (dv.getUint8(off + 1) << 8) | (dv.getUint8(off + 2) << 16)) >>> 0;
    if (raw >= 0x7fffff) {
      raw -= 0x1000000;
    }
    const cal =
      calibrationData && Array.isArray(calibrationData[i]) && calibrationData[i].length >= 2
        ? calibrationData[i]
        : DEFAULT_LINEAR_CALIBRATION[i];
    rawForces[i] = applyMotherboardSensorCalibration(raw, cal);
  }

  // Invert center & right per Griptonite Motherboard physical strain-gauge orientation
  rawForces[1] *= -1;
  rawForces[2] *= -1;

  const leftKg = rawForces[0] - (Number(tareOffsets?.[0]) || 0);
  const centerKg = rawForces[1] - (Number(tareOffsets?.[1]) || 0);
  const rightKg = rawForces[2] - (Number(tareOffsets?.[2]) || 0);
  const totalKg = Math.max(0, Math.round((leftKg + centerKg + rightKg) * 10) / 10);

  const posL = Math.max(0, leftKg + Math.max(0, centerKg) * 0.5);
  const posR = Math.max(0, rightKg + Math.max(0, centerKg) * 0.5);
  const lrSum = posL + posR;
  const leftPct = lrSum >= 3 ? hbClamp(Math.round((posL / lrSum) * 100), 0, 100) : 50;

  return {
    sampleIndex,
    battRaw,
    rawForces,
    leftKg: Math.round(leftKg * 10) / 10,
    centerKg: Math.round(centerKg * 10) / 10,
    rightKg: Math.round(rightKg * 10) / 10,
    totalKg,
    leftPct,
  };
}

export class MotherboardBleManager {
  constructor(onChange) {
    this.onChange = typeof onChange === 'function' ? onChange : () => {};
    this.status = 'disconnected'; // 'disconnected' | 'connecting' | 'connected'
    this.deviceName = '';
    this.batteryPct = null;
    this.error = '';
    this.currentKg = 0;
    this.leftKg = 0;
    this.rightKg = 0;
    this.leftPct = 50;
    this.ledColor = 'off';

    this.device = null;
    this.server = null;
    this.txChar = null;
    this.rxChar = null;
    this.ledRedChar = null;
    this.ledGreenChar = null;

    this.rxBuffer = [];
    this.readingCalibration = false;
    this.calibrationData = [[], [], []];
    this.lastRawForces = [0, 0, 0];
    this.tareOffsets = [0, 0, 0];
    this.autoTareSamples = [];
    this.autoTareDone = false;
    this._onDisconnectBound = () => this._handleDisconnected();
    this._onRxBound = (ev) => this._handleRxNotification(ev);
    this._calResolve = null;
    this._calQuietTimer = null;
  }

  getSnapshot() {
    return {
      status: this.status,
      deviceName: this.deviceName || 'Motherboard',
      batteryPct: this.batteryPct,
      error: this.error,
      currentKg: this.currentKg,
      leftKg: this.leftKg,
      rightKg: this.rightKg,
      leftPct: this.leftPct,
      ledColor: this.ledColor,
    };
  }

  async connect() {
    if (typeof navigator === 'undefined' || !navigator.bluetooth) {
      this.error = 'Web Bluetooth requires Chrome on Android / Desktop';
      this.onChange(this.getSnapshot());
      return false;
    }

    try {
      this.status = 'connecting';
      this.error = '';
      this.onChange(this.getSnapshot());

      const device = await navigator.bluetooth.requestDevice({
        filters: [{ namePrefix: 'Motherboard' }],
        optionalServices: [
          MOTHERBOARD_BLE.UART_SERVICE,
          MOTHERBOARD_BLE.LED_SERVICE,
          MOTHERBOARD_BLE.BATTERY_SERVICE,
          MOTHERBOARD_BLE.DEVICE_SERVICE,
        ],
      });

      this.device = device;
      this.deviceName = device.name || 'Motherboard';
      device.addEventListener('gattserverdisconnected', this._onDisconnectBound);

      // Connect with 1 retry in case initial Android BLE GATT handshake stalls
      let connectedOk = false;
      for (let attempt = 1; attempt <= 2 && !connectedOk; attempt += 1) {
        try {
          this.server = await device.gatt.connect();
          const uartSvc = await this.server.getPrimaryService(MOTHERBOARD_BLE.UART_SERVICE);
          this.txChar = await uartSvc.getCharacteristic(MOTHERBOARD_BLE.UART_TX);
          this.rxChar = await uartSvc.getCharacteristic(MOTHERBOARD_BLE.UART_RX);
          this.rxChar.addEventListener('characteristicvaluechanged', this._onRxBound);
          await Promise.race([
            this.rxChar.startNotifications(),
            new Promise((_, rej) => setTimeout(() => rej(new Error('RX notify timeout')), 3500)),
          ]);
          connectedOk = true;
        } catch (err) {
          if (attempt === 2) throw err;
          try {
            device.gatt.disconnect();
          } catch {}
          await new Promise((r) => setTimeout(r, 250));
        }
      }

      // Optional Battery & LED characteristics (non-fatal if absent)
      try {
        const battSvc = await this.server.getPrimaryService(MOTHERBOARD_BLE.BATTERY_SERVICE);
        const battChar = await battSvc.getCharacteristic(MOTHERBOARD_BLE.BATTERY_LEVEL);
        const bv = await battChar.readValue();
        if (bv && bv.byteLength >= 1) this.batteryPct = bv.getUint8(0);
      } catch {}

      try {
        const ledSvc = await this.server.getPrimaryService(MOTHERBOARD_BLE.LED_SERVICE);
        this.ledRedChar = await ledSvc.getCharacteristic(MOTHERBOARD_BLE.LED_RED);
        this.ledGreenChar = await ledSvc.getCharacteristic(MOTHERBOARD_BLE.LED_GREEN);
      } catch {}

      await this.startStream();
      this.status = 'connected';
      this.onChange(this.getSnapshot());
      return true;
    } catch (err) {
      const msg = String(err?.message || err || '');
      this.status = 'disconnected';
      if (!/cancelled|canceled|User cancelled/i.test(msg)) {
        this.error = msg || 'Could not connect to Motherboard';
      }
      this.onChange(this.getSnapshot());
      return false;
    }
  }

  async _writeRaw(char, bytes) {
    if (!char) return;
    const payload = typeof bytes === 'string' ? new TextEncoder().encode(bytes) : bytes;
    if (typeof char.writeValueWithResponse === 'function') {
      await char.writeValueWithResponse(payload);
    } else if (typeof char.writeValueWithoutResponse === 'function') {
      await char.writeValueWithoutResponse(payload);
    } else if (typeof char.writeValue === 'function') {
      await char.writeValue(payload);
    }
  }

  async startStream() {
    if (!this.txChar) return;
    this.rxBuffer = [];
    this.autoTareSamples = [];
    this.autoTareDone = false;

    if (!this.calibrationData[0].length) {
      this.readingCalibration = true;
      await new Promise((resolve) => {
        this._calResolve = resolve;
        const maxWait = setTimeout(() => {
          this._calResolve = null;
          resolve();
        }, 1600);
        this._writeRaw(this.txChar, 'C').catch(() => {
          clearTimeout(maxWait);
          this._calResolve = null;
          resolve();
        });
      });
      this.readingCalibration = false;
    }

    await this._writeRaw(this.txChar, 'S30');
  }

  async stopStream() {
    try {
      await this.setLed('off');
      if (this.txChar && this.device?.gatt?.connected) {
        await this._writeRaw(this.txChar, '');
      }
    } catch {}
  }

  tare() {
    this.tareOffsets = [...this.lastRawForces];
    this.currentKg = 0;
    this.leftKg = 0;
    this.rightKg = 0;
    this.leftPct = 50;
    this.autoTareDone = true;
    this.onChange(this.getSnapshot());
  }

  async setLed(color = 'off') {
    const next = ['green', 'orange', 'red'].includes(color) ? color : 'off';
    if (this.ledColor === next) return;
    this.ledColor = next;
    if (!this.ledRedChar || !this.ledGreenChar || !this.device?.gatt?.connected) return;
    const map = {
      green: [0x00, 0x01],
      red: [0x01, 0x00],
      orange: [0x01, 0x01],
      off: [0x00, 0x00],
    };
    const [rVal, gVal] = map[next];
    try {
      await this._writeRaw(this.ledRedChar, new Uint8Array([rVal]));
      await this._writeRaw(this.ledGreenChar, new Uint8Array([gVal]));
    } catch {}
  }

  disconnect() {
    try {
      if (this.rxChar) {
        this.rxChar.removeEventListener('characteristicvaluechanged', this._onRxBound);
      }
      if (this.device) {
        this.device.removeEventListener('gattserverdisconnected', this._onDisconnectBound);
        if (this.device.gatt?.connected) {
          this.device.gatt.disconnect();
        }
      }
    } catch {}
    this._handleDisconnected();
  }

  _handleDisconnected() {
    this.status = 'disconnected';
    this.currentKg = 0;
    this.leftKg = 0;
    this.rightKg = 0;
    this.ledColor = 'off';
    this.server = null;
    this.txChar = null;
    this.rxChar = null;
    this.ledRedChar = null;
    this.ledGreenChar = null;
    this.onChange(this.getSnapshot());
  }

  _handleRxNotification(event) {
    const dv = event?.target?.value;
    if (!dv || !dv.buffer) return;
    for (let i = 0; i < dv.byteLength; i += 1) {
      this.rxBuffer.push(dv.getUint8(i));
    }

    let lfIdx;
    while ((lfIdx = this.rxBuffer.indexOf(10)) >= 0) {
      const lineBytes = this.rxBuffer.splice(0, lfIdx + 1).slice(0, -1);
      if (lineBytes.length > 0 && lineBytes[lineBytes.length - 1] === 13) lineBytes.pop();
      const line = new TextDecoder('utf-8').decode(new Uint8Array(lineBytes)).trim();
      if (!line) continue;

      if (line.length === MOTHERBOARD_BLE.PACKET_HEX_LEN && /^[0-9A-Fa-f]+$/.test(line)) {
        const pkt = parseMotherboardHexPacket(line, this.calibrationData, this.tareOffsets);
        if (!pkt) continue;
        this.lastRawForces = pkt.rawForces;

        // Auto-zero unloaded board drift on first 6 quiet packets (< 4 kg raw)
        const rawSum = pkt.rawForces[0] + pkt.rawForces[1] + pkt.rawForces[2];
        if (!this.autoTareDone && Math.abs(rawSum) < 4.5) {
          this.autoTareSamples.push(pkt.rawForces);
          if (this.autoTareSamples.length >= 6) {
            const n = this.autoTareSamples.length;
            this.tareOffsets = [0, 1, 2].map(
              (k) => this.autoTareSamples.reduce((s, r) => s + r[k], 0) / n
            );
            this.autoTareDone = true;
          }
        } else if (!this.autoTareDone) {
          this.autoTareDone = true;
        }

        const calibratedPkt = parseMotherboardHexPacket(line, this.calibrationData, this.tareOffsets);
        this.currentKg = calibratedPkt.totalKg;
        this.leftKg = calibratedPkt.leftKg;
        this.rightKg = calibratedPkt.rightKg;
        this.leftPct = calibratedPkt.leftPct;
        this.onChange(this.getSnapshot());
      } else if (this.readingCalibration && (line.match(/,/g) || []).length === 3) {
        const nums = line.split(',').map((x) => parseFloat(x));
        const sensorIdx = nums[0];
        if ((sensorIdx === 0 || sensorIdx === 1 || sensorIdx === 2) && nums.every(Number.isFinite)) {
          this.calibrationData[sensorIdx].push(nums.slice(1));
          if (
            this.calibrationData[0].length >= 2 &&
            this.calibrationData[1].length >= 2 &&
            this.calibrationData[2].length >= 2 &&
            this._calResolve
          ) {
            clearTimeout(this._calQuietTimer);
            this._calQuietTimer = setTimeout(() => {
              if (this._calResolve) {
                const fn = this._calResolve;
                this._calResolve = null;
                fn();
              }
            }, 90);
          }
        }
      }
    }
  }
}
