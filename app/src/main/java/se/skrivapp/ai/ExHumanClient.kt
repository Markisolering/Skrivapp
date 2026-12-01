package se.skrivapp.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

/** En replik i Ex-Humans format: turn är "user" eller "bot". */
data class ExHumanTurn(val turn: String, val message: String, val imagePrompt: String? = null)

data class ExHumanReply(val text: String, val imageBytes: ByteArray?, val imagePrompt: String?)

data class ExHumanProfile(
    val id: String,
    val name: String,
    val description: String,
    val appearance: String = "",
    /** "she/her", "he/him" eller "they/them" – null = utelämnas. */
    val pronoun: String? = null,
)

/** Inställningar för Ex-Human-anrop (se docs.exh.ai). */
data class ExHumanOptions(
    /** Spicy-läge: allow_nsfw i chat_settings/image_settings, nsfw_policy "allow" för bilder. */
    val nsfw: Boolean,
    /** "roleplay" eller "realistic_chat". */
    val chatModel: String = "roleplay",
    /** Extra instruktioner (chat_settings.tasks): max 5, totalt max 2500 tecken. */
    val tasks: List<String> = emptyList(),
    /** "persona-2" eller "persona-3". */
    val imageModel: String = "persona-2",
    /** "realistic", "anime" eller tomt (automatiskt). */
    val imageStyle: String = "",
    /** "off", "on_user_request" eller "force". */
    val imageUsage: String = "on_user_request",
)

/**
 * Klient för Ex-Human (api.exh.ai): chatt, bilder, animering (video) och röst.
 * Dokumentation: https://docs.exh.ai/llms.txt
 */
