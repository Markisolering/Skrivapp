package se.skrivapp.ui

import android.media.MediaPlayer
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import se.skrivapp.SkrivApp
import se.skrivapp.data.Character
import se.skrivapp.ui.theme.characterColor
import java.io.File

@Composable
fun app(): SkrivApp = LocalContext.current.applicationContext as SkrivApp

@Composable
fun Avatar(character: Character?, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    val color = characterColor(character?.colorIndex ?: 0)
    val path = character?.avatarPath
    if (path != null && File(path).exists()) {
        AsyncImage(
            model = File(path),
            contentDescription = character.name,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(CircleShape),
        )
    } else {
        Box(
            modifier = modifier.size(size).clip(CircleShape)
                .background(androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(androidx.compose.ui.graphics.lerp(color, Color.White, 0.25f), color)
                )),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = character?.name?.firstOrNull()?.uppercase() ?: "?",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = if (size > 56.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium,
            )
        }
    }
}

/** Väljer karaktärer med kryssrutor. */
@Composable
fun CharacterChecklist(
    characters: List<Character>,
    selected: MutableList<String>,
) {
    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
        items(characters, key = { it.id }) { c ->
            val g = se.skrivapp.ui.theme.Glass.colors
            val on = c.id in selected
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { if (on) selected.remove(c.id) else selected.add(c.id) }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
            ) {
                Avatar(c, 36.dp)
                Text(c.name, Modifier.weight(1f).padding(horizontal = 12.dp), color = g.text,
                    style = MaterialTheme.typography.bodyLarge)
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (on) g.accent else Color.Transparent)
                        .border(1.5.dp, if (on) g.accent else g.secondaryText.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (on) androidx.compose.material3.Icon(
                        androidx.compose.material.icons.Icons.Default.Check, null,
                        tint = Color.White, modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun ParticipantsDialog(
    characters: List<Character>,
    initial: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val selected = remember { mutableStateListOf<String>().apply { addAll(initial) } }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Deltagare") },
        text = { CharacterChecklist(characters, selected) },
        confirmButton = {
            GlassTextButton(onClick = { onSave(characters.map { it.id }.filter { it in selected }) }) { Text("Spara") }
        },
        dismissButton = { GlassTextButton(onClick = onDismiss) { Text("Avbryt") } },
    )
}

@Composable
fun ImageDialog(path: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(Color.Black)
                .clickable { onDismiss() },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(model = File(path), contentDescription = null, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun VideoDialog(path: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Color.Black)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        val controller = MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        setVideoPath(path)
                        setOnPreparedListener { mp -> mp.isLooping = true; start() }
                    }
                },
                onRelease = { it.stopPlayback() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 600.dp),
            )
            GlassButton("Stäng", onClick = onDismiss)
        }
    }
}

/** Enkel global ljudspelare för uppläsningar. */
object AudioPlayer {
    private var player: MediaPlayer? = null
    var currentPath: String? = null
        private set

    fun play(path: String, onDone: () -> Unit = {}) {
        stop()
        currentPath = path
        player = MediaPlayer().apply {
            setDataSource(path)
            setOnCompletionListener { stop(); onDone() }
            prepare()
            start()
        }
    }

    /** Spelar upp och väntar tills uppspelningen är klar. */
    suspend fun playAndWait(path: String) {
        kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            try {
                play(path) { if (cont.isActive) cont.resumeWith(Result.success(Unit)) }
            } catch (e: Exception) {
                cont.resumeWith(Result.failure(e))
            }
            cont.invokeOnCancellation { stop() }
        }
    }

    fun stop() {
        player?.runCatching { stop(); release() }
        player = null
        currentPath = null
    }
}
