package se.skrivapp.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** En replik i Ex-Humans format: turn är "user" eller "bot". */
data class ExHumanTurn(val turn: String, val message: String)

data class ExHumanReply(val text: String, val imageUrl: String?)

/**
 * Ex-Human (exh.ai) – karaktärsbaserat chatt-API.
 * POST {bas}/chatbot/v3/response med bot_profile, user_profile och context.
 */
class ExHumanClient(
    private val http: OkHttpClient,
    baseUrl: String,
    private val apiKey: String,
) {
    private val base = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun respond(
        botName: String,
        botDescription: String,
        userName: String,
        context: List<ExHumanTurn>,
        /** Extra fält som slås ihop med anropet (t.ex. för spicy-läge). */
        extra: JsonObject? = null,
    ): ExHumanReply = withContext(Dispatchers.IO) {
        val base = buildJsonObject {
            put("bot_profile", buildJsonObject {
                put("name", botName)
                put("description", botDescription)
            })
            put("user_profile", buildJsonObject { put("name", userName) })
            // API:t tar max 40 meddelanden; tom lista ger karaktärens hälsning.
            put("context", buildJsonArray {
                context.takeLast(MAX_CONTEXT).forEach { t ->
                    add(buildJsonObject { put("turn", t.turn); put("message", t.message) })
                }
            })
        }
        val body = if (extra != null) merge(base, extra) else base
        val request = Request.Builder()
            .url("$base/chatbot/v3/response")
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .post(body.toString().toRequestBody(OpenAiCompatibleBackend.JSON_TYPE))
            .build()
        val raw = http.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw AiException("Ex-Human svarade ${resp.code}: ${text.take(400)}")
            text
        }
        parse(raw)
    }

    companion object {
        const val MAX_CONTEXT = 40

        /** Tolkar JSON-texten för spicy-läget. Ogiltig JSON ger ett tydligt fel. */
        fun parseExtra(text: String): JsonObject? {
            if (text.isBlank()) return null
            return runCatching { Json.parseToJsonElement(text) as JsonObject }.getOrElse {
                throw AiException("Fälten för spicy-läget är inte giltig JSON. Rätta dem under Inställningar → Ex-Human.")
            }
        }

        /** Slår ihop två objekt; inre objekt slås ihop rekursivt, annars vinner [extra]. */
        fun merge(base: JsonObject, extra: JsonObject): JsonObject {
            val out = base.toMutableMap()
            for ((k, v) in extra) {
                val old = out[k]
                out[k] = if (old is JsonObject && v is JsonObject) merge(old, v) else v
            }
            return JsonObject(out)
        }

        private val TEXT_KEYS = listOf("response", "text", "message", "reply", "content", "answer")

        /**
         * Tolkar svaret. Formatet är inte fullt dokumenterat publikt, så vi letar
         * efter textfältet och en ev. bild-URL på några troliga ställen.
         */
        fun parse(raw: String): ExHumanReply {
            val root = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
                ?: return ExHumanReply(raw.trim(), null)
            val text = findText(root)
                ?: throw AiException("Förstod inte svaret från Ex-Human: ${raw.take(300)}")
            return ExHumanReply(text.trim(), findImage(root, null))
        }

        private fun findText(e: JsonElement): String? = when (e) {
            is JsonPrimitive -> e.contentOrNull?.takeIf { e.isString }
            is JsonArray -> e.firstNotNullOfOrNull { findText(it) }
            is JsonObject -> TEXT_KEYS.firstNotNullOfOrNull { k -> e[k]?.let { findText(it) } }
        }

        private fun findImage(e: JsonElement, key: String?): String? = when (e) {
            is JsonPrimitive -> e.contentOrNull?.takeIf {
                e.isString && it.startsWith("http") &&
                    (key?.contains("image", ignoreCase = true) == true ||
                        Regex("\\.(png|jpe?g|webp|gif)(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(it))
            }
            is JsonArray -> e.firstNotNullOfOrNull { findImage(it, key) }
            is JsonObject -> e.entries.firstNotNullOfOrNull { (k, v) -> findImage(v, k) }
        }
    }
}