class ExHumanClient(
    private val http: OkHttpClient,
    baseUrl: String,
    private val apiKey: String,
) {
    private val baseUrl = baseUrl.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true }

    private fun post(path: String, body: JsonObject, what: String): String {
        val request = Request.Builder()
            .url("$baseUrl$path")
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .post(body.toString().toRequestBody(OpenAiCompatibleBackend.JSON_TYPE))
            .build()
        return http.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw AiException("$what (Ex-Human) svarade ${resp.code}: ${text.take(400)}")
            text
        }
    }

    private fun getJson(path: String, what: String): JsonObject {
        val request = Request.Builder().url("$baseUrl$path").header("Authorization", "Bearer $apiKey").get().build()
        return http.newCall(request).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw AiException("$what (Ex-Human) svarade ${resp.code}: ${text.take(400)}")
            json.parseToJsonElement(text).jsonObject
        }
    }

    // ------------------------------------------------------------------ chatt

    /** POST /chatbot/v3/response */
    suspend fun respond(
        bot: ExHumanProfile,
        user: ExHumanProfile,
        context: List<ExHumanTurn>,
        options: ExHumanOptions,
    ): ExHumanReply = withContext(Dispatchers.IO) {
        val raw = post("/chatbot/v3/response", chatRequest(bot, user, context, options), "Chatten")
        parse(raw)
    }

    // ------------------------------------------------------------------ bild

    /** POST /image/v1/generate_avatar – bild från en textbeskrivning. */
    suspend fun generateAvatar(prompt: String, nsfw: Boolean): ByteArray = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("prompt", prompt)
            put("nsfw_policy", if (nsfw) "allow" else "filter")
        }
        decodeImage(post("/image/v1/generate_avatar", body, "Bildgenereringen"), "image_b64")
    }

    /** POST /image/v1/generate_gallery_image – bild av en person utifrån en identitetsbild. */
    suspend fun generateGalleryImage(identity: ByteArray, prompt: String, options: ExHumanOptions): ByteArray =
        withContext(Dispatchers.IO) {
            val body = buildJsonObject {
                put("identity_image_b64", Base64.getEncoder().encodeToString(identity))
                put("prompt", prompt)
                put("model_name", options.imageModel)
                if (options.imageStyle.isNotBlank()) put("style", options.imageStyle)
                put("nsfw_policy", if (options.nsfw) "allow" else "filter")
            }
            decodeImage(post("/image/v1/generate_gallery_image", body, "Bildgenereringen"), "image_b64")
        }

    private fun decodeImage(raw: String, field: String): ByteArray {
        val b64 = json.parseToJsonElement(raw).jsonObject[field]?.jsonPrimitive?.contentOrNull
            ?: throw AiException("Ex-Human returnerade ingen bild.")
        return Base64.getMimeDecoder().decode(b64)
    }

    // ------------------------------------------------------------------ video

    /**
     * POST /animations/v3/jobs + GET /animations/v3/jobs/{task_id}.
     * Animerar en bild till ett kort videoklipp med ljud.
     */
    suspend fun animate(
        image: ByteArray,
        prompt: String,
        model: String,
        durationSeconds: Int,
        onProgress: (String) -> Unit,
    ): ByteArray = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("image_b64", Base64.getEncoder().encodeToString(image))
            put("prompt", prompt.take(1000).padEnd(2, '.'))
            put("animation_model", model)
            put("duration", if (durationSeconds >= 10) 10 else 5)
        }
        val taskId = json.parseToJsonElement(post("/animations/v3/jobs", body, "Videon")).jsonObject["task_id"]
            ?.jsonPrimitive?.contentOrNull ?: throw AiException("Ex-Human returnerade inget task_id.")

        val started = System.currentTimeMillis()
        while (true) {
            delay(5000)
            val status = getJson("/animations/v3/jobs/$taskId", "Videostatus")
            when (status["status"]?.jsonPrimitive?.contentOrNull) {
                "completed" -> {
                    val url = status["video_url"]?.jsonPrimitive?.contentOrNull
                        ?: throw AiException("Ex-Human gav ingen videolänk.")
                    return@withContext http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                        if (!r.isSuccessful) throw AiException("Kunde inte hämta videon (${r.code}).")
                        r.body!!.bytes()
                    }
                }
                "error" -> throw AiException(
                    "Videon misslyckades: ${status["error_message"]?.jsonPrimitive?.contentOrNull ?: "okänt fel"}"
                )
            }
            val secs = (System.currentTimeMillis() - started) / 1000
            onProgress("Animerar… ${secs / 60}:${(secs % 60).toString().padStart(2, '0')}")
            if (secs > 30 * 60) throw AiException("Videon tog för lång tid.")
        }
        @Suppress("UNREACHABLE_CODE") ByteArray(0)
    }

    // ------------------------------------------------------------------ röst

    /**
     * POST /tts/v1/generate_speech – returnerar WAV. API:t tar max 400 tecken per anrop,
     * så längre text delas upp i meningar och ljudet slås ihop.
     */
    suspend fun speech(text: String, voice: String): ByteArray = withContext(Dispatchers.IO) {
        val parts = splitForTts(text, TTS_MAX)
        val wavs = parts.map { part ->
            val body = buildJsonObject {
                put("text", part)
                if (voice.isNotBlank()) put("voice_name", voice)
            }
            val request = Request.Builder()
                .url("$baseUrl/tts/v1/generate_speech")
                .header("Authorization", "Bearer $apiKey")
                .post(body.toString().toRequestBody(OpenAiCompatibleBackend.JSON_TYPE))
                .build()
            http.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw AiException("Rösten (Ex-Human) svarade ${resp.code}: ${resp.body?.string()?.take(300)}")
                }
                resp.body!!.bytes()
            }
        }
        if (wavs.size == 1) wavs[0] else joinWav(wavs)
    }

    companion object {
        const val MAX_CONTEXT = 40
        const val TTS_MAX = 400

        val TEXT_MODELS = listOf("roleplay", "realistic_chat")
        val IMAGE_MODELS = listOf("persona-2", "persona-3")
        val IMAGE_STYLES = listOf("", "realistic", "anime")
        val ANIMATION_MODELS = listOf("aura", "aura_pro")
        const val MAX_TASKS = 5
        const val MAX_TASKS_CHARS = 2500

        /**
         * Gör om systemprompter till Ex-Humans tasks: en rad per instruktion,
         * högst [MAX_TASKS] stycken och [MAX_TASKS_CHARS] tecken totalt.
         */
        fun toTasks(instructions: List<String>): List<String> {
            val lines = instructions.flatMap { it.lines() }.map { it.trim().trimStart('-', '•', '*', ' ') }.filter { it.isNotEmpty() }
            val tasks = if (lines.size <= MAX_TASKS) lines.toMutableList()
            else (lines.take(MAX_TASKS - 1) + lines.drop(MAX_TASKS - 1).joinToString(" ")).toMutableList()
            var budget = MAX_TASKS_CHARS
            return tasks.mapNotNull { t ->
                if (budget <= 0) null else t.take(budget).also { budget -= it.length }
            }
        }

        val VOICES = listOf(
            "Carolyn", "Betty", "Amelia", "Diana", "Erika", "Carol", "Amy", "Emily", "Dana", "Brenda",
            "Dale", "Arthur", "Ethan", "Bill", "Brent", "Daniel", "Chad", "Evan", "Colin", "Alan", "Andreessen",
        )

        fun chatRequest(
            bot: ExHumanProfile,
            user: ExHumanProfile,
            context: List<ExHumanTurn>,
            options: ExHumanOptions,
        ): JsonObject = buildJsonObject {
            put("bot_profile", buildJsonObject {
                put("id", bot.id)
                put("name", bot.name)
                put("description", bot.description)
                if (bot.appearance.isNotBlank()) put("appearance", bot.appearance)
                bot.pronoun?.let { put("pronoun", it) }
            })
            put("user_profile", buildJsonObject {
                put("id", user.id)
                put("name", user.name)
                if (user.description.isNotBlank()) put("description", user.description)
                user.pronoun?.let { put("pronoun", it) }
            })
            // Max 40 meddelanden; tom lista ger karaktärens hälsning.
            put("context", buildJsonArray {
                context.takeLast(MAX_CONTEXT).forEach { t ->
                    add(buildJsonObject {
                        put("turn", t.turn)
                        put("message", t.message)
                        t.imagePrompt?.let { put("image_prompt", it) }
                    })
                }
            })
            put("chat_settings", buildJsonObject {
                put("model_name", options.chatModel)
                put("allow_nsfw", options.nsfw)
                if (options.tasks.isNotEmpty()) {
                    put("tasks", kotlinx.serialization.json.buildJsonArray {
                        options.tasks.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                    })
                }
            })
            put("image_settings", buildJsonObject {
                put("usage_mode", options.imageUsage)
                put("allow_nsfw", options.nsfw)
                put("model_name", options.imageModel)
                if (options.imageStyle.isNotBlank()) put("style", options.imageStyle)
                put("return_bs64", true)
            })
        }

        /** Tolkar svaret: {"response": "...", "image_response": {"prompt": "...", "bs64": "..."}}. */
        fun parse(raw: String): ExHumanReply {
            val root: JsonElement = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
                ?: throw AiException("Förstod inte svaret från Ex-Human: ${raw.take(300)}")
            val obj = root as? JsonObject ?: throw AiException("Förstod inte svaret från Ex-Human: ${raw.take(300)}")
            val text = obj["response"]?.jsonPrimitive?.contentOrNull
                ?: throw AiException("Ex-Human-svaret saknar text: ${raw.take(300)}")
            val image = obj["image_response"] as? JsonObject
            val bs64 = image?.get("bs64")?.jsonPrimitive?.contentOrNull
            return ExHumanReply(
                text = text.trim(),
                imageBytes = bs64?.let { Base64.getMimeDecoder().decode(it) },
                imagePrompt = image?.get("prompt")?.jsonPrimitive?.contentOrNull,
            )
        }

        /** Delar text i bitar på högst [max] tecken, helst vid meningsslut. */
        fun splitForTts(text: String, max: Int): List<String> {
            val sentences = Regex("(?<=[.!?…])\\s+").split(text.trim()).filter { it.isNotBlank() }
            val out = mutableListOf<String>()
            val cur = StringBuilder()
            for (s in sentences.flatMap { if (it.length <= max) listOf(it) else it.chunked(max) }) {
                if (cur.isNotEmpty() && cur.length + 1 + s.length > max) {
                    out += cur.toString(); cur.clear()
                }
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(s)
            }
            if (cur.isNotEmpty()) out += cur.toString()
            return out.ifEmpty { listOf(text.take(max)) }
        }

        /** Slår ihop WAV-filer med samma format till en. */
        fun joinWav(files: List<ByteArray>): ByteArray {
            fun dataChunk(wav: ByteArray): Pair<Int, Int> {
                val buf = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
                var pos = 12
                while (pos + 8 <= wav.size) {
                    val id = String(wav, pos, 4, Charsets.US_ASCII)
                    val size = buf.getInt(pos + 4)
                    if (id == "data") {
                        // Strömmad WAV kan ha storlek 0/-1: ta resten av filen.
                        val len = if (size <= 0 || pos + 8 + size > wav.size) wav.size - pos - 8 else size
                        return pos + 8 to len
                    }
                    pos += 8 + size + (size and 1)
                }
                return 44 to (wav.size - 44)
            }
            val first = files.first()
            val (firstData, _) = dataChunk(first)
            val header = first.copyOfRange(0, firstData)
            val pcm = ByteArrayOutputStream()
            files.forEach { f -> val (start, len) = dataChunk(f); pcm.write(f, start, len) }
            val data = pcm.toByteArray()
            val out = ByteBuffer.allocate(header.size + data.size).order(ByteOrder.LITTLE_ENDIAN)
            out.put(header).put(data)
            out.putInt(4, header.size + data.size - 8)
            out.putInt(header.size - 4, data.size)
            return out.array()
        }
    }
}
