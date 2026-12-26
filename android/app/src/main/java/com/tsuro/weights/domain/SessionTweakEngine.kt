package com.tsuro.weights.domain

import com.tsuro.weights.model.SessionTweaks
import com.tsuro.weights.model.WeightsState
import com.tsuro.weights.model.WorkoutSession
import com.tsuro.weights.model.WorkoutStep
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** One swap instruction from the coach: replace station [from] with [to] (catalog ids). */
@Serializable
data class AiSwap(
    val from: String = "",
    val to: String = "",
)

/**
 * Structured interpretation of free-text coach feedback. Produced either by the Gemini coach
 * (JSON schema constrained) or by the on-device [SessionTweakEngine.parseFeedbackLocally] fallback.
 * Tri-state fields use "on" | "off" | "unchanged".
 */
@Serializable
data class AiTweakPlan(
    val reset: Boolean = false,
    val durationMin: Int = 0, // 0 = unchanged
    val split: String = "unchanged", // "unchanged" | "auto" | split id
    val tired: String = "unchanged",
    val feelStrong: String = "unchanged",
    val skipCardio: String = "unchanged",
    val cardioMode: String = "unchanged", // "unchanged" | "auto" | "zone2" | "vo2_4x3"
    val loadStepDelta: Int = 0, // relative change, -2..2
    val avoidJoints: List<String> = emptyList(),
    val clearJoints: List<String> = emptyList(),
    val addStations: List<String> = emptyList(),
    val removeStations: List<String> = emptyList(),
    val swaps: List<AiSwap> = emptyList(),
    val reply: String = "",
    val understood: Boolean = true,
)

