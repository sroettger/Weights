/**
 * Weights — Manegg Motion Architectural Floor Plan & Official Matrix Fitness Catalog Mapping (28m × 18m)
 *
 * 100% Photo-Verified across all 3 wings (`PXL_20261123_*`, `PXL_20261125_*`, `PXL_20261129_*`, `PXL_20261205_*`):
 * 1. U-Shaped Building Footprint around Central Concrete/Ochre Core (`x = 9.4..19.4m, y = 0.8..12.1m`):
 *    - West Wing (Section 1, `x = 0.8..10.4m, y = 0.8..17.2m`): NW Door -> MG-A96 GHD -> MG-MR690 Half Rack -> WC Women/Men
 *      -> East Mirror #1 (`x = 10.4m`) -> 1.0m inward step at `y = 8.4m` -> East Mirror #2 (`x = 9.4m`) behind Lat Pulldown
 *      -> Concrete Corner Column at `(9.4, 12.1)`.
 *    - Middle Corridor (Section 2, `x = 8.2..20.8m, y = 12.1..17.2m` — 5.1m wide, zero mirrors!):
 *      * North Raw-Concrete Core Wall (`y = 12.1m, x = 9.4..19.4m`) — 6 Matrix Ultra Console stations (W -> E):
 *        G7-S70 Seated Leg Press + Calf Press (10.7m) -> G7-S71 Leg Ext (12.6m) -> G7-S72 Seated Leg Curl (14.3m)
 *        -> G7-S52 Back Ext (16.0m) -> G7-S13 Chest Press (18.2m) -> G7-S22 Pec Fly / Rear Delt (20.2m, at East concrete corner).
 *      * South Courtyard Window Wall (`y = 17.2m`) — 7 Matrix Ultra Console stations (W -> E):
 *        G7-S78 Ultra Glute (8.15m) -> Back-to-back G7-S74 Hip Adductor (9.6m, facing E) + G7-S75 Hip Abductor (11.05m, facing W)
 *        -> G7-S79 Ultra Hip Thrust (13.0m) -> G7-S51 Ab Crunch (15.3m) -> G7-S55 Rotary Torso (16.9m)
 *        -> Open "MANEGG MOTION" window bay -> G7-S23 Shoulder Press (19.9m) -> SE Glass Courtyard Door (`x = 20.85..21.95m`).
 *    - East Wing (Section 3, `x = 19.4..27.2m, y = 0.8..17.2m` — verified in `PXL_20261205_094436..094534`):
 *      * West Core Wall (N -> S): Swiss Ball Rack + Plyo Box -> 2 × C-PS ClimbMills -> G7-S34 Ultra Row + G7-S33 Ultra Lat Pulldown.
 *      * North Wall (W -> E): North Glass Exit Door (`x = 20.95..21.95m`) -> Vertical Hex Dumbbell Tree -> Arched Mirror & Clock -> Open Mat Bay.
 *      * Center Spine (N -> S): VS-VFT+VS-FTS30 Functional Trainer -> Sensopro Luna Cage -> TBC Total Body Cycle -> 3-Stack Ultra Arm/Delt Island (`G7-S21` Lateral Raise NNE, `G7-S42` Triceps Press SE, `G7-S40` Biceps Curl WSW).
 *      * East Window Wall (N -> S): NE Kettlebell/BOSU/Hanging-Mat Rack -> 2 × Rowers -> 3 × T-PS Treadmills -> 2 × R-PS Recumbent Cycles -> 3 × A-PS Ascent Trainers.
 *      * South Window Wall (W -> E from SE Door): KRANKcycle Upper-Body Ergometer -> 3 × U-PS Upright Cycles.
 */

import { getMatrixModel } from './matrix-catalog.js';

export const FLOOR_DIMS = {
  width: 28,
  height: 18,
  sec1Width: 10.4,
  sec1Depth: 17.2,
  westStepY: 9.9,
  westStepIn: 0.8,
  eastStepY: 8.4,
  eastStepIn: 1.0,
  sec2OpenY: 12.1,
  coreEastX: 19.4,
};

export const FLOOR_ZONES = [
  { id: 'racks_db', code: '1A', name: 'Free Weights & Racks', x: 0.8, y: 0.8, w: 9.6, h: 7.6 },
  { id: 'window_plate', code: '1B', name: 'West & South Window · Magnum Plate-Loaded', x: 0.8, y: 3.6, w: 3.8, h: 13.6 },
  { id: 'pull', code: '1C', name: '4-Stack Cable & Crossover', x: 4.2, y: 8.8, w: 4.8, h: 6.0 },
  { id: 'lower', code: '2A', name: 'Middle Section · Concrete Wall (Ultra Legs)', x: 9.5, y: 12.1, w: 6.0, h: 2.4 },
  { id: 'push', code: '2B', name: 'Middle Section · Concrete & Window (Ultra Upper)', x: 17.2, y: 12.1, w: 4.0, h: 5.1 },
  { id: 'core', code: '2C', name: 'Middle Section · South Window (Hip & Core)', x: 7.5, y: 14.8, w: 10.1, h: 2.4 },
  { id: 'cardio', code: '3A', name: 'Section 3 · East Cardio, Ultra Arms/Back & Functional Wing', x: 19.4, y: 0.8, w: 7.8, h: 16.4 },
];

