package se.skrivapp.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.MediaType
import se.skrivapp.data.Message
import se.skrivapp.data.Sender
import se.skrivapp.ui.theme.characterColor
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(chatId: String, back: () -> Unit, openSettings: () -> Unit) {
    val application = app()
    val vm: ChatViewModel = viewModel(key = chatId) { ChatViewModel(application, chatId) }
    val chat by vm.chat.collectAsState()
    val characters by vm.characters.collectAsState()
    val status by vm.status.collectAsState()
    val error by vm.error.collectAsState()
    val playing by vm.playingMessageId.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    var menuOpen by remember { mutableStateOf(false) }
    var showParticipants by remember { mutableStateOf(false) }
    var showScene by remember { mutableStateOf(false) }
    var mediaDialog by remember { mutableStateOf<MediaType?>(null) }
    var imageToShow by remember { mutableStateOf<String?>(null) }
    var videoToShow by remember { mutableStateOf<String?>(null) }
    var messageMenu by remember { mutableStateOf<Message?>(null) }
    var editing by remember { mutableStateOf<Message?>(null) }

    LaunchedEffect(error) {
        error?.let {
            val r = snackbar.showSnackbar(it, actionLabel = if ("Inställningar" in it) "Öppna" else null)
            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) openSettings()
            vm.error.value = null
        }
    }

    val c = chat ?: run {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Chatten finns inte.") }
        return
    }
    val participants = c.participantIds.mapNotNull { id -> characters.firstOrNull { it.id == id } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(c.title.ifBlank { "Chatt" }, maxLines = 1)
                        status?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Tillbaka") }
                },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "Meny") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Deltagare…") }, onClick = { menuOpen = false; showParticipants = true })
                        DropdownMenuItem(text = { Text("Namn och scen…") }, onClick = { menuOpen = false; showScene = true })
                        DropdownMenuItem(
                            text = { Text("Svara automatiskt") },
                            trailingIcon = { Checkbox(checked = c.autoReply, onCheckedChange = null) },
                            onClick = { vm.setAutoReply(!c.autoReply) },
                        )
                        DropdownMenuItem(
                            text = { Text("Läs upp svar automatiskt") },
                            trailingIcon = { Checkbox(checked = c.autoSpeak, onCheckedChange = null) },
                            onClick = { vm.setAutoSpeak(!c.autoSpeak) },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Rensa konversationen") }, onClick = { menuOpen = false; vm.clearMessages() })
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
        ) {
            ParticipantBar(
                participants = participants,
                activeIds = c.activeIds,
                busy = status != null,
                onToggle = vm::toggleActive,
                onAsk = vm::askCharacter,
                onRound = vm::runRound,
                onStop = vm::stop,
                onEdit = { showParticipants = true },
            )
            HorizontalDivider()

            MessageList(
                chat = c,
                characters = characters,
                playing = playing,
                modifier = Modifier.weight(1f),
                onLongPress = { messageMenu = it },
                onSpeak = vm::speak,
                onImage = { imageToShow = it },
                onVideo = { videoToShow = it },
            )

            InputBar(
                participants = participants,
                busy = status != null,
                onSend = vm::send,
                onMedia = { mediaDialog = it },
                onAsk = vm::askCharacter,
                onStop = vm::stop,
            )
        }
    }

    if (showParticipants) {
        ParticipantsDialog(characters, c.participantIds, onDismiss = { showParticipants = false }) {
            vm.setParticipants(it); showParticipants = false
        }
    }
    if (showScene) {
        SceneDialog(c, onDismiss = { showScene = false }) { t, s -> vm.setScene(t, s); showScene = false }
    }
    mediaDialog?.let { type ->
        MediaPromptDialog(type, participants, onDismiss = { mediaDialog = null }) { prompt, sender ->
            mediaDialog = null
            vm.generateMedia(type, prompt, sender)
        }
    }
    imageToShow?.let { ImageDialog(it) { imageToShow = null } }
    videoToShow?.let { VideoDialog(it) { videoToShow = null } }
    messageMenu?.let { m ->
        MessageActions(
            message = m,
            isLast = c.messages.lastOrNull()?.id == m.id,
            onDismiss = { messageMenu = null },
            onSpeak = { vm.speak(m.id) },
            onRegenerate = { vm.regenerate(m.id) },
            onEdit = { editing = m },
            onDelete = { vm.deleteMessage(m.id) },
        )
    }
    editing?.let { m ->
        EditMessageDialog(m, onDismiss = { editing = null }) { vm.editMessage(m.id, it); editing = null }
    }
}

