package se.skrivapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import se.skrivapp.update.UpdateInfo
import java.io.File

private sealed interface UpdateState {
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    data class Ready(val info: UpdateInfo, val file: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** Söker efter, laddar ner och installerar en ny version av appen. */
@Composable
fun UpdateDialog(onDismiss: () -> Unit, openSettings: () -> Unit) {
    val updater = app().updater
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Checking) }
    var job by remember { mutableStateOf<Job?>(null) }
    val context = LocalContext.current
    // Läses om när man kommer tillbaka från Androids inställningar.
    var canInstall by remember { mutableStateOf(updater.canInstall()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { canInstall = updater.canInstall() }

    fun run(block: suspend () -> Unit) {
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = UpdateState.Failed(e.message ?: "Något gick fel.")
            }
        }
    }

    fun check() = run {
        state = UpdateState.Checking
        state = updater.check()?.let { UpdateState.Available(it) } ?: UpdateState.UpToDate
    }

    fun download(info: UpdateInfo) = run {
        state = UpdateState.Downloading(info, 0f)
        val file = updater.download(info) { p -> state = UpdateState.Downloading(info, p) }
        state = UpdateState.Ready(info, file)
    }

    LaunchedEffect(Unit) {
        val known = updater.available.value
        if (known != null) state = UpdateState.Available(known) else check()
    }

    val dismiss = { job?.cancel(); onDismiss() }

    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Uppdatera appen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Installerad version: ${updater.currentVersionName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when (val s = state) {
                    UpdateState.Checking -> CircularProgressIndicator()
                    UpdateState.UpToDate -> Text("Du har redan den senaste versionen.")
                    is UpdateState.Available -> {
                        Text("Ny version finns: ${s.info.versionName}", style = MaterialTheme.typography.titleMedium)
                        if (s.info.notes.isNotBlank()) {
                            Text(s.info.notes.take(600), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    is UpdateState.Downloading -> {
                        Text("Laddar ner ${s.info.versionName}…")
                        LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                    }
                    is UpdateState.Ready -> {
                        if (canInstall) {
                            Text("Klar! Tryck Installera och bekräfta i Androids dialog. Dina chattar och karaktärer finns kvar.")
                        } else {
                            Text(
                                "Android behöver först ditt tillstånd för att Skrivapp ska få installera uppdateringar. " +
                                    "Tryck Ge tillstånd, slå på reglaget och gå sedan tillbaka hit."
                            )
                        }
                    }
                    is UpdateState.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            when (val s = state) {
                is UpdateState.Available -> TextButton(onClick = { download(s.info) }) { Text("Ladda ner") }
                is UpdateState.Ready ->
                    if (canInstall) {
                        TextButton(onClick = {
                            runCatching { updater.install(s.file) }
                                .onFailure { state = UpdateState.Failed(it.message ?: "Kunde inte starta installationen.") }
                        }) { Text("Installera") }
                    } else {
                        TextButton(onClick = { context.startActivity(updater.permissionIntent()) }) { Text("Ge tillstånd") }
                    }
                is UpdateState.Failed ->
                    if (!updater.hasToken) TextButton(onClick = { onDismiss(); openSettings() }) { Text("Inställningar") }
                    else TextButton(onClick = { check() }) { Text("Försök igen") }
                UpdateState.UpToDate -> TextButton(onClick = { check() }) { Text("Sök igen") }
                else -> {}
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Stäng") } },
    )
}
