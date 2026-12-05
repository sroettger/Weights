/**
 * Weights — AI Dynamic Session Director
 * 8-Week Climber Periodization + 4-Week Standard Cycle + Neuromuscular Priority Ordering + Step-Aware Autoregulation
 */

import {
  GYM_MACHINES,
  getMachineById,
  distanceMeters,
  getZoneInfo,
  sharesPhysicalStation,
  findBestSubstitute,
} from './floor.js';
import {
  GOAL_PROFILES,
  CARDIO_PROFILES,
  FOCUS_AREAS,
  derivePrimaryGoalId,
  normalizeAthleteGoals,
  hasAthleteGoal,
  isClimberAthlete,
  getMesocyclePhase,
  evaluateReadiness,
  totalMechanicalKg,
  displayedFromTotalKg,
  estimate1RM,
  roundToStep,
  snapMachineLoadKg,
  stepMachineLoadKg,
  canUseZeroPlates,
  getStepLabel,
  nudgeWeightKg,
  resolveMachineE1rm,
  getHrBand,
  prescribeStation,
  formatRelativeDays,
  formatLoad,
  formatRepRange,
  formatDurationShort,
} from './science.js';

export const SPLIT_TEMPLATES = {
  upper_push_pull: {
    id: 'upper_push_pull',
    code: 'A',
    family: 'upper',
    name: 'Upper Pull, Chest & Core',
    short: 'A · Upper + Core',
    candidates: ['m_lat_pull', 'm_chest_press', 'm_low_row', 'm_abs_mat', 'm_reverse_fly', 'm_butterfly'],
    hypertrophyCandidates: ['m_lat_pull', 'm_chest_press', 'm_low_row', 'm_butterfly', 'm_ab_crunch', 'm_reverse_fly'],
    cardioMode: 'zone2',
  },
  finger_safe_lower: {
    id: 'finger_safe_lower',
    code: 'B',
    family: 'lower',
    name: 'Lower Body, Posterior & Shoulders',
    short: 'B · Lower + Shoulders',
    candidates: ['m_leg_press', 'm_leg_curl', 'm_shoulder_press', 'm_reverse_fly', 'm_lower_back', 'm_calf'],
    hypertrophyCandidates: ['m_seated_leg_press', 'm_leg_curl', 'm_shoulder_press', 'm_leg_ext', 'm_calf', 'm_reverse_fly'],
    cardioMode: 'zone2',
  },
  power_vo2: {
    id: 'power_vo2',
    code: 'C',
    family: 'full',
    name: 'Full-Body Power + VO₂max',
    short: 'C · Power + VO₂',
    candidates: ['m_pullup', 'm_hip_thrust', 'm_smith_incline', 'm_ab_crunch', 'm_leg_curl', 'm_low_row'],
    hypertrophyCandidates: ['m_pullup', 'm_hip_thrust', 'm_smith_incline', 'm_leg_curl', 'm_ab_crunch', 'm_abs_mat'],
    cardioMode: 'vo2_4x3',
  },
  cardio_core: {
    id: 'cardio_core',
    code: 'R',
    family: 'recovery',
    name: 'Active Recovery · Cardio & Core',
    short: 'Recovery',
    candidates: ['m_abs_mat', 'm_reverse_fly', 'm_calf'],
    hypertrophyCandidates: ['m_abs_mat', 'm_reverse_fly', 'm_calf'],
    cardioMode: 'dedicated',
  },
};

export const CADENCE_SPLIT_TEMPLATES = {
  ...SPLIT_TEMPLATES,
  full_body_a: {
    id: 'full_body_a',
    code: 'A',
    family: 'full',
    name: 'Full Body A · Squat, Push & Pull',
    short: 'A · Full Body',
    candidates: ['m_seated_leg_press', 'm_chest_press', 'm_lat_pull', 'm_leg_curl', 'm_abs_mat', 'm_shoulder_press'],
    hypertrophyCandidates: ['m_seated_leg_press', 'm_chest_press', 'm_lat_pull', 'm_leg_curl', 'm_abs_mat', 'm_shoulder_press'],
    cardioMode: 'zone2',
  },
  full_body_b: {
    id: 'full_body_b',
    code: 'B',
    family: 'full',
    name: 'Full Body B · Glutes, Incline & Row',
    short: 'B · Full Body',
    candidates: ['m_hip_thrust', 'm_smith_incline', 'm_low_row', 'm_leg_ext', 'm_ab_crunch', 'm_pullup'],
    hypertrophyCandidates: ['m_hip_thrust', 'm_smith_incline', 'm_low_row', 'm_leg_ext', 'm_ab_crunch', 'm_pullup'],
    cardioMode: 'vo2_4x3',
  },
  lower_a: {
    id: 'lower_a',
    code: 'L1',
    family: 'lower',
    name: 'Lower A · Squat, Glutes & Hamstrings',
    short: 'L1 · Lower + Glutes',
    candidates: ['m_seated_leg_press', 'm_hip_thrust', 'm_leg_curl', 'm_abs_mat', 'm_calf', 'm_leg_ext'],
    hypertrophyCandidates: ['m_seated_leg_press', 'm_hip_thrust', 'm_leg_curl', 'm_abs_mat', 'm_calf', 'm_leg_ext'],
    cardioMode: 'zone2',
  },
  upper_a: {
    id: 'upper_a',
    code: 'U1',
    family: 'upper',
    name: 'Upper A · Lat Pull, Chest & Shoulders',
    short: 'U1 · Upper Push/Pull',
    candidates: ['m_lat_pull', 'm_chest_press', 'm_low_row', 'm_shoulder_press', 'm_butterfly', 'm_reverse_fly'],
    hypertrophyCandidates: ['m_lat_pull', 'm_chest_press', 'm_low_row', 'm_shoulder_press', 'm_butterfly', 'm_reverse_fly'],
    cardioMode: 'zone2',
  },
  lower_b: {
    id: 'lower_b',
    code: 'L2',
    family: 'lower',
    name: 'Lower B · Hip Thrust, Quads & Core',
    short: 'L2 · Glutes + Quads',
    candidates: ['m_hip_thrust', 'm_leg_ext', 'm_leg_curl', 'm_ab_crunch', 'm_seated_leg_press', 'm_calf'],
    hypertrophyCandidates: ['m_hip_thrust', 'm_leg_ext', 'm_leg_curl', 'm_ab_crunch', 'm_seated_leg_press', 'm_calf'],
    cardioMode: 'zone2',
  },
  upper_b: {
    id: 'upper_b',
    code: 'U2',
    family: 'upper',
    name: 'Upper B · Neutral Pull, Incline & Rear Delt',
    short: 'U2 · Upper Sculpt',
    candidates: ['m_pullup', 'm_smith_incline', 'm_low_row', 'm_reverse_fly', 'm_shoulder_press', 'm_butterfly'],
    hypertrophyCandidates: ['m_pullup', 'm_smith_incline', 'm_low_row', 'm_reverse_fly', 'm_shoulder_press', 'm_butterfly'],
    cardioMode: 'vo2_4x3',
  },
};

const CLIMBER_SPLIT_ROTATION = ['finger_safe_lower', 'upper_push_pull', 'power_vo2'];
const CLIMBER_TWO_DAY_ROTATION = ['finger_safe_lower', 'power_vo2'];

function normalizeSplitId(id) {
  if (CADENCE_SPLIT_TEMPLATES[id]) return id;
  if (id === 'pull_posterior') return 'upper_push_pull';
  if (id === 'lower_push') return 'finger_safe_lower';
  if (id === 'full_force_vo2') return 'power_vo2';
  return null;
}

function getSplitTemplateById(id) {
  const norm = normalizeSplitId(id);
  return (norm && CADENCE_SPLIT_TEMPLATES[norm]) || SPLIT_TEMPLATES.upper_push_pull;
}

function isLowerSplitId(id) {
  return id === 'finger_safe_lower' || id === 'lower_a' || id === 'lower_b';
}

function athleteRunsVo2OnIntervalSplit(athlete) {
  const wantsFatLoss = hasAthleteGoal(athlete, 'fat_loss') || athlete?.cardioGoal === 'fat_burn';
  const wantsEndurance = hasAthleteGoal(athlete, 'endurance');
  const cardioId = athlete?.cardioGoal || 'cardio_health';
  if (cardioId === 'minimal') return false;
  return Boolean(wantsEndurance || (cardioId === 'cardio_health' && !wantsFatLoss));
}

export function resolveSplitDisplayMeta(split, athlete, cardioRx = null) {
  if (!split) return { code: 'A', name: 'Custom Workout', short: 'Workout' };
  const isClimber = isClimberAthlete(athlete);
  const areas = Array.isArray(athlete?.focusAreas) ? athlete.focusAreas : [];
  const wantsStrength = hasAthleteGoal(athlete, 'max_strength');
  const isVo2 = cardioRx
    ? String(cardioRx.protocol || '').startsWith('vo2')
    : split.cardioMode === 'vo2_4x3' && athleteRunsVo2OnIntervalSplit(athlete);
  const hasCardio = cardioRx ? cardioRx.cardioMin >= 6 : athlete?.cardioGoal !== 'minimal';

  if (split.id === 'finger_safe_lower' && !isClimber) {
    const hasCoreOrBalanced = areas.includes('core') || areas.length === 0;
    return {
      code: 'B',
      name: hasCoreOrBalanced ? 'Lower Body, Glutes & Core' : 'Lower Body, Glutes & Quads',
      short: 'B · Lower + Glutes',
    };
  }

  if (split.id === 'upper_push_pull' && !isClimber) {
    return {
      code: 'A',
      name: 'Upper Push, Pull & Shoulders',
      short: 'A · Upper Body',
    };
  }

  if (split.id === 'power_vo2') {
    if (isClimber || (wantsStrength && isVo2)) {
      return { code: 'C', name: 'Full-Body Power + VO₂max', short: 'C · Power + VO₂' };
    }
    if (isVo2) {
      return { code: 'C', name: 'Full-Body Sculpt + VO₂max', short: 'C · Full Body + VO₂' };
    }
    if (wantsStrength) {
      return {
        code: 'C',
        name: hasCardio ? 'Full-Body Strength + Zone 2' : 'Full-Body Strength & Core',
        short: 'C · Full Body',
      };
    }
    return {
      code: 'C',
      name: hasCardio ? 'Full-Body Sculpt + Zone 2' : 'Full-Body Sculpt & Core',
      short: 'C · Full Body',
    };
  }

  return {
    code: split.code,
    name: split.name,
    short: split.short || split.name,
  };
}

export function getAthleteSplitRotation(athlete) {
  const days = Math.max(2, Math.min(4, Number(athlete?.daysPerWeek) || 3));
  const isClimber = isClimberAthlete(athlete);
  const areas = Array.isArray(athlete?.focusAreas) ? athlete.focusAreas : [];
  const prefersUpperFirst =
    areas.length > 0 &&
    !areas.includes('glutes') &&
    !areas.includes('legs') &&
    (areas.includes('pull') || areas.includes('push'));

  if (isClimber) {
    return days === 2 ? CLIMBER_TWO_DAY_ROTATION : CLIMBER_SPLIT_ROTATION;
  }
  if (days === 2) {
    return areas.includes('glutes') && !areas.includes('legs')
      ? ['full_body_b', 'full_body_a']
      : ['full_body_a', 'full_body_b'];
  }
  if (days === 4) {
    return prefersUpperFirst
      ? ['upper_a', 'lower_a', 'upper_b', 'lower_b']
      : ['lower_a', 'upper_a', 'lower_b', 'upper_b'];
  }
  return prefersUpperFirst
    ? ['upper_push_pull', 'finger_safe_lower', 'power_vo2']
    : ['finger_safe_lower', 'upper_push_pull', 'power_vo2'];
}

export function getAvailableSplitsForAthlete(athlete) {
  const rotationIds = getAthleteSplitRotation(athlete);
  const items = rotationIds.map((id) => {
    const sp = getSplitTemplateById(id);
    const meta = resolveSplitDisplayMeta(sp, athlete, null);
    return { ...sp, code: meta.code, name: meta.name, short: meta.short };
  });
  items.push(SPLIT_TEMPLATES.cardio_core);
  return items;
}

export function recommendTodaySplit(athlete, readiness, now = Date.now()) {
  if (readiness.tier === 'recover' || readiness.hoursSince < 20) {
    const hrs = Math.max(1, Math.round(readiness.hoursSince));
    return {
      splitId: 'cardio_core',
      reason:
        readiness.hoursSince < 20
          ? `Trained ${hrs}h ago · Light recovery day`
          : 'Low recovery · Zone 2 & Core',
    };
  }

  const isClimber = isClimberAthlete(athlete);
  const normLast = normalizeSplitId(athlete.lastSplitId);
  const rotation = getAthleteSplitRotation(athlete);

  const lowerOption = rotation.find((id) => isLowerSplitId(id)) || 'finger_safe_lower';
  const upperOptions = rotation.filter((id) => !isLowerSplitId(id));
  const altUpperSplit =
    upperOptions.length === 0
      ? 'power_vo2'
      : upperOptions.length === 1
      ? upperOptions[0]
      : athlete.lastUpperSplitId === upperOptions[0]
      ? upperOptions[1]
      : upperOptions[0];

  let nextSplit = rotation[0];
  if (normLast && rotation.includes(normLast)) {
    nextSplit = rotation[(rotation.indexOf(normLast) + 1) % rotation.length];
    if (isLowerSplitId(normLast) && upperOptions.length >= 2 && athlete.lastUpperSplitId === nextSplit) {
      nextSplit = altUpperSplit;
    }
  } else if (normLast) {
    // Smoothly bridge across split families if the athlete changed daysPerWeek or climberMode
    const lastFamily = getSplitTemplateById(normLast).family;
    const diffFamily = rotation.find((id) => getSplitTemplateById(id).family !== lastFamily);
    nextSplit = diffFamily || rotation[0];
  }

  // Acute grip/wrist protection or recent grip-intensive activity (<36h, >=25 min):
  // prefer Lower split ONCE, then alternate cleanly across Upper / Full-Body splits.
  if (athlete.jointFlags?.fingers && now - athlete.jointFlags.fingers < 36 * 3600000) {
    if (!isLowerSplitId(normLast)) {
      return {
        splitId: lowerOption,
        reason: isClimber ? 'Grip resting · Lower body & shoulders' : 'Grip resting · Lower body & glutes',
      };
    }
    return {
      splitId: altUpperSplit,
      reason: 'Grip protected · Alternating with low-grip swaps',
    };
  }

  const climbMin = athlete.climbingMin72h !== undefined && athlete.climbingMin72h !== null ? Number(athlete.climbingMin72h) || 60 : 60;
  if (
    athlete.recentClimbingAt &&
    now >= athlete.recentClimbingAt &&
    now - athlete.recentClimbingAt < 36 * 3600000 &&
    climbMin >= 25
  ) {
    if (!isLowerSplitId(normLast)) {
      return {
        splitId: lowerOption,
        reason: isClimber ? 'Recent grip activity · Lower body & shoulders' : 'Recent grip activity · Lower body & glutes',
      };
    }
    return {
      splitId: altUpperSplit,
      reason: 'Grip recovery · Alternating to Upper / Power',
    };
  }

  const lastTxt = athlete.lastWorkoutAt ? `Last workout ${formatRelativeDays(athlete.lastWorkoutAt, now)} · ` : '';
  const runsVo2 = athleteRunsVo2OnIntervalSplit(athlete);
  const cardTxt = athlete?.cardioGoal === 'minimal' ? 'core' : runsVo2 ? 'VO₂ intervals' : 'Zone 2 burn';
  const reasonMap = {
    upper_push_pull: isClimber ? `${lastTxt}Upper body & core focus` : `${lastTxt}Upper push, pull & shoulders`,
    finger_safe_lower: isClimber ? `${lastTxt}Lower body & shoulders` : `${lastTxt}Lower body, glutes & core`,
    power_vo2: `${lastTxt}Full-body sculpt + ${cardTxt}`,
    full_body_a: `${lastTxt}Full-body squat, push & pull`,
    full_body_b: `${lastTxt}Full-body glutes, incline & ${cardTxt}`,
    lower_a: `${lastTxt}Lower A · Squat, glutes & hamstrings`,
    upper_a: `${lastTxt}Upper A · Pull, chest & shoulders`,
    lower_b: `${lastTxt}Lower B · Hip thrust, quads & core`,
    upper_b: `${lastTxt}Upper B · Incline, neutral pull & ${cardTxt}`,
  };
  if (isClimber && nextSplit === 'power_vo2') {
    reasonMap.power_vo2 =
      Number(athlete.daysPerWeek) === 2 ? 'Full-body strength & VO₂ intervals' : 'Full-body strength + weekly intervals';
  }

  return {
    splitId: nextSplit,
    reason: reasonMap[nextSplit] || 'Next in rotation',
  };
}

function isJointFlagActive(athlete, machine, now = Date.now()) {
  const flags = athlete.jointFlags || {};
  for (const [joint, ts] of Object.entries(flags)) {
    if (ts && now - ts < 7 * 86400000) {
      if ((machine.jointStress?.[joint] || 0) > 0.3) return joint;
    }
  }
  return null;
}

/**
 * Order exercises by neuromuscular priority FIRST (compounds ranked by goal.priorityMovements,
 * then Tier 3 posterior chain, then Tier 4 isolation), using gym floor walking distance only
 * as a tie-breaker within equal priority!
 * Ensures Climbers always hit Lat Pulldown / Close Pulldown fresh BEFORE Chest Press or Hip Thrust.
 */
function orderStationsByPriorityAndFloor(stations, goalId, floorOverrides = {}) {
  if (!stations.length) return [];
  const goal = GOAL_PROFILES[goalId] || GOAL_PROFILES.max_strength;
  const prioList = goal.priorityMovements || [];
  const movRank = (m) => {
    const idx = prioList.indexOf(m.movement);
    return idx === -1 ? 99 : idx;
  };

  const compounds = stations.filter((s) => s.compound);
  const posterior = stations.filter((s) => !s.compound && s.tier === 't3_posterior');
  const isolation = stations.filter((s) => !s.compound && s.tier !== 't3_posterior');

  const orderByRankThenDist = (list, startNode) => {
    const pool = [...list];
    const ordered = [];
    let cur = startNode;
    while (pool.length) {
      pool.sort((a, b) => {
        const rDiff = movRank(a) - movRank(b);
        if (rDiff !== 0) return rDiff;
        return cur ? distanceMeters(cur, a, floorOverrides) - distanceMeters(cur, b, floorOverrides) : 0;
      });
      const next = pool.shift();
      ordered.push(next);
      cur = next;
    }
    return ordered;
  };

  const greedyFloor = (list, startNode) => {
    const pool = [...list];
    const ordered = [];
    let cur = startNode;
    while (pool.length) {
      if (cur) {
        pool.sort((a, b) => distanceMeters(cur, a, floorOverrides) - distanceMeters(cur, b, floorOverrides));
      }
      const next = pool.shift();
      ordered.push(next);
      cur = next;
    }
    return ordered;
  };

  const orderedCompounds = orderByRankThenDist(compounds, null);
  const afterComp = orderedCompounds[orderedCompounds.length - 1] || null;
  const orderedPosterior = orderByRankThenDist(posterior, afterComp);
  const afterPost = orderedPosterior[orderedPosterior.length - 1] || afterComp;
  const orderedIsolation = greedyFloor(isolation, afterPost);

  return [...orderedCompounds, ...orderedPosterior, ...orderedIsolation];
}

