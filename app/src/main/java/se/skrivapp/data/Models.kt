package se.skrivapp.data

import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

/** En AI-karaktär som kan delta i chattar. */
@Serializable
data class Character(
    val id: String = newId(),
    val name: String = "",
    /** Personlighet, bakgrund och sätt att prata – blir karaktärens systemprompt. */
    val persona: String = "",
    /** Utseende – används när porträtt och bilder genereras. */
    val appearance: String = "",
    /** Röst: namn på OpenAI-röst (t.ex. "nova") eller ett ElevenLabs voice-id. */
    val voice: String = "",
    val avatarPath: String? = null,
    val colorIndex: Int = 0,
    /** Egen text-AI för karaktären ([Provider]), eller null för appens standard. */
    val chatProvider: String? = null,
    /** Kön, se [Gender]. Tom = inte angivet. */
    val gender: String = "",
)

@Serializable
enum class Sender { USER, CHARACTER, SYSTEM }

@Serializable
enum class MediaType { IMAGE, VIDEO }

@Serializable
data class Media(
    val type: MediaType,
    val path: String,
    val prompt: String = "",
    /** Vilken AI som skapade bilden/videon. */
    val origin: Origin? = null,
    /** Id för karaktärerna som finns med på bilden/videon. */
    val people: List<String> = emptyList(),
    /** Bilden/videon skapas fortfarande i bakgrunden (path är tom tills den är klar). */
    val pending: Boolean = false,
)

/** Uppgift om vilken AI (leverantör och modell) som skapade något. */
@Serializable
data class Origin(
    /** Visningsnamn, t.ex. "Anthropic", "OpenAI", "Ex-Human". */
    val provider: String,
    val model: String = "",
    /** Extra info, t.ex. röst eller "spicy-läge". */
    val detail: String = "",
    val timestamp: Long = System.currentTimeMillis(),
) {
    fun label(): String = listOf(provider, model, detail).filter { it.isNotBlank() }.joinToString(" · ")
}

/** En bild/video i arkivet och var den finns. */
@Serializable
data class ArchiveEntry(
    val media: Media,
    val createdAt: Long,
    /** Chattens namn eller "Studio". */
    val source: String,
    val chatId: String?,
)

