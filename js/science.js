/**
 * Weights — Science-Backed Periodization, Mechanical Load & Rep-Window Engine
 *
 * Implements Phase Potentiation (Issurin, 2010; DeWeese et al., 2015; Bohm et al., 2015;
 * Refalo et al., 2023; Schoenfeld et al., 2017; Murphy & Koehler, 2022):
 * - Climber 8-Week Macrocycle:
 *   - Block 1 (W1–W4): W1–W2 8–10 rep structural/myofibrillar base -> W3 6–8 rep heavy tendon-stiffening
 *     week (~77–80% 1RM) -> W4 real deload (-45% sets, -10% load). Lean legs capped at 2 sets.
 *   - Block 2 (W5–W8): Max Neural Force Realization (5–7 -> 4–6 -> 3–5 compound reps with 2-step warm-ups,
 *     lean legs kept at 2 sets, single-joint/cuff/lumbar/core protected at 10–15 reps) -> W8 taper/deload.
 * - Non-Climber 4-Week Mesocycle (W1 Base -> W2 Build -> W3 Push -> W4 Deload).
 * - Mechanical Load & Step-Aware Double Progression:
 *   - Models sled/bar tare mass (`tareKg + 2 * perSideKg`) + smooth monotonic Epley 1RM + exact inverse,
 *     with step-aware progression state so zero machines ever stall in rounding dead zones.
 */

export const GOAL_PROFILES = {
  hypertrophy: {
    id: 'hypertrophy',
    name: 'Build Muscle',
    short: 'Build Muscle',
    tagline: 'Grow & sculpt · 8–12 reps',
    compoundRestSec: 120,
    posteriorRestSec: 95,
    isolationRestSec: 75,
    priorityMovements: ['squat', 'hinge', 'vert_pull', 'horiz_push', 'horiz_pull', 'vert_push', 'knee_flex', 'knee_ext', 'pec_fly', 'calf', 'core'],
  },
  fat_loss: {
    id: 'fat_loss',
    name: 'Lose Fat',
    short: 'Lose Fat',
    tagline: 'Zone 2 burn + brisk pace',
    compoundRestSec: 105,
    posteriorRestSec: 85,
    isolationRestSec: 65,
    priorityMovements: ['squat', 'hinge', 'vert_pull', 'horiz_push', 'horiz_pull', 'vert_push', 'knee_flex', 'knee_ext', 'core'],
  },
  max_strength: {
    id: 'max_strength',
    name: 'Max Strength & Power',
    short: 'Max Strength',
    tagline: 'Force & power · 3–8 reps',
    compoundRestSec: 150,
    posteriorRestSec: 105,
    isolationRestSec: 75,
    priorityMovements: ['vert_pull', 'horiz_pull', 'knee_flex', 'squat', 'hinge', 'vert_push', 'horiz_push', 'core', 'scapular', 'calf'],
  },
  endurance: {
    id: 'endurance',
    name: 'Cardio & Stamina',
    short: 'Cardio & Health',
    tagline: 'VO₂max & heart stamina',
    compoundRestSec: 95,
    posteriorRestSec: 80,
    isolationRestSec: 60,
    priorityMovements: ['squat', 'hinge', 'vert_pull', 'horiz_push', 'horiz_pull', 'vert_push', 'knee_flex', 'core'],
  },
  body_focus: {
    id: 'body_focus',
    name: 'Target Body Parts',
    short: 'Body Focus',
    tagline: 'Extra sets on chosen areas (5w cycle)',
    legacy: true,
    compoundRestSec: 115,
    posteriorRestSec: 90,
    isolationRestSec: 70,
    priorityMovements: ['hinge', 'squat', 'vert_pull', 'horiz_pull', 'horiz_push', 'vert_push', 'knee_flex', 'core', 'scapular'],
  },
};

export const SELECTABLE_GOAL_IDS = ['hypertrophy', 'fat_loss', 'max_strength', 'endurance'];
export const SELECTABLE_GOALS = SELECTABLE_GOAL_IDS.map((id) => GOAL_PROFILES[id]);

const GOAL_ANCHOR_PRIORITY = ['max_strength', 'hypertrophy', 'fat_loss', 'endurance', 'body_focus'];

export function derivePrimaryGoalId(goalIds = []) {
  const valid = (Array.isArray(goalIds) ? goalIds : []).filter((g) => Boolean(GOAL_PROFILES[g]));
  for (const pref of GOAL_ANCHOR_PRIORITY) {
    if (valid.includes(pref)) return pref;
  }
  return 'hypertrophy';
}

/**
 * Resolve active training goals as a non-empty array while staying 100% compatible
 * with legacy profiles or tests that set `athlete.goal = '...'` directly.
 */
export function normalizeAthleteGoals(athleteOrDraft) {
  if (!athleteOrDraft) return ['max_strength'];
  if (typeof athleteOrDraft === 'string') {
    return GOAL_PROFILES[athleteOrDraft] ? [athleteOrDraft] : ['max_strength'];
  }
  const single = GOAL_PROFILES[athleteOrDraft.goal] ? athleteOrDraft.goal : '';
  const rawArr = Array.isArray(athleteOrDraft.goals)
    ? [...new Set(athleteOrDraft.goals.filter((g) => Boolean(GOAL_PROFILES[g])))]
    : [];

  if (rawArr.length > 0) {
    // If legacy code mutated `athlete.goal` directly to something outside `athlete.goals`, honor `athlete.goal`
    if (single && !rawArr.includes(single)) {
      return [single];
    }
    return rawArr;
  }
  return [single || 'max_strength'];
}

export function getSelectableGoalsForUi(athleteOrDraft) {
  const active = normalizeAthleteGoals(athleteOrDraft).map((g) => (g === 'body_focus' ? 'hypertrophy' : g));
  const unique = [...new Set(active.filter((g) => SELECTABLE_GOAL_IDS.includes(g)))];
  return unique.length ? unique : ['hypertrophy'];
}

export function hasAthleteGoal(athleteOrDraft, goalId) {
  return normalizeAthleteGoals(athleteOrDraft).includes(goalId);
}

/**
 * Determine whether climbing / grip-sport programming is active.
 * Explicit `athlete.climberMode` (true/false) wins; legacy profiles with pure `max_strength`
 * or climbing telemetry default to `true` so existing climber accounts stay untouched.
 */
export function isClimberAthlete(athleteOrDraft) {
  if (!athleteOrDraft || typeof athleteOrDraft !== 'object') return false;
  if (typeof athleteOrDraft.climberMode === 'boolean') return athleteOrDraft.climberMode;
  if (athleteOrDraft.inSeasonNeuralOnly || athleteOrDraft.recentClimbingAt) return true;
  const goals = normalizeAthleteGoals(athleteOrDraft);
  return goals.length === 1 && goals[0] === 'max_strength';
}

export function applySelectedGoals(target, nextGoalIds) {
  const cleaned = [...new Set((nextGoalIds || []).filter((g) => Boolean(GOAL_PROFILES[g])))];
  const finalGoals = cleaned.length ? cleaned : ['hypertrophy'];
  if (target && typeof target === 'object') {
    target.goals = finalGoals;
    target.goal = derivePrimaryGoalId(finalGoals);
  }
  return finalGoals;
}

export function describeAthleteGoals(athleteOrDraft) {
  const goals = normalizeAthleteGoals(athleteOrDraft);
  const set = new Set(goals);
  if (goals.length <= 1) {
    const g = GOAL_PROFILES[goals[0]] || GOAL_PROFILES.hypertrophy;
    return {
      goals,
      short: g.short,
      name: g.name,
      badge: 'Select 1 or combine',
      isMulti: false,
    };
  }
  if (set.size === 2 && set.has('hypertrophy') && set.has('fat_loss')) {
    return {
      goals,
      short: 'Body Recomp',
      name: 'Body Recomposition (Muscle + Fat Loss)',
      badge: '✓ Body Recomp · Muscle + Fat Loss',
      isMulti: true,
    };
  }
  if (set.size === 3 && set.has('hypertrophy') && set.has('fat_loss') && set.has('endurance')) {
    return {
      goals,
      short: 'Recomp + Cardio',
      name: 'Body Recomp + VO₂ Stamina',
      badge: '✓ Recomp + Cardio Stamina',
      isMulti: true,
    };
  }
  if (set.size === 2 && set.has('max_strength') && set.has('hypertrophy')) {
    return {
      goals,
      short: 'Strength + Muscle',
      name: 'Powerbuilding (Strength + Muscle)',
      badge: '✓ Strength + Hypertrophy',
      isMulti: true,
    };
  }
  if (set.size === 2 && set.has('max_strength') && set.has('fat_loss')) {
    return {
      goals,
      short: 'Lean Strength',
      name: 'Lean Strength & Fat Burn',
      badge: '✓ Lean Strength + Fat Loss',
      isMulti: true,
    };
  }
  if (set.size === 2 && set.has('fat_loss') && set.has('endurance')) {
    return {
      goals,
      short: 'Fat Loss + Cardio',
      name: 'Fat Loss & VO₂ Conditioning',
      badge: '✓ Fat Burn + Cardio Stamina',
      isMulti: true,
    };
  }
  if (set.size === 2 && set.has('hypertrophy') && set.has('endurance')) {
    return {
      goals,
      short: 'Muscle + Cardio',
      name: 'Lean Muscle & VO₂ Stamina',
      badge: '✓ Muscle + Cardio Stamina',
      isMulti: true,
    };
  }
  const labels = goals.map((id) => GOAL_PROFILES[id]?.short || id);
  const joined = labels.length <= 2 ? labels.join(' + ') : `${labels[0]} + ${labels.length - 1} more`;
  return {
    goals,
    short: joined,
    name: labels.join(' + '),
    badge: `✓ ${labels.join(' + ')}`,
    isMulti: true,
  };
}

