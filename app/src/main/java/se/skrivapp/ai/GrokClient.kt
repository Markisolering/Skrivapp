package se.skrivapp.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64

/**
 * Grok (xAI) – bild och video. Text går via [OpenAiCompatibleBackend] eftersom
 * xAI:s chat completions är OpenAI-kompatibelt (https://api.x.ai/v1).
 */
class GrokClient(
    private val http: OkHttpClient,
    baseUrl: String,
    private val apiKey: String,
) {
    private val base = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }

    private fun req(path: String) = Request.Builder()
        .url("$base$path")
        .header("Authorization", "Bearer $apiKey")

    /** POST /images/generations – svaret begärs som base64. */
    suspend fun image(model: String, prompt: String): ByteArray = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("model", model)
            put("prompt", prompt)
            put("n", 1)
            put("response_format", "b64_json")
        }
        val obj = moderated("bilden") {
            http.newCall(
                req("/images/generations").post(body.toString().toRequestBody(OpenAiCompatibleBackend.JSON_TYPE)).build()
            ).execute().requireOk("Bildgenerering (Grok)", model).use { json.parseToJsonElement(it.body!!.string()).jsonObject }
        }
        val first = obj["data"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw AiException("Grok returnerade ingen bild.")
        first["b64_json"]?.jsonPrimitive?.contentOrNull?.let { Base64.getMimeDecoder().decode(it) }
            ?: first["url"]?.jsonPrimitive?.contentOrNull?.let { download(it, "bild") }
            ?: throw AiException("Grok returnerade varken b64_json eller url.")
    }

    /**
     * Video: POST /videos/generations → request_id, sedan GET /videos/{request_id}
     * tills status är "done" (videon finns i video.url) eller "failed"/"expired".
     */
    suspend fun video(model: String, prompt: String, onProgress: (String) -> Unit): ByteArray = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("model", model)
            put("prompt", prompt)
        }
        val start = moderated("videon") {
            http.newCall(
                req("/videos/generations").post(body.toString().toRequestBody(OpenAiCompatibleBackend.JSON_TYPE)).build()
            ).execute().requireOk("Videogenerering (Grok)", model).use { json.parseToJsonElement(it.body!!.string()).jsonObject }
        }
        val id = start["request_id"]?.jsonPrimitive?.contentOrNull
            ?: start["id"]?.jsonPrimitive?.contentOrNull
            ?: throw AiException("Grok returnerade inget request_id.")

        val started = System.currentTimeMillis()
        while (true) {
            delay(5000)
            val status = http.newCall(req("/videos/$id").get().build()).execute()
                .requireOk("Videostatus (Grok)").use { json.parseToJsonElement(it.body!!.string()).jsonObject }
            when (status["status"]?.jsonPrimitive?.contentOrNull) {
                "done", "completed" -> {
                    val url = (status["video"] as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull
                        ?: status["url"]?.jsonPrimitive?.contentOrNull
                        ?: throw AiException("Grok gav ingen videolänk.")
                    return@withContext download(url, "video")
                }
                "failed", "expired", "error" -> {
                    val why = (status["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                        ?: status["error"]?.toString() ?: status["status"]?.jsonPrimitive?.contentOrNull
                    if (why?.contains("moderat", ignoreCase = true) == true) throw AiException(moderationMessage("videon"))
                    throw AiException("Grok-videon misslyckades: $why")
                }
            }
            val secs = (System.currentTimeMillis() - started) / 1000
            onProgress("Grok skapar video… ${secs / 60}:${(secs % 60).toString().padStart(2, '0')}")
            if (secs > 30 * 60) throw AiException("Grok-videon tog för lång tid.")
        }
        @Suppress("UNREACHABLE_CODE") ByteArray(0)
    }

    /** Översätter xAI:s modereringsfel ("…content-moderated") till ett begripligt meddelande. */
    private inline fun <T> moderated(what: String, block: () -> T): T = try {
        block()
    } catch (e: ModelNotFoundException) {
        throw e
    } catch (e: AiException) {
        if (e.message?.contains("moderat", ignoreCase = true) == true) throw AiException(moderationMessage(what)) else throw e
    }

    private fun download(url: String, what: String): ByteArray =
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw AiException("Kunde inte hämta $what från Grok (${r.code}).")
            r.body!!.bytes()
        }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.x.ai/v1"

        fun moderationMessage(what: String) =
            "Grok:s innehållsfilter stoppade $what. xAI granskar varje färdig bild/video och det går inte att " +
                "stänga av via API:t (försöket kostar ändå). Formulera om beskrivningen eller välj en annan " +
                "bild-AI under Inställningar → Allmänt."
    }
}
