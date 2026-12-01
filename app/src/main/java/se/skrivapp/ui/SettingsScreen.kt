package se.skrivapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import se.skrivapp.data.CLAUDE_MODELS
import se.skrivapp.data.ChatProvider
import se.skrivapp.data.OPENAI_VOICES
import se.skrivapp.data.TtsProvider

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(back: () -> Unit) {
    val repo = app().repo
    var s by remember { mutableStateOf(repo.settings.value) }
    var showUpdate by remember { mutableStateOf(false) }
    val save = { repo.saveSettings(s); back() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Inställningar") },
                navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Tillbaka") } },
                actions = { TextButton(onClick = save) { Text("Spara") } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Field("Ditt namn i chattar", s.userName) { s = s.copy(userName = it) }

            Section("Text (karaktärernas repliker)")
            Segmented(
                options = listOf(ChatProvider.ANTHROPIC to "Claude", ChatProvider.OPENAI to "OpenAI-kompatibel"),
                selected = s.chatProvider,
            ) { s = s.copy(chatProvider = it) }

            if (s.chatProvider == ChatProvider.ANTHROPIC) {
                SecretField("Anthropic API-nyckel", s.anthropicApiKey) { s = s.copy(anthropicApiKey = it) }
                Choice("Modell", s.anthropicModel, CLAUDE_MODELS) { s = s.copy(anthropicModel = it) }
                Choice(
                    "Effort (tankedjup)", s.anthropicEffort, listOf("low", "medium", "high", "xhigh", "max"),
                    help = "low ger snabbast och billigast svar – oftast lagom för chatt.",
                ) { s = s.copy(anthropicEffort = it) }
            } else {
                Help("Fungerar med OpenAI, OpenRouter, Groq, Mistral, LM Studio, Ollama m.fl. Bas-URL och nyckel anges under \"OpenAI-kompatibelt API\" nedan.")
                Field("Chattmodell", s.openAiChatModel) { s = s.copy(openAiChatModel = it) }
            }

            Section("OpenAI-kompatibelt API (bild, röst, video)")
            Field("Bas-URL", s.openAiBaseUrl, KeyboardType.Uri) { s = s.copy(openAiBaseUrl = it) }
            SecretField("API-nyckel", s.openAiApiKey) { s = s.copy(openAiApiKey = it) }
            Field("Bildmodell", s.imageModel) { s = s.copy(imageModel = it) }
            Choice("Bildstorlek", s.imageSize, listOf("1024x1024", "1024x1536", "1536x1024", "auto")) { s = s.copy(imageSize = it) }
            Field("Videomodell", s.videoModel) { s = s.copy(videoModel = it) }
            Choice("Videolängd (sekunder)", s.videoSeconds, listOf("4", "8", "12")) { s = s.copy(videoSeconds = it) }
            Choice("Videoformat", s.videoSize, listOf("720x1280", "1280x720", "1024x1792", "1792x1024")) { s = s.copy(videoSize = it) }

            Section("Röst (uppläsning)")
            Segmented(
                options = listOf(TtsProvider.OPENAI to "OpenAI", TtsProvider.ELEVENLABS to "ElevenLabs"),
                selected = s.ttsProvider,
            ) { s = s.copy(ttsProvider = it) }
            if (s.ttsProvider == TtsProvider.OPENAI) {
                Field("Röstmodell", s.openAiTtsModel) { s = s.copy(openAiTtsModel = it) }
                Choice("Standardröst", s.defaultVoice, OPENAI_VOICES) { s = s.copy(defaultVoice = it) }
            } else {
                SecretField("ElevenLabs API-nyckel", s.elevenLabsApiKey) { s = s.copy(elevenLabsApiKey = it) }
                Field("ElevenLabs-modell", s.elevenLabsModel) { s = s.copy(elevenLabsModel = it) }
                Field("Standardröst (voice-id)", s.defaultVoice) { s = s.copy(defaultVoice = it) }
            }

            Section("Uppdateringar")
            Help(
                "Appen hämtar nya versioner från GitHub-repot ${se.skrivapp.BuildConfig.UPDATE_REPO}. Eftersom repot är privat " +
                    "behövs en token: github.com → Settings → Developer settings → Fine-grained tokens, välj bara det repot " +
                    "och ge behörigheten Contents: Read-only."
            )
            SecretField("GitHub-token", s.githubToken) { s = s.copy(githubToken = it) }
            TextButton(onClick = { repo.saveSettings(s); showUpdate = true }) {
                Text("Sök efter uppdatering (installerad: ${se.skrivapp.BuildConfig.VERSION_NAME})")
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Help("Nycklarna sparas bara lokalt i appen på din telefon och skickas endast till respektive leverantör.")
            TextButton(onClick = save, modifier = Modifier.fillMaxWidth()) { Text("Spara") }
        }
    }

    if (showUpdate) UpdateDialog(onDismiss = { showUpdate = false }, openSettings = { showUpdate = false })
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun Help(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Field(label: String, value: String, type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SecretField(label: String, value: String, onChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.trim()) }, label = { Text(label) }, singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Visa")
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Textfält med förslag – man kan välja i listan eller skriva eget värde. */
@Composable
private fun Choice(label: String, value: String, options: List<String>, help: String? = null, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedTextField(
            value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
            supportingText = help?.let { { Text(it) } },
            trailingIcon = { IconButton(onClick = { open = true }) { Icon(Icons.Default.ArrowDropDown, "Välj") } },
            modifier = Modifier.fillMaxWidth(),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onChange(o); open = false }) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Segmented(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (key, label) ->
            SegmentedButton(
                selected = selected == key,
                onClick = { onSelect(key) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
            ) { Text(label) }
        }
    }
}