export const FOCUS_AREAS = [
  { id: 'glutes', label: 'Glutes', muscles: ['glutes', 'hamstrings'] },
  { id: 'core', label: 'Core', muscles: ['core', 'lower_back'] },
  { id: 'pull', label: 'Back & Pull', muscles: ['lats', 'upper_back', 'biceps', 'forearms'] },
  { id: 'legs', label: 'Quads & Calves', muscles: ['quads', 'calves'] },
  { id: 'push', label: 'Chest & Shoulders', muscles: ['chest', 'shoulders', 'rear_delt'] },
];

export const CARDIO_PROFILES = {
  cardio_health: {
    id: 'cardio_health',
    name: 'Heart Health & VO₂max',
    short: 'VO₂ + Zone 2',
    finisherMin: 12,
    dedicatedMin: 24,
  },
  fat_burn: {
    id: 'fat_burn',
    name: 'Zone 2 Fat Burn',
    short: 'Zone 2',
    finisherMin: 15,
    dedicatedMin: 28,
  },
  minimal: {
    id: 'minimal',
    name: 'Warm-up Only',
    short: 'Warm-up Only',
    finisherMin: 0,
    dedicatedMin: 20,
  },
};

export const PAIN_LOCATIONS = [
  { id: 'fingers', label: 'Hands / Grip / Wrists' },
  { id: 'shoulder', label: 'Shoulder' },
  { id: 'lower_back', label: 'Lower Back' },
  { id: 'knee', label: 'Knee' },
];

/**
 * 8-Week 2-Block Climber Macrocycle:
 * - Weeks 1–4 = Block 1 (W1–W2 8–10 Structural Base -> W3 6–8 Heavy Force/Tendon Strain Bridge -> W4 Deload)
 * - Weeks 5–8 = Block 2 (W5 5–7 Bridge -> W6 4–6 Force -> W7 3–5 Neural Peak -> W8 Deload)
 */
export const MESOCYCLE_WEEKS = {
  1: { week: 1, totalWeeks: 8, block: 1, blockName: 'Base Phase', name: 'Base W1', headerTag: 'Base · W1/8', summary: '8–10 rep structural & muscle base', compoundWindow: [8, 10], posteriorWindow: [10, 12], isolationWindow: [12, 15], loadDelta: 0.0, setMult: 1.0, rir: 2, deload: false },
  2: { week: 2, totalWeeks: 8, block: 1, blockName: 'Base Phase', name: 'Build W2', headerTag: 'Base · W2/8', summary: '8–10 rep progressive base', compoundWindow: [8, 10], posteriorWindow: [10, 12], isolationWindow: [12, 15], loadDelta: 0.02, setMult: 1.0, rir: 2, deload: false },
  3: { week: 3, totalWeeks: 8, block: 1, blockName: 'Base Phase', name: 'Heavy W3', headerTag: 'Heavy · W3/8', summary: '6–8 rep heavy force & tendon strain', compoundWindow: [6, 8], posteriorWindow: [8, 10], isolationWindow: [12, 15], loadDelta: 0.02, setMult: 1.0, rir: 1, deload: false },
  4: { week: 4, totalWeeks: 8, block: 1, blockName: 'Base Deload', name: 'Deload W4', headerTag: 'Deload · W4/8', summary: 'Light recovery week (−45% sets, −10% load)', compoundWindow: [8, 8], posteriorWindow: [8, 10], isolationWindow: [12, 12], loadDelta: -0.10, setMult: 0.5, rir: 3, deload: true },
  5: { week: 5, totalWeeks: 8, block: 2, blockName: 'Neural Strength', name: 'Bridge W5', headerTag: 'Neural · W5/8', summary: '5–7 rep heavy strength bridge', compoundWindow: [5, 7], posteriorWindow: [6, 8], isolationWindow: [10, 12], loadDelta: 0.0, setMult: 1.0, rir: 2, deload: false },
  6: { week: 6, totalWeeks: 8, block: 2, blockName: 'Neural Strength', name: 'Force W6', headerTag: 'Neural · W6/8', summary: '4–6 rep high-force recruitment', compoundWindow: [4, 6], posteriorWindow: [6, 8], isolationWindow: [10, 12], loadDelta: 0.02, setMult: 1.0, rir: 2, deload: false },
  7: { week: 7, totalWeeks: 8, block: 2, blockName: 'Neural Peak', name: 'Peak W7', headerTag: 'Peak · W7/8', summary: '3–5 rep peak neural force', compoundWindow: [3, 5], posteriorWindow: [6, 8], isolationWindow: [10, 12], loadDelta: 0.03, setMult: 1.0, rir: 1, deload: false },
  8: { week: 8, totalWeeks: 8, block: 2, blockName: 'Neural Deload', name: 'Deload W8', headerTag: 'Deload · W8/8', summary: 'Fast neural taper & reset (−45% sets)', compoundWindow: [5, 5], posteriorWindow: [8, 8], isolationWindow: [10, 12], loadDelta: -0.12, setMult: 0.5, rir: 3, deload: true },
};

/**
 * 5-Week (4:1 Work:Deload) Standard Mesocycle for Hypertrophy, Body Focus, and Weight Loss goals
 * (Coleman et al., 2024; Bell et al., 2023 — avoids spending 25% of training weeks deloading).
 */
export const STANDARD_MESO_WEEKS = {
  1: { week: 1, totalWeeks: 5, block: 1, blockName: 'Standard Cycle', name: 'Base W1', headerTag: 'Base · W1/5', summary: '8–12 rep baseline volume', compoundWindow: [8, 10], posteriorWindow: [10, 12], isolationWindow: [12, 15], loadDelta: 0.0, setMult: 1.0, rir: 2, deload: false },
  2: { week: 2, totalWeeks: 5, block: 1, blockName: 'Standard Cycle', name: 'Build W2', headerTag: 'Build · W2/5', summary: 'Progressive overload week', compoundWindow: [8, 10], posteriorWindow: [10, 12], isolationWindow: [12, 15], loadDelta: 0.015, setMult: 1.0, rir: 2, deload: false },
  3: { week: 3, totalWeeks: 5, block: 1, blockName: 'Standard Cycle', name: 'Progress W3', headerTag: 'Progress · W3/5', summary: 'Sustained progressive overload', compoundWindow: [8, 10], posteriorWindow: [10, 12], isolationWindow: [12, 15], loadDelta: 0.025, setMult: 1.0, rir: 2, deload: false },
  4: { week: 4, totalWeeks: 5, block: 1, blockName: 'Standard Cycle', name: 'Push W4', headerTag: 'Push · W4/5', summary: 'Peak effort before recovery deload', compoundWindow: [8, 10], posteriorWindow: [10, 12], isolationWindow: [12, 15], loadDelta: 0.03, setMult: 1.0, rir: 1, deload: false },
  5: { week: 5, totalWeeks: 5, block: 1, blockName: 'Recovery Deload', name: 'Deload W5', headerTag: 'Deload · W5/5', summary: 'Recovery deload (−45% sets, −10% load)', compoundWindow: [8, 8], posteriorWindow: [10, 10], isolationWindow: [12, 12], loadDelta: -0.10, setMult: 0.5, rir: 3, deload: true },
};

