package se.skrivapp.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.HideImage
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SpeakerNotesOff
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.MediaType
import se.skrivapp.data.Message
import se.skrivapp.data.Origin
import se.skrivapp.data.Sender
import se.skrivapp.ui.theme.Glass
import se.skrivapp.ui.theme.characterColor
import java.io.File

@Composable
fun ChatScreen(chatId: String, back: () -> Unit, openSettings: () -> Unit) {
    val application = app()
    val vm: ChatViewModel = viewModel(key = chatId) { ChatViewModel(application, chatId) }
    val chat by vm.chat.collectAsState()
    val characters by vm.characters.collectAsState()
    val status by vm.status.collectAsState()
    val error by vm.error.collectAsState()
    val playing by vm.playingMessageId.collectAsState()
    val headerExpanded by vm.headerExpanded.collectAsState()
    val textAi by vm.textAi.collectAsState()
    val mixedAi by vm.mixedAi.collectAsState()
    val conversationOn by vm.conversationOn.collectAsState()
    val conversing by vm.conversing.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    var menuOpen by remember { mutableStateOf(false) }
    var showParticipants by remember { mutableStateOf(false) }
    var showScene by remember { mutableStateOf(false) }
    var showSystemPrompt by remember { mutableStateOf(false) }
    var mediaDialog by remember { mutableStateOf<MediaType?>(null) }
    var imageToShow by remember { mutableStateOf<String?>(null) }
    var videoToShow by remember { mutableStateOf<String?>(null) }
    var messageMenu by remember { mutableStateOf<Message?>(null) }
    var editing by remember { mutableStateOf<Message?>(null) }

    LaunchedEffect(error) {
        error?.let {
            val r = snackbar.showSnackbar(it, actionLabel = if ("Inställningar" in it) "Öppna" else null)
            if (r == SnackbarResult.ActionPerformed) openSettings()
            vm.clearError()
        }
    }

    val c = chat ?: run {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Chatten finns inte.") }
        return
    }
    val participants = c.participantIds.mapNotNull { id -> characters.firstOrNull { it.id == id } }
    val busy = status != null

    GlassScaffold(
        title = c.title.ifBlank { "Chatt" },
        subtitle = status ?: (participants.joinToString(", ") { it.name } + " · " + textAi),
        onBack = back,
        actions = {
            // Start/stopp för AI-samtal (när "Pratar med varandra" är på).
            if (conversationOn && participants.size > 1) {
                if (conversing) {
                    GlassIconButton(Icons.Default.Stop, "Stoppa samtalet", vm::stop, tint = Glass.colors.danger)
                } else {
                    GlassIconButton(
                        Icons.Default.PlayArrow, "Låt dem prata med varandra", vm::startConversation,
                        tint = Glass.colors.accent, enabled = !busy,
                    )
                }
            }
            Box {
                GlassIconButton(Icons.Default.MoreHoriz, "Meny", { menuOpen = true })
                GlassMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Deltagare…") }, onClick = { menuOpen = false; showParticipants = true })
                    DropdownMenuItem(text = { Text("Namn och scen…") }, onClick = { menuOpen = false; showScene = true })
                    DropdownMenuItem(
                        text = { Text("Systemprompt…" + if (c.systemPrompt.isNotBlank()) "  ✓" else "") },
                        onClick = { menuOpen = false; showSystemPrompt = true },
                    )
                    DropdownMenuItem(
                        text = { Text((if (c.autoReply) "✓ " else "    ") + "Svara automatiskt") },
                        onClick = { vm.setAutoReply(!c.autoReply) },
                    )
                    DropdownMenuItem(
                        text = { Text((if (c.autoSpeak) "✓ " else "    ") + "Läs upp svar automatiskt") },
                        onClick = { vm.setAutoSpeak(!c.autoSpeak) },
                    )
                    DropdownMenuItem(
                        text = { Text((if (c.allowImages) "✓ " else "    ") + "Karaktärerna får skicka bilder") },
                        onClick = { vm.setAllowImages(!c.allowImages) },
                    )
                    DropdownMenuItem(
                        text = { Text("Rensa konversationen", color = Glass.colors.danger) },
                        onClick = { menuOpen = false; vm.clearMessages() },
                    )
                }
            }
        },
        headerExtra = {
            ParticipantBar(
                participants = participants,
                activeIds = c.activeIds,
                busy = busy,
                onToggle = vm::toggleActive,
                onAsk = vm::askCharacter,
                onRound = vm::runRound,
                onStop = vm::stop,
                onEdit = { showParticipants = true },
                imagesOn = c.allowImages,
                onToggleImages = { vm.setAllowImages(!c.allowImages) },
                conversationOn = if (mixedAi) conversationOn else null,
                onToggleConversation = vm::toggleConversation,
            )
        },
        headerExpanded = headerExpanded,
        onToggleHeader = vm::toggleHeader,
        bottomBar = {
            InputBar(
                participants = participants,
                busy = busy,
                onSend = vm::send,
                onMedia = { mediaDialog = it },
                onAsk = vm::askCharacter,
                onStop = vm::stop,
            )
        },
        snackbar = snackbar,
    ) { padding ->
        MessageList(
            chat = c,
            characters = characters,
            playing = playing,
            padding = padding,
            onLongPress = { messageMenu = it },
            onSpeak = vm::speak,
            onImage = { imageToShow = it },
            onVideo = { videoToShow = it },
        )
    }

    if (showParticipants) {
        ParticipantsDialog(characters, c.participantIds, onDismiss = { showParticipants = false }) {
            vm.setParticipants(it); showParticipants = false
        }
    }
    if (showScene) {
        SceneDialog(c, onDismiss = { showScene = false }) { t, s -> vm.setScene(t, s); showScene = false }
    }
    if (showSystemPrompt) {
        SystemPromptDialog(c.systemPrompt, onDismiss = { showSystemPrompt = false }) {
            vm.setSystemPrompt(it); showSystemPrompt = false
        }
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
    imagesOn: Boolean,
    onToggleImages: () -> Unit,
    /** null = dölj knappen (alla använder samma AI). */
    conversationOn: Boolean?,
    onToggleConversation: () -> Unit,
) {
    val g = Glass.colors
    LazyRow(
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item {
            if (busy) {
                GlassPill("Stoppa", selected = false, onClick = onStop, leading = {
                    Icon(Icons.Default.Stop, null, tint = g.danger, modifier = Modifier.size(20.dp))
                })
            } else {
                GlassPill("Fortsätt", selected = false, onClick = onRound, leading = {
                    Icon(Icons.Default.SkipNext, null, tint = g.accent, modifier = Modifier.size(20.dp))
                })
            }
        }
        item {
            // Pausa/återuppta att karaktärerna skickar bilder i den här chatten.
            GlassPill(
                if (imagesOn) "Bilder på" else "Bilder av", selected = false, onClick = onToggleImages,
                leading = {
                    Icon(
                        if (imagesOn) Icons.Default.Image else Icons.Default.HideImage,
                        if (imagesOn) "Pausa bilder" else "Slå på bilder",
                        tint = if (imagesOn) g.accent else g.secondaryText, modifier = Modifier.size(20.dp),
                    )
                },
            )
        }
        if (conversationOn != null) {
            item {
                // Synkad med Inställningar → "Pratar med varandra".
                GlassPill(
                    if (conversationOn) "AI-samtal på" else "AI-samtal av", selected = false, onClick = onToggleConversation,
                    leading = {
                        Icon(
                            if (conversationOn) Icons.Default.Forum else Icons.Default.SpeakerNotesOff,
                            if (conversationOn) "Stäng av AI-samtal" else "Låt AI:erna prata med varandra",
                            tint = if (conversationOn) g.accent else g.secondaryText, modifier = Modifier.size(20.dp),
                        )
                    },
                )
            }
        }
        items(participants, key = { it.id }) { p ->
            val active = p.id in activeIds
            Box {
                var open by remember { mutableStateOf(false) }
                GlassPill(
                    p.name, selected = active, onClick = { open = true },
                    leading = { Avatar(p, 24.dp, Modifier.then(if (active) Modifier else Modifier.background(Color.Transparent))) },
                )
                GlassMenu(expanded = open, onDismissRequest = { open = false }) {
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
        item { GlassIconButton(Icons.Default.Add, "Lägg till deltagare", onEdit, size = 34.dp, iconSize = 18.dp) }
    }
}

@Composable
private fun MessageList(
    chat: Chat,
    characters: List<Character>,
    playing: String?,
    padding: PaddingValues,
    onLongPress: (Message) -> Unit,
    onSpeak: (String) -> Unit,
    onImage: (String) -> Unit,
    onVideo: (String) -> Unit,
) {
    val g = Glass.colors
    val listState = rememberLazyListState()
    val lastText = chat.messages.lastOrNull()?.text?.length ?: 0
    // Scrolla ner när nya meddelanden kommer och när tangentbordet öppnas.
    LaunchedEffect(chat.messages.size, lastText, padding.calculateBottomPadding()) {
        // Scrolla hela vägen ner (även långa meddelanden ska synas helt).
        if (chat.messages.isNotEmpty()) listState.animateScrollToItem(chat.messages.size - 1, Int.MAX_VALUE / 2)
    }
    if (chat.messages.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
            GlassCard {
                Text(
                    if (chat.scenario.isNotBlank()) "${chat.scenario}\n\nSkriv något för att börja, eller tryck Fortsätt."
                    else "Skriv något för att börja, eller tryck Fortsätt så inleder karaktärerna.",
                    color = g.secondaryText, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
        return
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 12.dp, end = 12.dp,
            top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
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

/**
 * Ett meddelande: repliker i pratbubblor och handlingar (*…*) som kursiva berättarrader
 * mellan bubblorna. "Säger → gör → säger" blir alltså två bubblor med händelsen emellan.
 */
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
    val segments = Narration.split(message.text, actor = if (mine) null else character?.name)
    val lastSpeech = segments.indexOfLast { !it.action }
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        var first = true
        segments.forEachIndexed { i, seg ->
            if (seg.action) {
                NarrationLine(seg.text, mine, onLongPress)
            } else {
                SpeechBubble(
                    message, character, isPlaying, header = first, text = seg.text,
                    media = message.media.takeIf { i == lastSpeech },
                    onLongPress = onLongPress, onSpeak = onSpeak, onImage = onImage, onVideo = onVideo,
                )
                first = false
            }
        }
        // Inga repliker (bara bild, bara handling eller svar som håller på att skrivas): en egen bubbla.
        if (lastSpeech < 0 && (message.media != null || message.pending || segments.isEmpty())) {
            SpeechBubble(
                message, character, isPlaying, header = first, text = null, media = message.media,
                onLongPress = onLongPress, onSpeak = onSpeak, onImage = onImage, onVideo = onVideo,
            )
        }
    }
}

/** Händelse/handling mellan bubblorna, t.ex. "Astrid rättar till glasögonen". */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NarrationLine(text: String, mine: Boolean, onLongPress: () -> Unit) {
    val g = Glass.colors
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        fontStyle = FontStyle.Italic,
        color = g.secondaryText,
        textAlign = if (mine) TextAlign.End else TextAlign.Start,
        modifier = Modifier
            .widthIn(max = 320.dp)
            .padding(start = if (mine) 40.dp else 44.dp, end = if (mine) 8.dp else 16.dp, top = 2.dp, bottom = 2.dp)
            .combinedClickable(onClick = {}, onLongClick = onLongPress),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpeechBubble(
    message: Message,
    character: Character?,
    isPlaying: Boolean,
    header: Boolean,
    text: String?,
    media: se.skrivapp.data.Media?,
    onLongPress: () -> Unit,
    onSpeak: () -> Unit,
    onImage: (String) -> Unit,
    onVideo: (String) -> Unit,
) {
    val g = Glass.colors
    val mine = message.sender == Sender.USER
    val nameColor = characterColor(character?.colorIndex ?: 0)
    val shape = RoundedCornerShape(
        topStart = 22.dp, topEnd = 22.dp,
        bottomStart = if (mine) 22.dp else 6.dp, bottomEnd = if (mine) 6.dp else 22.dp,
    )
    val textColor = if (mine) Color.White else g.text
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!mine) {
            // Avatar vid första bubblan; följande bubblor linjeras under den.
            if (header) Avatar(character, 32.dp, Modifier.padding(end = 8.dp)) else Spacer(Modifier.width(40.dp))
        }
        val bubble = when {
            message.error -> Modifier.clip(shape).background(g.danger.copy(alpha = 0.18f))
                .border(1.dp, g.danger.copy(alpha = 0.4f), shape)
            mine -> Modifier.clip(shape)
                .background(Brush.verticalGradient(listOf(g.myBubble.copy(alpha = 0.88f), g.myBubble)))
                .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.05f))), shape)
            else -> Modifier.glass(g, shape)
        }
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .then(bubble)
                .combinedClickable(onClick = {}, onLongClick = onLongPress)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            if (!mine && header) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(character?.name ?: "Okänd", color = nameColor, fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f, fill = false))
                    if (message.text.isNotBlank() && !message.pending) {
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier.size(24.dp).clip(CircleShape).clickable(onClick = onSpeak),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (isPlaying) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                "Läs upp", modifier = Modifier.size(15.dp),
                                tint = if (isPlaying) g.accent else g.secondaryText,
                            )
                        }
                    }
                }
            }
            media?.takeIf { it.pending }?.let { m ->
                // Bilden/videon byggs i bakgrunden – visas här när den är klar.
                Row(
                    Modifier
                        .padding(vertical = 6.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(textColor.copy(alpha = 0.08f))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = textColor.copy(alpha = 0.7f))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (m.type == MediaType.IMAGE) "Skapar bild…" else "Skapar video…",
                        style = MaterialTheme.typography.bodyMedium, color = textColor.copy(alpha = 0.8f),
                    )
                }
            }
            media?.takeIf { !it.pending }?.let { m ->
                Box(
                    Modifier
                        .padding(vertical = 6.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .clickable { if (m.type == MediaType.IMAGE) onImage(m.path) else onVideo(m.path) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (m.type == MediaType.IMAGE) {
                        AsyncImage(
                            model = File(m.path), contentDescription = m.prompt,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                        )
                    } else {
                        Column(
                            Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.size(56.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))
                                    .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Default.PlayArrow, "Spela video", tint = Color.White, modifier = Modifier.size(32.dp)) }
                        }
                    }
                }
                if (m.prompt.isNotBlank()) {
                    Text(m.prompt, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
                        color = textColor.copy(alpha = 0.7f), maxLines = 3)
                }
            }
            when {
                text != null -> Text(text, style = MaterialTheme.typography.bodyLarge, color = textColor)
                message.pending && media == null -> TypingDots()
            }
        }
    }
}

