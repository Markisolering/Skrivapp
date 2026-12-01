package se.skrivapp.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import se.skrivapp.data.Character
import se.skrivapp.data.OPENAI_VOICES
import se.skrivapp.data.Provider
import se.skrivapp.ui.theme.CharacterColors
import se.skrivapp.ui.theme.Glass

@Composable
fun CharactersScreen(back: () -> Unit, edit: (String) -> Unit) {
    val characters by app().repo.characters.collectAsState()
    val g = Glass.colors
    GlassScaffold(
        title = "Karaktärer",
        onBack = back,
        actions = { GlassIconButton(Icons.Default.Add, "Ny karaktär", { edit("new") }) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(characters, key = { it.id }) { c ->
                GlassCard(onClick = { edit(c.id) }) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c, 56.dp, Modifier.border(2.dp, g.rimTop, CircleShape))
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(c.name, style = MaterialTheme.typography.titleMedium, color = g.text)
                            Text(
                                c.persona, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium, color = g.secondaryText,
                            )
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = g.secondaryText)
                    }
                }
            }
        }
    }
}

@Composable
fun CharacterEditScreen(characterId: String, back: () -> Unit) {
    val application = app()
    val repo = application.repo
    val settings by repo.settings.collectAsState()
    val existing = remember(characterId) { repo.character(characterId) }
    var c by remember { mutableStateOf(existing ?: Character(colorIndex = repo.characters.value.size)) }
    var working by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val g = Glass.colors

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) {
            val file = repo.newMediaFile("jpg")
            context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
            c = c.copy(avatarPath = file.absolutePath)
        }
    }

    fun run(label: String, block: suspend () -> Unit) {
        if (working != null) return
        working = label
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                snackbar.showSnackbar(e.message ?: "Något gick fel")
            } finally {
                working = null
            }
        }
    }

    GlassScaffold(
        title = if (existing == null) "Ny karaktär" else c.name.ifBlank { "Karaktär" },
        onBack = back,
        actions = {
            if (existing != null) {
                GlassIconButton(Icons.Default.Delete, "Radera", { confirmDelete = true }, tint = g.danger)
            }
            GlassButton(
                "Spara", prominent = true, enabled = c.name.isNotBlank(),
                onClick = { repo.upsertCharacter(c.copy(name = c.name.trim())); back() },
            )
        },
        snackbar = snackbar,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            // Porträtt
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(c, 120.dp, Modifier.border(3.dp, g.rimTop, CircleShape))
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        "Generera", icon = Icons.Default.AutoAwesome, enabled = working == null,
                        onClick = {
                            run("Genererar porträtt…") {
                                val who = se.skrivapp.data.Gender.english(c.gender).let { if (it.isBlank()) "" else "$it, " }
                                val prompt = "Portrait of ${c.name.ifBlank { "a character" }}, $who" +
                                    c.appearance.ifBlank { c.persona.take(300) } +
                                    ". Head and shoulders, expressive, high quality digital illustration."
                                val gen = application.ai.generateImage(prompt)
                                c = c.copy(avatarPath = gen.file.absolutePath)
                            }
                        },
                    )
                    GlassButton("Välj bild", icon = Icons.Default.Photo, onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    })
                }
                working?.let {
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = g.accent)
                        Text(it, Modifier.padding(start = 8.dp), color = g.secondaryText)
                    }
                }
            }

            GlassSection("Karaktär") {
                GlassTextField(
                    value = c.name, onValueChange = { c = c.copy(name = it) }, label = "Namn",
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                GenderPicker(c.gender) { c = c.copy(gender = it) }
                GlassTextField(
                    value = c.persona, onValueChange = { c = c.copy(persona = it) },
                    label = "Personlighet, bakgrund och sätt att prata",
                    help = "Det här styr hur karaktären skriver.",
                    singleLine = false, minLines = 5, maxLines = 12,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                GlassTextField(
                    value = c.appearance, onValueChange = { c = c.copy(appearance = it) },
                    label = "Utseende",
                    help = "Används för porträtt, bilder och videor. Engelska ger ofta bäst resultat.",
                    singleLine = false, minLines = 2, maxLines = 5,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }

            GlassSection(
                "Text-AI",
                footer = "Vilken AI som skriver ${c.name.ifBlank { "karaktären" }}s repliker. " +
                    "Standard följer Inställningar → Allmänt (nu ${application.ai.providerName(settings.chatProvider, settings)}).",
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        null to "Standard",
                        Provider.ANTHROPIC to "Anthropic",
                        Provider.OPENAI to "OpenAI",
                        Provider.CUSTOM to settings.customName,
                        Provider.GROK to "Grok",
                        Provider.EXHUMAN to "Ex-Human",
                    ).forEach { (key, label) ->
                        GlassPill(label, c.chatProvider == key, { c = c.copy(chatProvider = key) })
                    }
                }
            }

            GlassSection("Röst") {
                VoiceField(
                    value = c.voice,
                    isElevenLabs = settings.ttsProvider == Provider.ELEVENLABS,
                    voices = if (settings.ttsProvider == Provider.EXHUMAN) se.skrivapp.ai.ExHumanClient.VOICES else OPENAI_VOICES,
                    onChange = { c = c.copy(voice = it) },
                )
                Box(Modifier.padding(bottom = 10.dp)) {
                    GlassButton(
                        "Testa rösten", enabled = working == null,
                        onClick = {
                            run("Skapar röstprov…") {
                                val file = application.ai.speak(c, "Hej! Jag heter ${c.name.ifBlank { "ingen alls" }}. Trevligt att träffas.")
                                AudioPlayer.playAndWait(file.file.absolutePath)
                                file.file.delete()
                            }
                        },
                    )
                }
            }

            GlassSection("Färg") {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    CharacterColors.forEachIndexed { i, color ->
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(color)
                                .then(if (c.colorIndex == i) Modifier.border(3.dp, g.text, CircleShape) else Modifier)
                                .clickable { c = c.copy(colorIndex = i) },
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        GlassAlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Radera ${c.name}?") },
            text = { Text("Karaktären tas bort från alla chattar. Tidigare meddelanden finns kvar.") },
            confirmButton = {
                GlassTextButton(onClick = { repo.deleteCharacter(c.id); confirmDelete = false; back() }) {
                    Text("Radera", color = g.danger)
                }
            },
            dismissButton = { GlassTextButton(onClick = { confirmDelete = false }) { Text("Avbryt") } },
        )
    }
}

@Composable
private fun VoiceField(value: String, isElevenLabs: Boolean, voices: List<String>, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        GlassTextField(
            value = value,
            onValueChange = onChange,
            label = if (isElevenLabs) "ElevenLabs voice-id" else "Röstnamn",
            help = if (isElevenLabs) "Klistra in voice-id från ElevenLabs. Tomt = standardröst."
            else "Välj i listan eller skriv ett namn. Tomt = standardröst.",
            modifier = Modifier.padding(vertical = 8.dp),
            trailing = if (!isElevenLabs) {
                { GlassIconButtonPlain(Icons.Default.ArrowDropDown, "Välj") { open = true } }
            } else null,
        )
        GlassMenu(expanded = open, onDismissRequest = { open = false }) {
            voices.forEach { v ->
                DropdownMenuItem(text = { Text(v) }, onClick = { onChange(v); open = false })
            }
        }
    }
}
