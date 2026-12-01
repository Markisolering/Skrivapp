package se.skrivapp.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Enkel lokal lagring som JSON-filer i appens privata katalog.
 * Allt hålls i minnet som StateFlows och sparas i bakgrunden.
 */
class Repository(private val root: File) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()

    private val charactersFile get() = File(root, "characters.json")
    private val settingsFile get() = File(root, "settings.json")
    private val chatsDir get() = File(root, "chats").apply { mkdirs() }
    val mediaDir: File get() = File(root, "media").apply { mkdirs() }

    private val _characters = MutableStateFlow<List<Character>>(emptyList())
    val characters: StateFlow<List<Character>> = _characters

    private val _chats = MutableStateFlow<List<Chat>>(emptyList())
    val chats: StateFlow<List<Chat>> = _chats

    private val studioFile get() = File(root, "studio.json")
    private val _studio = MutableStateFlow<List<StudioItem>>(emptyList())
    val studio: StateFlow<List<StudioItem>> = _studio

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings

    /** Läser in allt från disk. Anropas en gång vid start. */
    fun load() {
        _settings.value = runCatching {
            json.decodeFromString(AppSettings.serializer(), settingsFile.readText())
        }.getOrDefault(AppSettings()).let { s ->
            // Byt ut pensionerade modeller (t.ex. gpt-image-1) mot nya.
            RETIRED_MODELS[s.imageModel]?.let { s.copy(imageModel = it) } ?: s
        }

        val chars = runCatching {
            json.decodeFromString(ListSerializer(Character.serializer()), charactersFile.readText())
        }.getOrNull()
        _characters.value = chars ?: defaultCharacters().also { saveCharacters(it) }

        _studio.value = runCatching {
            json.decodeFromString(ListSerializer(StudioItem.serializer()), studioFile.readText())
        }.getOrDefault(emptyList())

        _chats.value = chatsDir.listFiles { f -> f.extension == "json" }.orEmpty()
            .mapNotNull { f ->
                runCatching { json.decodeFromString(Chat.serializer(), f.readText()) }.getOrNull()
            }
            // Meddelanden som höll på att skrivas när appen stängdes.
            .map { c -> c.copy(messages = c.messages.map { m -> if (m.pending) m.copy(pending = false) else m }) }
            .sortedByDescending { it.updatedAt }
    }

    // ---------- Inställningar ----------

    fun saveSettings(s: AppSettings) {
        _settings.value = s
        write(settingsFile, json.encodeToString(AppSettings.serializer(), s))
    }

    // ---------- Karaktärer ----------

    fun character(id: String?): Character? = _characters.value.firstOrNull { it.id == id }

    fun upsertCharacter(c: Character) {
        _characters.update { list ->
            if (list.any { it.id == c.id }) list.map { if (it.id == c.id) c else it } else list + c
        }
        saveCharacters(_characters.value)
    }

    fun deleteCharacter(id: String) {
        _characters.update { list -> list.filterNot { it.id == id } }
        saveCharacters(_characters.value)
        // Ta bort karaktären ur chattar där den deltog.
        _chats.value.filter { id in it.participantIds }.forEach { chat ->
            updateChat(chat.id) {
                it.copy(participantIds = it.participantIds - id, activeIds = it.activeIds - id)
            }
        }
    }

    private fun saveCharacters(list: List<Character>) {
        write(charactersFile, json.encodeToString(ListSerializer(Character.serializer()), list))
    }

    // ---------- Studio ----------

    fun addStudioItem(item: StudioItem) {
        _studio.update { listOf(item) + it }
        saveStudio()
    }

    fun deleteStudioItem(id: String) {
        val item = _studio.value.firstOrNull { it.id == id }
        _studio.update { list -> list.filterNot { it.id == id } }
        saveStudio()
        item?.let { scope.launch { File(it.media.path).delete() } }
    }

    private fun saveStudio() {
        write(studioFile, json.encodeToString(ListSerializer(StudioItem.serializer()), _studio.value))
    }

    // ---------- Arkiv ----------

    /** Alla genererade bilder och videor – från chattarna och Studio – nyast först. */
    fun archive(chats: List<Chat> = _chats.value, studio: List<StudioItem> = _studio.value): List<ArchiveEntry> {
        val fromChats = chats.flatMap { chat ->
            chat.messages.mapNotNull { m ->
                m.media?.let { ArchiveEntry(it, m.timestamp, chat.title.ifBlank { "Chatt" }, chat.id) }
            }
        }
        val fromStudio = studio.map { ArchiveEntry(it.media, it.createdAt, "Studio", null) }
        return (fromChats + fromStudio)
            .distinctBy { it.media.path }
            .sortedByDescending { it.createdAt }
    }

    /**
     * Raderar bilder/videor överallt: filerna, i chattarna (meddelanden som bara var
     * bilden tas bort, annars behålls texten) och i Studio.
     */
    fun deleteMedia(paths: Set<String>) {
        if (paths.isEmpty()) return
        _chats.value.filter { c -> c.messages.any { it.media?.path in paths } }.forEach { chat ->
            updateChat(chat.id) { c ->
                c.copy(messages = c.messages.mapNotNull { m ->
                    when {
                        m.media?.path !in paths -> m
                        m.text.isBlank() -> null
                        else -> m.copy(media = null)
                    }
                })
            }
        }
        if (_studio.value.any { it.media.path in paths }) {
            _studio.update { list -> list.filterNot { it.media.path in paths } }
            saveStudio()
        }
        scope.launch { paths.forEach { File(it).delete() } }
    }

    // ---------- Chattar ----------

    fun chat(id: String): Chat? = _chats.value.firstOrNull { it.id == id }

    fun createChat(chat: Chat) {
        _chats.update { listOf(chat) + it }
        saveChat(chat)
    }

    /**
     * Uppdaterar en chatt. Med [persist] = false sparas den bara i minnet
     * (används för strömmande text, som sparas när svaret är klart).
     */
    fun updateChat(id: String, persist: Boolean = true, transform: (Chat) -> Chat) {
        var updated: Chat? = null
        _chats.update { list ->
            list.map { if (it.id == id) transform(it).also { c -> updated = c } else it }
        }
        if (persist) updated?.let { saveChat(it) }
    }

    fun touchAndSort() {
        _chats.update { list -> list.sortedByDescending { it.updatedAt } }
    }

    fun deleteChat(id: String) {
        val chat = chat(id)
        _chats.update { list -> list.filterNot { it.id == id } }
        scope.launch {
            writeLock.withLock {
                File(chatsDir, "$id.json").delete()
                // Radera mediefiler som hörde till chatten.
                chat?.messages?.forEach { m ->
                    m.media?.path?.let { File(it).delete() }
                    m.audioPath?.let { File(it).delete() }
                }
            }
        }
    }

    private fun saveChat(chat: Chat) {
        write(File(chatsDir, "${chat.id}.json"), json.encodeToString(Chat.serializer(), chat))
    }

    private fun write(file: File, content: String) {
        scope.launch {
            writeLock.withLock {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(content)
                tmp.renameTo(file)
            }
        }
    }

    fun newMediaFile(extension: String): File = File(mediaDir, "${newId()}.$extension")

    private fun defaultCharacters() = listOf(
        Character(
            name = "Astrid",
            persona = "Astrid är en kvick och lätt sarkastisk bibliotekarie i 40-årsåldern som älskar " +
                "deckare och kaffe. Hon är varm innerst inne, men visar det sällan. Hon pratar " +
                "kort och träffsäkert och gillar att retas.",
            appearance = "a woman in her forties with short silver hair, round glasses and a green cardigan",
            voice = "coral",
            colorIndex = 0,
            gender = Gender.FEMALE,
        ),
        Character(
            name = "Viktor",
            persona = "Viktor är en gammal, buttert godhjärtad sjökapten som seglat alla världens hav. " +
                "Han berättar gärna överdrivna historier, använder sjömansuttryck och har åsikter " +
                "om allt.",
            appearance = "a weathered old sea captain with a white beard, navy coat and captain's hat",
            voice = "onyx",
            colorIndex = 2,
            gender = Gender.MALE,
        ),
    )
}