function pickWarmupMachine(athlete, splitId, firstLift, meso, floorOverrides = {}, now = Date.now()) {
  if (isLowerSplitId(splitId) || meso?.deload) {
    const bike = getMachineById('c_bike');
    if (bike && !isJointFlagActive(athlete, bike, now)) return bike;
  }
  const options = ['c_rower', 'c_bike', 'c_treadmill', 'c_climbmill']
    .map((id) => getMachineById(id))
    .filter((m) => m && !isJointFlagActive(athlete, m, now));

  const pool = options.length ? options : [getMachineById('c_bike')];
  if (athlete.goal === 'max_strength' && firstLift?.zone === 'pull' && pool.some((m) => m.id === 'c_rower')) {
    return pool.find((m) => m.id === 'c_rower');
  }
  if (firstLift) {
    pool.sort((a, b) => distanceMeters(a, firstLift, floorOverrides) - distanceMeters(b, firstLift, floorOverrides));
  }
  return pool[0];
}

function pickCardioMachine(athlete, protocol, meso, floorOverrides = {}, now = Date.now()) {
  const isVo2 = String(protocol || '').startsWith('vo2');
  const preferLowImpact = Boolean(meso?.deload || (athlete.goal === 'max_strength' && meso?.block === 2 && meso?.week >= 6));
  const preferIds = preferLowImpact
    ? ['c_bike', 'c_climbmill', 'c_treadmill']
    : isVo2
    ? ['c_treadmill', 'c_climbmill', 'c_bike']
    : ['c_climbmill', 'c_bike', 'c_treadmill'];

  for (const id of preferIds) {
    const m = getMachineById(id);
    if (m && !isJointFlagActive(athlete, m, now)) return m;
  }
  return getMachineById('c_bike');
}

function calcWarmupDisplayedKg(machine, workDisplayedKg, fraction) {
  if (!machine || machine.loadType === 'bodyweight' || workDisplayedKg <= 0) return 0;
  const totalWork = totalMechanicalKg(machine, workDisplayedKg);
  const rawDisp = displayedFromTotalKg(machine, totalWork * fraction);
  const allowZero = canUseZeroPlates(machine);
  const rounded = snapMachineLoadKg(machine, rawDisp, { mainPinOnly: true, allowZero });
  if (rounded >= workDisplayedKg) {
    return stepMachineLoadKg(machine, workDisplayedKg, -1, { mainPinOnly: true, allowZero });
  }
  return rounded;
}

export function buildLiftSets(machine, rx) {
  const sets = [];

  if (rx.warmupCount >= 2) {
    const w1 = calcWarmupDisplayedKg(machine, rx.weightKg, 0.5);
    let w2 = calcWarmupDisplayedKg(machine, rx.weightKg, 0.75);
    if (w2 <= w1) {
      const nextMainPin = stepMachineLoadKg(machine, w1, +1, { mainPinOnly: true });
      if (nextMainPin < rx.weightKg) w2 = nextMainPin;
    }
    sets.push({
      kind: 'warmup',
      warmupIndex: 1,
      warmupTotal: 2,
      targetReps: 8,
      repMin: 8,
      repMax: 8,
      weightKg: w1,
      rir: 5,
      restSec: 45,
      done: false,
      actualReps: null,
    });
    sets.push({
      kind: 'warmup',
      warmupIndex: 2,
      warmupTotal: 2,
      targetReps: 4,
      repMin: 4,
      repMax: 4,
      weightKg: w2,
      rir: 4,
      restSec: 60,
      done: false,
      actualReps: null,
    });
  } else if (rx.warmupCount === 1) {
    sets.push({
      kind: 'warmup',
      warmupIndex: 1,
      warmupTotal: 1,
      targetReps: 8,
      repMin: 8,
      repMax: 8,
      weightKg: calcWarmupDisplayedKg(machine, rx.weightKg, 0.58),
      rir: 4,
      restSec: 50,
      done: false,
      actualReps: null,
    });
  }

  for (let i = 0; i < rx.sets; i += 1) {
    sets.push({
      kind: 'work',
      setIndex: i + 1,
      targetReps: rx.reps,
      repMin: rx.repMin,
      repMax: rx.repMax,
      weightKg: rx.weightKg,
      rir: rx.rir,
      restSec: rx.restSec,
      done: false,
      actualReps: null,
    });
  }
  return sets;
}

function attachPartnerAssignments(steps, primaryAthlete, partner, floorOverrides = {}, unit = 'kg', now = Date.now()) {
  if (!partner?.enabled) return;
  const partnerReadiness = evaluateReadiness(partner, null, now);
  const usedIds = new Set();
  const usedMovements = new Set();
  let liftCountSoFar = 0;

  const partnerPool = GYM_MACHINES.filter(
    (m) => m.loadType !== 'cardio' && !isJointFlagActive(partner, m, now)
  );

  for (const step of steps) {
    const primaryMachine = getMachineById(step.stationId);
    if (step.type === 'warmup') {
      const altWarm = primaryMachine.id === 'c_treadmill' ? getMachineById('c_climbmill') : getMachineById('c_treadmill');
      step.partner = {
        name: partner.name || 'Partner',
        stationId: altWarm.id,
        stationName: altWarm.name,
        distanceM: distanceMeters(primaryMachine, altWarm, floorOverrides),
        prescription: `${Math.round(step.durationSec / 60)}m warm-up`,
      };
      continue;
    }

    if (step.type === 'cardio') {
      const altCardio = primaryMachine.id === 'c_climbmill' ? getMachineById('c_treadmill') : getMachineById('c_climbmill');
      const z2 = getHrBand(partner, 0.6, 0.7);
      step.partner = {
        name: partner.name || 'Partner',
        stationId: altCardio.id,
        stationName: altCardio.name,
        distanceM: distanceMeters(primaryMachine, altCardio, floorOverrides),
        prescription: `${Math.round(step.durationSec / 60)}m · ${z2.min}–${z2.max} bpm`,
      };
      continue;
    }

    const primarySec = step.sets.reduce((acc, s) => acc + 35 + (s.restSec || 90), 0);
    let bestM = null;
    let bestScore = -Infinity;

    for (const cand of partnerPool) {
      if (cand.id === primaryMachine.id || sharesPhysicalStation(cand, primaryMachine) || usedIds.has(cand.id)) continue;
      let s = 0;
      const goal = GOAL_PROFILES[partner.goal] || GOAL_PROFILES.body_focus;
      const movRank = goal.priorityMovements.indexOf(cand.movement);
      if (movRank >= 0) s += (10 - movRank) * 4;
      if (usedMovements.has(cand.movement)) s -= 65;
      if (liftCountSoFar < 2 && cand.compound) s += 14;

      const focusHit = (partner.focusAreas || []).some((areaId) => {
        const area = FOCUS_AREAS.find((f) => f.id === areaId);
        return area?.muscles.some((mus) => (cand.muscles?.[mus] || 0) >= 0.5);
      });
      if (focusHit) s += 26;

      s -= distanceMeters(primaryMachine, cand, floorOverrides) * 2.2;
      if (s > bestScore) {
        bestScore = s;
        bestM = cand;
      }
    }

    if (bestM) {
      usedIds.add(bestM.id);
      usedMovements.add(bestM.movement);
      liftCountSoFar += 1;
      const rx = prescribeStation(bestM, partner, partnerReadiness, { now });
      const matchedSets = Math.max(2, Math.min(4, Math.round(primarySec / (35 + rx.restSec))));
      const loadStr = bestM.loadType === 'bodyweight' ? 'BW' : formatLoad(bestM, rx.weightKg, unit).primary;
      step.partner = {
        name: partner.name || 'Partner',
        stationId: bestM.id,
        stationName: bestM.name,
        setup: bestM.setup,
        distanceM: distanceMeters(primaryMachine, bestM, floorOverrides),
        weightKg: rx.weightKg,
        sets: matchedSets,
        reps: rx.reps,
        restSec: rx.restSec,
        prescription: `${matchedSets} × ${formatRepRange(rx.repMin, rx.repMax, rx.reps)} @ ${loadStr}`,
      };
    }
  }
}

/**
 * Build coherent cardio protocol + duration matching cardioGoal, session duration, mesocycle phase,
 * and external aerobic volume already synced from Google Health (`weeklyAzm`, `cardioMin72h`, `climbingMin72h`).
 */
function resolveCardioPrescription(split, cardioProfile, targetMinutes, meso, athlete) {
  if (split.cardioMode === 'dedicated') {
    const mins = Math.max(15, Math.min(targetMinutes - 12, cardioProfile.dedicatedMin));
    const hb = getHrBand(athlete, 0.6, 0.7);
    return {
      cardioMin: mins,
      protocol: 'zone2',
      hrBand: hb,
      cue: `Steady conversational pace (${hb.min}–${hb.max} bpm)`,
      heroLabel: `Steady Zone 2 · ${hb.min}–${hb.max} bpm`,
    };
  }

  if (cardioProfile.finisherMin <= 0) {
    return { cardioMin: 0, protocol: 'none', hrBand: null, cue: '', heroLabel: '' };
  }

  const weeklyAzm = Number(athlete?.weeklyAzm) || 0;
  const cardio72h = Number(athlete?.cardioMin72h) || 0;
  const climb72h = Number(athlete?.climbingMin72h) || 0;

  const wantsFatLoss = hasAthleteGoal(athlete, 'fat_loss') || cardioProfile.id === 'fat_burn';
  const wantsMuscle = hasAthleteGoal(athlete, 'hypertrophy') && !hasAthleteGoal(athlete, 'max_strength');
  const wantsEndurance = hasAthleteGoal(athlete, 'endurance');

  // Respect Zone 2 Fat Burn preference (unless Cardio & Stamina is explicitly combined) & avoid VO2 intervals on deloads
  const wantsVo2 =
    split.cardioMode === 'vo2_4x3' &&
    !meso.deload &&
    (wantsEndurance || (cardioProfile.id === 'cardio_health' && !wantsFatLoss));

  if (!wantsVo2) {
    // If athlete already banked heavy external aerobic volume via Google Health, prioritize lifting recovery
    if (
      !wantsFatLoss &&
      !wantsEndurance &&
      (weeklyAzm >= 220 || cardio72h >= 75 || cardio72h + climb72h >= 160)
    ) {
      return { cardioMin: 0, protocol: 'none', hrBand: null, cue: '', heroLabel: '' };
    }

    let mins =
      targetMinutes <= 34
        ? 6
        : wantsFatLoss && wantsMuscle
        ? targetMinutes >= 55
          ? 15
          : 11
        : wantsFatLoss || wantsEndurance
        ? targetMinutes >= 55
          ? 16
          : 14
        : wantsMuscle
        ? targetMinutes >= 55
          ? 10
          : 8
        : targetMinutes >= 55
        ? 12
        : 10;

    if (!wantsFatLoss && !wantsEndurance && (weeklyAzm >= 150 || cardio72h >= 45)) {
      mins = Math.max(6, mins - 4);
    }

    const hb = getHrBand(athlete, 0.6, 0.7);
    return {
      cardioMin: mins,
      protocol: 'zone2',
      hrBand: hb,
      cue: `Steady conversational pace (${hb.min}–${hb.max} bpm)`,
      heroLabel: `Steady Zone 2 · ${hb.min}–${hb.max} bpm`,
    };
  }

  // Coherent VO2max intervals scaled to available duration & external cardio fatigue
  const hb = getHrBand(athlete, 0.82, 0.92);
  if (cardio72h >= 90 || weeklyAzm >= 280 || targetMinutes <= 38) {
    return {
      cardioMin: 8,
      protocol: 'vo2_4x1',
      hrBand: hb,
      cue: `4 rounds: 1 min hard (${hb.min}–${hb.max} bpm) + 1 min easy`,
      heroLabel: `4 × 1 min VO₂ · ${hb.min}–${hb.max} bpm`,
    };
  }
  if (targetMinutes >= 55) {
    return {
      cardioMin: 18,
      protocol: 'vo2_4x3',
      hrBand: hb,
      cue: `4 rounds: 3 min hard (${hb.min}–${hb.max} bpm) + 1.5 min easy`,
      heroLabel: `4 × 3 min VO₂ · ${hb.min}–${hb.max} bpm`,
    };
  }
  return {
    cardioMin: 14,
    protocol: 'vo2_3x3',
    hrBand: hb,
    cue: `3 rounds: 3 min hard (${hb.min}–${hb.max} bpm) + 1.5 min easy`,
    heroLabel: `3 × 3 min VO₂ · ${hb.min}–${hb.max} bpm`,
  };
}

function estimateSetsDurationSec(sets) {
  return sets.reduce((acc, s) => acc + 35 + (s.restSec || 90), 0);
}

function buildSplitCandidateIds(split, athlete, maxLifts) {
  if (split.cardioMode === 'dedicated') {
    return [...(split.candidates || ['m_abs_mat', 'm_reverse_fly', 'm_calf'])];
  }

  const activeGoals = normalizeAthleteGoals(athlete);
  const isLegacyBodyFocus = activeGoals.length === 1 && activeGoals[0] === 'body_focus';
  const isClimber = isClimberAthlete(athlete);
  const areas = Array.isArray(athlete.focusAreas) ? athlete.focusAreas : [];
  const hasFocus = (id) => areas.includes(id);
  const isBalanced = areas.length === 0;
  const wantsMuscle = hasAthleteGoal(athlete, 'hypertrophy');
  const wantsStrength = hasAthleteGoal(athlete, 'max_strength');

  // Preserve exact climber candidate tables when Climbing / Grip-Safe mode is active
  if (isClimber || isLegacyBodyFocus) {
    const baseCandidates =
      wantsMuscle && !wantsStrength && split.hypertrophyCandidates
        ? [...split.hypertrophyCandidates]
        : [...split.candidates];

    const hasCustomClimberFocus =
      areas.length > 0 && !(areas.length === 2 && areas.includes('pull') && areas.includes('core'));
    if (!isLegacyBodyFocus && !hasCustomClimberFocus) {
      return baseCandidates;
    }

    const keepCount = isLegacyBodyFocus ? 2 : Math.max(2, maxLifts - 1);
    const maxInject = isLegacyBodyFocus ? 2 : 1;
    const skeletonKeep = baseCandidates.slice(0, keepCount);
    const injected = [];
    const activeSet = new Set(skeletonKeep);
    const targetAreas = areas.length ? areas : ['pull', 'core'];
    const hitsArea = (m, area) =>
      area?.id === 'glutes'
        ? (m?.muscles?.glutes || 0) >= 0.85
        : area?.muscles.some((mus) => (m?.muscles?.[mus] || 0) >= 0.7);
    const splitCompatibleAreas =
      isLowerSplitId(split.id)
        ? new Set(['glutes', 'legs'])
        : split.id === 'upper_push_pull'
        ? new Set(['pull', 'push', 'core'])
        : null;

    for (const areaId of targetAreas) {
      if (injected.length >= maxInject) break;
      if (!isLegacyBodyFocus && splitCompatibleAreas && !splitCompatibleAreas.has(areaId)) continue;
      const area = FOCUS_AREAS.find((f) => f.id === areaId);
      if (!area) continue;
      const existingHits = [...activeSet].filter((id) => hitsArea(getMachineById(id), area)).length;
      if (existingHits >= (isLegacyBodyFocus ? 2 : 1)) continue;
      const pool = [...baseCandidates.map((id) => getMachineById(id)), ...GYM_MACHINES].filter(
        (m, idx, arr) =>
          m &&
          m.loadType !== 'cardio' &&
          m.id !== 'm_lower_back' &&
          !activeSet.has(m.id) &&
          arr.findIndex((x) => x?.id === m.id) === idx &&
          hitsArea(m, area)
      );
      if (pool[0]) {
        injected.push(pool[0].id);
        activeSet.add(pool[0].id);
      }
    }
    return [...new Set([...skeletonKeep, ...injected, ...baseCandidates])];
  }

  // Non-climber Weekly Split & Volume Solver:
  // Promotes Priority Areas directly INSIDE the 3- (30m), 4- (45m), or 5-lift (60m) budget
  // while guaranteeing balanced weekly Quads, Glutes, Hamstrings, Push, Pull, and varied Core.
  const legPressId =
    wantsStrength && athlete.experience === 'experienced' ? 'm_leg_press' : 'm_seated_leg_press';
  const dedup = (arr) => [...new Set(arr.filter(Boolean))];

  switch (split.id) {
    case 'finger_safe_lower': {
      if (maxLifts <= 3) {
        return hasFocus('legs') && !hasFocus('glutes')
          ? dedup([legPressId, 'm_leg_curl', 'm_leg_ext', 'm_hip_thrust', 'm_calf'])
          : dedup([legPressId, 'm_hip_thrust', 'm_leg_curl', 'm_leg_ext', 'm_calf']);
      }
      if (maxLifts === 4) {
        return hasFocus('core') || isBalanced
          ? dedup([legPressId, 'm_hip_thrust', 'm_leg_curl', 'm_abs_mat', 'm_leg_ext', 'm_calf'])
          : dedup([legPressId, 'm_hip_thrust', 'm_leg_curl', 'm_leg_ext', 'm_calf', 'm_abs_mat']);
      }
      return hasFocus('core')
        ? dedup([legPressId, 'm_hip_thrust', 'm_leg_curl', 'm_leg_ext', 'm_abs_mat', 'm_calf'])
        : dedup([legPressId, 'm_hip_thrust', 'm_leg_curl', 'm_leg_ext', 'm_calf', 'm_abs_mat']);
    }

    case 'upper_push_pull': {
      return dedup([
        'm_lat_pull',
        'm_chest_press',
        'm_low_row',
        'm_shoulder_press',
        'm_butterfly',
        'm_reverse_fly',
      ]);
    }

    case 'power_vo2': {
      if (maxLifts <= 3) {
        if (hasFocus('core')) {
          const lower3 = hasFocus('legs') && !hasFocus('glutes') ? 'm_leg_ext' : 'm_hip_thrust';
          return dedup([lower3, 'm_smith_incline', 'm_ab_crunch', 'm_pullup', 'm_leg_ext']);
        }
        return dedup([
          'm_hip_thrust',
          'm_smith_incline',
          hasFocus('legs') ? 'm_leg_ext' : 'm_pullup',
          'm_ab_crunch',
        ]);
      }
      if (maxLifts === 4) {
        if (hasFocus('glutes') && hasFocus('core')) {
          const upperSlot = hasFocus('push') ? 'm_smith_incline' : 'm_pullup';
          return dedup(['m_hip_thrust', 'm_leg_ext', upperSlot, 'm_ab_crunch', 'm_smith_incline']);
        }
        if (hasFocus('glutes') && !hasFocus('core')) {
          return dedup([
            'm_hip_thrust',
            'm_leg_ext',
            'm_smith_incline',
            hasFocus('legs') ? 'm_calf' : 'm_pullup',
            'm_ab_crunch',
          ]);
        }
        if (hasFocus('legs') && !hasFocus('core')) {
          return dedup(['m_leg_ext', 'm_calf', 'm_smith_incline', 'm_pullup', 'm_hip_thrust']);
        }
        return dedup(['m_leg_ext', 'm_smith_incline', 'm_pullup', 'm_ab_crunch', 'm_hip_thrust']);
      }
      // 60m (5 lifts): place Core ahead of 2nd upper lift so 4-set hypertrophy VO2 budgets still keep Core
      if (hasFocus('legs') && !hasFocus('core')) {
        return dedup(['m_hip_thrust', 'm_leg_ext', 'm_pullup', 'm_smith_incline', 'm_calf', 'm_ab_crunch']);
      }
      return dedup(['m_hip_thrust', 'm_leg_ext', 'm_pullup', 'm_ab_crunch', 'm_smith_incline', 'm_calf']);
    }

    case 'full_body_a': {
      if (maxLifts <= 3) {
        return dedup([legPressId, 'm_chest_press', 'm_lat_pull', 'm_leg_curl', 'm_abs_mat']);
      }
      if (maxLifts === 4 && hasFocus('core')) {
        return dedup([legPressId, 'm_chest_press', 'm_lat_pull', 'm_abs_mat', 'm_leg_curl']);
      }
      return dedup([legPressId, 'm_chest_press', 'm_lat_pull', 'm_leg_curl', 'm_abs_mat']);
    }

    case 'full_body_b': {
      if (maxLifts <= 3) {
        return hasFocus('core')
          ? dedup(['m_hip_thrust', 'm_low_row', 'm_ab_crunch', 'm_smith_incline', 'm_leg_ext'])
          : dedup(['m_hip_thrust', 'm_smith_incline', 'm_low_row', 'm_leg_ext', 'm_ab_crunch']);
      }
      if (maxLifts === 4 && (hasFocus('core') || isBalanced)) {
        return dedup(['m_hip_thrust', 'm_smith_incline', 'm_low_row', 'm_ab_crunch', 'm_leg_ext']);
      }
      return dedup(['m_hip_thrust', 'm_smith_incline', 'm_low_row', 'm_leg_ext', 'm_ab_crunch']);
    }

    case 'lower_a': {
      if (maxLifts <= 3) {
        return dedup([legPressId, 'm_hip_thrust', 'm_leg_curl', 'm_abs_mat', 'm_calf']);
      }
      if (maxLifts === 4 && hasFocus('legs') && !hasFocus('core')) {
        return dedup([legPressId, 'm_hip_thrust', 'm_leg_curl', 'm_calf', 'm_abs_mat']);
      }
      if (maxLifts >= 5) {
        return dedup([legPressId, 'm_hip_thrust', 'm_leg_curl', 'm_calf', 'm_abs_mat', 'm_leg_ext']);
      }
      return dedup([legPressId, 'm_hip_thrust', 'm_leg_curl', 'm_abs_mat', 'm_calf']);
    }

    case 'upper_a': {
      return dedup(['m_lat_pull', 'm_chest_press', 'm_low_row', 'm_shoulder_press', 'm_butterfly', 'm_reverse_fly']);
    }

    case 'lower_b': {
      if (maxLifts <= 3) {
        return hasFocus('core')
          ? dedup(['m_hip_thrust', 'm_leg_ext', 'm_ab_crunch', 'm_leg_curl'])
          : dedup(['m_hip_thrust', 'm_leg_ext', 'm_leg_curl', 'm_ab_crunch']);
      }
      if (maxLifts === 4 && hasFocus('legs') && !hasFocus('core')) {
        return dedup(['m_hip_thrust', legPressId, 'm_leg_ext', 'm_calf', 'm_leg_curl']);
      }
      if (maxLifts >= 5) {
        return dedup(['m_hip_thrust', legPressId, 'm_leg_ext', 'm_leg_curl', 'm_ab_crunch', 'm_calf']);
      }
      return dedup(['m_hip_thrust', 'm_leg_ext', 'm_leg_curl', 'm_ab_crunch', legPressId]);
    }

    case 'upper_b': {
      return hasFocus('push')
        ? dedup(['m_pullup', 'm_smith_incline', 'm_low_row', 'm_shoulder_press', 'm_reverse_fly', 'm_butterfly'])
        : dedup(['m_pullup', 'm_smith_incline', 'm_low_row', 'm_reverse_fly', 'm_shoulder_press', 'm_butterfly']);
    }

    default:
      return [...(split.candidates || [])];
  }
}

