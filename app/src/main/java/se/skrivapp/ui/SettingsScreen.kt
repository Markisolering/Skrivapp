package se.skrivapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import se.skrivapp.data.Interaction
import se.skrivapp.data.Likeness
import se.skrivapp.data.Pace
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import se.skrivapp.BuildConfig
import se.skrivapp.data.AppSettings
import se.skrivapp.data.CLAUDE_MODELS
import se.skrivapp.ai.ExHumanClient
import se.skrivapp.data.OPENAI_VOICES
import se.skrivapp.data.Provider
import se.skrivapp.ui.theme.Glass

private val TABS = listOf("Allmänt", "OpenAI", "Anthropic", "Grok", "Egen AI", "Ex-Human")

@Composable
fun SettingsScreen(back: () -> Unit) {
    val application = app()
    val repo = application.repo
    // Läser direkt från de sparade inställningarna, så att ändringar från chatten syns här (och tvärtom).
    val s by repo.settings.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showUpdate by remember { mutableStateOf(false) }
    val update by application.updater.available.collectAsState()
    // Varje ändring sparas direkt – oavsett om man lämnar med "Klar", pilen eller telefonens bakåtknapp.
    val set: (AppSettings) -> Unit = { repo.saveSettings(it) }

    GlassScaffold(
        title = "Inställningar",
        onBack = back,
        subtitle = "Ändringar sparas direkt",
        actions = { GlassButton("Klar", onClick = back, prominent = true) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            GlassTabs(TABS, tab, { tab = it })
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                when (tab) {
                    0 -> GeneralTab(s, set, hasUpdate = update != null) { showUpdate = true }
                    1 -> OpenAiTab(s, set)
                    2 -> AnthropicTab(s, set)
                    3 -> GrokTab(s, set)
                    4 -> CustomTab(s, set)
                    5 -> ExHumanTab(s, set)
                }
                Text(
                    "Nycklarna sparas bara lokalt i appen och skickas endast till respektive leverantör.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Glass.colors.secondaryText,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showUpdate) UpdateDialog(onDismiss = { showUpdate = false }, openSettings = { showUpdate = false })
}

// ---------------------------------------------------------------------------- Allmänt

@Composable
private fun GeneralTab(s: AppSettings, set: (AppSettings) -> Unit, hasUpdate: Boolean, onUpdate: () -> Unit) {
    GlassSection("Du", footer = "Karaktärerna får veta ditt kön så att de pratar om dig på rätt sätt.") {
        FieldRow("Ditt namn i chattar", s.userName) { set(s.copy(userName = it)) }
        GenderPicker(s.userGender) { set(s.copy(userGender = it)) }
    }

    GlassSection(
        "Systemprompt",
        footer = "Instruktioner som alla karaktärer i alla chattar följer – oavsett vilken AI de använder. " +
            "Varje chatt kan dessutom ha en egen systemprompt (⋯-menyn i chatten). " +
            "Karaktärens personlighet är dess egen systemprompt.",
    ) {
        GlassTextField(
            value = s.systemPrompt, onValueChange = { set(s.copy(systemPrompt = it)) },
            label = "Gäller alla chattar",
            placeholder = "T.ex. \"Svara alltid på svenska. Håll svaren korta och lekfulla.\"",
            singleLine = false, minLines = 3, maxLines = 12,
            modifier = Modifier.padding(vertical = 8.dp),
        )
    }

    GlassSection("Vem gör vad", footer = "Nycklar och modeller ställer du in under respektive flik.") {
        ProviderRow(
            "Text (standard)", s.chatProvider,
            listOf(Provider.ANTHROPIC to "Anthropic", Provider.OPENAI to "OpenAI", Provider.GROK to "Grok", Provider.CUSTOM to s.customName, Provider.EXHUMAN to "Ex-Human"),
        ) { set(s.copy(chatProvider = it)) }
        Hairline()
        ProviderRow("Bild", s.imageProvider, listOf(Provider.OPENAI to "OpenAI", Provider.GROK to "Grok", Provider.CUSTOM to s.customName, Provider.EXHUMAN to "Ex-Human")) {
            set(s.copy(imageProvider = it))
        }
        Hairline()
        ProviderRow("Video", s.videoProvider, listOf(Provider.OPENAI to "OpenAI", Provider.GROK to "Grok", Provider.CUSTOM to s.customName, Provider.EXHUMAN to "Ex-Human")) {
            set(s.copy(videoProvider = it))
        }
        Hairline()
        ProviderRow(
            "Röst", s.ttsProvider,
            listOf(Provider.OPENAI to "OpenAI", Provider.ELEVENLABS to "ElevenLabs", Provider.CUSTOM to s.customName, Provider.EXHUMAN to "Ex-Human"),
        ) { set(s.copy(ttsProvider = it)) }
    }

    CharacterAiSection(s)

    GlassSection(
        "Reagerar karaktärerna på varandra?",
        footer = "Gäller alla gruppchattar, även när karaktärerna använder olika AI.",
    ) {
        LikenessOption(
            s.characterInteraction == Interaction.INDEPENDENT, "Var för sig",
            "Var och en svarar bara dig och ser inte de andras svar i samma omgång.",
        ) { set(s.copy(characterInteraction = Interaction.INDEPENDENT)) }
        Hairline()
        LikenessOption(
            s.characterInteraction == Interaction.REACT, "Reagerar (standard)",
            "De ser varandras svar och kan kommentera dem.",
        ) { set(s.copy(characterInteraction = Interaction.REACT)) }
        Hairline()
        LikenessOption(
            s.characterInteraction == Interaction.CONVERSATION, "Pratar med varandra",
            "Efter att ha svarat dig fortsätter de prata sinsemellan några rundor. Gäller inte när du " +
                "tilltalar någon vid namn. Tryck Stoppa för att avbryta.",
        ) {
            if (s.characterInteraction != Interaction.CONVERSATION) {
                set(s.copy(characterInteraction = Interaction.CONVERSATION, interactionBeforeConversation = s.characterInteraction))
            }
        }
        if (s.characterInteraction == Interaction.CONVERSATION) {
            Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Extra rundor", style = MaterialTheme.typography.titleSmall, color = Glass.colors.text)
                GlassSegmented(
                    listOf("1" to "1", "2" to "2", "3" to "3"), s.conversationRounds.toString(),
                    { set(s.copy(conversationRounds = it.toInt())) },
                )
                Text("Tempo", style = MaterialTheme.typography.titleSmall, color = Glass.colors.text,
                    modifier = Modifier.padding(top = 8.dp))
                GlassSegmented(
                    listOf(Pace.FAST to "Snabbt", Pace.CALM to "Lugnt", Pace.SLOW to "Långsamt"), s.conversationPace,
                    { set(s.copy(conversationPace = it)) },
                )
                Text(
                    "Pausen före varje replik beror på hur långt det förra meddelandet var – som om de läste och funderade. " +
                        "Starta och stoppa samtalet med knappen överst i chatten.",
                    style = MaterialTheme.typography.bodySmall, color = Glass.colors.secondaryText,
                )
            }
        }
    }

    GlassSection(
        "Hur bild-AI:n vet hur karaktärerna ser ut",
        footer = "Gäller bilder och video med karaktärer – i chatten och i Studio. Karaktärer räknas som med på " +
            "bilden när de nämns vid namn, väljs i Studio eller skickar en bild på sig själva.",
    ) {
        LikenessOption(
            s.imageLikeness == Likeness.DESCRIPTION, "Beskrivningen (standard)",
            "Utseendet från karaktärskortet skickas med i bildbeskrivningen.",
        ) { set(s.copy(imageLikeness = Likeness.DESCRIPTION)) }
        Hairline()
        LikenessOption(
            s.imageLikeness == Likeness.LATEST_IMAGE, "Senaste bilden",
            "Den senaste bilden där karaktären är med (annars porträttet) används som förlaga, så att den ser " +
                "likadan ut som förra gången – även om bilden gjordes av en annan AI.",
        ) { set(s.copy(imageLikeness = Likeness.LATEST_IMAGE)) }
        Hairline()
        LikenessOption(
            s.imageLikeness == Likeness.CHAT_AI, "Chatt-AI:n beskriver",
            "Chatt-AI:n läser det senaste i chatten och skriver en uppdaterad beskrivning (kläder, frisyr, plats …) " +
                "som skickas till bild-AI:n. Bra när du använder olika AI för text och bild.",
        ) { set(s.copy(imageLikeness = Likeness.CHAT_AI)) }
    }

    if (s.ttsProvider == Provider.ELEVENLABS) {
        GlassSection("ElevenLabs") {
            FieldRow("API-nyckel", s.elevenLabsApiKey, secret = true) { set(s.copy(elevenLabsApiKey = it)) }
            FieldRow("Modell", s.elevenLabsModel) { set(s.copy(elevenLabsModel = it)) }
            FieldRow("Standardröst (voice-id)", s.defaultVoice) { set(s.copy(defaultVoice = it)) }
        }
    } else {
        GlassSection("Röst") {
            val voices = if (s.ttsProvider == Provider.EXHUMAN) ExHumanClient.VOICES else OPENAI_VOICES
            ChoiceRow("Standardröst", s.defaultVoice, voices) { set(s.copy(defaultVoice = it)) }
        }
    }

    GlassSection(
        "Uppdateringar",
        footer = "Nya versioner hämtas från ${BuildConfig.UPDATE_REPO} på GitHub. Ingen token behövs så länge " +
            "repot är publikt. Är repot privat: skapa en Fine-grained token med Contents: Read-only.",
    ) {
        FieldRow("GitHub-token (valfri)", s.githubToken, secret = true) { set(s.copy(githubToken = it.trim())) }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge, color = Glass.colors.text)
                if (hasUpdate) {
                    Text("En ny version finns", style = MaterialTheme.typography.bodySmall, color = Glass.colors.accent)
                }
            }
            GlassButton("Uppdatera appen", onClick = onUpdate, prominent = hasUpdate, icon = Icons.Default.SystemUpdate)
        }
    }
}

