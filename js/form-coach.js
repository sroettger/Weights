/**
 * Weights — Machine Form Guide & Biomechanical Troubleshooting Engine
 *
 * Provides:
 * 1) Pre-exercise Setup, Pivot Alignment & Execution Guide for all 19 Manegg Motion stations
 * 2) Schematic SVG posture / force-vector diagrams per movement pattern
 * 3) Interactive Form Diagnostic Engine (1-tap symptoms + natural-language difficulty analyzer)
 *    that explains WHY compensation happens and offers live session fixes (Pin Cue, Drop Load, Swap).
 */

export const MACHINE_GUIDES = {
  m_ab_crunch: {
    pivot: 'Align machine cam pivot with mid-ribcage (seat height)',
    steps: [
      'Seat height: red cam axis level with bottom of sternum',
      'Hands/elbows: rest open palms lightly — DO NOT grip or pull down',
      'Curl ribs toward pelvis while exhaling; stop before stack touches',
    ],
    feel: 'Upper & deep abs',
    avoid: 'Pulling with lats/arms or hinging from hip flexors',
    issues: [
      {
        id: 'lats_overtaking',
        chip: 'Feels heavy on lats / arms',
        keywords: ['lat', 'lats', 'arm', 'arms', 'back', 'pull', 'shoulder', 'shoulders'],
        cause: 'Pulling down on handles engages shoulder extension (lats) instead of spinal flexion.',
        fixes: [
          'Open your hands (hook fingertips or press wrists/elbows only)',
          'Raise seat 1 notch so pivot aligns with lower ribs, not shoulders',
          'Initiate by exhaling & curling sternum down before moving handles',
        ],
        pinCue: 'Open palms · Zero arm pull · Curl sternum to pelvis',
        suggestDropLoad: true,
        swapId: 'm_abs_mat',
      },
      {
        id: 'hip_flexors',
        chip: 'Hip flexors / thighs taking over',
        keywords: ['hip', 'hips', 'thigh', 'quads', 'groin', 'flexor'],
        cause: 'Folding with a flat spine hinges the hips (iliopsoas) instead of rounding the trunk.',
        fixes: [
          'Tuck pelvis slightly (posterior tilt) before starting rep 1',
          'Unhook feet from rollers if present — plant heels flat on floor',
          'Think "shorten rib-to-belt distance", not "bow forward"',
        ],
        pinCue: 'Heels flat · Posterior pelvic tuck · Round upper trunk',
        suggestDropLoad: true,
        swapId: 'm_abs_mat',
      },
      {
        id: 'low_back_pinch',
        chip: 'Lower back discomfort',
        keywords: ['lower back', 'lumbar', 'spine', 'pinch', 'arch'],
        cause: 'Over-extending at the top of the rep under stack tension.',
        fixes: [
          'Stop eccentric at neutral upright posture — do not arch backward',
          'Keep ribs stacked over pelvis throughout',
        ],
        pinCue: 'Stop at neutral top · Keep ribs down',
        suggestDropLoad: true,
        swapId: 'm_abs_mat',
      },
    ],
  },

  m_seated_leg_press: {
    pivot: 'Thumb-switch sled carriage so knees start at ~90° with heels flat on MATRIX footplate',
    steps: [
      'Sit tall with lower back & hips pressed into angled backrest; adjust 8-position sled',
      'Place feet hip-to-shoulder width in middle of textured MATRIX footplate',
      'Extend legs smoothly without snapping knees locked; control 2s return',
    ],
    feel: 'Quads & glutes',
    avoid: 'Hips curling off seat at bottom or locking knees hard at full extension',
    issues: [
      {
        id: 'knees_front',
        chip: 'Front of knees feel pressure',
        keywords: ['knee', 'knees', 'patella', 'front', 'joint'],
        cause: 'Feet placed too low on the footplate or sled adjusted one notch too close.',
        fixes: [
          'Move feet 4–5 cm higher on the MATRIX footplate',
          'Slide seat 1 notch back using the thumb switch so bottom knee angle stays ~90°',
        ],
        pinCue: 'Feet slightly higher · Start at ~90° knee bend',
        suggestDropLoad: false,
        swapId: 'm_leg_curl',
      },
      {
        id: 'low_back_round',
        chip: 'Tailbone / lower back rounds',
        keywords: ['back', 'lumbar', 'tailbone', 'butt', 'hip'],
        cause: 'Sled set too close, forcing lumbar flexion at the bottom.',
        fixes: [
          'Move sled carriage 1–2 notches further from footplate',
          'Pull lightly UP on side handles to anchor pelvis into seat pad',
        ],
        pinCue: 'Anchor hips with side handles · Sled 1 notch back',
        suggestDropLoad: false,
      },
    ],
  },

  m_shoulder_press: {
    pivot: 'Seat height so handles start right at ear / upper-collarbone height',
    steps: [
      'Pin shoulder blades & head back against the angled Matrix G7-S23 pad',
      'Use neutral (palms-in) grips for maximum shoulder joint comfort',
      'Press converging arms overhead without shrugging traps; stop 2 cm shy of full lockout',
    ],
    feel: 'Front & side deltoids + triceps',
    avoid: 'Arching lower back off pad or letting elbows flare behind torso at bottom',
    issues: [
      {
        id: 'shoulder_pinch',
        chip: 'Front shoulder pinch at bottom',
        keywords: ['pinch', 'shoulder', 'front', 'impinge', 'cuff', 'rotator'],
        cause: 'Wide pronated grip or seat set too high drops handles below shoulder joint capsule.',
        fixes: [
          'Switch to the inner NEUTRAL grips (palms facing each other — opens subacromial space)',
          'Lower seat 1 notch so bottom stop keeps hands at chin/ear level',
        ],
        pinCue: 'Inner neutral grips · Keep forearms vertical',
        suggestDropLoad: true,
        swapId: 'm_chest_press',
      },
      {
        id: 'back_arch',
        chip: 'Lower back arching hard',
        keywords: ['back', 'arch', 'lumbar', 'ribs'],
        cause: 'Turning overhead press into an incline press by flaring ribs.',
        fixes: [
          'Plant feet firmly forward and brace abs to keep lower ribs down',
          'Lower weight 1 notch for strict vertical shoulder drive',
        ],
        pinCue: 'Ribs down · Glutes & upper back glued to pad',
        suggestDropLoad: true,
      },
    ],
  },

  m_abs_mat: {
    pivot: 'Lumbar spine pressed flat into yoga mat (zero gap)',
    steps: [
      'Press lower back firmly into mat; lift shoulder blades 2 cm',
      'Extend legs/arms only as low as your lower back stays glued down',
      'Exhale slowly for 3s on the reach; return under control',
    ],
    feel: 'Deep anterior core (transversus & rectus)',
    avoid: 'Lower back arching off mat or neck jutting forward',
    issues: [
      {
        id: 'back_arching',
        chip: 'Lower back lifts off mat',
        keywords: ['back', 'arch', 'lumbar', 'hip'],
        cause: 'Leg lever is longer than current anti-extension strength.',
        fixes: [
          'Bend knees 45° or lower legs to a higher angle (45° instead of floor)',
          'Exhale fully to lock ribs down before extending leg',
        ],
        pinCue: 'Bend knees slightly · Keep lumbar glued to mat',
        suggestDropLoad: false,
      },
      {
        id: 'neck_strain',
        chip: 'Neck getting tired',
        keywords: ['neck', 'head', 'throat', 'chin'],
        cause: 'Jutting chin forward instead of curling upper thoracic spine.',
        fixes: [
          'Rest head on mat (dead bug style) OR lightly cradle skull with 2 fingers',
          'Tuck chin slightly (hold an imaginary apple under chin)',
        ],
        pinCue: 'Head down on mat · Pure dead-bug reach',
        suggestDropLoad: false,
      },
    ],
  },

  m_lat_pull: {
    pivot: 'Thighs locked snug under pad · Chest tall (15° lean max)',
    steps: [
      'Grip 1.3× shoulder width (going too wide cuts lat leverage)',
      'Start rep by pulling shoulder blades DOWN away from ears',
      'Drive elbows toward hip pockets until bar nears collarbone',
    ],
    feel: 'Outer lats & mid-back',
    avoid: 'Biceps/forearms burning out first or swinging torso back',
    issues: [
      {
        id: 'all_biceps_forearms',
        chip: 'All biceps / forearms, no lats',
        keywords: ['bicep', 'biceps', 'forearm', 'forearms', 'grip', 'arms', 'pump'],
        cause: 'Over-gripping the bar and flexing elbows before depressing scapulae.',
        fixes: [
          'Use a thumbless "hook" grip — treat hands as passive hooks',
          'Lead every rep with 2 cm of scapular depression (shoulders down)',
          'Pull elbows down & slightly forward, don’t curl bar behind neck',
        ],
        pinCue: 'Thumbless hook · Shoulders down first · Drive elbows',
        suggestDropLoad: true,
        swapId: 'm_low_row',
      },
      {
        id: 'shoulder_pinch',
        chip: 'Shoulder pinch at top/bottom',
        keywords: ['shoulder', 'pinch', 'cuff', 'neck', 'trap', 'traps'],
        cause: 'Grip too wide or internally rotating shoulders at bottom.',
        fixes: [
          'Narrow grip to just outside shoulder width (or neutral MAG handle)',
          'Keep sternum lifted 15° toward ceiling; stop bar at upper chest',
        ],
        pinCue: 'Medium grip · Sternum lifted · Stop at collarbone',
        suggestDropLoad: true,
        swapId: 'm_low_row',
      },
    ],
  },

  m_pullup: {
    pivot: 'East Latzug seat (not the standing Triceps side) · Thighs locked snug under pad',
    steps: [
      'Sit at the East Lat Pulldown seat and swap the wide bar for the chrome V-parallel handle on the floor',
      'Pin weight stack, lock thighs tightly under rollers, and grip neutral handles with palms facing each other',
      'Pull shoulder blades down first, lean back ~10–15°, and drive elbows tight past ribs to lower sternum',
    ],
    feel: 'Lower/mid lats, lock-off muscles & brachialis',
    avoid: 'Using the standing Triceps Pushdown side or rocking torso 45° backward',
    issues: [
      {
        id: 'elbow_golfer',
        chip: 'Inner elbow / forearm ache',
        keywords: ['elbow', 'forearm', 'tendon', 'golfer', 'finger', 'grip'],
        cause: 'Death-gripping the handle and flexing wrists under load overloads the medial epicondyle.',
        fixes: [
          'Hook fingers loosely with straight neutral wrists (no wrist curl)',
          'Stop 2 cm shy of yanking into a violent dead-hang bounce at the top',
        ],
        pinCue: 'Loose hook grip · Straight wrists · Smooth top stretch',
        suggestDropLoad: true,
        swapId: 'm_low_row',
      },
      {
        id: 'leaning_row_pull',
        chip: 'Swinging back / turning into a row',
        keywords: ['swing', 'lean', 'back', 'heavy', 'momentum'],
        cause: 'Using hip momentum when the pin is 1–2 steps above strict lock-off strength.',
        fixes: [
          'Keep thighs wedged firmly under pad and cap torso lean at ~15°',
          'Pause 0.5s with handle at lower chest — drop 1 pin if it won’t touch chest cleanly',
        ],
        pinCue: '15° max lean · Touch lower sternum cleanly',
        suggestDropLoad: true,
        swapId: 'm_lat_pull',
      },
    ],
  },

  m_low_row: {
    pivot: 'Feet braced on angled Matrix diamond footplate · Knees bent ~20° · Tall braced spine',
    steps: [
      'Sit on the long bench, plant heels/mid-foot on the angled black footplate, and push back until knees keep a soft bend',
      'Brace abs to lock your torso vertical (no chest pad on this station — your core is the stabilizer)',
      'Let shoulder blades glide forward cleanly, then retract blades & drive the row handle to lower ribs for a 1s squeeze',
    ],
    feel: 'Mid-back (rhomboids, mid-traps) & lats',
    avoid: 'Swinging torso backward >15° or shrugging shoulders toward ears',
    issues: [
      {
        id: 'upper_traps',
        chip: 'Neck / upper traps taking over',
        keywords: ['trap', 'traps', 'neck', 'shrug', 'shoulder'],
        cause: 'Pulling handles high toward chest with flared elbows instead of low toward navel/ribs.',
        fixes: [
          'Keep shoulders packed down away from ears; aim hands toward your belt/lower ribs',
          'Keep elbows tucked ~30° close to your sides',
        ],
        pinCue: 'Shoulders down · Pull low to belt/ribs',
        suggestDropLoad: true,
      },
      {
        id: 'biceps_row',
        chip: 'Mostly arms / forearms or lower back',
        keywords: ['arm', 'arms', 'bicep', 'forearm', 'grip', 'back', 'lumbar', 'swing'],
        cause: 'Curling wrists or rocking from the hips instead of scapular retraction.',
        fixes: [
          'Lock torso upright (0° hip swing) and keep wrists straight',
          'Initiate every rep by pinching shoulder blades together; drop 1 pin if you can’t hold 1s at ribs',
        ],
        pinCue: 'Zero hip swing · Straight wrists · 1s blade squeeze',
        suggestDropLoad: true,
      },
    ],
  },

  m_reverse_fly: {
    pivot: 'Pull both overhead yellow cam pins & lock arms into the rear REAR DELT holes · Sit facing pad',
    steps: [
      'Pull each overhead yellow cam pin and swing both arms all the way forward into the REAR DELT numbered holes',
      'Adjust seat height so the horizontal rear-delt grips sit at shoulder level when your chest rests against the pad',
      'Keep chest glued to the pad with a soft 15° elbow bend and sweep arms wide backward, pausing 1s between shoulder blades',
    ],
    feel: 'Rear delts, rhomboids & mid-traps',
    avoid: 'Shrugging upper traps toward ears or heaving torso backward off the chest pad',
    issues: [
      {
        id: 'revfly_cams',
        chip: 'Arms start wide / set for chest fly',
        keywords: ['cam', 'wide', 'chest', 'butterfly', 'pin', 'mode', 'setup', 'handle'],
        cause: 'Overhead cam arms are still pinned in the outer Chest Pec Fly holes instead of the front Rear Delt holes.',
        fixes: [
          'Pull the yellow spring pin on top of each overhead arm and swing both arms all the way together in front of the chest pad (REAR DELT numbers)',
          'Sit facing the chest pad and hold the horizontal grips (palms down) or vertical grips (thumbs up)',
        ],
        pinCue: 'Both overhead cams in REAR DELT holes · Sit facing pad',
        suggestDropLoad: false,
      },
      {
        id: 'revfly_traps',
        chip: 'Neck / upper traps tensing',
        keywords: ['neck', 'trap', 'traps', 'shrug', 'heavy'],
        cause: 'Seat is set too high (putting hands below mid-chest) or weight is slightly heavy, recruiting upper traps.',
        fixes: [
          'Lower the seat 1 click so the horizontal handles line up directly with the front of your shoulders',
          'Drop 1–2 top-dial clicks and lead outward with the back of your wrists rather than shrugging',
        ],
        pinCue: 'Handles at shoulder height · Shoulders down away from ears',
        suggestDropLoad: true,
      },
      {
        id: 'revfly_pinch',
        chip: 'Shoulder joint pinching',
        keywords: ['pinch', 'shoulder', 'pain', 'joint', 'impinge'],
        cause: 'Internal rotation on the horizontal grips or sweeping too far past torso plane.',
        fixes: [
          'Switch to the vertical neutral handles (thumbs pointing up) for extra subacromial space',
          'Stop the backward sweep in line with your torso rather than yanking past it',
        ],
        pinCue: 'Use vertical thumbs-up grips · Stop in line with torso',
        suggestDropLoad: true,
        swapId: 'm_low_row',
      },
    ],
  },

  m_leg_press: {
    pivot: 'Hips & tailbone stay glued into seat pad at bottom of rep',
    steps: [
      'Feet shoulder-width, mid-sled; toes turned out 10–15°',
      'Unrack safety handles; lower sled 2s until ~90° knee bend (before pelvis tucks)',
      'Drive through whole foot; stop just shy of hard knee lockout',
    ],
    feel: 'Quads & glutes',
    avoid: 'Butt lifting off pad (lumbar rounding) or heels coming up',
    issues: [
      {
        id: 'knee_ache_lp',
        chip: 'Front knee pressure',
        keywords: ['knee', 'knees', 'patella', 'joint'],
        cause: 'Feet placed too low on platform, pushing knees far past toes with heel lift.',
        fixes: [
          'Move feet 5–8 cm HIGHER on the footplate (shifts torque to hips/glutes)',
          'Keep entire heel planted; track knees over 2nd/3rd toe',
        ],
        pinCue: 'Higher foot placement · Full heel pressure',
        suggestDropLoad: true,
        swapId: 'm_hip_thrust',
      },
      {
        id: 'back_rounding_lp',
        chip: 'Lower back / tailbone tucking',
        keywords: ['back', 'tailbone', 'butt', 'lumbar', 'hip'],
        cause: 'Lowering sled past hip flexion mobility ("butt wink" under load).',
        fixes: [
          'Move seat back 1 notch OR stop 5 cm higher before tailbone lifts',
          'Pull yourself DOWN into the seat using the side handles!',
        ],
        pinCue: 'Pull into side handles · Stop before pelvis tucks',
        suggestDropLoad: false,
      },
      {
        id: 'no_glutes_lp',
        chip: 'All quads, want more glutes',
        keywords: ['glute', 'glutes', 'butt', 'quad'],
        cause: 'Low/narrow foot stance maximizes knee flexion over hip flexion.',
        fixes: [
          'Place feet high & slightly wider on the sled',
          'Drive strictly through heels',
        ],
        pinCue: 'High & wide stance · Heel drive',
        suggestDropLoad: false,
      },
    ],
  },

  m_leg_ext: {
    pivot: 'Align red machine cam pivot directly with knee joint center',
    steps: [
      'Adjust backrest so back of knee sits flush against seat edge + cam pivot',
      'Set shin pad just above shoelaces (not high on shin, not on toes)',
      'Pull down on side handles; extend fully and hold 1s at top',
    ],
    feel: 'All 4 quadriceps heads',
    avoid: 'Swinging momentum or seat too far back',
    issues: [
      {
        id: 'knee_cap_ext',
        chip: 'Kneecap discomfort',
        keywords: ['knee', 'kneecap', 'patella', 'pain', 'pressure'],
        cause: 'Knee joint is forward/behind the machine cam axis, creating shear.',
        fixes: [
          'Re-align backrest so knee joint matches the red pivot dot exactly',
          'Shorten bottom ROM by 1 pin if deep flexion pinches',
        ],
        pinCue: 'Exact knee-to-pivot alignment · Smooth tempo',
        suggestDropLoad: true,
        swapId: 'm_leg_press',
      },
    ],
  },

  m_leg_curl: {
    pivot: 'Align machine pivot with knee joint · Lap pad locked tight',
    steps: [
      'Set backrest so knees clear edge by 2 cm & match cam pivot',
      'Place ankle pad just above heels (Achilles); lock thigh pad SNUG',
      'Flex ankles (toes up) and drive heels all the way under seat',
    ],
    feel: 'Hamstrings (deep back-of-thigh contraction)',
    avoid: 'Calves cramping or hips lifting',
    issues: [
      {
        id: 'calf_cramp_curl',
        chip: 'Calves cramping / taking over',
        keywords: ['calf', 'calves', 'cramp', 'ankle', 'foot'],
        cause: 'Gastrocnemius crosses the knee; pointing toes over-shortens calves.',
        fixes: [
          'Relax ankles (point toes slightly down/neutral) after initiating the curl',
          'Move ankle roller 1 notch closer to heel',
        ],
        pinCue: 'Relax toes/ankles mid-rep to silence calves',
        suggestDropLoad: true,
      },
      {
        id: 'low_back_curl',
        chip: 'Lower back arching',
        keywords: ['back', 'arch', 'hip', 'seat'],
        cause: 'Thigh pad is too loose, letting pelvis tilt forward.',
        fixes: [
          'Click thigh pad 1 notch tighter across quads',
          'Lean torso slightly forward (brace abs) rather than arching into pad',
        ],
        pinCue: 'Tight thigh pad · Slight forward torso brace',
        suggestDropLoad: false,
      },
    ],
  },

  m_calf: {
    pivot: 'Balls of feet on bottom edge of MATRIX sled (heels hanging free) · Knees soft-locked (~5° bend)',
    steps: [
      'Sit in the Matrix G7-S70 Seated Leg Press and thumb-switch the sled forward (pos 6–8) so legs are nearly straight',
      'Press the sled out with full feet first, then slide only the balls of your feet onto the bottom rubber lip so heels hang freely',
      'Keep knees soft-locked (~5° bend), pause 2s in a deep heel stretch off the bottom edge, then press high onto big toes for 1s',
    ],
    feel: 'Calves (gastrocnemius & soleus — deep ankle stretch & slab toe power)',
    avoid: 'Letting arches slip off the bottom lip or bending knees into a mini leg press',
    issues: [
      {
        id: 'achilles_bounce',
        chip: 'Achilles tightness / no calf burn',
        keywords: ['achilles', 'tendon', 'ankle', 'bounce', 'burn'],
        cause: 'Fast elastic rebound at the bottom stores energy in the Achilles tendon instead of loading the calves.',
        fixes: [
          'Hold a dead 2-second pause in the deep heel stretch on every rep',
          'Drive deliberately over the big-toe joint at the top for 1s',
        ],
        pinCue: '2s dead pause at bottom · 1s big-toe squeeze',
        suggestDropLoad: true,
      },
      {
        id: 'calf_foot_slip',
        chip: 'Shoes feeling slippery on bottom edge',
        keywords: ['slip', 'slippery', 'edge', 'foot', 'feet', 'shoe', 'toes'],
        cause: 'Placing only the tips of the toes on the rim instead of the full ball of the foot.',
        fixes: [
          'Keep the entire ball of each foot (4–5 cm behind toes) planted firmly on the textured bottom rubber strip',
          'Step full feet back up onto the middle of the MATRIX plate before letting the sled return to rest',
        ],
        pinCue: 'Full ball of foot on bottom strip · Full feet to rack',
        suggestDropLoad: false,
      },
      {
        id: 'calf_knee_lock',
        chip: 'Back of knee tension',
        keywords: ['knee', 'knees', 'hyperextend', 'lock', 'joint'],
        cause: 'Snapping knees into full hyperextension under stack load.',
        fixes: [
          'Keep a tiny ~5° soft micro-bend in your knees throughout the entire set',
          'Move sled 1 click closer if legs feel overstretched at full toe extension',
        ],
        pinCue: 'Keep 5° soft knee bend — never snap knees locked',
        suggestDropLoad: true,
      },
    ],
  },

  m_hip_thrust: {
    pivot: 'Shoulder blades on contoured pad · 12-pos floating hip pad across hip crease · Shins vertical at top',
    steps: [
      'Pin the weight stack (+ optional 2.3/4.5/6.8 kg top dial), rest shoulder blades on the back pad, and swing the floating hip pad snugly across your hips',
      'Plant feet hip-width on the oversized angled platform so knees hit ~90° at full bridge lockout',
      'Keep chin tucked & ribs down; drive through heels until hips lock horizontally and squeeze glutes 1s',
    ],
    feel: 'Glutes (& hamstrings)',
    avoid: 'Feeling it in quads, hamstrings only, or lower back',
    issues: [
      {
        id: 'quads_or_hams_ht',
        chip: 'Feeling quads or hamstrings instead',
        keywords: ['quad', 'quads', 'thigh', 'hamstring', 'hamstrings'],
        cause: 'Foot placement on the angled platform shifts leverage: too low/close = quads; too high/far = hamstrings.',
        fixes: [
          'If quads burn: move feet 5 cm HIGHER / further forward on the angled footplate',
          'If hamstrings cramp: move feet 5 cm LOWER / closer to hips on the footplate',
        ],
        pinCue: 'Adjust foot height on plate until shins are vertical at top',
        suggestDropLoad: false,
      },
      {
        id: 'back_arch_ht',
        chip: 'Lower back taking over',
        keywords: ['back', 'lumbar', 'spine', 'arch'],
        cause: 'Hyperextending lumbar spine at top instead of posterior pelvic tilt.',
        fixes: [
          'Keep chin tucked & eyes forward down the aisle (not up at the ceiling!)',
          'Squeeze glutes to tilt pelvis slightly upward into the hip pad at top',
        ],
        pinCue: 'Eyes forward · Chin tucked · Ribs down at lockout',
        suggestDropLoad: true,
      },
    ],
  },

  m_lower_back: {
    pivot: 'Align machine pivot with hip bone / pelvis · Lock thigh/foot restraint',
    steps: [
      'Upper roller rests across shoulder blades (below neck)',
      'Brace core 360°; hinge forward with a flat back',
      'Extend smoothly back to straight neutral posture — do not slam past vertical',
    ],
    feel: 'Spinal erectors & glutes',
    avoid: 'Snapping into lumbar hyperextension',
    issues: [
      {
        id: 'sharp_lumbar',
        chip: 'Pinching / too intense on spine',
        keywords: ['pinch', 'sharp', 'pain', 'cramp', 'too much'],
        cause: 'Extending too far backward or pivot aligned with lumbar instead of hips.',
        fixes: [
          'Stop 5° shy of leaning backward; keep abs braced',
          'Move seat so hip crease aligns with pivot',
        ],
        pinCue: 'Stop at neutral upright · Braced abs',
        suggestDropLoad: true,
        swapId: 'm_hip_thrust',
      },
    ],
  },

  m_smith_incline: {
    pivot: 'Bench at 30° · Bar path touches upper chest / collarbone line',
    steps: [
      'Slide bench forward/back so angled bar lowers to upper chest (not throat)',
      'Set safety catches 2 cm below chest touch point',
      'Tuck elbows ~45° from torso; wrists stacked straight over elbows',
    ],
    feel: 'Upper chest & front delts',
    avoid: 'Flared 90° elbows pinching front shoulder',
    issues: [
      {
        id: 'shoulder_smith',
        chip: 'Front shoulder pinching',
        keywords: ['shoulder', 'shoulders', 'pinch', 'collarbone', 'rotator', 'awkward'],
        cause: 'Fixed Smith rail forces internal rotation if bench is too far back or incline >45°.',
        fixes: [
          'Lower bench to 30° (1–2 clicks above flat) and slide bench 3 cm toward feet',
          'Tuck elbows to 45° and retract shoulder blades into bench',
        ],
        pinCue: '30° bench · Slide bench so bar hits below clavicle · 45° elbows',
        suggestDropLoad: true,
        swapId: 'm_chest_press',
      },
      {
        id: 'all_triceps_smith',
        chip: 'All triceps, no chest',
        keywords: ['tricep', 'triceps', 'arm', 'arms', 'wrist'],
        cause: 'Grip is too narrow, turning press into close-grip triceps extension.',
        fixes: [
          'Widen grip so forearms are vertical at the bottom of the rep',
          'Think "push biceps toward each other" as you press',
        ],
        pinCue: 'Forearms vertical at bottom · Drive chest up',
        suggestDropLoad: false,
      },
    ],
  },

  m_chest_press: {
    pivot: 'Seat height sets handles at mid-to-lower chest (nipple line)',
    steps: [
      'Pin shoulder blades together & down against back pad',
      'Use neutral (vertical) handles if shoulders feel tight',
      'Press smoothly without letting shoulders roll forward at lockout',
    ],
    feel: 'Mid chest & triceps',
    avoid: 'Handles at shoulder height (seat too low)',
    issues: [
      {
        id: 'shoulder_cp',
        chip: 'Shoulders rolling / aching',
        keywords: ['shoulder', 'neck', 'front delt', 'pinch'],
        cause: 'Seat is too low or protracting shoulders off pad at lockout.',
        fixes: [
          'Raise seat 1–2 notches so handles align with lower sternum',
          'Switch to vertical neutral handles',
        ],
        pinCue: 'Seat higher · Neutral handles · Blades pinned',
        suggestDropLoad: true,
      },
    ],
  },

  m_butterfly: {
    pivot: 'Seat height places handles just below shoulder level',
    steps: [
      'Set rear range-of-motion pin 1 notch IN so arms don’t yank behind torso',
      'Keep a soft 15° bend in elbows; chest proud against pad',
      'Sweep elbows/biceps together in a wide hug; pause 1s',
    ],
    feel: 'Chest fibers across full sweep',
    avoid: 'Over-stretching front shoulder capsule at back',
    issues: [
      {
        id: 'shoulder_fly',
        chip: 'Front shoulder / biceps tendon pull',
        keywords: ['shoulder', 'bicep', 'tendon', 'stretch', 'front'],
        cause: 'Arms traveling behind coronal plane of torso.',
        fixes: [
          'Move arm-cam adjustment 1 hole forward to limit back stretch',
          'Raise seat 1 click so hands are slightly below shoulders',
        ],
        pinCue: 'Cam 1 notch forward · Hands below shoulders',
        suggestDropLoad: true,
        swapId: 'm_chest_press',
      },
    ],
  },

  c_treadmill: {
    pivot: '2% incline mimics outdoor ground · Land under center of mass',
    steps: [
      'Set 1.5–2.0% incline to reduce braking impact on knees/shins',
      'Quick light steps (~165–175 spm) rather than long over-strides',
      'Swing arms relaxed at 90°, hands loose',
    ],
    feel: 'Steady rhythmic breathing',
    avoid: 'Holding front console or over-striding',
    issues: [
      {
        id: 'shin_knee_run',
        chip: 'Shins or knees pounding',
        keywords: ['shin', 'knee', 'impact', 'calf', 'joint'],
        cause: 'Heel-striking ahead of hips at 0% incline.',
        fixes: [
          'Switch to brisk uphill walk (8–10% incline @ 5.0 km/h) for same HR with zero impact',
          'Or swap to ClimbMill / Bike',
        ],
        pinCue: 'Incline walk (8% @ 5 km/h) · Zero impact',
        suggestDropLoad: false,
        swapId: 'c_climbmill',
      },
    ],
  },

  c_climbmill: {
    pivot: 'Tall torso · Fingertips for balance only (never lean weight on rails)',
    steps: [
      'Step entire foot onto each stair (don’t tiptoe on edges)',
      'Slight hip hinge (5–10°), drive through heel & glute',
      'Pick a level where hands stay completely light',
    ],
    feel: 'Cardio + glutes/legs',
    avoid: 'Draping forearms over console (cuts calorie/VO2 demand by ~30%)',
    issues: [
      {
        id: 'calves_stairs',
        chip: 'Calves burning out early',
        keywords: ['calf', 'calves', 'toe', 'achilles', 'foot'],
        cause: 'Stepping on forefoot/toes instead of planting whole heel.',
        fixes: [
          'Drop speed 1 level and plant your full heel on each step',
          'Push from hips/glutes',
        ],
        pinCue: 'Full heel on step · Tall posture',
        suggestDropLoad: false,
      },
    ],
  },

  c_rower: {
    pivot: 'Damper 4–5 (drag ~120) · Sequence: Legs → Hips → Arms',
    steps: [
      'Set side damper to 4–5 (10 is like rowing a heavy barge — taxes lower back)',
      'Catch: shins vertical, arms straight, torso tilted slightly forward (1 o’clock)',
      'Drive legs first, swing hips to 11 o’clock, finish handle to lower ribs; reverse on return',
    ],
    feel: '60% legs, 20% core/hips, 20% pull',
    avoid: 'Damper at 10, gripping handle tight, or bending elbows early',
    issues: [
      {
        id: 'rower_forearms_back',
        chip: 'Forearms / lower back tiring',
        keywords: ['forearm', 'grip', 'finger', 'back', 'lumbar', 'arms'],
        cause: 'Damper set too high or pulling with arms before legs finish.',
        fixes: [
          'Lower side damper to 3–4',
          'Hang loosely from fingertips; keep arms straight until knees are nearly flat',
        ],
        pinCue: 'Damper 4 · Loose fingertips · Legs drive first',
        suggestDropLoad: false,
        swapId: 'c_bike',
      },
    ],
  },

  c_bike: {
    pivot: 'Saddle height: slight 25° knee bend at bottom of pedal stroke',
    steps: [
      'Adjust seat so hips don’t rock side-to-side at bottom of stroke',
      'Keep cadence lively (80–90 rpm) rather than grinding slow heavy gears',
      'Relax shoulders and hands on handlebars',
    ],
    feel: 'Smooth aerobic leg spin',
    avoid: 'Seat too low (front knee strain)',
    issues: [
      {
        id: 'bike_knee',
        chip: 'Front of knee tight',
        keywords: ['knee', 'seat', 'quad'],
        cause: 'Saddle is too low.',
        fixes: ['Raise saddle 1–2 holes so leg nearly extends at 6 o’clock'],
        pinCue: 'Raise saddle +1 · 85 rpm spin',
        suggestDropLoad: false,
      },
    ],
  },
};