object SessionTweakEngine {
    private val STATION_ALIASES: List<Pair<String, String>> = listOf(
        "seated leg press" to "m_seated_leg_press",
        "seat leg press" to "m_seated_leg_press",
        "leg press" to "m_leg_press",
        "smith" to "m_smith_incline",
        "incline smith" to "m_smith_incline",
        "ultra lat" to "m_ultra_lat",
        "diverging lat" to "m_ultra_lat",
        "ultra row" to "m_ultra_row",
        "diverging row" to "m_ultra_row",
        "chest-supported row" to "m_ultra_row",
        "chest supported row" to "m_ultra_row",
        "cable row" to "m_low_row",
        "low row" to "m_low_row",
        "seated row" to "m_low_row",
        "dumbbell row" to "m_db_row",
        "db row" to "m_db_row",
        "rows" to "m_low_row",
        "row" to "m_low_row",
        "lat pulldown" to "m_lat_pull",
        "lat pull" to "m_lat_pull",
        "pulldown" to "m_lat_pull",
        "pull down" to "m_lat_pull",
        "bar pull-up" to "m_bar_pullup",
        "rack pull-up" to "m_bar_pullup",
        "bodyweight pull-up" to "m_bar_pullup",
        "close pull" to "m_pullup",
        "pull-up" to "m_pullup",
        "pullup" to "m_pullup",
        "pull up" to "m_pullup",
        "chin" to "m_pullup",
        "calf" to "m_calf",
        "calves" to "m_calf",
        "leg extension" to "m_leg_ext",
        "leg ext" to "m_leg_ext",
        "quads" to "m_leg_ext",
        "leg curl" to "m_leg_curl",
        "hamstring" to "m_leg_curl",
        "45 back" to "m_back_ext_45",
        "roman chair" to "m_back_ext_45",
        "reverse hyper" to "m_ghd",
        "reverse back" to "m_back_ext_45",
        "back extension" to "m_lower_back",
        "back ext" to "m_lower_back",
        "hyperextension" to "m_back_ext_45",
        "ghd" to "m_ghd",
        "glute ham" to "m_ghd",
        "vertical chest press" to "m_vert_chest_press",
        "plate chest press" to "m_vert_chest_press",
        "chest press" to "m_chest_press",
        "incline bench" to "m_bb_incline",
        "barbell incline" to "m_bb_incline",
        "dumbbell incline" to "m_db_incline_press",
        "db incline" to "m_db_incline_press",
        "dumbbell press" to "m_db_incline_press",
        "db press" to "m_db_incline_press",
        "barbell bench" to "m_bb_bench",
        "flat bench" to "m_bb_bench",
        "bench press" to "m_bb_bench",
        "incline" to "m_smith_incline",
        "chest" to "m_chest_press",
        "bench" to "m_bb_bench",
        "cable fly" to "m_cable_fly",
        "cable crossover" to "m_cable_fly",
        "crossover" to "m_cable_fly",
        "butterfly" to "m_butterfly",
        "pec deck" to "m_butterfly",
        "pec fly" to "m_butterfly",
        "face pull" to "m_face_pull",
        "reverse fly" to "m_reverse_fly",
        "rev fly" to "m_reverse_fly",
        "rear delt" to "m_reverse_fly",
        "rotary torso" to "m_rotary_torso",
        "obliques" to "m_rotary_torso",
        "torso rotation" to "m_rotary_torso",
        "hanging leg raise" to "m_hanging_leg_raise",
        "hanging knee raise" to "m_hanging_leg_raise",
        "leg raise" to "m_hanging_leg_raise",
        "knee raise" to "m_hanging_leg_raise",
        "toes to bar" to "m_hanging_leg_raise",
        "lower abs" to "m_hanging_leg_raise",
        "decline reverse crunch" to "m_decline_reverse_crunch",
        "reverse crunch" to "m_decline_reverse_crunch",
        "decline crunch" to "m_decline_reverse_crunch",
        "ab crunch" to "m_ab_crunch",
        "crunch" to "m_ab_crunch",
        "abs" to "m_ab_crunch",
        "core" to "m_ab_crunch",
        "barbell overhead" to "m_bb_ohp",
        "barbell ohp" to "m_bb_ohp",
        "military press" to "m_bb_ohp",
        "shoulder press" to "m_shoulder_press",
        "overhead press" to "m_shoulder_press",
        "ohp" to "m_shoulder_press",
        "dumbbell lateral" to "m_db_lat_raise",
        "db lateral" to "m_db_lat_raise",
        "lateral raise" to "m_lat_raise",
        "lat raise" to "m_lat_raise",
        "side delt" to "m_lat_raise",
        "preacher curl" to "m_preacher_curl",
        "scott curl" to "m_preacher_curl",
        "ez bar curl" to "m_preacher_curl",
        "cable curl" to "m_cable_curl",
        "dumbbell curl" to "m_db_curl",
        "db curl" to "m_db_curl",
        "biceps curl" to "m_biceps_curl",
        "bicep curl" to "m_biceps_curl",
        "biceps" to "m_biceps_curl",
        "bicep" to "m_biceps_curl",
        "triceps pushdown" to "m_cable_triceps",
        "tricep pushdown" to "m_cable_triceps",
        "cable triceps" to "m_cable_triceps",
        "cable tricep" to "m_cable_triceps",
        "pushdown" to "m_cable_triceps",
        "triceps press" to "m_triceps_press",
        "tricep press" to "m_triceps_press",
        "triceps dip" to "m_triceps_press",
        "triceps" to "m_triceps_press",
        "tricep" to "m_triceps_press",
        "glute kickback" to "m_glute_kickback",
        "glute machine" to "m_glute_kickback",
        "kickback" to "m_glute_kickback",
        "hip adductor" to "m_hip_adductor",
        "adductor" to "m_hip_adductor",
        "inner thigh" to "m_hip_adductor",
        "hip abductor" to "m_hip_abductor",
        "abductor" to "m_hip_abductor",
        "outer thigh" to "m_hip_abductor",
        "hip thrust" to "m_hip_thrust",
        "glute" to "m_hip_thrust",
        "perfect squat" to "m_perfect_squat",
        "hack squat" to "m_perfect_squat",
        "split squat" to "m_db_split_squat",
        "bulgarian" to "m_db_split_squat",
        "barbell squat" to "m_bb_squat",
        "back squat" to "m_bb_squat",
        "squat" to "m_bb_squat",
        "deadlift" to "m_bb_deadlift",
        "rdl" to "m_bb_deadlift",
        "functional trainer" to "m_func_trainer",
        "pallof" to "m_func_trainer",
        "mat core" to "m_abs_mat",
        "plank" to "m_abs_mat",
    ).sortedByDescending { it.first.length }

