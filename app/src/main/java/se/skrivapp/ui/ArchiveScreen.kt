package se.skrivapp.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import se.skrivapp.data.ArchiveEntry
import se.skrivapp.data.MediaType
import se.skrivapp.studio.Studio
import se.skrivapp.ui.theme.Glass
import java.io.File

private const val ALL = "all"

/** Alla genererade bilder och videor i appen. Raderas de här försvinner de överallt. */
@Composable
fun ArchiveScreen(back: () -> Unit, openChat: (String) -> Unit) {
    val repo = app().repo
    val chats by repo.chats.collectAsState()
    val studioItems by repo.studio.collectAsState()
    val kept by repo.kept.collectAsState()
    val characters by repo.characters.collectAsState()
    val g = Glass.colors
    val snackbar = remember { SnackbarHostState() }

    var filter by rememberSaveable { mutableStateOf(ALL) }
    val selected = remember { mutableStateListOf<String>() }
    var show by remember { mutableStateOf<ArchiveEntry?>(null) }
    var confirm by remember { mutableStateOf<Set<String>?>(null) }

    val all = remember(chats, studioItems, kept) {
        repo.archive(chats, studioItems, kept).filter { File(it.media.path).exists() }
    }
    val entries = when (filter) {
        MediaType.IMAGE.name -> all.filter { it.media.type == MediaType.IMAGE }
        MediaType.VIDEO.name -> all.filter { it.media.type == MediaType.VIDEO }
        else -> all
    }
    val selecting = selected.isNotEmpty()

    GlassScaffold(
        title = if (selecting) "${selected.size} valda" else "Arkiv",
        subtitle = if (selecting) null else "${all.size} bilder och videor",
        onBack = if (selecting) ({ selected.clear() }) else back,
        actions = {
            if (selecting) {
                GlassIconButton(Icons.Default.Close, "Avmarkera", { selected.clear() })
                GlassIconButton(Icons.Default.Delete, "Radera valda", { confirm = selected.toSet() }, tint = g.danger)
            }
        },
        snackbar = snackbar,
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp, end = 12.dp,
                top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding(),
            ),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(span = { GridItemSpan(3) }) {
                Column(Modifier.padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassSegmented(
                        listOf(ALL to "Alla", MediaType.IMAGE.name to "Bilder", MediaType.VIDEO.name to "Videor"),
                        filter, { filter = it },
                    )
                    Text(
                        if (selecting) "Tryck för att välja fler, eller på papperskorgen för att radera."
                        else "Tryck för att visa. Håll in för att välja flera och radera.",
                        style = MaterialTheme.typography.bodySmall, color = g.secondaryText,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
            }
            if (entries.isEmpty()) {
                item(span = { GridItemSpan(3) }) {
                    Text(
                        "Här samlas alla bilder och videor som skapas i chattarna och i Studio.",
                        style = MaterialTheme.typography.bodyLarge, color = g.secondaryText,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(entries, key = { it.media.path }) { entry ->
                val path = entry.media.path
                ArchiveTile(
                    entry = entry,
                    selected = path in selected,
                    onClick = {
                        if (selecting) {
                            if (path in selected) selected.remove(path) else selected.add(path)
                        } else {
                            show = entry
                        }
                    },
                    onLongClick = { if (path !in selected) selected.add(path) },
                )
            }
        }
    }

    show?.let { entry ->
        ArchiveItemDialog(
            entry = entry,
            people = entry.media.people.mapNotNull { id -> characters.firstOrNull { it.id == id }?.name },
            onDismiss = { show = null },
            onOpenChat = entry.chatId?.let { id -> { show = null; openChat(id) } },
            onDelete = { show = null; confirm = setOf(entry.media.path) },
            snackbar = snackbar,
        )
    }

    confirm?.let { paths ->
        val inChats = all.count { it.media.path in paths && it.chatId != null }
        GlassAlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (paths.size == 1) "Radera bilden?" else "Radera ${paths.size} bilder/videor?") },
            text = {
                Text(
                    "De tas bort överallt i appen" +
                        (if (inChats > 0) ", även ur chattarna (texten i meddelandena finns kvar)" else "") +
                        ". Det går inte att ångra.",
                )
            },
            confirmButton = {
                GlassTextButton(onClick = {
                    repo.deleteMedia(paths)
                    selected.removeAll(paths)
                    confirm = null
                }) { Text("Radera", color = g.danger) }
            },
            dismissButton = { GlassTextButton(onClick = { confirm = null }) { Text("Avbryt") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArchiveTile(entry: ArchiveEntry, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val g = Glass.colors
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.85f))
            .border(if (selected) 3.dp else 1.dp, if (selected) g.accent else g.rimTop, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        if (entry.media.type == MediaType.IMAGE) {
            AsyncImage(
                model = File(entry.media.path), contentDescription = entry.media.prompt,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Default.PlayArrow, "Video", tint = Color.White, modifier = Modifier.size(36.dp))
        }
        if (selected) {
            Box(Modifier.fillMaxSize().background(g.accent.copy(alpha = 0.25f)))
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(g.accent)
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
        }
    }
}

@Composable
private fun ArchiveItemDialog(
    entry: ArchiveEntry,
    people: List<String>,
    onDismiss: () -> Unit,
    onOpenChat: (() -> Unit)?,
    onDelete: () -> Unit,
    snackbar: SnackbarHostState,
) {
    val g = Glass.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var play by remember { mutableStateOf(false) }
    val isImage = entry.media.type == MediaType.IMAGE
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(entry.source, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black)
                        .combinedClickableCompat { play = true },
                    contentAlignment = Alignment.Center,
                ) {
                    if (isImage) {
                        AsyncImage(
                            model = File(entry.media.path), contentDescription = entry.media.prompt,
                            contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        Icon(Icons.Default.PlayArrow, "Spela", tint = Color.White, modifier = Modifier.padding(32.dp).size(48.dp))
                    }
                }
                OriginCard(
                    listOf((if (isImage) "Bild" else "Video") to entry.media.origin),
                    created = entry.createdAt,
                    extra = people.takeIf { it.isNotEmpty() }?.let { "Med på bilden: ${it.joinToString(", ")}" },
                )
                if (entry.media.prompt.isNotBlank()) {
                    Text(entry.media.prompt, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
                        color = g.secondaryText, maxLines = 5, overflow = TextOverflow.Ellipsis)
                }
                Column(Modifier.glass(g, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp)) {
                    if (onOpenChat != null) {
                        DialogAction("Öppna chatten") { onOpenChat() }
                        Hairline()
                    }
                    DialogAction("Spara i telefonens galleri") {
                        scope.launch {
                            val msg = runCatching { Studio.saveToGallery(context, File(entry.media.path), entry.media.type) }
                                .fold({ "Sparad i galleriet (mappen Skrivapp)" }, { "Kunde inte spara: ${it.message}" })
                            onDismiss()
                            snackbar.showSnackbar(msg)
                        }
                    }
                    Hairline()
                    DialogAction("Radera överallt", g.danger) { onDelete() }
                }
            }
        },
        confirmButton = { GlassTextButton(onClick = onDismiss) { Text("Stäng") } },
    )
    if (play) {
        if (isImage) ImageDialog(entry.media.path) { play = false } else VideoDialog(entry.media.path) { play = false }
    }
}

/** Enkel klickmodifierare (utan långtryck) för förhandsvisningen. */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)
