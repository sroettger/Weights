package com.tsuro.weights.data

import android.content.Context
import com.tsuro.weights.domain.AiProgressReport
import com.tsuro.weights.domain.AiTweakPlan
import com.tsuro.weights.domain.PlanChangeProposal
import com.tsuro.weights.domain.PlannerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * Device-local store for the user's own Gemini API key. Lives in its own SharedPreferences file
 * (excluded from Android backup and never part of [com.tsuro.weights.model.WeightsState], so it is
 * not uploaded by Drive sync or partner sync).
 */
class AiCoachPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("weights_ai", Context.MODE_PRIVATE)

    var apiKey: String
        get() = prefs.getString(KEY_API, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_API, value.trim()).apply()

    var model: String
        get() = prefs.getString(KEY_MODEL, "").orEmpty().ifBlank { GeminiCoachClient.DEFAULT_MODEL }
        set(value) = prefs.edit().putString(KEY_MODEL, value.trim().ifBlank { GeminiCoachClient.DEFAULT_MODEL }).apply()

    companion object {
        private const val KEY_API = "gemini_api_key"
        private const val KEY_MODEL = "gemini_model"
    }
}

class GeminiCoachException(message: String) : Exception(message)

/** A Gemini model returned by the API key's `models.list` endpoint that supports `generateContent`. */
data class GeminiModelOption(
    val id: String,
    val displayName: String = "",
    val description: String = "",
)

