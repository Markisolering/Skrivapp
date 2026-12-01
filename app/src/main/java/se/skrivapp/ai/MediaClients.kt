package se.skrivapp.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.Base64

private val json = Json { ignoreUnknownKeys = true }

internal fun Response.requireOk(what: String, model: String? = null): Response {
    if (!isSuccessful) {
        val err = body?.string()?.take(500).orEmpty()
        close()
        if (model != null && (code == 400 || code == 404) && looksLikeMissingModel(err)) {
            throw ModelNotFoundException(model, "$what: modellen \"$model\" finns inte (längre) hos leverantören.")
        }
        throw AiException("$what misslyckades ($code): $err")
    }
    return this
}

internal fun looksLikeMissingModel(body: String): Boolean {
    val b = body.lowercase()
    return "does not exist" in b || "model_not_found" in b || "unknown model" in b ||
        ("invalid_value" in b && "\"param\": \"model\"" in b) || ("not found" in b && "model" in b)
}

/** Hämtar listan över modeller som nyckeln har tillgång till (GET /models). */
suspend fun listModels(http: OkHttpClient, baseUrl: String, apiKey: String): List<String> = withContext(Dispatchers.IO) {
    val req = Request.Builder().url(baseUrl.trimEnd('/') + "/models")
        .apply { if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey") }
        .get().build()
    http.newCall(req).execute().requireOk("Hämtning av modeller").use { resp ->
        val root = json.parseToJsonElement(resp.body!!.string()).jsonObject
        root["data"]?.jsonArray?.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }.orEmpty().sorted()
    }
}

/** Väljer en ersättningsmodell av rätt slag ur en lista med tillgängliga modeller. */
object ModelPicker {
    enum class Kind { IMAGE, TTS, VIDEO, CHAT }

    private val preferred = mapOf(
        Kind.IMAGE to listOf("gpt-image-2.5-flare", "gpt-image-2", "gpt-image-1.5", "gpt-image-1-mini", "grok-imagine-image"),
        Kind.TTS to listOf("gpt-4o-mini-tts", "tts-1-hd", "tts-1"),
        Kind.VIDEO to listOf("sora-2", "sora-2-pro", "grok-imagine-video-1.5", "grok-imagine-video"),
        Kind.CHAT to emptyList(),
    )

    fun pick(kind: Kind, available: List<String>, exclude: String? = null): String? {
        val ok = available.filter { it != exclude }
        preferred.getValue(kind).firstOrNull { it in ok }?.let { return it }
        val match: (String) -> Boolean = when (kind) {
            Kind.IMAGE -> { id -> "image" in id || "dall-e" in id }
            Kind.TTS -> { id -> "tts" in id }
            Kind.VIDEO -> { id -> "sora" in id || "video" in id }
            Kind.CHAT -> { id -> listOf("image", "video", "tts", "embedding", "whisper", "moderation").none { it in id } }
        }
        // Nyaste först (högst versionsnummer i sorteringen).
        return ok.filter(match).sortedDescending().firstOrNull()
    }
}

/**
 * Bild, röst och video via OpenAI:s API (eller annan tjänst med samma format).
 */