export const FLOOR_FIXTURES = [
  // Section 1: North & Free-Weight Bay (Verified in PXL_20261123_080640960 & PXL_20261125_082452589)
  { id: 'fx_ghd', matrixCode: 'MG-A96', label: 'GHD', x: 1.15, y: 1.45, w: 1.65, h: 0.85 },
  { id: 'fx_rack', matrixCode: 'MG-MR690', label: 'Half Rack', x: 3.6, y: 0.95, w: 2.07, h: 1.71 },
  { id: 'fx_bb_tree', matrixCode: 'MG-A98', label: 'Barbells', x: 3.65, y: 3.85, w: 1.45, h: 0.9 },
  { id: 'fx_flat_bench', matrixCode: 'MG-A678', label: 'Flat Bench', x: 8.3, y: 2.6, w: 1.73, h: 1.28 },
  { id: 'fx_preacher', matrixCode: 'MG-A62', label: 'Scott Curl', x: 6.15, y: 4.05, w: 1.15, h: 0.95 },
  { id: 'fx_db_b1', matrixCode: 'MG-A85', label: '', x: 5.35, y: 5.45, w: 1.35, h: 0.75 },
  { id: 'fx_db_b2', matrixCode: 'MG-A85', label: '', x: 5.75, y: 7.05, w: 1.35, h: 0.75 },
  { id: 'fx_db_rack', matrixCode: 'MG-A538', label: 'Dumbbells', x: 9.4, y: 4.15, w: 0.85, h: 4.1 },
  // Section 1: West & South Courtyard Window Walls + Center Cable Island (Verified in PXL_20261125_082506722 & 082542446)
  { id: 'fx_pl_press', matrixCode: 'MG-PL12', label: 'Vert Press', x: 1.95, y: 10.85, w: 1.47, h: 1.69 },
  { id: 'fx_inc_bb', matrixCode: 'MG-A679', label: 'Incline Bar', x: 2.35, y: 13.45, w: 1.85, h: 1.28 },
  { id: 'fx_perfect_squat', matrixCode: 'VY-400-03', label: 'Perf Squat', x: 2.35, y: 15.75, w: 1.57, h: 0.84 },
  { id: 'fx_rev_hyper', matrixCode: 'MG-405', label: 'Rev Back', x: 4.95, y: 15.5, w: 1.09, h: 1.45 },
  { id: 'fx_4stack', matrixCode: 'MG-5STACK', label: '4-Stack', x: 6.15, y: 9.15, w: 1.3, h: 1.3 },
  { id: 'fx_crossover', matrixCode: 'MG-924', label: 'Crossover', x: 6.25, y: 12.95, w: 1.1, h: 0.95 },
  { id: 'fx_lat_row_2', matrixCode: 'MG-946', label: 'Lat / Row', x: 7.35, y: 13.05, w: 1.55, h: 0.72 },
  // Section 2: South Window Row Matrix Ultra Fixtures (Verified in PXL_20261125_082542446 & PXL_20261129_135134388..135213917)
  { id: 'fx_glute', matrixCode: 'G7-S78', label: 'Glute', x: 7.5, y: 15.75, w: 1.25, h: 0.9 },
  { id: 'fx_hip_add', matrixCode: 'G7-S74', label: 'Hip Add', x: 8.9, y: 15.65, w: 1.3, h: 1.05 },
  { id: 'fx_hip_abd', matrixCode: 'G7-S75', label: 'Hip Abd', x: 10.3, y: 15.65, w: 1.3, h: 1.05 },
  { id: 'fx_rotary_torso', matrixCode: 'G7-S55', label: 'Torso Rot', x: 16.6, y: 15.6, w: 1.18, h: 1.25 },
  // Section 3: West Core Wall (Verified in PXL_20261205_094508120..094522481 — both Ultra Row & Lat face West 270°)
  { id: 'fx_swiss_balls', matrixCode: 'TURF-MAT', label: 'Balls', x: 19.55, y: 0.95, w: 0.75, h: 0.85 },
  { id: 'fx_climb_2', matrixCode: 'C-PS', label: '', x: 19.55, y: 2.45, w: 1.5, h: 0.8 },
  { id: 'fx_ultra_row', matrixCode: 'G7-S34', label: 'Ultra Row', x: 19.5, y: 5.4, w: 1.55, h: 1.22 },
  { id: 'fx_ultra_lat', matrixCode: 'G7-S33', label: 'Ultra Lat', x: 19.5, y: 6.9, w: 1.55, h: 1.45 },
  // Section 3: North Wall & Center Functional / Ultra Arm-Delt Spine (Verified in PXL_20261205_094436..094534)
  { id: 'fx_vert_db', matrixCode: 'MG-A69', label: 'Hex DB', x: 23.05, y: 0.95, w: 0.65, h: 0.65 },
  { id: 'fx_func_trainer', matrixCode: 'VS-VFT', label: 'Func Cable', x: 22.35, y: 2.85, w: 1.46, h: 1.2 },
  { id: 'fx_sensopro', matrixCode: 'SENSOPRO', label: 'Sensopro', x: 22.4, y: 4.75, w: 1.45, h: 2.2 },
  { id: 'fx_airbike', matrixCode: 'TBC', label: 'Air Bike', x: 22.25, y: 7.65, w: 0.73, h: 1.35 },
  { id: 'fx_lat_raise', matrixCode: 'G7-S21', label: 'Lat Raise', x: 22.25, y: 10.0, w: 1.1, h: 1.2 },
  { id: 'fx_biceps_curl', matrixCode: 'G7-S40', label: 'Biceps', x: 21.05, y: 11.35, w: 1.2, h: 1.15 },
  { id: 'fx_triceps_press', matrixCode: 'G7-S42', label: 'Triceps', x: 22.6, y: 11.75, w: 1.2, h: 1.2 },
  // Section 3: East Window Wall (NE KB/BOSU/Mat Rack + 2 Rowers + 3 Treadmills + 2 Recumbent + 3 Ascent Trainers)
  { id: 'fx_storage_rack', matrixCode: 'MX-CONNEXUS', label: 'KB & Mats', x: 26.15, y: 0.95, w: 0.85, h: 1.4 },
  { id: 'fx_rower_2', matrixCode: 'ROWER', label: '', x: 24.6, y: 3.35, w: 2.23, h: 0.55 },
  { id: 'fx_tread_1', matrixCode: 'T-PS', label: '', x: 24.95, y: 4.25, w: 2.0, h: 0.82 },
  { id: 'fx_tread_3', matrixCode: 'T-PS', label: '', x: 24.95, y: 6.7, w: 2.0, h: 0.82 },
  { id: 'fx_recumbent_1', matrixCode: 'R-PS', label: 'Recumbent', x: 25.3, y: 8.0, w: 1.65, h: 0.75 },
  { id: 'fx_recumbent_2', matrixCode: 'R-PS', label: '', x: 25.3, y: 9.0, w: 1.65, h: 0.75 },
  { id: 'fx_ellip_1', matrixCode: 'A-PS', label: 'Ascent', x: 25.15, y: 10.35, w: 1.78, h: 0.78 },
  { id: 'fx_ellip_2', matrixCode: 'A-PS', label: '', x: 25.15, y: 11.65, w: 1.78, h: 0.78 },
  { id: 'fx_ellip_3', matrixCode: 'A-PS', label: '', x: 25.15, y: 12.95, w: 1.78, h: 0.78 },
  // Section 3: South Window Row (KRANKcycle + 3 Upright Cycles facing South Courtyard)
  { id: 'fx_krankcycle', matrixCode: 'KRANK', label: 'Krank', x: 22.1, y: 15.6, w: 0.75, h: 1.3 },
  { id: 'fx_ubike_1', matrixCode: 'U-PS', label: '', x: 23.35, y: 15.75, w: 0.65, h: 1.1 },
  { id: 'fx_ubike_3', matrixCode: 'U-PS', label: '', x: 25.65, y: 15.75, w: 0.65, h: 1.1 },
];

export const FLOOR_PILLARS = [
  { x: 0.85, y: 3.15, w: 0.5, h: 0.5 }, // West wall pilaster 1
  { x: 0.85, y: 6.35, w: 0.5, h: 0.5 }, // West wall pilaster 2 (+ black wipe bin)
  { x: 9.35, y: 0.85, w: 0.5, h: 0.5 }, // NE grey corner pilaster next to Men's WC & AED
  { x: 6.95, y: 16.65, w: 0.5, h: 0.5 }, // South window pilaster #1 (between MG-405 Reverse Back Ext & G7-S78 Glute)
  { x: 9.1, y: 11.8, w: 0.6, h: 0.6 }, // Raw concrete corner column at Section 2 entrance (+ wipe bin)
  { x: 11.65, y: 16.75, w: 0.45, h: 0.45 }, // South window ochre mullion (+ white trash bin west of Hip Thrust)
  { x: 18.9, y: 11.6, w: 0.5, h: 0.5 }, // East corner of raw concrete core wall (between G7-S13 & G7-S22)
  { x: 19.4, y: 4.85, w: 0.35, h: 0.4 }, // Section 3 West core wall grey pilaster (between Ultra Row & ClimbMills)
  { x: 21.4, y: 3.35, w: 0.5, h: 0.5 }, // Section 3 North-Center freestanding grey column
  { x: 21.4, y: 9.85, w: 0.5, h: 0.5 }, // Section 3 South-Center freestanding grey column (+ black wipe bin)
  { x: 26.8, y: 2.5, w: 0.4, h: 1.4 }, // Section 3 East grey structural pier #1 (behind the 2 Rowers)
  { x: 26.8, y: 7.6, w: 0.4, h: 0.35 }, // Section 3 East window grey pier #2 (between Treadmills & Recumbent Bikes)
  { x: 26.8, y: 9.85, w: 0.4, h: 0.4 }, // Section 3 East window grey pier #3 (between Recumbent Bikes & Ascent Trainers)
];