export function getMesocyclePhase(weekNum = 1, goalOrAthlete = 'max_strength') {
  if (typeof weekNum === 'object' && weekNum !== null) {
    goalOrAthlete = weekNum;
    weekNum = weekNum.mesocycle?.week || 1;
  }
  const safeWeek = Math.max(1, Math.round(Number(weekNum) || 1));
  const usesStrengthBlock =
    typeof goalOrAthlete === 'object' && goalOrAthlete !== null
      ? hasAthleteGoal(goalOrAthlete, 'max_strength')
      : !goalOrAthlete || goalOrAthlete === 'max_strength';
  if (!usesStrengthBlock) {
    const w5 = ((safeWeek - 1) % 5) + 1;
    return STANDARD_MESO_WEEKS[w5];
  }
  const w8 = ((safeWeek - 1) % 8) + 1;
  return MESOCYCLE_WEEKS[w8];
}

/**
 * Convert displayed machine weight (stack pin kg or single-side plate kg) into
 * total mechanical system load (including carriage/bar tare mass on plate-loaded machines).
 */
export function totalMechanicalKg(machine, displayedKg) {
  if (!machine || machine.loadType === 'cardio' || machine.loadType === 'bodyweight') return 0;
  const d = Math.max(0, Number(displayedKg) || 0);
  if (machine.loadType === 'plate_per_side') {
    return (Number(machine.tareKg) || 0) + 2 * d;
  }
  return d;
}

/**
 * Convert total mechanical system load back to displayed machine weight (per-side plate kg or stack kg).
 */
export function displayedFromTotalKg(machine, totalKg) {
  if (!machine || machine.loadType === 'cardio' || machine.loadType === 'bodyweight') return 0;
  const t = Math.max(0, Number(totalKg) || 0);
  if (machine.loadType === 'plate_per_side') {
    return Math.max(0, (t - (Number(machine.tareKg) || 0)) / 2);
  }
  return t;
}

/**
 * Continuous, strictly monotonic Epley 1RM estimator (smooth through 1–25 effective reps).
 */
export function estimate1RM(weightKg, reps, rir = 2) {
  const w = Number(weightKg) || 0;
  if (w <= 0) return 0;
  const r = Number.isFinite(Number(rir)) ? Math.max(0, Number(rir)) : 2;
  const effReps = Math.max(1, Math.min(25, (Number(reps) || 1) + r));
  if (effReps === 1) return Math.round(w * 100) / 100;
  return Math.round(w * (1 + effReps / 30) * 100) / 100;
}

/**
 * Exact analytical inverse of `estimate1RM` (0.0% round-trip drift).
 */
export function inverseEpleyKg(e1rm, reps, rir = 2) {
  const oneRm = Number(e1rm) || 0;
  if (oneRm <= 0) return 0;
  const r = Number.isFinite(Number(rir)) ? Math.max(0, Number(rir)) : 2;
  const effReps = Math.max(1, Math.min(25, (Number(reps) || 1) + r));
  if (effReps === 1) return oneRm;
  return oneRm / (1 + effReps / 30);
}

export function roundToStep(valueKg, stepKg = 2.5, allowZero = false) {
  const step = Number(stepKg) > 0 ? Number(stepKg) : 2.5;
  const rounded = Math.round((Number(valueKg) || 0) / step) * step;
  return allowZero ? Math.max(0, rounded) : Math.max(step, rounded);
}

/**
 * Photometrically verified Matrix Fitness dual-unit weight-stack stickers (`kg = round(lbs * 0.45, 1)`) & micro-weights:
 * - `magnum_heavy` (MG-5STACK Lat Pulldown / Low Row, 15 lb plates): 4.5, 11.3, 18, 24.8, 31.5, 38.3, 45... kg + up to 2 × 2.3 kg rubber add-ons
 * - `ultra_standard` (Matrix Ultra G7-S single stations, 10 lb plates): 4.5, 9, 13.5, 18, 22.5, 27, 31.5, 36... kg + rotating 1.1 / 2.3 / 3.4 kg top dial
 * - `ultra_leg_press` (Matrix Ultra G7-S70 Leg Press & G7-S79 Hip Thrust, 20 lb plates): 9, 18, 27, 36, 45, 54, 63, 72... 189 kg + rotating 2.3 / 4.5 / 6.8 kg top dial
 * - `crossover_2to1` (MG-924 2:1 Adjustable Pulley, 5 lb effective plates): 2.3, 4.5, 6.8, 9, 11.3, 13.5, 15.8, 18, 20.3, 22.5... 45 kg (main pin only)
 */
export const MATRIX_STACK_PINS = {
  magnum_heavy: [
    4.5, 11.3, 18, 24.8, 31.5, 38.3, 45, 51.8, 58.5, 65.3, 72, 78.8, 85.5, 92.3, 99, 105.8, 112.5,
    119.3, 126, 132.8,
  ],
  ultra_standard: [
    4.5, 9, 13.5, 18, 22.5, 27, 31.5, 36, 40.5, 45, 49.5, 54, 58.5, 63, 67.5, 72, 76.5, 81, 85.5,
    90, 94.5, 99, 103.5, 108, 112.5, 117, 121.5, 126, 130.5, 135,
  ],
  ultra_leg_press: [
    9, 18, 27, 36, 45, 54, 63, 72, 81, 90, 99, 108, 117, 126, 135, 144, 153, 162, 171, 180, 189,
  ],
  crossover_2to1: [
    2.3, 4.5, 6.8, 9, 11.3, 13.5, 15.8, 18, 20.3, 22.5, 24.8, 27, 29.3, 31.5, 33.8, 36, 38.3, 40.5,
    42.8, 45, 47.3, 49.5, 51.8, 54,
  ],
};

export function canUseZeroPlates(machine) {
  return Boolean(
    machine && machine.loadType === 'plate_per_side' && (Number(machine.tareKg) || 0) > 0
  );
}

const LADDER_CACHE = new Map();

export function getMachineLoadLadder(machine, { mainPinOnly = false, allowZero } = {}) {
  if (!machine || machine.loadType === 'cardio' || machine.loadType === 'bodyweight') return [];

  if (machine.loadType === 'plate_per_side') {
    const includeZero = allowZero ?? canUseZeroPlates(machine);
    const key = `plate:${includeZero ? 1 : 0}`;
    if (!LADDER_CACHE.has(key)) {
      const list = [];
      if (includeZero) list.push({ kg: 0, pin: 0, addons: 0, addonKg: 0 });
      for (let w = 2.5; w <= 180; w += 2.5) {
        list.push({ kg: w, pin: w, addons: 0, addonKg: 0 });
      }
      LADDER_CACHE.set(key, list);
    }
    return LADDER_CACHE.get(key);
  }

  const mode = machine.stackMode || 'ultra_standard';
  const key = `stack:${mode}:${mainPinOnly ? 1 : 0}`;
  if (!LADDER_CACHE.has(key)) {
    const pins = MATRIX_STACK_PINS[mode] || MATRIX_STACK_PINS.ultra_standard;
    const dialOffsets = mainPinOnly
      ? [0]
      : mode === 'ultra_leg_press'
      ? [0, 2.3, 4.5, 6.8]
      : mode === 'magnum_heavy'
      ? [0, 2.3, 4.6]
      : mode === 'ultra_standard'
      ? [0, 1.1, 2.3, 3.4]
      : [0];
    const list = [];
    for (const pin of pins) {
      for (let a = 0; a < dialOffsets.length; a += 1) {
        const off = dialOffsets[a];
        const kg = Math.round((pin + off) * 10) / 10;
        list.push({ kg, pin, addons: a, addonKg: off });
      }
    }
    list.sort((x, y) => x.kg - y.kg);
    LADDER_CACHE.set(key, list);
  }
  return LADDER_CACHE.get(key);
}

export function findNearestLadderEntry(machine, rawKg, opts = {}) {
  const ladder = getMachineLoadLadder(machine, opts);
  if (!ladder.length) return null;
  const target = Math.max(0, Number(rawKg) || 0);
  let best = ladder[0];
  let bestDiff = Math.abs(best.kg - target);
  for (let i = 1; i < ladder.length; i += 1) {
    const d = Math.abs(ladder[i].kg - target);
    if (d < bestDiff - 1e-6) {
      best = ladder[i];
      bestDiff = d;
    }
  }
  return best;
}

export function snapMachineLoadKg(machine, rawKg, opts = {}) {
  const entry = findNearestLadderEntry(machine, rawKg, opts);
  if (entry) return entry.kg;
  const includeZero = opts.allowZero ?? canUseZeroPlates(machine);
  return roundToStep(rawKg, machine?.stepKg || 2.5, Boolean(includeZero));
}