@Composable
private fun ParticipantBar(
    participants: List<Character>,
    activeIds: List<String>,
    busy: Boolean,
    onToggle: (String) -> Unit,
    onAsk: (String) -> Unit,
    onRound: () -> Unit,
    onStop: () -> Unit,
    onEdit: () -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item {
            if (busy) {
                AssistChip(onClick = onStop, label = { Text("Stoppa") }, leadingIcon = { Icon(Icons.Default.Stop, null, Modifier.size(18.dp)) })
            } else {
                AssistChip(onClick = onRound, label = { Text("Fortsätt") }, leadingIcon = { Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp)) })
            }
        }
        items(participants, key = { it.id }) { p ->
            val active = p.id in activeIds
            Box {
                var open by remember { mutableStateOf(false) }
                FilterChip(
                    selected = active,
                    onClick = { open = true },
                    label = { Text(p.name) },
                    leadingIcon = { Avatar(p, 22.dp) },
                )
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(
                        text = { Text("Låt ${p.name} svara nu") },
                        enabled = !busy,
                        onClick = { open = false; onAsk(p.id) },
                    )
                    DropdownMenuItem(
                        text = { Text(if (active) "Pausa ${p.name}" else "Aktivera ${p.name}") },
                        onClick = { open = false; onToggle(p.id) },
                    )
                }
            }
        }
        item {
            IconButton(onClick = onEdit) { Icon(Icons.Default.Add, "Lägg till deltagare") }
        }
    }
}