export const GYM_MACHINES = [
  // === SECTION 1: MIRROR-FREE PHOTO-VERIFIED MATRIX STATIONS ===
  {
    id: 'm_smith_incline',
    matrixCode: 'MG-PL62',
    name: 'Smith Incline Press',
    gymLabel: 'Multipresse · Matrix MG-PL62',
    shortName: 'Smith Press',
    muscleTag: 'Upper Chest & Shoulders',
    tier: 't1_upper',
    zone: 'window_plate',
    sectionMapped: true,
    pos: { x: 2.2, y: 4.9 },
    widthM: 1.11,
    depthM: 2.31,
    facingDeg: 90,
    loadType: 'plate_per_side',
    tareKg: 11.3,
    movement: 'horiz_push',
    compound: true,
    stepKg: 2.5,
    baselineWorkKg: 7.5,
    baselineReps: 8,
    setup: '30° bench inside Matrix MG-PL62 Smith frame (11.3 kg counterbalanced bar) · Hook safety catches',
    cue: 'Lower bar to upper chest with elbows ~45° · Press up and rotate hooks to rack',
    muscles: { chest: 1.0, shoulders: 0.65, triceps: 0.55 },
    jointStress: { fingers: 0.15, shoulder: 0.6, lower_back: 0.1, knee: 0 },
  },
  {
    id: 'm_leg_press',
    matrixCode: 'MG-PL70',
    name: '45° Sled Leg Press',
    gymLabel: '45° Beinpresse · Matrix MG-PL70',
    shortName: '45° Leg Press',
    muscleTag: 'Quads & Glutes',
    tier: 't2_lean_legs',
    zone: 'window_plate',
    sectionMapped: true,
    pos: { x: 2.3, y: 8.3 },
    widthM: 2.29,
    depthM: 1.71,
    facingDeg: 90,
    loadType: 'plate_per_side',
    tareKg: 75.7,
    movement: 'squat',
    compound: true,
    stepKg: 2.5,
    baselineWorkKg: 12.5,
    baselineReps: 8,
    setup: 'Feet shoulder-width mid-sled (75.7 kg empty sled) · Press up & rotate side safety handles outward',
    cue: 'Lower sled 2s to ~90° knees (keep tailbone glued down) · Drive without locking knees',
    muscles: { quads: 1.0, glutes: 0.75, adductors: 0.4 },
    jointStress: { fingers: 0, shoulder: 0, lower_back: 0.2, knee: 0.65 },
  },
  {
    id: 'm_low_row',
    matrixCode: 'MG-5STACK',
    name: 'Seated Low Cable Row',
    gymLabel: 'Ruderzug · West Side of MG-5STACK',
    shortName: 'Cable Row',
    muscleTag: 'Mid-Back & Scapulae',
    tier: 't1_upper',
    zone: 'pull',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 4.8, y: 9.8 },
    widthM: 2.1,
    depthM: 0.9,
    facingDeg: 90,
    loadType: 'stack',
    stackMode: 'magnum_heavy',
    movement: 'horiz_pull',
    compound: true,
    stepKg: 2.3,
    baselineWorkKg: 33.8,
    baselineReps: 10,
    setup: 'Plant feet on angled Matrix footplate · Knees slightly bent · Sit tall with braced abs',
    cue: 'Keep torso still (no swinging) · Pull row handle to lower ribs & squeeze blades 1s',
    muscles: { upper_back: 1.0, lats: 0.7, rear_delt: 0.5, biceps: 0.5 },
    jointStress: { fingers: 0.5, shoulder: 0.2, lower_back: 0.2, knee: 0 },
  },
  {
    id: 'm_lat_pull',
    matrixCode: 'MG-5STACK',
    sharedSeatGroup: 'mg5_latzug',
    name: 'Lat Pulldown · Wide Bar',
    gymLabel: 'Latzug · East Side of MG-5STACK',
    shortName: 'Lat Pull',
    muscleTag: 'Upper Back & Lats',
    tier: 't1_upper',
    zone: 'pull',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 8.3, y: 9.3 },
    widthM: 1.2,
    depthM: 1.1,
    facingDeg: 270,
    loadType: 'stack',
    stackMode: 'magnum_heavy',
    movement: 'vert_pull',
    compound: true,
    stepKg: 2.3,
    baselineWorkKg: 38.3,
    baselineReps: 10,
    setup: 'East seat of 4-Stack Tower (backed by Mirror #2) · Lock thigh rollers snug · Wide angled bar',
    cue: 'Pull shoulders down away from ears first, then drive bar to upper chest',
    muscles: { lats: 1.0, upper_back: 0.6, biceps: 0.55, forearms: 0.4 },
    jointStress: { fingers: 0.55, shoulder: 0.35, lower_back: 0.05, knee: 0 },
  },
  {
    id: 'm_pullup',
    matrixCode: 'MG-5STACK',
    sharedSeatGroup: 'mg5_latzug',
    name: 'Lat Pulldown · Close Neutral',
    gymLabel: 'Latzug · V-Handle (East Seat)',
    shortName: 'Close Pull',
    muscleTag: 'Lats, Lock-Off & Arms',
    tier: 't1_upper',
    zone: 'pull',
    sectionMapped: true,
    pos: { x: 8.3, y: 10.6 },
    widthM: 1.2,
    depthM: 1.1,
    facingDeg: 270,
    loadType: 'stack',
    stackMode: 'magnum_heavy',
    movement: 'vert_pull',
    compound: true,
    stepKg: 2.3,
    baselineWorkKg: 38.3,
    baselineReps: 8,
    setup: 'East Latzug seat (not standing Triceps side) · Swap wide bar for chrome V-handle · Lock thighs snug',
    cue: 'Lean back 10° · Drive elbows tight past ribs to lower chest (lock-off power)',
    muscles: { lats: 1.0, biceps: 0.7, upper_back: 0.55, forearms: 0.45 },
    jointStress: { fingers: 0.5, shoulder: 0.25, lower_back: 0.05, knee: 0 },
  },

  // === MIDDLE SECTION (SECTION 2): PHOTO-VERIFIED MATRIX ULTRA CONSOLE STATIONS (`PXL_20261129_*.jpg`) ===
  {
    id: 'm_seated_leg_press',
    matrixCode: 'G7-S70',
    sharedSeatGroup: 'g7_leg_press',
    name: 'Seated Leg Press',
    gymLabel: 'Beinpresse sitzend · Matrix G7-S70',
    shortName: 'Seat Leg Press',
    muscleTag: 'Quads & Glutes (Console)',
    tier: 't2_lean_legs',
    zone: 'lower',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 10.7, y: 12.55 },
    widthM: 2.06,
    depthM: 1.14,
    facingDeg: 270,
    loadType: 'stack',
    stackMode: 'ultra_leg_press',
    movement: 'squat',
    compound: true,
    stepKg: 2.3,
    baselineWorkKg: 72,
    baselineReps: 10,
    setup: 'North concrete wall #1 · Thumb-switch sled (1–8) so knees start ~90° · Feet mid MATRIX plate',
    cue: 'Anchor hips with side handles · Press smoothly without locking knees',
    muscles: { quads: 1.0, glutes: 0.7, adductors: 0.35 },
    jointStress: { fingers: 0, shoulder: 0, lower_back: 0.1, knee: 0.55 },
  },
  {
    id: 'm_calf',
    matrixCode: 'G7-S70',
    sharedSeatGroup: 'g7_leg_press',
    name: 'Calf Press · Seated Leg Press',
    gymLabel: 'Wadenpresse an Beinpresse · Matrix G7-S70',
    shortName: 'Calf Press',
    muscleTag: 'Calves & Slab Footwork (Console)',
    tier: 't4_isolation',
    zone: 'lower',
    sectionMapped: true,
    pos: { x: 10.7, y: 13.55 },
    widthM: 2.06,
    depthM: 1.14,
    facingDeg: 270,
    loadType: 'stack',
    stackMode: 'ultra_leg_press',
    movement: 'calf',
    compound: false,
    stepKg: 2.3,
    baselineWorkKg: 54,
    baselineReps: 12,
    setup: 'North concrete wall #1 (Seated Leg Press G7-S70) · Sled out (pos 6–8) so legs are nearly straight · Balls of feet on bottom edge',
    cue: 'Keep knees soft-locked (~5°) · Pause 2s in deep heel stretch off bottom edge, then press high onto big toes',
    muscles: { calves: 1.0 },
    jointStress: { fingers: 0, shoulder: 0, lower_back: 0.02, knee: 0.05 },
  },
  {
    id: 'm_leg_ext',
    matrixCode: 'G7-S71',
    name: 'Seated Leg Extension',
    gymLabel: 'Beinstrecker · Matrix G7-S71',
    shortName: 'Leg Ext',
    muscleTag: 'Front of Thighs (Quads)',
    tier: 't4_isolation',
    zone: 'lower',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 12.6, y: 12.9 },
    widthM: 1.22,
    depthM: 1.26,
    facingDeg: 270,
    loadType: 'stack',
    stackMode: 'ultra_standard',
    movement: 'knee_ext',
    compound: false,
    stepKg: 1.1,
    baselineWorkKg: 36,
    baselineReps: 12,
    setup: 'North concrete wall #2 (facing West) · Back pad 4 · Shin pad rests on front of ankles above shoes',
    cue: 'Kick legs straight up · Hold 1s at top, lower under control',
    muscles: { quads: 1.0 },
    jointStress: { fingers: 0, shoulder: 0, lower_back: 0, knee: 0.7 },
  },
  {
    id: 'm_leg_curl',
    matrixCode: 'G7-S72',
    name: 'Seated Leg Curl',
    gymLabel: 'Beinbeuger · Matrix G7-S72',
    shortName: 'Leg Curl',
    muscleTag: 'Hamstrings · Back of Thighs',
    tier: 't3_posterior',
    zone: 'lower',
    sectionMapped: true,
    pos: { x: 14.3, y: 12.9 },
    widthM: 1.49,
    depthM: 1.17,
    facingDeg: 90,
    loadType: 'stack',
    stackMode: 'ultra_standard',
    movement: 'knee_flex',
    compound: false,
    stepKg: 1.1,
    baselineWorkKg: 36,
    baselineReps: 10,
    setup: 'North concrete wall #3 (facing East) · Back pad 4 · Roller behind ankles · Lock thigh pad snug',
    cue: 'Pull heels all the way under the seat and control the 2s return',
    muscles: { hamstrings: 1.0, calves: 0.2 },
    jointStress: { fingers: 0, shoulder: 0, lower_back: 0.05, knee: 0.25 },
  },
  {
    id: 'm_lower_back',
    matrixCode: 'G7-S52',
    name: 'Seated Back Extension',
    gymLabel: 'Rückenstrecker · Matrix G7-S52',
    shortName: 'Back Ext',
    muscleTag: 'Lower Back Posture',
    tier: 't3_posterior',
    zone: 'core',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 16.0, y: 12.9 },
    widthM: 1.28,
    depthM: 1.2,
    facingDeg: 90,
    loadType: 'stack',
    stackMode: 'ultra_standard',
    movement: 'hinge',
    compound: false,
    stepKg: 1.1,
    baselineWorkKg: 24.8,
    baselineReps: 12,
    setup: 'North concrete wall #4 · Upper-back roller across shoulder blades · Brace feet on dual curved plates',
    cue: 'Brace abs · Hinge back to upright posture (do not arch past straight)',
    muscles: { lower_back: 1.0, glutes: 0.4, hamstrings: 0.3 },
    jointStress: { fingers: 0, shoulder: 0, lower_back: 0.75, knee: 0 },
  },
  {
    id: 'm_chest_press',
    matrixCode: 'G7-S13',
    name: 'Seated Chest Press',
    gymLabel: 'Brustpresse · Matrix G7-S13',
    shortName: 'Chest Press',
    muscleTag: 'Chest & Triceps (Shoulder-Safe)',
    tier: 't1_upper',
    zone: 'push',
    sectionMapped: true,
    pos: { x: 18.2, y: 13.0 },
    widthM: 1.41,
    depthM: 1.4,
    facingDeg: 180,
    loadType: 'stack',
    stackMode: 'ultra_standard',
    movement: 'horiz_push',
    compound: true,
    stepKg: 1.1,
    baselineWorkKg: 36,
    baselineReps: 10,
    setup: 'North concrete wall #5 · Seat 4 (handles mid-chest) · Use foot-assist start pedal & vertical neutral grips',
    cue: 'Keep shoulder blades pinned to pad · Press converging arms forward smoothly',
    muscles: { chest: 1.0, triceps: 0.6, shoulders: 0.45 },
    jointStress: { fingers: 0.1, shoulder: 0.25, lower_back: 0, knee: 0 },
  },
  {
    id: 'm_butterfly',
    matrixCode: 'G7-S22',
    sharedSeatGroup: 'g7_pec_rear_fly',
    name: 'Pec Fly · Butterfly',
    gymLabel: 'Butterfly · Matrix G7-S22',
    shortName: 'Butterfly',
    muscleTag: 'Chest Fly (Console)',
    tier: 't4_isolation',
    zone: 'push',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 20.2, y: 12.55 },
    widthM: 1.65,
    depthM: 1.44,
    facingDeg: 90,
    loadType: 'stack',
    stackMode: 'ultra_standard',
    movement: 'pec_fly',
    compound: false,
    stepKg: 1.1,
    baselineWorkKg: 29.3,
    baselineReps: 12,
    setup: 'East end of concrete wall (#6, facing East) · Overhead cam arms · Seat so hands sit slightly below shoulders',
    cue: 'Soft bend in elbows · Sweep arms together in a wide hug',
    muscles: { chest: 1.0, shoulders: 0.3 },
    jointStress: { fingers: 0.05, shoulder: 0.5, lower_back: 0, knee: 0 },
  },
  {
    id: 'm_reverse_fly',
    matrixCode: 'G7-S22',
    sharedSeatGroup: 'g7_pec_rear_fly',
    name: 'Reverse Butterfly · Rear Delt',
    gymLabel: 'Reverse Butterfly · Matrix G7-S22',
    shortName: 'Rev Fly',
    muscleTag: 'Rear Shoulders & Upper Back',
    tier: 't4_isolation',
    zone: 'push',
    sectionMapped: true,
    pos: { x: 20.2, y: 13.55 },
    widthM: 1.65,
    depthM: 1.44,
    facingDeg: 270,
    loadType: 'stack',
    stackMode: 'ultra_standard',
    movement: 'scapular',
    compound: false,
    stepKg: 1.1,
    baselineWorkKg: 22.5,
    baselineReps: 12,
    setup: 'East end of concrete wall (#6) · Pull overhead cam pins to REAR DELT holes · Sit facing chest pad',
    cue: 'Chest against pad · Horizontal grips · Sweep arms wide & squeeze rear delts',
    muscles: { rear_delt: 1.0, upper_back: 0.7 },
    jointStress: { fingers: 0.05, shoulder: 0.15, lower_back: 0, knee: 0 },
  },
  {
    id: 'm_ab_crunch',
    matrixCode: 'G7-S51',
    name: 'Seated Ab Crunch',
    gymLabel: 'Bauchpresse · Matrix G7-S51',
    shortName: 'Ab Crunch',
    muscleTag: 'Upper & Mid Abs',
    tier: 't4_isolation',
    zone: 'core',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 15.3, y: 16.2 },
    widthM: 1.21,
    depthM: 1.39,
    facingDeg: 0,
    loadType: 'stack',
    stackMode: 'ultra_standard',
    movement: 'core',
    compound: false,
    stepKg: 1.1,
    baselineWorkKg: 27,
    baselineReps: 12,
    setup: 'South window row (between Hip Thrust & Rotary Torso) · Seat 3 · Elbows on pads · Open palms (zero grip)',
    cue: 'Exhale hard and curl ribs down toward pelvis — zero arm pull',
    muscles: { core: 1.0 },
    jointStress: { fingers: 0.1, shoulder: 0.1, lower_back: 0.25, knee: 0 },
  },
  {
    id: 'm_shoulder_press',
    matrixCode: 'G7-S23',
    name: 'Converging Shoulder Press',
    gymLabel: 'Schulterpresse · Matrix G7-S23',
    shortName: 'Shoulder Press',
    muscleTag: 'Shoulders & Triceps',
    tier: 't1_upper',
    zone: 'push',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 19.9, y: 16.1 },
    widthM: 1.5,
    depthM: 1.45,
    facingDeg: 90,
    loadType: 'stack',
    stackMode: 'ultra_standard',
    movement: 'vert_push',
    compound: true,
    stepKg: 1.1,
    baselineWorkKg: 22.5,
    baselineReps: 10,
    setup: 'South window row (next to SE glass door) · Seat so handles start at ear height · Inner neutral grips',
    cue: 'Keep ribs down & back glued to pad · Press overhead without shrugging',
    muscles: { shoulders: 1.0, triceps: 0.65, chest: 0.35 },
    jointStress: { fingers: 0.1, shoulder: 0.55, lower_back: 0.1, knee: 0 },
  },
  {
    id: 'm_hip_thrust',
    matrixCode: 'G7-S79',
    name: 'Hip Thrust Machine',
    gymLabel: 'Hip Thrust · Matrix G7-S79',
    shortName: 'Hip Thrust',
    muscleTag: 'Glutes & Hip Tension (Console)',
    tier: 't2_lean_legs',
    zone: 'core',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 13.0, y: 16.1 },
    widthM: 1.75,
    depthM: 1.5,
    facingDeg: 90,
    loadType: 'stack',
    stackMode: 'ultra_leg_press',
    movement: 'hinge',
    compound: true,
    stepKg: 2.3,
    baselineWorkKg: 54,
    baselineReps: 10,
    setup: 'South window row (between Hip Abductor & Ab Crunch) · Upper back on pad · 12-pos floating hip pad · Feet on angled plate',
    cue: 'Keep chin tucked & ribs down · Drive hips up flat and squeeze glutes 1s',
    muscles: { glutes: 1.0, hamstrings: 0.5, lower_back: 0.25 },
    jointStress: { fingers: 0, shoulder: 0, lower_back: 0.2, knee: 0.15 },
  },

  // === SECTION 3: PHOTO-VERIFIED EAST CARDIO, ULTRA ARMS/BACK & FUNCTIONAL WING ===
  {
    id: 'm_abs_mat',
    matrixCode: 'TURF-MAT',
    name: 'Floor Mat · Hollow Leg Lowers',
    gymLabel: 'Mattenbereich · Turf Mat',
    shortName: 'Mat Core',
    muscleTag: 'Deep Core Tension',
    tier: 't4_isolation',
    zone: 'cardio',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 25.1, y: 1.95 },
    widthM: 1.0,
    depthM: 1.8,
    facingDeg: 90,
    loadType: 'bodyweight',
    movement: 'core',
    compound: false,
    stepKg: 0,
    baselineWorkKg: 0,
    baselineReps: 12,
    setup: 'North mirror bay (grab hanging mat from NE kettlebell/BOSU rack) · Lie flat, lower back glued down',
    cue: 'Slowly lower legs for 3s only as far as lower back stays glued down',
    muscles: { core: 1.0 },
    jointStress: { fingers: 0, shoulder: 0.05, lower_back: 0.15, knee: 0 },
  },
  {
    id: 'c_treadmill',
    matrixCode: 'T-PS',
    name: 'Treadmill',
    gymLabel: 'Laufband · Matrix Performance',
    shortName: 'Treadmill',
    muscleTag: 'Cardio · Running / Incline Walk',
    tier: 'cardio',
    zone: 'cardio',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 25.95, y: 5.95 },
    widthM: 0.93,
    depthM: 2.2,
    facingDeg: 90,
    loadType: 'cardio',
    movement: 'cardio_run',
    compound: false,
    stepKg: 0,
    baselineWorkKg: 0,
    baselineReps: 15,
    setup: 'East window row (3 Matrix Performance treadmills south of Rowers) · 1.5–2% incline · Light quick steps',
    cue: 'Steady nasal breathing in Zone 2; strong drive on intervals',
    muscles: { cardio: 1.0, calves: 0.3, legs: 0.3 },
    jointStress: { fingers: 0, shoulder: 0, lower_back: 0.2, knee: 0.45 },
  },
  {
    id: 'c_climbmill',
    matrixCode: 'C-PS',
    name: 'Stair Climber',
    gymLabel: 'Treppensteiger · Matrix ClimbMill',
    shortName: 'Stairs',
    muscleTag: 'Cardio · Glutes & Legs',
    tier: 'cardio',
    zone: 'cardio',
    sectionMapped: true,
    pos: { x: 20.3, y: 3.9 },
    widthM: 0.85,
    depthM: 1.65,
    facingDeg: 270,
    loadType: 'cardio',
    movement: 'cardio_stairs',
    compound: false,
    stepKg: 0,
    baselineWorkKg: 0,
    baselineReps: 15,
    setup: 'Section 3 NW core wall (2 Performance ClimbMills north of Ultra Seated Row) · Level 6–8 · Light fingertips on rails',
    cue: 'Step whole foot onto each stair — do not lean weight on rails',
    muscles: { cardio: 1.0, glutes: 0.5, quads: 0.4, calves: 0.3 },
    jointStress: { fingers: 0, shoulder: 0, lower_back: 0.15, knee: 0.35 },
  },
  {
    id: 'c_rower',
    matrixCode: 'ROWER',
    name: 'Rowing Machine',
    gymLabel: 'Rudergerät · Matrix Rower',
    shortName: 'Rower',
    muscleTag: 'Full-Body Warm-up & Cardio',
    tier: 'cardio',
    zone: 'cardio',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 25.7, y: 2.85 },
    widthM: 0.55,
    depthM: 2.23,
    facingDeg: 90,
    loadType: 'cardio',
    movement: 'cardio_row',
    compound: false,
    stepKg: 0,
    baselineWorkKg: 0,
    baselineReps: 10,
    setup: 'NE window row (2 Matrix magnetic rowers north of Treadmills) · Resistance 4–6 · Foot strap across mid-shoe',
    cue: 'Push legs first, then lean back, then pull handle to ribs',
    muscles: { cardio: 1.0, back: 0.4, legs: 0.4 },
    jointStress: { fingers: 0.35, shoulder: 0.15, lower_back: 0.35, knee: 0.2 },
  },
  {
    id: 'c_bike',
    matrixCode: 'U-PS',
    name: 'Stationary Bike',
    gymLabel: 'Fahrrad · Matrix Performance Cycle',
    shortName: 'Bike',
    muscleTag: 'Low-Impact Cardio',
    tier: 'cardio',
    zone: 'cardio',
    sectionMapped: true,
    labelAnchor: 'above',
    pos: { x: 24.8, y: 16.25 },
    widthM: 0.65,
    depthM: 1.1,
    facingDeg: 180,
    loadType: 'cardio',
    movement: 'cardio_bike',
    compound: false,
    stepKg: 0,
    baselineWorkKg: 0,
    baselineReps: 15,
    setup: 'South window row (3 Performance Upright Cycles facing courtyard; 2 Recumbent Cycles on East wall) · 80–90 rpm',
    cue: 'Relax shoulders and keep a lively cadence',
    muscles: { cardio: 1.0, quads: 0.35 },
    jointStress: { fingers: 0, shoulder: 0, lower_back: 0.05, knee: 0.15 },
  },
];

