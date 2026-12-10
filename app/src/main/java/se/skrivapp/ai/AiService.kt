package se.skrivapp.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import se.skrivapp.data.AppSettings
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.Gender
import se.skrivapp.data.Interaction
import se.skrivapp.data.Likeness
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
        Provider.GROK -> "Grok"
        Provider.ELEVENLABS -> "ElevenLabs"
        else -> provider
    }

    /** Text-AI för en karaktär: karaktärens egen, annars appens standard. */
    fun chatProviderFor(c: Character?, s: AppSettings = settings): String = c?.chatProvider ?: s.chatProvider

    private fun configuredChatModel(s: AppSettings, provider: String = s.chatProvider) = when (provider) {
        Provider.OPENAI -> s.openAiChatModel
        Provider.CUSTOM -> s.customChatModel
        Provider.GROK -> s.grokChatModel
        Provider.EXHUMAN -> ""
        else -> s.anthropicModel
    }

    /** Vilken leverantör och modell som används för bild eller video just nu. */
    fun mediaTarget(type: MediaType): Origin {
        val s = settings
        return if (type == MediaType.IMAGE) {
            Origin(providerName(s.imageProvider, s), when (s.imageProvider) {
                Provider.CUSTOM -> s.customImageModel
                Provider.GROK -> s.grokImageModel
                Provider.EXHUMAN -> s.exHumanImageModel
                else -> s.imageModel
            })
        } else {
            Origin(providerName(s.videoProvider, s), when (s.videoProvider) {
                Provider.CUSTOM -> s.customVideoModel
                Provider.GROK -> s.grokVideoModel
                Provider.EXHUMAN -> s.exHumanAnimationModel
                else -> s.videoModel
            })
        }
    }

    // ------------------------------------------------------------------ text

    /** Textmodell i "vanligt" format (system + turer). Ex-Human hanteras separat. */
    /** Sätts om Grok avvisar fältet guidelines – då skickas det inte igen. */
    @Volatile private var grokGuidelinesUnsupported = false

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
        Provider.GROK -> {
            require(s.grokApiKey.isNotBlank(), "Ange din Grok-nyckel (xAI) under Inställningar → Grok.")
            OpenAiCompatibleBackend(http, s.grokBaseUrl, s.grokApiKey, s.grokChatModel, grokGuidelines(s))
        }
        else -> {
            require(s.anthropicApiKey.isNotBlank(), "Ange din Anthropic-nyckel under Inställningar → Anthropic.")
            AnthropicBackend(AnthropicBackend.client(s.anthropicApiKey), s.anthropicModel, s.anthropicEffort)
        }
    }

    /** Låter [speaker] skriva nästa replik i [chat]. */
    suspend fun reply(chat: Chat, speaker: Character, onDelta: (String) -> Unit): ChatResult {
        val s = settings
        // Varje karaktär kan ha en egen text-AI.
        val provider = chatProviderFor(speaker, s)
        if (provider == Provider.EXHUMAN) return exHumanReply(s, chat, speaker, onDelta)
        val (system, turns) = PromptBuilder.forCharacter(
            chat, speaker, repo.characters.value, s.userName,
            userGender = s.userGender,
            instructions = PromptBuilder.instructions(s.systemPrompt, chat.systemPrompt),
            canSendImages = chat.allowImages && canGenerateImages(s),
            interaction = s.characterInteraction,
        )
        var note = ""
        suspend fun attempt(st: AppSettings): ChatResult = try {
            chatBackend(st, provider).stream(system, turns, onDelta)
        } catch (e: ModelNotFoundException) {
            // Grok byter modellnamn ofta: välj en tillgänglig chattmodell, spara den och försök igen.
            if (provider != Provider.GROK) throw e
            val replacement = ModelPicker.pick(ModelPicker.Kind.CHAT, availableModels(Provider.GROK, st), exclude = e.model)
                ?: throw AiException("${e.message} Välj en annan modell under Inställningar → Grok.")
            repo.saveSettings(settings.copy(grokChatModel = replacement))
            chatBackend(settings, provider).stream(system, turns, onDelta)
        }
        val result = try {
            attempt(s)
        } catch (e: AiException) {
            if (e is ModelNotFoundException || provider != Provider.GROK || s.grokSpicy || grokGuidelinesUnsupported ||
                e.message?.contains("guideline", ignoreCase = true) != true
            ) throw e
            // Groks chat completions tog inte emot guidelines – försök igen utan (och skicka det inte fler gånger).
            grokGuidelinesUnsupported = true
            note = "innehållsbegränsning stöds inte"
            attempt(settings)
        }
        return result.copy(
            text = PromptBuilder.cleanReply(result.text, speaker.name),
            origin = Origin(providerName(provider, s), result.model ?: configuredChatModel(s, provider), note),
        )
    }

    /**
     * xAI:s "guidelines" (Custom Moderation Controls) kan bara göra Grok striktare.
     * Spicy av → be Grok avböja sexuellt innehåll; spicy på → skicka ingen begränsning.
     */
    private fun grokGuidelines(s: AppSettings): Map<String, kotlinx.serialization.json.JsonElement> =
        if (s.grokSpicy || grokGuidelinesUnsupported) emptyMap() else mapOf("guidelines" to GROK_NSFW_DECLINE)

    private fun grok(s: AppSettings): GrokClient {
        require(s.grokApiKey.isNotBlank(), "Ange din Grok-nyckel (xAI) under Inställningar → Grok.")
        return GrokClient(http, s.grokBaseUrl, s.grokApiKey)
    }

    private fun exHuman(s: AppSettings): ExHumanClient {
        require(s.exHumanApiKey.isNotBlank(), "Ange din Ex-Human-nyckel under Inställningar → Ex-Human.")
        return ExHumanClient(http, s.exHumanBaseUrl, s.exHumanApiKey)
    }

    private fun exHumanOptions(
        s: AppSettings,
        imagesInChat: Boolean = s.exHumanImages,
        chat: Chat? = null,
    ) = ExHumanOptions(
        tasks = ExHumanClient.toTasks(PromptBuilder.instructions(s.systemPrompt, chat?.systemPrompt.orEmpty())),
        nsfw = s.exHumanSpicy,
        chatModel = s.exHumanChatModel,
        imageModel = s.exHumanImageModel,
        imageStyle = s.exHumanImageStyle,
        imageUsage = if (imagesInChat) "on_user_request" else "off",
    )

    private suspend fun exHumanReply(
        s: AppSettings, chat: Chat, speaker: Character, onDelta: (String) -> Unit,
    ): ChatResult {
        val client = exHuman(s)
        val all = repo.characters.value
        val (description, context) = PromptBuilder.forExHuman(chat, speaker, all, s.userName, s.characterInteraction)
        // Id per chatt och karaktär så att Ex-Humans långtidsminne inte blandar ihop chattar.
        val bot = ExHumanProfile(
            "${chat.id}:${speaker.id}", speaker.name, description, speaker.appearance,
            pronoun = Gender.exHumanPronoun(speaker.gender),
        )
        val user = ExHumanProfile("${chat.id}:user", s.userName, "", pronoun = Gender.exHumanPronoun(s.userGender))
        val reply = client.respond(bot, user, context, exHumanOptions(s, imagesInChat = s.exHumanImages && chat.allowImages, chat = chat))
        val text = PromptBuilder.cleanReply(reply.text, speaker.name)
        onDelta(text)
        val image = reply.imageBytes?.let { bytes ->
            Generated(
                repo.newMediaFile("jpg").apply { writeBytes(bytes) },
                Origin("Ex-Human", s.exHumanImageModel, if (s.exHumanSpicy) "spicy-läge" else ""),
            )
        }
        return ChatResult(
            text,
            image = image,
            imagePrompt = reply.imagePrompt,
            origin = Origin("Ex-Human", s.exHumanChatModel, if (s.exHumanSpicy) "spicy-läge" else ""),
        )
    }

    /**
     * Reserv när en karaktär säger att den skickar en bild men glömde [BILD: …]-raden:
     * låt chatt-AI:n beskriva bilden utifrån repliken och chatten.
     */
    suspend fun imagePromptFromReply(chat: Chat, speaker: Character, reply: String): String {
        val s = settings
        val provider = chatProviderFor(speaker, s)
        if (provider == Provider.EXHUMAN) return "${PromptBuilder.simpleScene(chat, repo.characters.value)}. ${speaker.name}: $reply"
        val (system, turns) = PromptBuilder.forImageFromReply(chat, speaker, reply, repo.characters.value, s.userName)
        val text = chatBackend(s, provider).stream(system, turns) {}.text.trim()
        return text.ifBlank { reply }
    }

    /**
     * Text-AI för verktyg (t.ex. Slumpa scenario): standard-AI:n, eller – om den är Ex-Human,
     * som bara kan rollspela – den första andra text-AI som har en nyckel.
     */
    fun toolTextProvider(s: AppSettings = settings): String {
        if (s.chatProvider != Provider.EXHUMAN) return s.chatProvider
        return listOf(
            Provider.ANTHROPIC to s.anthropicApiKey, Provider.OPENAI to s.openAiApiKey,
            Provider.GROK to s.grokApiKey, Provider.CUSTOM to s.customBaseUrl,
        ).firstOrNull { it.second.isNotBlank() }?.first
            ?: throw AiException("Slumpa scenario behöver en text-AI (Anthropic, OpenAI, Grok eller Egen AI). Ex-Human kan bara rollspela.")
    }

    /** Skapar ett slumpat scenario: karaktärer, och vid val utseende, relationer, sammanhang och mål. */
    /** Text-AI som kan slumpa scenarier (har nyckel/adress). Ex-Human kan bara rollspela. */
    fun scenarioProviders(s: AppSettings = settings): List<String> = listOf(
        Provider.ANTHROPIC to s.anthropicApiKey, Provider.OPENAI to s.openAiApiKey,
        Provider.GROK to s.grokApiKey, Provider.CUSTOM to s.customBaseUrl,
    ).filter { it.second.isNotBlank() }.map { it.first }

    suspend fun generateScenario(req: ScenarioRequest, provider: String? = null): Scenario {
        val s = settings
        val provider = provider ?: toolTextProvider(s)
        val (system, turns) = Scenario.prompt(req)
        val text = chatBackend(s, provider).stream(system, turns) {}.text
        val scenario = Scenario.parse(text)
        // Det du själv angav vinner alltid (namn, kön, och utseende när AI:n inte ska fylla i).
        return scenario.copy(characters = scenario.characters.take(req.slots.size).mapIndexed { i, c ->
            val slot = req.slots.getOrNull(i) ?: return@mapIndexed c
            c.copy(
                name = slot.name.trim().ifBlank { c.name },
                gender = slot.gender.ifBlank { c.gender },
                appearance = if (!req.fillAppearance) slot.appearance.trim() else c.appearance,
            )
        })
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
        val (base, key) = when (provider) {
            Provider.CUSTOM -> s.customBaseUrl to s.customApiKey
            Provider.GROK -> s.grokBaseUrl to s.grokApiKey
            else -> s.openAiBaseUrl to s.openAiApiKey
        }
        val available = runCatching { listModels(http, base, key) }.getOrDefault(emptyList())
        val replacement = ModelPicker.pick(kind, available, exclude = model)
            ?: throw AiException("${e.message} Välj en annan modell under Inställningar.")
        repo.saveSettings(save(settings, replacement))
        block(replacement) to replacement
    }

    /**
     * Skapar en bild. [identity] är en bild på en person (t.ex. karaktärens porträtt)
     * som Ex-Human använder för att få personen att känns igen.
     */
    suspend fun generateImage(prompt: String, identity: File? = null, references: List<File> = emptyList()): Generated {
        val s = settings
        val refs = (listOfNotNull(identity) + references).filter { it.exists() }.distinct().take(4)
        if (s.imageProvider == Provider.EXHUMAN) {
            val client = exHuman(s)
            val spicy = if (s.exHumanSpicy) "spicy-läge" else ""
            val face = refs.firstOrNull()
            val bytes = withContext(Dispatchers.IO) { face?.readBytes() }
                ?.let { client.generateGalleryImage(it, prompt, exHumanOptions(s)) }
                ?: client.generateAvatar(prompt, s.exHumanSpicy)
            val file = repo.newMediaFile("jpg").apply { writeBytes(bytes) }
            val model = if (face != null) s.exHumanImageModel else "avatar"
            return Generated(file, Origin("Ex-Human", model, listOf(spicy, if (face != null) "med förlaga" else "").filter { it.isNotBlank() }.joinToString(", ")))
        }
        if (s.imageProvider == Provider.GROK) {
            val client = grok(s)
            // Grok tar inga förlagor här – beskrivningen (med utseende) skickas som text.
            val (bytes, model) = withModelFallback(
                Provider.GROK, ModelPicker.Kind.IMAGE, s.grokImageModel, { st, m -> st.copy(grokImageModel = m) },
            ) { m -> client.image(m, prompt) }
            val file = repo.newMediaFile("jpg").apply { writeBytes(bytes) }
            return Generated(file, Origin("Grok", model))
        }
        val configured = model(s.imageProvider, s.imageModel, s.customImageModel, "bilder")
        val client = media(s, s.imageProvider, "Bilder")
        var detail = s.imageSize
        val (bytes, model) = withModelFallback(
            s.imageProvider, ModelPicker.Kind.IMAGE, configured,
            { st, m -> if (s.imageProvider == Provider.CUSTOM) st.copy(customImageModel = m) else st.copy(imageModel = m) },
        ) { m ->
            if (refs.isEmpty()) {
                client.image(m, prompt, s.imageSize)
            } else {
                // Med förlaga via /images/edits; stöder modellen/tjänsten inte det blir det en vanlig bild.
                try {
                    client.imageWithReferences(m, prompt, s.imageSize, refs).also { detail = "med förlaga" }
                } catch (e: ModelNotFoundException) {
                    throw e
                } catch (e: AiException) {
                    client.image(m, prompt, s.imageSize).also { detail = "förlaga stöds inte – utan förlaga" }
                }
            }
        }
        val file = repo.newMediaFile("png").apply { writeBytes(bytes) }
        return Generated(file, Origin(providerName(s.imageProvider, s), model, detail))
    }

    /**
     * Gör en bildprompt redo: tar reda på vilka karaktärer som är med och lägger till hur
     * de ser ut enligt inställningen [AppSettings.imageLikeness].
     */
    /** Vilka karaktärer som är med på en bild (snabbt, utan AI) – för spärren mot dubbletter. */
    fun peopleIn(prompt: String, chat: Chat?, sender: Character?): List<String> {
        val all = repo.characters.value
        val candidates = chat?.participantIds?.mapNotNull { id -> all.firstOrNull { it.id == id } } ?: all
        return PromptBuilder.peopleInImage(prompt, candidates, sender).map { it.id }
    }

    suspend fun prepareImage(
        prompt: String,
        chat: Chat?,
        sender: Character? = null,
        extraPeople: List<Character> = emptyList(),
    ): PreparedImage {
        val s = settings
        val all = repo.characters.value
        val candidates = (chat?.participantIds?.mapNotNull { id -> all.firstOrNull { it.id == id } } ?: all) + extraPeople
        val people = PromptBuilder.peopleInImage(prompt, candidates, sender, extraPeople)
        val described = PromptBuilder.withDescriptions(prompt, people)
        return when (s.imageLikeness) {
            Likeness.LATEST_IMAGE -> {
                val refs = people.mapNotNull { latestImageOf(it, chat) }
                PreparedImage(described, refs, people.map { it.id })
            }
            Likeness.CHAT_AI -> {
                val rewritten = if (people.isNotEmpty() && s.chatProvider != Provider.EXHUMAN) {
                    runCatching { describeWithChatAi(s, prompt, people, chat) }.getOrNull()
                } else null
                PreparedImage(rewritten ?: described, emptyList(), people.map { it.id })
            }
            else -> PreparedImage(described, emptyList(), people.map { it.id })
        }
    }

    /** Senaste bilden där karaktären är med (i chatten, annars i Studio), eller porträttet. */
    private fun latestImageOf(c: Character, chat: Chat?): File? {
        val inChat = chat?.messages?.lastOrNull { m ->
            m.media?.type == MediaType.IMAGE && c.id in m.media.people && File(m.media.path).exists()
        }?.media?.path
        val inStudio = repo.studio.value.firstOrNull { it.media.type == MediaType.IMAGE && c.id in it.media.people }
            ?.media?.path?.takeIf { File(it).exists() }
        return (inChat ?: inStudio ?: c.avatarPath?.takeIf { File(it).exists() })?.let { File(it) }
    }

    /** Låter chatt-AI:n skriva om bildprompten med aktuella beskrivningar av personerna. */
    private suspend fun describeWithChatAi(s: AppSettings, prompt: String, people: List<Character>, chat: Chat?): String? {
        val (system, turns) = PromptBuilder.forLikeness(prompt, people, chat, repo.characters.value, s.userName)
        val text = chatBackend(s, s.chatProvider).stream(system, turns) {}.text.trim()
        return text.takeIf { it.length > 10 }
    }

    /**
     * Skapar en video. Med Ex-Human animeras en bild: [sourceImage] om den finns,
     * annars skapas en bild från beskrivningen först.
     */
    suspend fun generateVideo(
        prompt: String,
        sourceImage: File? = null,
        references: List<File> = emptyList(),
        onProgress: (String) -> Unit,
    ): Generated {
        val s = settings
        if (s.videoProvider == Provider.EXHUMAN) {
            val client = exHuman(s)
            val start = sourceImage?.takeIf { it.exists() } ?: run {
                onProgress("Skapar startbild…")
                generateImage(prompt, references = references).file
            }
            onProgress("Animerar…")
            val image = withContext(Dispatchers.IO) { start.readBytes() }
            val seconds = s.videoSeconds.toIntOrNull() ?: 5
            val bytes = client.animate(image, prompt, s.exHumanAnimationModel, seconds, onProgress)
            val file = repo.newMediaFile("mp4").apply { writeBytes(bytes) }
            return Generated(file, Origin("Ex-Human", s.exHumanAnimationModel, "${if (seconds >= 10) 10 else 5} s"))
        }
        if (s.videoProvider == Provider.GROK) {
            val client = grok(s)
            val (bytes, model) = withModelFallback(
                Provider.GROK, ModelPicker.Kind.VIDEO, s.grokVideoModel, { st, m -> st.copy(grokVideoModel = m) },
            ) { m -> client.video(m, prompt, onProgress) }
            val file = repo.newMediaFile("mp4").apply { writeBytes(bytes) }
            return Generated(file, Origin("Grok", model))
        }
        val configured = model(s.videoProvider, s.videoModel, s.customVideoModel, "video")
        val client = media(s, s.videoProvider, "Video")
        val (bytes, model) = withModelFallback(
            s.videoProvider, ModelPicker.Kind.VIDEO, configured,
            { st, m -> if (s.videoProvider == Provider.CUSTOM) st.copy(customVideoModel = m) else st.copy(videoModel = m) },
        ) { m -> client.video(m, prompt, s.videoSeconds, s.videoSize) { p -> onProgress("Genererar video… $p %") } }
        val file = repo.newMediaFile("mp4").apply { writeBytes(bytes) }
        return Generated(file, Origin(providerName(s.videoProvider, s), model, "${s.videoSeconds} s · ${s.videoSize}"))
    }

    /** Kan karaktärerna skicka bilder (finns en bildtjänst inställd)? */
    fun canGenerateImages(s: AppSettings = settings): Boolean = when (s.imageProvider) {
        Provider.CUSTOM -> s.customBaseUrl.isNotBlank() && s.customImageModel.isNotBlank()
        Provider.EXHUMAN -> s.exHumanApiKey.isNotBlank()
        Provider.GROK -> s.grokApiKey.isNotBlank()
        else -> s.openAiApiKey.isNotBlank()
    }

    /** Modeller som en leverantör erbjuder (för väljaren i Inställningar). */
    suspend fun availableModels(provider: String, s: AppSettings = settings): List<String> = when (provider) {
        Provider.CUSTOM -> listModels(http, s.customBaseUrl, s.customApiKey)
        Provider.GROK -> listModels(http, s.grokBaseUrl, s.grokApiKey)
        else -> listModels(http, s.openAiBaseUrl, s.openAiApiKey)
    }

    suspend fun speak(character: Character?, text: String): Generated {
        val s = settings
        val voice = character?.voice?.takeIf { it.isNotBlank() } ?: defaultVoiceFor(character?.gender, s)
        val model: String
        if (s.ttsProvider == Provider.EXHUMAN) {
            val exVoice = listOf(voice, s.defaultVoice).firstOrNull { it in ExHumanClient.VOICES } ?: "Carolyn"
            val wav = exHuman(s).speech(text, exVoice)
            val file = repo.newMediaFile("wav").apply { writeBytes(wav) }
            return Generated(file, Origin("Ex-Human", "tts/v1", "röst: $exVoice"))
        }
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

    /**
     * Röst när karaktären inte har någon egen: en kvinnlig/manlig röst som passar könet,
     * annars standardrösten från Inställningar.
     */
    private fun defaultVoiceFor(gender: String?, s: AppSettings): String {
        val byGender = when (s.ttsProvider) {
            Provider.EXHUMAN -> mapOf(Gender.FEMALE to "Carolyn", Gender.MALE to "Ethan")
            Provider.OPENAI, Provider.CUSTOM -> mapOf(Gender.FEMALE to "nova", Gender.MALE to "onyx")
            else -> emptyMap() // ElevenLabs: voice-id måste anges av användaren
        }
        return gender?.let { byGender[it] } ?: s.defaultVoice
    }

    private fun require(ok: Boolean, message: String) {
        if (!ok) throw AiException(message)
    }
}