export function createDynamicSession(state, options = {}) {
  const now = options.now || Date.now();
  const athlete = state.athlete;
  const unit = state.settings?.unit || 'kg';
  const floorOverrides = state.floorOverrides || {};
  const readiness = evaluateReadiness(athlete, options.liveWearable || null, now);
  const rec = recommendTodaySplit(athlete, readiness, now);

  const requestedSplit = normalizeSplitId(options.splitOverride) || rec.splitId;
  const split = getSplitTemplateById(requestedSplit);
  const targetMinutes = Number(options.durationMin || athlete.targetMinutes) || 45;
  const cardioProfile = CARDIO_PROFILES[athlete.cardioGoal] || CARDIO_PROFILES.cardio_health;
  const meso = getMesocyclePhase(athlete.mesocycle?.week || 1, athlete);
  const activeGoals = normalizeAthleteGoals(athlete);

  const cardioRx = resolveCardioPrescription(split, cardioProfile, targetMinutes, meso, athlete);
  let cardioMin = cardioRx.cardioMin;
  const warmupMin = targetMinutes <= 34 ? 4 : 5;

  const minLifts = split.cardioMode === 'dedicated' ? 2 : targetMinutes <= 34 ? 3 : 4;
  const maxLifts = split.cardioMode === 'dedicated' ? 2 : targetMinutes <= 34 ? 3 : targetMinutes >= 55 ? 5 : 4;
  const candidateIds = buildSplitCandidateIds(split, athlete, maxLifts);

  // Resolve valid, pain-safe candidate machines first
  const resolvedPool = [];
  const seenIds = new Set();
  for (const id of candidateIds) {
    if (resolvedPool.length >= 6) break;
    const prefSwap = athlete.formNotes?.[id]?.preferSwapId;
    let m = getMachineById(prefSwap || id) || getMachineById(id);
    if (!m) continue;

    const flaggedJoint = isJointFlagActive(athlete, m, now);
    if (flaggedJoint) {
      m = findBestSubstitute(m, {
        excludeIds: [...seenIds],
        painJoint: flaggedJoint,
        floorOverrides,
      });
    }

    if (m && !seenIds.has(m.id)) {
      seenIds.add(m.id);
      resolvedPool.push(m);
    }
  }

  // Exact cumulative duration budgeting so 30m / 45m / 60m sessions actually match targetMinutes!
  const chosenMachines = [];
  const athleteForRx = { ...athlete, targetMinutes };

  let runningLiftSec = 0;
  const fixedSec = (warmupMin + cardioMin) * 60;
  const ceilingSec = (targetMinutes + 4) * 60;

  for (const m of resolvedPool) {
    if (chosenMachines.length >= maxLifts) break;
    const rx = prescribeStation(m, athleteForRx, readiness, { now });
    const estLiftSec = estimateSetsDurationSec(buildLiftSets(m, rx));
    if (chosenMachines.length < minLifts || fixedSec + runningLiftSec + estLiftSec <= ceilingSec) {
      chosenMachines.push(m);
      runningLiftSec += estLiftSec;
    }
  }

  const orderedLifts = orderStationsByPriorityAndFloor(
    chosenMachines,
    derivePrimaryGoalId(activeGoals),
    floorOverrides
  );
  const warmupSeed = orderedLifts[0] || getMachineById('m_abs_mat');
  const warmupMachine = pickWarmupMachine(athlete, split.id, warmupSeed, meso, floorOverrides, now);

  const climbedRecentlyHard =
    !isLowerSplitId(split.id) &&
    athlete.recentClimbingAt &&
    now >= athlete.recentClimbingAt &&
    now - athlete.recentClimbingAt < 30 * 3600000 &&
    (Number(athlete.climbingMin72h) || 60) >= 60;

  const didMorningMaxFingers =
    !isLowerSplitId(split.id) &&
    athlete.fingerTraining?.lastMaxAt &&
    now >= Number(athlete.fingerTraining.lastMaxAt) &&
    now - Number(athlete.fingerTraining.lastMaxAt) < 18 * 3600000;

  const steps = [];
  const z12 = getHrBand(athlete, 0.45, 0.62);

  steps.push({
    id: 'step_warmup',
    type: 'warmup',
    stationId: warmupMachine.id,
    zoneCode: getZoneInfo(warmupMachine.zone).code,
    walkMeters: 0,
    durationSec: warmupMin * 60,
    hrBand: z12,
    setup: warmupMachine.setup,
    cue:
      athlete.formNotes?.[warmupMachine.id]?.pinnedCue ||
      `Easy progressive pace (${z12.min}–${z12.max} bpm) to warm joints`,
    done: false,
  });

  let prevMachine = warmupMachine;
  orderedLifts.forEach((m, idx) => {
    const rx = prescribeStation(m, athleteForRx, readiness, { now });
    // Spare forearm flexors if alternating onto an Upper split right after a long climbing session or morning Max finger pulls
    const spareGrip =
      (climbedRecentlyHard || didMorningMaxFingers) &&
      (m.jointStress?.fingers || 0) >= 0.45 &&
      rx.sets >= 3;
    if (spareGrip) rx.sets -= 1;

    const sets = buildLiftSets(m, rx);
    const walkM = distanceMeters(prevMachine, m, floorOverrides);
    const pinnedCue = athlete.formNotes?.[m.id]?.pinnedCue || '';
    steps.push({
      id: `step_lift_${idx}_${m.id}`,
      type: 'lift',
      stationId: m.id,
      zoneCode: getZoneInfo(m.zone).code,
      walkMeters: walkM,
      prevStationId: prevMachine.id,
      setup: m.setup,
      cue: pinnedCue || m.cue,
      pct1RM: rx.pct1RM,
      seedE1rm: rx.e1rm,
      isDiscounted: Boolean(rx.isDiscounted),
      sets,
      liveNote: pinnedCue
        ? `Pinned cue: ${pinnedCue}`
        : spareGrip
        ? didMorningMaxFingers && !climbedRecentlyHard
          ? 'Morning max fingers · −1 pull set & relaxed hook grip'
          : 'Recent grip load · −1 set & relaxed hook grip'
        : '',
      done: false,
    });
    prevMachine = m;
  });

  // Trim excess sets/finisher minutes when tight 30m/45m budgets exceed targetMinutes + 4m
  const computeTotalSec = (cMin) =>
    steps.reduce((sum, st) => {
      if (st.type === 'warmup') return sum + st.durationSec;
      return sum + estimateSetsDurationSec(st.sets);
    }, 0) +
    (cMin >= 6 ? cMin * 60 : 0);

  if (split.cardioMode !== 'dedicated') {
    const allowedOverMin = targetMinutes <= 34 ? 2 : 4;
    let overSec = computeTotalSec(cardioMin) - (targetMinutes + allowedOverMin) * 60;
    if (overSec > 0 && cardioMin > 6 && !String(cardioRx.protocol || '').startsWith('vo2')) {
      const trimCardioMin = Math.min(cardioMin - 6, Math.ceil(overSec / 60));
      cardioMin -= trimCardioMin;
      overSec = computeTotalSec(cardioMin) - (targetMinutes + allowedOverMin) * 60;
    }
    if (overSec > 120 && targetMinutes <= 34 && cardioMin > 0 && cardioProfile.id !== 'fat_burn' && !String(cardioRx.protocol || '').startsWith('vo2')) {
      cardioMin = 0;
      overSec = computeTotalSec(0) - (targetMinutes + allowedOverMin) * 60;
    }
    // Trim 1 working set from lowest-priority/tail lifts if still over target budget (preserving >=2 work sets, or >=1 on deload)
    const minWorkFloor = meso.deload ? 1 : 2;
    for (let pass = 0; pass < 2 && overSec > 60; pass += 1) {
      for (let i = steps.length - 1; i >= 1 && overSec > 60; i -= 1) {
        const st = steps[i];
        if (st.type !== 'lift') continue;
        const workSets = st.sets.filter((s) => s.kind === 'work');
        const floor = pass === 0 ? Math.max(minWorkFloor, 3) - 1 : minWorkFloor;
        if (workSets.length > Math.max(minWorkFloor, floor)) {
          const popped = st.sets.pop();
          overSec -= 35 + (popped?.restSec || 90);
        }
      }
    }
  }

  if (cardioMin >= 6) {
    const cardioM = pickCardioMachine(athlete, cardioRx.protocol, meso, floorOverrides, now);
    const walkM = distanceMeters(prevMachine, cardioM, floorOverrides);

    steps.push({
      id: 'step_cardio',
      type: 'cardio',
      protocol: cardioRx.protocol,
      heroLabel: cardioRx.heroLabel,
      stationId: cardioM.id,
      zoneCode: getZoneInfo(cardioM.zone).code,
      walkMeters: walkM,
      prevStationId: prevMachine.id,
      durationSec: cardioMin * 60,
      hrBand: cardioRx.hrBand,
      setup: cardioM.setup,
      cue: cardioRx.cue,
      done: false,
    });
  }

  attachPartnerAssignments(steps, athlete, state.partner, floorOverrides, unit, now);

  const estSec = steps.reduce((sum, st) => {
    if (st.type === 'warmup' || st.type === 'cardio') return sum + st.durationSec;
    return sum + estimateSetsDurationSec(st.sets);
  }, 0);

  const splitMeta = resolveSplitDisplayMeta(split, athlete, { ...cardioRx, cardioMin });

  return {
    id: `sess_${now}`,
    createdAt: now,
    startedAt: null,
    phase: 'briefing',
    splitId: split.id,
    splitCode: splitMeta.code,
    splitName: splitMeta.name,
    splitReason: options.splitOverride ? meso.summary : rec.reason,
    mesoWeek: meso.week,
    mesoBlock: meso.block,
    mesoName: meso.name,
    mesoSummary: meso.summary,
    isDeload: Boolean(meso.deload),
    isDiscounted: Boolean(meso.deload || readiness.loadMult < 1.0),
    readiness,
    durationTargetMin: targetMinutes,
    estimatedMin: Math.max(15, Math.round(estSec / 60)),
    currentStepIndex: 0,
    busyIds: [],
    adaptations: [],
    steps,
  };
}

export function getActiveStep(session) {
  if (!session?.steps?.length) return null;
  const idx = Math.max(0, Math.min(session.steps.length - 1, session.currentStepIndex || 0));
  return session.steps[idx] || null;
}

export function getCurrentSetInfo(step) {
  if (!step || step.type !== 'lift') return null;
  const idx = step.sets.findIndex((s) => !s.done);
  if (idx === -1) return null;
  const workSets = step.sets.filter((s) => s.kind === 'work');
  const current = step.sets[idx];
  const workNumber = current.kind === 'work' ? workSets.indexOf(current) + 1 : 0;
  return {
    arrayIndex: idx,
    set: current,
    isWarmup: current.kind === 'warmup',
    workNumber,
    totalWorkSets: workSets.length,
    isLastSetOfStep: idx === step.sets.length - 1,
  };
}

function recomputeWalkDistances(session, floorOverrides = {}) {
  let prev = null;
  for (const st of session.steps) {
    const m = getMachineById(st.stationId);
    if (prev && m) {
      st.walkMeters = distanceMeters(prev, m, floorOverrides);
      st.prevStationId = prev.id;
    } else {
      st.walkMeters = 0;
    }
    if (m) prev = m;
  }
}

function findNextUndoneStepIndex(steps = [], fromIdx = 0, { includeCurrent = false } = {}) {
  const forward = steps.findIndex((st, i) => (includeCurrent ? i >= fromIdx : i > fromIdx) && !st.done);
  if (forward !== -1) return forward;
  return steps.findIndex((st, i) => i < fromIdx && !st.done);
}

/**
 * 1-Tap Rep-Count Set Logger & Live Weight Autoregulator:
 * - Disables intra-session weight increases during Deload weeks (`session.isDeload`).
 * - Marks early-failure sets (`actualReps <= repMin - 2`) so `updateAthleteLiftFromStep` uses `rir = 0`.
 * - Uses unit-clean stepping (`2.5 kg` or `5 lb`/`2.5 lb`).
 */
export function recordLiftSetAndAdapt(session, athlete, { actualReps }, unit = 'kg') {
  const step = getActiveStep(session);
  const info = getCurrentSetInfo(step);
  if (!step || !info) return null;

  const machine = getMachineById(step.stationId);
  const s = info.set;
  const repsDone = Math.max(1, Number(actualReps) || s.targetReps || 8);
  s.done = true;
  s.actualReps = repsDone;

  let restSec = s.restSec || 90;
  let coachBanner = '';

  const remainingWork = step.sets.slice(info.arrayIndex + 1).filter((x) => x.kind === 'work' && !x.done);
  const stepLbl = getStepLabel(machine, unit);
  const repMin = s.repMin || Math.max(1, s.targetReps - 1);
  const repMax = s.repMax || s.targetReps + 1;

  if (info.isWarmup) {
    const nextSet = step.sets[info.arrayIndex + 1];
    const nextLoad = nextSet ? formatLoad(machine, nextSet.weightKg, unit).primary : '';
    coachBanner = nextLoad ? `Warm-up done · Set pin/plates to ${nextLoad}` : 'Warm-up done';
    restSec = s.restSec || 50;
  } else if (machine.loadType !== 'bodyweight') {
    if (repsDone <= repMin - 2) {
      s.hitFailureEarly = true;
    }

    const prevWork = step.sets.slice(0, info.arrayIndex).filter((x) => x.kind === 'work' && x.done);
    const prevWasBorderline =
      prevWork.length > 0 && (prevWork[prevWork.length - 1].actualReps || 99) <= repMin;

    if (session.isDeload) {
      if (repsDone < repMin && remainingWork.length > 0) {
        for (const rem of remainingWork) {
          rem.weightKg = nudgeWeightKg(machine, rem.weightKg, -1, unit);
        }
        const nextStr = formatLoad(machine, remainingWork[0].weightKg, unit).primary;
        coachBanner = `Deload set · Lowered to ${nextStr} to stay light`;
        step.liveNote = coachBanner;
      } else {
        coachBanner = `Deload set ${info.workNumber}/${info.totalWorkSets} done · Keep smooth speed`;
      }
    } else if (repsDone > repMax && remainingWork.length > 0) {
      for (const rem of remainingWork) {
        rem.weightKg = nudgeWeightKg(machine, rem.weightKg, +1, unit);
      }
      const nextStr = formatLoad(machine, remainingWork[0].weightKg, unit).primary;
      coachBanner = `${repsDone} reps → Bumped to ${nextStr} for next set`;
      step.liveNote = coachBanner;
      session.adaptations.push(`${machine.shortName}: +${stepLbl} (${repsDone} reps)`);
    } else if ((repsDone <= repMin - 2 || (repsDone < repMin && prevWasBorderline)) && remainingWork.length > 0) {
      for (const rem of remainingWork) {
        rem.weightKg = nudgeWeightKg(machine, rem.weightKg, -1, unit);
      }
      restSec = Math.min(240, restSec + 20);
      const nextStr = formatLoad(machine, remainingWork[0].weightKg, unit).primary;
      coachBanner = `${repsDone} reps → Eased to ${nextStr} to stay in ${repMin}–${repMax}`;
      step.liveNote = coachBanner;
      session.adaptations.push(`${machine.shortName}: −${stepLbl} (${repsDone} reps)`);
    } else if (repsDone < repMin && remainingWork.length > 0) {
      restSec = Math.min(240, restSec + 15);
      coachBanner = `${repsDone} reps · Added +15s rest for next set`;
      step.liveNote = coachBanner;
    } else {
      coachBanner = `Set ${info.workNumber} of ${info.totalWorkSets} done · Weight is spot on`;
    }
  } else {
    if (!session.isDeload && repsDone > repMax && remainingWork.length > 0) {
      for (const rem of remainingWork) {
        rem.repMin += 2;
        rem.repMax += 2;
        rem.targetReps += 2;
      }
      coachBanner = `${repsDone} reps → Goal nudged up +2 reps`;
      step.liveNote = coachBanner;
    } else {
      coachBanner = `Set ${info.workNumber} of ${info.totalWorkSets} done`;
    }
  }

  session.lastStepDoneAt = Date.now();

  if (info.isLastSetOfStep) {
    step.done = true;
    updateAthleteLiftFromStep(athlete, step, session);
    const nextIdx = findNextUndoneStepIndex(session.steps, session.currentStepIndex);
    if (nextIdx !== -1) {
      session.currentStepIndex = nextIdx;
      const nextStep = session.steps[nextIdx];
      const nextM = getMachineById(nextStep.stationId);
      coachBanner = `${machine.shortName} complete → Walk to ${nextM.name}`;
    } else {
      session.phase = 'summary';
      session.completedAt = Date.now();
      return { finishedSession: true, restSec: 0, coachBanner: 'Workout complete' };
    }
  }

  session.phase = restSec > 0 ? 'resting' : 'active';
  return { finishedSession: false, restSec, coachBanner };
}

