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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import se.skrivapp.data.MediaType
import se.skrivapp.data.StudioItem
import se.skrivapp.studio.Studio
import se.skrivapp.studio.StudioJob
import se.skrivapp.ui.theme.Glass
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Fristående bild- och videogenerering. */
@Composable
fun StudioScreen(back: () -> Unit) {
    val application = app()
    val studio = application.studio
    val items by application.repo.studio.collectAsState()
    val jobs by studio.jobs.collectAsState()
    val characters by application.repo.characters.collectAsState()
    val settings by application.repo.settings.collectAsState()
    val g = Glass.colors
    val snackbar = remember { SnackbarHostState() }

    var type by rememberSaveable { mutableStateOf(MediaType.IMAGE) }
    var prompt by rememberSaveable { mutableStateOf("") }
    val withCharacters = remember { mutableStateListOf<String>() }
    var show by remember { mutableStateOf<StudioItem?>(null) }
    var info by remember { mutableStateOf<StudioItem?>(null) }

    // Vilken AI som används just nu (uppdateras när inställningarna ändras).
    val target = remember(type, settings) { application.ai.mediaTarget(type) }

    fun fullPrompt(): String {
        val looks = characters.filter { it.id in withCharacters }
            .joinToString("; ") { c -> "${c.name}: ${c.appearance.ifBlank { c.persona.take(150) }}" }
        return listOf(prompt.trim(), looks.takeIf { it.isNotBlank() }?.let { "Characters: $it" })
            .filterNotNull().filter { it.isNotBlank() }.joinToString(". ")
    }

    GlassScaffold(title = "Studio", onBack = back, snackbar = snackbar) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding(),
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ---- Skapa
            item(span = { GridItemSpan(2) }) {
                GlassSection(footer = "Skapas med ${target.label()}. Byt under Inställningar → Allmänt.") {
                    Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        GlassSegmented(
                            listOf(MediaType.IMAGE.name to "Bild", MediaType.VIDEO.name to "Video"),
                            type.name,
                            { type = MediaType.valueOf(it) },
                        )
                        GlassTextField(
                            value = prompt, onValueChange = { prompt = it },
                            placeholder = if (type == MediaType.IMAGE) "Beskriv bilden du vill ha…" else "Beskriv videon du vill ha…",
                            singleLine = false, minLines = 3, maxLines = 8,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        )
                        if (characters.isNotEmpty()) {
                            Text("Ta med karaktärer", style = MaterialTheme.typography.labelMedium, color = g.secondaryText)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(characters, key = { it.id }) { c ->
                                    val on = c.id in withCharacters
                                    GlassPill(c.name, on, {
                                        if (on) withCharacters.remove(c.id) else withCharacters.add(c.id)
                                    }, leading = { Avatar(c, 22.dp) })
                                }
                            }
                        }
                        GlassButton(
                            if (type == MediaType.IMAGE) "Skapa bild" else "Skapa video",
                            icon = Icons.Default.AutoAwesome, prominent = true,
                            enabled = prompt.isNotBlank() || withCharacters.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                // Porträtt för första valda karaktären (Ex-Human använder det för att få personen lik).
                                val face = characters.firstOrNull { it.id in withCharacters && it.avatarPath != null }
                                    ?.avatarPath?.let { File(it) }
                                studio.generate(type, fullPrompt(), identity = face)
                            },
                        )
                    }
                }
            }

            // ---- Pågående
            items(jobs, key = { it.id }, span = { GridItemSpan(2) }) { job ->
                JobCard(job, onDismiss = { studio.dismiss(job.id) }, onRetry = { studio.retry(job) })
            }

            // ---- Galleri
            if (items.isNotEmpty()) {
                item(span = { GridItemSpan(2) }) {
                    Text(
                        "GALLERI", style = MaterialTheme.typography.labelSmall, color = g.secondaryText,
                        modifier = Modifier.padding(start = 18.dp, top = 8.dp),
                    )
                }
            } else if (jobs.isEmpty()) {
                item(span = { GridItemSpan(2) }) {
                    Text(
                        "Det du skapar här sparas i ett galleri. Håll fingret på en bild för att se vilken AI som gjorde den.",
                        style = MaterialTheme.typography.bodyMedium, color = g.secondaryText,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
            }
            items(items, key = { it.id }) { item ->
                GalleryTile(item, onClick = { show = item }, onLongClick = { info = item })
            }
        }
    }

    show?.let { item ->
        if (item.media.type == MediaType.IMAGE) ImageDialog(item.media.path) { show = null }
        else VideoDialog(item.media.path) { show = null }
    }
    info?.let { item ->
        StudioItemDialog(
            item,
            onDismiss = { info = null },
            onReuse = { prompt = item.media.prompt; type = item.media.type; withCharacters.clear(); info = null },
            onAnimate = { studio.animate(item, prompt); info = null },
            onDelete = { application.repo.deleteStudioItem(item.id); info = null },
            snackbar = snackbar,
        )
    }
}