export function stepMachineLoadKg(machine, currentKg, direction = 1, opts = {}) {
  const ladder = getMachineLoadLadder(machine, opts);
  const dir = direction >= 0 ? 1 : -1;
  if (!ladder.length) {
    const step = machine?.stepKg || 2.5;
    const includeZero = opts.allowZero ?? canUseZeroPlates(machine);
    return Math.max(includeZero ? 0 : step, Math.round(((Number(currentKg) || 0) + dir * step) * 100) / 100);
  }
  const cur = Number(currentKg) || 0;
  if (dir > 0) {
    for (let i = 0; i < ladder.length; i += 1) {
      if (ladder[i].kg > cur + 0.08) return ladder[i].kg;
    }
    return ladder[ladder.length - 1].kg;
  }
  for (let i = ladder.length - 1; i >= 0; i -= 1) {
    if (ladder[i].kg < cur - 0.08) return ladder[i].kg;
  }
  return ladder[0].kg;
}

export function formatPlateBreakdown(perSideKg) {
  let rem = Math.round((Number(perSideKg) || 0) * 100) / 100;
  if (rem <= 0) return '0 kg';
  const plates = [20, 15, 10, 5, 2.5, 1.25];
  const parts = [];
  for (const p of plates) {
    let count = 0;
    while (rem >= p - 0.01) {
      count += 1;
      rem = Math.round((rem - p) * 100) / 100;
    }
    if (count === 1) parts.push(`${p}`);
    else if (count > 1) parts.push(`${count}×${p}`);
  }
  if (rem >= 0.1) parts.push(`${Math.round(rem * 10) / 10}`);
  return `${parts.join(' + ')} kg`;
}

function usesFineMicroStep(machine) {
  return Boolean(machine?.loadType === 'stack' && machine.stackMode === 'ultra_standard');
}

/**
 * Unit-aware load step metadata & physical Matrix pin / Olympic plate nudger.
 */
export function getStepLabel(machine, unit = 'kg') {
  if (unit === 'lb') {
    const stepLb = machine?.loadType === 'plate_per_side' || usesFineMicroStep(machine) ? 2.5 : 5;
    return `${stepLb} lb`;
  }
  if (machine?.loadType === 'plate_per_side') return '2.5 kg/side';
  if (usesFineMicroStep(machine)) return '1.1 kg';
  return '2.3 kg';
}

export function nudgeWeightKg(machine, currentKg, direction = 1, unit = 'kg') {
  const dir = direction >= 0 ? 1 : -1;
  if (unit === 'lb') {
    const stepLb = machine?.loadType === 'plate_per_side' || usesFineMicroStep(machine) ? 2.5 : 5;
    const minLb = canUseZeroPlates(machine) ? 0 : stepLb;
    const curLb = Math.round((Number(currentKg) || 0) * 2.20462 * 2) / 2;
    let nextLb;
    if (Math.abs(curLb % stepLb) > 0.05) {
      nextLb = dir > 0 ? Math.ceil(curLb / stepLb) * stepLb : Math.floor(curLb / stepLb) * stepLb;
    } else {
      nextLb = curLb + dir * stepLb;
    }
    nextLb = Math.max(minLb, nextLb);
    return Math.round((nextLb / 2.20462) * 1000) / 1000;
  }
  return stepMachineLoadKg(machine, currentKg, dir);
}

/**
 * Evaluate autonomic & muscular readiness using RHR, individualized resting HRV (SWC; Plews et al., 2013),
 * single-night + 7-day cumulative sleep debt (Craven et al., 2022), and dose-scaled recent climbing/training.
 */
export function evaluateReadiness(athlete, liveWearable = null, now = Date.now()) {
  const baseRhr = Number(athlete.baselineRhr) || 58;
  const todayRhr = Number(athlete.todayRhr) || baseRhr;
  const baseHrv = Number(athlete.baselineHrv) || 58;
  const hrvSd = Number(athlete.baselineHrvSd) || 0;
  // Use resting HRV only (never live exercising RMSSD, which drops during vagal withdrawal)
  const restHrv = Number(athlete.todayHrv) || null;

  let score = 86;
  const reasons = [];

  const rhrDiff = todayRhr - baseRhr;
  if (rhrDiff <= -2) {
    score += 6;
    reasons.push(`RHR ${todayRhr}`);
  } else if (rhrDiff >= 7) {
    score -= 24;
    reasons.push(`RHR +${rhrDiff}`);
  } else if (rhrDiff >= 4) {
    score -= 12;
    reasons.push(`RHR +${rhrDiff}`);
  } else {
    reasons.push(`RHR ${todayRhr}`);
  }

  if (restHrv && baseHrv > 0) {
    if (hrvSd >= 3) {
      // Individualized Smallest Worthwhile Change (SWC) using personal 28d HRV SD
      const z = (restHrv - baseHrv) / hrvSd;
      if (z >= 0.5) {
        score += 6;
        reasons.push(`HRV ${restHrv}ms`);
      } else if (z <= -1.5) {
        score -= 22;
        reasons.push('HRV low');
      } else if (z <= -0.75) {
        score -= 10;
        reasons.push(`HRV ${restHrv}ms`);
      } else {
        reasons.push(`HRV ${restHrv}ms`);
      }
    } else {
      const ratio = restHrv / baseHrv;
      if (ratio >= 1.05) {
        score += 6;
        reasons.push(`HRV ${restHrv}ms`);
      } else if (ratio <= 0.74) {
        score -= 22;
        reasons.push(`HRV low`);
      } else if (ratio <= 0.86) {
        score -= 10;
        reasons.push(`HRV ${restHrv}ms`);
      } else {
        reasons.push(`HRV ${restHrv}ms`);
      }
    }
  }

  const sleepH = Number(athlete.sleepHours);
  if (Number.isFinite(sleepH) && sleepH > 0) {
    if (sleepH < 5.5) {
      score -= 16;
      reasons.push(`Sleep ${sleepH}h`);
    } else if (sleepH < 6.5) {
      score -= 8;
      reasons.push(`Sleep ${sleepH}h`);
    } else if (sleepH >= 7.5) {
      score += 4;
      reasons.push(`Sleep ${sleepH}h`);
    } else {
      reasons.push(`Sleep ${sleepH}h`);
    }
  }

  const sleep7d = Number(athlete.sleepAvg7d);
  if (Number.isFinite(sleep7d) && sleep7d > 0) {
    if (sleep7d < 5.8) {
      score -= 10;
      reasons.push(`7d sleep ${sleep7d}h`);
    } else if (sleep7d < 6.5) {
      score -= 5;
      reasons.push(`7d sleep ${sleep7d}h`);
    }
  }

  const lastAt = athlete.lastWorkoutAt || null;
  const hoursSince = lastAt ? Math.max(0, (now - lastAt) / 3600000) : 72;
  if (hoursSince < 18) score -= 18;

  const climbAt = Number(athlete.recentClimbingAt) || 0;
  if (climbAt > 0 && now >= climbAt) {
    const climbHours = (now - climbAt) / 3600000;
    const climbMin = Number(athlete.climbingMin72h) || 60;
    if (climbHours < 18) {
      score -= climbMin >= 90 ? 11 : climbMin < 40 ? 4 : 8;
      reasons.push('Grip sport <18h');
    }
  }

  score = Math.max(30, Math.min(99, Math.round(score)));

  if (score >= 85) {
    return { score, tier: 'prime', label: 'Fresh', loadMult: 1.0, setMult: 1.0, summary: reasons.join(' · '), hoursSince };
  }
  if (score >= 70) {
    return { score, tier: 'ready', label: 'Ready', loadMult: 1.0, setMult: 1.0, summary: reasons.join(' · '), hoursSince };
  }
  if (score >= 55) {
    return { score, tier: 'fatigued', label: 'Slightly Tired', loadMult: 0.95, setMult: 0.85, summary: reasons.join(' · '), hoursSince };
  }
  return { score, tier: 'recover', label: 'Low Recovery', loadMult: 0.88, setMult: 0.7, summary: reasons.join(' · '), hoursSince };
}

/**
 * Tanaka et al. (2001) age-predicted maximal heart rate (`208 - 0.7 * age`).
 */
export function estimateMaxHrFromAge(age) {
  const a = Math.max(14, Math.min(95, Number(age) || 34));
  return Math.round(208 - 0.7 * a);
}

/**
 * Vertical pull strength-to-bodyweight ratio (Stien et al., 2022; Langer et al., 2023).
 */