/**
 * 1-Tap First-Exposure Calibration Helper (runs optionally on Rest after Set 1 of an uncalibrated lift).
 */
export function applyLiftCalibration(session, athlete, level, unit = 'kg') {
  const step = getActiveStep(session);
  if (!step || step.type !== 'lift') return null;
  const machine = getMachineById(step.stationId);
  if (!machine || machine.loadType === 'cardio' || machine.loadType === 'bodyweight') return null;

  if (!athlete.lifts) athlete.lifts = {};
  const prev = athlete.lifts[machine.id] || { history: [] };
  const remaining = step.sets.filter((s) => s.kind === 'work' && !s.done);
  const refSet = remaining[0] || step.sets.filter((s) => s.kind === 'work').pop();
  if (!refSet) return null;

  if (level === 'good') {
    athlete.lifts[machine.id] = {
      ...prev,
      e1rm: resolveMachineE1rm(machine, prev),
      lastWorkingKg: refSet.weightKg,
      calibrated: true,
    };
    return `${machine.shortName} calibrated · Weight confirmed`;
  }

  const dir = level === 'easy' ? 1 : -1;
  const calSteps = machine.stackMode === 'ultra_standard' ? 4 : 2;
  let newW = refSet.weightKg;
  for (let i = 0; i < calSteps; i += 1) {
    newW = nudgeWeightKg(machine, newW, dir, unit);
  }

  for (const rem of remaining) {
    rem.weightKg = newW;
  }

  const newTotalKg = totalMechanicalKg(machine, newW);
  const newE1rm = estimate1RM(newTotalKg, refSet.targetReps || 9, refSet.rir ?? 2);
  athlete.lifts[machine.id] = {
    ...prev,
    e1rm: newE1rm,
    tareKg: machine.tareKg || 0,
    lastWeight: newW,
    lastWorkingKg: newW,
    lastRepMax: refSet.repMax || 10,
    progressionState: 'hold',
    calibrated: true,
  };

  if (dir < 0) step.isDiscounted = true;
  const loadStr = formatLoad(machine, newW, unit).primary;
  const msg = `${machine.shortName} calibrated → ${loadStr}`;
  step.liveNote = msg;
  session.adaptations.push(msg);
  return msg;
}

/**
 * Update athlete lift record using total mechanical load, effort-adjusted median e1RM
 * (eliminating Set-1 +24% phantom drift on normal inter-set fatigue), bodyweight rep progression,
 * and chronic e1RM protection on fatigued/discounted/deload sessions.
 */
function updateAthleteLiftFromStep(athlete, step, session = null) {
  const machine = getMachineById(step.stationId);
  if (!machine || machine.loadType === 'cardio') return;
  const workDone = step.sets.filter((s) => s.kind === 'work' && s.done);
  if (!workDone.length) return;

  if (!athlete.lifts) athlete.lifts = {};
  const nowTs = Math.max(Date.now(), session?.startedAt || 0, session?.createdAt || 0);
  const isDiscounted = Boolean(session?.isDeload || session?.isDiscounted || step.isDiscounted);

  // Cross-session progression for bodyweight exercises (e.g., Floor Mat Hollow Leg Lowers)
  if (machine.loadType === 'bodyweight') {
    const prevBw = athlete.lifts[machine.id] || { repBonus: 0, history: [] };
    const hitTopBw = workDone.every((s) => (s.actualReps || 0) >= (s.repMax || 14));
    const missedAllBw = workDone.every((s) => (s.actualReps || 0) < (s.repMin || 10));
    let repBonus = Math.max(0, Math.min(12, Number(prevBw.repBonus) || 0));
    if (!isDiscounted) {
      if (hitTopBw) repBonus = Math.min(12, repBonus + 2);
      else if (missedAllBw) repBonus = Math.max(0, repBonus - 2);
    }
    athlete.lifts[machine.id] = {
      e1rm: 0,
      repBonus,
      progressionState: !isDiscounted && hitTopBw ? 'step_up' : 'hold',
      calibrated: true,
      lastReps: workDone.map((x) => x.actualReps || x.targetReps),
      lastAt: nowTs,
      history: [
        ...(prevBw.history || []).slice(-11),
        { date: nowTs, e1rm: 0, weightKg: 0, repBonus, discounted: isDiscounted },
      ],
    };
    if (!isDiscounted && hitTopBw) step.e1rmGain = 1;
    return;
  }

  const prev = athlete.lifts[machine.id] || { e1rm: 0, history: [] };
  const prevE1rm = resolveMachineE1rm(machine, prev);

  const lastSet = workDone[workDone.length - 1];
  const firstWorkKg = Number(workDone[0]?.weightKg) || 0;
  const topWorkKg = Math.max(...workDone.map((s) => Number(s.weightKg) || 0));
  const repMax = lastSet.repMax || lastSet.targetReps || 10;
  const repMin = lastSet.repMin || Math.max(1, repMax - 2);

  const setsAtTop = workDone.filter((s) => Math.abs((Number(s.weightKg) || 0) - topWorkKg) < 0.05);
  const evalSets = setsAtTop.length ? setsAtTop : workDone;

  const hitTopOnAll = workDone.every((s) => (s.actualReps || 0) >= (s.repMax || repMax));
  const hitMinOnAll = evalSets.every((s) => (s.actualReps || 0) >= (s.repMin || repMin));
  const missedAllAtTop = evalSets.every((s) => (s.actualReps || 0) < (s.repMin || repMin));

  const setEstimates = [];
  let maxSuccessfulBumpEst = 0;

  for (const s of workDone) {
    const reps = s.actualReps || s.targetReps || 8;
    const sRepMin = s.repMin || Math.max(1, (s.targetReps || 8) - 1);
    const sRepMax = s.repMax || (s.targetReps || 8) + 1;
    const sTarget = s.targetReps || Math.round((sRepMin + sRepMax) / 2);
    const baseRir = Number.isFinite(Number(s.rir)) ? s.rir : 2;

    let estRir;
    if (s.hitFailureEarly || reps <= sRepMin - 2 || s.wasGrinder) {
      estRir = 0;
    } else if (reps < sRepMin) {
      estRir = Math.min(1, Math.max(0, baseRir - 1));
    } else if (reps > sRepMax) {
      estRir = Math.max(1, baseRir - 0.5);
    } else if (hitTopOnAll) {
      estRir = baseRir;
    } else {
      // Extra rep on Set 1 above midpoint when later sets dropped came from RIR reserve, not phantom 1RM growth
      estRir = Math.max(0, baseRir - Math.max(0, reps - sTarget));
    }

    const totalKg = totalMechanicalKg(machine, s.weightKg);
    const est = estimate1RM(totalKg, reps, estRir);
    setEstimates.push(est);
    if ((Number(s.weightKg) || 0) > firstWorkKg + 0.05 && reps >= sRepMin && est > maxSuccessfulBumpEst) {
      maxSuccessfulBumpEst = est;
    }
  }

  setEstimates.sort((a, b) => a - b);
  const midIdx = Math.floor(setEstimates.length / 2);
  const medianEst =
    setEstimates.length % 2 === 1
      ? setEstimates[midIdx]
      : Math.round(((setEstimates[midIdx - 1] + setEstimates[midIdx]) / 2) * 100) / 100;
  const sessionE1rm = Math.max(medianEst, maxSuccessfulBumpEst);

  let newE1rm = prevE1rm;
  let progressionState = prev.progressionState || 'hold';
  const rawPrevWork = prev.lastWorkingKg ?? prev.lastWeight;
  const hasPrevWork =
    rawPrevWork !== null &&
    rawPrevWork !== undefined &&
    Number.isFinite(Number(rawPrevWork)) &&
    (Number(rawPrevWork) > 0 || canUseZeroPlates(machine));
  const prevWorkKg = hasPrevWork ? Number(rawPrevWork) : 0;
  let lastWorkingKg = hasPrevWork ? prevWorkKg : topWorkKg;
  let lastRepMax = Number(prev.lastRepMax) || repMax;
  let beatPreviousLoad = false;

  if (isDiscounted) {
    // Protect chronic strength & progression state on deload / fatigued / light days,
    // while ALWAYS saving upward weight increases when the athlete lifts heavier!
    newE1rm = Math.max(prevE1rm, sessionE1rm);
    if (topWorkKg > prevWorkKg + 0.05 && hitMinOnAll) {
      lastWorkingKg = topWorkKg;
      lastRepMax = repMax;
      beatPreviousLoad = true;
      if (hitTopOnAll) progressionState = 'step_up';
    }
  } else {
    if (sessionE1rm >= prevE1rm || !(prevE1rm > 0)) {
      newE1rm = sessionE1rm;
    } else {
      newE1rm = Math.round((prevE1rm * 0.65 + sessionE1rm * 0.35) * 100) / 100;
    }

    if (topWorkKg > firstWorkKg + 0.05 && missedAllAtTop) {
      // Intra-session bump was slightly too ambitious -> retain starting working weight
      lastWorkingKg = firstWorkKg;
      progressionState = 'hold';
    } else {
      lastWorkingKg = topWorkKg;
      progressionState = hitTopOnAll
        ? 'step_up'
        : hitMinOnAll
        ? 'hold'
        : missedAllAtTop
        ? 'step_down'
        : 'hold';
    }
    lastRepMax = repMax;
  }

  athlete.lifts[machine.id] = {
    e1rm: newE1rm,
    tareKg: machine.tareKg || 0,
    lastWeight: lastSet.weightKg,
    lastWorkingKg,
    lastRepMax,
    progressionState,
    calibrated: Boolean(prev.calibrated || !isDiscounted || beatPreviousLoad),
    lastReps: workDone.map((x) => x.actualReps || x.targetReps),
    lastAt: nowTs,
    history: [
      ...(prev.history || []).slice(-11),
      { date: nowTs, e1rm: newE1rm, weightKg: lastSet.weightKg, discounted: isDiscounted },
    ],
  };
  step._liftRecorded = true;

  if (prevE1rm > 0 && newE1rm > prevE1rm + 0.4) {
    step.e1rmGain = Math.round((newE1rm - prevE1rm) * 10) / 10;
  } else if (!isDiscounted && hitTopOnAll) {
    step.e1rmGain = 0.5;
  }
}

export function rerouteBusyStation(session, athlete, floorOverrides = {}) {
  const idx = session.currentStepIndex;
  const curStep = session.steps[idx];
  if (!curStep) return null;

  const curMachine = getMachineById(curStep.stationId);
  if (!session.busyIds.includes(curStep.stationId)) {
    session.busyIds.push(curStep.stationId);
  }

  const candidatesAhead = session.steps
    .map((st, i) => ({ st, i }))
    .filter(
      ({ st, i }) =>
        i > idx && !st.done && st.type === 'lift' && !session.busyIds.includes(st.stationId)
    );

  if (candidatesAhead.length > 0) {
    candidatesAhead.sort(
      (a, b) =>
        distanceMeters(curMachine, getMachineById(a.st.stationId), floorOverrides) -
        distanceMeters(curMachine, getMachineById(b.st.stationId), floorOverrides)
    );
    const chosen = candidatesAhead[0];
    const [pickedStep] = session.steps.splice(chosen.i, 1);
    session.steps.splice(idx, 0, pickedStep);
    recomputeWalkDistances(session, floorOverrides);
    session.phase = 'active';
    const nextM = getMachineById(pickedStep.stationId);
    const msg = `Machine busy → Go to ${nextM.name} first (${curMachine.shortName} saved for after)`;
    session.adaptations.push(msg);
    return msg;
  }

  const usedIds = session.steps.map((s) => s.stationId);
  const sub = findBestSubstitute(curMachine, {
    excludeIds: [...usedIds, ...session.busyIds],
    fromMachine: curMachine,
    floorOverrides,
    forBusy: true,
  });

  if (sub) {
    const rx = prescribeStation(sub, athlete, session.readiness);
    curStep.stationId = sub.id;
    curStep.zoneCode = getZoneInfo(sub.zone).code;
    curStep.setup = sub.setup;
    curStep.cue = sub.cue;
    curStep.isDiscounted = Boolean(rx.isDiscounted);
    curStep.sets = buildLiftSets(sub, rx);
    recomputeWalkDistances(session, floorOverrides);
    session.phase = 'active';
    const msg = `Swapped to ${sub.name}`;
    session.adaptations.push(msg);
    return msg;
  }

  return `${curMachine.shortName} busy · No open alternative`;
}

/**
 * Propose up to `limit` concrete open replacement machines for a session step without snoozing.
 * Ranks direct movement & muscle equivalents first, excludes the occupied physical seat (e.g. Latzug Wide/Close),
 * excludes stations already in today's session, and respects active 7-day joint pain protection.
 */
export function buildStationSwapProposals(state, session, stepIndex = session?.currentStepIndex, opts = {}) {
  const { forBusy = true, limit = 3, now = Date.now() } = opts;
  if (!session || !Array.isArray(session.steps)) return [];
  const step = session.steps[stepIndex];
  const targetMachine = getMachineById(step?.stationId);
  if (!step || !targetMachine) return [];

  const athlete = state.athlete;
  const unit = state.settings?.unit || 'kg';
  const floorOverrides = state.floorOverrides || {};
  const readiness = session.readiness || evaluateReadiness(athlete, null, now);

  const usedIds = new Set(
    session.steps
      .map((s, idx) => (idx === stepIndex ? null : s.stationId))
      .filter(Boolean)
  );
  const busyIds = Array.isArray(session.busyIds) ? session.busyIds : [];
  const prevStep = stepIndex > 0 ? session.steps[stepIndex - 1] : null;
  const anchorMachine =
    session.phase === 'briefing' && !session.startedAt && prevStep
      ? getMachineById(prevStep.stationId) || targetMachine
      : targetMachine;

  const filterPool = (respectBusyList) =>
    GYM_MACHINES.filter((c) => {
      if (c.id === targetMachine.id) return false;
      if (usedIds.has(c.id)) return false;
      if (forBusy && sharesPhysicalStation(targetMachine, c)) return false;
      if (
        respectBusyList &&
        forBusy &&
        busyIds.some((bid) => sharesPhysicalStation(getMachineById(bid), c))
      ) {
        return false;
      }
      if ((targetMachine.loadType === 'cardio') !== (c.loadType === 'cardio')) return false;
      if (isJointFlagActive(athlete, c, now)) return false;
      return true;
    });

  let candidates = filterPool(true);
  if (!candidates.length) candidates = filterPool(false);
  if (!candidates.length) return [];

  const targetMuscles = Object.keys(targetMachine.muscles || {});
  const isUpperTarget = targetMachine.zone === 'push' || targetMachine.zone === 'pull';
  const doneWorkCount =
    step.type === 'lift'
      ? step.sets.filter((s) => s.kind === 'work' && s.done).length
      : 0;

  const scored = candidates.map((c) => {
    let bioScore = 0;
    const sameMovement = c.movement === targetMachine.movement;
    if (sameMovement) bioScore += 50;
    for (const mus of targetMuscles) {
      if (c.muscles?.[mus]) {
        bioScore += 30 * Math.min(targetMachine.muscles[mus], c.muscles[mus]);
      }
    }
    // 45° Sled Leg Press supports toe-press calf raises when Seated Leg Press (G7-S70) is busy
    const sledCalfMatch = targetMachine.id === 'm_calf' && c.id === 'm_leg_press';
    if (sledCalfMatch) bioScore += 26;

    const walkMeters = Math.round(distanceMeters(anchorMachine, c, floorOverrides));
    const isDirect = targetMachine.loadType === 'cardio' || bioScore >= 15;
    const isUpperCand = c.zone === 'push' || c.zone === 'pull';
    const fallbackAffinity =
      (c.zone === targetMachine.zone ? 16 : 0) + (isUpperCand === isUpperTarget ? 12 : 0);
    const totalScore = isDirect
      ? 1000 + bioScore + (c.zone === targetMachine.zone ? 8 : 0) - walkMeters * 0.8
      : fallbackAffinity + bioScore - walkMeters * 0.6;

    let matchLabel = c.muscleTag || 'Open station';
    if (sledCalfMatch) {
      matchLabel = 'Toe-press calf / legs';
    } else if (sameMovement && c.loadType !== 'cardio') {
      matchLabel = `Direct match · ${c.muscleTag}`;
    } else if (c.loadType === 'cardio') {
      matchLabel = 'Cardio alternative';
    }

    let prescription = '';
    if (step.type === 'warmup' || step.type === 'cardio') {
      const durMin = Math.max(3, Math.round((step.durationSec || 480) / 60));
      prescription =
        step.type === 'warmup'
          ? `${durMin}m warm-up`
          : `${durMin}m ${String(step.protocol || '').startsWith('vo2') ? 'VO₂' : 'Zone 2'}`;
    } else {
      const rx = prescribeStation(c, athlete, readiness, { now });
      const remSets = Math.max(1, rx.sets - doneWorkCount);
      const repStr = formatRepRange(rx.repMin, rx.repMax, rx.reps);
      const loadStr =
        c.loadType === 'bodyweight' ? 'Bodyweight' : formatLoad(c, rx.weightKg, unit).primary;
      prescription = `${remSets} × ${repStr} · ${loadStr}`;
    }

    return {
      stationId: c.id,
      name: c.name,
      shortName: c.shortName,
      muscleTag: c.muscleTag,
      walkMeters,
      isDirect,
      matchLabel,
      prescription,
      totalScore,
    };
  });

  scored.sort((a, b) => b.totalScore - a.totalScore);
  const distinct = [];
  const seenSeatGroups = new Set();
  for (const item of scored) {
    const m = getMachineById(item.stationId);
    const grp = m?.sharedSeatGroup || item.stationId;
    if (seenSeatGroups.has(grp)) continue;
    seenSeatGroups.add(grp);
    distinct.push(item);
    if (distinct.length >= limit) break;
  }
  return distinct;
}

/**
 * Replace `session.steps[stepIndex]` directly with `newStationId` (no snoozing!).
 * If 1+ working sets were already logged on the current station, preserves those logged sets
 * cleanly and inserts the replacement station right after with only the remaining sets.
 */
