package com.revlo.app.data

import android.util.Log
import com.revlo.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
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
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** Why the last AI call failed. */
enum class AiError { OK, NO_KEY, UNAUTHORIZED, RATE_LIMITED, SERVER, NETWORK, TIMEOUT, BAD_RESPONSE }

fun aiErrorMessage(err: AiError): String = when (err) {
    AiError.NO_KEY -> "AI is not set up. Deploy the Supabase \"openai\" Edge Function and set its OPENAI_API_KEY secret."
    AiError.UNAUTHORIZED -> "The AI service rejected the request (401). Check the OPENAI_API_KEY secret on your Edge Function."
    AiError.RATE_LIMITED -> "OpenAI is rate-limited or out of credit (429). Add billing, then retry."
    AiError.SERVER -> "The AI server had an error. Try again."
    AiError.NETWORK -> "Turn on your internet (Wi-Fi or mobile data) to complete this mission, then try again."
    AiError.TIMEOUT -> "Your connection is too slow to finish. Turn on stronger internet, then try again."
    else -> "The AI could not read that. Try again."
}

data class AiFacts(val title: String, val detail: String, val facts: List<Fact>)

data class PushupAnalysis(val reps: Int, val valid: Boolean, val personVisible: Boolean, val feedback: String)

/** Result wrapper: value on success, otherwise the failure reason. */
data class AiResult<T>(val value: T?, val error: AiError)

/**
 * AI for the missions. The phone always calls OpenAI through the Supabase Edge
 * Function (`/functions/v1/openai`), which holds the OpenAI key server-side — the
 * app only carries the public Supabase key.
 */
class OpenAiClient {
    private val proxyUrl = BuildConfig.SUPABASE_URL.takeIf { it.isNotBlank() }?.let { "$it/functions/v1/openai" }
    private val key = BuildConfig.SUPABASE_KEY
    val configured = proxyUrl != null && key.isNotBlank()

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonType = "application/json".toMediaType()

    private suspend fun complete(messages: JsonArray, asJson: Boolean): AiResult<String> = withContext(Dispatchers.IO) {
        if (!configured) return@withContext AiResult(null, AiError.NO_KEY)
        val body = buildJsonObject {
            put("model", MODEL)
            put("messages", messages)
            put("max_tokens", 700)
            if (asJson) putJsonObject("response_format") { put("type", "json_object") }
        }.toString()

        var last = AiError.SERVER
        // Retry: a weak connection often fails one request and succeeds the next,
        // and the alarm can only be turned off by finishing the mission.
        for (attempt in 1..MAX_ATTEMPTS) {
            val (content, err) = attemptOnce(body)
            if (err == AiError.OK) return@withContext AiResult(content, AiError.OK)
            last = err
            if (err !in RETRYABLE || attempt == MAX_ATTEMPTS) break
            Log.d(TAG, "retrying after $err (attempt $attempt)")
            delay(attempt * 1000L)
        }
        AiResult(null, last)
    }