export function computeRelativePullInfo(athlete) {
  const bw = Math.max(35, Math.min(180, Number(athlete?.bodyweightKg) || 70));
  const latE1 = Number(athlete?.lifts?.m_lat_pull?.e1rm) || 0;
  const closeE1 = Number(athlete?.lifts?.m_pullup?.e1rm) || 0;
  const bestPullKg = Math.round(Math.max(latE1, closeE1, bw * 0.65) * 10) / 10;
  const ratio = Math.round((bestPullKg / bw) * 100) / 100;
  let tierLabel = 'Foundation (<0.85× BW)';
  if (ratio >= 1.35) tierLabel = 'Elite Pull (≥1.35× BW)';
  else if (ratio >= 1.15) tierLabel = 'Advanced Pull (≥1.15× BW)';
  else if (ratio >= 0.95) tierLabel = 'Solid Pull Base (~1.0× BW)';
  return { bodyweightKg: bw, pullE1rmKg: bestPullKg, ratio, tierLabel };
}

/**
 * Karvonen Heart Rate Reserve band anchored to chronic baselineRhr (so acute illness/fatigue never raises target HR).
 */
export function getHrBand(athlete, lowHrrPct, highHrrPct) {
  const rhr = Number(athlete?.baselineRhr || athlete?.todayRhr) || 58;
  const mhr = Math.max(rhr + 50, Number(athlete?.maxHr) || 188);
  const reserve = mhr - rhr;
  return {
    min: Math.round(rhr + reserve * lowHrrPct),
    max: Math.round(rhr + reserve * highHrrPct),
  };
}

/**
 * Resolve stored mechanical e1RM for a machine, upgrading legacy single-side plate records if needed.
 */
export function resolveMachineE1rm(machine, liftRec) {
  const seedTotalKg = totalMechanicalKg(machine, machine.baselineWorkKg);
  const seedE1rm = estimate1RM(seedTotalKg, machine.baselineReps, 2);
  if (!liftRec || !(liftRec.e1rm > 0)) return seedE1rm;

  if (
    machine.loadType === 'plate_per_side' &&
    !(liftRec.tareKg > 0) &&
    liftRec.e1rm <= (Number(machine.tareKg) || 0) + 2
  ) {
    const migratedTotal = totalMechanicalKg(machine, liftRec.lastWeight ?? machine.baselineWorkKg);
    const migratedReps = liftRec.lastReps?.[0] || machine.baselineReps || 8;
    return estimate1RM(migratedTotal, migratedReps, 2);
  }
  return liftRec.e1rm;
}

/**
 * Resolve effective lift record for a station.
 * `m_lat_pull` (Wide Bar) and `m_pullup` (Close Neutral V-Handle) share the exact same MG-5STACK Latzug
 * weight stack — if one has been logged/calibrated and the other is still an untouched seed, inherit
 * the calibrated working load & e1RM so rotating splits never drops the pin back to default!
 */
export function resolveEffectiveLiftRecord(machine, athlete) {
  const ownRec = athlete?.lifts?.[machine?.id] || null;
  if (machine?.id !== 'm_lat_pull' && machine?.id !== 'm_pullup') {
    return ownRec;
  }
  const sibId = machine.id === 'm_lat_pull' ? 'm_pullup' : 'm_lat_pull';
  const sibRec = athlete?.lifts?.[sibId] || null;
  const ownUntouched = !ownRec || (!ownRec.calibrated && (ownRec.history?.length || 0) <= 1);
  const sibLogged = Boolean(sibRec && (sibRec.calibrated || (sibRec.history?.length || 0) >= 2));
  if (ownUntouched && sibLogged) {
    const ownW = Number(ownRec?.lastWorkingKg ?? ownRec?.lastWeight) || 0;
    const sibW = Number(sibRec.lastWorkingKg ?? sibRec.lastWeight) || 0;
    if (sibW > ownW + 0.05 || !ownRec) {
      return {
        ...sibRec,
        progressionState: 'hold',
      };
    }
  }
  return ownRec;
}

/**
 * Prescribe working weight, rep window [repMin, repMax], sets, warm-ups, and rest
 * using the 4 Movement Tiers + Block Periodization + Step-Aware Double Progression.
 */
