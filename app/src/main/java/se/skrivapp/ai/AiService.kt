package se.skrivapp.ai

import okhttp3.OkHttpClient
import se.skrivapp.data.AppSettings
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.ChatProvider
import se.skrivapp.data.MediaType
import se.skrivapp.data.Message
import se.skrivapp.data.Repository
import se.skrivapp.data.Sender
import se.skrivapp.data.TtsProvider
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

    // ------------------------------------------------------------------ text

    private fun chatBackend(s: AppSettings = settings): ChatBackend = when (s.chatProvider) {
        ChatProvider.OPENAI -> {
            requireKey(s.openAiApiKey.isNotBlank() || !s.openAiBaseUrl.contains("api.openai.com"),
                "Ange en API-nyckel för det OpenAI-kompatibla API:t i Inställningar.")
            OpenAiCompatibleBackend(http, s.openAiBaseUrl, s.openAiApiKey, s.openAiChatModel)
        }
        else -> {
            requireKey(s.anthropicApiKey.isNotBlank(), "Ange din Anthropic API-nyckel i Inställningar.")
            AnthropicBackend(AnthropicBackend.client(s.anthropicApiKey), s.anthropicModel, s.anthropicEffort)
        }
    }

    /** Låter [speaker] skriva nästa replik i [chat]. */
    suspend fun reply(chat: Chat, speaker: Character, onDelta: (String) -> Unit): ChatResult {
        val (system, turns) = PromptBuilder.forCharacter(chat, speaker, repo.characters.value, settings.userName)
        val result = chatBackend().stream(system, turns, onDelta)
        return result.copy(text = PromptBuilder.cleanReply(result.text, speaker.name))
    }

    /** Ber textmodellen skriva en bild-/videoprompt som beskriver den aktuella scenen. */
    suspend fun scenePrompt(chat: Chat, forVideo: Boolean): String {
        val (system, turns) = PromptBuilder.forScene(chat, repo.characters.value, settings.userName, forVideo)
        val text = chatBackend().stream(system, turns) {}.text.trim()
        if (text.isBlank()) throw AiException("Kunde inte skapa en beskrivning av scenen.")
        return text
    }

    // ------------------------------------------------------------------ media

    private fun media(s: AppSettings = settings): OpenAiMediaClient {
        requireKey(s.openAiApiKey.isNotBlank(), "Bild, röst och video kräver en OpenAI-kompatibel API-nyckel i Inställningar.")
        return OpenAiMediaClient(http, s.openAiBaseUrl, s.openAiApiKey)
    }

    suspend fun generateImage(prompt: String): File {
        val s = settings
        val bytes = media(s).image(s.imageModel, prompt, s.imageSize)
        return repo.newMediaFile("png").apply { writeBytes(bytes) }
    }

    suspend fun generateVideo(prompt: String, onProgress: (Int) -> Unit): File {
        val s = settings
        val bytes = media(s).video(s.videoModel, prompt, s.videoSeconds, s.videoSize, onProgress)
        return repo.newMediaFile("mp4").apply { writeBytes(bytes) }
    }

    suspend fun speak(character: Character?, text: String): File {
        val s = settings
        val voice = character?.voice?.takeIf { it.isNotBlank() } ?: s.defaultVoice
        val bytes = when (s.ttsProvider) {
            TtsProvider.ELEVENLABS -> {
                requireKey(s.elevenLabsApiKey.isNotBlank(), "Ange din ElevenLabs API-nyckel i Inställningar.")
                ElevenLabsClient(http, s.elevenLabsApiKey).speech(voice, s.elevenLabsModel, text)
            }
            else -> media(s).speech(s.openAiTtsModel, voice, text)
        }
        return repo.newMediaFile("mp3").apply { writeBytes(bytes) }
    }

    private fun requireKey(ok: Boolean, message: String) {
        if (!ok) throw AiException(message)
    }
}

/** Bygger prompter så att varje karaktär ser gruppchatten ur sitt eget perspektiv. */
object PromptBuilder {

    private const val HISTORY_LIMIT = 80

    fun forCharacter(
        chat: Chat,
        speaker: Character,
        all: List<Character>,
        userName: String,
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
                if (own && m.media == null) add(Role.ASSISTANT, content)
                else add(Role.USER, "[$name]: $content")
            }

        if (turns.isEmpty() || turns.first().role == Role.ASSISTANT) {
            turns.add(0, Turn(Role.USER, "(Konversationen börjar.)"))
        }
        if (turns.last().role == Role.ASSISTANT) {
            add(Role.USER, "(Fortsätt konversationen som ${speaker.name}.)")
        }
        return system to mergeAdjacent(turns)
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