/** En bildprompt med beskrivningar, ev. förlagor och vilka karaktärer som är med. */
data class PreparedImage(val prompt: String, val references: List<File>, val people: List<String>)

/** Grok-policy: avböj sexuellt innehåll (type/category/behavior enligt xAI:s dokumentation). */
val GROK_NSFW_DECLINE = kotlinx.serialization.json.buildJsonArray {
    add(kotlinx.serialization.json.buildJsonObject {
        put("type", "policy"); put("category", "nsfw"); put("behavior", "decline")
    })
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
        interaction: String = Interaction.REACT,
        userGender: String = Gender.UNSPECIFIED,
        /** Systemprompter (gemensam + chattens) som alltid ska följas. */
        instructions: List<String> = emptyList(),
    ): Pair<String, List<Turn>> {
        val others = chat.participantIds.filter { it != speaker.id }
            .mapNotNull { id -> all.firstOrNull { it.id == id } }

        val system = buildString {
            appendLine("Du spelar karaktären ${speaker.name} i en gruppchatt.")
            appendLine()
            appendLine("## Om ${speaker.name}")
            appendLine(speaker.persona.ifBlank { "(Ingen beskrivning – hitta på en trovärdig personlighet.)" })
            if (speaker.gender.isNotBlank()) {
                appendLine("Kön: ${Gender.swedish(speaker.gender)} (använd \"${Gender.pronounSv(speaker.gender)}\" om dig själv i tredje person).")
            }
            if (speaker.appearance.isNotBlank()) appendLine("Utseende: ${speaker.appearance}")
            appendLine()
            appendLine("## Övriga i chatten")
            appendLine("- $userName (människan som skriver i appen${genderNote(userGender)})")
            others.forEach { o ->
                appendLine("- ${o.name}${genderNote(o.gender, leading = " (", trailing = ")")}: ${o.persona.take(300)}")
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
            when (interaction) {
                Interaction.INDEPENDENT ->
                    appendLine("- Svara $userName direkt. Kommentera inte vad de andra karaktärerna just har svarat.")
                Interaction.CONVERSATION -> {
                    appendLine("- Reagera på vad de andra just sagt: håll med, säg emot, fråga dem saker.")
                    appendLine("- Ni får gärna prata med varandra, inte bara med $userName.")
                }
                else -> appendLine("- Du får gärna reagera på vad de andra just har sagt.")
            }
            if (canSendImages) {
                appendLine()
                appendLine("## Skicka bilder (VIKTIGT)")
                appendLine("Du kan skicka riktiga bilder i chatten. När någon ber om en bild, ett foto eller en selfie")
                appendLine("ska du skicka en – skriv din vanliga replik och avsluta med en egen rad exakt så här:")
                appendLine("${ImageTag.EXAMPLE}")
                appendLine("Beskrivningen ska vara på engelska, konkret och visuell (motiv, miljö, ljus, stil).")
                appendLine("Skriv namnet på varje person som är med på bilden (även ditt eget om du är med).")
                appendLine("Högst en bild per replik.")
                if (others.isNotEmpty()) {
                    appendLine("Flera i chatten kan bli ombedda om en bild samtidigt:")
                    appendLine("- Är ni på samma plats: ta med alla som är där på EN bild. Har någon annan redan skickat")
                    appendLine("  en bild där du är med, skicka ingen egen – kommentera deras bild i stället.")
                    appendLine("- Är ni på olika platser: skicka en bild på dig själv där du är.")
                }
                appendLine("Låtsas aldrig skicka en bild med bara ord – använd raden ovan.")
            }
            if (instructions.isNotEmpty()) {
                appendLine()
                appendLine("## Instruktioner från $userName (följ alltid dessa)")
                instructions.forEach { appendLine(it.trim()) }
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

        visibleHistory(chat, speaker, interaction)
            .takeLast(HISTORY_LIMIT)
            .forEach { m ->
                val name = senderName(m, all, userName)
                val own = m.sender == Sender.CHARACTER && m.characterId == speaker.id
                val content = describe(m, all)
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
        // Påminnelse sist när någon nyss bett om en bild – modellen glömmer annars ofta taggen.
        val lastUser = chat.messages.lastOrNull { it.sender == Sender.USER && it.media == null }
        if (canSendImages && lastUser != null && ImageTag.asksForImage(lastUser.text)) {
            add(Role.USER, "(Påminnelse: skickar du en bild ska repliken sluta med raden ${ImageTag.EXAMPLE}. Skriv inte bara att du skickar en.)")
        }
        return system to mergeAdjacent(turns)
    }

    /**
     * Historiken som en karaktär får se. I läget [Interaction.INDEPENDENT] döljs de andra
     * karaktärernas svar efter ditt senaste meddelande, så att alla svarar dig var för sig.
     */
    fun visibleHistory(chat: Chat, speaker: Character, interaction: String): List<Message> {
        val msgs = chat.messages.filter { !it.pending && !it.error && it.sender != Sender.SYSTEM }
        if (interaction != Interaction.INDEPENDENT) return msgs
        val lastUser = msgs.indexOfLast { it.sender == Sender.USER }
        return msgs.filterIndexed { i, m ->
            i <= lastUser || m.sender != Sender.CHARACTER || m.characterId == speaker.id
        }
    }

    /** Beskrivning och historik i Ex-Humans format (turn = "user"/"bot"). */
    fun forExHuman(
        chat: Chat,
        speaker: Character,
        all: List<Character>,
        userName: String,
        interaction: String = Interaction.REACT,
    ): Pair<String, List<ExHumanTurn>> {
        val others = chat.participantIds.filter { it != speaker.id }
            .mapNotNull { id -> all.firstOrNull { it.id == id } }
        val description = buildString {
            append(speaker.persona.ifBlank { "En vänlig karaktär." })
            if (others.isNotEmpty()) {
                append(" Är i en gruppchatt med $userName och ")
                append(others.joinToString(", ") { it.name })
                append(". Andras meddelanden visas som \"[Namn]: text\".")
            }
            if (chat.scenario.isNotBlank()) append(" Scen: ${chat.scenario}")
        }
        val context = visibleHistory(chat, speaker, interaction)
            .mapNotNull { m ->
                val content = describe(m, all).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val own = m.sender == Sender.CHARACTER && m.characterId == speaker.id
                when {
                    own && m.media?.type == MediaType.IMAGE -> ExHumanTurn("bot", m.text.ifBlank { "📷" }, m.media.prompt)
                    own && m.media == null -> ExHumanTurn("bot", content)
                    // Ensam med användaren: skicka texten rakt av.
                    m.sender == Sender.USER && others.isEmpty() -> ExHumanTurn("user", content)
                    else -> ExHumanTurn("user", "[${senderName(m, all, userName)}]: $content")
                }
            }
            .takeLast(ExHumanClient.MAX_CONTEXT)
        return description to context
    }

    private val SELF_WORDS = Regex("""\b(i|me|my|myself|selfie|jag|mig|min|mitt|själv)\b""", RegexOption.IGNORE_CASE)

    /**
     * Vilka karaktärer som är med på bilden: de som nämns vid namn, de som valts
     * uttryckligen, och avsändaren om bilden är på "mig"/en selfie.
     */
    fun peopleInImage(
        prompt: String,
        candidates: List<Character>,
        sender: Character?,
        explicit: List<Character> = emptyList(),
    ): List<Character> {
        val named = candidates.filter { c ->
            c.name.isNotBlank() && Regex("\\b${Regex.escape(c.name)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(prompt)
        }
        val self = listOfNotNull(sender?.takeIf { SELF_WORDS.containsMatchIn(prompt) })
        return (explicit + named + self).distinctBy { it.id }
    }

    /** Lägger till utseendebeskrivningar för personerna på bilden. */
    fun withDescriptions(prompt: String, people: List<Character>): String {
        val looks = people.mapNotNull { c ->
            val look = c.appearance.ifBlank { c.persona.take(200) }
            val who = Gender.english(c.gender)
            when {
                look.isNotBlank() && who.isNotBlank() -> "${c.name} is $who and looks like: $look"
                look.isNotBlank() -> "${c.name} looks like: $look"
                who.isNotBlank() -> "${c.name} is $who"
                else -> null
            }
        }
        return if (looks.isEmpty()) prompt else "$prompt. ${looks.joinToString(". ")}"
    }

    /** Prompt: beskriv bilden som [speaker] just sa att den skickar. */
    fun forImageFromReply(
        chat: Chat,
        speaker: Character,
        reply: String,
        all: List<Character>,
        userName: String,
    ): Pair<String, List<Turn>> {
        val people = chat.participantIds.mapNotNull { id -> all.firstOrNull { it.id == id } }
        val system = buildString {
            appendLine("You write prompts for an image generation AI.")
            appendLine("${speaker.name} just said in a chat that they are sending a picture. Describe that picture.")
            appendLine("Use the chat to decide what is in it. Name every person who is in the picture.")
            appendLine("Answer in English with ONLY the prompt, max 80 words, concrete and visual.")
            appendLine()
            appendLine("People in the chat:")
            people.forEach { c -> appendLine("- ${c.name}: ${c.appearance.ifBlank { c.persona.take(150) }}") }
        }
        val transcript = chat.messages.filter { !it.pending && !it.error }.takeLast(15)
            .joinToString("\n") { "${senderName(it, all, userName)}: ${describe(it, all)}" }
        return system to listOf(Turn(Role.USER, "Chat:\n$transcript\n\n${speaker.name} just wrote: $reply"))
    }

    /** Prompt till chatt-AI:n: skriv om bildprompten med aktuellt utseende för varje person. */
    fun forLikeness(
        prompt: String,
        people: List<Character>,
        chat: Chat?,
        all: List<Character>,
        userName: String,
    ): Pair<String, List<Turn>> {
        val system = buildString {
            appendLine("You write prompts for an image generation AI that does not know the characters.")
            appendLine("Rewrite the image prompt so that every person in it is described visually and concretely")
            appendLine("(face, hair, body, age, clothing, accessories), consistent with their base appearance AND with")
            appendLine("anything that has changed recently in the chat (new clothes, haircut, injuries, location, mood).")
            appendLine("Keep the scene and intent of the original prompt. Do not use the characters' names alone –")
            appendLine("always describe how they look. Answer in English with ONLY the finished prompt, max 120 words.")
            appendLine()
            appendLine("Base appearance:")
            people.forEach { c -> appendLine("- ${c.name}: ${c.appearance.ifBlank { c.persona.take(200) }}") }
        }
        val transcript = chat?.messages.orEmpty()
            .filter { !it.pending && !it.error }
            .takeLast(25)
            .joinToString("\n") { "${senderName(it, all, userName)}: ${describe(it, all)}" }
        return system to listOf(Turn(Role.USER, "Recent chat:\n${transcript.ifBlank { "(empty)" }}\n\nImage prompt to rewrite:\n$prompt"))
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
            .joinToString("\n") { "${senderName(it, all, userName)}: ${describe(it, all)}" }
        return system to listOf(Turn(Role.USER, transcript.ifBlank { "(Ingen konversation ännu.)" }))
    }

    private fun genderNote(g: String, leading: String = ", ", trailing: String = ""): String {
        val sv = Gender.swedish(g)
        return if (sv.isBlank()) "" else "$leading$sv$trailing"
    }

    /** Systemprompterna som ska gälla: den gemensamma och chattens, tomma utelämnas. */
    fun instructions(global: String, chat: String): List<String> =
        listOf(global, chat).map { it.trim() }.filter { it.isNotEmpty() }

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

    private fun describe(m: Message, all: List<Character> = emptyList()): String {
        val media = m.media?.let {
            val kind = if (it.type == MediaType.IMAGE) "bild" else "video"
            val who = it.people.mapNotNull { id -> all.firstOrNull { c -> c.id == id }?.name }
            val withWho = if (who.isNotEmpty()) "; med på bilden: ${who.joinToString(", ")}" else ""
            "(skickade en $kind: ${it.prompt}$withWho)"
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
