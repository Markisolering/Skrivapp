package se.skrivapp.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.Sender
import se.skrivapp.ui.theme.Glass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private var autoChecked = false

@Composable
fun ChatListScreen(
    openChat: (String) -> Unit,
    openCharacters: () -> Unit,
    openSettings: () -> Unit,
    openStudio: () -> Unit = {},
    openArchive: () -> Unit = {},
    openScenario: () -> Unit = {},
) {
    val application = app()
    val repo = application.repo
    val updater = application.updater
    val update by updater.available.collectAsState()
    // Sök tyst efter ny version en gång per appstart; en prick på kugghjulet visar om något finns.
    LaunchedEffect(Unit) {
        if (!autoChecked) {
            autoChecked = true
            runCatching { updater.check() }
        }
    }
    val chats by repo.chats.collectAsState()
    val characters by repo.characters.collectAsState()
    var showNew by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Chat?>(null) }
    val g = Glass.colors

    GlassScaffold(
        title = "Chattar",
        actions = {
            GlassIconButton(Icons.Default.PhotoLibrary, "Arkiv – alla bilder och videor", openArchive)
            GlassIconButton(Icons.Default.AutoAwesome, "Studio – skapa bilder och video", openStudio)
            GlassIconButton(Icons.Default.Groups, "Karaktärer", openCharacters)
            GlassIconButton(Icons.Default.Settings, "Inställningar", openSettings, badge = update != null)
        },
        floating = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton("Slumpa", onClick = openScenario, icon = Icons.Default.Casino)
                GlassButton("Ny chatt", onClick = { showNew = true }, prominent = true, icon = Icons.Default.Add)
            }
        },
    ) { padding ->
        if (chats.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                GlassCard {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Välkommen", style = MaterialTheme.typography.headlineSmall, color = g.text)
                        Text(
                            "1. Lägg in dina API-nycklar under Inställningar.\n" +
                                "2. Skapa eller redigera karaktärer.\n" +
                                "3. Starta en chatt och välj vilka som ska vara med.",
                            style = MaterialTheme.typography.bodyLarge, color = g.secondaryText,
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 80.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(chats, key = { it.id }) { chat ->
                    ChatCard(chat, characters, onClick = { openChat(chat.id) }, onLongClick = { toDelete = chat })
                }
            }
        }
    }

    if (showNew) {
        NewChatDialog(
            characters = characters,
            onDismiss = { showNew = false },
            onCreate = { chat ->
                repo.createChat(chat)
                showNew = false
                openChat(chat.id)
            },
            openCharacters = { showNew = false; openCharacters() },
        )
    }

    toDelete?.let { chat ->
        GlassAlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Radera chatt?") },
            text = {
                Text(
                    "\"${chat.title}\" raderas. Bilder och videor från chatten finns kvar i Arkivet, " +
                        "där du kan radera dem separat.",
                )
            },
            confirmButton = {
                GlassTextButton(onClick = { repo.deleteChat(chat.id); toDelete = null }) {
                    Text("Radera", color = g.danger)
                }
            },
            dismissButton = { GlassTextButton(onClick = { toDelete = null }) { Text("Avbryt") } },
        )
    }
}

@Composable
private fun ChatCard(chat: Chat, characters: List<Character>, onClick: () -> Unit, onLongClick: () -> Unit) {
    val g = Glass.colors
    val participants = chat.participantIds.mapNotNull { id -> characters.firstOrNull { it.id == id } }
    val last = chat.messages.lastOrNull { !it.pending }
    val lastText = when {
        last == null -> "Ingen konversation ännu"
        last.media != null && last.text.isBlank() -> "📎 ${last.media.prompt.ifBlank { "Bild" }}"
        else -> {
            val who = if (last.sender == Sender.USER) "Du" else characters.firstOrNull { it.id == last.characterId }?.name
            "${who ?: ""}: ${last.text}"
        }
    }
    GlassCard(onClick = onClick, onLongClick = onLongClick) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(64.dp)) {
                participants.take(3).forEachIndexed { i, c ->
                    Avatar(
                        c, 40.dp,
                        Modifier
                            .padding(start = (i * 12).dp)
                            .border(2.dp, g.rimTop, CircleShape),
                    )
                }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        chat.title.ifBlank { "Namnlös chatt" }, style = MaterialTheme.typography.titleMedium,
                        color = g.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    Text(formatTime(chat.updatedAt), style = MaterialTheme.typography.labelMedium, color = g.secondaryText)
                }
                Text(
                    participants.joinToString(", ") { it.name }.ifBlank { "Inga deltagare" },
                    style = MaterialTheme.typography.labelMedium, color = g.accent, maxLines = 1,
                )
                Text(
                    lastText, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium, color = g.secondaryText,
                )
            }
        }
    }
}

private fun formatTime(t: Long): String {
    val now = System.currentTimeMillis()
    val pattern = if (now - t < 24 * 3600 * 1000L) "HH:mm" else "d MMM"
    return SimpleDateFormat(pattern, Locale("sv", "SE")).format(Date(t))
}

@Composable
private fun NewChatDialog(
    characters: List<Character>,
    onDismiss: () -> Unit,
    onCreate: (Chat) -> Unit,
    openCharacters: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var scenario by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<String>() }

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ny chatt") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassTextField(
                    value = title, onValueChange = { title = it }, label = "Namn",
                    placeholder = "Valfritt",
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                GlassTextField(
                    value = scenario, onValueChange = { scenario = it }, label = "Scen eller bakgrund",
                    placeholder = "T.ex. ett regnigt café i Stockholm", singleLine = false, minLines = 2, maxLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Text("Vilka ska vara med?", style = MaterialTheme.typography.titleSmall, color = Glass.colors.text)
                if (characters.isEmpty()) {
                    GlassTextButton(onClick = openCharacters) { Text("Skapa en karaktär först") }
                } else {
                    CharacterChecklist(characters, selected)
                }
            }
        },
        confirmButton = {
            GlassTextButton(
                enabled = selected.isNotEmpty(),
                onClick = {
                    val ids = characters.map { it.id }.filter { it in selected }
                    val names = characters.filter { it.id in ids }.joinToString(", ") { it.name }
                    onCreate(Chat(title = title.ifBlank { names }, scenario = scenario, participantIds = ids, activeIds = ids))
                },
            ) { Text("Starta") }
        },
        dismissButton = { GlassTextButton(onClick = onDismiss) { Text("Avbryt") } },
    )
}