export function swapStepToMachine(state, session, stepIndex, newStationId, opts = {}) {
  const { markCurrentBusy = true, now = Date.now() } = opts;
  if (!session || !Array.isArray(session.steps)) return null;
  const step = session.steps[stepIndex];
  const newM = getMachineById(newStationId);
  if (!step || !newM) return null;
  const oldM = getMachineById(step.stationId) || newM;
  if (oldM.id === newM.id) return `Already on ${newM.name}`;

  if (!Array.isArray(session.busyIds)) session.busyIds = [];
  if (markCurrentBusy && !session.busyIds.includes(oldM.id)) {
    session.busyIds.push(oldM.id);
  }

  const athlete = state.athlete;
  const readiness = session.readiness || evaluateReadiness(athlete, null, now);
  const pinnedCue = athlete.formNotes?.[newM.id]?.pinnedCue || '';
  const effectiveCue = pinnedCue || newM.cue;

  const doneWorkCount =
    step.type === 'lift'
      ? step.sets.filter((s) => s.kind === 'work' && s.done).length
      : 0;

  const doneMovements = new Set(
    session.steps
      .slice(0, stepIndex)
      .filter((s) => s.done && s.type === 'lift')
      .map((s) => getMachineById(s.stationId)?.movement)
      .filter(Boolean)
  );
  if (step.type === 'lift' && step.sets.some((s) => s.done) && oldM.movement) {
    doneMovements.add(oldM.movement);
  }

  if (step.type === 'lift' && doneWorkCount > 0) {
    const origWorkTotal = step.sets.filter((s) => s.kind === 'work').length;
    step.sets = step.sets.filter((s) => s.done);
    step.done = true;

    const rx = prescribeStation(newM, athlete, readiness, { now });
    rx.warmupCount = 0;
    rx.sets = Math.max(1, origWorkTotal - doneWorkCount);
    const remSets = buildLiftSets(newM, rx);

    const newStep = {
      id: `step_swap_${now}_${newM.id}`,
      type: 'lift',
      stationId: newM.id,
      zoneCode: getZoneInfo(newM.zone).code,
      walkMeters: 0,
      prevStationId: oldM.id,
      setup: newM.setup,
      cue: effectiveCue,
      pct1RM: rx.pct1RM,
      seedE1rm: rx.e1rm,
      isDiscounted: Boolean(rx.isDiscounted),
      sets: remSets,
      liveNote: pinnedCue ? `Pinned cue: ${pinnedCue}` : '',
      done: false,
    };
    session.steps.splice(stepIndex + 1, 0, newStep);
    if (session.currentStepIndex === stepIndex) {
      session.currentStepIndex = stepIndex + 1;
    }
  } else {
    step.stationId = newM.id;
    step.zoneCode = getZoneInfo(newM.zone).code;
    step.setup = newM.setup;
    step.cue = effectiveCue;
    step.liveNote = pinnedCue ? `Pinned cue: ${pinnedCue}` : '';
    if (step.type === 'lift') {
      const rx = prescribeStation(newM, athlete, readiness, { now });
      if (session.startedAt && (!newM.compound || doneMovements.has(newM.movement))) {
        rx.warmupCount = 0;
      } else if (session.startedAt && stepIndex > 1) {
        rx.warmupCount = Math.min(1, rx.warmupCount);
      }
      step.pct1RM = rx.pct1RM;
      step.seedE1rm = rx.e1rm;
      step.isDiscounted = Boolean(rx.isDiscounted);
      step.sets = buildLiftSets(newM, rx);
    }
  }

  recomputeSessionMeta(state, session);
  if (!session.startedAt) {
    session.personalBaseSteps = cloneStepsClean(session.steps);
    session.alignedToSig = '';
  }
  if (session.phase === 'resting') {
    session.phase = 'active';
  }

  const msg = `Swapped ${oldM.shortName} → ${newM.name}`;
  if (!Array.isArray(session.adaptations)) session.adaptations = [];
  session.adaptations.push(msg);
  session.feedbackNote = msg;
  return msg;
}

export function applyPainProtection(session, athlete, jointId, floorOverrides = {}) {
  if (!athlete.jointFlags) athlete.jointFlags = {};
  athlete.jointFlags[jointId] = Date.now();

  const usedIds = new Set(session.steps.map((s) => s.stationId));
  let swappedCount = 0;

  for (let i = session.currentStepIndex; i < session.steps.length; i += 1) {
    const st = session.steps[i];
    if (st.done) continue;
    const m = getMachineById(st.stationId);
    if (!m || (m.jointStress?.[jointId] || 0) <= 0.3) continue;

    const sub = findBestSubstitute(m, {
      excludeIds: [...usedIds],
      painJoint: jointId,
      fromMachine: m,
      floorOverrides,
    });

    if (sub) {
      usedIds.add(sub.id);
      st.stationId = sub.id;
      st.zoneCode = getZoneInfo(sub.zone).code;
      st.setup = sub.setup;
      st.cue = sub.cue;
      if (st.type === 'lift') {
        const rx = prescribeStation(sub, athlete, session.readiness);
        st.isDiscounted = Boolean(rx.isDiscounted);
        st.sets = buildLiftSets(sub, rx);
      }
      swappedCount += 1;
    } else if (st.type === 'lift') {
      st.done = true;
      swappedCount += 1;
    }
  }

  recomputeWalkDistances(session, floorOverrides);

  const cur = getActiveStep(session);
  if (cur?.done) {
    const nextIdx = findNextUndoneStepIndex(session.steps, session.currentStepIndex, { includeCurrent: true });
    if (nextIdx !== -1) session.currentStepIndex = nextIdx;
    else session.phase = 'summary';
  } else if (session.phase !== 'briefing') {
    session.phase = 'active';
  }

  const msg = `Protected ${jointId.replace('_', ' ')} · Swapped ${swappedCount} exercise${swappedCount === 1 ? '' : 's'}`;
  session.adaptations.push(msg);
  return msg;
}

export function compressRemainingSession(session) {
  let trimmedSets = 0;
  for (let i = session.currentStepIndex; i < session.steps.length; i += 1) {
    const st = session.steps[i];
    if (st.done) continue;
    if (st.type === 'lift') {
      const undoneWork = st.sets.filter((s) => s.kind === 'work' && !s.done);
      if (undoneWork.length >= 3) {
        st.sets.pop();
        trimmedSets += 1;
      }
      for (const s of st.sets) {
        if (!s.done) s.restSec = Math.max(60, s.restSec - 20);
      }
    } else if (st.type === 'cardio') {
      st.durationSec = Math.max(360, Math.round(st.durationSec * 0.65));
    }
  }
  const msg = `Shortened workout: −${trimmedSets} sets & faster rest`;
  session.adaptations.push(msg);
  return msg;
}

export function applyFormAdjustment(
  session,
  athlete,
  { pinCue = '', dropLoad = false, swapToId = null, rememberSwap = false },
  floorOverrides = {},
  unit = 'kg'
) {
  const step = getActiveStep(session);
  if (!step) return null;
  if (!athlete.formNotes) athlete.formNotes = {};

  const origId = step.stationId;
  const origMachine = getMachineById(origId);
  const existingNote = athlete.formNotes[origId] || {};

  if (swapToId) {
    const sub = getMachineById(swapToId);
    if (sub) {
      athlete.formNotes[origId] = {
        ...existingNote,
        seenGuide: true,
        ...(rememberSwap ? { preferSwapId: sub.id } : {}),
      };
      step.stationId = sub.id;
      step.zoneCode = getZoneInfo(sub.zone).code;
      step.setup = sub.setup;
      step.cue = athlete.formNotes[sub.id]?.pinnedCue || sub.cue;
      step.liveNote = '';
      if (step.type === 'lift') {
        const rx = prescribeStation(sub, athlete, session.readiness);
        step.isDiscounted = Boolean(rx.isDiscounted);
        step.sets = buildLiftSets(sub, rx);
      }
      recomputeWalkDistances(session, floorOverrides);
      if (session.phase !== 'briefing') session.phase = 'active';
      const msg = `Swapped to ${sub.name}${rememberSwap ? ' (saved for next time)' : ''}`;
      session.adaptations.push(msg);
      return msg;
    }
  }

  if (pinCue) {
    athlete.formNotes[origId] = {
      ...existingNote,
      seenGuide: true,
      pinnedCue: pinCue,
    };
    step.cue = pinCue;
    step.liveNote = `Form reminder: ${pinCue}`;
  }

  if (dropLoad && step.type === 'lift' && origMachine && origMachine.loadType !== 'bodyweight') {
    const stepLbl = getStepLabel(origMachine, unit);
    step.isDiscounted = true;
    for (const s of step.sets) {
      if (!s.done) {
        s.weightKg = nudgeWeightKg(origMachine, s.weightKg, -1, unit);
      }
    }
    session.adaptations.push(`${origMachine.shortName}: −${stepLbl} for cleaner form`);
    return `Saved form tip & lowered −${stepLbl}`;
  }

  return 'Form reminder saved';
}

export function completeCurrentStep(session, athlete) {
  const step = getActiveStep(session);
  if (!step) return;
  step.done = true;
  if (step.type === 'cardio' || (step.type === 'lift' && step.sets?.some((s) => s.done))) {
    session.lastStepDoneAt = Date.now();
  }
  if (step.type === 'lift') {
    updateAthleteLiftFromStep(athlete, step, session);
  }
  const nextIdx = findNextUndoneStepIndex(session.steps, session.currentStepIndex);
  if (nextIdx !== -1) {
    session.currentStepIndex = nextIdx;
    session.phase = 'active';
  } else {
    session.phase = 'summary';
    if (!session.completedAt) session.completedAt = session.lastStepDoneAt || Date.now();
  }
}

function advanceEntityMesocycle(entity, targetDays) {
  const meso = entity.mesocycle || { week: 1, sessionInWeek: 1, totalCompleted: 0 };
  meso.totalCompleted = (meso.totalCompleted || 0) + 1;
  const usesStrengthBlock = hasAthleteGoal(entity, 'max_strength');
  const cycleLen = usesStrengthBlock ? 8 : 5;

  if (meso.sessionInWeek >= targetDays) {
    meso.sessionInWeek = 1;
    if (usesStrengthBlock && entity.inSeasonNeuralOnly) {
      meso.week = meso.week < 5 || meso.week >= 8 ? 5 : meso.week + 1;
    } else {
      meso.week = (meso.week % cycleLen) + 1;
    }
  } else {
    meso.sessionInWeek += 1;
  }
  entity.mesocycle = meso;
}

export function finalizeSessionToPlan(state, session, wearableSnap = null) {
  const athlete = state.athlete;

  const completedLifts = session.steps.filter(
    (st) => st.type === 'lift' && st.sets.some((s) => s.kind === 'work' && s.done)
  );
  const completedCardio = session.steps.filter((st) => st.type === 'cardio' && st.done);

  // Never log an empty 0-set / 0-cardio skipped workout as a completed session!
  const skippedEveryStation =
    session.phase === 'summary' &&
    session.steps.length > 0 &&
    session.steps.every((st) => st.done) &&
    completedLifts.length === 0 &&
    completedCardio.length === 0;
  if (skippedEveryStation) {
    state.activeSession = null;
    return;
  }

  const wallNow = Date.now();
  const estDurMs = Math.max(20, Number(session?.estimatedMin) || 45) * 60000;
  // Anchor workout date & duration to when the workout was actually completed (or started + estDur),
  // NEVER to the next day if the Summary screen was left open overnight before tapping Save!
  const rawEndMs =
    Number(session?.completedAt) ||
    Number(session?.lastStepDoneAt) ||
    (session?.startedAt
      ? wallNow - session.startedAt > 4 * 3600000
        ? session.startedAt + estDurMs
        : wallNow
      : Math.max(wallNow, session?.createdAt || 0));
  const now = Math.max(rawEndMs, session?.startedAt || 0);

  // Ensure partially completed lift stations (e.g. finished workout early or jumped steps) still save logged sets!
  for (const st of completedLifts) {
    if (!st._liftRecorded) {
      updateAthleteLiftFromStep(athlete, st, session);
    }
  }
  const totalSets = completedLifts.reduce(
    (sum, st) => sum + st.sets.filter((s) => s.kind === 'work' && s.done).length,
    0
  );

  const isRecoverySplit = session.splitId === 'cardio_core';
  const targetDays = Math.max(2, Number(athlete.daysPerWeek) || 3);

  // Active Recovery (`cardio_core`) NEVER overwrites `lastSplitId` or consumes a weekly strength slot!
  if (!isRecoverySplit) {
    advanceEntityMesocycle(athlete, targetDays);
    athlete.lastWorkoutAt = now;
    athlete.lastSplitId = session.splitId;
    if (!isLowerSplitId(session.splitId)) {
      athlete.lastUpperSplitId = session.splitId;
    }
    if (state.partner?.enabled) {
      if (!state.partner.lifts) state.partner.lifts = {};
      if (!session.isDeload) {
        for (const st of completedLifts) {
          const pm = st.partner?.stationId ? getMachineById(st.partner.stationId) : null;
          if (!pm || pm.loadType === 'cardio' || pm.loadType === 'bodyweight') continue;
          const prevP = state.partner.lifts[pm.id] || { hits: 0, history: [] };
          const wKg = Number(st.partner.weightKg) || pm.baselineWorkKg;
          const nextHits = (Number(prevP.hits) || 0) + 1;
          const stepUp = nextHits >= 2;
          const baseE1 = resolveMachineE1rm(pm, prevP);
          const nextW = stepUp ? stepMachineLoadKg(pm, wKg, +1) : wKg;
          const nextE1 = stepUp
            ? Math.max(baseE1, estimate1RM(totalMechanicalKg(pm, nextW), st.partner.reps || 10, 2))
            : baseE1;
          state.partner.lifts[pm.id] = {
            e1rm: nextE1,
            tareKg: pm.tareKg || 0,
            lastWeight: wKg,
            lastWorkingKg: wKg,
            lastRepMax: (st.partner.reps || 10) + 1,
            progressionState: stepUp ? 'step_up' : 'hold',
            hits: stepUp ? 0 : nextHits,
            calibrated: true,
            lastAt: now,
          };
        }
      }
      advanceEntityMesocycle(state.partner, targetDays);
    }
  } else {
    athlete.lastRecoveryAt = now;
  }

  const rawDurationSec = session.startedAt
    ? Math.max(300, Math.round((now - session.startedAt) / 1000))
    : session.estimatedMin * 60;
  const durationSec = Math.min(4 * 3600, rawDurationSec);

  state.history.unshift({
    id: session.id,
    startedAt: session.startedAt || now - durationSec * 1000,
    date: now,
    splitName: session.splitName,
    mesoWeek: session.mesoWeek,
    mesoName: session.mesoName,
    durationMin: Math.round(durationSec / 60),
    totalSets,
    avgBpm: wearableSnap?.avgBpm || null,
    peakBpm: wearableSnap?.peakBpm || null,
    estKcal: wearableSnap?.estKcal ? Math.round(wearableSnap.estKcal) : null,
    highlights: completedLifts.map((st) => {
      const m = getMachineById(st.stationId);
      const doneSets = st.sets.filter((s) => s.kind === 'work' && s.done);
      const topW = Math.max(...doneSets.map((s) => s.weightKg || 0));
      return {
        name: m.name,
        summary: `${doneSets.length}×${doneSets[0]?.actualReps || doneSets[0]?.targetReps} @ ${formatLoad(m, topW, state.settings.unit).primary}`,
        e1rmGain: st.e1rmGain || 0,
      };
    }),
  });
  state.history = state.history.slice(0, 40);
  state.activeSession = null;
}

function recomputeSessionMeta(state, session) {
  recomputeWalkDistances(session, state.floorOverrides || {});
  if (state.partner?.enabled) {
    attachPartnerAssignments(
      session.steps,
      state.athlete,
      state.partner,
      state.floorOverrides || {},
      state.settings?.unit || 'kg'
    );
  }
  const estSec = session.steps.reduce((sum, st) => {
    if (st.type === 'warmup' || st.type === 'cardio') return sum + st.durationSec;
    return sum + st.sets.reduce((sAcc, s) => sAcc + 35 + (s.restSec || 90), 0);
  }, 0);
  session.estimatedMin = Math.max(12, Math.round(estSec / 60));
}

export function swapBriefingStep(state, session, stepIndex) {
  const step = session.steps[stepIndex];
  if (!step) return null;
  const curM = getMachineById(step.stationId);
  const usedIds = session.steps.map((s) => s.stationId);
  const sub = findBestSubstitute(curM, {
    excludeIds: usedIds,
    fromMachine: curM,
    floorOverrides: state.floorOverrides || {},
  });
  if (!sub) return null;

  step.stationId = sub.id;
  step.zoneCode = getZoneInfo(sub.zone).code;
  step.setup = sub.setup;
  step.cue = state.athlete.formNotes?.[sub.id]?.pinnedCue || sub.cue;
  if (step.type === 'lift') {
    const rx = prescribeStation(sub, state.athlete, session.readiness);
    step.pct1RM = rx.pct1RM;
    step.isDiscounted = Boolean(rx.isDiscounted);
    step.sets = buildLiftSets(sub, rx);
  }
  recomputeSessionMeta(state, session);
  session.personalBaseSteps = cloneStepsClean(session.steps);
  session.alignedToSig = '';
  session.feedbackNote = `Swapped ${curM.shortName} → ${sub.shortName}`;
  return session.feedbackNote;
}

export function removeBriefingStep(state, session, stepIndex) {
  if (session.steps.length <= 2) return 'Minimum 2 blocks kept';
  const [removed] = session.steps.splice(stepIndex, 1);
  const m = getMachineById(removed?.stationId);
  recomputeSessionMeta(state, session);
  session.personalBaseSteps = cloneStepsClean(session.steps);
  session.alignedToSig = '';
  session.feedbackNote = `Removed ${m?.shortName || 'block'} · ${session.estimatedMin} min`;
  return session.feedbackNote;
}

