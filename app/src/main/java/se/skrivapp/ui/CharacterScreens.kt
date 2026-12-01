package se.skrivapp.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import kotlinx.coroutines.launch
import se.skrivapp.data.Character
import se.skrivapp.data.OPENAI_VOICES
import se.skrivapp.data.TtsProvider
import se.skrivapp.ui.theme.CharacterColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharactersScreen(back: () -> Unit, edit: (String) -> Unit) {
    val characters by app().repo.characters.collectAsState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Karaktärer") },
                navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Tillbaka") } },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { edit("new") }) { Icon(Icons.Default.Add, "Ny karaktär") }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(characters, key = { it.id }) { c ->
                Card(Modifier.fillMaxWidth().clickable { edit(c.id) }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c, 52.dp)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(c.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                c.persona, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "Ny karaktär" else c.name.ifBlank { "Karaktär" }) },
                navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Tillbaka") } },
                actions = {
                    if (existing != null) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Radera") }
                    }
                    TextButton(
                        enabled = c.name.isNotBlank(),
                        onClick = { repo.upsertCharacter(c.copy(name = c.name.trim())); back() },
                    ) { Text("Spara") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(c, 96.dp)
                Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        enabled = working == null,
                        onClick = {
                            run("Genererar porträtt…") {
                                val prompt = "Portrait of ${c.name.ifBlank { "a character" }}, " +
                                    c.appearance.ifBlank { c.persona.take(300) } +
                                    ". Head and shoulders, expressive, high quality digital illustration."
                                val file = application.ai.generateImage(prompt)
                                c = c.copy(avatarPath = file.absolutePath)
                            }
                        },
                    ) { Text("Generera porträtt") }
                    OutlinedButton(onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text("Välj bild") }
                }
            }
            working?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(it, Modifier.padding(start = 8.dp))
                }
            }

            OutlinedTextField(
                value = c.name, onValueChange = { c = c.copy(name = it) },
                label = { Text("Namn") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
            OutlinedTextField(
                value = c.persona, onValueChange = { c = c.copy(persona = it) },
                label = { Text("Personlighet, bakgrund och sätt att prata") },
                supportingText = { Text("Det här styr hur karaktären skriver.") },
                minLines = 5, maxLines = 12, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            OutlinedTextField(
                value = c.appearance, onValueChange = { c = c.copy(appearance = it) },
                label = { Text("Utseende") },
                supportingText = { Text("Används för porträtt, bilder och videor. Engelska ger ofta bäst resultat.") },
                minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth(),
            )

            VoiceField(
                value = c.voice,
                isOpenAi = settings.ttsProvider == TtsProvider.OPENAI,
                onChange = { c = c.copy(voice = it) },
            )
            OutlinedButton(
                enabled = working == null,
                onClick = {
                    run("Skapar röstprov…") {
                        val file = application.ai.speak(c, "Hej! Jag heter ${c.name.ifBlank { "ingen alls" }}. Trevligt att träffas.")
                        AudioPlayer.playAndWait(file.absolutePath)
                        file.delete()
                    }
                },
            ) { Text("Testa rösten") }

            Text("Färg", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CharacterColors.forEachIndexed { i, color ->
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(color)
                            .then(
                                if (c.colorIndex == i) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                else Modifier
                            )
                            .clickable { c = c.copy(colorIndex = i) },
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Radera ${c.name}?") },
            text = { Text("Karaktären tas bort från alla chattar. Tidigare meddelanden finns kvar.") },
            confirmButton = {
                TextButton(onClick = { repo.deleteCharacter(c.id); confirmDelete = false; back() }) {
                    Text("Radera", color = Color.Red)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Avbryt") } },
        )
    }
}

@Composable
private fun VoiceField(value: String, isOpenAi: Boolean, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(if (isOpenAi) "Röst (OpenAI)" else "Röst (ElevenLabs voice-id)") },
            supportingText = {
                Text(if (isOpenAi) "Välj i listan eller skriv ett röstnamn. Tomt = standardröst." else "Klistra in voice-id från ElevenLabs. Tomt = standardröst.")
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = if (isOpenAi) {
                { TextButton(onClick = { open = true }) { Text("Välj") } }
            } else null,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            OPENAI_VOICES.forEach { v ->
                DropdownMenuItem(text = { Text(v) }, onClick = { onChange(v); open = false })
            }
        }
    }
}