export function getMachineGuide(machineId) {
  return (
    MACHINE_GUIDES[machineId] || {
      pivot: 'Align seat & pad with primary joint axis',
      steps: [
        'Adjust seat so joint aligns with machine pivot',
        'Control 2s eccentric; smooth concentric without momentum',
        'Breathe out on effort',
      ],
      feel: 'Target muscle belly',
      avoid: 'Joint pinching or body English',
      issues: [],
    }
  );
}

/**
 * Diagnose any free-text difficulty or symptom chip on a given machine.
 * Returns { title, cause, fixes[], pinCue, suggestDropLoad, swapId }.
 */
export function diagnoseMachineIssue(machine, input) {
  const guide = getMachineGuide(machine.id);
  const raw = String(input || '').trim();
  const q = raw.toLowerCase();

  // 1. Direct match by issue ID
  const exact = guide.issues.find((iss) => iss.id === raw);
  if (exact) return exact;

  // 2. Keyword match against station's curated biomechanical knowledge base
  let bestIssue = null;
  let bestHits = 0;
  for (const iss of guide.issues) {
    let hits = 0;
    for (const kw of iss.keywords) {
      if (q.includes(kw)) hits += kw.includes(' ') ? 3 : 2;
    }
    if (hits > bestHits) {
      bestHits = hits;
      bestIssue = iss;
    }
  }
  if (bestIssue && bestHits > 0) return bestIssue;

  // 3. General cross-machine biomechanical analyzer for arbitrary natural-language descriptions
  if (q.includes('lat') || (q.includes('arm') && machine.movement === 'core')) {
    return {
      id: 'gen_lats',
      chip: 'Lats / arms taking over',
      cause: 'Pulling down through shoulder extension recruits your back/lats instead of isolating the target trunk or prime mover.',
      fixes: [
        'Ungrip your hands (open palms / wrists only) so arms cannot pull',
        'Adjust seat 1 notch so machine pivot matches your joint center',
        'Drop load 1 step and initiate strictly from the target muscle',
      ],
      pinCue: 'Open hands · Zero arm pull · Align pivot',
      suggestDropLoad: true,
      swapId: machine.movement === 'core' ? 'm_abs_mat' : null,
    };
  }

  if (q.includes('forearm') || q.includes('grip') || q.includes('finger')) {
    return {
      id: 'gen_grip',
      chip: 'Grip / forearms limiting set',
      cause: 'Squeezing handles tightly fatigues forearm flexors before larger prime movers.',
      fixes: [
        'Use a relaxed thumbless hook on pulling handles (or open palm on presses)',
        'Keep wrists neutral, not curled inward',
      ],
      pinCue: 'Relaxed hook grip · Neutral wrists',
      suggestDropLoad: false,
      swapId: null,
    };
  }

  if (q.includes('neck') || q.includes('trap')) {
    return {
      id: 'gen_neck_traps',
      chip: 'Neck / upper traps tensing',
      cause: 'Shrugging shoulders toward ears or craning head forward under load.',
      fixes: [
        'Raise seat 1 notch to lower the line of pull/push',
        'Pack shoulder blades down ("put shoulders in back pockets") & tuck chin',
      ],
      pinCue: 'Shoulders down · Chin tucked · Seat +1',
      suggestDropLoad: true,
      swapId: null,
    };
  }

  if (q.includes('back') || q.includes('lumbar') || q.includes('arch')) {
    return {
      id: 'gen_lumbar',
      chip: 'Lower back compensation',
      cause: 'Pelvis tilting / spine extending when load exceeds local stabilization.',
      fixes: [
        'Exhale to lock ribcage down over pelvis before rep 1',
        'Pull hips/chest firmly into machine pad using side handles',
      ],
      pinCue: 'Ribs down · Brace into pad',
      suggestDropLoad: true,
      swapId: null,
    };
  }

  if (q.includes('tall') || q.includes('short') || q.includes('seat') || q.includes('fit') || q.includes('lever')) {
    return {
      id: 'gen_fit',
      chip: 'Machine fit / leverage feels off',
      cause: 'Joint center is misaligned with the machine’s red cam axis.',
      fixes: [
        `Check pivot rule: ${guide.pivot}`,
        'Adjust roller/pad so force presses near wrist or ankle, not across a joint',
      ],
      pinCue: guide.pivot,
      suggestDropLoad: false,
      swapId: null,
    };
  }

  // Fallback smart response tailored to the machine
  return {
    id: 'gen_custom',
    chip: 'Form adjustment',
    cause: `Compensation usually means load or seat alignment is shifting torque away from ${guide.feel.toLowerCase()}.`,
    fixes: [
      guide.steps[0],
      `Focus on feeling ${guide.feel.toLowerCase()} with a 1s pause at peak contraction`,
      'Drop 1 plate/pin for 1 clean set to lock in the groove',
    ],
    pinCue: `${guide.steps[2] || 'Slow tempo · 1s peak pause'}`,
    suggestDropLoad: true,
    swapId: null,
  };
}