export const GERMAN_MACHINE_NAMES = {
  m_smith_incline: 'Multipresse · Schrägbankdrücken',
  m_leg_press: '45°-Beinpresse (Schlitten)',
  m_calf: 'Wadenpresse (an der Beinpresse)',
  m_low_row: 'Ruderzug sitzend (Kabelturm)',
  m_lat_pull: 'Latzug breit (Stange)',
  m_pullup: 'Latzug eng (V-Griff / Parallelgriff)',
  m_seated_leg_press: 'Beinpresse sitzend',
  m_leg_ext: 'Beinstrecker',
  m_leg_curl: 'Beinbeuger sitzend',
  m_lower_back: 'Rückenstrecker',
  m_chest_press: 'Brustpresse',
  m_butterfly: 'Butterfly (Brust)',
  m_reverse_fly: 'Reverse Butterfly (Hintere Schulter)',
  m_ab_crunch: 'Bauchpresse (Abdominal Crunch)',
  m_shoulder_press: 'Schulterpresse',
  m_hip_thrust: 'Beckenheben / Hip Thrust',
  m_abs_mat: 'Mattenbereich · Beinheben im Liegen',
  c_treadmill: 'Laufband',
  c_climbmill: 'Treppensteiger (ClimbMill)',
  c_rower: 'Rudergerät (Ergometer)',
  c_bike: 'Fahrrad-Ergometer',
};