export function buildSessionExtensionOptions(state, session, now = Date.now()) {
  const athlete = state.athlete;
  const unit = state.settings?.unit || 'kg';
  const floorOverrides = state.floorOverrides || {};
  const steps = Array.isArray(session?.steps) ? session.steps : [];
  const usedIds = new Set(steps.map((s) => s.stationId));
  const usedMovements = new Set(
    steps.map((s) => getMachineById(s.stationId)?.movement).filter(Boolean)
  );
  const lastStep = steps.length ? steps[steps.length - 1] : null;
  const lastMachine = getMachineById(lastStep?.stationId) || GYM_MACHINES[0];
  const readiness = session?.readiness || evaluateReadiness(athlete, null, now);
  const meso = getMesocyclePhase(session?.mesoWeek || athlete.mesocycle?.week || 1, athlete);
  const split = SPLIT_TEMPLATES[session?.splitId] || SPLIT_TEMPLATES.finger_safe_lower;
  const splitCandidates = buildSplitCandidateIds(split, athlete, 8);
  const isAlreadyWarm = Boolean(session?.startedAt || session?.phase === 'summary');

  const hitsFocusArea = (m) =>
    (athlete.focusAreas || []).some((areaId) => {
      const area = FOCUS_AREAS.find((f) => f.id === areaId);
      if (!area) return false;
      return area.id === 'glutes'
        ? (m.muscles?.glutes || 0) >= 0.85
        : area.muscles.some((mus) => (m.muscles?.[mus] || 0) >= 0.65);
    });

  const describeLiftOption = (m, badge = '', reason = '') => {
    const rx = prescribeStation(m, athlete, readiness, { now });
    const warmupCount = isAlreadyWarm
      ? !m.compound || usedMovements.has(m.movement)
        ? 0
        : Math.min(1, rx.warmupCount)
      : rx.warmupCount;
    const repStr = formatRepRange(rx.repMin, rx.repMax, rx.reps);
    const loadStr =
      m.loadType === 'bodyweight' ? 'Bodyweight' : formatLoad(m, rx.weightKg, unit).primary;
    const walkM = lastMachine ? distanceMeters(lastMachine, m, floorOverrides) : 0;
    const estMin = Math.max(
      4,
      Math.round((warmupCount * 85 + rx.sets * (35 + (rx.restSec || 90))) / 60)
    );
    return {
      kind: 'lift',
      stationId: m.id,
      badge,
      reason,
      sets: rx.sets,
      repStr,
      loadStr,
      prescription: `${rx.sets} × ${repStr} @ ${loadStr}`,
      estMin,
      walkM,
      alreadyDoneToday: usedIds.has(m.id),
    };
  };

  const safeLifts = GYM_MACHINES.filter(
    (m) => m.loadType !== 'cardio' && !isJointFlagActive(athlete, m, now)
  );
  const unusedLifts = safeLifts.filter((m) => !usedIds.has(m.id));
  const liftPool = unusedLifts.length ? unusedLifts : safeLifts;
  const pickedIds = new Set();
  const featuredLifts = [];

  // 1. Coach Pick: next unused station from today's split & priority goals
  const rankedSplitPool = [...liftPool].sort((a, b) => {
    const score = (m) => {
      let s = 0;
      const cIdx = splitCandidates.indexOf(m.id);
      if (cIdx >= 0) s += Math.max(12, 52 - cIdx * 5);
      if (hitsFocusArea(m)) s += 24;
      if (!usedMovements.has(m.movement)) s += 26;
      else s -= 38;
      if (m.id === 'm_lower_back') s -= 20;
      if (lastMachine) s -= distanceMeters(lastMachine, m, floorOverrides) * 0.45;
      return s;
    };
    return score(b) - score(a);
  });

  if (rankedSplitPool[0]) {
    const p1 = rankedSplitPool[0];
    pickedIds.add(p1.id);
    const reason1 = splitCandidates.includes(p1.id)
      ? 'Next station in today’s split'
      : hitsFocusArea(p1)
      ? 'Targets your priority focus'
      : 'Unworked movement pattern today';
    featuredLifts.push(describeLiftOption(p1, 'Coach Pick', reason1));
  }

  // 2. Core / Abs Finisher (or quick isolation finisher if core was already trained)
  const corePool = ['m_ab_crunch', 'm_abs_mat']
    .map((id) => liftPool.find((m) => m.id === id && !pickedIds.has(m.id)))
    .filter(Boolean)
    .sort((a, b) => {
      const aUnused = !usedIds.has(a.id) ? 1 : 0;
      const bUnused = !usedIds.has(b.id) ? 1 : 0;
      if (bUnused !== aUnused) return bUnused - aUnused;
      return (
        distanceMeters(lastMachine, a, floorOverrides) -
        distanceMeters(lastMachine, b, floorOverrides)
      );
    });

  const coreCandidate = corePool.find((m) => !usedIds.has(m.id)) || null;
  if (coreCandidate) {
    pickedIds.add(coreCandidate.id);
    featuredLifts.push(describeLiftOption(coreCandidate, 'Core', 'Quick core & trunk finisher'));
  } else {
    const isoFallback = [...liftPool]
      .filter((m) => !pickedIds.has(m.id))
      .sort((a, b) => {
        const s = (m) =>
          (!m.compound ? 25 : 0) +
          (!usedMovements.has(m.movement) ? 24 : -30) +
          (hitsFocusArea(m) ? 16 : 0) -
          (m.id === 'm_lower_back' ? 18 : 0) -
          distanceMeters(lastMachine, m, floorOverrides) * 0.4;
        return s(b) - s(a);
      })[0];
    if (isoFallback) {
      pickedIds.add(isoFallback.id);
      featuredLifts.push(describeLiftOption(isoFallback, 'Finisher', 'Low-fatigue isolation volume'));
    }
  }

  // 3. Complementary / Posture / Glute / Calf Bonus
  const bonusPool = [...liftPool]
    .filter((m) => !pickedIds.has(m.id))
    .sort((a, b) => {
      const s = (m) => {
        let val = 0;
        if (!usedMovements.has(m.movement)) val += 30;
        else val -= 35;
        if (
          [
            'm_reverse_fly',
            'm_hip_thrust',
            'm_calf',
            'm_butterfly',
            'm_rev_fly',
            'm_leg_curl',
            'm_leg_ext',
            'm_lateral_raise',
          ].includes(m.id)
        ) {
          val += 18;
        }
        if (hitsFocusArea(m)) val += 20;
        if (!m.compound) val += 10;
        if (m.id === 'm_lower_back') val -= 18;
        val -= distanceMeters(lastMachine, m, floorOverrides) * 0.4;
        return val;
      };
      return s(b) - s(a);
    });

  if (bonusPool[0]) {
    const p3 = bonusPool[0];
    pickedIds.add(p3.id);
    const reason3 =
      p3.movement === 'scapular' || p3.movement === 'rear_delt'
        ? 'Shoulder health & posture'
        : (p3.muscles?.glutes || 0) >= 0.85
        ? 'Glute & hip finisher'
        : p3.movement === 'calf'
        ? 'Lower-leg & ankle resilience'
        : 'Extra hypertrophy volume';
    featuredLifts.push(describeLiftOption(p3, 'Bonus', reason3));
  }

  // 4. Curated Cardio Extensions
  const z2Machine = pickCardioMachine(athlete, 'zone2', meso, floorOverrides, now);
  const z2Band = getHrBand(athlete, 0.6, 0.7);
  const vo2Machine = pickCardioMachine(athlete, 'vo2_3x3', meso, floorOverrides, now);
  const vo2Band = getHrBand(athlete, 0.82, 0.93);

  const featuredCardio = [
    {
      kind: 'cardio',
      stationId: z2Machine.id,
      protocol: 'zone2',
      minutes: 10,
      badge: 'Zone 2',
      title: '+10 min Zone 2 Cardio',
      reason: 'Aerobic base & recovery flush',
      prescription: `10 min · ${z2Band.min}–${z2Band.max} bpm`,
    },
    {
      kind: 'cardio',
      stationId: vo2Machine.id,
      protocol: 'vo2_3x3',
      minutes: 12,
      badge: 'VO₂max',
      title: '+12 min VO₂ Intervals',
      reason: '3 × 2.5m hard + 1.5m easy',
      prescription: `12 min · ${vo2Band.min}–${vo2Band.max} bpm`,
    },
  ];

  // 5. Full manual picker lists (all pain-safe lift & cardio stations)
  const moreLifts = safeLifts
    .filter((m) => !pickedIds.has(m.id))
    .sort((a, b) => {
      const aDone = usedIds.has(a.id) ? 1 : 0;
      const bDone = usedIds.has(b.id) ? 1 : 0;
      if (aDone !== bDone) return aDone - bDone;
      return a.name.localeCompare(b.name);
    })
    .map((m) => describeLiftOption(m, usedIds.has(m.id) ? 'Done' : '', ''));

  const allCardio = GYM_MACHINES.filter(
    (m) => m.loadType === 'cardio' && !isJointFlagActive(athlete, m, now)
  ).map((m) => ({
    kind: 'cardio',
    stationId: m.id,
    protocol: 'zone2',
    minutes: 10,
    prescription: `10 min · ${z2Band.min}–${z2Band.max} bpm`,
  }));

  return {
    featuredLifts,
    featuredCardio,
    moreLifts,
    allCardio,
  };
}

export function appendExtensionStepToSession(
  state,
  session,
  { kind = 'lift', stationId, minutes = 10, protocol = 'zone2' } = {},
  now = Date.now()
) {
  if (!session || !Array.isArray(session.steps)) return null;
  const machine = getMachineById(stationId);
  if (!machine) return null;

  const athlete = state.athlete;
  const floorOverrides = state.floorOverrides || {};
  const readiness = session.readiness || evaluateReadiness(athlete, null, now);
  const lastStep = session.steps[session.steps.length - 1] || null;
  const prevMachine = getMachineById(lastStep?.stationId) || machine;
  const walkM = distanceMeters(prevMachine, machine, floorOverrides);
  const usedMovements = new Set(
    session.steps.map((s) => getMachineById(s.stationId)?.movement).filter(Boolean)
  );
  const wasSummary = session.phase === 'summary';
  const isBriefingUnstarted = session.phase === 'briefing' && !session.startedAt;

  let addedLabel = machine.shortName || machine.name;

  if (kind === 'cardio' || machine.loadType === 'cardio') {
    const durMin = Math.max(5, Math.min(45, Number(minutes) || 10));
    const isVo2 = String(protocol || '').startsWith('vo2');
    const hrBand = isVo2
      ? getHrBand(athlete, 0.82, 0.93)
      : getHrBand(athlete, 0.6, 0.7);
    const heroLabel = isVo2
      ? `3 × 2.5m VO₂ · ${hrBand.min}–${hrBand.max} bpm`
      : `Steady Zone 2 · ${hrBand.min}–${hrBand.max} bpm`;
    const cue = isVo2
      ? `3 rounds: 2.5 min hard (${hrBand.min}–${hrBand.max} bpm) + 1.5 min easy`
      : `Conversational Zone 2 pace (${hrBand.min}–${hrBand.max} bpm)`;

    session.steps.push({
      id: `step_ext_cardio_${now}_${session.steps.length}_${machine.id}`,
      type: 'cardio',
      protocol: isVo2 ? 'vo2_3x3' : 'zone2',
      heroLabel,
      stationId: machine.id,
      zoneCode: getZoneInfo(machine.zone).code,
      walkMeters: walkM,
      prevStationId: prevMachine.id,
      durationSec: durMin * 60,
      hrBand,
      setup: machine.setup,
      cue,
      isExtension: true,
      done: false,
    });
    addedLabel = `${durMin}m ${isVo2 ? 'VO₂' : 'Zone 2'} (${machine.shortName})`;
  } else {
    const rx = prescribeStation(machine, athlete, readiness, { now });
    if (!isBriefingUnstarted) {
      if (!machine.compound || usedMovements.has(machine.movement)) {
        rx.warmupCount = 0;
      } else {
        rx.warmupCount = Math.min(1, rx.warmupCount);
      }
    }
    const sets = buildLiftSets(machine, rx);
    const pinnedCue = athlete.formNotes?.[machine.id]?.pinnedCue || '';
    session.steps.push({
      id: `step_ext_lift_${now}_${session.steps.length}_${machine.id}`,
      type: 'lift',
      stationId: machine.id,
      zoneCode: getZoneInfo(machine.zone).code,
      walkMeters: walkM,
      prevStationId: prevMachine.id,
      setup: machine.setup,
      cue: pinnedCue || machine.cue,
      pct1RM: rx.pct1RM,
      seedE1rm: rx.e1rm,
      isDiscounted: Boolean(rx.isDiscounted),
      sets,
      liveNote: pinnedCue ? `Pinned cue: ${pinnedCue}` : '',
      isExtension: true,
      done: false,
    });
    addedLabel = machine.shortName || machine.name;
  }

  recomputeSessionMeta(state, session);
  if (!Array.isArray(session.adaptations)) session.adaptations = [];
  session.adaptations.push(`Extended workout: +${addedLabel}`);

  if (isBriefingUnstarted) {
    session.personalBaseSteps = cloneStepsClean(session.steps);
    session.alignedToSig = '';
    session.feedbackNote = `Added ${addedLabel} · ${session.estimatedMin} min`;
    return `Added ${addedLabel}`;
  }

  const curStep = getActiveStep(session);
  session.completedAt = null;
  if (wasSummary || !curStep || curStep.done) {
    if (!session.startedAt) session.startedAt = now;
    session.currentStepIndex = session.steps.length - 1;
    session.phase = 'active';
    return `Bonus block ready: ${addedLabel}`;
  }

  return `Queued +${addedLabel} at end of workout`;
}

export function applyPreWorkoutFeedback(state, session, rawInput, liveWearable = null) {
  const text = String(rawInput || '').trim();
  if (!text) return null;
  const q = text.toLowerCase();
  const athlete = state.athlete;
  const notes = [];

  const timeMatch = q.match(/\b(\d{2})\s*(?:m|min|mins|minutes)\b/);
  if (timeMatch || q.includes('quick') || q.includes('hurry') || q.includes('short')) {
    const mins = timeMatch ? Math.max(20, Math.min(75, parseInt(timeMatch[1], 10))) : 30;
    const rebuilt = createDynamicSession(state, {
      splitOverride: session.splitId,
      durationMin: mins,
      liveWearable,
    });
    Object.assign(session, rebuilt);
    notes.push(`${mins}m workout`);
  }

  // Grip / forearm fatigue -> switch to Lower split or swap grip-heavy stations
  if (q.includes('climb') || q.includes('boulder') || q.includes('finger') || q.includes('forearm') || q.includes('grip') || q.includes('wrist') || q.includes('skin')) {
    const rot = getAthleteSplitRotation(athlete);
    const lowerTarget = rot.find((id) => isLowerSplitId(id)) || 'finger_safe_lower';
    if (!isLowerSplitId(session.splitId) && !q.includes('upper') && (rot.some((id) => isLowerSplitId(id)) || isClimberAthlete(athlete))) {
      const rebuilt = createDynamicSession(state, {
        splitOverride: lowerTarget,
        durationMin: session.durationTargetMin,
        liveWearable,
      });
      Object.assign(session, rebuilt);
      notes.push(`Switched to ${rebuilt.splitName}`);
    } else {
      const used = new Set(session.steps.map((s) => s.stationId));
      for (const st of session.steps) {
        const m = getMachineById(st.stationId);
        if ((m?.jointStress?.fingers || 0) > 0.3) {
          const sub = findBestSubstitute(m, {
            excludeIds: [...used],
            painJoint: 'fingers',
            fromMachine: m,
            floorOverrides: state.floorOverrides || {},
          });
          if (sub) {
            used.add(sub.id);
            st.stationId = sub.id;
            st.zoneCode = getZoneInfo(sub.zone).code;
            st.setup = sub.setup;
            st.cue = sub.cue;
            if (st.type === 'lift') {
              const rx = prescribeStation(sub, athlete, session.readiness);
              st.pct1RM = rx.pct1RM;
              st.isDiscounted = Boolean(rx.isDiscounted);
              st.sets = buildLiftSets(sub, rx);
            }
          }
        }
      }
      notes.push('Grip-friendly exercises');
    }
  }

  if (q.includes('shoulder')) {
    applyPainProtection(session, athlete, 'shoulder', state.floorOverrides);
    session.phase = 'briefing';
    notes.push('Shoulder-safe swaps');
  } else if (q.includes('knee')) {
    applyPainProtection(session, athlete, 'knee', state.floorOverrides);
    session.phase = 'briefing';
    notes.push('Knee-safe swaps');
  } else if (q.includes('lower back') || q.includes('lumbar') || q.includes('back hurt') || q.includes('back sore')) {
    applyPainProtection(session, athlete, 'lower_back', state.floorOverrides);
    session.phase = 'briefing';
    notes.push('Back-safe swaps');
  }

  if (q.includes('no leg') || q.includes('skip leg') || q.includes('legs sore') || q.includes('sore legs')) {
    const rot = getAthleteSplitRotation(athlete);
    const upperTarget = rot.find((id) => getSplitTemplateById(id).family === 'upper') || 'upper_push_pull';
    const rebuilt = createDynamicSession(state, {
      splitOverride: upperTarget,
      durationMin: session.durationTargetMin,
      liveWearable,
    });
    Object.assign(session, rebuilt);
    notes.push('Upper & Core only (skipped legs)');
  }

  if (q.includes('core') || q.includes('abs')) {
    const hasCore = session.steps.some((s) => getMachineById(s.stationId)?.movement === 'core');
    if (!hasCore) {
      const coreM = getMachineById(athlete.formNotes?.m_ab_crunch?.preferSwapId || 'm_abs_mat');
      const rx = prescribeStation(coreM, athlete, session.readiness);
      const insertAt = Math.max(1, session.steps.length - (session.steps[session.steps.length - 1]?.type === 'cardio' ? 1 : 0));
      session.steps.splice(insertAt, 0, {
        id: `step_added_core_${Date.now()}`,
        type: 'lift',
        stationId: coreM.id,
        zoneCode: getZoneInfo(coreM.zone).code,
        walkMeters: 0,
        setup: coreM.setup,
        cue: coreM.cue,
        pct1RM: rx.pct1RM,
        isDiscounted: Boolean(rx.isDiscounted),
        sets: buildLiftSets(coreM, rx),
        liveNote: '',
        done: false,
      });
      notes.push(`Added ${coreM.shortName}`);
    } else {
      for (const st of session.steps) {
        if (getMachineById(st.stationId)?.movement === 'core' && st.type === 'lift') {
          const last = st.sets[st.sets.length - 1];
          if (last && st.sets.length < 5) st.sets.push({ ...last, setIndex: st.sets.length + 1 });
        }
      }
      notes.push('+1 Core set');
    }
  }

  if (q.includes('glute') || q.includes('butt') || q.includes('hip thrust')) {
    if (!session.steps.some((s) => s.stationId === 'm_hip_thrust')) {
      const gm = getMachineById('m_hip_thrust');
      const rx = prescribeStation(gm, athlete, session.readiness);
      session.steps.splice(1, 0, {
        id: `step_added_glute_${Date.now()}`,
        type: 'lift',
        stationId: gm.id,
        zoneCode: getZoneInfo(gm.zone).code,
        walkMeters: 0,
        setup: gm.setup,
        cue: gm.cue,
        pct1RM: rx.pct1RM,
        isDiscounted: Boolean(rx.isDiscounted),
        sets: buildLiftSets(gm, rx),
        liveNote: '',
        done: false,
      });
      notes.push('Added Hip Thrust');
    }
  }

  if (q.includes('higher rep') || q.includes('more rep')) {
    session.isDiscounted = true;
    for (const st of session.steps) {
      if (st.type !== 'lift') continue;
      st.isDiscounted = true;
      const m = getMachineById(st.stationId);
      for (const s of st.sets) {
        if (s.kind === 'work') {
          s.repMin = Math.max(10, s.repMin + 2);
          s.repMax = Math.max(12, s.repMax + 2);
          s.targetReps = Math.round((s.repMin + s.repMax) / 2);
          if (s.weightKg > 0) s.weightKg = snapMachineLoadKg(m, s.weightKg * 0.9);
        }
      }
    }
    notes.push('Higher reps (10–12+) & lighter load');
  } else if (q.includes('tired') || q.includes('sleep') || q.includes('slept') || q.includes('low energy') || q.includes('easy') || q.includes('light') || q.includes('exhaust')) {
    session.isDiscounted = true;
    for (const st of session.steps) {
      if (st.type !== 'lift') continue;
      st.isDiscounted = true;
      const m = getMachineById(st.stationId);
      const workSets = st.sets.filter((s) => s.kind === 'work');
      if (workSets.length >= 3) st.sets.pop();
      for (const s of st.sets) {
        if (s.weightKg > 0) {
          s.weightKg = snapMachineLoadKg(m, s.weightKg * 0.92, { mainPinOnly: s.kind === 'warmup' });
        }
      }
    }
    notes.push('−8% weight & −1 set (chronic 1RM protected)');
  } else if (q.includes('strong') || q.includes('fresh') || q.includes('heavy') || q.includes('push hard') || /\bmax\b/.test(q)) {
    const unit = state.settings?.unit || 'kg';
    for (const st of session.steps) {
      if (st.type !== 'lift') continue;
      const m = getMachineById(st.stationId);
      if (m?.compound && m.loadType !== 'bodyweight') {
        for (const s of st.sets) {
          if (s.kind === 'work') s.weightKg = nudgeWeightKg(m, s.weightKg, +1, unit);
        }
      }
    }
    notes.push('+Weight on main lifts');
  }

  if (q.includes('no cardio') || q.includes('skip cardio') || q.includes('weights only')) {
    const before = session.steps.length;
    session.steps = session.steps.filter((s) => s.type !== 'cardio');
    if (session.steps.length < before) notes.push('Skipped cardio');
  } else if (q.includes('only cardio')) {
    const rebuilt = createDynamicSession(state, { splitOverride: 'cardio_core', liveWearable });
    Object.assign(session, rebuilt);
    notes.push('Switched to Recovery Cardio & Core');
  } else if (q.includes('vo2') || q.includes('interval') || q.includes('more cardio') || q.includes('stairs') || q.includes('treadmill') || q.includes('run')) {
    let card = session.steps.find((s) => s.type === 'cardio');
    if (!card) {
      const hb = getHrBand(athlete, 0.6, 0.7);
      card = {
        id: 'step_cardio_added',
        type: 'cardio',
        protocol: 'zone2',
        heroLabel: `Steady Zone 2 · ${hb.min}–${hb.max} bpm`,
        stationId: 'c_climbmill',
        zoneCode: 'A',
        walkMeters: 0,
        durationSec: 720,
        hrBand: hb,
        setup: getMachineById('c_climbmill').setup,
        cue: `Steady Zone 2 (${hb.min}–${hb.max} bpm)`,
        done: false,
      };
      session.steps.push(card);
    }
    if (q.includes('stairs') || q.includes('climbmill')) {
      card.stationId = 'c_climbmill';
      card.setup = getMachineById('c_climbmill').setup;
      notes.push('Stair Climber');
    } else if (q.includes('run') || q.includes('treadmill')) {
      card.stationId = 'c_treadmill';
      card.setup = getMachineById('c_treadmill').setup;
      notes.push('Treadmill');
    }
    if (q.includes('vo2') || q.includes('interval')) {
      const hb = getHrBand(athlete, 0.82, 0.92);
      card.protocol = 'vo2_3x3';
      card.heroLabel = `3 × 3 min VO₂ · ${hb.min}–${hb.max} bpm`;
      card.durationSec = 840;
      card.hrBand = hb;
      card.cue = `3 rounds: 3 min hard (${hb.min}–${hb.max} bpm) + 1.5 min easy`;
      notes.push('VO₂max 3×3m');
    } else if (q.includes('more cardio')) {
      card.durationSec = Math.min(2100, card.durationSec + 360);
      notes.push('+6m cardio');
    }
  }

  const findMatchingStepIdx = () =>
    session.steps.findIndex((st) => {
      const m = getMachineById(st.stationId);
      if (!m) return false;
      const tokens = `${m.name} ${m.gymLabel || ''} ${m.shortName}`.toLowerCase().split(/\W+/).filter((t) => t.length >= 3);
      return tokens.some((tok) => q.includes(tok));
    });

  if (q.includes('swap') || q.includes('replace') || q.includes('change')) {
    const idx = findMatchingStepIdx();
    if (idx !== -1) {
      const res = swapBriefingStep(state, session, idx);
      if (res) notes.push(res);
    }
  } else if ((q.includes('remove') || q.includes('drop') || q.includes('skip ')) && !notes.length) {
    const idx = findMatchingStepIdx();
    if (idx !== -1) {
      const res = removeBriefingStep(state, session, idx);
      if (res) notes.push(res);
    }
  }

  if (!notes.length) notes.push('Noted · Plan ready');

  recomputeSessionMeta(state, session);
  session.personalBaseSteps = cloneStepsClean(session.steps);
  session.alignedToSig = '';
  session.feedbackNote = notes.join(' · ');
  return session.feedbackNote;
}