/** Calls the Gemini API with the user's key and returns a schema-constrained [AiTweakPlan]. */
class GeminiCoachClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build(),
) {
    /**
     * Progress reviews run non-streaming `generateContent` with a multi-week digest and structured
     * JSON output, which can take 35–90s on Pro or thinking-enabled Gemini models.
     */
    private val progressHttp: OkHttpClient = http.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .callTimeout(135, TimeUnit.SECONDS)
        .build()

    companion object {
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        val SUGGESTED_MODELS = listOf("gemini-3.5-flash-lite", "gemini-3.8-flash")
        private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"
        private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

        private val NON_TEXT_MODEL_KEYWORDS = listOf(
            "embedding", "imagen", "veo", "aqa", "tts", "transcribe",
            "-image", "image-", "lyria", "robotics", "computer-use",
            "deep-research", "nano-banana", "live", "audio", "magenta", "decision",
        )
        private val VERSION_REGEX = Regex("""(?:gemini|gemma)-(\d+)(?:\.(\d+))?""")
        private val PINNED_SNAPSHOT_REGEX = Regex("""-(?:\d{3}|\d{2}-\d{4}|\d{4}-\d{2}-\d{2}|\d{4})$""")

        /** Parses a single `v1beta/models` response page into filtered options + optional `nextPageToken`. */
        fun parseModelsListPage(body: String): Pair<List<GeminiModelOption>, String?> {
            val root = json.parseToJsonElement(body).jsonObject
            val nextPageToken = root["nextPageToken"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            val items = root["models"]?.jsonArray.orEmpty().mapNotNull { el ->
                val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                val methods = obj["supportedGenerationMethods"]?.jsonArray
                    ?.mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }
                    .orEmpty()
                if ("generateContent" !in methods) return@mapNotNull null
                val rawName = obj["name"]?.jsonPrimitive?.content.orEmpty().trim()
                val id = rawName.removePrefix("models/")
                if (id.isBlank()) return@mapNotNull null
                val lower = id.lowercase()
                if (NON_TEXT_MODEL_KEYWORDS.any { it in lower }) return@mapNotNull null
                val displayName = obj["displayName"]?.jsonPrimitive?.content.orEmpty().trim()
                val description = obj["description"]?.jsonPrimitive?.content.orEmpty().trim()
                GeminiModelOption(id = id, displayName = displayName.ifBlank { id }, description = description)
            }
            return items to nextPageToken
        }

        /** Deduplicates and sorts available text models so newest Gemini models appear first. */
        fun sortAndDedupeModels(models: List<GeminiModelOption>): List<GeminiModelOption> {
            return models
                .distinctBy { it.id }
                .sortedWith(
                    compareBy<GeminiModelOption>(
                        { opt ->
                            val l = opt.id.lowercase()
                            when {
                                l.startsWith("gemini-") -> 0
                                l.startsWith("gemma-") -> 1
                                else -> 2
                            }
                        },
                        { opt ->
                            val m = VERSION_REGEX.find(opt.id.lowercase())
                            -(m?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0)
                        },
                        { opt ->
                            val m = VERSION_REGEX.find(opt.id.lowercase())
                            -(m?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0)
                        },
                        { opt -> if (PINNED_SNAPSHOT_REGEX.containsMatchIn(opt.id.lowercase())) 1 else 0 },
                        { opt ->
                            val l = opt.id.lowercase()
                            when {
                                "-exp" in l -> 2
                                "-preview" in l -> 1
                                else -> 0
                            }
                        },
                        { it.id.lowercase() },
                    ),
                )
        }

        /** Parses, filters, deduplicates, and sorts a `v1beta/models` JSON response. */
        fun parseModelsListResponse(body: String): List<GeminiModelOption> =
            sortAndDedupeModels(parseModelsListPage(body).first)

        private val SYSTEM_PROMPT = """
            You are the in-app strength & conditioning coach of a gym workout app. The athlete types a short note
            before or during today's session (how they feel, time available, pain, wishes). Translate it into
            changes to today's plan by filling the JSON schema.
            Rules:
            - Only change what the note asks for or clearly implies; leave every other field "unchanged" / 0 / empty.
            - durationMin: total minutes available today (${PlannerEngine.MIN_SESSION_MIN}-${PlannerEngine.MAX_SESSION_MIN}), 0 if not mentioned.
            - tired "on" = general fatigue / poor sleep / low energy: the app then shortens the session and replaces
              VO2max intervals with Zone 2 (loads stay the same). Grip/forearm fatigue is NOT general tiredness: use avoidJoints ["fingers"].
            - feelStrong "on" = athlete feels great/fresh (loads +1 step).
            - loadStepDelta: only if they explicitly ask for heavier (+1) or lighter (-1) weights.
            - avoidJoints: pain or irritation in knee, shoulder, lower_back, fingers (grip/wrists/elbows). clearJoints when they say it is fine again.
            - addStations / removeStations / swaps: use ONLY the lift station ids from the catalog. Map muscle wishes to a fitting station
              (e.g. glutes -> m_hip_thrust, core -> m_ab_crunch).
            - split: a split id from the list, "auto" for the scheduled one, otherwise "unchanged".
            - skipCardio "on" to drop the cardio finisher; cardioMode "zone2" / "vo2_4x3" to pick its flavour.
            - reset true only if they want to undo all changes.
            - reply: one or two short sentences to the athlete explaining what you changed (no markdown).
        """.trimIndent()

        private fun str(enumValues: List<String>? = null) = buildJsonObject {
            put("type", "STRING")
            if (enumValues != null) put("enum", JsonArray(enumValues.map { JsonPrimitive(it) }))
        }

        private fun strArray() = buildJsonObject {
            put("type", "ARRAY")
            put("items", buildJsonObject { put("type", "STRING") })
        }

        val RESPONSE_SCHEMA: JsonObject = buildJsonObject {
            put("type", "OBJECT")
            putJsonObject("properties") {
                put("reset", buildJsonObject { put("type", "BOOLEAN") })
                put("durationMin", buildJsonObject { put("type", "INTEGER") })
                put("split", str())
                val tri = listOf("on", "off", "unchanged")
                put("tired", str(tri))
                put("feelStrong", str(tri))
                put("skipCardio", str(tri))
                put("cardioMode", str(listOf("unchanged", "auto", "zone2", "vo2_4x3")))
                put("loadStepDelta", buildJsonObject { put("type", "INTEGER") })
                put("avoidJoints", strArray())
                put("clearJoints", strArray())
                put("addStations", strArray())
                put("removeStations", strArray())
                put(
                    "swaps",
                    buildJsonObject {
                        put("type", "ARRAY")
                        putJsonObject("items") {
                            put("type", "OBJECT")
                            putJsonObject("properties") {
                                put("from", str())
                                put("to", str())
                            }
                            putJsonArray("required") {
                                add(JsonPrimitive("from"))
                                add(JsonPrimitive("to"))
                            }
                        }
                    },
                )
                put("reply", str())
            }
            putJsonArray("required") {
                listOf("durationMin", "split", "tired", "feelStrong", "skipCardio", "cardioMode", "loadStepDelta", "reply")
                    .forEach { add(JsonPrimitive(it)) }
            }
        }

        /**
         * Joins non-thought text parts from the first candidate so Gemini 2.5 / 3 reasoning parts
         * (`"thought": true`, which may contain prose or `{...}` braces) never corrupt JSON parsing.
         */
        internal fun extractCandidateText(root: JsonObject): String? {
            val parts = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("parts")?.jsonArray
                ?: return null
            val answerParts = parts.mapNotNull { el ->
                val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                if (obj["thought"]?.jsonPrimitive?.booleanOrNull == true) return@mapNotNull null
                obj["text"]?.jsonPrimitive?.content
            }
            val joined = answerParts.joinToString("").trim()
            if (joined.isNotBlank()) return joined
            return parts.mapNotNull { runCatching { it.jsonObject["text"]?.jsonPrimitive?.content }.getOrNull() }
                .joinToString("")
                .trim()
                .takeIf { it.isNotBlank() }
        }

        /**
         * Caps internal reasoning on Gemini 2.5 / 3 thinking models so structured JSON calls return
         * in seconds instead of burning 30–60s of hidden chain-of-thought before emitting tokens.
         */
        internal fun thinkingConfigForModel(model: String, budgetTokens: Int): JsonObject? {
            val lower = model.lowercase().removePrefix("models/")
            return when {
                lower.startsWith("gemini-2.5") -> buildJsonObject { put("thinkingBudget", budgetTokens) }
                lower.startsWith("gemini-3") -> buildJsonObject { put("thinkingLevel", "low") }
                else -> null
            }
        }

        /** Extracts the model's JSON text and parses it, tolerating code fences or leading prose. */
        fun parsePlanFromResponse(body: String): AiTweakPlan {
            val root = json.parseToJsonElement(body).jsonObject
            val text = extractCandidateText(root)
            if (text.isNullOrBlank()) {
                val reason = root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.content
                    ?: root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject?.get("finishReason")?.jsonPrimitive?.content
                throw GeminiCoachException("Coach returned no answer${reason?.let { " ($it)" } ?: ""}")
            }
            var cleaned = text.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start >= 0 && end > start) cleaned = cleaned.substring(start, end + 1)
            return json.decodeFromString(AiTweakPlan.serializer(), cleaned)
        }

        private val PROGRESS_SYSTEM_PROMPT = """
            You are an evidence-based strength, conditioning & climbing coach reviewing an athlete's multi-week
            training log in the Weights gym app. Analyze their weekly frequency, per-area strength progression,
            VO2max/cardio fitness, recovery (RHR/HRV/sleep), and goals, then return concise JSON matching the schema.
            Rules:
            - Be specific and concise; cite real numbers from the digest (e.g. "+15% pull e1RM", "2.3 gym/wk vs 3 target").
            - headline: crisp 1-line verdict (<= 75 chars, no markdown).
            - grade: letter grade like "A", "A-", "B+", "B", "B-", "C+".
            - summary: 2 concise sentences on trajectory, strength, and main bottleneck (no markdown).
            - wins: 2-3 short bullets backed by data.
            - watchouts: 1-2 short concrete risks, stalls, imbalances, or recovery flags.
            - proposals: 1-3 highest-impact 1-tap plan changes.
              For each proposal, ONLY include fields that actually change (omit unchanged optional fields):
              * daysPerWeek: 2..6
              * targetMinutes: 25..90
              * focusAreas: subset of ["pull","push","legs","glutes","core","arms","posture"] (max 3)
              * cardioGoal: "cardio_health" | "fat_burn" | "minimal"
              * goals: subset of ["max_strength","hypertrophy","body_focus","fat_loss","endurance"] (max 2)
              * addFavoriteStationIds / removeFavoriteStationIds / todayAddStations / todayRemoveStations: ONLY valid station IDs from the digest
              * vo2TreadmillKmh / zone2TreadmillKmh: numeric km/h
              * skipDeload / triggerDeload: true only if proposing a deload change
              * diffLabel: short diff like "3d/wk -> 2d/wk" or "Focus: Pull, Core -> Pull, Core, Legs".
        """.trimIndent()

        val PROGRESS_RESPONSE_SCHEMA: JsonObject = buildJsonObject {
            put("type", "OBJECT")
            putJsonObject("properties") {
                put("headline", str())
                put("grade", str())
                put("summary", str())
                put("wins", strArray())
                put("watchouts", strArray())
                put(
                    "proposals",
                    buildJsonObject {
                        put("type", "ARRAY")
                        putJsonObject("items") {
                            put("type", "OBJECT")
                            putJsonObject("properties") {
                                put("id", str())
                                put("title", str())
                                put("reason", str())
                                put("category", str(listOf("schedule", "focus", "cardio", "goal", "favorites", "recovery", "today")))
                                put("diffLabel", str())
                                put("daysPerWeek", buildJsonObject { put("type", "INTEGER") })
                                put("targetMinutes", buildJsonObject { put("type", "INTEGER") })
                                put("focusAreas", strArray())
                                put("cardioGoal", str())
                                put("goals", strArray())
                                put("addFavoriteStationIds", strArray())
                                put("removeFavoriteStationIds", strArray())
                                put("vo2TreadmillKmh", buildJsonObject { put("type", "NUMBER") })
                                put("zone2TreadmillKmh", buildJsonObject { put("type", "NUMBER") })
                                put("skipDeload", buildJsonObject { put("type", "BOOLEAN") })
                                put("triggerDeload", buildJsonObject { put("type", "BOOLEAN") })
                                put("todayAddStations", strArray())
                                put("todayRemoveStations", strArray())
                            }
                            putJsonArray("required") {
                                listOf("id", "title", "reason", "category", "diffLabel").forEach { add(JsonPrimitive(it)) }
                            }
                        }
                    },
                )
            }
            putJsonArray("required") {
                listOf("headline", "grade", "summary", "wins", "watchouts", "proposals").forEach { add(JsonPrimitive(it)) }
            }
        }

        fun parseProgressReportFromResponse(
            body: String,
            nowMs: Long = System.currentTimeMillis(),
        ): AiProgressReport {
            val root = json.parseToJsonElement(body).jsonObject
            val text = extractCandidateText(root)
            if (text.isNullOrBlank()) {
                val reason = root["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.content
                    ?: root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject?.get("finishReason")?.jsonPrimitive?.content
                throw GeminiCoachException("AI coach returned no analysis${reason?.let { " ($it)" } ?: ""}")
            }
            var cleaned = text.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start >= 0 && end > start) cleaned = cleaned.substring(start, end + 1)

            val parsed = json.decodeFromString(AiProgressReport.serializer(), cleaned)
            val sanitizedProposals = parsed.proposals.mapIndexedNotNull { idx, p ->
                val clean = PlanChangeProposal(
                    id = p.id.trim().ifBlank { "ai_prop_${idx + 1}" },
                    title = p.title.trim(),
                    reason = p.reason.trim(),
                    category = p.category.trim().ifBlank { "focus" },
                    diffLabel = p.diffLabel.trim(),
                    daysPerWeek = p.daysPerWeek?.takeIf { it in 2..6 },
                    targetMinutes = p.targetMinutes?.takeIf { it in PlannerEngine.MIN_SESSION_MIN..PlannerEngine.MAX_SESSION_MIN },
                    focusAreas = p.focusAreas?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() },
                    cardioGoal = p.cardioGoal?.trim()?.takeIf { it.isNotBlank() && it != "unchanged" },
                    goals = p.goals?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() },
                    addFavoriteStationIds = p.addFavoriteStationIds.filter { it.isNotBlank() },
                    removeFavoriteStationIds = p.removeFavoriteStationIds.filter { it.isNotBlank() },
                    vo2TreadmillKmh = p.vo2TreadmillKmh?.takeIf { it in 6.0..22.0 },
                    zone2TreadmillKmh = p.zone2TreadmillKmh?.takeIf { it in 4.5..16.0 },
                    skipDeload = p.skipDeload,
                    triggerDeload = p.triggerDeload,
                    todayAddStations = p.todayAddStations.filter { it.isNotBlank() },
                    todayRemoveStations = p.todayRemoveStations.filter { it.isNotBlank() },
                )
                val hasEffect = clean.daysPerWeek != null ||
                    clean.targetMinutes != null ||
                    clean.focusAreas != null ||
                    clean.cardioGoal != null ||
                    clean.goals != null ||
                    clean.addFavoriteStationIds.isNotEmpty() ||
                    clean.removeFavoriteStationIds.isNotEmpty() ||
                    clean.vo2TreadmillKmh != null ||
                    clean.zone2TreadmillKmh != null ||
                    clean.skipDeload ||
                    clean.triggerDeload ||
                    clean.todayAddStations.isNotEmpty() ||
                    clean.todayRemoveStations.isNotEmpty()
                if (clean.title.isNotBlank() && hasEffect) clean else null
            }
            return parsed.copy(
                headline = parsed.headline.trim().ifBlank { "Training Progress Review" },
                grade = parsed.grade.trim().ifBlank { "B+" },
                summary = parsed.summary.trim(),
                wins = parsed.wins.map { it.trim() }.filter { it.isNotBlank() }.take(4),
                watchouts = parsed.watchouts.map { it.trim() }.filter { it.isNotBlank() }.take(4),
                proposals = sanitizedProposals.take(5),
                fromGemini = true,
                generatedAtMs = nowMs,
            )
        }
    }

    internal fun buildBody(
        model: String,
        userText: String,
        context: String,
        withSchema: Boolean,
        includeThinkingCap: Boolean = true,
    ): String = buildJsonObject {
        putJsonObject("systemInstruction") {
            putJsonArray("parts") { add(buildJsonObject { put("text", SYSTEM_PROMPT) }) }
        }
        putJsonArray("contents") {
            add(
                buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", "$context\nATHLETE NOTE: $userText") })
                    }
                },
            )
        }
        putJsonObject("generationConfig") {
            put("temperature", 0.2)
            put("responseMimeType", "application/json")
            put("maxOutputTokens", if (includeThinkingCap) 1536 else 3072)
            if (withSchema) put("responseSchema", RESPONSE_SCHEMA)
            if (includeThinkingCap) {
                thinkingConfigForModel(model, budgetTokens = 256)?.let { put("thinkingConfig", it) }
            }
        }
    }.toString()

    internal fun buildProgressBody(
        model: String,
        digest: String,
        withSchema: Boolean,
        includeThinkingCap: Boolean = true,
    ): String = buildJsonObject {
        putJsonObject("systemInstruction") {
            putJsonArray("parts") { add(buildJsonObject { put("text", PROGRESS_SYSTEM_PROMPT) }) }
        }
        putJsonArray("contents") {
            add(
                buildJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", "$digest\nReview my progress and propose 1-3 highest-impact plan adjustments.") })
                    }
                },
            )
        }
        putJsonObject("generationConfig") {
            put("temperature", 0.3)
            put("responseMimeType", "application/json")
            put("maxOutputTokens", if (includeThinkingCap) 4096 else 8192)
            if (withSchema) put("responseSchema", PROGRESS_RESPONSE_SCHEMA)
            if (includeThinkingCap) {
                thinkingConfigForModel(model, budgetTokens = 512)?.let { put("thinkingConfig", it) }
            }
        }
    }.toString()

    private suspend fun executeCancellable(client: OkHttpClient, req: Request): Pair<Int, String> =
        kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            val call = client.newCall(req)
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                    if (cont.isActive) cont.resumeWith(Result.failure(e))
                }
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    response.use { resp ->
                        try {
                            val body = resp.body?.string().orEmpty()
                            if (cont.isActive) cont.resumeWith(Result.success(resp.code to body))
                        } catch (e: java.io.IOException) {
                            if (cont.isActive) cont.resumeWith(Result.failure(e))
                        }
                    }
                }
            })
        }

    private fun buildGenerateContentUrl(safeModel: String): okhttp3.HttpUrl {
        val clean = safeModel.trim().ifBlank { DEFAULT_MODEL }.removePrefix("models/")
        if (!Regex("""^[A-Za-z0-9._-]+$""").matches(clean)) {
            throw GeminiCoachException("Invalid Gemini model name: ${clean.take(40)}")
        }
        return ENDPOINT.toHttpUrl().newBuilder()
            .addPathSegment("$clean:generateContent")
            .build()
    }

    /** Fetches all text-generation models accessible to [apiKey] from `v1beta/models`. */
    suspend fun listModels(apiKey: String): List<GeminiModelOption> =
        withContext(Dispatchers.IO) {
            val trimmedKey = apiKey.trim()
            if (trimmedKey.isBlank()) throw GeminiCoachException("No Gemini API key set")
            val collected = mutableListOf<GeminiModelOption>()
            var pageToken: String? = null
            var pages = 0
            while (pages < 3) {
                pages++
                val urlBuilder = ENDPOINT.toHttpUrl().newBuilder()
                    .addQueryParameter("pageSize", "200")
                if (!pageToken.isNullOrBlank()) {
                    urlBuilder.addQueryParameter("pageToken", pageToken)
                }
                val req = Request.Builder()
                    .url(urlBuilder.build())
                    .header("x-goog-api-key", trimmedKey)
                    .get()
                    .build()
                val (code, body) = executeCancellable(http, req)
                if (code !in 200..299) {
                    val errMsg = runCatching {
                        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                    }.getOrNull() ?: "HTTP $code"
                    throw GeminiCoachException(friendly(code, errMsg))
                }
                val (pageItems, nextToken) = parseModelsListPage(body)
                collected += pageItems
                pageToken = nextToken
                if (pageToken.isNullOrBlank()) break
            }
            sortAndDedupeModels(collected)
        }

    private fun attemptsForModel(safeModel: String): List<Pair<Boolean, Boolean>> =
        if (thinkingConfigForModel(safeModel, budgetTokens = 512) != null) {
            listOf(
                true to true,   // schema + capped thinking (fastest & cleanest)
                true to false,  // schema without thinkingConfig (if snapshot rejects thinkingConfig)
                false to false, // plain JSON fallback (if snapshot rejects responseSchema)
            )
        } else {
            listOf(
                true to false,
                false to false,
            )
        }

    suspend fun interpret(apiKey: String, model: String, userText: String, context: String): AiTweakPlan =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) throw GeminiCoachException("No Gemini API key set")
            val safeModel = model.trim().ifBlank { DEFAULT_MODEL }.removePrefix("models/")
            val url = buildGenerateContentUrl(safeModel)
            var lastError = ""
            for ((withSchema, includeThinkingCap) in attemptsForModel(safeModel)) {
                val req = Request.Builder()
                    .url(url)
                    .header("x-goog-api-key", apiKey.trim())
                    .post(buildBody(safeModel, userText, context, withSchema, includeThinkingCap).toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                try {
                    val (code, body) = executeCancellable(http, req)
                    if (code in 200..299) {
                        return@withContext try {
                            parsePlanFromResponse(body)
                        } catch (e: GeminiCoachException) {
                            throw e
                        } catch (_: Throwable) {
                            throw GeminiCoachException("Could not parse $safeModel response — try again or switch model")
                        }
                    }
                    lastError = runCatching {
                        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                    }.getOrNull() ?: "HTTP $code"
                    if (code != 400 || lastError.contains("API key", ignoreCase = true)) {
                        throw GeminiCoachException(friendly(code, lastError))
                    }
                } catch (e: SocketTimeoutException) {
                    throw GeminiCoachException("Timed out waiting for $safeModel — try a faster Flash model in Settings")
                } catch (e: InterruptedIOException) {
                    throw GeminiCoachException("Timed out waiting for $safeModel — try a faster Flash model in Settings")
                }
            }
            throw GeminiCoachException(friendly(400, lastError))
        }

    suspend fun analyzeProgress(apiKey: String, model: String, digest: String): AiProgressReport =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) throw GeminiCoachException("No Gemini API key set")
            val safeModel = model.trim().ifBlank { DEFAULT_MODEL }.removePrefix("models/")
            val url = buildGenerateContentUrl(safeModel)
            var lastError = ""
            for ((withSchema, includeThinkingCap) in attemptsForModel(safeModel)) {
                val req = Request.Builder()
                    .url(url)
                    .header("x-goog-api-key", apiKey.trim())
                    .post(buildProgressBody(safeModel, digest, withSchema, includeThinkingCap).toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                try {
                    val (code, body) = executeCancellable(progressHttp, req)
                    if (code in 200..299) {
                        return@withContext try {
                            parseProgressReportFromResponse(body)
                        } catch (e: GeminiCoachException) {
                            throw e
                        } catch (_: Throwable) {
                            throw GeminiCoachException("Could not parse $safeModel response — try again or switch model")
                        }
                    }
                    lastError = runCatching {
                        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                    }.getOrNull() ?: "HTTP $code"
                    if (code != 400 || lastError.contains("API key", ignoreCase = true)) {
                        throw GeminiCoachException(friendly(code, lastError))
                    }
                } catch (e: SocketTimeoutException) {
                    throw GeminiCoachException("Timed out waiting for $safeModel — try a faster Flash model in Settings or tap Re-run")
                } catch (e: InterruptedIOException) {
                    throw GeminiCoachException("Timed out waiting for $safeModel — try a faster Flash model in Settings or tap Re-run")
                }
            }
            throw GeminiCoachException(friendly(400, lastError))
        }

    private fun friendly(code: Int, msg: String): String = when (code) {
        400 -> if (msg.contains("API key", ignoreCase = true)) "Gemini API key not valid" else "Gemini rejected the request: ${msg.take(120)}"
        401, 403 -> "Gemini API key not authorised (${msg.take(80)})"
        404 -> "Gemini model not found. Check the model name in Settings"
        429 -> "Gemini quota exceeded. Try again shortly"
        else -> "Gemini error $code: ${msg.take(120)}"
    }
}
