package com.tsuro.weights.data

import android.content.Context
import com.tsuro.weights.domain.AiTweakPlan
import com.tsuro.weights.domain.PlannerEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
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

/** Calls the Gemini API with the user's key and returns a schema-constrained [AiTweakPlan]. */
class GeminiCoachClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
) {
    companion object {
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        val SUGGESTED_MODELS = listOf("gemini-3.5-flash-lite", "gemini-3.8-flash")
        private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"
        private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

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

        /** Extracts the model's JSON text and parses it, tolerating code fences or leading prose. */
        fun parsePlanFromResponse(body: String): AiTweakPlan {
            val root = json.parseToJsonElement(body).jsonObject
            val text = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("parts")?.jsonArray
                ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }
                ?.joinToString("")
                ?.trim()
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
    }

    private fun buildBody(userText: String, context: String, withSchema: Boolean): String = buildJsonObject {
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
            if (withSchema) put("responseSchema", RESPONSE_SCHEMA)
        }
    }.toString()

    suspend fun interpret(apiKey: String, model: String, userText: String, context: String): AiTweakPlan =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) throw GeminiCoachException("No Gemini API key set")
            val safeModel = model.trim().ifBlank { DEFAULT_MODEL }.removePrefix("models/")
            val url = "$ENDPOINT/$safeModel:generateContent"
            var lastError = ""
            for (withSchema in listOf(true, false)) {
                val req = Request.Builder()
                    .url(url)
                    .header("x-goog-api-key", apiKey.trim())
                    .post(buildBody(userText, context, withSchema).toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) return@withContext parsePlanFromResponse(body)
                    lastError = runCatching {
                        json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                    }.getOrNull() ?: "HTTP ${resp.code}"
                    // 400 may be a schema incompatibility on some models → retry once without the schema.
                    if (resp.code != 400) throw GeminiCoachException(friendly(resp.code, lastError))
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
