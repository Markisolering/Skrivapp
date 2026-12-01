package se.skrivapp.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import se.skrivapp.data.AppSettings
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.MediaType
import se.skrivapp.data.Message
import se.skrivapp.data.Origin
import se.skrivapp.data.Provider
import se.skrivapp.data.Repository
import se.skrivapp.data.Sender
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Samlar alla AI-anrop: välj leverantör utifrån inställningarna, bygg prompter
 * för gruppchatten och spara genererade mediefiler.
 */
class AiService(private val repo: Repository) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .writeTimeout(2, TimeUnit.MINUTES)
        .build()

    private val settings: AppSettings get() = repo.settings.value

    /** Visningsnamn för en leverantör. */
    fun providerName(provider: String, s: AppSettings = settings): String = when (provider) {
        Provider.ANTHROPIC -> "Anthropic"
        Provider.OPENAI -> "OpenAI"
        Provider.CUSTOM -> s.customName.ifBlank { "Egen AI" }
        Provider.EXHUMAN -> "Ex-Human"
        Provider.ELEVENLABS -> "ElevenLabs"
        else -> provider
    }

    private fun configuredChatModel(s: AppSettings) = when (s.chatProvider) {
        Provider.OPENAI -> s.openAiChatModel
        Provider.CUSTOM -> s.customChatModel
        Provider.EXHUMAN -> ""
        else -> s.anthropicModel
    }

    /** Vilken leverantör och modell som används för bild eller video just nu. */
    fun mediaTarget(type: MediaType): Origin {
        val s = settings
        return if (type == MediaType.IMAGE) {
            Origin(providerName(s.imageProvider, s), if (s.imageProvider == Provider.CUSTOM) s.customImageModel else s.imageModel)
        } else {
            Origin(providerName(s.videoProvider, s), if (s.videoProvider == Provider.CUSTOM) s.customVideoModel else s.videoModel)
        }
    }

    // ------------------------------------------------------------------ text

    /** Textmodell i "vanligt" format (system + turer). Ex-Human hanteras separat. */
    private fun chatBackend(s: AppSettings, provider: String): ChatBackend = when (provider) {
        Provider.OPENAI -> {
            require(s.openAiApiKey.isNotBlank() || !s.openAiBaseUrl.contains("api.openai.com"),
                "Ange din OpenAI-nyckel under Inställningar → OpenAI.")
            OpenAiCompatibleBackend(http, s.openAiBaseUrl, s.openAiApiKey, s.openAiChatModel)
        }
        Provider.CUSTOM -> {
            require(s.customBaseUrl.isNotBlank() && s.customChatModel.isNotBlank(),
                "Ange bas-URL och chattmodell under Inställningar → ${s.customName}.")
            OpenAiCompatibleBackend(http, s.customBaseUrl, s.customApiKey, s.customChatModel)
        }
        else -> {
            require(s.anthropicApiKey.isNotBlank(), "Ange din Anthropic-nyckel under Inställningar → Anthropic.")
            AnthropicBackend(AnthropicBackend.client(s.anthropicApiKey), s.anthropicModel, s.anthropicEffort)
        }
    }

    /** Låter [speaker] skriva nästa replik i [chat]. */
    suspend fun reply(chat: Chat, speaker: Character, onDelta: (String) -> Unit): ChatResult {
        val s = settings
        if (s.chatProvider == Provider.EXHUMAN) return exHumanReply(s, chat, speaker, onDelta)
        val (system, turns) = PromptBuilder.forCharacter(
            chat, speaker, repo.characters.value, s.userName, canSendImages = canGenerateImages(s),
        )
        val result = chatBackend(s, s.chatProvider).stream(system, turns, onDelta)
        return result.copy(
            text = PromptBuilder.cleanReply(result.text, speaker.name),
            origin = Origin(providerName(s.chatProvider, s), result.model ?: configuredChatModel(s)),
        )
    }

    private suspend fun exHumanReply(
        s: AppSettings, chat: Chat, speaker: Character, onDelta: (String) -> Unit,
    ): ChatResult {
        require(s.exHumanApiKey.isNotBlank(), "Ange din Ex-Human-nyckel under Inställningar → Ex-Human.")
        val all = repo.characters.value
        val (description, context) = PromptBuilder.forExHuman(chat, speaker, all, s.userName)
        val extra = if (s.exHumanSpicy) ExHumanClient.parseExtra(s.exHumanSpicyJson) else null
        val reply = ExHumanClient(http, s.exHumanBaseUrl, s.exHumanApiKey)
            .respond(speaker.name, description, s.userName, context, extra)
        val text = PromptBuilder.cleanReply(reply.text, speaker.name)
        onDelta(text)
        return ChatResult(
            text, imageUrl = reply.imageUrl?.takeIf { s.exHumanImages },
            origin = Origin("Ex-Human", "chatbot/v3", if (s.exHumanSpicy) "spicy-läge" else ""),
        )
    }

    /** Ber textmodellen skriva en bild-/videoprompt som beskriver den aktuella scenen. */
    suspend fun scenePrompt(chat: Chat, forVideo: Boolean): String {
        val s = settings
        val all = repo.characters.value
        // Ex-Human är en karaktärsmodell och passar inte för att skriva prompter;
        // använd då en enkel beskrivning byggd direkt från chatten.
        if (s.chatProvider == Provider.EXHUMAN) return PromptBuilder.simpleScene(chat, all)
        val (system, turns) = PromptBuilder.forScene(chat, all, s.userName, forVideo)
        val text = chatBackend(s, s.chatProvider).stream(system, turns) {}.text.trim()
        if (text.isBlank()) throw AiException("Kunde inte skapa en beskrivning av scenen.")
        return text
    }

    // ------------------------------------------------------------------ media

    /** Bild/röst/video-klient för OpenAI eller den egna (ospecificerade) AI:n. */
    private fun media(s: AppSettings, provider: String, what: String): OpenAiMediaClient = when (provider) {
        Provider.CUSTOM -> {
            require(s.customBaseUrl.isNotBlank(), "Ange bas-URL under Inställningar → ${s.customName} för $what.")
            OpenAiMediaClient(http, s.customBaseUrl, s.customApiKey)
        }
        else -> {
            require(s.openAiApiKey.isNotBlank(), "$what kräver en OpenAI-nyckel under Inställningar → OpenAI.")
            OpenAiMediaClient(http, s.openAiBaseUrl, s.openAiApiKey)
        }
    }

    private fun model(provider: String, openAi: String, custom: String, what: String): String {
        val m = if (provider == Provider.CUSTOM) custom else openAi
        require(m.isNotBlank(), "Ange en modell för $what i Inställningar.")
        return m
    }

    /** Om modellen har försvunnit: välj en ersättare bland kontots modeller, spara den och försök igen. */
    private suspend fun <T> withModelFallback(
        provider: String,
        kind: ModelPicker.Kind,
        model: String,
        save: (AppSettings, String) -> AppSettings,
        block: suspend (String) -> T,
    ): Pair<T, String> = try {
        block(model) to model
    } catch (e: ModelNotFoundException) {
        val s = settings
        val (base, key) = if (provider == Provider.CUSTOM) s.customBaseUrl to s.customApiKey else s.openAiBaseUrl to s.openAiApiKey
        val available = runCatching { listModels(http, base, key) }.getOrDefault(emptyList())
        val replacement = ModelPicker.pick(kind, available, exclude = model)
            ?: throw AiException("${e.message} Välj en annan modell under Inställningar.")
        repo.saveSettings(save(settings, replacement))
        block(replacement) to replacement
    }

    suspend fun generateImage(prompt: String): Generated {
        val s = settings
        val configured = model(s.imageProvider, s.imageModel, s.customImageModel, "bilder")
        val client = media(s, s.imageProvider, "Bilder")
        val (bytes, model) = withModelFallback(
            s.imageProvider, ModelPicker.Kind.IMAGE, configured,
            { st, m -> if (s.imageProvider == Provider.CUSTOM) st.copy(customImageModel = m) else st.copy(imageModel = m) },
        ) { m -> client.image(m, prompt, s.imageSize) }
        val file = repo.newMediaFile("png").apply { writeBytes(bytes) }
        return Generated(file, Origin(providerName(s.imageProvider, s), model, s.imageSize))
    }

    suspend fun generateVideo(prompt: String, onProgress: (Int) -> Unit): Generated {
        val s = settings
        val configured = model(s.videoProvider, s.videoModel, s.customVideoModel, "video")
        val client = media(s, s.videoProvider, "Video")
        val (bytes, model) = withModelFallback(
            s.videoProvider, ModelPicker.Kind.VIDEO, configured,
            { st, m -> if (s.videoProvider == Provider.CUSTOM) st.copy(customVideoModel = m) else st.copy(videoModel = m) },
        ) { m -> client.video(m, prompt, s.videoSeconds, s.videoSize, onProgress) }
        val file = repo.newMediaFile("mp4").apply { writeBytes(bytes) }
        return Generated(file, Origin(providerName(s.videoProvider, s), model, "${s.videoSeconds} s · ${s.videoSize}"))
    }

    /** Kan karaktärerna skicka bilder (finns en bildtjänst inställd)? */
    fun canGenerateImages(s: AppSettings = settings): Boolean = when (s.imageProvider) {
        Provider.CUSTOM -> s.customBaseUrl.isNotBlank() && s.customImageModel.isNotBlank()
        else -> s.openAiApiKey.isNotBlank()
    }

    /** Modeller som en leverantör erbjuder (för väljaren i Inställningar). */
    suspend fun availableModels(provider: String, s: AppSettings = settings): List<String> = when (provider) {
        Provider.CUSTOM -> listModels(http, s.customBaseUrl, s.customApiKey)
        else -> listModels(http, s.openAiBaseUrl, s.openAiApiKey)
    }

    suspend fun speak(character: Character?, text: String): Generated {
        val s = settings
        val voice = character?.voice?.takeIf { it.isNotBlank() } ?: s.defaultVoice
        val model: String
        val bytes = when (s.ttsProvider) {
            Provider.ELEVENLABS -> {
                require(s.elevenLabsApiKey.isNotBlank(), "Ange din ElevenLabs-nyckel under Inställningar.")
                model = s.elevenLabsModel
                ElevenLabsClient(http, s.elevenLabsApiKey).speech(voice, model, text)
            }
            else -> {
                val client = media(s, s.ttsProvider, "Röst")
                val (b, m) = withModelFallback(
                    s.ttsProvider, ModelPicker.Kind.TTS, model(s.ttsProvider, s.openAiTtsModel, s.customTtsModel, "röst"),
                    { st, mm -> if (s.ttsProvider == Provider.CUSTOM) st.copy(customTtsModel = mm) else st.copy(openAiTtsModel = mm) },
                ) { mm -> client.speech(mm, voice, text) }
                model = m
                b
            }
        }
        val file = repo.newMediaFile("mp3").apply { writeBytes(bytes) }
        return Generated(file, Origin(providerName(s.ttsProvider, s), model, "röst: $voice"))
    }

    /** Laddar ner en bild (t.ex. från ett Ex-Human-svar) till appens mediemapp. */
    suspend fun downloadImage(url: String): File = withContext(Dispatchers.IO) {
        val bytes = http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw AiException("Kunde inte hämta bilden (${resp.code}).")
            resp.body!!.bytes()
        }
        repo.newMediaFile("png").apply { writeBytes(bytes) }
    }

    private fun require(ok: Boolean, message: String) {
        if (!ok) throw AiException(message)
    }
}