@Composable
private fun TypingDots() {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Glass.colors.secondaryText)
        Spacer(Modifier.width(8.dp))
        Text("skriver…", style = MaterialTheme.typography.bodySmall, color = Glass.colors.secondaryText)
    }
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
    val g = Glass.colors
    var text by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Box {
            Box(
                Modifier.size(48.dp).frosted(CircleShape).clickable { menu = true },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Add, "Mer", tint = g.text, modifier = Modifier.size(24.dp)) }
            GlassMenu(expanded = menu, onDismissRequest = { menu = false }) {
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
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .frosted(RoundedCornerShape(24.dp))
                .padding(start = 18.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                if (text.isEmpty()) {
                    Text("Meddelande", style = MaterialTheme.typography.bodyLarge, color = g.secondaryText)
                }
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    maxLines = 5,
                    textStyle = MaterialTheme.typography.bodyLarge.merge(TextStyle(color = g.text)),
                    cursorBrush = SolidColor(g.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val sendColor = if (busy) g.danger else g.accent
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(sendColor)
                    .clickable {
                        if (busy) onStop() else { onSend(text); text = "" }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (busy) Icons.Default.Stop else Icons.Default.ArrowUpward,
                    if (busy) "Stoppa" else "Skicka", tint = Color.White, modifier = Modifier.size(22.dp),
                )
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
    val g = Glass.colors
    var prompt by remember { mutableStateOf("") }
    var sender by remember { mutableStateOf<String?>(null) }
    val what = if (type == MediaType.IMAGE) "bild" else "video"
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Generera $what") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassTextField(
                    value = prompt, onValueChange = { prompt = it },
                    label = "Beskrivning", placeholder = "Tomt = AI:n beskriver scenen",
                    singleLine = false, minLines = 3, maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Text("Skickas av", style = MaterialTheme.typography.labelMedium, color = g.secondaryText)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { GlassPill("Mig", sender == null, { sender = null }) }
                    items(participants, key = { it.id }) { p ->
                        GlassPill(p.name, sender == p.id, { sender = p.id }, leading = { Avatar(p, 22.dp) })
                    }
                }
                if (type == MediaType.VIDEO) {
                    Text("Video tar ofta 1–5 minuter och kostar mer än bilder.",
                        style = MaterialTheme.typography.bodySmall, color = g.secondaryText)
                }
            }
        },
        confirmButton = { GlassTextButton(onClick = { onGenerate(prompt, sender) }) { Text("Generera") } },
        dismissButton = { GlassTextButton(onClick = onDismiss) { Text("Avbryt") } },
    )
}