function cloneStepsClean(steps) {
  return (steps || []).map((st) => {
    const copy = {
      ...st,
      hrBand: st.hrBand ? { ...st.hrBand } : undefined,
      sets: Array.isArray(st.sets) ? st.sets.map((s) => ({ ...s })) : undefined,
    };
    delete copy.partner;
    delete copy.sharedMachine;
    return copy;
  });
}

function recomputeEstimatedMinutes(session) {
  const estSec = (session.steps || []).reduce((sum, st) => {
    if (st.type === 'warmup' || st.type === 'cardio') return sum + (st.durationSec || 0);
    return sum + estimateSetsDurationSec(st.sets || []);
  }, 0);
  session.estimatedMin = Math.max(12, Math.round(estSec / 60));
}

/**
 * True when two athletes can effortlessly alternate sets on the same physical station:
 * - Selectorized pin-stack machines (moving a Matrix pin + 2.3 kg dial takes ~3 seconds while resting)
 * - Bodyweight floor mat stations
 * - Plate-loaded machines ONLY if per-side plate weight is within <= 5 kg/side (one small plate);
 *   never share plate-loaded machines when stripping/loading heavy 20 kg plates every set!
 * - Cardio machines can never be shared simultaneously.
 */
export function isEasyToShareMachine(machine, myWeightKg = 0, peerWeightKg = 0) {
  if (!machine || machine.loadType === 'cardio') return false;
  if (
    machine.loadType === 'stack' ||
    machine.loadType === 'selectorized' ||
    machine.loadType === 'bodyweight'
  ) {
    return true;
  }
  if (machine.loadType === 'plate_per_side' || machine.loadType === 'plate_loaded') {
    return Math.abs((Number(myWeightKg) || 0) - (Number(peerWeightKg) || 0)) <= 5;
  }
  return false;
}

function computeBasePlanSummary(baseSteps) {
  const warm = (baseSteps || []).find((s) => s.type === 'warmup');
  const card = (baseSteps || []).find((s) => s.type === 'cardio');
  const liftCount = (baseSteps || []).filter((s) => s.type === 'lift').length;
  return {
    warmupSec: warm ? warm.durationSec || 300 : 0,
    cardioSec: card ? card.durationSec || 0 : 0,
    liftCount,
  };
}

export function buildTemporaryGroupSnapshot(state, session, now = Date.now()) {
  if (!session?.steps?.length || !state?.partnerSync?.deviceId) return null;
  if (!Array.isArray(session.personalBaseSteps) || !session.personalBaseSteps.length) {
    session.personalBaseSteps = cloneStepsClean(session.steps);
  }
  const rawName = String(state.athlete?.name || '').trim();
  const name = rawName && rawName !== 'You' ? rawName : 'Partner';
  const unit = state.settings?.unit || 'kg';

  return {
    v: 3,
    sid: state.partnerSync.deviceId,
    ts: now,
    name,
    phase: session.phase || 'briefing',
    createdAt: session.createdAt || now,
    startedAt: session.startedAt || 0,
    stepIdx: session.currentStepIndex || 0,
    estimatedMin: session.estimatedMin || 45,
    splitName: session.splitName || 'Workout',
    baseSummary: computeBasePlanSummary(session.personalBaseSteps),
    steps: session.steps.map((st) => {
      const m = getMachineById(st.stationId);
      if (st.type === 'warmup' || st.type === 'cardio') {
        const mins = Math.round((st.durationSec || 300) / 60);
        const rx = `${mins}m ${st.type === 'warmup' ? 'warm-up' : 'cardio'}`;
        return {
          t: st.type,
          id: st.stationId,
          mov: m?.movement || '',
          dur: st.durationSec || 0,
          ws: 0,
          doneWs: 0,
          wKg: 0,
          restSec: 0,
          loadStr: '',
          rx,
          pr: st.done ? '✓ Done' : rx,
          shared: false,
          done: st.done ? 1 : 0,
        };
      }
      const work = (st.sets || []).filter((s) => s.kind === 'work');
      const doneWork = work.filter((s) => s.done).length;
      const fw = work[0] || {};
      const loadStr =
        m?.loadType === 'bodyweight' ? 'BW' : formatLoad(m, fw.weightKg || 0, unit).primary;
      const rx = `${work.length}×${formatRepRange(fw.repMin, fw.repMax, fw.targetReps)} @ ${loadStr}`;
      const pr = st.done
        ? '✓ Done'
        : doneWork > 0
        ? `Set ${Math.min(work.length, doneWork + 1)}/${work.length}`
        : `Set 1/${work.length}`;
      return {
        t: 'lift',
        id: st.stationId,
        mov: m?.movement || '',
        dur: estimateSetsDurationSec(st.sets || []),
        ws: work.length,
        doneWs: doneWork,
        wKg: fw.weightKg || 0,
        restSec: fw.restSec || 90,
        loadStr,
        rx,
        pr,
        shared: Boolean(st.sharedMachine),
        done: st.done ? 1 : 0,
      };
    }),
  };
}

export function restoreSoloSessionFromGroup(state, session) {
  if (!session) return false;
  const hadGroup =
    Boolean(session.tempGroup) ||
    Boolean(session.livePartnerName) ||
    (session.steps || []).some((s) => s.partner || s.sharedMachine);

  delete session.tempGroup;
  delete session.tempGroupPeerSnap;
  session.alignedToSig = '';
  session.pacedSig = '';
  session.livePartnerName = '';

  if (session.phase === 'briefing' && Array.isArray(session.personalBaseSteps) && session.personalBaseSteps.length) {
    session.steps = cloneStepsClean(session.personalBaseSteps);
    recomputeWalkDistances(session, state.floorOverrides || {});
    recomputeEstimatedMinutes(session);
  } else {
    for (const st of session.steps || []) {
      delete st.partner;
      delete st.sharedMachine;
    }
  }
  return hadGroup;
}

function pickNeighborCardioMachine(avoidId, floorOverrides = {}) {
  const avoidM = getMachineById(avoidId);
  const cardioPool = GYM_MACHINES.filter((m) => m.loadType === 'cardio' && m.id !== avoidId);
  if (!cardioPool.length) return avoidM;
  if (!avoidM) return cardioPool[0];
  let best = cardioPool[0];
  let bestDist = Infinity;
  for (const c of cardioPool) {
    const d = distanceMeters(avoidM, c, floorOverrides);
    if (d < bestDist) {
      bestDist = d;
      best = c;
    }
  }
  return best;
}

function generatePermutations(arr) {
  if (arr.length <= 1) return [arr.slice()];
  const out = [];
  const used = new Array(arr.length).fill(false);
  const cur = [];
  function backtrack() {
    if (cur.length === arr.length) {
      out.push(cur.slice());
      return;
    }
    for (let i = 0; i < arr.length; i += 1) {
      if (used[i]) continue;
      used[i] = true;
      cur.push(arr[i]);
      backtrack();
      cur.pop();
      used[i] = false;
    }
  }
  backtrack();
  return out;
}

function adjustSoloStepsToSharedBlockBudget(
  baseSteps,
  state,
  session,
  { targetWarmupSec, targetLiftCount, targetCardioSec },
  now
) {
  const cloned = cloneStepsClean(baseSteps);
  const warmups = cloned.filter((s) => s.type === 'warmup');
  const lifts = cloned.filter((s) => s.type === 'lift');
  const cardios = cloned.filter((s) => s.type === 'cardio');

  if (warmups[0] && targetWarmupSec >= 180) {
    warmups[0].durationSec = targetWarmupSec;
  }

  // Trim tail accessory lift if over targetLiftCount, or add 1 split-native lift if 2+ lifts shorter
  while (lifts.length > targetLiftCount && lifts.length > 2) {
    lifts.pop();
  }
  if (lifts.length < targetLiftCount) {
    const split = getSplitTemplateById(session.splitId);
    const splitCandIds = buildSplitCandidateIds(split, state.athlete, targetLiftCount);
    const usedIds = new Set(lifts.map((s) => s.stationId));
    for (const candId of splitCandIds) {
      if (lifts.length >= targetLiftCount) break;
      if (usedIds.has(candId)) continue;
      const m = getMachineById(candId);
      if (!m || m.loadType === 'cardio' || isJointFlagActive(state.athlete, m, now)) continue;
      usedIds.add(m.id);
      const rx = prescribeStation(m, state.athlete, session.readiness, { now });
      rx.sets = Math.min(rx.sets, 3);
      lifts.push({
        id: `step_lift_grp_${m.id}`,
        type: 'lift',
        stationId: m.id,
        zoneCode: getZoneInfo(m.zone).code,
        walkMeters: 0,
        setup: m.setup,
        cue: state.athlete.formNotes?.[m.id]?.pinnedCue || m.cue,
        pct1RM: rx.pct1RM,
        seedE1rm: rx.e1rm,
        isDiscounted: Boolean(rx.isDiscounted),
        sets: buildLiftSets(m, rx),
        liveNote: '',
        done: false,
      });
    }
  }

  if (targetCardioSec <= 0) {
    cardios.length = 0;
  } else if (cardios[0]) {
    cardios[0].durationSec = targetCardioSec;
  } else {
    const hb = getHrBand(state.athlete, 0.6, 0.7);
    const cm = getMachineById('c_treadmill');
    cardios.push({
      id: 'step_cardio_grp',
      type: 'cardio',
      protocol: 'zone2',
      heroLabel: `Steady Zone 2 · ${hb.min}–${hb.max} bpm`,
      stationId: cm.id,
      zoneCode: getZoneInfo(cm.zone).code,
      walkMeters: 0,
      durationSec: targetCardioSec,
      hrBand: hb,
      setup: cm.setup,
      cue: `Easy cooldown alongside partner (${hb.min}–${hb.max} bpm)`,
      done: false,
    });
  }

  return [...warmups, ...lifts, ...cardios];
}

function rebuildStepForMachine(oldStep, newM, state, session, now) {
  const rx = prescribeStation(
    newM,
    { ...state.athlete, targetMinutes: session.durationTargetMin },
    session.readiness,
    { now }
  );
  const oldWorkLen = (oldStep.sets || []).filter((s) => s.kind === 'work').length;
  if (oldWorkLen >= 2) rx.sets = newM.id === 'm_lower_back' ? Math.min(2, oldWorkLen) : oldWorkLen;
  return {
    ...oldStep,
    stationId: newM.id,
    zoneCode: getZoneInfo(newM.zone).code,
    setup: newM.setup,
    cue: state.athlete.formNotes?.[newM.id]?.pinnedCue || newM.cue,
    pct1RM: rx.pct1RM,
    seedE1rm: rx.e1rm,
    isDiscounted: Boolean(rx.isDiscounted),
    sets: buildLiftSets(newM, rx),
  };
}

/**
 * Slightly adapt both athletes' individual plans so they work seamlessly together in a temporary group:
 * 1. Similar total workout time & matched warm-up / lift count / cardio duration.
 * 2. Share one machine when easy to change weights (selectorized pin-stack / bodyweight / <=5kg plate diff),
 *    or place on nearby machines (`2–6m` apart) when exercises or heavy plate loads differ.
 * 3. Adjust per-station sets/rest timeouts slightly (`±15s`) so both partners finish each block together.
 */
