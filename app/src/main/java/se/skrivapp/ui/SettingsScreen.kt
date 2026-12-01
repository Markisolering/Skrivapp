package se.skrivapp.ui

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
import se.skrivapp.data.DEFAULT_SPICY_JSON
import se.skrivapp.data.OPENAI_VOICES
import se.skrivapp.data.Provider
import se.skrivapp.ui.theme.Glass

private val TABS = listOf("Allmänt", "OpenAI", "Anthropic", "Egen AI", "Ex-Human")

@Composable
fun SettingsScreen(back: () -> Unit) {
    val application = app()
    val repo = application.repo
    var s by remember { mutableStateOf(repo.settings.value) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showUpdate by remember { mutableStateOf(false) }
    val update by application.updater.available.collectAsState()
    val save = { repo.saveSettings(s); back() }

    GlassScaffold(
        title = "Inställningar",
        onBack = back,
        actions = { GlassButton("Spara", onClick = save, prominent = true) },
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
                    0 -> GeneralTab(s, { s = it }, hasUpdate = update != null) { repo.saveSettings(s); showUpdate = true }
                    1 -> OpenAiTab(s) { s = it }
                    2 -> AnthropicTab(s) { s = it }
                    3 -> CustomTab(s) { s = it }
                    4 -> ExHumanTab(s) { s = it }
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
    GlassSection("Du") {
        FieldRow("Ditt namn i chattar", s.userName) { set(s.copy(userName = it)) }
    }

    GlassSection("Vem gör vad", footer = "Nycklar och modeller ställer du in under respektive flik.") {
        ProviderRow(
            "Text", s.chatProvider,
            listOf(Provider.ANTHROPIC to "Anthropic", Provider.OPENAI to "OpenAI", Provider.CUSTOM to s.customName, Provider.EXHUMAN to "Ex-Human"),
        ) { set(s.copy(chatProvider = it)) }
        Hairline()
        ProviderRow("Bild", s.imageProvider, listOf(Provider.OPENAI to "OpenAI", Provider.CUSTOM to s.customName)) {
            set(s.copy(imageProvider = it))
        }
        Hairline()
        ProviderRow("Video", s.videoProvider, listOf(Provider.OPENAI to "OpenAI", Provider.CUSTOM to s.customName)) {
            set(s.copy(videoProvider = it))
        }
        Hairline()
        ProviderRow(
            "Röst", s.ttsProvider,
            listOf(Provider.OPENAI to "OpenAI", Provider.ELEVENLABS to "ElevenLabs", Provider.CUSTOM to s.customName),
        ) { set(s.copy(ttsProvider = it)) }
    }

    if (s.ttsProvider == Provider.ELEVENLABS) {
        GlassSection("ElevenLabs") {
            FieldRow("API-nyckel", s.elevenLabsApiKey, secret = true) { set(s.copy(elevenLabsApiKey = it)) }
            FieldRow("Modell", s.elevenLabsModel) { set(s.copy(elevenLabsModel = it)) }
            FieldRow("Standardröst (voice-id)", s.defaultVoice) { set(s.copy(defaultVoice = it)) }
        }
    } else {
        GlassSection("Röst") {
            ChoiceRow("Standardröst", s.defaultVoice, OPENAI_VOICES) { set(s.copy(defaultVoice = it)) }
        }
    }

    GlassSection(
        "Uppdateringar",
        footer = "Repot är privat, så appen behöver en GitHub-token: github.com → Settings → Developer settings → " +
            "Fine-grained tokens. Välj bara repot ${BuildConfig.UPDATE_REPO} och behörigheten Contents: Read-only.",
    ) {
        FieldRow("GitHub-token", s.githubToken, secret = true) { set(s.copy(githubToken = it.trim())) }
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
        "Ex-Human",
        footer = "Ex-Human (exh.ai) är gjort för AI-karaktärer. Karaktärens personlighet skickas som profil och " +
            "chatten som historik (max 40 meddelanden). Välj Ex-Human för Text under Allmänt.",
    ) {
        FieldRow("API-nyckel", s.exHumanApiKey, secret = true) { set(s.copy(exHumanApiKey = it.trim())) }
        FieldRow("Bas-URL", s.exHumanBaseUrl, type = KeyboardType.Uri) { set(s.copy(exHumanBaseUrl = it.trim())) }
        GlassToggleRow(
            "Tillåt bilder i svaren", s.exHumanImages, { set(s.copy(exHumanImages = it)) },
            help = "Karaktärerna kan skicka bilder när API:t returnerar det.",
        )
    }

    var confirmAge by remember { mutableStateOf(false) }
    GlassSection(
        "Spicy-läge",
        footer = "Ex-Humans parameter för vuxeninnehåll är inte publikt dokumenterad. Fälten nedan slås ihop med " +
            "varje anrop när spicy-läget är på – ändra dem om din Ex-Human-dokumentation anger något annat. " +
            "Vad som faktiskt tillåts styrs av Ex-Human och ditt konto.",
    ) {
        GlassToggleRow(
            "Spicy-läge (18+)", s.exHumanSpicy,
            { on -> if (on) confirmAge = true else set(s.copy(exHumanSpicy = false)) },
            help = "Ber Ex-Human tillåta vuxet innehåll i text och bilder.",
        )
        if (s.exHumanSpicy) {
            GlassTextField(
                value = s.exHumanSpicyJson, onValueChange = { set(s.copy(exHumanSpicyJson = it)) },
                label = "Fält som skickas med (JSON)", singleLine = false, minLines = 2, maxLines = 6,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            if (s.exHumanSpicyJson != DEFAULT_SPICY_JSON) {
                GlassTextButton(onClick = { set(s.copy(exHumanSpicyJson = DEFAULT_SPICY_JSON)) }) { Text("Återställ standard") }
            }
        }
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
        GlassSegmented(options, selected, onSelect)
    }
}