/** En genererad fil och vilken AI som skapade den. */
data class Generated(val file: File, val origin: Origin)

/** Bygger prompter så att varje karaktär ser gruppchatten ur sitt eget perspektiv. */
object PromptBuilder {

    private const val HISTORY_LIMIT = 80

    fun forCharacter(
        chat: Chat,
        speaker: Character,
        all: List<Character>,
        userName: String,
        canSendImages: Boolean = false,
    ): Pair<String, List<Turn>> {
        val others = chat.participantIds.filter { it != speaker.id }
            .mapNotNull { id -> all.firstOrNull { it.id == id } }

        val system = buildString {
            appendLine("Du spelar karaktären ${speaker.name} i en gruppchatt.")
            appendLine()
            appendLine("## Om ${speaker.name}")
            appendLine(speaker.persona.ifBlank { "(Ingen beskrivning – hitta på en trovärdig personlighet.)" })
            if (speaker.appearance.isNotBlank()) appendLine("Utseende: ${speaker.appearance}")
            appendLine()
            appendLine("## Övriga i chatten")
            appendLine("- $userName (människan som skriver i appen)")
            others.forEach { o ->
                appendLine("- ${o.name}: ${o.persona.take(300)}")
            }
            if (chat.scenario.isNotBlank()) {
                appendLine()
                appendLine("## Scen och bakgrund")
                appendLine(chat.scenario)
            }
            appendLine()
            appendLine("## Så skriver du")
            appendLine("- Skriv endast ${speaker.name}s nästa replik, i första person och helt i karaktär.")
            appendLine("- Börja inte med ditt namn och skriv aldrig repliker åt någon annan.")
            appendLine("- Andras meddelanden visas som \"[Namn]: text\". Svara naturligt och reagera på dem.")
            appendLine("- Håll repliken kort som i en chatt (1–4 meningar) om inte situationen kräver mer.")
            appendLine("- Handlingar kan skrivas mellan *asterisker*.")
            appendLine("- Svara på samma språk som konversationen förs på.")
            if (canSendImages) {
                appendLine()
                appendLine("## Skicka bilder")
                appendLine("Du kan skicka en riktig bild i chatten. Gör det när någon ber dig om en bild eller ett foto,")
                appendLine("eller när det verkligen passar. Skriv då din vanliga replik och avsluta med en egen rad:")
                appendLine("${ImageTag.EXAMPLE}")
                appendLine("Beskrivningen ska vara på engelska, konkret och visuell (motiv, miljö, ljus, stil).")
                appendLine("Är du själv med på bilden, beskriv ditt utseende. Högst en bild per replik.")
                appendLine("Låtsas aldrig skicka en bild med bara ord – använd raden ovan.")
            }
        }

        val turns = mutableListOf<Turn>()
        fun add(role: Role, text: String) {
            val last = turns.lastOrNull()
            if (last != null && last.role == role) {
                turns[turns.size - 1] = last.copy(text = last.text + "\n\n" + text)
            } else {
                turns += Turn(role, text)
            }
        }

        chat.messages
            .filter { !it.pending && !it.error && it.sender != Sender.SYSTEM }
            .takeLast(HISTORY_LIMIT)
            .forEach { m ->
                val name = senderName(m, all, userName)
                val own = m.sender == Sender.CHARACTER && m.characterId == speaker.id
                val content = describe(m)
                if (content.isBlank()) return@forEach
                when {
                    own && m.media == null -> add(Role.ASSISTANT, content)
                    own && m.media?.type == MediaType.IMAGE ->
                        add(Role.ASSISTANT, listOf(m.text, ImageTag.format(m.media.prompt)).filter { it.isNotBlank() }.joinToString("\n"))
                    else -> add(Role.USER, "[$name]: $content")
                }
            }

        if (turns.isEmpty() || turns.first().role == Role.ASSISTANT) {
            turns.add(0, Turn(Role.USER, "(Konversationen börjar.)"))
        }
        if (turns.last().role == Role.ASSISTANT) {
            add(Role.USER, "(Fortsätt konversationen som ${speaker.name}.)")
        }
        return system to mergeAdjacent(turns)
    }