    private fun attemptOnce(body: String): Pair<String?, AiError> {
        val req = Request.Builder()
            .url(proxyUrl!!)
            .post(body.toRequestBody(jsonType))
            .header("Authorization", "Bearer $key")
            .header("apikey", key)
            .build()
        return try {
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    Log.w(TAG, "proxy ${res.code}: ${res.body?.string()?.take(300)}")
                    return null to when (res.code) {
                        401, 403 -> AiError.UNAUTHORIZED
                        429 -> AiError.RATE_LIMITED
                        else -> AiError.SERVER
                    }
                }
                val root = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
                val content = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull
                if (content.isNullOrBlank()) null to AiError.BAD_RESPONSE else content to AiError.OK
            }
        } catch (e: InterruptedIOException) {
            null to AiError.TIMEOUT
        } catch (e: java.io.IOException) {
            null to AiError.NETWORK
        } catch (e: Exception) {
            Log.w(TAG, "bad response", e)
            null to AiError.BAD_RESPONSE
        }
    }

    private suspend fun completeJson(messages: JsonArray): AiResult<JsonObject> {
        val r = complete(messages, asJson = true)
        val obj = r.value?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() }
        return when {
            r.error != AiError.OK -> AiResult(null, r.error)
            obj == null -> AiResult(null, AiError.BAD_RESPONSE)
            else -> AiResult(obj, AiError.OK)
        }
    }

    private fun system(text: String) = buildJsonObject { put("role", "system"); put("content", text) }
    private fun userText(text: String) = buildJsonObject { put("role", "user"); put("content", text) }
    private fun imagePart(base64: String, detail: String?) = buildJsonObject {
        put("type", "image_url")
        putJsonObject("image_url") {
            put("url", "data:image/jpeg;base64,$base64")
            if (detail != null) put("detail", detail)
        }
    }

    private fun parseFacts(o: JsonObject): AiFacts? {
        val title = o["title"]?.jsonPrimitive?.contentOrNull ?: return null
        val detail = o["detail"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val facts = (o["facts"] as? JsonArray)?.mapNotNull { el ->
            val f = el as? JsonObject ?: return@mapNotNull null
            val label = f["label"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            Fact(label, f["value"]?.jsonPrimitive?.contentOrNull.orEmpty())
        }.orEmpty()
        return AiFacts(title, detail, facts)
    }

    /** Item search — nutrition / product / exercise lookup by text. */
    suspend fun searchItem(query: String): AiResult<AiFacts> {
        val r = completeJson(buildJsonArray {
            add(system("You are a nutrition and fitness database. $FACTS_SHAPE For foods include calories, protein, carbs, fat per typical serving."))
            add(userText("Look up: $query"))
        })
        val facts = r.value?.let(::parseFacts)
        return if (facts != null) AiResult(facts, AiError.OK) else AiResult(null, if (r.error == AiError.OK) AiError.BAD_RESPONSE else r.error)
    }

    /** Object scan — identifies what is in a photo. */
    suspend fun scanImage(base64: String): AiResult<AiFacts> {
        val r = completeJson(buildJsonArray {
            add(system("You identify objects and food from photos for a fitness app. $FACTS_SHAPE If it is food, give calories and macros for the portion shown. If it is gym equipment, give the muscles it trains."))
            addJsonObject {
                put("role", "user")
                putJsonArray("content") {
                    addJsonObject { put("type", "text"); put("text", "What is this?") }
                    add(imagePart(base64, "low"))
                }
            }
        })
        val facts = r.value?.let(::parseFacts)
        return if (facts != null) AiResult(facts, AiError.OK) else AiResult(null, if (r.error == AiError.OK) AiError.BAD_RESPONSE else r.error)
    }

    /**
     * Counts push-ups from an ordered burst of frames. Sent as one message so the
     * model reasons about the SEQUENCE — a static photo held up to the lens scores 0.
     */
    suspend fun analysePushupFrames(frames: List<String>): AiResult<PushupAnalysis> {
        if (frames.isEmpty()) return AiResult(null, AiError.BAD_RESPONSE)
        val r = completeJson(buildJsonArray {
            add(system(PUSHUP_PROMPT))
            addJsonObject {
                put("role", "user")
                putJsonArray("content") {
                    addJsonObject {
                        put("type", "text")
                        put("text", "These ${frames.size} frames are in order. Count complete push-ups and assess their form.")
                    }
                    frames.forEach { add(imagePart(it, "low")) }
                }
            }
        })
        val o = r.value ?: return AiResult(null, r.error)
        val repsEl: JsonElement = o["reps"] ?: return AiResult(null, AiError.BAD_RESPONSE)
        val reps = repsEl.jsonPrimitive.doubleOrNull ?: return AiResult(null, AiError.BAD_RESPONSE)
        val valid = o["valid"]?.jsonPrimitive?.booleanOrNull != false
        val person = o["personVisible"]?.jsonPrimitive?.booleanOrNull == true || (valid && reps > 0)
        val out = PushupAnalysis(
            reps = if (!valid) 0 else maxOf(0, reps.roundToInt()),
            valid = valid,
            personVisible = person,
            feedback = o["feedback"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
        Log.d(TAG, "pushup AI → $out")
        return AiResult(out, AiError.OK)
    }

    companion object {
        private const val TAG = "RevloAI"
        private const val MODEL = "gpt-4o-mini"
        private const val MAX_ATTEMPTS = 4
        private val RETRYABLE = setOf(AiError.TIMEOUT, AiError.NETWORK, AiError.SERVER)

        private const val FACTS_SHAPE =
            "Reply as JSON: {\"title\": string, \"detail\": string (max 30 words), " +
                "\"facts\": [{\"label\": string, \"value\": string}]} with 3-6 facts. Values stay under 20 characters."

        private const val PUSHUP_PROMPT =
            "You are a push-up counter watching a front camera. The frames are in time order, " +
                "about 0.8 seconds apart, sampled from one continuous set. Reply as JSON: " +
                "{\"reps\": integer, \"valid\": boolean, \"personVisible\": boolean, \"feedback\": string (max 10 words)}. " +
                "reps = your best estimate of how many push-ups the person did across these frames. " +
                "Look at how the body height / elbow bend changes between frames: each time the torso " +
                "goes DOWN toward the floor and back UP counts as one push-up. Count generously — if the " +
                "body clearly rises and falls across the sequence, estimate the number of cycles rather " +
                "than returning 0. Only return 0 if the body does not move at all. " +
                "personVisible = true if a real person in a push-up/plank position is in frame. " +
                "valid = true unless it is obviously a static photo, a screen, or a picture of a person. " +
                "feedback = a short posture note: e.g. \"Good depth, back flat\", \"Go lower\", \"Keep hips up\". " +
                "If no person, feedback = \"Get your whole body in view\"."
    }
}