@Composable
private fun JobCard(job: StudioJob, onDismiss: () -> Unit, onRetry: () -> Unit) {
    val g = Glass.colors
    GlassCard {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (job.error == null) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = g.accent)
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(job.status, style = MaterialTheme.typography.titleSmall,
                    color = if (job.error != null) g.danger else g.text)
                Text(job.error ?: job.prompt, style = MaterialTheme.typography.bodySmall, color = g.secondaryText,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (job.error != null) GlassIconButton(Icons.Default.Refresh, "Försök igen", onRetry, size = 36.dp, iconSize = 18.dp)
            Spacer(Modifier.width(6.dp))
            GlassIconButton(Icons.Default.Close, if (job.error != null) "Ta bort" else "Avbryt", onDismiss, size = 36.dp, iconSize = 18.dp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryTile(item: StudioItem, onClick: () -> Unit, onLongClick: () -> Unit) {
    val g = Glass.colors
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(if (item.media.type == MediaType.VIDEO) 0.75f else 1f)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.85f))
            .border(1.dp, g.rimTop, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        if (item.media.type == MediaType.IMAGE) {
            AsyncImage(
                model = File(item.media.path), contentDescription = item.media.prompt,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(12.dp)) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))
                        .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.PlayArrow, "Spela", tint = Color.White, modifier = Modifier.size(28.dp)) }
                Text(
                    item.media.prompt, color = Color.White.copy(alpha = 0.8f), maxLines = 3,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun StudioItemDialog(
    item: StudioItem,
    onDismiss: () -> Unit,
    onReuse: () -> Unit,
    onAnimate: () -> Unit,
    onDelete: () -> Unit,
    snackbar: SnackbarHostState,
) {
    val g = Glass.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (item.media.type == MediaType.IMAGE) "Bild" else "Video") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OriginCard(
                    listOf(
                        (if (item.media.type == MediaType.IMAGE) "Bild" else "Video") to item.media.origin,
                    ),
                    created = item.createdAt,
                )
                Text(item.media.prompt, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
                    color = g.secondaryText, maxLines = 8, overflow = TextOverflow.Ellipsis)
                Column(Modifier.glass(g, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp)) {
                    DialogAction("Använd prompten igen") { onReuse() }
                    Hairline()
                    if (item.media.type == MediaType.IMAGE) {
                        DialogAction("Gör en video av bilden") { onAnimate() }
                        Hairline()
                    }
                    DialogAction("Spara i telefonens galleri") {
                        scope.launch {
                            val msg = runCatching { Studio.saveToGallery(context, File(item.media.path), item.media.type) }
                                .fold({ "Sparad i galleriet (mappen Skrivapp)" }, { "Kunde inte spara: ${it.message}" })
                            onDismiss()
                            snackbar.showSnackbar(msg)
                        }
                    }
                    Hairline()
                    DialogAction("Radera", g.danger) { onDelete() }
                }
            }
        },
        confirmButton = { GlassTextButton(onClick = onDismiss) { Text("Stäng") } },
    )
}

/** Visar vilken AI som skapat något. Används både i chatten och i Studio. */
@Composable
fun OriginCard(rows: List<Pair<String, se.skrivapp.data.Origin?>>, created: Long? = null, extra: String? = null) {
    val g = Glass.colors
    Column(
        Modifier
            .fillMaxWidth()
            .glass(g, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("SKAPAT AV", style = MaterialTheme.typography.labelSmall, color = g.secondaryText)
        rows.forEach { (what, origin) ->
            Row {
                Text(what, style = MaterialTheme.typography.bodyMedium, color = g.secondaryText, modifier = Modifier.width(64.dp))
                Column {
                    Text(origin?.provider ?: "Okänt", style = MaterialTheme.typography.titleSmall, color = g.text)
                    val sub = listOfNotNull(origin?.model?.takeIf { it.isNotBlank() }, origin?.detail?.takeIf { it.isNotBlank() })
                    if (sub.isNotEmpty()) {
                        Text(sub.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = g.secondaryText)
                    }
                    if (origin == null) {
                        Text("Skapat före den här funktionen fanns", style = MaterialTheme.typography.bodySmall, color = g.secondaryText)
                    }
                }
            }
        }
        if (extra != null) Text(extra, style = MaterialTheme.typography.bodySmall, color = g.accent)
        val time = created ?: rows.firstNotNullOfOrNull { it.second?.timestamp }
        if (time != null) {
            Text(
                SimpleDateFormat("d MMM yyyy 'kl.' HH:mm", Locale("sv", "SE")).format(Date(time)),
                style = MaterialTheme.typography.bodySmall, color = g.secondaryText,
            )
        }
    }
}

@Composable
fun DialogAction(label: String, color: Color = Glass.colors.text, onClick: () -> Unit) {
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