@Composable
private fun MessageList(
    chat: Chat,
    characters: List<Character>,
    playing: String?,
    modifier: Modifier,
    onLongPress: (Message) -> Unit,
    onSpeak: (String) -> Unit,
    onImage: (String) -> Unit,
    onVideo: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    val lastText = chat.messages.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(chat.messages.size, lastText) {
        if (chat.messages.isNotEmpty()) listState.animateScrollToItem(chat.messages.size - 1)
    }
    if (chat.messages.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                if (chat.scenario.isNotBlank()) "Scen: ${chat.scenario}\n\nSkriv något för att börja, eller tryck på Fortsätt."
                else "Skriv något för att börja, eller tryck på Fortsätt så inleder karaktärerna.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(chat.messages, key = { it.id }) { m ->
            MessageBubble(
                message = m,
                character = characters.firstOrNull { it.id == m.characterId },
                isPlaying = playing == m.id,
                onLongPress = { onLongPress(m) },
                onSpeak = { onSpeak(m.id) },
                onImage = onImage,
                onVideo = onVideo,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(
    message: Message,
    character: Character?,
    isPlaying: Boolean,
    onLongPress: () -> Unit,
    onSpeak: () -> Unit,
    onImage: (String) -> Unit,
    onVideo: (String) -> Unit,
) {
    val mine = message.sender == Sender.USER
    val color = characterColor(character?.colorIndex ?: 0)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!mine) {
            Avatar(character, 36.dp, Modifier.padding(end = 6.dp, top = 2.dp))
        }
        Surface(
            shape = RoundedCornerShape(
                topStart = if (mine) 16.dp else 4.dp, topEnd = if (mine) 4.dp else 16.dp,
                bottomStart = 16.dp, bottomEnd = 16.dp,
            ),
            color = when {
                message.error -> MaterialTheme.colorScheme.errorContainer
                mine -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            },
            modifier = Modifier
                .widthIn(max = 300.dp)
                .combinedClickable(onClick = {}, onLongClick = onLongPress),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (!mine) {
                    Text(character?.name ?: "Okänd", color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                }
                message.media?.let { media ->
                    val file = File(media.path)
                    Box(
                        Modifier
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black)
                            .clickable { if (media.type == MediaType.IMAGE) onImage(media.path) else onVideo(media.path) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (media.type == MediaType.IMAGE) {
                            AsyncImage(
                                model = file, contentDescription = media.prompt,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                            )
                        } else {
                            Column(
                                Modifier.fillMaxWidth().padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(Icons.Default.PlayArrow, "Spela video", tint = Color.White, modifier = Modifier.size(48.dp))
                                Text("Video", color = Color.White)
                            }
                        }
                    }
                    Text(media.prompt, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
                }
                if (message.text.isNotBlank()) {
                    Text(formatActions(message.text), style = MaterialTheme.typography.bodyLarge)
                } else if (message.pending) {
                    CircularProgressIndicator(Modifier.size(18.dp).padding(2.dp), strokeWidth = 2.dp)
                }
                if (!mine && message.text.isNotBlank() && !message.pending) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        IconButton(onClick = onSpeak, modifier = Modifier.size(28.dp)) {
                            Icon(
                                if (isPlaying) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                "Läs upp", modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Visar *handlingar* i kursiv stil. */
private fun formatActions(text: String): AnnotatedString = buildAnnotatedString {
    val regex = Regex("\\*([^*]+)\\*")
    var last = 0
    regex.findAll(text).forEach { m ->
        append(text.substring(last, m.range.first))
        withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = Color.Gray)) { append(m.groupValues[1]) }
        last = m.range.last + 1
    }
    append(text.substring(last))
}

@Composable
private fun InputBar(
    participants: List<Character>,
    busy: Boolean,
    onSend: (String) -> Unit,
    onMedia: (MediaType) -> Unit,
    onAsk: (String) -> Unit,
    onStop: () -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    Surface(tonalElevation = 3.dp, modifier = Modifier.navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.Add, "Mer") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Generera bild") },
                        leadingIcon = { Icon(Icons.Default.Image, null) },
                        enabled = !busy,
                        onClick = { menu = false; onMedia(MediaType.IMAGE) },
                    )
                    DropdownMenuItem(
                        text = { Text("Generera video") },
                        leadingIcon = { Icon(Icons.Default.Movie, null) },
                        enabled = !busy,
                        onClick = { menu = false; onMedia(MediaType.VIDEO) },
                    )
                    if (participants.isNotEmpty()) HorizontalDivider()
                    participants.forEach { p ->
                        DropdownMenuItem(
                            text = { Text("Låt ${p.name} svara") },
                            leadingIcon = { Icon(Icons.Default.RecordVoiceOver, null) },
                            enabled = !busy,
                            onClick = { menu = false; onAsk(p.id) },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Skriv ett meddelande…") },
                modifier = Modifier.weight(1f),
                maxLines = 5,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                shape = RoundedCornerShape(24.dp),
            )
            if (busy) {
                IconButton(onClick = onStop) { Icon(Icons.Default.Stop, "Stoppa") }
            } else {
                IconButton(onClick = { onSend(text); text = "" }) {
                    Icon(Icons.AutoMirrored.Filled.Send, "Skicka", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun MediaPromptDialog(
    type: MediaType,
    participants: List<Character>,
    onDismiss: () -> Unit,
    onGenerate: (prompt: String, senderId: String?) -> Unit,
) {
    var prompt by remember { mutableStateOf("") }
    var sender by remember { mutableStateOf<String?>(null) }
    var senderMenu by remember { mutableStateOf(false) }
    val what = if (type == MediaType.IMAGE) "bild" else "video"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Generera $what") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = prompt, onValueChange = { prompt = it },
                    label = { Text("Beskrivning") }, minLines = 3, maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Text(
                    "Lämna tomt så beskriver AI:n den aktuella scenen åt dig.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box {
                    TextButton(onClick = { senderMenu = true }) {
                        Text("Skickas av: " + (participants.firstOrNull { it.id == sender }?.name ?: "Mig"))
                    }
                    DropdownMenu(expanded = senderMenu, onDismissRequest = { senderMenu = false }) {
                        DropdownMenuItem(text = { Text("Mig") }, onClick = { sender = null; senderMenu = false })
                        participants.forEach { p ->
                            DropdownMenuItem(text = { Text(p.name) }, onClick = { sender = p.id; senderMenu = false })
                        }
                    }
                }
                if (type == MediaType.VIDEO) {
                    Text(
                        "Videogenerering tar ofta 1–5 minuter och kostar mer än bilder.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onGenerate(prompt, sender) }) { Text("Generera") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Avbryt") } },
    )
}

@Composable
private fun SceneDialog(chat: Chat, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var title by remember { mutableStateOf(chat.title) }
    var scenario by remember { mutableStateOf(chat.scenario) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Namn och scen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Namn") }, singleLine = true)
                OutlinedTextField(
                    value = scenario, onValueChange = { scenario = it },
                    label = { Text("Scen / bakgrund") }, minLines = 3, maxLines = 8,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title, scenario) }) { Text("Spara") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Avbryt") } },
    )
}

@Composable
private fun MessageActions(
    message: Message,
    isLast: Boolean,
    onDismiss: () -> Unit,
    onSpeak: () -> Unit,
    onRegenerate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Meddelande") },
        text = {
            Column {
                if (message.text.isNotBlank()) {
                    ActionRow("Kopiera") { clipboard.setText(AnnotatedString(message.text)); onDismiss() }
                    ActionRow("Läs upp") { onSpeak(); onDismiss() }
                    ActionRow("Redigera") { onEdit(); onDismiss() }
                }
                if (isLast && message.sender == Sender.CHARACTER && message.media == null) {
                    ActionRow("Generera nytt svar") { onRegenerate(); onDismiss() }
                }
                ActionRow("Radera") { onDelete(); onDismiss() }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Stäng") } },
    )
}

@Composable
private fun ActionRow(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    )
}

@Composable
private fun EditMessageDialog(message: Message, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(message.text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Redigera") },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, minLines = 3, maxLines = 10) },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Icon(Icons.Default.Check, null); Spacer(Modifier.size(4.dp)); Text("Spara") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Avbryt") } },
    )
}