export function prescribeStation(machine, athlete, readiness, opts = {}) {
  const activeGoals = normalizeAthleteGoals(athlete);
  const wantsStrength = activeGoals.includes('max_strength');
  const wantsMuscle = activeGoals.includes('hypertrophy');
  const wantsFatLoss = activeGoals.includes('fat_loss');
  const wantsEndurance = activeGoals.includes('endurance');
  const isLegacyBodyFocus = activeGoals.length === 1 && activeGoals[0] === 'body_focus';

  const primaryGoalId = derivePrimaryGoalId(activeGoals);
  const goal = GOAL_PROFILES[primaryGoalId] || GOAL_PROFILES.max_strength;
  const meso = getMesocyclePhase(athlete.mesocycle?.week || 1, athlete);
  const liftRec = resolveEffectiveLiftRecord(machine, athlete);
  const now = opts.now || Date.now();

  if (machine.loadType === 'cardio') {
    const z2 = getHrBand(athlete, 0.6, 0.7);
    return {
      sets: 1,
      repMin: 12,
      repMax: 15,
      reps: 12,
      weightKg: 0,
      rir: 0,
      restSec: 0,
      pct1RM: 0,
      hrBand: z2,
      warmupCount: 0,
      isDiscounted: false,
    };
  }

  const tier = machine.tier || (machine.compound ? 't1_upper' : 't4_isolation');
  const isFocusMatch = (athlete.focusAreas || []).some((areaId) => {
    const area = FOCUS_AREAS.find((f) => f.id === areaId);
    return area?.muscles.some((m) => (machine.muscles?.[m] || 0) >= 0.5);
  });

  const isClimber = isClimberAthlete(athlete);
  let repMin = 8;
  let repMax = 10;
  let rawSets = 3;

  if (wantsStrength) {
    if (tier === 't1_upper') {
      [repMin, repMax] = meso.compoundWindow;
      rawSets = 3;
    } else if (tier === 't2_lean_legs') {
      [repMin, repMax] = meso.compoundWindow;
      // Keep lean-leg cap at 2 sets only for Climber Max Strength; general lifters & hypertrophy hybrids get 3 sets
      rawSets = !isClimber || wantsMuscle ? 3 : 2;
    } else if (tier === 't3_posterior') {
      if (machine.id === 'm_lower_back') {
        [repMin, repMax] = [10, 12];
        rawSets = 2;
      } else {
        [repMin, repMax] = meso.posteriorWindow;
        rawSets = 3;
      }
    } else {
      // Tier 4: Scapular cuff / rear delt, core, calves, single-joint — NEVER drop below 10 reps!
      [repMin, repMax] = machine.id === 'm_reverse_fly' ? [12, 15] : meso.isolationWindow;
      rawSets = wantsMuscle || machine.id === 'm_reverse_fly' || machine.movement === 'core' ? 3 : 2;
    }
  } else {
    // Build Muscle, Lose Fat, Cardio & Stamina, Body Recomp (5-week 4:1 progressive + deload cycle)
    const pureEndurance = wantsEndurance && !wantsMuscle && !wantsFatLoss;
    if (tier === 't1_upper' || tier === 't2_lean_legs') {
      [repMin, repMax] = meso.deload ? [8, 8] : wantsMuscle ? [8, 12] : [8, 10];
      rawSets = pureEndurance
        ? 2
        : wantsMuscle && !wantsFatLoss && !wantsEndurance && (athlete.targetMinutes || 45) >= 50
        ? 4
        : 3;
    } else if (tier === 't3_posterior') {
      [repMin, repMax] = meso.deload ? [10, 10] : [10, 12];
      rawSets = pureEndurance ? 2 : 3;
    } else {
      [repMin, repMax] = meso.deload ? [12, 12] : [12, 15];
      rawSets = wantsMuscle ? 3 : 2;
    }
    if (isLegacyBodyFocus) {
      // 3 sets on focus stations keeps weekly muscle volume in the 12–16 set MAV sweet spot (vs 32-set overreaching)
      rawSets = isFocusMatch ? 3 : 2;
    }
    // Enforce 2-set lumbar safety cap across ALL goals
    if (machine.id === 'm_lower_back') {
      rawSets = Math.min(2, rawSets);
    }
  }

  if (machine.loadType === 'bodyweight') {
    const repBonus = Math.max(0, Math.min(12, Number(liftRec?.repBonus) || 0));
    const effBonus = meso.deload ? Math.floor(repBonus / 2) : repBonus;
    repMin = Math.max(10, repMin) + effBonus;
    repMax = Math.max(meso.deload ? 10 : 14, repMax) + effBonus;
  }

  const targetReps = Math.round((repMin + repMax) / 2);
  const rir = meso.rir;

  const scaledSets = Math.round(rawSets * meso.setMult * (readiness?.setMult || 1));
  const sets = meso.deload
    ? Math.max(1, Math.min(2, scaledSets))
    : Math.max(readiness?.tier === 'recover' ? 1 : 2, Math.min(5, scaledSets));

  const currentE1rm = resolveMachineE1rm(machine, liftRec);
  const daysSinceLift = liftRec?.lastAt ? (now - liftRec.lastAt) / 86400000 : 4;
  const rustMult = daysSinceLift > 14 ? 0.96 : 1.0;
  const loadMult = readiness?.loadMult || 1.0;
  const isDiscounted = Boolean(meso.deload || loadMult < 1.0 || rustMult < 1.0);

  let weightKg = 0;
  let pct1RM = 0.75;

  if (machine.loadType !== 'bodyweight' && currentE1rm > 0) {
    const phaseLoadFactor = meso.deload ? 1 + meso.loadDelta : 1 + meso.loadDelta * 0.6;
    const rawTotalKg =
      inverseEpleyKg(currentE1rm, targetReps, rir) * phaseLoadFactor * loadMult * rustMult;
    const rawDisplayedKg = displayedFromTotalKg(machine, rawTotalKg);
    weightKg = snapMachineLoadKg(machine, rawDisplayedKg);

    // Step-aware Double Progression along physical Matrix ladder (zero dead zones or yo-yo drops)
    const rawStoredWork = liftRec?.lastWorkingKg ?? liftRec?.lastWeight;
    const hasLastWork =
      rawStoredWork !== null &&
      rawStoredWork !== undefined &&
      Number.isFinite(Number(rawStoredWork)) &&
      (Number(rawStoredWork) > 0 || canUseZeroPlates(machine));
    const legacyTare =
      machine.loadType === 'stack' && (Number(liftRec?.tareKg) || 0) > 0
        ? Number(liftRec.tareKg)
        : 0;
    const lastWorkKg = hasLastWork
      ? legacyTare > 0
        ? legacyTare + 2 * Math.max(0, Number(rawStoredWork))
        : Number(rawStoredWork)
      : 0;
    const lastRepMax = Number(liftRec?.lastRepMax) || repMax;
    const progState = liftRec?.progressionState || null;

    if (meso.deload && lastWorkKg > 0) {
      // Ensure recovery deload drops at least 1 physical pin/plate below peak working weight
      const snappedLast = snapMachineLoadKg(machine, lastWorkKg);
      const maxDeloadKg = stepMachineLoadKg(machine, snappedLast, -1);
      if (weightKg > maxDeloadKg) weightKg = maxDeloadKg;
    } else if (!isDiscounted && hasLastWork && repMax <= lastRepMax + 2) {
      const snappedLast = snapMachineLoadKg(machine, lastWorkKg);
      if (progState === 'step_up' && repMax <= lastRepMax) {
        const minStepped = stepMachineLoadKg(machine, snappedLast, +1);
        if (weightKg < minStepped) weightKg = minStepped;
      } else if (progState === 'step_down' && repMax <= lastRepMax + 2) {
        const steppedDown = stepMachineLoadKg(machine, snappedLast, -1);
        weightKg = steppedDown;
      } else if (progState === 'hold' && repMax <= lastRepMax + 2) {
        if (weightKg < snappedLast) weightKg = snappedLast;
      }
    } else if (
      !meso.deload &&
      readiness?.tier === 'fatigued' &&
      rustMult >= 1.0 &&
      hasLastWork &&
      repMax <= lastRepMax + 2
    ) {
      // On Slightly Tired days (0.95x), drop by at most 1 physical pin/plate step below last working load
      const snappedLast = snapMachineLoadKg(machine, lastWorkKg);
      const minFatiguedKg = stepMachineLoadKg(machine, snappedLast, -1);
      if (weightKg < minFatiguedKg) weightKg = minFatiguedKg;
    }

    const finalTotalKg = totalMechanicalKg(machine, weightKg);
    pct1RM = Math.min(0.94, Math.round((finalTotalKg / currentE1rm) * 100) / 100);
  }

  let compoundRest = goal.compoundRestSec;
  let posteriorRest = goal.posteriorRestSec;
  let isolationRest = goal.isolationRestSec;

  if (!wantsStrength && wantsMuscle && (wantsFatLoss || wantsEndurance)) {
    // Body Recomp / Hybrid pacing: brisk metabolic density while preserving >=105s compound recovery
    compoundRest = 105;
    posteriorRest = 85;
    isolationRest = 65;
  }

  let restSec =
    tier === 't1_upper' || tier === 't2_lean_legs'
      ? compoundRest
      : tier === 't3_posterior'
      ? posteriorRest
      : isolationRest;

  if (wantsStrength && meso.block === 1 && meso.week <= 2 && (tier === 't1_upper' || tier === 't2_lean_legs')) {
    restSec = 120;
  }
  if (meso.deload) restSec = Math.max(60, restSec - 25);

  // Warm-up sets scaled across all goals by total mechanical load & intensity
  const totalWorkKg = totalMechanicalKg(machine, weightKg);
  let warmupCount = 0;
  if (machine.loadType !== 'bodyweight' && weightKg > 0) {
    if (meso.deload) {
      warmupCount = machine.compound && totalWorkKg >= 30 ? 1 : 0;
    } else if (machine.compound && (repMax <= 7 || totalWorkKg >= 65)) {
      warmupCount = 2;
    } else if ((machine.compound && totalWorkKg >= 25) || (machine.id === 'm_leg_curl' && repMax <= 8)) {
      warmupCount = 1;
    }
  }

  return {
    sets,
    repMin,
    repMax,
    reps: targetReps,
    weightKg,
    rir,
    restSec,
    pct1RM,
    e1rm: currentE1rm,
    warmupCount,
    isDiscounted,
  };
}

/**
 * Build the 6-button 1-tap rep picker options centered on [repMin, repMax].
 * Guarantees every integer in 2- and 3-rep-span windows (including `14` on `12–15`!) is directly tappable.
 */
export function buildRepChoices(repMin, repMax) {
  const lo = Math.max(1, Number(repMin) || 8);
  const hi = Math.max(lo, Number(repMax) || lo);
  const span = hi - lo;

  if (span === 0) {
    // Exact target rep (e.g. Deload 8 or 5 reps)
    const under2 = Math.max(1, lo - 2);
    const under1 = Math.max(1, lo - 1);
    return [
      { label: under2 <= 1 ? '1' : `≤${under2}`, reps: under2, zone: 'low' },
      { label: `${under1}`, reps: under1, zone: 'near' },
      { label: `${lo}`, reps: lo, zone: 'target' },
      { label: `${lo + 1}`, reps: lo + 1, zone: 'near' },
      { label: `${lo + 2}`, reps: lo + 2, zone: 'near' },
      { label: `${lo + 3}+`, reps: lo + 3, zone: 'high' },
    ];
  }

  if (span === 2) {
    // e.g. [8, 10] -> ≤6, 7, 8, 9, 10, 11+  |  [3, 5] -> 1, 2, 3, 4, 5, 6+
    const under2 = Math.max(1, lo - 2);
    const under1 = Math.max(1, lo - 1);
    return [
      { label: under2 <= 1 ? '1' : `≤${under2}`, reps: under2, zone: 'low' },
      { label: `${under1}`, reps: under1, zone: 'near' },
      { label: `${lo}`, reps: lo, zone: 'target' },
      { label: `${lo + 1}`, reps: lo + 1, zone: 'target' },
      { label: `${hi}`, reps: hi, zone: 'target' },
      { label: `${hi + 1}+`, reps: hi + 1, zone: 'high' },
    ];
  }

  if (span === 3) {
    // e.g. [12, 15] -> ≤10, 12, 13, 14, 15, 16+ (all 4 target reps including 14 present!)
    const under2 = Math.max(1, lo - 2);
    return [
      { label: under2 <= 1 ? '1' : `≤${under2}`, reps: under2, zone: 'low' },
      { label: `${lo}`, reps: lo, zone: 'target' },
      { label: `${lo + 1}`, reps: lo + 1, zone: 'target' },
      { label: `${lo + 2}`, reps: lo + 2, zone: 'target' },
      { label: `${hi}`, reps: hi, zone: 'target' },
      { label: `${hi + 1}+`, reps: hi + 1, zone: 'high' },
    ];
  }

  if (span >= 4) {
    // e.g. [8, 12] -> ≤6, 8, 9, 10, 12, 13+
    const under2 = Math.max(1, lo - 2);
    const mid = Math.round((lo + hi) / 2);
    return [
      { label: under2 <= 1 ? '1' : `≤${under2}`, reps: under2, zone: 'low' },
      { label: `${lo}`, reps: lo, zone: 'target' },
      { label: `${lo + 1}`, reps: lo + 1, zone: 'target' },
      { label: `${mid}`, reps: mid, zone: 'target' },
      { label: `${hi}`, reps: hi, zone: 'target' },
      { label: `${hi + 1}+`, reps: hi + 1, zone: 'high' },
    ];
  }

  // span === 1 (e.g. [5, 6])
  const under2 = Math.max(1, lo - 2);
  const under1 = Math.max(1, lo - 1);
  return [
    { label: under2 <= 1 ? '1' : `≤${under2}`, reps: under2, zone: 'low' },
    { label: `${under1}`, reps: under1, zone: 'near' },
    { label: `${lo}`, reps: lo, zone: 'target' },
    { label: `${hi}`, reps: hi, zone: 'target' },
    { label: `${hi + 1}`, reps: hi + 1, zone: 'near' },
    { label: `${hi + 2}+`, reps: hi + 2, zone: 'high' },
  ];
}