    /** Muscle-group words that only mean "a station" when the athlete asks to add them. */
    private val ADD_ONLY_ALIASES: List<Pair<String, String>> = listOf(
        "upper back" to "m_low_row",
        "shoulders" to "m_shoulder_press",
        "arms" to "m_biceps_curl",
        "glutes" to "m_hip_thrust",
        "legs" to "m_leg_ext",
        "back" to "m_low_row",
        "lats" to "m_lat_pull",
        "pull" to "m_lat_pull",
        "push" to "m_chest_press",
    ).sortedByDescending { it.first.length }

    private val CARDIO_WORDS = listOf("cardio", "run", "running", "treadmill", "bike", "air bike", "airbike", "elliptical", "ascent", "recumbent", "krank", "krankcycle", "rower", "stairs", "finisher", "conditioning")
    private val VO2_WORDS = listOf("vo2", "vo₂", "interval", "hiit", "sprint")

    fun matchStations(fragment: String, includeAddOnly: Boolean = false): List<String> {
        var rest = " ${fragment.lowercase()} "
        val out = mutableListOf<String>()
        val aliases = if (includeAddOnly) (STATION_ALIASES + ADD_ONLY_ALIASES).sortedByDescending { it.first.length } else STATION_ALIASES
        for ((alias, id) in aliases) {
            val rx = Regex("(?<![a-z])${Regex.escape(alias)}s?(?![a-z])")
            if (rx.containsMatchIn(rest)) {
                if (id !in out) out += id
                rest = rx.replace(rest, " ")
            }
        }
        // Exact catalog names as a final fallback
        for (m in FloorCatalog.GYM_MACHINES) {
            if (m.loadType == "cardio" || m.id in out) continue
            if (rest.contains(m.shortName.lowercase()) || rest.contains(m.name.lowercase())) out += m.id
        }
        return out
    }

    private fun containsAny(t: String, words: List<String>): Boolean = words.any { t.contains(it) }

    private fun splitFor(kind: String, state: WeightsState): String? {
        val days = state.athlete.daysPerWeek
        return when (kind) {
            "upper" -> if (days >= 4) "upper_a" else "upper_push_pull"
            "lower" -> if (days >= 4) "lower_a" else "finger_safe_lower"
            "full" -> if (state.athlete.lastSplitId == "full_body_a") "full_body_b" else "full_body_a"
            "recovery" -> "cardio_core"
            "vo2" -> "power_vo2"
            else -> null
        }
    }