    /** Beskrivning och historik i Ex-Humans format (turn = "user"/"bot"). */
    fun forExHuman(
        chat: Chat,
        speaker: Character,
        all: List<Character>,
        userName: String,
    ): Pair<String, List<ExHumanTurn>> {
        val others = chat.participantIds.filter { it != speaker.id }
            .mapNotNull { id -> all.firstOrNull { it.id == id } }
        val description = buildString {
            append(speaker.persona.ifBlank { "En vänlig karaktär." })
            if (speaker.appearance.isNotBlank()) append(" Utseende: ${speaker.appearance}.")
            if (others.isNotEmpty()) {
                append(" Är i en gruppchatt med $userName och ")
                append(others.joinToString(", ") { it.name })
                append(". Andras meddelanden visas som \"[Namn]: text\".")
            }
            if (chat.scenario.isNotBlank()) append(" Scen: ${chat.scenario}")
        }
        val context = chat.messages
            .filter { !it.pending && !it.error && it.sender != Sender.SYSTEM }
            .mapNotNull { m ->
                val content = describe(m).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val own = m.sender == Sender.CHARACTER && m.characterId == speaker.id
                when {
                    own && m.media == null -> ExHumanTurn("bot", content)
                    // Ensam med användaren: skicka texten rakt av.
                    m.sender == Sender.USER && others.isEmpty() -> ExHumanTurn("user", content)
                    else -> ExHumanTurn("user", "[${senderName(m, all, userName)}]: $content")
                }
            }
            .takeLast(ExHumanClient.MAX_CONTEXT)
        return description to context
    }