for (const gm of GYM_MACHINES) {
  if (!gm.nameDe && GERMAN_MACHINE_NAMES[gm.id]) {
    gm.nameDe = GERMAN_MACHINE_NAMES[gm.id];
  }
}

export function getGermanMachineName(machine) {
  if (!machine) return '';
  if (machine.nameDe) return machine.nameDe;
  if (GERMAN_MACHINE_NAMES[machine.id]) return GERMAN_MACHINE_NAMES[machine.id];
  const cat = machine.matrixCode ? getMatrixModel(machine.matrixCode) : null;
  if (cat?.de) return cat.de;
  return (machine.gymLabel || '').split(' · ')[0] || machine.name || '';
}

export function getMachineById(id) {
  return GYM_MACHINES.find((m) => m.id === id) || null;
}

export function getEffectiveFloorDims(floorOverrides = {}) {
  const rm = floorOverrides?.__room || {};
  return {
    width: Math.max(16, Math.min(50, Number(rm.width) || FLOOR_DIMS.width)),
    height: Math.max(12, Math.min(36, Number(rm.height) || FLOOR_DIMS.height)),
    sec1Width: Math.max(7, Math.min(20, Number(rm.sec1Width) || FLOOR_DIMS.sec1Width)),
    sec1Depth: Math.max(10, Math.min(30, Number(rm.sec1Depth) || FLOOR_DIMS.sec1Depth)),
    westStepY: Number(rm.westStepY) || FLOOR_DIMS.westStepY,
    westStepIn: Number.isFinite(Number(rm.westStepIn)) ? Number(rm.westStepIn) : FLOOR_DIMS.westStepIn,
    eastStepY: Number(rm.eastStepY) || FLOOR_DIMS.eastStepY,
    eastStepIn: Number.isFinite(Number(rm.eastStepIn)) ? Number(rm.eastStepIn) : FLOOR_DIMS.eastStepIn,
    sec2OpenY: Number(rm.sec2OpenY) || FLOOR_DIMS.sec2OpenY,
    coreEastX: Number(rm.coreEastX) || FLOOR_DIMS.coreEastX,
  };
}