// ---------------------------------------------------------------------------- OpenAI

@Composable
private fun OpenAiTab(s: AppSettings, set: (AppSettings) -> Unit) {
    GlassSection("Konto", footer = "Bas-URL kan bytas till en annan tjänst med samma format, t.ex. OpenRouter.") {
        FieldRow("API-nyckel", s.openAiApiKey, secret = true) { set(s.copy(openAiApiKey = it.trim())) }
        FieldRow("Bas-URL", s.openAiBaseUrl, type = KeyboardType.Uri) { set(s.copy(openAiBaseUrl = it.trim())) }
    }
    ModelsSection(Provider.OPENAI, s, s.openAiChatModel, s.imageModel, s.openAiTtsModel, s.videoModel,
        onChat = { set(s.copy(openAiChatModel = it)) }, onImage = { set(s.copy(imageModel = it)) },
        onTts = { set(s.copy(openAiTtsModel = it)) }, onVideo = { set(s.copy(videoModel = it)) })
    MediaFormatSection(s, set)
}

@Composable
private fun MediaFormatSection(s: AppSettings, set: (AppSettings) -> Unit) {
    GlassSection("Format för bild och video") {
        ChoiceRow("Bildstorlek", s.imageSize, listOf("1024x1024", "1024x1536", "1536x1024", "auto")) { set(s.copy(imageSize = it)) }
        ChoiceRow("Videolängd (sekunder)", s.videoSeconds, listOf("4", "8", "12")) { set(s.copy(videoSeconds = it)) }
        ChoiceRow("Videoformat", s.videoSize, listOf("720x1280", "1280x720", "1024x1792", "1792x1024")) { set(s.copy(videoSize = it)) }
    }
}