@Composable
private fun SystemPromptDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Chattens systemprompt") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Instruktioner som alla karaktärer i den här chatten följer, utöver den gemensamma " +
                        "systemprompten i Inställningar.",
                    style = MaterialTheme.typography.bodySmall, color = Glass.colors.secondaryText,
                )
                GlassTextField(
                    value = text, onValueChange = { text = it },
                    placeholder = "T.ex. \"Det här är ett skräckäventyr. Var mörka och spända.\"",
                    singleLine = false, minLines = 4, maxLines = 12,
                )
            }
        },
        confirmButton = { GlassTextButton(onClick = { onSave(text.trim()) }) { Text("Spara") } },
        dismissButton = { GlassTextButton(onClick = onDismiss) { Text("Avbryt") } },
    )
}

@Composable
private fun SceneDialog(chat: Chat, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var title by remember { mutableStateOf(chat.title) }
    var scenario by remember { mutableStateOf(chat.scenario) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Namn och scen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassTextField(value = title, onValueChange = { title = it }, label = "Namn")
                GlassTextField(
                    value = scenario, onValueChange = { scenario = it },
                    label = "Scen eller bakgrund", singleLine = false, minLines = 3, maxLines = 8,
                )
            }
        },
        confirmButton = { GlassTextButton(onClick = { onSave(title, scenario) }) { Text("Spara") } },
        dismissButton = { GlassTextButton(onClick = onDismiss) { Text("Avbryt") } },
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
    val g = Glass.colors
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Meddelande") },
        text = {
          Column(
              Modifier.verticalScroll(rememberScrollState()),
              verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            // Vem/vad skapade meddelandet?
            if (message.sender == Sender.USER && message.media == null) {
                OriginCard(listOf("Text" to Origin("Du", detail = if (message.edited) "redigerat" else "")), created = message.timestamp)
            } else {
                val rows = buildList {
                    if (message.text.isNotBlank()) {
                        add("Text" to (if (message.sender == Sender.USER) Origin("Du") else message.origin))
                    }
                    message.media?.let { add((if (it.type == MediaType.IMAGE) "Bild" else "Video") to it.origin) }
                    if (message.audioPath != null) add("Röst" to message.audioOrigin)
                }
                OriginCard(
                    rows,
                    created = message.timestamp,
                    extra = if (message.edited) "Texten har redigerats av dig i efterhand." else null,
                )
            }
            Column(Modifier.glass(g, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp)) {
                val rows = buildList<Pair<String, () -> Unit>> {
                    if (message.text.isNotBlank()) {
                        add("Kopiera" to { clipboard.setText(AnnotatedString(message.text)) })
                        add("Läs upp" to onSpeak)
                        add("Redigera" to onEdit)
                    }
                    if (isLast && message.sender == Sender.CHARACTER && message.media == null) {
                        add("Generera nytt svar" to onRegenerate)
                    }
                }
                rows.forEach { (label, action) ->
                    ActionRow(label) { action(); onDismiss() }
                    Hairline()
                }
                ActionRow("Radera", g.danger) { onDelete(); onDismiss() }
            }
          }
        },
        confirmButton = { GlassTextButton(onClick = onDismiss) { Text("Stäng") } },
    )
}

@Composable
private fun ActionRow(label: String, color: Color = Glass.colors.text, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.bodyLarge,
        color = color,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
    )
}

@Composable
private fun EditMessageDialog(message: Message, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(message.text) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Redigera") },
        text = { GlassTextField(value = text, onValueChange = { text = it }, singleLine = false, minLines = 3, maxLines = 10) },
        confirmButton = { GlassTextButton(onClick = { onSave(text) }) { Text("Spara") } },
        dismissButton = { GlassTextButton(onClick = onDismiss) { Text("Avbryt") } },
    )
}