    /**
     * Rule-based, offline interpretation of the athlete's note. Honest about what it understood:
     * returns `understood = false` with a hint when nothing matched.
     */
    fun parseFeedbackLocally(text: String, state: WeightsState): AiTweakPlan {
        val raw = text.lowercase().replace('’', '\'').trim()
        if (raw.isEmpty()) return AiTweakPlan(understood = false, reply = "Type how you feel or what to change.")
        val session = state.activeSession
        val notes = mutableListOf<String>()

        var reset = false
        var durationMin = 0
        var split = "unchanged"
        var tired = "unchanged"
        var strong = "unchanged"
        var skipCardio = "unchanged"
        var cardioMode = "unchanged"
        var loadDelta = 0
        val avoid = linkedSetOf<String>()
        val clear = linkedSetOf<String>()
        val add = linkedSetOf<String>()
        val remove = linkedSetOf<String>()
        val swaps = mutableListOf<AiSwap>()

        if (Regex("\\b(reset|start over|undo (all|everything)|back to normal|original plan)\\b").containsMatchIn(raw)) {
            reset = true
            notes += "Reset to the original plan"
        }

        // ---- Grip / forearm fatigue is a joint flag, not general tiredness ----
        var t = raw
        val gripRx = Regex("(grip|fingers?|wrists?|forearms?|hands?|elbows?|pulleys?)\\s+(are\\s+|is\\s+|feel\\s+|feels\\s+)?(tired|fried|sore|toast|cooked|hurt|hurts|aching|achy|tweaky|pumped)|(tired|sore|tweaky|achy)\\s+(grip|fingers?|wrists?|forearms?|hands?|elbows?)")
        if (gripRx.containsMatchIn(t)) {
            avoid += "fingers"
            t = gripRx.replace(t, " ")
        }

        // ---- Clause-level add / remove / swap ----
        val clauses = t.split(Regex("[,.;!?\\n]|\\band\\b|\\bbut\\b|\\bthen\\b|\\balso\\b")).map { it.trim() }.filter { it.isNotEmpty() }
        val leftover = mutableListOf<String>()
        var lastStationVerb: String? = null
        val nonStationCueRx = Regex("\\b(min|mins|minutes|tired|exhausted|strong|fresh|hurt|hurts|pain|sore|achy|tweaky|cardio|upper|lower|full|recovery|heavier|lighter|easier|harder|reset)\\b|\\d")
        for (c in clauses) {
            val swapM = Regex("(?:swap|replace|switch|change)\\s+(?:the\\s+)?(.+?)\\s+(?:for|with|to|into)\\s+(?:the\\s+|a\\s+)?(.+)").find(c)
            val insteadM = Regex("(.+?)\\s+instead of\\s+(?:the\\s+)?(.+)").find(c)
            if (swapM != null || insteadM != null) {
                val (fromTxt, toTxt) = if (swapM != null) swapM.groupValues[1] to swapM.groupValues[2] else insteadM!!.groupValues[2] to insteadM.groupValues[1]
                val from = matchStations(fromTxt).firstOrNull()
                val to = matchStations(toTxt, includeAddOnly = true).firstOrNull()
                if (from != null && to != null && from != to) {
                    swaps += AiSwap(from, to)
                    notes += "Swap ${shortName(from)} → ${shortName(to)}"
                    lastStationVerb = null
                    continue
                }
            }
            val removeM = Regex("\\b(?:skip|remove|drop|no|without|cut|leave out|don't want|dont want|ditch|not doing|no time for)\\b\\s+(?:the\\s+|any\\s+)?(.+)").find(c)
            if (removeM != null) {
                val frag = removeM.groupValues[1]
                when {
                    containsAny(frag, VO2_WORDS) -> {
                        cardioMode = "zone2"
                        notes += "Easy Zone 2 instead of intervals"
                        lastStationVerb = null
                        continue
                    }
                    containsAny(frag, CARDIO_WORDS) -> {
                        skipCardio = "on"
                        notes += "Cardio skipped"
                        lastStationVerb = null
                        continue
                    }
                    else -> {
                        val ids = matchStations(frag)
                        if (ids.isNotEmpty()) {
                            remove += ids
                            notes += "Removed ${ids.joinToString(", ") { shortName(it) }}"
                            lastStationVerb = "remove"
                            continue
                        }
                    }
                }
            }
            val painOrSymptomRx = Regex("\\b(pain|hurts?|ache|aching|sore|soreness|tight|tweaked?|tweak|injured?|injury|stiff|strain|swollen|tendon|tender|avoid|protect|easy on|go easy)\\b")
            val addM = Regex("\\b(?:add|more|extra|include|plus|throw in|focus on|do some)\\b\\s+(?:some\\s+|a\\s+|an\\s+|the\\s+)?(.+)").find(c)
            if (addM != null && !painOrSymptomRx.containsMatchIn(c)) {
                val frag = addM.groupValues[1]
                when {
                    containsAny(frag, VO2_WORDS) -> {
                        cardioMode = "vo2_4x3"
                        skipCardio = "off"
                        notes += "VO₂max intervals"
                        lastStationVerb = null
                        continue
                    }
                    containsAny(frag, CARDIO_WORDS) || frag.contains("zone 2") -> {
                        skipCardio = "off"
                        notes += "Cardio back in"
                        lastStationVerb = null
                        continue
                    }
                    else -> {
                        val ids = matchStations(frag, includeAddOnly = true)
                        if (ids.isNotEmpty()) {
                            add += ids
                            notes += "Added ${ids.joinToString(", ") { shortName(it) }}"
                            lastStationVerb = "add"
                            continue
                        }
                    }
                }
            }
            if (lastStationVerb != null && !nonStationCueRx.containsMatchIn(c) && !painOrSymptomRx.containsMatchIn(c) && c.split(Regex("\\s+")).size <= 4) {
                val ids = matchStations(c, includeAddOnly = lastStationVerb == "add")
                if (ids.isNotEmpty()) {
                    if (lastStationVerb == "add") {
                        add += ids
                        notes += "Added ${ids.joinToString(", ") { shortName(it) }}"
                    } else {
                        remove += ids
                        notes += "Removed ${ids.joinToString(", ") { shortName(it) }}"
                    }
                    continue
                }
            }
            lastStationVerb = null
            leftover += c
        }
        t = leftover.joinToString(" , ")

        // ---- Duration ----
        val current = session?.tweaks?.durationMin ?: session?.durationTargetMin ?: state.athlete.targetMinutes
        val minM = Regex("(\\d{2,3})\\s*(?:-?\\s*)(?:min|mins|minutes|m\\b|')").find(t)
        val bareM = Regex("\\b(?:only|just|have|got|max|about)\\s+(\\d{2,3})\\b(?!\\s*(?:reps?|sets?|kg|kgs?|lbs?|pounds?|km|%|sec|seconds?))").find(t)
        val hourM = Regex("(\\d(?:[.,]\\d)?)\\s*(?:h\\b|hr|hrs|hour|hours)").find(t)
        when {
            minM != null -> durationMin = minM.groupValues[1].toInt()
            bareM != null -> durationMin = bareM.groupValues[1].toInt()
            hourM != null -> durationMin = (hourM.groupValues[1].replace(',', '.').toDouble() * 60).roundToInt()
            Regex("hour and a half|1\\.5 ?h").containsMatchIn(t) -> durationMin = 90
            Regex("half an? hour|half hour").containsMatchIn(t) -> durationMin = 30
            Regex("\\b(an|one) hour\\b").containsMatchIn(t) -> durationMin = 60
            Regex("short on time|in a hurry|quick (one|session|workout)|\\bquick\\b|rushed|little time|not much time|limited time|have to leave").containsMatchIn(t) ->
                durationMin = minOf(30, current - 15).coerceAtLeast(PlannerEngine.MIN_SESSION_MIN)
            Regex("more time|(?<!no )longer|extra time|plenty of time|lots of time").containsMatchIn(t) ->
                durationMin = (current + 15).coerceAtMost(PlannerEngine.MAX_SESSION_MIN)
        }
        if (durationMin > 0) {
            durationMin = durationMin.coerceIn(PlannerEngine.MIN_SESSION_MIN, PlannerEngine.MAX_SESSION_MIN)
            notes += "$durationMin min"
        }

        // ---- Joints (run before energy so phrases like "knee feels great" don't falsely trigger feelStrong) ----
        val fineRx = "(is |are |feels? )?(fine|better|ok|okay|good now|strong|great|healed|no longer hurts?)"
        val jointPainCue = "(pain|hurts?|ache|aching|sore|tight|tweak(?:ed)?|injur(?:ed|y)|stiff|strain|swollen|tender|issue|problem|bothering|avoid|protect|easy on|go easy|bad|soreness|fatigue|fatigued|tired|wrecked|fried|tweaky)"
        var energyText = t
        fun jointCheck(id: String, pattern: String) {
            val noPainRx = Regex("\\b(?:no|zero|without)\\s+(?:$pattern)\\s+(?:pain|issues?|soreness|problems?)\\b")
            val okRx = Regex("\\b(?:$pattern)\\s+$fineRx\\b")
            val hurtBefore = Regex("\\b$jointPainCue\\b[^,.]{0,24}\\b(?:$pattern)\\b")
            val hurtAfter = Regex("\\b(?:$pattern)\\b[^,.]{0,24}\\b$jointPainCue\\b")
            when {
                noPainRx.containsMatchIn(t) || okRx.containsMatchIn(t) -> {
                    clear += id
                    avoid -= id
                    energyText = okRx.replace(noPainRx.replace(energyText, " "), " ")
                }
                hurtBefore.containsMatchIn(t) || hurtAfter.containsMatchIn(t) -> {
                    avoid += id
                }
            }
        }
        jointCheck("knee", "knees?")
        jointCheck("shoulder", "shoulders?")
        jointCheck("fingers", "grip|fingers?|wrists?|forearms?|elbows?|pulleys?")
        val noBackPainRx = Regex("\\b(?:no|zero|without)\\s+(?:lower\\s+)?back\\s+(?:pain|issues?|soreness)\\b")
        val backFineRx = Regex("\\b(?:lower\\s+)?back\\s+$fineRx\\b")
        val backHurtRx = Regex("\\b(?:lower back|back\\s+(?:pain|hurts?|is sore|sore|tight|is tight|tweak(?:ed)?|ache|aching|stiff)|sore back|tight back|bad back|pain in (?:my )?(?:lower )?back)\\b")
        when {
            noBackPainRx.containsMatchIn(t) || backFineRx.containsMatchIn(t) -> {
                clear += "lower_back"
                energyText = backFineRx.replace(noBackPainRx.replace(energyText, " "), " ")
            }
            backHurtRx.containsMatchIn(t) -> avoid += "lower_back"
        }
        if (avoid.isNotEmpty()) notes += "Protecting ${avoid.joinToString(", ") { PlannerEngine.JOINT_LABELS[it] ?: it }}"
        if (clear.isNotEmpty()) notes += "Cleared ${clear.joinToString(", ") { PlannerEngine.JOINT_LABELS[it] ?: it }} protection"

        // ---- Energy ----
        val notTired = Regex("not (that |very |too )?tired|no longer tired|feel(ing)? (fine|better|ok|okay) now|recovered")
        val negStrong = Regex("not (feeling )?(great|good|strong|fresh|100)")
        when {
            notTired.containsMatchIn(energyText) -> {
                tired = "off"
                notes += "Back to full session"
            }
            negStrong.containsMatchIn(energyText) ||
                Regex("tired|exhausted|fatigued|wiped|drained|wrecked|knackered|no energy|low energy|poor sleep|bad sleep|slept (badly|poorly|bad)|didn't sleep|didnt sleep|little sleep|barely slept|sleepy|run down|rundown|\\bsick\\b|very sore|so sore|everything hurts|\\bdoms\\b").containsMatchIn(energyText) -> {
                tired = "on"
                strong = "off"
                notes += "Tired: shorter session, Zone 2 instead of VO₂max"
            }
            Regex("\\bstrong\\b|\\bfresh\\b|great|energi[sz]ed|feel(ing)? good|pumped|motivated|rested|slept (great|well)").containsMatchIn(energyText) -> {
                strong = "on"
                tired = "off"
                notes += "Feeling strong: loads +1 step"
            }
        }
        if (Regex("heavier|go heavy|more weight|push (the )?weights?").containsMatchIn(t)) {
            loadDelta = 1
            notes += "Loads +1 step"
        } else if (Regex("lighter|go light|less weight|easier weights?|drop (the )?weights?").containsMatchIn(t)) {
            loadDelta = -1
            notes += "Loads −1 step"
        }

        // ---- Cardio flavour (non-negated mentions) ----
        if (cardioMode == "unchanged" && skipCardio == "unchanged") {
            when {
                Regex("zone ?2|easy cardio|easy run|steady cardio|low intensity").containsMatchIn(t) -> {
                    cardioMode = "zone2"
                    notes += "Cardio: easy Zone 2"
                }
                containsAny(t, VO2_WORDS) -> {
                    cardioMode = "vo2_4x3"
                    notes += "Cardio: VO₂max intervals"
                }
            }
        }

        // ---- Split ----
        val skipDeloadRx = Regex("\\b(?:skip|no|cancel|end|stop)\\s+(?:the\\s+)?deload\\b")
        val splitKind = when {
            skipDeloadRx.containsMatchIn(t) -> null
            Regex("\\b(auto|normal) (split|plan)\\b|\\bwhatever'?s next\\b").containsMatchIn(t) -> "auto"
            Regex("full[ -]?body").containsMatchIn(t) -> "full"
            Regex("recovery|easy day|rest day|light day|deload").containsMatchIn(t) -> "recovery"
            Regex("upper(?! back)( body| day)?\\b").containsMatchIn(t) -> "upper"
            Regex("lower(?! back)( body| day)?\\b|leg day").containsMatchIn(t) -> "lower"
            else -> null
        }
        if (splitKind == "auto") {
            split = "auto"
            notes += "Back to the scheduled split"
        } else if (splitKind != null) {
            val id = splitFor(splitKind, state)
            if (id != null && id != session?.splitId) {
                split = id
                notes += "Split → ${PlannerEngine.SPLIT_TEMPLATES[id]?.name ?: id}"
            }
        }

        val understood = notes.isNotEmpty()
        return AiTweakPlan(
            reset = reset,
            durationMin = durationMin,
            split = split,
            tired = tired,
            feelStrong = strong,
            skipCardio = skipCardio,
            cardioMode = cardioMode,
            loadStepDelta = loadDelta,
            avoidJoints = avoid.toList(),
            clearJoints = clear.toList(),
            addStations = add.toList(),
            removeStations = remove.toList(),
            swaps = swaps,
            reply = if (understood) {
                notes.distinct().joinToString(" · ")
            } else {
                "Didn't catch that. Try e.g. \"only 30 min, knee hurts, skip cardio\"."
            },
            understood = understood,
        )
    }