class OpenAiMediaClient(
    private val http: OkHttpClient,
    baseUrl: String,
    private val apiKey: String,
) {
    private val base = baseUrl.trimEnd('/')

    private fun req(path: String) = Request.Builder()
        .url("$base$path")
        .header("Authorization", "Bearer $apiKey")

    /** Genererar en bild och returnerar bildens bytes (PNG/JPEG). */
    suspend fun image(model: String, prompt: String, size: String): ByteArray = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("model", model)
            put("prompt", prompt)
            put("n", 1)
            if (size.isNotBlank()) put("size", size)
        }
        val obj = http.newCall(
            req("/images/generations")
                .post(body.toString().toRequestBody(OpenAiCompatibleBackend.JSON_TYPE)).build()
        ).execute().requireOk("Bildgenerering", model).use { json.parseToJsonElement(it.body!!.string()).jsonObject }

        val first = obj["data"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw AiException("Bild-API:t returnerade ingen bild.")
        val b64 = first["b64_json"]?.jsonPrimitive?.contentOrNull
        val url = first["url"]?.jsonPrimitive?.contentOrNull
        when {
            b64 != null -> Base64.getDecoder().decode(b64)
            url != null -> http.newCall(Request.Builder().url(url).build()).execute()
                .requireOk("Nedladdning av bild").use { it.body!!.bytes() }
            else -> throw AiException("Bild-API:t returnerade varken b64_json eller url.")
        }
    }

    /**
     * Bild med referensbilder (POST /images/edits) – bildmodellen använder bilderna
     * som förlaga, t.ex. för att en karaktär ska se likadan ut som förra gången.
     */
    suspend fun imageWithReferences(
        model: String,
        prompt: String,
        size: String,
        references: List<java.io.File>,
    ): ByteArray = withContext(Dispatchers.IO) {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart("prompt", prompt)
            .apply {
                if (size.isNotBlank() && size != "auto") addFormDataPart("size", size)
                references.forEach { f ->
                    val type = if (f.extension.lowercase() in listOf("jpg", "jpeg")) "image/jpeg" else "image/png"
                    addFormDataPart("image[]", f.name, f.asRequestBody(type.toMediaType()))
                }
            }
            .build()
        val obj = http.newCall(req("/images/edits").post(form).build()).execute()
            .requireOk("Bildgenerering med förlaga", model).use { json.parseToJsonElement(it.body!!.string()).jsonObject }
        val first = obj["data"]?.jsonArray?.firstOrNull()?.jsonObject
            ?: throw AiException("Bild-API:t returnerade ingen bild.")
        first["b64_json"]?.jsonPrimitive?.contentOrNull?.let { Base64.getDecoder().decode(it) }
            ?: first["url"]?.jsonPrimitive?.contentOrNull?.let { url ->
                http.newCall(Request.Builder().url(url).build()).execute().requireOk("Nedladdning av bild").use { it.body!!.bytes() }
            }
            ?: throw AiException("Bild-API:t returnerade varken b64_json eller url.")
    }

    /** Text till tal. Returnerar MP3. */
    suspend fun speech(model: String, voice: String, text: String): ByteArray = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("model", model)
            put("voice", voice)
            put("input", text)
            put("response_format", "mp3")
        }
        http.newCall(
            req("/audio/speech").post(body.toString().toRequestBody(OpenAiCompatibleBackend.JSON_TYPE)).build()
        ).execute().requireOk("Röstgenerering", model).use { it.body!!.bytes() }
    }

    /**
     * Genererar en video (OpenAI Videos API, t.ex. Sora). Jobbet körs asynkront hos
     * leverantören: vi startar det, frågar efter status och laddar ner MP4-filen.
     */
    suspend fun video(
        model: String,
        prompt: String,
        seconds: String,
        size: String,
        onProgress: (Int) -> Unit,
    ): ByteArray = withContext(Dispatchers.IO) {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("model", model)
            .addFormDataPart("prompt", prompt)
            .apply {
                if (seconds.isNotBlank()) addFormDataPart("seconds", seconds)
                if (size.isNotBlank()) addFormDataPart("size", size)
            }
            .build()
        var job: JsonObject = http.newCall(req("/videos").post(form).build()).execute()
            .requireOk("Start av videogenerering", model).use { json.parseToJsonElement(it.body!!.string()).jsonObject }
        val id = job["id"]?.jsonPrimitive?.contentOrNull
            ?: throw AiException("Video-API:t returnerade inget id.")

        val deadline = System.currentTimeMillis() + 30 * 60 * 1000L
        while (true) {
            val status = job["status"]?.jsonPrimitive?.contentOrNull
            job["progress"]?.jsonPrimitive?.intOrNull?.let(onProgress)
            when (status) {
                "completed" -> break
                "failed", "cancelled" -> {
                    val msg = (job["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                    throw AiException("Videogenereringen misslyckades: ${msg ?: status}")
                }
            }
            if (System.currentTimeMillis() > deadline) throw AiException("Videogenereringen tog för lång tid.")
            delay(5000)
            job = http.newCall(req("/videos/$id").get().build()).execute()
                .requireOk("Statuskontroll av video").use { json.parseToJsonElement(it.body!!.string()).jsonObject }
        }
        http.newCall(req("/videos/$id/content").get().build()).execute()
            .requireOk("Nedladdning av video").use { it.body!!.bytes() }
    }
}

/** Text till tal via ElevenLabs. Returnerar MP3. */
class ElevenLabsClient(
    private val http: OkHttpClient,
    private val apiKey: String,
) {
    suspend fun speech(voiceId: String, model: String, text: String): ByteArray = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("text", text)
            put("model_id", model)
        }
        http.newCall(
            Request.Builder()
                .url("https://api.elevenlabs.io/v1/text-to-speech/$voiceId")
                .header("xi-api-key", apiKey)
                .header("Accept", "audio/mpeg")
                .post(body.toString().toRequestBody(OpenAiCompatibleBackend.JSON_TYPE))
                .build()
        ).execute().requireOk("ElevenLabs").use { it.body!!.bytes() }
    }
}