// ---------------------------------------------------------------------------- Anthropic

@Composable
private fun AnthropicTab(s: AppSettings, set: (AppSettings) -> Unit) {
    GlassSection("Konto", footer = "Skapa en nyckel på console.anthropic.com. Anthropic används för text.") {
        FieldRow("API-nyckel", s.anthropicApiKey, secret = true) { set(s.copy(anthropicApiKey = it.trim())) }
    }
    GlassSection("Modell", footer = "Effort styr hur mycket modellen tänker. \"low\" ger snabbast och billigast svar – oftast lagom för chatt.") {
        ChoiceRow("Modell", s.anthropicModel, CLAUDE_MODELS) { set(s.copy(anthropicModel = it)) }
        ChoiceRow("Effort", s.anthropicEffort, listOf("low", "medium", "high", "xhigh", "max")) { set(s.copy(anthropicEffort = it)) }
    }
}

// ---------------------------------------------------------------------------- Grok

@Composable
private fun GrokTab(s: AppSettings, set: (AppSettings) -> Unit) {
    GlassSection(
        "Grok (xAI)",
        footer = "Skapa en nyckel på console.x.ai. Grok kan användas för text, bild och video – välj under " +
            "Allmänt eller per karaktär. Grok byter ofta modellnamn: finns en modell inte längre väljer appen " +
            "automatiskt en tillgänglig, eller tryck Hämta mina modeller.",
    ) {
        FieldRow("API-nyckel", s.grokApiKey, secret = true) { set(s.copy(grokApiKey = it.trim())) }
        FieldRow("Bas-URL", s.grokBaseUrl, type = KeyboardType.Uri) { set(s.copy(grokBaseUrl = it.trim())) }
    }
    GrokModelsSection(s, set)

    var confirmAge by remember { mutableStateOf(false) }
    GlassSection(
        "Spicy-läge",
        footer = "Gäller Groks chatt. Av: appen ber Grok avböja sexuellt innehåll (xAI:s guidelines, nsfw → decline). " +
            "På: ingen sådan begränsning skickas och Grok följer sina vanliga regler. Grok-bilder och video " +
            "granskas alltid av xAI:s eget filter, oavsett inställning.",
    ) {
        GlassToggleRow(
            "Spicy-läge (18+)", s.grokSpicy,
            { on -> if (on) confirmAge = true else set(s.copy(grokSpicy = false)) },
            help = "Tar bort appens begäran om att Grok ska undvika vuxet innehåll i chatten.",
        )
    }
    if (confirmAge) {
        GlassAlertDialog(
            onDismissRequest = { confirmAge = false },
            title = { Text("Är du över 18 år?") },
            text = { Text("Spicy-läget kan ge innehåll som bara passar vuxna. Slå bara på det om du är 18 år eller äldre.") },
            confirmButton = {
                GlassTextButton(onClick = { set(s.copy(grokSpicy = true)); confirmAge = false }) { Text("Jag är över 18") }
            },
            dismissButton = { GlassTextButton(onClick = { confirmAge = false }) { Text("Avbryt") } },
        )
    }
}