    private fun shortName(id: String): String = FloorCatalog.getMachineById(id)?.shortName ?: id

    private fun triState(value: String, current: Boolean): Boolean = when (value.lowercase()) {
        "on", "true", "yes" -> true
        "off", "false", "no" -> false
        else -> current
    }

    private fun isLiftId(id: String): Boolean = FloorCatalog.getMachineById(id)?.let { it.loadType != "cardio" } == true

    /** Merges a coach plan into the existing tweaks. Unknown ids / values are ignored. */
    fun applyPlan(current: SessionTweaks, plan: AiTweakPlan): SessionTweaks {
        var t = if (plan.reset) SessionTweaks() else current
        if (plan.durationMin > 0) {
            t = t.copy(durationMin = plan.durationMin.coerceIn(PlannerEngine.MIN_SESSION_MIN, PlannerEngine.MAX_SESSION_MIN))
        }
        when {
            plan.split == "auto" -> t = t.copy(splitId = null)
            PlannerEngine.SPLIT_TEMPLATES.containsKey(plan.split) -> t = t.copy(splitId = plan.split)
        }
        var tired = triState(plan.tired, t.tired)
        var strong = triState(plan.feelStrong, t.feelStrong)
        if (plan.tired.lowercase() == "on") strong = false
        if (plan.feelStrong.lowercase() == "on") tired = false
        t = t.copy(tired = tired, feelStrong = strong)
        t = t.copy(skipCardio = triState(plan.skipCardio, t.skipCardio))
        when (plan.cardioMode) {
            "auto" -> t = t.copy(cardioMode = null)
            "zone2", "vo2_4x3" -> t = t.copy(cardioMode = plan.cardioMode, skipCardio = if (plan.skipCardio.lowercase() == "on") true else false)
        }
        if (plan.loadStepDelta != 0) {
            t = t.copy(loadStepDelta = (t.loadStepDelta + plan.loadStepDelta.coerceIn(-2, 2)).coerceIn(-3, 3))
        }
        val joints = (t.avoidJoints + plan.avoidJoints.filter { it in PlannerEngine.JOINT_IDS }).distinct() - plan.clearJoints.toSet()
        t = t.copy(avoidJoints = joints)

        var added = t.addedStationIds
        var removed = t.removedStationIds
        var swaps = t.swaps
        for (id in plan.removeStations.filter { isLiftId(it) }) {
            val origSources = swaps.entries.filter { it.value == id }.map { it.key }
            added = added - id
            removed = (removed + id + origSources).distinct()
            swaps = swaps.filterValues { it != id }
        }
        for (id in plan.addStations.filter { isLiftId(it) }) {
            removed = removed - id
            swaps = swaps - id
            added = (added + id).distinct()
        }
        for (s in plan.swaps) {
            if (!isLiftId(s.from) || !isLiftId(s.to) || s.from == s.to) continue
            if (s.from in added) {
                added = added.map { if (it == s.from) s.to else it }.distinct()
            } else {
                swaps = swaps + (s.from to s.to)
            }
            removed = removed - s.to
        }
        return t.copy(
            addedStationIds = added,
            removedStationIds = removed,
            swaps = swaps,
            coachReply = plan.reply.take(400),
        )
    }