    /**
     * Lägger till utseendet för talaren och för deltagare som nämns i bildprompten,
     * så att karaktärerna ser ut som de ska på bilderna.
     */
    fun withAppearances(prompt: String, speaker: Character, chat: Chat?, all: List<Character>): String {
        val people = listOf(speaker) + chat?.participantIds.orEmpty()
            .mapNotNull { id -> all.firstOrNull { it.id == id && it.id != speaker.id } }
        // Bara de som nämns vid namn i prompten (modellen beskriver själv sitt eget utseende).
        val looks = people.filter { it.appearance.isNotBlank() && prompt.contains(it.name, ignoreCase = true) }
            .joinToString("; ") { "${it.name} looks like: ${it.appearance}" }
        return if (looks.isBlank()) prompt else "$prompt. $looks"
    }

    /** Enkel scenbeskrivning utan AI (används med Ex-Human). */
    fun simpleScene(chat: Chat, all: List<Character>): String {
        val looks = chat.participantIds.mapNotNull { id -> all.firstOrNull { it.id == id } }
            .joinToString("; ") { c -> "${c.name}: ${c.appearance.ifBlank { c.persona.take(120) }}" }
        val last = chat.messages.lastOrNull { it.text.isNotBlank() }?.text?.take(300).orEmpty()
        return listOf(chat.scenario, looks, last).filter { it.isNotBlank() }.joinToString(". ")
            .ifBlank { "A cozy scene with friends talking" }
    }