/**
 * Asymmetric HR rest brake (local muscle recovery floor + wrist-PPG-safe HR extension).
 */
export function evaluateHrRestBrake({ liveBpm, athlete, elapsedSec, extensionsSoFar = 0 }) {
  if (!liveBpm || liveBpm <= 0) return null;
  if (elapsedSec < 15) return null;
  if (extensionsSoFar >= 4) return null;

  const band = getHrBand(athlete, 0, 0.6);
  const ceilingBpm = band.max;
  if (liveBpm > ceilingBpm) {
    return {
      extendSec: 15,
      ceilingBpm,
      reason: `Heart rate still ${liveBpm} bpm · Added +15s rest`,
    };
  }
  return null;
}

export function formatRelativeDays(timestamp, now = Date.now()) {
  const ts = Number(timestamp);
  if (!ts || !Number.isFinite(ts)) return 'First workout';
  if (ts > now) return 'Earlier today';

  const dNow = new Date(now);
  const dThen = new Date(ts);
  const startToday = new Date(dNow.getFullYear(), dNow.getMonth(), dNow.getDate()).getTime();
  const startThen = new Date(dThen.getFullYear(), dThen.getMonth(), dThen.getDate()).getTime();
  const calDays = Math.round((startToday - startThen) / 86400000);

  if (calDays <= 0) return 'Earlier today';
  if (calDays === 1) return 'Yesterday';
  return `${calDays}d ago`;
}

export function formatLoad(machine, weightKg, unit = 'kg') {
  if (!machine || machine.loadType === 'bodyweight') {
    return { primary: 'Bodyweight', sub: 'Floor mat' };
  }
  if (machine.loadType === 'cardio') {
    return { primary: 'Cardio', sub: 'Heart rate guided' };
  }
  if ((Number(weightKg) || 0) <= 0 && machine.loadType === 'plate_per_side') {
    const tare = Number(machine.tareKg) || 15;
    const tareDisp = unit === 'lb' ? `${Math.round(tare * 2.20462)} lb` : `${tare} kg`;
    const tareLabel = machine.id === 'm_smith_incline' ? 'Empty bar' : 'Empty sled';
    return {
      primary: unit === 'lb' ? '+0 lb' : '+0 kg',
      sub: `${tareLabel} (${tareDisp} · no plates)`,
    };
  }
  if (unit === 'lb') {
    if (machine.loadType === 'stack') {
      const stEntry = findNearestLadderEntry(machine, weightKg);
      if (stEntry && Math.abs(stEntry.kg - (Number(weightKg) || 0)) < 0.05) {
        const stickerLb = Math.round((stEntry.kg / 0.45) / 2.5) * 2.5;
        const lbStr = Number.isInteger(stickerLb) ? String(stickerLb) : stickerLb.toFixed(1);
        return { primary: `${lbStr} lb`, sub: 'weight stack pin' };
      }
    }
    const rawVal = (Number(weightKg) || 0) * 2.20462;
    const raw =
      Math.abs(rawVal - Math.round(rawVal * 2) / 2) < 0.12
        ? Math.round(rawVal * 2) / 2
        : Math.round(rawVal * 10) / 10;
    const numStr = Number.isInteger(raw) ? String(raw) : raw.toFixed(1);
    if (machine.loadType === 'plate_per_side') {
      return { primary: `${numStr} lb`, sub: 'plates per side' };
    }
    return { primary: `${numStr} lb`, sub: 'weight stack pin' };
  }

  // Exact metric Matrix Fitness pin + 2.3 kg add-on & Olympic plate formatting
  if (machine.loadType === 'plate_per_side') {
    const raw = Math.round((Number(weightKg) || 0) * 100) / 100;
    const numStr = Number.isInteger(raw) ? String(raw) : String(raw);
    const breakdown = formatPlateBreakdown(raw);
    const totalKg = Math.round(totalMechanicalKg(machine, raw));
    return {
      primary: `${numStr} kg/side`,
      sub: `Each side: ${breakdown} · (${totalKg} kg total)`,
    };
  }

  const entry = findNearestLadderEntry(machine, weightKg);
  if (entry) {
    const pinStr = Number.isInteger(entry.pin) ? String(entry.pin) : entry.pin.toFixed(1);
    const isUltraDial = machine.stackMode === 'ultra_standard' || machine.stackMode === 'ultra_leg_press';
    if (entry.addons === 0) {
      return {
        primary: `${pinStr} kg`,
        sub:
          machine.stackMode === 'crossover_2to1'
            ? `Pin at ${pinStr} · Rope or 2 straps`
            : isUltraDial
            ? `Pin at ${pinStr} · top dial at 0`
            : `Pin at ${pinStr} · no add-on`,
      };
    }
    if (isUltraDial) {
      const dialStr = Number.isInteger(entry.addonKg) ? String(entry.addonKg) : entry.addonKg.toFixed(1);
      return {
        primary: `${pinStr} + ${dialStr} kg`,
        sub: `Pin at ${pinStr} · turn top dial to ${dialStr} kg (${entry.kg} kg)`,
      };
    }
    if (machine.stackMode === 'crossover_2to1') {
      const addStr = Number.isInteger(entry.addonKg) ? String(entry.addonKg) : entry.addonKg.toFixed(1);
      return {
        primary: `${pinStr} + ${addStr} kg`,
        sub: `Pin at ${pinStr} + ${addStr} kg add-on · Rope or 2 straps (${entry.kg} kg)`,
      };
    }
    if (entry.addons === 1) {
      return {
        primary: `${pinStr} + 2.3 kg`,
        sub: `Pin at ${pinStr} + one 2.3 kg weight (${entry.kg} kg)`,
      };
    }
    return {
      primary: `${pinStr} + 2×2.3 kg`,
      sub: `Pin at ${pinStr} + two 2.3 kg weights (${entry.kg} kg)`,
    };
  }

  const raw = Math.round((Number(weightKg) || 0) * 10) / 10;
  const numStr = Number.isInteger(raw) ? String(raw) : raw.toFixed(1);
  return { primary: `${numStr} kg`, sub: 'weight stack pin' };
}

export function formatRepRange(repMin, repMax, fallbackReps = 8) {
  if (repMin && repMax && repMin !== repMax) return `${repMin}–${repMax}`;
  return `${repMin || fallbackReps}`;
}

export function formatDurationShort(sec) {
  const s = Math.max(0, Math.round(Number(sec) || 0));
  if (s < 60) return `${s}s`;
  const m = Math.floor(s / 60);
  const r = s % 60;
  return r === 0 ? `${m}m` : `${m}m${String(r).padStart(2, '0')}`;
}

/**
 * Evidence-based effort / proximity-to-failure coaching per goal, mesocycle week,
 * exercise biomechanics, readiness, and working set number (Refalo et al., 2023; Robinson et al., 2024):
 * - Deload / Low readiness / Lumbar spine (`m_lower_back`): 2–4 RIR (never grind)
 * - Max Strength / Neural Block / Climber Grip-Heavy Pulls: 1–2 RIR (crisp speed, avoid CNS/tendon fatigue)
 * - Multi-joint compounds & earlier sets (Sets 1–2): 1–2 RIR (protects rep count across remaining sets)
 * - Final set of safe single-joint / core machines during Hypertrophy / Recomp / Push weeks: 0–1 RIR or controlled failure
 */