/**
 * Distinct schematic machine + posture + motion-arrow SVG for every station,
 * designed to make each physical machine immediately recognizable on the gym floor.
 */
export function renderFormDiagramSvg(machine) {
  const id = machine?.id || '';
  let art = '';

  switch (id) {
    case 'm_leg_press':
      art = `
        <path d="M24 84 L62 90 M62 90 L46 52" stroke="var(--border-strong)" stroke-width="5" stroke-linecap="round"/>
        <line x1="126" y1="26" x2="148" y2="76" stroke="var(--text-muted)" stroke-width="6" stroke-linecap="round"/>
        <line x1="138" y1="52" x2="168" y2="40" stroke="var(--border-strong)" stroke-width="4"/>
        <path d="M54 58 L64 84 L96 58 L134 54" fill="none" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="49" cy="44" r="7.5" fill="var(--text)"/>
        <circle cx="96" cy="58" r="5" fill="var(--accent)"/>
        <path d="M104 38 L128 28 M122 25 L129 28 L125 35" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_leg_ext':
      art = `
        <path d="M52 28 L52 68 L96 68 L96 94 M62 68 L62 94" fill="none" stroke="var(--border-strong)" stroke-width="4.5" stroke-linecap="round"/>
        <path d="M62 34 L62 64 L100 64 L138 46" fill="none" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="62" cy="21" r="7.5" fill="var(--text)"/>
        <circle cx="100" cy="64" r="5" fill="var(--accent)"/>
        <circle cx="136" cy="43" r="4.5" fill="var(--warning)"/>
        <path d="M126 74 Q144 62 144 42 M139 46 L144 40 L149 46" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_leg_curl':
      art = `
        <path d="M52 28 L52 66 L96 66 L96 94 M62 66 L62 94" fill="none" stroke="var(--border-strong)" stroke-width="4.5" stroke-linecap="round"/>
        <line x1="78" y1="56" x2="98" y2="56" stroke="var(--warning)" stroke-width="5" stroke-linecap="round"/>
        <path d="M62 34 L62 63 L102 63 L92 92" fill="none" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="62" cy="21" r="7.5" fill="var(--text)"/>
        <circle cx="102" cy="63" r="5" fill="var(--accent)"/>
        <circle cx="96" cy="89" r="4.5" fill="var(--warning)"/>
        <path d="M128 68 Q122 88 102 92 M107 87 L100 92 L107 96" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_hip_thrust':
      art = `
        <rect x="24" y="56" width="28" height="32" rx="5" fill="none" stroke="var(--border-strong)" stroke-width="4"/>
        <rect x="142" y="22" width="14" height="66" rx="3" fill="none" stroke="var(--border-strong)" stroke-width="3.5"/>
        <line x1="18" y1="88" x2="160" y2="88" stroke="var(--border-strong)" stroke-width="3"/>
        <line x1="118" y1="88" x2="136" y2="68" stroke="var(--warning)" stroke-width="4.5" stroke-linecap="round"/>
        <path d="M44 56 L90 56 L120 56 L126 78" fill="none" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="35" cy="48" r="7.5" fill="var(--text)"/>
        <circle cx="88" cy="48" r="6" fill="var(--accent)"/>
        <line x1="88" y1="54" x2="96" y2="86" stroke="var(--text-muted)" stroke-width="2.6"/>
        <path d="M88 38 L88 20 M82 26 L88 19 L94 26" fill="none" stroke="var(--success)" stroke-width="2.8" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_calf':
      art = `
        <rect x="22" y="22" width="18" height="66" rx="3" fill="none" stroke="var(--border-strong)" stroke-width="3.5"/>
        <line x1="56" y1="36" x2="56" y2="74" stroke="var(--warning)" stroke-width="6" stroke-linecap="round"/>
        <path d="M138 38 L122 76 L100 76" fill="none" stroke="var(--border-strong)" stroke-width="4.5" stroke-linecap="round" stroke-linejoin="round"/>
        <path d="M128 46 L114 72 L84 71 L58 72 L68 82" fill="none" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="131" cy="33" r="7.5" fill="var(--text)"/>
        <circle cx="58" cy="72" r="4.5" fill="var(--accent)"/>
        <path d="M52 56 L36 56 M41 51 L35 56 L41 61" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_lat_pull':
      art = `
        <path d="M88 8 L88 26 M58 26 L118 26" fill="none" stroke="var(--text-muted)" stroke-width="4" stroke-linecap="round"/>
        <line x1="72" y1="68" x2="104" y2="68" stroke="var(--warning)" stroke-width="4.5" stroke-linecap="round"/>
        <path d="M64 26 L76 48 L88 86 M112 26 L100 48 L88 86" fill="none" stroke="var(--text)" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="88" cy="40" r="7.5" fill="var(--text)"/>
        <circle cx="76" cy="48" r="4.5" fill="var(--accent)"/>
        <circle cx="100" cy="48" r="4.5" fill="var(--accent)"/>
        <path d="M134 30 L134 58 M129 52 L134 59 L139 52" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_pullup':
      art = `
        <rect x="28" y="18" width="16" height="72" rx="3" fill="none" stroke="var(--border-strong)" stroke-width="3.5"/>
        <path d="M36 18 L84 12 L84 30" fill="none" stroke="var(--text-muted)" stroke-width="2.5" stroke-dasharray="4 3"/>
        <path d="M78 28 L84 34 L90 28" fill="none" stroke="var(--warning)" stroke-width="4" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="80" cy="64" r="5" fill="var(--warning)"/>
        <path d="M72 72 L104 72 L104 92" fill="none" stroke="var(--border-strong)" stroke-width="4.5" stroke-linecap="round"/>
        <path d="M84 34 L94 48 L96 70 L72 70 L68 90" fill="none" stroke="var(--text)" stroke-width="5.2" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="102" cy="36" r="7.5" fill="var(--text)"/>
        <circle cx="94" cy="48" r="4.5" fill="var(--accent)"/>
        <path d="M132 28 L132 58 M127 52 L132 59 L137 52" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_low_row':
      art = `
        <rect x="24" y="20" width="16" height="70" rx="3" fill="none" stroke="var(--border-strong)" stroke-width="3.5"/>
        <line x1="50" y1="64" x2="60" y2="86" stroke="var(--warning)" stroke-width="5" stroke-linecap="round"/>
        <path d="M40 86 L136 86 M92 78 L134 78 L134 92 M100 78 L100 92" fill="none" stroke="var(--border-strong)" stroke-width="4" stroke-linecap="round"/>
        <line x1="40" y1="64" x2="108" y2="56" stroke="var(--text-muted)" stroke-width="2.5" stroke-dasharray="4 3"/>
        <path d="M108 34 L108 74 L82 68 L58 76 M108 46 L120 56" fill="none" stroke="var(--text)" stroke-width="5.2" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="108" cy="21" r="7.5" fill="var(--text)"/>
        <circle cx="118" cy="56" r="4.5" fill="var(--accent)"/>
        <path d="M124 40 L146 40 M140 35 L147 40 L140 45" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_reverse_fly':
      art = `
        <line x1="88" y1="14" x2="88" y2="30" stroke="var(--border-strong)" stroke-width="4" stroke-linecap="round"/>
        <circle cx="80" cy="18" r="3.2" fill="var(--warning)"/>
        <circle cx="96" cy="18" r="3.2" fill="var(--warning)"/>
        <rect x="78" y="34" width="20" height="28" rx="4" fill="none" stroke="var(--border-strong)" stroke-width="3.5"/>
        <circle cx="88" cy="30" r="7.2" fill="var(--text)"/>
        <line x1="88" y1="40" x2="88" y2="84" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round"/>
        <path d="M88 46 Q64 38 40 48 M88 46 Q112 38 136 48" fill="none" stroke="var(--text)" stroke-width="5" stroke-linecap="round"/>
        <circle cx="72" cy="44" r="4.8" fill="var(--accent)"/>
        <circle cx="104" cy="44" r="4.8" fill="var(--accent)"/>
        <path d="M68 68 Q52 68 38 56 M45 55 L37 55 L40 62" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
        <path d="M108 68 Q124 68 138 56 M131 55 L139 55 L136 62" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_smith_incline':
      art = `
        <line x1="92" y1="12" x2="108" y2="92" stroke="var(--border-strong)" stroke-width="4" stroke-dasharray="5 3"/>
        <line x1="52" y1="84" x2="104" y2="50" stroke="var(--border-strong)" stroke-width="5" stroke-linecap="round"/>
        <path d="M64 76 L96 54 L126 78 M92 56 L98 32" fill="none" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="104" cy="42" r="7.5" fill="var(--text)"/>
        <circle cx="98" cy="30" r="5" fill="var(--accent)"/>
        <path d="M114 40 L126 18 M120 21 L126 17 L129 24" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_chest_press':
      art = `
        <path d="M52 24 L52 70 L88 70 L88 92" fill="none" stroke="var(--border-strong)" stroke-width="4.5" stroke-linecap="round"/>
        <path d="M64 34 L64 66 L96 66 L108 90 M64 44 L108 44" fill="none" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="64" cy="21" r="7.5" fill="var(--text)"/>
        <circle cx="64" cy="44" r="4.5" fill="var(--accent)"/>
        <path d="M114 44 L142 44 M136 39 L143 44 L136 49" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_seated_leg_press':
      art = `
        <line x1="128" y1="30" x2="128" y2="86" stroke="var(--border-strong)" stroke-width="5" stroke-linecap="round"/>
        <path d="M44 34 L56 72 L90 72" fill="none" stroke="var(--border-strong)" stroke-width="4.5" stroke-linecap="round"/>
        <path d="M56 38 L66 68 L98 54 L124 62" fill="none" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="54" cy="24" r="7.5" fill="var(--text)"/>
        <circle cx="98" cy="54" r="5" fill="var(--accent)"/>
        <path d="M96 36 L120 36 M114 31 L121 36 L114 41" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_shoulder_press':
      art = `
        <path d="M56 32 L64 74 L98 74 L98 92" fill="none" stroke="var(--border-strong)" stroke-width="4.5" stroke-linecap="round"/>
        <path d="M68 42 L74 70 L106 70 L114 90 M70 46 L94 42 L92 18" fill="none" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="68" cy="28" r="7.5" fill="var(--text)"/>
        <circle cx="70" cy="46" r="4.5" fill="var(--accent)"/>
        <path d="M114 48 L114 18 M109 24 L114 17 L119 24" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_butterfly':
      art = `
        <circle cx="88" cy="26" r="7.5" fill="var(--text)"/>
        <line x1="88" y1="36" x2="88" y2="82" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round"/>
        <path d="M44 46 Q56 62 88 50 Q120 62 132 46" fill="none" stroke="var(--text)" stroke-width="5" stroke-linecap="round"/>
        <circle cx="68" cy="48" r="4.5" fill="var(--accent)"/>
        <circle cx="108" cy="48" r="4.5" fill="var(--accent)"/>
        <path d="M46 70 Q66 78 80 72 M75 68 L81 72 L76 77" fill="none" stroke="var(--success)" stroke-width="2.5" stroke-linecap="round"/>
        <path d="M130 70 Q110 78 96 72 M101 68 L95 72 L100 77" fill="none" stroke="var(--success)" stroke-width="2.5" stroke-linecap="round"/>
      `;
      break;

    case 'm_ab_crunch':
      art = `
        <path d="M56 30 L56 70 L94 70 L94 92" fill="none" stroke="var(--border-strong)" stroke-width="4.5" stroke-linecap="round"/>
        <path d="M68 68 Q68 42 88 34 M68 68 L100 68 L108 90" fill="none" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="94" cy="24" r="7.5" fill="var(--text)"/>
        <circle cx="72" cy="52" r="5" fill="var(--accent)"/>
        <path d="M114 32 Q126 48 112 62 M112 55 L111 63 L119 61" fill="none" stroke="var(--success)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_abs_mat':
      art = `
        <line x1="20" y1="86" x2="156" y2="86" stroke="var(--border-strong)" stroke-width="4" stroke-linecap="round"/>
        <path d="M46 78 L94 80 L138 48" fill="none" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="34" cy="72" r="7.5" fill="var(--text)"/>
        <circle cx="88" cy="80" r="5" fill="var(--accent)"/>
        <path d="M136 38 Q148 54 146 72 M141 67 L146 73 L151 67" fill="none" stroke="var(--success)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'm_lower_back':
      art = `
        <path d="M58 68 L98 68 L98 92 M122 86 L142 86" fill="none" stroke="var(--border-strong)" stroke-width="4.5" stroke-linecap="round"/>
        <circle cx="62" cy="38" r="5" fill="var(--warning)"/>
        <path d="M68 34 L82 66 L116 66 L128 86" fill="none" stroke="var(--text)" stroke-width="5.5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="64" cy="21" r="7.5" fill="var(--text)"/>
        <circle cx="82" cy="66" r="5" fill="var(--accent)"/>
        <path d="M92 26 Q74 22 60 28 M65 23 L59 29 L67 31" fill="none" stroke="var(--success)" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round"/>
      `;
      break;

    case 'c_climbmill':
      art = `
        <path d="M36 90 L64 90 L64 72 L92 72 L92 54 L120 54 L120 36 L144 36" fill="none" stroke="var(--border-strong)" stroke-width="4" stroke-linejoin="round"/>
        <path d="M88 26 L86 48 L74 70 M86 48 L102 54" fill="none" stroke="var(--text)" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="90" cy="15" r="7" fill="var(--text)"/>
      `;
      break;

    case 'c_rower':
      art = `
        <line x1="28" y1="78" x2="144" y2="78" stroke="var(--border-strong)" stroke-width="4" stroke-linecap="round"/>
        <circle cx="40" cy="64" r="12" fill="none" stroke="var(--border-strong)" stroke-width="4"/>
        <line x1="52" y1="58" x2="96" y2="56" stroke="var(--text-muted)" stroke-width="2.5"/>
        <path d="M110 40 L102 68 L68 74 M96 56 L108 54" fill="none" stroke="var(--text)" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="112" cy="28" r="7" fill="var(--text)"/>
      `;
      break;

    case 'c_bike':
      art = `
        <circle cx="54" cy="74" r="15" fill="none" stroke="var(--border-strong)" stroke-width="4"/>
        <circle cx="122" cy="74" r="15" fill="none" stroke="var(--border-strong)" stroke-width="4"/>
        <path d="M76 34 L68 58 L88 74 M76 34 L106 46" fill="none" stroke="var(--text)" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="80" cy="22" r="7" fill="var(--text)"/>
      `;
      break;

    default:
      art = `
        <line x1="32" y1="86" x2="144" y2="82" stroke="var(--border-strong)" stroke-width="5" stroke-linecap="round"/>
        <path d="M88 28 L84 54 L68 80 M84 54 L104 76 M72 44 L102 40" fill="none" stroke="var(--text)" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="90" cy="17" r="7" fill="var(--text)"/>
      `;
      break;
  }

  return `
    <svg viewBox="0 0 172 100" class="form-diagram-svg" aria-hidden="true">
      ${art}
    </svg>
  `;
}