export function getEffectivePos(machine, floorOverrides = {}) {
  if (!machine) return { x: 14, y: 9 };
  const ov = floorOverrides?.[machine.id];
  if (ov && Number.isFinite(ov.x) && Number.isFinite(ov.y)) {
    return { x: ov.x, y: ov.y };
  }
  return machine.pos;
}

function inferStackModeFromCode(code, fallbackMode) {
  if (!code) return fallbackMode;
  if (code === 'MG-924' || code === 'G7-S24' || code === 'VS-VFT') return 'crossover_2to1';
  if (code === 'MG-5STACK' || code === 'MG-946') return 'magnum_heavy';
  if (code === 'G7-S70' || code === 'G7-S79') return 'ultra_leg_press';
  if (code.startsWith('G7-S')) return 'ultra_standard';
  return fallbackMode;
}

export function getEffectiveMachineSpec(machine, floorOverrides = {}) {
  if (!machine) return null;
  const ov = floorOverrides?.[machine.id];
  if (!ov) return machine;
  const model = ov.matrixCode ? getMatrixModel(ov.matrixCode) : null;
  const effectiveCode = model?.code || machine.matrixCode;
  const effectiveLoadType =
    model?.loadType === 'plate_per_side' || model?.loadType === 'stack'
      ? model.loadType
      : machine.loadType;
  const effectiveStackMode = inferStackModeFromCode(effectiveCode, machine.stackMode);
  const effectiveStepKg =
    effectiveLoadType === 'plate_per_side'
      ? 2.5
      : effectiveLoadType === 'stack'
      ? effectiveStackMode === 'ultra_standard'
        ? 1.1
        : 2.3
      : machine.stepKg;
  return {
    ...machine,
    matrixCode: effectiveCode,
    loadType: effectiveLoadType,
    stackMode: effectiveStackMode,
    stepKg: effectiveStepKg,
    nameDe: model ? model.de : machine.nameDe,
    gymLabel: model ? `${model.de} · Matrix ${model.code}` : machine.gymLabel,
    widthM: model?.widthM || machine.widthM,
    depthM: model?.depthM || machine.depthM,
    tareKg: Number.isFinite(model?.tareKg) ? model.tareKg : machine.tareKg,
    facingDeg: Number.isFinite(ov.rot) ? ov.rot : machine.facingDeg,
    note: ov.note || '',
  };
}

export function buildFloorDiffSummary(floorOverrides = {}) {
  const lines = [];
  const rm = floorOverrides?.__room;
  if (rm) {
    const dims = getEffectiveFloorDims(floorOverrides);
    const roomParts = [];
    if (dims.width !== FLOOR_DIMS.width || dims.height !== FLOOR_DIMS.height) {
      roomParts.push(`Total gym: ${FLOOR_DIMS.width}×${FLOOR_DIMS.height}m -> ${dims.width}×${dims.height}m`);
    }
    if (dims.sec1Width !== FLOOR_DIMS.sec1Width || dims.sec1Depth !== FLOOR_DIMS.sec1Depth) {
      roomParts.push(`Section 1: ${FLOOR_DIMS.sec1Width}×${FLOOR_DIMS.sec1Depth}m -> ${dims.sec1Width}×${dims.sec1Depth}m`);
    }
    if (roomParts.length) {
      lines.push(`- **Room Dimensions**: ${roomParts.join(' · ')}`);
    }
  }

  for (const [id, ov] of Object.entries(floorOverrides || {})) {
    if (id === '__room' || !ov) continue;
    const m = getMachineById(id);
    if (!m) continue;
    const parts = [];
    if (Number.isFinite(ov.x) && Number.isFinite(ov.y) && (ov.x !== m.pos.x || ov.y !== m.pos.y)) {
      parts.push(`pos (${m.pos.x}, ${m.pos.y})m -> (${ov.x}, ${ov.y})m`);
    }
    if (ov.matrixCode && ov.matrixCode !== m.matrixCode) {
      const mod = getMatrixModel(ov.matrixCode);
      parts.push(`model ${m.matrixCode} -> ${ov.matrixCode}${mod ? ` (${mod.name})` : ''}`);
    }
    if (Number.isFinite(ov.rot) && ov.rot !== m.facingDeg) {
      parts.push(`facing ${m.facingDeg ?? 0}° -> ${ov.rot}°`);
    }
    if (ov.note) {
      parts.push(`note: "${ov.note}"`);
    }
    if (parts.length) {
      lines.push(`- **${m.name}** (\`${m.id}\`): ${parts.join(' · ')}`);
    }
  }

  if (!lines.length) return '';
  return `### Proposed Manegg Motion Floor Plan Updates\n${lines.join('\n')}`;
}

function buildCorridorWaypoints(p1, p2, dims) {
  const eastIn = Math.max(6.5, dims.sec1Width - dims.eastStepIn);
  const coreE = Math.min(dims.width - 3, dims.coreEastX);
  const openY = dims.sec2OpenY;
  const corridorY = openY + 2.05;
  const wGate = { x: eastIn - 0.5, y: corridorY };
  const eGate = { x: coreE + 1.4, y: corridorY };

  const inWestWing = (p) => p.x < eastIn && p.y < openY;
  const inEastWing = (p) => p.x > coreE && p.y < openY;

  if (inWestWing(p1) && inEastWing(p2)) return [p1, wGate, eGate, p2];
  if (inEastWing(p1) && inWestWing(p2)) return [p1, eGate, wGate, p2];
  if (inWestWing(p1) && p2.x > eastIn) return [p1, wGate, p2];
  if (inWestWing(p2) && p1.x > eastIn) return [p1, wGate, p2];
  if (inEastWing(p1) && p2.x < coreE) return [p1, eGate, p2];
  if (inEastWing(p2) && p1.x < coreE) return [p1, eGate, p2];
  return [p1, p2];
}

export function distanceMeters(mA, mB, floorOverrides = {}) {
  if (!mA || !mB || mA.id === mB.id) return 0;
  const a = getEffectivePos(mA, floorOverrides);
  const b = getEffectivePos(mB, floorOverrides);
  const dims = getEffectiveFloorDims(floorOverrides);
  const pts = buildCorridorWaypoints(a, b, dims);
  let total = 0;
  for (let i = 1; i < pts.length; i += 1) {
    total += Math.hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y);
  }
  return Math.round(total * 10) / 10;
}

export function getZoneInfo(zoneId) {
  return FLOOR_ZONES.find((z) => z.id === zoneId) || FLOOR_ZONES[0];
}

export function sharesPhysicalStation(a, b) {
  if (!a || !b) return false;
  if (a.id === b.id) return true;
  return Boolean(a.sharedSeatGroup && a.sharedSeatGroup === b.sharedSeatGroup);
}

export function findBestSubstitute(targetMachine, opts = {}) {
  const {
    excludeIds = [],
    painJoint = null,
    fromMachine = targetMachine,
    floorOverrides = {},
    forBusy = false,
  } = opts;
  const blocked = new Set([targetMachine.id, ...excludeIds]);

  const candidates = GYM_MACHINES.filter((m) => {
    if (blocked.has(m.id)) return false;
    if (forBusy && sharesPhysicalStation(targetMachine, m)) return false;
    if ((targetMachine.loadType === 'cardio') !== (m.loadType === 'cardio')) return false;
    if (painJoint && (m.jointStress?.[painJoint] || 0) > 0.3) return false;
    return true;
  });

  if (!candidates.length) return null;

  const targetMuscles = Object.keys(targetMachine.muscles || {});
  let best = null;
  let bestScore = -Infinity;

  for (const c of candidates) {
    let bioScore = 0;
    if (c.movement === targetMachine.movement) bioScore += 50;
    for (const mus of targetMuscles) {
      if (c.muscles?.[mus]) {
        bioScore += 30 * Math.min(targetMachine.muscles[mus], c.muscles[mus]);
      }
    }
    if (targetMachine.loadType !== 'cardio' && bioScore < 15) continue;

    let score = bioScore + (c.zone === targetMachine.zone ? 8 : 0);
    if (painJoint) {
      score -= (c.jointStress?.[painJoint] || 0) * 60;
    }
    score -= distanceMeters(fromMachine, c, floorOverrides) * 0.8;

    if (score > bestScore) {
      bestScore = score;
      best = c;
    }
  }

  return best;
}