/** En bild eller video skapad i Studio. */
@Serializable
data class StudioItem(
    val id: String = newId(),
    val media: Media,
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
data class Message(
    val id: String = newId(),
    val sender: Sender,
    /** Satt när avsändaren är en karaktär. */
    val characterId: String? = null,
    val text: String = "",
    val media: Media? = null,
    /** Inspelad/genererad uppläsning av meddelandet. */
    val audioPath: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val pending: Boolean = false,
    val error: Boolean = false,
    /** Vilken AI som skrev texten. */
    val origin: Origin? = null,
    /** Vilken röst-AI som läste upp meddelandet. */
    val audioOrigin: Origin? = null,
    /** Texten har ändrats för hand efteråt. */
    val edited: Boolean = false,
)

@Serializable
data class Chat(
    val id: String = newId(),
    val title: String = "",
    /** Bakgrund/scen som alla karaktärer får veta. */
    val scenario: String = "",
    /** Alla karaktärer som är med i chatten. */
    val participantIds: List<String> = emptyList(),
    /** De deltagare som just nu svarar (kan slås av/på i chatten). */
    val activeIds: List<String> = participantIds,
    /** Om aktiva karaktärer automatiskt ska svara när du skickar ett meddelande. */
    val autoReply: Boolean = true,
    /** Om karaktärernas svar automatiskt ska läsas upp. */
    val autoSpeak: Boolean = false,
    /** Om karaktärerna får skicka bilder i den här chatten. */
    val allowImages: Boolean = true,
    /** Systemprompt för just den här chatten (gäller alla karaktärer i den). */
    val systemPrompt: String = "",
    val messages: List<Message> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
)

/** Leverantörer som kan väljas för de olika funktionerna. */
/** Kön för karaktärer och för dig. */
object Gender {
    const val FEMALE = "female"
    const val MALE = "male"
    const val UNSPECIFIED = ""

    /** Svenska, för prompten: "kvinna" / "man". */
    fun swedish(g: String) = when (g) { FEMALE -> "kvinna"; MALE -> "man"; else -> "" }
    fun pronounSv(g: String) = when (g) { FEMALE -> "hon"; MALE -> "han"; else -> "" }
    /** Engelska, för bildprompter. */
    fun english(g: String) = when (g) { FEMALE -> "a woman"; MALE -> "a man"; else -> "" }
    /** Ex-Humans pronoun-fält. */
    fun exHumanPronoun(g: String) = when (g) { FEMALE -> "she/her"; MALE -> "he/him"; else -> null }
}

/** Hur karaktärerna (och deras AI) reagerar på varandra i en gruppchatt. */
object Interaction {
    /** Var för sig: svarar bara dig och ser inte de andras svar i samma omgång. */
    const val INDEPENDENT = "independent"
    /** Reagerar: ser och kan kommentera varandras svar. */
    const val REACT = "react"
    /** Pratar med varandra: fortsätter sinsemellan några rundor efter att ha svarat dig. */
    const val CONVERSATION = "conversation"
}

/** Tempo när karaktärerna pratar med varandra: paus före varje replik. */
object Pace {
    const val FAST = "fast"
    const val CALM = "calm"
    const val SLOW = "slow"

    /** Paus i millisekunder, ungefär som tiden det tar att läsa förra meddelandet och fundera. */
    fun delayMillis(pace: String, previousLength: Int): Long {
        val reading = 2_500L + previousLength * 35L
        return when (pace) {
            FAST -> 800L
            SLOW -> (reading * 2).coerceAtMost(25_000L)
            else -> reading.coerceAtMost(12_000L)
        }
    }
}

/** Hur bild-AI:n får veta hur karaktärerna ser ut. */
object Likeness {
    /** Utseendebeskrivningen från karaktärskortet skickas med. */
    const val DESCRIPTION = "description"
    /** Den senaste bilden av karaktären (eller porträttet) används som förlaga. */
    const val LATEST_IMAGE = "latest_image"
    /** Chatt-AI:n skriver en uppdaterad beskrivning utifrån det senaste i chatten. */
    const val CHAT_AI = "chat_ai"
}

object Provider {
    const val ANTHROPIC = "anthropic"
    const val OPENAI = "openai"
    /** "Ospecificerad AI": valfritt API i OpenAI-format. */
    const val CUSTOM = "custom"
    const val EXHUMAN = "exhuman"
    /** Grok (xAI). */
    const val GROK = "grok"
    const val ELEVENLABS = "elevenlabs"
}

@Serializable
data class AppSettings(
    /** Vad karaktärerna kallar dig. */
    val userName: String = "Jag",
    /** Ditt kön, se [Gender]. */
    val userGender: String = "",
    /** Gemensam systemprompt som gäller alla chattar och karaktärer. */
    val systemPrompt: String = "",

    // --- Vilken leverantör som används till vad ---
    val chatProvider: String = Provider.ANTHROPIC,
    val imageProvider: String = Provider.OPENAI,
    val videoProvider: String = Provider.OPENAI,
    val ttsProvider: String = Provider.OPENAI,

    // --- Anthropic ---
    val anthropicApiKey: String = "",
    val anthropicModel: String = "claude-opus-5-5",
    /** low / medium / high / xhigh / max – tom = modellens standard. */
    val anthropicEffort: String = "low",

    // --- OpenAI ---
    val openAiBaseUrl: String = "https://api.openai.com/v1",
    val openAiApiKey: String = "",
    val openAiChatModel: String = "gpt-4.1-mini",
    val imageModel: String = DEFAULT_IMAGE_MODEL,
    val imageSize: String = "1024x1024",
    val videoModel: String = "sora-2",
    val videoSeconds: String = "4",
    val videoSize: String = "720x1280",

    val openAiTtsModel: String = "gpt-4o-mini-tts",

    // --- Ospecificerad AI (valfritt API i OpenAI-format) ---
    val customName: String = "Egen AI",
    val customBaseUrl: String = "",
    val customApiKey: String = "",
    val customChatModel: String = "",
    val customImageModel: String = "",
    val customTtsModel: String = "",
    val customVideoModel: String = "",

    // --- Grok (xAI) ---
    val grokApiKey: String = "",
    val grokBaseUrl: String = "https://api.x.ai/v1",
    val grokChatModel: String = "grok-4.7",
    val grokImageModel: String = "grok-imagine-image",
    val grokVideoModel: String = "grok-imagine-video-1.5",
    /**
     * Spicy-läge (18+) för Groks chatt. Av = appen ber Grok avböja sexuellt innehåll
     * (guidelines: nsfw → decline). På = ingen sådan begränsning skickas.
     */
    val grokSpicy: Boolean = false,

    // --- Ex-Human ---
    val exHumanApiKey: String = "",
    val exHumanBaseUrl: String = "https://api.exh.ai",
    /** Låt Ex-Human-karaktärer skicka bilder i sina svar (om API:t returnerar det). */
    val exHumanImages: Boolean = true,
    /** Spicy-läge (18+): allow_nsfw i chatt och bilder hos Ex-Human. */
    val exHumanSpicy: Boolean = false,
    /** Textmodell: "roleplay" eller "realistic_chat". */
    val exHumanChatModel: String = "roleplay",
    /** Bildmodell: "persona-2" eller "persona-3". */
    val exHumanImageModel: String = "persona-2",
    /** Bildstil: "realistic", "anime" eller tomt för automatiskt. */
    val exHumanImageStyle: String = "",
    /** Videomodell (animering): "aura" (480p) eller "aura_pro" (720p). */
    val exHumanAnimationModel: String = "aura",

    // --- ElevenLabs ---
    val elevenLabsApiKey: String = "",
    val elevenLabsModel: String = "eleven_multilingual_v2",
    /** Röst som används om karaktären saknar egen röst. */
    val defaultVoice: String = "alloy",

    // --- Uppdateringar ---
    /** GitHub-token med läsrätt till repot (behövs eftersom repot är privat). */
    val githubToken: String = "",

    // --- Utseende ---
    /** Om deltagarraden under chattrubriken är utfälld. */
    val chatHeaderExpanded: Boolean = true,

    // --- Bilder av karaktärer ---
    /** Hur bild-AI:n får veta hur karaktärerna ser ut, se [Likeness]. */
    val imageLikeness: String = Likeness.DESCRIPTION,

    // --- Hur karaktärerna förhåller sig till varandra ---
    /** Se [Interaction]. */
    val characterInteraction: String = Interaction.REACT,
    /** Antal extra rundor där karaktärerna pratar med varandra (läge [Interaction.CONVERSATION]). */
    val conversationRounds: Int = 1,
    /** Läget innan "Pratar med varandra" slogs på, så att knappen i chatten kan slå av till det igen. */
    val interactionBeforeConversation: String = Interaction.REACT,
    /** Tempo när karaktärerna pratar med varandra, se [Pace]. */
    val conversationPace: String = Pace.CALM,
)

const val DEFAULT_IMAGE_MODEL = "gpt-image-2.5-flare"

/** Modeller som pensionerats hos OpenAI och byts ut automatiskt vid start. */
val RETIRED_MODELS = mapOf("gpt-image-1" to DEFAULT_IMAGE_MODEL, "dall-e-2" to DEFAULT_IMAGE_MODEL, "dall-e-3" to DEFAULT_IMAGE_MODEL)


val OPENAI_VOICES = listOf(
    "alloy", "ash", "ballad", "coral", "echo", "fable", "nova", "onyx", "sage", "shimmer", "verse",
)

val CLAUDE_MODELS = listOf(
    "claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5", "claude-fable-5-2",
)