/** Modellfält för Grok (text, bild, video) med "Hämta mina modeller". */
@Composable
private fun GrokModelsSection(s: AppSettings, set: (AppSettings) -> Unit) {
    val ai = app().ai
    val scope = rememberCoroutineScope()
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    val isImage: (String) -> Boolean = { "image" in it }
    val isVideo: (String) -> Boolean = { "video" in it }
    GlassSection("Modeller", footer = status ?: "Tryck \"Hämta mina modeller\" för att välja bland dina Grok-modeller.") {
        ChoiceRow("Chatt", s.grokChatModel, models.filterNot { isImage(it) || isVideo(it) }) { set(s.copy(grokChatModel = it)) }
        ChoiceRow("Bild", s.grokImageModel, models.filter(isImage)) { set(s.copy(grokImageModel = it)) }
        ChoiceRow("Video", s.grokVideoModel, models.filter(isVideo)) { set(s.copy(grokVideoModel = it)) }
        Box(Modifier.padding(vertical = 10.dp)) {
            GlassButton("Hämta mina modeller", onClick = {
                status = "Hämtar…"
                scope.launch {
                    status = runCatching { ai.availableModels(Provider.GROK, s) }.fold(
                        { models = it; "Hittade ${it.size} modeller. Tryck på pilen vid ett fält för att välja." },
                        { "Kunde inte hämta modeller: ${it.message}" },
                    )
                }
            })
        }
    }
}

// ---------------------------------------------------------------------------- Egen AI

@Composable
private fun CustomTab(s: AppSettings, set: (AppSettings) -> Unit) {
    GlassSection(
        "Ospecificerad AI",
        footer = "Valfri tjänst med OpenAI-kompatibelt API, t.ex. OpenRouter, Groq, Mistral, Together, " +
            "DeepSeek, LM Studio eller Ollama. Lämna modellfält tomma för det tjänsten inte kan.",
    ) {
        FieldRow("Namn (visas i appen)", s.customName) { set(s.copy(customName = it)) }
        FieldRow("Bas-URL", s.customBaseUrl, placeholder = "https://…/v1", type = KeyboardType.Uri) {
            set(s.copy(customBaseUrl = it.trim()))
        }
        FieldRow("API-nyckel", s.customApiKey, secret = true) { set(s.copy(customApiKey = it.trim())) }
    }
    ModelsSection(Provider.CUSTOM, s, s.customChatModel, s.customImageModel, s.customTtsModel, s.customVideoModel,
        onChat = { set(s.copy(customChatModel = it)) }, onImage = { set(s.copy(customImageModel = it)) },
        onTts = { set(s.copy(customTtsModel = it)) }, onVideo = { set(s.copy(customVideoModel = it)) })
    MediaFormatSection(s, set)
}

// ---------------------------------------------------------------------------- Ex-Human

