package se.skrivapp.ai

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.coroutines.coroutineContext

enum class Role { USER, ASSISTANT }

data class Turn(val role: Role, val text: String)

data class ChatResult(
    val text: String,
    val refused: Boolean = false,
    /** Bild som modellen skickade med svaret (Ex-Human). */
    val image: Generated? = null,
    val imagePrompt: String? = null,
    /** Modellen som faktiskt svarade (kan skilja sig vid fallback). */
    val model: String? = null,
    val origin: se.skrivapp.data.Origin? = null,
)

open class AiException(message: String) : Exception(message)

/** API:t säger att modellen inte finns (t.ex. för att den har pensionerats). */
class ModelNotFoundException(val model: String, message: String) : AiException(message)

/** Gemensamt gränssnitt för textmodeller. */
interface ChatBackend {
    /** Strömmar ett svar. [onDelta] anropas med varje ny textbit. */
    suspend fun stream(system: String, turns: List<Turn>, onDelta: (String) -> Unit): ChatResult
}

// ---------------------------------------------------------------------------
// Claude (Anthropic) via officiella Java-SDK:n
// ---------------------------------------------------------------------------

class AnthropicBackend(
    private val client: AnthropicClient,
    private val model: String,
    private val effort: String,
) : ChatBackend {

    override suspend fun stream(
        system: String,
        turns: List<Turn>,
        onDelta: (String) -> Unit,
    ): ChatResult = withContext(Dispatchers.IO) {
        val params = buildParams(system, turns)
        val sb = StringBuilder()
        var refused = false
        var servedBy: String? = null
        val ctx = currentCoroutineContext()
        client.beta().messages().createStreaming(params).use { response ->
            val iterator = response.stream().iterator()
            while (iterator.hasNext()) {
                ctx.ensureActive()
                val event = iterator.next()
                event.messageStart().ifPresent { ms -> servedBy = ms.message().model().asString() }
                event.contentBlockDelta().ifPresent { d ->
                    d.delta().text().ifPresent { t ->
                        sb.append(t.text())
                        onDelta(t.text())
                    }
                }
                event.messageDelta().ifPresent { md ->
                    md.delta().stopReason().ifPresent { r ->
                        if (r == BetaStopReason.REFUSAL) refused = true
                    }
                }
            }
        }
        ChatResult(sb.toString(), refused, model = servedBy ?: model)
    }

    fun buildParams(system: String, turns: List<Turn>): MessageCreateParams {
        val builder = MessageCreateParams.builder()
            .model(model)
            .maxTokens(16000L)
            .system(system)

        turns.forEach { t ->
            when (t.role) {
                Role.USER -> builder.addUserMessage(t.text)
                Role.ASSISTANT -> builder.addAssistantMessage(t.text)
            }
        }

        if (effort.isNotBlank()) {
            builder.outputConfig(
                BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.of(effort.trim())).build()
            )
        }

        // Om modellens säkerhetsfilter nekar ett svar låter vi servern
        // automatiskt försöka igen med en lämplig reservmodell.
        if (model in FALLBACK_MODELS) {
            builder.addBeta("server-side-fallback-2026-07-01")
            builder.putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
        }
        return builder.build()
    }

    companion object {
        /** Modeller som stöder server-side fallback med "default". */
        val FALLBACK_MODELS = setOf(
            "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5",
            "claude-fable-5-2", "claude-fable-5-1",
        )

        private var cachedKey: String? = null
        private var cachedClient: AnthropicClient? = null

        @Synchronized
        fun client(apiKey: String): AnthropicClient {
            if (cachedKey != apiKey || cachedClient == null) {
                cachedClient = AnthropicOkHttpClient.builder().apiKey(apiKey).build()
                cachedKey = apiKey
            }
            return cachedClient!!
        }
    }
}

// ---------------------------------------------------------------------------
// OpenAI-kompatibla API:er (OpenAI, OpenRouter, Groq, LM Studio, Ollama …)
// ---------------------------------------------------------------------------

class OpenAiCompatibleBackend(
    private val http: OkHttpClient,
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
    /** Extra fält på översta nivån i anropet (t.ex. Groks "guidelines"). */
    private val extraBody: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap(),
) : ChatBackend {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun stream(
        system: String,
        turns: List<Turn>,
        onDelta: (String) -> Unit,
    ): ChatResult = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("model", model)
            put("stream", true)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", system) })
                turns.forEach { t ->
                    add(buildJsonObject {
                        put("role", if (t.role == Role.USER) "user" else "assistant")
                        put("content", t.text)
                    })
                }
            })
            extraBody.forEach { (k, v) -> put(k, v) }
        }
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .post(body.toString().toRequestBody(JSON_TYPE))
            .build()

        val sb = StringBuilder()
        var servedBy: String? = null
        val ctx = coroutineContext
        http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                val err = resp.body?.string()?.take(400).orEmpty()
                if ((resp.code == 400 || resp.code == 404) && looksLikeMissingModel(err)) {
                    throw ModelNotFoundException(model, "Chattmodellen \"$model\" finns inte hos leverantören.")
                }
                throw AiException("Chatt-API svarade ${resp.code}: $err")
            }
            val source = resp.body!!.source()
            while (!source.exhausted()) {
                ctx.ensureActive()
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                val obj = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: continue
                obj["model"]?.jsonPrimitive?.contentOrNull?.let { servedBy = it }
                val delta = obj["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("delta") as? JsonObject
                val piece = delta?.get("content")?.jsonPrimitive?.contentOrNull
                if (!piece.isNullOrEmpty()) {
                    sb.append(piece)
                    onDelta(piece)
                }
            }
        }
        ChatResult(sb.toString(), model = servedBy ?: model)
    }

    companion object {
        val JSON_TYPE = "application/json".toMediaType()
    }
}
