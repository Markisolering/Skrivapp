package se.skrivapp.studio

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import se.skrivapp.ai.AiService
import se.skrivapp.background.BackgroundWork
import se.skrivapp.data.Media
import se.skrivapp.data.MediaType
import se.skrivapp.data.Repository
import se.skrivapp.data.StudioItem
import se.skrivapp.data.newId
import java.io.File

/** En pågående generering i Studio. */
data class StudioJob(
    val id: String = newId(),
    val type: MediaType,
    val prompt: String,
    val status: String,
    val error: String? = null,
    /** Karaktärer som ska vara med på bilden. */
    val peopleIds: List<String> = emptyList(),
    /** Bild som ska animeras till video. */
    val sourcePath: String? = null,
)

/**
 * Bild- och videogenerering fristående från chattarna. Jobben körs i appens
 * egen scope, så de fortsätter även om man lämnar Studio-skärmen.
 */
class Studio(private val repo: Repository, private val ai: AiService, private val work: BackgroundWork) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val running = mutableMapOf<String, Job>()

    val jobs = MutableStateFlow<List<StudioJob>>(emptyList())

    fun generate(type: MediaType, prompt: String, peopleIds: List<String> = emptyList(), source: File? = null) {
        val job = StudioJob(
            type = type,
            prompt = prompt,
            status = if (type == MediaType.IMAGE) "Genererar bild…" else "Genererar video… (kan ta några minuter)",
            peopleIds = peopleIds,
            sourcePath = source?.absolutePath,
        )
        jobs.update { listOf(job) + it }
        val what = if (type == MediaType.IMAGE) "bild" else "video"
        val token = work.begin("Skapar $what i Studio…")
        running[job.id] = scope.launch {
            var done: String? = null
            try {
                // Lägg till hur de valda karaktärerna ser ut (enligt inställningen för likhet).
                val people = peopleIds.mapNotNull { repo.character(it) }
                val prepared = ai.prepareImage(prompt, chat = null, extraPeople = people)
                val gen = when (type) {
                    MediaType.IMAGE -> ai.generateImage(prepared.prompt, references = prepared.references)
                    MediaType.VIDEO -> ai.generateVideo(prepared.prompt, source, prepared.references) { p ->
                        setStatus(job.id, p); work.update(p)
                    }
                }
                repo.addStudioItem(StudioItem(media = Media(type, gen.file.absolutePath, prompt, gen.origin, prepared.people)))
                jobs.update { list -> list.filterNot { it.id == job.id } }
                done = "Din $what i Studio är klar"
            } catch (e: CancellationException) {
                jobs.update { list -> list.filterNot { it.id == job.id } }
                throw e
            } catch (e: Exception) {
                jobs.update { list ->
                    list.map { if (it.id == job.id) it.copy(error = e.message ?: "Något gick fel", status = "Misslyckades") else it }
                }
                done = "Studio: $what misslyckades"
            } finally {
                running.remove(job.id)
                work.end(token, done)
            }
        }
    }

    private fun setStatus(id: String, status: String) =
        jobs.update { list -> list.map { if (it.id == id) it.copy(status = status) else it } }

    /** Avbryter ett pågående jobb eller tar bort ett misslyckat. */
    fun dismiss(id: String) {
        running.remove(id)?.cancel()
        jobs.update { list -> list.filterNot { it.id == id } }
    }

    fun retry(job: StudioJob) {
        dismiss(job.id)
        generate(job.type, job.prompt, job.peopleIds, job.sourcePath?.let(::File))
    }

    /** Gör en video av en bild i galleriet. */
    fun animate(item: StudioItem, prompt: String) =
        generate(MediaType.VIDEO, prompt.ifBlank { item.media.prompt }, source = File(item.media.path))

    companion object {
        /** Sparar en bild/video i telefonens galleri (Bilder/Skrivapp eller Filmer/Skrivapp). */
        suspend fun saveToGallery(context: Context, file: File, type: MediaType): Unit = withContext(Dispatchers.IO) {
            val isImage = type == MediaType.IMAGE
            val collection = if (isImage) {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "Skrivapp-${System.currentTimeMillis()}.${file.extension}")
                put(MediaStore.MediaColumns.MIME_TYPE, if (isImage) "image/png" else "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val dir = if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_MOVIES
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/Skrivapp")
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values) ?: error("Kunde inte skapa filen i galleriet.")
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: error("Kunde inte skriva till galleriet.")
        }
    }
}