@Composable
private fun ExHumanTab(s: AppSettings, set: (AppSettings) -> Unit) {
    GlassSection(
        "Konto",
        footer = "Ex-Human (exh.ai) är gjort för AI-karaktärer. Skapa en nyckel på admin.exh.ai. " +
            "Välj Ex-Human för text, bild, video eller röst under Allmänt.",
    ) {
        FieldRow("API-nyckel", s.exHumanApiKey, secret = true) { set(s.copy(exHumanApiKey = it.trim())) }
        FieldRow("Bas-URL", s.exHumanBaseUrl, type = KeyboardType.Uri) { set(s.copy(exHumanBaseUrl = it.trim())) }
    }
    GlassSection(
        "Chatt",
        footer = "roleplay är Ex-Humans mest engagerande modell; realistic_chat svarar mer som en riktig person.",
    ) {
        ChoiceRow("Textmodell", s.exHumanChatModel, ExHumanClient.TEXT_MODELS) { set(s.copy(exHumanChatModel = it)) }
        GlassToggleRow(
            "Bilder i chatten", s.exHumanImages, { set(s.copy(exHumanImages = it)) },
            help = "Karaktärerna skickar en bild när du ber om det.",
        )
    }
    GlassSection(
        "Bild och video",
        footer = "Har karaktären ett porträtt används det så att personen på bilden liknar karaktären. " +
            "Video görs genom att en bild animeras (med ljud): finns ingen bild skapas en först.",
    ) {
        ChoiceRow("Bildmodell", s.exHumanImageModel, ExHumanClient.IMAGE_MODELS) { set(s.copy(exHumanImageModel = it)) }
        ChoiceRow("Bildstil (tomt = automatiskt)", s.exHumanImageStyle, ExHumanClient.IMAGE_STYLES.filter { it.isNotBlank() }) {
            set(s.copy(exHumanImageStyle = it))
        }
        ChoiceRow("Videomodell", s.exHumanAnimationModel, ExHumanClient.ANIMATION_MODELS) { set(s.copy(exHumanAnimationModel = it)) }
        ChoiceRow("Videolängd (sekunder)", if ((s.videoSeconds.toIntOrNull() ?: 5) >= 10) "10" else "5", listOf("5", "10")) {
            set(s.copy(videoSeconds = it))
        }
    }

    var confirmAge by remember { mutableStateOf(false) }
    GlassSection(
        "Spicy-läge",
        footer = "Styr Ex-Humans allow_nsfw för chatt och bilder. När läget är av ber appen uttryckligen Ex-Human " +
            "att filtrera vuxet innehåll. Vad som faktiskt tillåts styrs av Ex-Human och ditt konto.",
    ) {
        GlassToggleRow(
            "Spicy-läge (18+)", s.exHumanSpicy,
            { on -> if (on) confirmAge = true else set(s.copy(exHumanSpicy = false)) },
            help = "Tillåter vuxet innehåll i text och bilder från Ex-Human.",
        )
    }

    if (confirmAge) {
        GlassAlertDialog(
            onDismissRequest = { confirmAge = false },
            title = { Text("Är du över 18 år?") },
            text = { Text("Spicy-läget kan ge innehåll som bara passar vuxna. Slå bara på det om du är 18 år eller äldre.") },
            confirmButton = {
                GlassTextButton(onClick = { set(s.copy(exHumanSpicy = true)); confirmAge = false }) { Text("Jag är över 18") }
            },
            dismissButton = { GlassTextButton(onClick = { confirmAge = false }) { Text("Avbryt") } },
        )
    }
}

// ---------------------------------------------------------------------------- byggstenar

