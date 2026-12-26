package com.tsuro.weights.domain

data class FormDiagnosticIssue(
    val id: String,
    val chip: String,
    val keywords: List<String>,
    val cause: String,
    val fixes: List<String>,
    val pinCue: String,
    val suggestDropLoad: Boolean,
    val swapId: String? = null,
)

data class MachineFormGuide(
    val machineId: String,
    val pivot: String,
    val steps: List<String>,
    val feel: String,
    val avoid: String,
    val diagramPattern: String, // "squat" | "pull" | "row" | "press" | "hinge" | "core" | "cardio"
    val issues: List<FormDiagnosticIssue>,
)

object FormCoachEngine {
    val GUIDES: Map<String, MachineFormGuide> = mapOf(
        "m_smith_incline" to MachineFormGuide(
            machineId = "m_smith_incline",
            pivot = "30° bench centered so bar touches upper chest (2–3 cm below collarbone)",
            steps = listOf(
                "Roll 30° bench into Matrix MG-PL62 Smith frame (11.3 kg counterbalanced bar)",
                "Set yellow bottom safety catches 2 cm below your chest touch point",
                "Tuck elbows ~45° from ribs; press smoothly and rotate wrists forward to hook",
            ),
            feel = "Upper chest (clavicular pec) & front delts",
            avoid = "Flaring elbows 90° out to the sides or bouncing bar off sternum",
            diagramPattern = "press",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "smith_shoulder",
                    chip = "Front shoulder pinch at bottom",
                    keywords = listOf("shoulder", "pinch", "front", "rotator", "impinge"),
                    cause = "Bench positioned too far forward (bar lands over neck) or elbows flared 90°.",
                    fixes = listOf(
                        "Slide bench 4–5 cm toward head so bar descends to upper chest, not collarbone",
                        "Tuck elbows to ~45° angle and retract shoulder blades into pad",
                    ),
                    pinCue = "Elbows 45° · Bar to upper sternum · Blades retracted",
                    suggestDropLoad = true,
                    swapId = "m_chest_press",
                ),
                FormDiagnosticIssue(
                    id = "smith_wrist",
                    chip = "Wrists bending backward",
                    keywords = listOf("wrist", "hand", "forearm"),
                    cause = "Bar resting high in fingers instead of stacked over forearm bones.",
                    fixes = listOf(
                        "Seat bar low across heel of palm directly above radius/ulna",
                        "Squeeze bar firmly before un-hooking",
                    ),
                    pinCue = "Stack bar over heel of palm · Neutral wrists",
                    suggestDropLoad = false,
                ),
            ),
        ),
        "m_leg_press" to MachineFormGuide(
            machineId = "m_leg_press",
            pivot = "Feet shoulder-width mid-sled (75.7 kg empty carriage) · Tailbone glued to pad",
            steps = listOf(
                "Place feet hip-to-shoulder width in center of MG-PL70 sled footplate",
                "Press sled up slightly and rotate both side safety handles outward",
                "Lower 2s to ~90° knee bend without pelvis curling; drive through mid-foot without locking knees",
            ),
            feel = "Quads & glutes evenly",
            avoid = "Lower back curling off seat at bottom or snapping knees locked at top",
            diagramPattern = "squat",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "lp_knee",
                    chip = "Front knee pressure",
                    keywords = listOf("knee", "patella", "front", "joint"),
                    cause = "Feet placed too low on sled plate, shifting excessive shear forward onto knees.",
                    fixes = listOf(
                        "Walk feet 5 cm higher up the sled plate so shins stay perpendicular at bottom",
                        "Push knees out in line with 2nd toe throughout",
                    ),
                    pinCue = "Feet slightly higher · Knees track 2nd toe",
                    suggestDropLoad = true,
                    swapId = "m_hip_thrust",
                ),
                FormDiagnosticIssue(
                    id = "lp_back",
                    chip = "Lower back / tailbone rounds",
                    keywords = listOf("back", "lumbar", "tailbone", "hip", "deep"),
                    cause = "Descending past active hip flexion range forces lumbar spine flexion under load.",
                    fixes = listOf(
                        "Stop descent 3 cm higher while sacrum is still pressed flat into backrest",
                        "Pull lightly UP on side grip handles to lock pelvis down",
                    ),
                    pinCue = "Pull side handles · Stop before pelvis curls",
                    suggestDropLoad = false,
                ),
            ),
        ),
        "m_low_row" to MachineFormGuide(
            machineId = "m_low_row",
            pivot = "Feet braced on angled Matrix diamond footplate · Knees bent ~20° · Tall braced spine",
            steps = listOf(
                "Sit on West MG-5STACK bench, plant feet on angled footplate, push back to ~20° knee bend",
                "Brace abs to keep torso vertical (zero hip swinging)",
                "Let scapulae protract cleanly, then retract blades & pull handle to lower ribs for 1s",
            ),
            feel = "Mid-back (rhomboids, mid-traps) & lats",
            avoid = "Swinging torso >15° backward or shrugging upper traps toward ears",
            diagramPattern = "row",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "row_traps",
                    chip = "Neck / upper traps taking over",
                    keywords = listOf("trap", "neck", "shrug", "shoulder"),
                    cause = "Pulling handle high toward chest with flared elbows instead of low toward ribs/belt.",
                    fixes = listOf(
                        "Pack shoulders down away from ears; pull low toward belt/lower ribs",
                        "Tuck elbows ~30° close to ribs",
                    ),
                    pinCue = "Shoulders down · Pull low to belt/ribs",
                    suggestDropLoad = true,
                ),
                FormDiagnosticIssue(
                    id = "row_arms",
                    chip = "Mostly arms / forearms",
                    keywords = listOf("arm", "bicep", "forearm", "grip", "swing"),
                    cause = "Curling wrists or pulling with biceps before initiating scapular retraction.",
                    fixes = listOf(
                        "Use a loose thumbless hook grip with straight wrists",
                        "Start every rep by pinching shoulder blades together first",
                    ),
                    pinCue = "Loose hook grip · Pinch blades first · 1s hold",
                    suggestDropLoad = true,
                ),
            ),
        ),
        "m_lat_pull" to MachineFormGuide(
            machineId = "m_lat_pull",
            pivot = "East MG-5STACK seat · Thighs locked snug under rollers · Chest tall (15° lean max)",
            steps = listOf(
                "Grip wide angled bar ~1.3× shoulder width and lock thigh pad tightly",
                "Start rep by depressing shoulder blades DOWN away from ears",
                "Drive elbows toward hip pockets until bar reaches collarbone",
            ),
            feel = "Outer lats & mid-back",
            avoid = "Biceps/forearms burning out first or heaving torso 45° backward",
            diagramPattern = "pull",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "lat_biceps",
                    chip = "All biceps / forearms, no lats",
                    keywords = listOf("bicep", "forearm", "grip", "arms", "pump"),
                    cause = "Over-gripping bar and flexing elbows before depressing scapulae.",
                    fixes = listOf(
                        "Use a thumbless hook grip — treat hands as passive hooks",
                        "Lead every rep with 2 cm of scapular depression (shoulders down)",
                    ),
                    pinCue = "Thumbless hook · Shoulders down first · Drive elbows",
                    suggestDropLoad = true,
                    swapId = "m_low_row",
                ),
                FormDiagnosticIssue(
                    id = "lat_shoulder",
                    chip = "Shoulder pinch at top/bottom",
                    keywords = listOf("shoulder", "pinch", "cuff"),
                    cause = "Grip too wide or internally rotating shoulders at bottom.",
                    fixes = listOf(
                        "Move hands 3 cm narrower on angled break of bar",
                        "Keep sternum lifted 15° toward ceiling; stop bar at collarbone",
                    ),
                    pinCue = "Medium grip · Sternum lifted · Stop at collarbone",
                    suggestDropLoad = true,
                    swapId = "m_pullup",
                ),
            ),
        ),
        "m_pullup" to MachineFormGuide(
            machineId = "m_pullup",
            pivot = "East Latzug seat (swap wide bar for chrome V-handle) · Thighs wedged snug",
            steps = listOf(
                "Clip chrome neutral V-handle onto East MG-5STACK Lat Pulldown carabiner",
                "Lock thighs tightly under rollers; neutral palms facing each other",
                "Pull shoulders down, lean back 10–15°, and drive elbows tight past ribs to lower sternum",
            ),
            feel = "Lower lats, lock-off power & brachialis",
            avoid = "Using standing Triceps side or rocking torso backward",
            diagramPattern = "pull",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "vpull_elbow",
                    chip = "Inner elbow / forearm ache",
                    keywords = listOf("elbow", "forearm", "tendon", "golfer", "finger"),
                    cause = "Death-gripping V-handle and curling wrists under load.",
                    fixes = listOf(
                        "Hook fingers loosely with straight neutral wrists",
                        "Control top eccentric — don't yank into dead-hang bounce",
                    ),
                    pinCue = "Loose hook grip · Straight wrists · Smooth top stretch",
                    suggestDropLoad = true,
                    swapId = "m_low_row",
                ),
            ),
        ),
        "m_seated_leg_press" to MachineFormGuide(
            machineId = "m_seated_leg_press",
            pivot = "Thumb-switch sled carriage (1–8) so knees start ~90° with heels flat on MATRIX plate",
            steps = listOf(
                "Sit tall with pelvis pressed into G7-S70 backrest; adjust sled via thumb switch",
                "Place feet hip-width in middle of textured MATRIX footplate",
                "Press smoothly without locking knees; control 2s return",
            ),
            feel = "Quads & glutes",
            avoid = "Hips curling off seat or snapping knees locked",
            diagramPattern = "squat",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "slp_knee",
                    chip = "Front of knees feel pressure",
                    keywords = listOf("knee", "patella", "front"),
                    cause = "Feet placed too low or sled set 1 notch too close.",
                    fixes = listOf(
                        "Move feet 4–5 cm higher on MATRIX footplate",
                        "Slide seat 1 notch back so bottom angle stays ~90°",
                    ),
                    pinCue = "Feet slightly higher · Start at ~90° knee bend",
                    suggestDropLoad = false,
                    swapId = "m_leg_curl",
                ),
            ),
        ),
        "m_chest_press" to MachineFormGuide(
            machineId = "m_chest_press",
            pivot = "Seat ~4 so handles align with mid-chest · Use foot-assist start pedal",
            steps = listOf(
                "Step on G7-S13 foot-assist pedal to bring handles slightly forward before gripping",
                "Pin shoulder blades together & down into backrest (vertical neutral grips protect shoulders)",
                "Press converging arms smoothly; release foot pedal on last rep",
            ),
            feel = "Mid/lower chest & triceps",
            avoid = "Shoulders rolling forward off backrest at lockout",
            diagramPattern = "press",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "cp_shoulder",
                    chip = "Front shoulder discomfort",
                    keywords = listOf("shoulder", "pinch", "front", "cuff"),
                    cause = "Seat set too low (handles above nipple line) or skipping foot-assist start pedal.",
                    fixes = listOf(
                        "Raise seat 1 notch so handles align with mid/lower sternum",
                        "Switch to vertical neutral grips and always launch with foot pedal",
                    ),
                    pinCue = "Seat 1 notch up · Vertical neutral grips · Foot pedal start",
                    suggestDropLoad = true,
                ),
            ),
        ),
        "m_reverse_fly" to MachineFormGuide(
            machineId = "m_reverse_fly",
            pivot = "Pull BOTH overhead yellow cam pins to REAR DELT front holes · Sit facing pad",
            steps = listOf(
                "Pull yellow spring pin on each overhead arm and swing both arms forward into REAR DELT holes",
                "Set seat so horizontal grips align with shoulder level while chest rests on pad",
                "Keep soft 15° elbow bend and sweep arms wide back, pausing 1s",
            ),
            feel = "Rear delts, rhomboids & mid-traps",
            avoid = "Leaving cam arms in wide Butterfly position or shrugging traps",
            diagramPattern = "row",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "rf_cams",
                    chip = "Arms start wide / set for chest fly",
                    keywords = listOf("cam", "wide", "chest", "butterfly", "pin"),
                    cause = "Overhead cam arms are still pinned in outer Chest Fly holes.",
                    fixes = listOf(
                        "Pull yellow pin atop each arm and swing both arms together in front of chest pad (REAR DELT)",
                        "Sit facing chest pad using horizontal grips",
                    ),
                    pinCue = "Both overhead cams in REAR DELT holes · Sit facing pad",
                    suggestDropLoad = false,
                ),
                FormDiagnosticIssue(
                    id = "rf_traps",
                    chip = "Neck / upper traps tensing",
                    keywords = listOf("neck", "trap", "shrug", "heavy"),
                    cause = "Seat too high or load slightly heavy forcing upper-trap elevation.",
                    fixes = listOf(
                        "Lower seat 1 notch so hands travel slightly below shoulder height",
                        "Think 'reach walls wide apart' rather than 'pinch high'",
                    ),
                    pinCue = "Seat 1 notch lower · Sweep wide · Relax neck",
                    suggestDropLoad = true,
                ),
            ),
        ),
        "m_shoulder_press" to MachineFormGuide(
            machineId = "m_shoulder_press",
            pivot = "Seat height so handles start at ear / collarbone height · Inner neutral grips",
            steps = listOf(
                "Pin upper back & head against angled G7-S23 pad",
                "Hold inner neutral (palms-in) grips for shoulder-safe pressing plane",
                "Press overhead without arching ribs; stop 2 cm shy of hard lockout",
            ),
            feel = "Front & side delts + triceps",
            avoid = "Lower back overarching off pad",
            diagramPattern = "press",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "sp_pinch",
                    chip = "Front shoulder pinch at bottom",
                    keywords = listOf("pinch", "shoulder", "impinge", "cuff"),
                    cause = "Outer pronated grip or seat set too high.",
                    fixes = listOf(
                        "Use inner neutral grips (palms facing in)",
                        "Lower seat 1 notch so bottom stop stays at chin/ear level",
                    ),
                    pinCue = "Inner neutral grips · Forearms vertical",
                    suggestDropLoad = true,
                    swapId = "m_chest_press",
                ),
            ),
        ),
        "m_hip_thrust" to MachineFormGuide(
            machineId = "m_hip_thrust",
            pivot = "Upper back anchored on pad · Floating hip pad across hip crease · Shins vertical at top",
            steps = listOf(
                "Sit in G7-S79, pull floating pelvic pad snug across hip bones and click latch",
                "Place feet shoulder-width on angled footplate so knees hit ~90° at full hip extension",
                "Keep chin tucked & ribs down; drive hips up flat and squeeze glutes 1s",
            ),
            feel = "Glutes (zero lumbar arch)",
            avoid = "Throwing head back or hyperextending lower back at top",
            diagramPattern = "hinge",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "ht_back",
                    chip = "Lower back / quads taking over",
                    keywords = listOf("back", "lumbar", "quad", "thigh"),
                    cause = "Feet placed too close (quads) or flaring ribs & throwing head back (lumbar).",
                    fixes = listOf(
                        "Step feet 4 cm higher/forward on angled footplate and push through heels",
                        "Keep chin tucked (gaze forward) and ribs locked down",
                    ),
                    pinCue = "Chin tucked · Drive through heels · 1s glute lock",
                    suggestDropLoad = true,
                    swapId = "m_leg_curl",
                ),
            ),
        ),
        "m_ab_crunch" to MachineFormGuide(
            machineId = "m_ab_crunch",
            pivot = "Align red cam pivot with lower sternum · Open palms (zero grip)",
            steps = listOf(
                "Set G7-S51 seat (~3) so red cam axis lines up with bottom of ribcage",
                "Rest elbows on pads with open palms — DO NOT pull with hands/lats",
                "Exhale hard and curl ribs toward pelvis; stop before stack touches",
            ),
            feel = "Upper & deep abs",
            avoid = "Pulling down with lats/arms or folding flat from hip flexors",
            diagramPattern = "core",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "ab_lats",
                    chip = "Feels heavy on lats / arms",
                    keywords = listOf("lat", "arm", "pull", "shoulder"),
                    cause = "Gripping handles engages lats instead of spinal flexion.",
                    fixes = listOf(
                        "Open your hands completely — press only through elbow pads",
                        "Exhale and curl sternum down before handles move",
                    ),
                    pinCue = "Open palms · Zero arm pull · Curl sternum to pelvis",
                    suggestDropLoad = true,
                    swapId = "m_abs_mat",
                ),
            ),
        ),
        "m_hanging_leg_raise" to MachineFormGuide(
            machineId = "m_hanging_leg_raise",
            pivot = "Posterior pelvic tilt at the top — curl tailbone up toward ribs",
            steps = listOf(
                "Hang from Half Rack MG-MR690 bar with shoulders active (pulled slightly down from ears)",
                "Exhale and curl pelvis/hips UP toward ribs — knees bent for strict control, or straight legs when strong",
                "Lower smoothly over 2 seconds to dead stop so you never swing with momentum",
            ),
            feel = "Lower abs & deep pelvic-control core",
            avoid = "Only swinging legs to 90° with hip flexors while lower back stays arched",
            diagramPattern = "core",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "hlr_hip_flexors",
                    chip = "Feels mostly in hip flexors / thighs",
                    keywords = listOf("hip", "thigh", "quad", "swing", "grip"),
                    cause = "Stopping at 90° uses hip flexors without actually flexing the lower spine.",
                    fixes = listOf(
                        "Bend knees slightly and focus on rolling your tailbone up toward your belly button",
                        "Pause 1 second at the top curl and stop all pendulum swing at the bottom",
                    ),
                    pinCue = "Curl tailbone up · Pause 1s top · Zero swing",
                    suggestDropLoad = false,
                    swapId = "m_decline_reverse_crunch",
                ),
            ),
        ),
        "m_decline_reverse_crunch" to MachineFormGuide(
            machineId = "m_decline_reverse_crunch",
            pivot = "Roll lower back off bench — zero hip-flexor swinging, zero grip fatigue",
            steps = listOf(
                "Set adjustable bench MG-A85 to 15–30° incline; lie head-up and lightly hold the top edge behind your head",
                "Exhale hard and curl pelvis & lower back off the bench (knees toward forehead)",
                "Unroll slowly vertebra by vertebra; stop lowering before lower back arches off pad",
            ),
            feel = "Lower abs (infra-umbilical rectus) with zero finger fatigue",
            avoid = "Kicking legs up with momentum or letting lower back arch off the bench",
            diagramPattern = "core",
            issues = listOf(
                FormDiagnosticIssue(
                    id = "drc_back",
                    chip = "Lower back arches on the way down",
                    keywords = listOf("back", "arch", "hip", "neck"),
                    cause = "Lowering legs too far loses posterior pelvic tilt.",
                    fixes = listOf(
                        "Keep knees tucked tighter and stop lowering while lower back is still pressed into the bench",
                        "Drop bench angle slightly flatter until every rep unrolls smoothly",
                    ),
                    pinCue = "Keep low back glued · Curl hips off pad · Slow unroll",
                    suggestDropLoad = false,
                    swapId = "m_abs_mat",
                ),
            ),
        ),
    )

    fun getGuideForMachine(machineId: String): MachineFormGuide {
        val m = FloorCatalog.getMachineById(machineId)
        GUIDES[m?.id ?: machineId]?.let { return it }
        val pattern = when {
            m == null -> "press"
            m.loadType == "cardio" -> "cardio"
            m.movement.contains("squat") || m.movement.contains("knee") || m.movement == "calf" || m.movement == "hip_add" || m.movement == "hip_abd" -> "squat"
            m.movement.contains("pull") || m.movement == "elbow_flex" -> "pull"
            m.movement == "scapular" -> "row"
            m.movement == "hinge" -> "hinge"
            m.movement == "core" -> "core"
            else -> "press"
        }
        val (fallbackCause, fallbackFixes, fallbackPinCue) = when (m?.loadType) {
            "dumbbell" -> Triple(
                "Dumbbells slightly too heavy causing torso swing or shoulder shrug.",
                listOf(
                    "Drop one dumbbell step on the MG-A538 rack and lock your torso/bench angle",
                    "Use a smooth 2-second lowering tempo and pause cleanly at the stretched bottom",
                ),
                "Drop 1 DB step · Lock torso · Smooth 2s eccentric",
            )
            "plate_per_side" -> Triple(
                "Bar/sled path or stance alignment slightly off, or working load 1 plate step above strict control.",
                listOf(
                    "Recheck stance width, grip width, and safety catches before the next set",
                    "Drop 2.5 kg per side and keep a controlled 2-second eccentric",
                ),
                "Check stance & bar path · Smooth 2s eccentric",
            )
            "plate_held" -> Triple(
                "Held plate shifting away from chest or lumbar hyperextending at the top.",
                listOf(
                    "Hug the plate tight to your collarbone and stop at a straight neutral spine",
                    "Drop 2.5–5 kg (or switch to bodyweight) and hold a 1-second glute squeeze at horizontal",
                ),
                "Hug plate tight · Neutral spine · Glute squeeze",
            )
            "bodyweight" -> Triple(
                "Range of motion or bracing tension breaking down late in the set.",
                listOf(
                    "Slow down to a strict 2-second eccentric and pause 1s at the bottom/top",
                    "Reduce reps by 2–3 per set to keep every rep clean and joint-friendly",
                ),
                "Strict tempo · Brace ribs down · Zero momentum",
            )
            else -> Triple(
                "Seat/pulley alignment off by 1 notch or working pin 1 step above strict control.",
                listOf(
                    "Align working joint with the Matrix red pivot dot (or match pulley height to line of pull)",
                    "Drop 1 pin/dial step and use a smooth 2-second lowering tempo",
                ),
                "Check pivot/pulley alignment · Smooth 2s eccentric",
            )
        }
        return MachineFormGuide(
            machineId = m?.id ?: machineId,
            pivot = m?.setup ?: "Align joint axis with Matrix red cam pivot dot",
            steps = listOf(
                m?.setup ?: "Adjust setup so working joint aligns cleanly with the line of resistance",
                m?.cue ?: "Control 2s eccentric and pause 1s at peak contraction",
                "Stop 1–2 reps shy of form breakdown",
            ),
            feel = m?.muscleTag ?: "Target prime mover",
            avoid = "Using momentum or shrugging traps",
            diagramPattern = pattern,
            issues = listOf(
                FormDiagnosticIssue(
                    id = "generic_joint",
                    chip = "Feels awkward or joint tension",
                    keywords = listOf("pain", "awkward", "joint", "pinch", "heavy"),
                    cause = fallbackCause,
                    fixes = fallbackFixes,
                    pinCue = fallbackPinCue,
                    suggestDropLoad = m?.loadType != "bodyweight",
                ),
            ),
        )
    }

    fun diagnoseIssue(machineId: String, issueIdOrText: String): FormDiagnosticIssue {
        val guide = getGuideForMachine(machineId)
        guide.issues.firstOrNull { it.id == issueIdOrText }?.let { return it }
        val q = issueIdOrText.trim().lowercase()
        if (q.isNotEmpty()) {
            val best = guide.issues.maxByOrNull { iss ->
                iss.keywords.count { kw -> q.contains(kw) }
            }
            if (best != null && best.keywords.any { q.contains(it) }) return best
        }
        return guide.issues.first()
    }
}