    fun forScene(chat: Chat, all: List<Character>, userName: String, forVideo: Boolean): Pair<String, List<Turn>> {
        val participants = chat.participantIds.mapNotNull { id -> all.firstOrNull { it.id == id } }
        val system = buildString {
            appendLine(
                "Du skriver prompter till en AI som genererar ${if (forVideo) "korta videoklipp" else "bilder"}. " +
                    "Läs konversationen och beskriv det mest bildmässiga ögonblicket just nu."
            )
            appendLine("Skriv på engelska, högst 80 ord, konkret och visuellt (miljö, ljus, stil, kamera).")
            appendLine("Svara ENDAST med själva prompten.")
            appendLine()
            appendLine("Karaktärernas utseende:")
            participants.forEach { c ->
                appendLine("- ${c.name}: ${c.appearance.ifBlank { c.persona.take(150) }}")
            }
            if (chat.scenario.isNotBlank()) appendLine("Scen: ${chat.scenario}")
        }
        val transcript = chat.messages
            .filter { !it.pending && !it.error }
            .takeLast(30)
            .joinToString("\n") { "${senderName(it, all, userName)}: ${describe(it)}" }
        return system to listOf(Turn(Role.USER, transcript.ifBlank { "(Ingen konversation ännu.)" }))
    }

    /** Tar bort ett eventuellt "Namn:" som modellen ibland skriver först. */
    fun cleanReply(text: String, name: String): String {
        var t = text.trim()
        val prefixes = listOf("[$name]:", "$name:", "**$name:**", "**$name**:")
        prefixes.firstOrNull { t.startsWith(it, ignoreCase = true) }?.let { t = t.substring(it.length).trim() }
        return t
    }

    private fun senderName(m: Message, all: List<Character>, userName: String): String = when (m.sender) {
        Sender.USER -> userName
        Sender.CHARACTER -> all.firstOrNull { it.id == m.characterId }?.name ?: "Okänd"
        Sender.SYSTEM -> "Berättare"
    }

    private fun describe(m: Message): String {
        val media = m.media?.let {
            val kind = if (it.type == MediaType.IMAGE) "bild" else "video"
            "(skickade en $kind: ${it.prompt})"
        }
        return listOfNotNull(m.text.takeIf { it.isNotBlank() }, media).joinToString(" ")
    }

    private fun mergeAdjacent(turns: List<Turn>): List<Turn> {
        val out = mutableListOf<Turn>()
        for (t in turns) {
            val last = out.lastOrNull()
            if (last != null && last.role == t.role) out[out.size - 1] = last.copy(text = last.text + "\n\n" + t.text)
            else out += t
        }
        return out
    }
}