    private fun cardioLabel(s: WorkoutSession): String {
        val c = s.steps.lastOrNull { it.type == "cardio" } ?: return "no cardio"
        val mode = if (c.cardioMode == "vo2_4x3") "VO₂max" else "Zone 2"
        return "$mode ${c.durationSec / 60}m"
    }

    private fun liftIds(steps: List<WorkoutStep>): List<String> = steps.filter { it.type == "lift" }.map { it.stationId }

    /** Short, honest description of what actually changed between two versions of the plan. */
    fun describeDiff(before: WorkoutSession?, after: WorkoutSession): String {
        if (before == null) return "Plan ready · ~${after.estimatedMin} min"
        val parts = mutableListOf<String>()
        if (before.splitId != after.splitId) parts += after.splitName
        if (before.estimatedMin != after.estimatedMin) parts += "~${before.estimatedMin}→${after.estimatedMin} min"
        val bIds = liftIds(before.steps)
        val aIds = liftIds(after.steps)
        val added = aIds.filter { it !in bIds }
        val dropped = bIds.filter { it !in aIds }
        if (added.isNotEmpty()) parts += "+" + added.joinToString(", ") { shortName(it) }
        if (dropped.isNotEmpty()) parts += "−" + dropped.joinToString(", ") { shortName(it) }
        val bSets = before.steps.filter { it.type == "lift" }.sumOf { PlannerEngine.countWorkRounds(it) }
        val aSets = after.steps.filter { it.type == "lift" }.sumOf { PlannerEngine.countWorkRounds(it) }
        if (added.isEmpty() && dropped.isEmpty() && bSets != aSets) parts += "$bSets→$aSets sets"
        val bc = cardioLabel(before)
        val ac = cardioLabel(after)
        if (bc != ac) parts += "cardio: $ac"
        val bLoad = before.steps.flatMap { it.sets }.filter { it.kind == "work" }.sumOf { it.weightKg }
        val aLoad = after.steps.flatMap { it.sets }.filter { it.kind == "work" }.sumOf { it.weightKg }
        if (added.isEmpty() && dropped.isEmpty() && bSets == aSets && kotlin.math.abs(aLoad - bLoad) > 0.1) {
            parts += if (aLoad > bLoad) "loads up" else "loads down"
        }
        return if (parts.isEmpty()) "No change to the plan" else parts.joinToString(" · ")
    }

