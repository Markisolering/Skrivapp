package se.skrivapp.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import se.skrivapp.data.Chat
import se.skrivapp.data.Character
import se.skrivapp.data.Sender

private var autoChecked = false

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatListScreen(
    openChat: (String) -> Unit,
    openCharacters: () -> Unit,
    openSettings: () -> Unit,
) {
    val application = app()
    val repo = application.repo
    val updater = application.updater
    val update by updater.available.collectAsState()
    var showUpdate by remember { mutableStateOf(false) }
    // Sök tyst efter ny version en gång per appstart.
    LaunchedEffect(Unit) {
        if (updater.hasToken && !autoChecked) {
            autoChecked = true
            runCatching { updater.check() }
        }
    }
    val chats by repo.chats.collectAsState()
    val characters by repo.characters.collectAsState()
    var showNew by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Chat?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Skrivapp") },
                actions = {
                    IconButton(onClick = { showUpdate = true }) {
                        BadgedBox(badge = { if (update != null) Badge() }) {
                            Icon(Icons.Default.SystemUpdate, "Uppdatera appen")
                        }
                    }
                    IconButton(onClick = openCharacters) { Icon(Icons.Default.Groups, "Karaktärer") }
                    IconButton(onClick = openSettings) { Icon(Icons.Default.Settings, "Inställningar") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showNew = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Ny chatt") },
            )
        },
    ) { padding ->
      Column(Modifier.fillMaxSize().padding(padding)) {
        update?.let { u ->
            Card(
                onClick = { showUpdate = true },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.SystemUpdate, null)
                    Text("Ny version finns: ${u.versionName}", Modifier.weight(1f).padding(start = 12.dp))
                    Text("Uppdatera", color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (chats.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Inga chattar ännu.\n\nSkapa eller redigera karaktärer med gruppikonen uppe till höger, " +
                        "lägg in dina API-nycklar under Inställningar och starta sedan en ny chatt.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(chats, key = { it.id }) { chat ->
                    ChatCard(
                        chat = chat,
                        characters = characters,
                        modifier = Modifier.combinedClickable(
                            onClick = { openChat(chat.id) },
                            onLongClick = { toDelete = chat },
                        ),
                    )
                }
            }
        }
      }
    }

    if (showUpdate) {
        UpdateDialog(onDismiss = { showUpdate = false }, openSettings = { showUpdate = false; openSettings() })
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
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Radera chatt?") },
            text = { Text("\"${chat.title}\" och alla dess bilder, videor och ljud raderas.") },
            confirmButton = {
                TextButton(onClick = { repo.deleteChat(chat.id); toDelete = null }) { Text("Radera") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Avbryt") } },
        )
    }
}

@Composable
private fun ChatCard(chat: Chat, characters: List<Character>, modifier: Modifier) {
    val participants = chat.participantIds.mapNotNull { id -> characters.firstOrNull { it.id == id } }
    val last = chat.messages.lastOrNull()
    val lastText = when {
        last == null -> "Ingen konversation ännu"
        last.media != null -> "📎 ${last.media.prompt}"
        else -> {
            val who = if (last.sender == Sender.USER) "Du" else characters.firstOrNull { it.id == last.characterId }?.name
            "${who ?: ""}: ${last.text}"
        }
    }
    Card(modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(56.dp)) {
                participants.take(3).forEachIndexed { i, c ->
                    Avatar(c, 32.dp, Modifier.padding(start = (i * 12).dp))
                }
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text(chat.title.ifBlank { "Namnlös chatt" }, style = MaterialTheme.typography.titleMedium)
                Text(
                    participants.joinToString(", ") { it.name }.ifBlank { "Inga deltagare" },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    lastText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ny chatt") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    label = { Text("Namn på chatten") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                OutlinedTextField(
                    value = scenario, onValueChange = { scenario = it },
                    label = { Text("Scen / bakgrund (valfritt)") }, minLines = 2, maxLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Text("Vilka ska vara med?", style = MaterialTheme.typography.titleSmall)
                if (characters.isEmpty()) {
                    TextButton(onClick = openCharacters) { Text("Skapa en karaktär först") }
                } else {
                    CharacterChecklist(characters, selected)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.isNotEmpty(),
                onClick = {
                    val ids = characters.map { it.id }.filter { it in selected }
                    val names = characters.filter { it.id in ids }.joinToString(", ") { it.name }
                    onCreate(Chat(title = title.ifBlank { names }, scenario = scenario, participantIds = ids, activeIds = ids))
                },
            ) { Text("Starta") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Avbryt") } },
    )
}