/** Lista över karaktärerna och vilken text-AI var och en använder – kan ändras direkt. */
@Composable
private fun CharacterAiSection(s: AppSettings) {
    val application = app()
    val characters by application.repo.characters.collectAsState()
    val g = Glass.colors
    val default = application.ai.providerName(s.chatProvider, s)
    val options = listOf(
        null to "Standard ($default)",
        Provider.ANTHROPIC to "Anthropic",
        Provider.OPENAI to "OpenAI",
        Provider.CUSTOM to s.customName,
        Provider.GROK to "Grok",
        Provider.EXHUMAN to "Ex-Human",
    )
    val custom = characters.filter { it.chatProvider != null }
    GlassSection(
        "Karaktärernas text-AI",
        footer = if (custom.isEmpty()) {
            "Alla karaktärer använder standard ($default). Tryck på en karaktär för att ge den en egen AI."
        } else {
            custom.joinToString(", ") { "${it.name} → ${application.ai.providerName(it.chatProvider!!, s)}" } +
                ". Övriga använder standard ($default)."
        },
    ) {
        characters.forEachIndexed { i, c ->
            if (i > 0) Hairline()
            var open by remember { mutableStateOf(false) }
            Box {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { open = true }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(c, 32.dp)
                    Text(c.name, style = MaterialTheme.typography.bodyLarge, color = g.text,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                    val own = c.chatProvider != null
                    Text(
                        if (own) application.ai.providerName(c.chatProvider!!, s) else "Standard",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (own) g.accent else g.secondaryText,
                    )
                    Icon(Icons.Default.ArrowDropDown, null, tint = g.secondaryText)
                }
                GlassMenu(expanded = open, onDismissRequest = { open = false }) {
                    options.forEach { (key, label) ->
                        DropdownMenuItem(
                            text = { Text((if (c.chatProvider == key) "✓ " else "    ") + label) },
                            onClick = { application.repo.upsertCharacter(c.copy(chatProvider = key)); open = false },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LikenessOption(selected: Boolean, title: String, help: String, onClick: () -> Unit) {
    val g = Glass.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = g.text)
            Text(help, style = MaterialTheme.typography.bodySmall, color = g.secondaryText)
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (selected) g.accent else Color.Transparent)
                .border(1.5.dp, if (selected) g.accent else g.secondaryText.copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
    }
}

/** Modellfält med knapp som hämtar de modeller kontot har tillgång till. */
@Composable
private fun ModelsSection(
    provider: String,
    s: AppSettings,
    chat: String, image: String, tts: String, video: String,
    onChat: (String) -> Unit, onImage: (String) -> Unit, onTts: (String) -> Unit, onVideo: (String) -> Unit,
) {
    val ai = app().ai
    val scope = rememberCoroutineScope()
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    val isImage: (String) -> Boolean = { "image" in it || "dall-e" in it }
    val isTts: (String) -> Boolean = { "tts" in it }
    val isVideo: (String) -> Boolean = { "sora" in it || "video" in it }
    GlassSection(
        "Modeller",
        footer = status ?: "Tryck \"Hämta mina modeller\" för att välja bland de modeller din nyckel har tillgång till.",
    ) {
        ChoiceRow("Chatt", chat, models.filterNot { isImage(it) || isTts(it) || isVideo(it) || "embedding" in it || "whisper" in it || "moderation" in it }, onChat)
        ChoiceRow("Bild", image, models.filter(isImage), onImage)
        ChoiceRow("Röst", tts, models.filter(isTts), onTts)
        ChoiceRow("Video", video, models.filter(isVideo), onVideo)
        Box(Modifier.padding(vertical = 10.dp)) {
            GlassButton("Hämta mina modeller", onClick = {
                status = "Hämtar…"
                scope.launch {
                    status = runCatching { ai.availableModels(provider, s) }.fold(
                        { models = it; "Hittade ${it.size} modeller. Tryck på pilen vid ett fält för att välja." },
                        { "Kunde inte hämta modeller: ${it.message}" },
                    )
                }
            })
        }
    }
}

@Composable
private fun FieldRow(
    label: String,
    value: String,
    secret: Boolean = false,
    placeholder: String? = null,
    type: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    GlassTextField(
        value = value, onValueChange = onChange, label = label, placeholder = placeholder,
        secret = secret, keyboardOptions = KeyboardOptions(keyboardType = type),
        modifier = Modifier.padding(vertical = 8.dp),
    )
}

/** Textfält med förslag – välj i listan eller skriv eget. */
@Composable
private fun ChoiceRow(label: String, value: String, options: List<String>, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        GlassTextField(
            value = value, onValueChange = onChange, label = label,
            modifier = Modifier.padding(vertical = 8.dp),
            trailing = if (options.isNotEmpty()) {
                { GlassIconButtonPlain(Icons.Default.ArrowDropDown, "Välj") { open = true } }
            } else null,
        )
        GlassMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onChange(o); open = false }) }
        }
    }
}

@Composable
private fun ProviderRow(label: String, selected: String, options: List<Pair<String, String>>, onSelect: (String) -> Unit) {
    Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = Glass.colors.text)
        if (options.size <= 3) {
            GlassSegmented(options, selected, onSelect)
        } else {
            // Fler val än som får plats i en segmentkontroll: kapslar som kan scrollas i sidled.
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { (key, name) -> GlassPill(name, key == selected, { onSelect(key) }) }
            }
        }
    }
}