/**
 * Renders the 100% photo-verified U-shaped 2D architectural floor plan of Manegg Motion:
 * - Section 1 (West Wing, x = 0.8..10.4m) + East Mirrors stepping inward to x = 9.4m
 * - Middle Section (Section 2, x = 9.4..19.4m, y = 12.1..17.2m) along the Raw Concrete Core Wall & South Windows
 * - Section 3 (East Cardio, Ultra Arms/Back & Functional Wing, x = 19.4..27.2m, y = 0.8..17.2m)
 */
export function renderFloorPlanSvg({
  activeId = null,
  prevId = null,
  partnerId = null,
  routeIds = [],
  completedIds = [],
  busyIds = [],
  floorOverrides = {},
  selectedEditId = null,
  compact = false,
  interactive = false,
} = {}) {
  const dims = getEffectiveFloorDims(floorOverrides);
  const W = 560;
  const H = 360;
  const sx = (x) => (x / dims.width) * W;
  const sy = (y) => (y / dims.height) * H;

  const completedSet = new Set(completedIds);
  const busySet = new Set(busyIds);
  const routeSet = new Set(routeIds);

  const s1W = dims.sec1Width; // 10.4m (East Mirror #1)
  const s1D = dims.sec1Depth; // 17.2m (South Window Wall)
  const eastInX = Math.max(6.5, s1W - dims.eastStepIn); // 9.4m (East Mirror #2)
  const eastStepY = dims.eastStepY; // 8.4m
  const openY = dims.sec2OpenY; // 12.1m (Raw Concrete Core Wall of Middle Section)
  const coreEastX = Math.min(dims.width - 3, dims.coreEastX); // 19.4m (East face of Central Core)
  const westIn = 0.8 + dims.westStepIn; // 1.6m
  const eastWallX = dims.width - 0.8; // 27.2m

  // Continuous U-shaped verified floor polygon: Section 1 + Middle Section + Section 3
  const mappedPts = [
    [0.8, 0.8],
    [s1W, 0.8],
    [s1W, eastStepY],
    [eastInX, eastStepY],
    [eastInX, openY],
    [coreEastX, openY],
    [coreEastX, 0.8],
    [eastWallX, 0.8],
    [eastWallX, s1D],
    [westIn, s1D],
    [westIn, dims.westStepY],
    [0.8, dims.westStepY],
  ]
    .map(([x, y]) => `${sx(x).toFixed(1)},${sy(y).toFixed(1)}`)
    .join(' ');

  // Central Building Core (WCs, Locker Rooms, South Raw-Concrete Wall & East Ochre/Concrete Wall)
  const corePts = [
    [s1W, 0.8],
    [coreEastX, 0.8],
    [coreEastX, openY],
    [eastInX, openY],
    [eastInX, eastStepY],
    [s1W, eastStepY],
  ]
    .map(([x, y]) => `${sx(x).toFixed(1)},${sy(y).toFixed(1)}`)
    .join(' ');

  const archSvg = `
    <!-- Complete Verified U-Shaped Floor + Central Building Core -->
    <polygon points="${mappedPts}" class="fp-sec1-bg" />
    <polygon points="${corePts}" class="fp-mirror-wall" opacity="0.45" />

    <!-- Outer Perimeter Walls (West Wing + South Courtyard Wall + East Cardio Wall + Section 3 North Wall) -->
    <polyline points="${sx(s1W)},${sy(0.8)} ${sx(0.8)},${sy(0.8)} ${sx(0.8)},${sy(dims.westStepY)} ${sx(westIn)},${sy(dims.westStepY)} ${sx(westIn)},${sy(s1D)} ${sx(eastWallX)},${sy(s1D)} ${sx(eastWallX)},${sy(0.8)} ${sx(coreEastX)},${sy(0.8)}" class="fp-wall" />

    <!-- Central Core Inner Perimeter: East Mirror #1 -> 1.0m Inward Step -> Mirror #2 -> Raw Concrete Wall -> East Core Wall -->
    <polyline points="${sx(s1W)},${sy(0.8)} ${sx(s1W)},${sy(eastStepY)} ${sx(eastInX)},${sy(eastStepY)} ${sx(eastInX)},${sy(openY)} ${sx(coreEastX)},${sy(openY)} ${sx(coreEastX)},${sy(0.8)}" class="fp-wall" />
    <line x1="${sx(s1W - 0.18)}" y1="${sy(1.4)}" x2="${sx(s1W - 0.18)}" y2="${sy(eastStepY - 0.15)}" class="fp-mirror-glass" />
    <line x1="${sx(eastInX - 0.18)}" y1="${sy(eastStepY + 0.2)}" x2="${sx(eastInX - 0.18)}" y2="${sy(openY - 0.35)}" class="fp-mirror-glass" />
    <!-- Section 3 North Arched Mirror (between Vertical Hex DB Tree & Open Mat Bay) -->
    <line x1="${sx(23.95)}" y1="${sy(0.98)}" x2="${sx(24.6)}" y2="${sy(0.98)}" class="fp-mirror-glass" />

    <!-- Window Bays (West Wall + South Courtyard Wall + East Exterior Cardio Wall + Section 3 North Windows) -->
    <line x1="${sx(0.8)}" y1="${sy(1.3)}" x2="${sx(0.8)}" y2="${sy(2.95)}" class="fp-window" />
    <line x1="${sx(0.8)}" y1="${sy(3.7)}" x2="${sx(0.8)}" y2="${sy(6.15)}" class="fp-window" />
    <line x1="${sx(0.8)}" y1="${sy(6.95)}" x2="${sx(0.8)}" y2="${sy(dims.westStepY - 0.25)}" class="fp-window" />
    <line x1="${sx(westIn)}" y1="${sy(dims.westStepY + 0.35)}" x2="${sx(westIn)}" y2="${sy(13.2)}" class="fp-window" />
    <line x1="${sx(2.2)}" y1="${sy(s1D)}" x2="${sx(4.3)}" y2="${sy(s1D)}" class="fp-window" />
    <line x1="${sx(4.7)}" y1="${sy(s1D)}" x2="${sx(6.75)}" y2="${sy(s1D)}" class="fp-window" />
    <line x1="${sx(7.55)}" y1="${sy(s1D)}" x2="${sx(10.1)}" y2="${sy(s1D)}" class="fp-window" />
    <line x1="${sx(10.6)}" y1="${sy(s1D)}" x2="${sx(13.6)}" y2="${sy(s1D)}" class="fp-window" />
    <line x1="${sx(14.5)}" y1="${sy(s1D)}" x2="${sx(17.2)}" y2="${sy(s1D)}" class="fp-window" />
    <line x1="${sx(17.7)}" y1="${sy(s1D)}" x2="${sx(20.4)}" y2="${sy(s1D)}" class="fp-window" />
    <line x1="${sx(22.1)}" y1="${sy(s1D)}" x2="${sx(24.0)}" y2="${sy(s1D)}" class="fp-window" />
    <line x1="${sx(24.35)}" y1="${sy(s1D)}" x2="${sx(eastWallX - 0.5)}" y2="${sy(s1D)}" class="fp-window" />
    <!-- Section 3 East Exterior Window Bays -->
    <line x1="${sx(eastWallX)}" y1="${sy(0.95)}" x2="${sx(eastWallX)}" y2="${sy(2.35)}" class="fp-window" />
    <line x1="${sx(eastWallX)}" y1="${sy(4.05)}" x2="${sx(eastWallX)}" y2="${sy(7.5)}" class="fp-window" />
    <line x1="${sx(eastWallX)}" y1="${sy(8.1)}" x2="${sx(eastWallX)}" y2="${sy(9.75)}" class="fp-window" />
    <line x1="${sx(eastWallX)}" y1="${sy(10.35)}" x2="${sx(eastWallX)}" y2="${sy(14.8)}" class="fp-window" />
    <!-- Section 3 North Window Bays -->
    <line x1="${sx(19.8)}" y1="${sy(0.8)}" x2="${sx(20.75)}" y2="${sy(0.8)}" class="fp-window" />
    <line x1="${sx(22.15)}" y1="${sy(0.8)}" x2="${sx(23.15)}" y2="${sy(0.8)}" class="fp-window" />
    <line x1="${sx(24.75)}" y1="${sy(0.8)}" x2="${sx(eastWallX - 0.25)}" y2="${sy(0.8)}" class="fp-window" />

    <!-- Doors (NW Door, 2 WC Doors, SW Exit, SE Courtyard Glass Door, Section 3 North Glass Exit Door, & Core Service Door) -->
    <line x1="${sx(1.6)}" y1="${sy(0.8)}" x2="${sx(2.5)}" y2="${sy(0.8)}" class="fp-door" />
    <line x1="${sx(6.2)}" y1="${sy(0.8)}" x2="${sx(7.1)}" y2="${sy(0.8)}" class="fp-door" />
    <line x1="${sx(7.7)}" y1="${sy(0.8)}" x2="${sx(8.6)}" y2="${sy(0.8)}" class="fp-door" />
    <line x1="${sx(westIn)}" y1="${sy(14.9)}" x2="${sx(westIn)}" y2="${sy(16.9)}" class="fp-door" />
    <line x1="${sx(20.85)}" y1="${sy(s1D)}" x2="${sx(21.85)}" y2="${sy(s1D)}" class="fp-door" />
    <line x1="${sx(20.95)}" y1="${sy(0.8)}" x2="${sx(21.95)}" y2="${sy(0.8)}" class="fp-door" />
    <line x1="${sx(coreEastX)}" y1="${sy(2.55)}" x2="${sx(coreEastX)}" y2="${sy(3.45)}" class="fp-door" />

    <!-- Structural Columns -->
    ${FLOOR_PILLARS.map(
      (p) =>
        `<rect x="${sx(p.x).toFixed(1)}" y="${sy(p.y).toFixed(1)}" width="${sx(p.w).toFixed(1)}" height="${sy(p.h).toFixed(1)}" rx="1.5" class="fp-pillar" />`
    ).join('')}

    <!-- North–South Overhead Cable Crossover Bridge (4-Stack Tower -> South Crossover Column) -->
    <line x1="${sx(6.8)}" y1="${sy(10.45)}" x2="${sx(6.8)}" y2="${sy(13.4)}" stroke="var(--border-strong)" stroke-width="2.6" />

    ${
      !compact
        ? `
      <text x="${sx(7.4)}" y="${sy(1.48)}" text-anchor="middle" class="fp-arch-label">WC</text>
      <text x="${sx((s1W + coreEastX) / 2)}" y="${sy(6.6)}" text-anchor="middle" class="fp-arch-label">Building Core (Concrete Wall)</text>
      <text x="${sx((eastInX + coreEastX) / 2)}" y="${sy(14.65)}" text-anchor="middle" class="fp-arch-label">Middle Section · Matrix Ultra</text>
      <text x="${sx(23.9)}" y="${sy(14.65)}" text-anchor="middle" class="fp-arch-label">East Wing · Cardio</text>
    `
        : ''
    }
  `;

  const fixturesSvg = !compact
    ? FLOOR_FIXTURES.map((fx) => {
        const isVert = fx.h > fx.w * 1.45;
        const cx = sx(fx.x + fx.w / 2).toFixed(1);
        const cy = sy(fx.y + fx.h / 2).toFixed(1);
        return `
      <g class="fp-fixture">
        <rect x="${sx(fx.x).toFixed(1)}" y="${sy(fx.y).toFixed(1)}" width="${sx(fx.w).toFixed(1)}" height="${sy(fx.h).toFixed(1)}" rx="2.5" />
        ${
          fx.label
            ? `<text x="${cx}" y="${(Number(cy) + 2.4).toFixed(1)}" text-anchor="middle" ${
                isVert ? `transform="rotate(-90 ${cx} ${cy})"` : ''
              } class="fp-fixture-label">${fx.label}</text>`
            : ''
        }
      </g>`;
      }).join('')
    : '';

  const buildCorridorPts = (p1, p2) => buildCorridorWaypoints(p1, p2, dims);

  let pathSvg = '';
  if (prevId && activeId && prevId !== activeId) {
    const pM = getMachineById(prevId);
    const aM = getMachineById(activeId);
    if (pM && aM) {
      const p1 = getEffectivePos(pM, floorOverrides);
      const p2 = getEffectivePos(aM, floorOverrides);
      const segPts = buildCorridorPts(p1, p2)
        .map((pt) => `${sx(pt.x).toFixed(1)},${sy(pt.y).toFixed(1)}`)
        .join(' ');
      pathSvg += `<polyline points="${segPts}" fill="none" class="fp-walk-line" />`;
    }
  } else if (routeIds.length >= 2) {
    const rawNodes = routeIds
      .map((id) => getMachineById(id))
      .filter(Boolean)
      .map((m) => getEffectivePos(m, floorOverrides));
    const expanded = [];
    for (let i = 0; i < rawNodes.length; i += 1) {
      if (i === 0) expanded.push(rawNodes[0]);
      else {
        const seg = buildCorridorPts(rawNodes[i - 1], rawNodes[i]);
        expanded.push(...seg.slice(1));
      }
    }
    const pts = expanded.map((pt) => `${sx(pt.x).toFixed(1)},${sy(pt.y).toFixed(1)}`).join(' ');
    pathSvg += `<polyline points="${pts}" class="fp-route-line" />`;
  }

  if (activeId && partnerId && activeId !== partnerId) {
    const aM = getMachineById(activeId);
    const bM = getMachineById(partnerId);
    if (aM && bM) {
      const p1 = getEffectivePos(aM, floorOverrides);
      const p2 = getEffectivePos(bM, floorOverrides);
      pathSvg += `<line x1="${sx(p1.x).toFixed(1)}" y1="${sy(p1.y).toFixed(1)}" x2="${sx(p2.x).toFixed(1)}" y2="${sy(p2.y).toFixed(1)}" class="fp-partner-line" />`;
    }
  }

  const pinsSvg = GYM_MACHINES.map((baseM) => {
    const m = getEffectiveMachineSpec(baseM, floorOverrides);
    const p = getEffectivePos(baseM, floorOverrides);
    const cx = sx(p.x).toFixed(1);
    const cy = sy(p.y).toFixed(1);
    const isEditSel = interactive && m.id === selectedEditId;
    const isActive = m.id === activeId || isEditSel;
    const isPartner = m.id === partnerId;
    const isDone = completedSet.has(m.id);
    const isBusy = busySet.has(m.id);
    const inRoute = routeSet.has(m.id);

    if (compact && !isActive && !isPartner && !inRoute && m.id !== prevId) {
      return `<circle cx="${cx}" cy="${cy}" r="3.0" class="fp-pin-muted" />`;
    }

    let cls = 'fp-pin';
    if (isActive) cls += ' is-active';
    else if (isPartner) cls += ' is-partner';
    else if (isBusy) cls += ' is-busy';
    else if (isDone) cls += ' is-done';
    else if (inRoute) cls += ' is-route';

    const r = isActive || isPartner ? 9.0 : inRoute ? 6.2 : 4.8;
    const stepOrder = routeIds.indexOf(m.id);
    const badge = stepOrder >= 0 && !compact ? `${stepOrder + 1}` : '';
    const labelY =
      m.labelAnchor === 'above'
        ? (Number(cy) - r - 4.5).toFixed(1)
        : (Number(cy) + r + 10.5).toFixed(1);

    return `
      <g class="${cls}" ${interactive ? `data-fp-machine="${m.id}" style="cursor:grab;"` : ''}>
        ${isActive ? `<circle cx="${cx}" cy="${cy}" r="15" class="fp-pin-halo" />` : ''}
        <circle cx="${cx}" cy="${cy}" r="${r}" class="fp-pin-dot" />
        ${badge ? `<text x="${cx}" y="${(Number(cy) + 3.1).toFixed(1)}" text-anchor="middle" class="fp-pin-num">${badge}</text>` : ''}
        ${
          !compact || isActive || isPartner
            ? `<text x="${cx}" y="${labelY}" text-anchor="middle" class="fp-pin-label ${isActive ? 'is-active' : ''}">${m.shortName}</text>`
            : ''
        }
      </g>
    `;
  }).join('');

  return `
    <svg viewBox="0 0 ${W} ${H}" class="floor-svg ${compact ? 'is-compact' : ''}" role="img" aria-label="Manegg Motion architectural floor plan">
      ${archSvg}
      ${fixturesSvg}
      ${pathSvg}
      ${pinsSvg}
    </svg>
  `;
}