export function adaptSessionForTemporaryGroup(state, session, peerSnap, now = Date.now()) {
  if (!session?.steps?.length || !peerSnap || !Array.isArray(peerSnap.steps) || !peerSnap.steps.length) {
    return { changed: false, routeChanged: false, active: false };
  }

  const floorOverrides = state.floorOverrides || {};
  const peerName = String(peerSnap.name || 'Partner').trim() || 'Partner';
  session.tempGroupPeerSnap = peerSnap;

  if (!Array.isArray(session.personalBaseSteps) || !session.personalBaseSteps.length) {
    session.personalBaseSteps = cloneStepsClean(session.steps);
  }

  // Deterministic Anchor vs Follower inside temporary group
  let isAnchor = true;
  if (session.phase !== 'briefing' && peerSnap.phase === 'briefing') {
    isAnchor = true;
  } else if (session.phase === 'briefing' && peerSnap.phase !== 'briefing') {
    isAnchor = false;
  } else if (session.phase === 'briefing' && peerSnap.phase === 'briefing') {
    isAnchor = String(state.partnerSync?.deviceId || '') < String(peerSnap.sid || '');
  }

  // Compute shared block budget deterministically & symmetrically from both athletes' solo base summaries
  const myBase = computeBasePlanSummary(session.personalBaseSteps);
  const peerBase = peerSnap.baseSummary || {
    warmupSec: peerSnap.steps.find((s) => s.t === 'warmup')?.dur || 300,
    cardioSec: peerSnap.steps.find((s) => s.t === 'cardio')?.dur || 0,
    liftCount: peerSnap.steps.filter((s) => s.t === 'lift').length || 4,
  };

  const targetWarmupSec =
    myBase.warmupSec && peerBase.warmupSec
      ? Math.round((myBase.warmupSec + peerBase.warmupSec) / 120) * 60
      : Math.max(myBase.warmupSec || 0, peerBase.warmupSec || 0) || 300;
  const liftDiff = Math.abs(myBase.liftCount - peerBase.liftCount);
  const targetLiftCount = Math.max(
    2,
    Math.min(
      5,
      liftDiff === 1
        ? Math.min(myBase.liftCount, peerBase.liftCount)
        : Math.round((myBase.liftCount + peerBase.liftCount) / 2)
    )
  );
  const maxCardioSec = Math.max(myBase.cardioSec || 0, peerBase.cardioSec || 0);
  const minCardioSec = Math.min(myBase.cardioSec || 0, peerBase.cardioSec || 0);
  const targetCardioSec =
    minCardioSec > 0
      ? Math.round((myBase.cardioSec + peerBase.cardioSec) / 120) * 60
      : maxCardioSec >= 480
      ? 360
      : 0;

  let routeChanged = false;
  const budgetSig = `${targetWarmupSec}|${targetLiftCount}|${targetCardioSec}`;
  const peerRouteSig = `${budgetSig}|${peerSnap.sid}|${peerSnap.steps.map((s) => `${s.t}:${s.id}:${s.ws || 0}`).join(',')}`;

  if (session.phase === 'briefing') {
    if (isAnchor && session.alignedToSig !== budgetSig) {
      session.steps = adjustSoloStepsToSharedBlockBudget(
        session.personalBaseSteps,
        state,
        session,
        { targetWarmupSec, targetLiftCount, targetCardioSec },
        now
      );
      recomputeWalkDistances(session, floorOverrides);
      session.alignedToSig = budgetSig;
      routeChanged = true;
    } else if (!isAnchor && session.alignedToSig !== peerRouteSig) {
      const budgeted = adjustSoloStepsToSharedBlockBudget(
        session.personalBaseSteps,
        state,
        session,
        { targetWarmupSec, targetLiftCount, targetCardioSec },
        now
      );
      const warmups = budgeted.filter((s) => s.type === 'warmup');
      let lifts = budgeted.filter((s) => s.type === 'lift');
      const cardios = budgeted.filter((s) => s.type === 'cardio');

      // 1. Neighboring warm-up cardio unit (never share 1 cardio machine simultaneously)
      const peerWarmup = peerSnap.steps.find((s) => s.t === 'warmup');
      if (warmups[0] && peerWarmup && warmups[0].stationId === peerWarmup.id) {
        const altW = pickNeighborCardioMachine(peerWarmup.id, floorOverrides);
        if (altW) {
          warmups[0].stationId = altW.id;
          warmups[0].zoneCode = getZoneInfo(altW.zone).code;
          warmups[0].setup = altW.setup;
        }
      }

      // 2. Slight lift adaptation: share pin-stack machine if same movement, or swap out unshareable plate-loaded collision
      const peerLifts = peerSnap.steps.filter((s) => s.t === 'lift');
      const usedMyIds = new Set(lifts.map((s) => s.stationId));

      lifts = lifts.map((st) => {
        const curM = getMachineById(st.stationId);
        const myW = st.sets?.find((x) => x.kind === 'work')?.weightKg || 0;
        if (!curM) return st;

        // If partner has an easy-to-share selectorized/bodyweight machine for the EXACT same movement pattern
        // while ours is plate-loaded or >6m away, share that pin-stack station so they can alternate sets!
        const shareablePeerMatch = peerLifts.find((ps) => {
          const pm = getMachineById(ps.id);
          return (
            pm &&
            pm.id !== curM.id &&
            !usedMyIds.has(pm.id) &&
            pm.movement === curM.movement &&
            !isJointFlagActive(state.athlete, pm, now) &&
            isEasyToShareMachine(pm, myW, ps.wKg) &&
            (curM.loadType === 'plate_per_side' ||
              curM.loadType === 'plate_loaded' ||
              distanceMeters(curM, pm, floorOverrides) > 6)
          );
        });

        if (shareablePeerMatch) {
          const targetM = getMachineById(shareablePeerMatch.id);
          usedMyIds.delete(curM.id);
          usedMyIds.add(targetM.id);
          return rebuildStepForMachine(st, targetM, state, session, now);
        }
        return st;
      });

      // 3. Optimal permutation: reward easy machine sharing (-14) & close proximity; penalize heavy plate-loaded collisions (+5000)
      if (lifts.length >= 1 && lifts.length <= 6 && peerLifts.length >= 1) {
        const perms = generatePermutations(lifts);
        const hasCompound = lifts.some((st) => getMachineById(st.stationId)?.compound);
        let bestPerm = lifts;
        let bestCost = Infinity;

        for (const perm of perms) {
          let cost = 0;
          for (let j = 0; j < perm.length; j += 1) {
            const myM = getMachineById(perm[j].stationId);
            const myW = perm[j].sets?.find((x) => x.kind === 'work')?.weightKg || 0;
            const pStep = peerLifts[Math.min(j, peerLifts.length - 1)];
            const peerM = pStep ? getMachineById(pStep.id) : null;
            let isSharingThisSlot = false;

            if (myM && peerM) {
              if (j < peerLifts.length && myM.id === peerM.id) {
                if (isEasyToShareMachine(myM, myW, pStep.wKg)) {
                  cost -= 18; // Share pin-stack / bodyweight station & alternate sets!
                  isSharingThisSlot = true;
                } else {
                  cost += 5000; // Avoid sharing heavy plate-loaded station with different plate loads!
                }
              } else if (j < peerLifts.length && sharesPhysicalStation(myM, peerM)) {
                cost += 250; // Stagger different cam/handle setups on the same physical seat!
              } else {
                cost += distanceMeters(myM, peerM, floorOverrides) * 1.4;
                if (myM.zone === peerM.zone) cost -= 5;
              }
            }
            // Keep compound lifts ahead of unshared isolation/core lifts
            if (myM && !myM.compound && !isSharingThisSlot) {
              const laterCompounds = perm.slice(j + 1).filter((st) => getMachineById(st.stationId)?.compound).length;
              cost += laterCompounds * 16;
            }
            if (j === 0 && hasCompound && myM && !myM.compound) cost += 10;
            if (j > 0) {
              const prevM = getMachineById(perm[j - 1].stationId);
              if (prevM && myM) cost += distanceMeters(prevM, myM, floorOverrides) * 0.35;
            }
          }
          if (cost < bestCost) {
            bestCost = cost;
            bestPerm = perm;
          }
        }
        lifts = bestPerm;

        // Resolve unshareable same-slot collisions & only swap non-compound cross-wing (>18m) accessories
        const curUsed = new Set(lifts.map((s) => s.stationId));
        for (let j = 0; j < Math.min(lifts.length, peerLifts.length); j += 1) {
          const myM = getMachineById(lifts[j].stationId);
          const peerM = getMachineById(peerLifts[j].id);
          const myW = lifts[j].sets?.find((x) => x.kind === 'work')?.weightKg || 0;
          if (!myM || !peerM) continue;

          if (
            lifts[j].stationId === peerLifts[j].id &&
            !isEasyToShareMachine(myM, myW, peerLifts[j].wKg)
          ) {
            const subM = findBestSubstitute(myM, {
              excludeIds: [peerLifts[j].id, 'm_lower_back', ...curUsed],
              fromMachine: peerM,
              floorOverrides,
            });
            if (subM && !isJointFlagActive(state.athlete, subM, now)) {
              curUsed.delete(myM.id);
              curUsed.add(subM.id);
              lifts[j] = rebuildStepForMachine(lifts[j], subM, state, session, now);
            }
          } else if (lifts[j].stationId !== peerLifts[j].id && !myM.compound) {
            const curDist = distanceMeters(myM, peerM, floorOverrides);
            if (curDist > 18) {
              const excludeUnshareable = isEasyToShareMachine(peerM, myW, peerLifts[j].wKg)
                ? ['m_lower_back', ...curUsed]
                : [peerM.id, 'm_lower_back', ...curUsed];
              const subM = findBestSubstitute(myM, {
                excludeIds: excludeUnshareable,
                fromMachine: peerM,
                floorOverrides,
              });
              if (
                subM &&
                subM.movement === myM.movement &&
                !isJointFlagActive(state.athlete, subM, now) &&
                distanceMeters(subM, peerM, floorOverrides) + 6 < curDist
              ) {
                curUsed.delete(myM.id);
                curUsed.add(subM.id);
                lifts[j] = rebuildStepForMachine(lifts[j], subM, state, session, now);
              }
            }
          }
        }
      }

      // 4. Neighboring cardio finisher unit
      const peerCardio = peerSnap.steps.find((s) => s.t === 'cardio');
      if (cardios[0] && peerCardio && cardios[0].stationId === peerCardio.id) {
        const altC = pickNeighborCardioMachine(peerCardio.id, floorOverrides);
        if (altC) {
          cardios[0].stationId = altC.id;
          cardios[0].zoneCode = getZoneInfo(altC.zone).code;
          cardios[0].setup = altC.setup;
        }
      }

      // 5. Single-pass per-slot set & rest timeout alignment on Follower so blocks finish together
      const assembled = [...warmups, ...lifts, ...cardios];
      assembled.forEach((st, idx) => {
        if (st.type !== 'lift') return;
        const peerStep = peerSnap.steps[idx];
        if (!peerStep || peerStep.t !== 'lift') return;
        const myM = getMachineById(st.stationId);
        let workSets = st.sets.filter((s) => s.kind === 'work');
        const myW = workSets[0]?.weightKg || 0;
        const shared = st.stationId === peerStep.id && isEasyToShareMachine(myM, myW, peerStep.wKg);
        const peerDur = Number(peerStep.dur) || peerStep.ws * (35 + (peerStep.restSec || 90));

        // If 30m plan trimmed Follower to 2 sets while partner is doing 3 sets (~2m longer), restore 3rd set
        if (
          !session.isDeload &&
          workSets.length === 2 &&
          (peerStep.ws || 0) >= 3 &&
          peerDur - estimateSetsDurationSec(st.sets) >= 95
        ) {
          const tpl = workSets[workSets.length - 1];
          st.sets.push({ ...tpl, setIndex: st.sets.length + 1 });
          workSets = st.sets.filter((s) => s.kind === 'work');
        }

        if (shared) {
          for (const s of st.sets) {
            if (s.kind === 'work' && s.restSec < 75) s.restSec = 75;
          }
          if (!st.liveNote) {
            st.liveNote = `🔄 Share machine with ${peerName} · Alternate sets while resting`;
          }
        } else {
          const myDur = estimateSetsDurationSec(st.sets);
          const gap = peerDur - myDur;
          if (Math.abs(gap) >= 70 && workSets.length > 0) {
            const perSetDelta = gap > 0 ? 15 : -15;
            const minRest = myM?.compound ? 75 : 60;
            for (const s of st.sets) {
              if (s.kind === 'work') {
                s.restSec = Math.max(minRest, Math.min(165, (s.restSec || 90) + perSetDelta));
              }
            }
          }
        }
      });

      session.steps = assembled;
      recomputeWalkDistances(session, floorOverrides);
      session.alignedToSig = peerRouteSig;
      routeChanged = true;
    }

    // Ensure shared stations on Anchor also enforce >=75s alternating-set rest & helpful cue (single-pass per peer station list)
    const sharedSig = peerSnap.steps.map((s) => s.id).join(',');
    if (session.pacedSig !== sharedSig) {
      session.steps.forEach((st, idx) => {
        if (st.type !== 'lift') return;
        const peerStep = peerSnap.steps[idx];
        const myM = getMachineById(st.stationId);
        const myW = st.sets?.find((x) => x.kind === 'work')?.weightKg || 0;
        const shared = Boolean(
          peerStep &&
            peerStep.t === 'lift' &&
            st.stationId === peerStep.id &&
            isEasyToShareMachine(myM, myW, peerStep.wKg)
        );
        st.sharedMachine = shared;
        if (shared) {
          for (const s of st.sets) {
            if (s.kind === 'work' && s.restSec < 75) s.restSec = 75;
          }
          if (!st.liveNote) {
            st.liveNote = `🔄 Share machine with ${peerName} · Alternate sets while resting`;
          }
        }
      });
      session.pacedSig = sharedSig;
    }
  }

  recomputeEstimatedMinutes(session);

  // Attach live partner status & shared-machine badges on every step
  const prevPartnerJson = JSON.stringify(session.steps.map((s) => s.partner || null));

  session.steps.forEach((st, idx) => {
    const myM = getMachineById(st.stationId);
    const myW = st.type === 'lift' ? st.sets?.find((x) => x.kind === 'work')?.weightKg || 0 : 0;
    const isCurrentActive =
      session.phase !== 'briefing' &&
      peerSnap.phase !== 'briefing' &&
      idx === (session.currentStepIndex || 0);

    const targetPeerStep = isCurrentActive
      ? peerSnap.steps[Math.min(Number(peerSnap.stepIdx) || 0, peerSnap.steps.length - 1)]
      : peerSnap.steps[Math.min(idx, peerSnap.steps.length - 1)];

    if (!targetPeerStep) return;
    const peerM = getMachineById(targetPeerStep.id) || GYM_MACHINES[0];
    const shared =
      st.type === 'lift' &&
      targetPeerStep.t === 'lift' &&
      myM?.id === peerM.id &&
      isEasyToShareMachine(myM, myW, targetPeerStep.wKg);
    st.sharedMachine = shared;

    const dist = shared ? 0 : myM && peerM ? distanceMeters(myM, peerM, floorOverrides) : 0;

    let prescription = targetPeerStep.rx || '';
    if (isCurrentActive) {
      prescription =
        peerSnap.phase === 'resting'
          ? `Rest · ${targetPeerStep.pr || targetPeerStep.rx}`
          : targetPeerStep.pr || targetPeerStep.rx;
    }

    st.partner = {
      name: peerName,
      stationId: peerM.id,
      stationName: shared ? `Share ${peerM.shortName || peerM.name}` : peerM.shortName || peerM.name,
      distanceM: dist,
      shared,
      loadStr: targetPeerStep.loadStr || '',
      prescription,
    };
  });

  const metaChanged =
    routeChanged || JSON.stringify(session.steps.map((s) => s.partner || null)) !== prevPartnerJson;
  session.livePartnerName = peerName;

  return { changed: metaChanged, routeChanged, active: true, peerName, isAnchor };
}

/**
 * Evaluate live rest-timer adjustments so partners stay synchronized without awkward waiting:
 * - Extends rest (+20s) on a shared pin-stack machine if your partner is still actively mid-set.
 * - Extends transition rest (+25s) before walking to the next station if your partner is still finishing
 *   their last set on the current station.
 */
export function evaluatePartnerRestAdjustment(session, peerSnap, timerSnap) {
  if (!session || session.phase !== 'resting' || !timerSnap?.running || !peerSnap) return null;
  if (!Array.isArray(peerSnap.steps) || peerSnap.phase === 'summary' || peerSnap.phase === 'briefing') {
    return null;
  }
  const peerName = peerSnap.name || 'Partner';
  const myIdx = session.currentStepIndex || 0;
  const peerIdx = Number(peerSnap.stepIdx) || 0;
  const curStep = getActiveStep(session);
  const peerCurStep = peerSnap.steps[Math.min(peerIdx, peerSnap.steps.length - 1)];

  // 1. Shared machine: don't ring "Next Set" while partner is actively mid-set on the same seat
  if (
    curStep?.sharedMachine &&
    peerIdx === myIdx &&
    peerSnap.phase === 'active' &&
    timerSnap.remainingSec <= 14
  ) {
    return {
      deltaSec: 20,
      reason: `⏳ +20s · ${peerName} is on the shared machine`,
    };
  }

  // 2. Station transition: wait slightly for partner to finish previous station so you walk together
  if (myIdx > peerIdx && timerSnap.remainingSec <= 16) {
    return {
      deltaSec: 25,
      reason: `⏳ Waiting for ${peerName} (${peerCurStep?.pr || 'finishing station'})`,
    };
  }

  return null;
}

/**
 * Build a compact multi-device sync payload so a second phone can join the exact paired floor route
 * while running its own athlete profile, weights, readiness, and Google Health sync.
 */
export function buildPartnerSyncPayload(state, session) {
  if (!session?.steps?.length) return null;
  if (!session.steps.some((s) => s.partner)) {
    const tempPartner = { ...(state.partner || {}), enabled: true };
    attachPartnerAssignments(
      session.steps,
      state.athlete,
      tempPartner,
      state.floorOverrides || {},
      state.settings?.unit || 'kg'
    );
  }
  const rawHostName = String(state.athlete?.name || '').trim();
  const hostName = rawHostName && rawHostName !== 'You' ? rawHostName : 'Partner';
  return {
    v: 1,
    hostName,
    hostGoal: state.athlete?.goal || 'max_strength',
    hostFocus: state.athlete?.focusAreas || [],
    durationMin: session.durationTargetMin || 45,
    steps: session.steps.map((st) => ({
      t: st.type,
      h: st.stationId,
      p: st.partner?.stationId || st.stationId,
      d: st.durationSec || 0,
      pr: st.protocol || '',
      ws: st.type === 'lift' ? st.sets.filter((s) => s.kind === 'work').length : 0,
    })),
  };
}

/**
 * Reconstruct a native Station Deck workout on the second athlete's phone from a shared Partner Sync payload.
 * Guarantees zero machine collisions, matched block durations, and 100% personalized weights for the local user.
 */
export function buildSyncedPartnerSession(state, payload, liveWearable = null, now = Date.now()) {
  if (!payload || !Array.isArray(payload.steps) || !payload.steps.length) return null;
  const athlete = state.athlete;
  const floorOverrides = state.floorOverrides || {};
  const hostName = String(payload.hostName || 'Partner').trim() || 'Partner';

  state.partner = {
    ...(state.partner || {}),
    enabled: true,
    name: hostName,
    goal: payload.hostGoal || state.partner?.goal || 'max_strength',
    focusAreas:
      Array.isArray(payload.hostFocus) && payload.hostFocus.length
        ? payload.hostFocus
        : state.partner?.focusAreas || ['pull', 'core'],
  };

  const readiness = evaluateReadiness(athlete, liveWearable, now);
  const meso = getMesocyclePhase(athlete.mesocycle?.week || 1, athlete.goal);
  const usedMyIds = new Set();
  const steps = [];

  payload.steps.forEach((it, idx) => {
    const hostM = getMachineById(it.h) || GYM_MACHINES[0];
    let myM = getMachineById(it.p) || hostM;

    if (
      myM.id === hostM.id ||
      sharesPhysicalStation(myM, hostM) ||
      isJointFlagActive(athlete, myM, now) ||
      (it.t === 'lift' && usedMyIds.has(myM.id))
    ) {
      const sharedHostIds = GYM_MACHINES.filter((m) => sharesPhysicalStation(m, hostM)).map((m) => m.id);
      const sub = findBestSubstitute(myM, {
        excludeIds: [hostM.id, ...sharedHostIds, ...usedMyIds],
        fromMachine: hostM,
        floorOverrides,
      });
      if (sub) {
        myM = sub;
      } else if (it.t !== 'lift') {
        myM = hostM.id === 'c_treadmill' ? getMachineById('c_climbmill') : getMachineById('c_treadmill');
      }
    }

    const distToHost = distanceMeters(myM, hostM, floorOverrides);

    if (it.t === 'warmup') {
      const durSec = Math.max(180, Number(it.d) || 300);
      const z12 = getHrBand(athlete, 0.45, 0.62);
      steps.push({
        id: 'step_warmup',
        type: 'warmup',
        stationId: myM.id,
        zoneCode: getZoneInfo(myM.zone).code,
        walkMeters: 0,
        durationSec: durSec,
        hrBand: z12,
        setup: myM.setup,
        cue: `Easy progressive pace (${z12.min}–${z12.max} bpm) · Paired warm-up`,
        partner: {
          name: hostName,
          stationId: hostM.id,
          stationName: hostM.name,
          distanceM: distToHost,
          prescription: `${Math.round(durSec / 60)}m warm-up`,
        },
        done: false,
      });
      return;
    }

    if (it.t === 'cardio') {
      const durSec = Math.max(300, Number(it.d) || 600);
      const isVo2 = String(it.pr || '').startsWith('vo2');
      const band = isVo2 ? getHrBand(athlete, 0.82, 0.92) : getHrBand(athlete, 0.6, 0.7);
      steps.push({
        id: 'step_cardio',
        type: 'cardio',
        protocol: it.pr || 'zone2',
        heroLabel: isVo2 ? `VO₂ Intervals · ${band.min}–${band.max} bpm` : `Steady Zone 2 · ${band.min}–${band.max} bpm`,
        stationId: myM.id,
        zoneCode: getZoneInfo(myM.zone).code,
        walkMeters: 0,
        durationSec: durSec,
        hrBand: band,
        setup: myM.setup,
        cue: isVo2
          ? `3 min hard (${band.min}–${band.max} bpm) + 1.5 min easy`
          : `Steady conversational pace (${band.min}–${band.max} bpm)`,
        partner: {
          name: hostName,
          stationId: hostM.id,
          stationName: hostM.name,
          distanceM: distToHost,
          prescription: `${Math.round(durSec / 60)}m cardio`,
        },
        done: false,
      });
      return;
    }

    usedMyIds.add(myM.id);
    const rx = prescribeStation(myM, athlete, readiness, { now });
    if (!meso.deload && Number(it.ws) >= 2) {
      rx.sets = Math.max(2, Math.min(4, Number(it.ws)));
    }
    const sets = buildLiftSets(myM, rx);
    const pinnedCue = athlete.formNotes?.[myM.id]?.pinnedCue || '';
    steps.push({
      id: `step_lift_${idx}_${myM.id}`,
      type: 'lift',
      stationId: myM.id,
      zoneCode: getZoneInfo(myM.zone).code,
      walkMeters: 0,
      setup: myM.setup,
      cue: pinnedCue || myM.cue,
      pct1RM: rx.pct1RM,
      seedE1rm: rx.e1rm,
      isDiscounted: Boolean(rx.isDiscounted),
      sets,
      liveNote: pinnedCue ? `Pinned cue: ${pinnedCue}` : '',
      partner: {
        name: hostName,
        stationId: hostM.id,
        stationName: hostM.name,
        distanceM: distToHost,
        prescription: `${it.ws || 3} sets`,
      },
      done: false,
    });
  });

  const dummySess = { steps };
  recomputeWalkDistances(dummySess, floorOverrides);

  const estSec = steps.reduce((sum, st) => {
    if (st.type === 'warmup' || st.type === 'cardio') return sum + st.durationSec;
    return sum + estimateSetsDurationSec(st.sets);
  }, 0);

  return {
    id: `sess_partner_${now}`,
    createdAt: now,
    startedAt: null,
    phase: 'briefing',
    splitId: 'upper_push_pull',
    splitCode: 'P',
    splitName: `Partner Workout · with ${hostName}`,
    splitReason: `Side-by-side floor route · Prescribed for ${athlete.name && athlete.name !== 'You' ? athlete.name : 'your goals'}`,
    mesoWeek: meso.week,
    mesoBlock: meso.block,
    mesoName: meso.name,
    mesoSummary: meso.summary,
    isDeload: Boolean(meso.deload),
    isDiscounted: Boolean(meso.deload || readiness.loadMult < 1.0),
    readiness,
    durationTargetMin: Number(payload.durationMin) || athlete.targetMinutes || 45,
    estimatedMin: Math.max(15, Math.round(estSec / 60)),
    currentStepIndex: 0,
    busyIds: [],
    adaptations: [],
    isSyncedPartnerSession: true,
    steps,
  };
}

export { formatDurationShort };