    /** Compact plain-text context for the LLM coach: today's plan, tweaks and the station catalog. */
    fun buildCoachContext(state: WeightsState): String {
        val s = state.activeSession
        val a = state.athlete
        return buildString {
            appendLine("ATHLETE: goals=${a.goals.joinToString("/")}, cardioGoal=${a.cardioGoal}, focus=${a.focusAreas.joinToString("/")}, defaultMinutes=${a.targetMinutes}, daysPerWeek=${a.daysPerWeek}, climber=${ScienceEngine.isClimberAthlete(a)}")
            if (s != null) {
                appendLine("TODAY: split=${s.splitId} (${s.splitName}), estimatedMin=${s.estimatedMin}, readiness=${s.readiness.status}")
                appendLine("CURRENT TWEAKS: durationMin=${s.tweaks.durationMin ?: "default"}, tired=${s.tweaks.tired}, feelStrong=${s.tweaks.feelStrong}, skipCardio=${s.tweaks.skipCardio}, cardioMode=${s.tweaks.cardioMode ?: "auto"}, loadStepDelta=${s.tweaks.loadStepDelta}, avoidJoints=${s.tweaks.avoidJoints}, added=${s.tweaks.addedStationIds}, removed=${s.tweaks.removedStationIds}")
                appendLine("CURRENT STEPS:")
                for (st in s.steps) {
                    val desc = if (st.type == "lift") {
                        val w = st.sets.filter { it.kind == "work" }
                        val rounds = PlannerEngine.countWorkRounds(st)
                        "$rounds work sets ${w.firstOrNull()?.repMin ?: 0}-${w.firstOrNull()?.repMax ?: 0} reps"
                    } else {
                        "${st.durationSec / 60} min ${st.cardioMode}"
                    }
                    appendLine("- [${st.type}] ${st.stationId}: ${st.stationName} · $desc${if (st.done) " (done)" else ""}")
                }
            }
            appendLine("SPLITS (id: name): " + PlannerEngine.SPLIT_TEMPLATES.values.joinToString("; ") { "${it.id}: ${it.name}" })
            appendLine("LIFT STATIONS (id: name · muscles):")
            for (m in FloorCatalog.GYM_MACHINES.filter { it.loadType != "cardio" }) {
                appendLine("- ${m.id}: ${m.name} · ${m.muscles.keys.joinToString("/")}")
            }
            appendLine("JOINT IDS: ${PlannerEngine.JOINT_IDS.joinToString(", ")}")
        }
    }
}