export function describeSetEffortTarget({
  athlete = {},
  session = {},
  machine = null,
  set = {},
  workNumber = 1,
  totalWorkSets = 3,
} = {}) {
  if (session?.isDeload) {
    return {
      rirText: '3–4 RIR',
      dockCue: 'Deload · leave 3–4 in tank',
      rowBadge: '',
      allowFailure: false,
      highlight: false,
    };
  }
  if (machine?.id === 'm_lower_back') {
    return {
      rirText: '2–3 RIR',
      dockCue: 'Spine safety · 2–3 in tank',
      rowBadge: '',
      allowFailure: false,
      highlight: false,
    };
  }
  if (session?.readiness?.tier === 'recover') {
    return {
      rirText: '2–3 RIR',
      dockCue: 'Low recovery · 2–3 in tank',
      rowBadge: '',
      allowFailure: false,
      highlight: false,
    };
  }
  if (session?.readiness?.tier === 'fatigued') {
    return {
      rirText: '~2 RIR',
      dockCue: 'Tired day · ~2 in tank',
      rowBadge: '',
      allowFailure: false,
      highlight: false,
    };
  }

  const wantsStrength = hasAthleteGoal(athlete, 'max_strength');
  const wantsMuscle = hasAthleteGoal(athlete, 'hypertrophy');
  const wantsFatLoss = hasAthleteGoal(athlete, 'fat_loss');
  const pureEndurance =
    hasAthleteGoal(athlete, 'endurance') && !wantsMuscle && !wantsStrength && !wantsFatLoss;
  const isClimber = isClimberAthlete(athlete);
  const meso = getMesocyclePhase(session?.mesoWeek || athlete?.mesocycle?.week || 1, athlete);
  const baseRir = Number.isFinite(Number(set?.rir)) ? Number(set.rir) : meso.rir;
  const isPeakOrPushWeek = baseRir <= 1;
  const isWeek1 = (Number(session?.mesoWeek || meso.week) || 1) === 1;
  const isLastSet = totalWorkSets >= 2 && workNumber >= totalWorkSets;
  const isClimberGripPull = Boolean(isClimber && (machine?.jointStress?.fingers || 0) >= 0.45);
  const isSafeFailureIsolation = Boolean(
    machine && !machine.compound && machine.id !== 'm_lower_back' && machine.id !== 'm_reverse_fly'
  );
  const isGuidedStackCompound = Boolean(
    machine && machine.compound && machine.loadType === 'stack' && !isClimberGripPull
  );

  // 1. Climber grip-heavy pulls: protect forearm flexors & pulleys from failure grinding
  if (isClimberGripPull) {
    return isPeakOrPushWeek
      ? {
          rirText: '1–2 RIR',
          dockCue: 'Grip-safe · 1–2 in tank',
          rowBadge: '',
          allowFailure: false,
          highlight: false,
        }
      : {
          rirText: '2 RIR',
          dockCue: 'Grip-safe · ~2 in tank',
          rowBadge: '',
          allowFailure: false,
          highlight: false,
        };
  }

  // 2. Pure Endurance focus: smooth submaximal lifting
  if (pureEndurance) {
    return {
      rirText: '2 RIR',
      dockCue: 'Leave ~2 smooth in tank',
      rowBadge: '',
      allowFailure: false,
      highlight: false,
    };
  }

  // 3. Max Strength compounds (or Pure Max Strength without Hypertrophy)
  if (wantsStrength && (machine?.compound || !wantsMuscle)) {
    if (isPeakOrPushWeek) {
      if (!machine?.compound && isLastSet) {
        return {
          rirText: '0–1 RIR',
          dockCue: 'Last set · 0–1 in tank',
          rowBadge: ' · 0–1 RIR',
          allowFailure: false,
          highlight: true,
        };
      }
      return {
        rirText: '1 RIR',
        dockCue: 'Peak force · ~1 shy (no fail)',
        rowBadge: ' · 1 RIR',
        allowFailure: false,
        highlight: false,
      };
    }
    return {
      rirText: '2 RIR',
      dockCue: machine?.compound ? 'Strength · ~2 fast in tank' : 'Leave ~2 in tank',
      rowBadge: '',
      allowFailure: false,
      highlight: false,
    };
  }

  // 4. Safe single-joint / core isolations (Hypertrophy, Body Recomp, Fat Loss, Powerbuilding)
  if (isSafeFailureIsolation) {
    if (isWeek1) {
      return isLastSet
        ? {
            rirText: '1 RIR',
            dockCue: 'Last set · ~1 in tank',
            rowBadge: ' · 1 RIR',
            allowFailure: false,
            highlight: false,
          }
        : {
            rirText: '2 RIR',
            dockCue: 'Week 1 · leave ~2 in tank',
            rowBadge: '',
            allowFailure: false,
            highlight: false,
          };
    }
    if (isPeakOrPushWeek) {
      return isLastSet
        ? {
            rirText: '0 RIR',
            dockCue: '🔥 Last set · go to failure',
            rowBadge: ' · to failure',
            allowFailure: true,
            highlight: true,
          }
        : {
            rirText: '1 RIR',
            dockCue: 'Push week · ~1 in tank',
            rowBadge: ' · 1 RIR',
            allowFailure: false,
            highlight: false,
          };
    }
    return isLastSet
      ? {
          rirText: '0–1 RIR',
          dockCue: '🔥 Last set · 0–1 shy / fail',
          rowBadge: ' · 0–1 RIR',
          allowFailure: true,
          highlight: true,
        }
      : {
          rirText: '1–2 RIR',
          dockCue: 'Leave 1–2 in tank',
          rowBadge: '',
          allowFailure: false,
          highlight: false,
        };
  }

  // 5. Reverse Butterfly / rear-delt posture
  if (machine?.id === 'm_reverse_fly') {
    return {
      rirText: isPeakOrPushWeek ? '1 RIR' : '1–2 RIR',
      dockCue: isPeakOrPushWeek ? 'Strict form · ~1 in tank' : 'Strict form · 1–2 in tank',
      rowBadge: '',
      allowFailure: false,
      highlight: false,
    };
  }

  // 6. Multi-joint compounds (Hypertrophy / Body Recomp / Fat Loss)
  if (isWeek1) {
    return {
      rirText: '2 RIR',
      dockCue: 'Week 1 · leave ~2 in tank',
      rowBadge: '',
      allowFailure: false,
      highlight: false,
    };
  }
  if (isPeakOrPushWeek) {
    if (isLastSet && isGuidedStackCompound && wantsMuscle) {
      return {
        rirText: '0–1 RIR',
        dockCue: '🔥 Last set · 0–1 in tank',
        rowBadge: ' · 0–1 RIR',
        allowFailure: false,
        highlight: true,
      };
    }
    return {
      rirText: '1 RIR',
      dockCue: 'Push week · stop ~1 shy',
      rowBadge: ' · 1 RIR',
      allowFailure: false,
      highlight: false,
    };
  }

  return isLastSet
    ? {
        rirText: '1–2 RIR',
        dockCue: 'Last set · 1–2 in tank',
        rowBadge: '',
        allowFailure: false,
        highlight: false,
      }
    : {
        rirText: '2 RIR',
        dockCue: 'Leave ~2 in tank',
        rowBadge: '',
        allowFailure: false,
        highlight: false,
      };
}

export function describeWeekEffortSummary(athlete = {}, weekNum = null) {
  const meso = getMesocyclePhase(weekNum || athlete?.mesocycle?.week || 1, athlete);
  if (meso.deload) {
    return `${meso.name}: 3–4 RIR easy speed (−45% sets, −10% load) to shed fatigue.`;
  }
  const wantsStrength = hasAthleteGoal(athlete, 'max_strength');
  const wantsMuscle = hasAthleteGoal(athlete, 'hypertrophy');
  if (wantsStrength && !wantsMuscle) {
    return meso.rir <= 1
      ? `${meso.name}: ~1 RIR peak force on compounds (never grind to failure; keep reps crisp).`
      : `${meso.name}: ~2 RIR fast bar speed on compounds to build strength without CNS burnout.`;
  }
  if (meso.week === 1 && meso.block === 1) {
    return `${meso.name}: ~2 RIR baseline effort (1 RIR on final isolation sets) while tissues adapt.`;
  }
  if (meso.rir <= 1) {
    return `${meso.name}: ~1 RIR on compounds · go to failure (0 RIR) on final set of safe isolations before next week’s deload.`;
  }
  return `${meso.name}: 1–2 RIR on compounds · push final set of safe isolations to 0–1 RIR / failure.`;
}

