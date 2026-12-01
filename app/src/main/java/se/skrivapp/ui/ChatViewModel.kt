package se.skrivapp.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import se.skrivapp.SkrivApp
import se.skrivapp.ai.AiException
import se.skrivapp.ai.ImageTag
import se.skrivapp.ai.PromptBuilder
import java.io.File
import se.skrivapp.data.Chat
import se.skrivapp.data.Media
import se.skrivapp.data.MediaType
import se.skrivapp.data.Message
import se.skrivapp.data.Sender

class ChatViewModel(private val app: SkrivApp, private val chatId: String) : ViewModel() {

    private val repo = app.repo
    private val ai = app.ai

    val chat: StateFlow<Chat?> = repo.chats
        .map { list -> list.firstOrNull { it.id == chatId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.chat(chatId))

    val characters = repo.characters

    /** Vad som pågår just nu, t.ex. "Astrid skriver…". null = inget. */
    val status = MutableStateFlow<String?>(null)
    val error = MutableStateFlow<String?>(null)
    val playingMessageId = MutableStateFlow<String?>(null)

    private var job: Job? = null
    val busy get() = job?.isActive == true

    private fun current(): Chat? = repo.chat(chatId)

    private fun addMessage(m: Message, persist: Boolean = true) {
        repo.updateChat(chatId, persist) { it.copy(messages = it.messages + m, updatedAt = System.currentTimeMillis()) }
        repo.touchAndSort()
    }

    private fun updateMessage(id: String, persist: Boolean = true, f: (Message) -> Message) {
        repo.updateChat(chatId, persist) { c -> c.copy(messages = c.messages.map { if (it.id == id) f(it) else it }) }
    }

    private fun launchTask(block: suspend () -> Unit) {
        if (busy) return
        job = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                error.value = e.message
            } catch (e: Exception) {
                error.value = "Fel: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                status.value = null
                // Avsluta ev. halvfärdiga meddelanden.
                repo.updateChat(chatId) { c ->
                    c.copy(messages = c.messages.mapNotNull { m ->
                        when {
                            !m.pending -> m
                            m.text.isBlank() && m.media == null -> null
                            else -> m.copy(pending = false)
                        }
                    })
                }
            }
        }
    }

    // ------------------------------------------------------------ meddelanden

    fun send(text: String) {
        val chat = current() ?: return
        if (text.isNotBlank()) addMessage(Message(sender = Sender.USER, text = text.trim()))
        if (chat.autoReply) runRound()
    }

    /** Alla aktiva karaktärer svarar i tur och ordning. */
    fun runRound() = launchTask {
        val chat = current() ?: return@launchTask
        val speakers = chat.participantIds.filter { it in chat.activeIds }
        if (speakers.isEmpty()) {
            error.value = "Ingen aktiv karaktär. Tryck på en deltagare överst för att aktivera."
            return@launchTask
        }
        for (id in speakers) replyAs(id)
    }

    /** Låt en specifik karaktär svara. */
    fun askCharacter(characterId: String) = launchTask { replyAs(characterId) }

    private suspend fun replyAs(characterId: String) {
        val speaker = repo.character(characterId) ?: return
        val chat = current() ?: return
        status.value = "${speaker.name} skriver…"
        val msg = Message(sender = Sender.CHARACTER, characterId = speaker.id, pending = true)
        addMessage(msg, persist = false)

        val sb = StringBuilder()
        val result = ai.reply(chat, speaker) { delta ->
            sb.append(delta)
            updateMessage(msg.id, persist = false) { it.copy(text = ImageTag.visible(sb.toString())) }
        }
        // Karaktären kan be om en bild med "[BILD: …]" i sin replik.
        val imagePrompt = ImageTag.prompt(result.text)
        val replyText = ImageTag.strip(result.text)
        val finalText = when {
            replyText.isNotBlank() -> replyText
            imagePrompt != null -> ""
            result.refused -> "(Svaret stoppades av modellens säkerhetsfilter.)"
            else -> "…"
        }
        updateMessage(msg.id) {
            it.copy(
                text = finalText,
                pending = imagePrompt != null && finalText.isBlank(),
                error = result.refused && result.text.isBlank(),
                origin = result.origin,
            )
        }

        if (imagePrompt != null) {
            status.value = "${speaker.name} skickar en bild…"
            try {
                // Är karaktären själv med på bilden används porträttet (om bildtjänsten stöder det).
                val face = speaker.avatarPath?.takeIf { imagePrompt.contains(speaker.name, ignoreCase = true) }?.let { File(it) }
                val gen = ai.generateImage(
                    PromptBuilder.withAppearances(imagePrompt, speaker, current(), repo.characters.value), face,
                )
                updateMessage(msg.id) {
                    it.copy(pending = false, media = Media(MediaType.IMAGE, gen.file.absolutePath, imagePrompt, gen.origin))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateMessage(msg.id) { it.copy(pending = false, text = it.text.ifBlank { "(Bilden kunde inte skapas.)" }) }
                error.value = "${speaker.name} kunde inte skicka bilden: ${e.message}"
            }
        }

        // Ex-Human kan svara med en bild direkt.
        result.image?.let { img ->
            updateMessage(msg.id) {
                it.copy(media = Media(MediaType.IMAGE, img.file.absolutePath, result.imagePrompt.orEmpty(), img.origin))
            }
        }

        if (current()?.autoSpeak == true && result.text.isNotBlank()) {
            status.value = "${speaker.name} pratar…"
            speakInternal(msg.id, waitForEnd = true)
        }
    }

    fun regenerate(messageId: String) {
        val chat = current() ?: return
        val m = chat.messages.firstOrNull { it.id == messageId } ?: return
        val charId = m.characterId ?: return
        repo.updateChat(chatId) { c -> c.copy(messages = c.messages.filterNot { it.id == messageId }) }
        askCharacter(charId)
    }

    fun deleteMessage(messageId: String) {
        val m = current()?.messages?.firstOrNull { it.id == messageId }
        repo.updateChat(chatId) { c -> c.copy(messages = c.messages.filterNot { it.id == messageId }) }
        m?.media?.path?.let { java.io.File(it).delete() }
        m?.audioPath?.let { java.io.File(it).delete() }
    }

    fun editMessage(messageId: String, text: String) {
        updateMessage(messageId) { it.copy(text = text, edited = true, audioPath = null) }
    }

    fun stop() {
        job?.cancel()
        AudioPlayer.stop()
        playingMessageId.value = null
    }

    // ------------------------------------------------------------ röst

    fun speak(messageId: String) {
        if (playingMessageId.value == messageId) {
            AudioPlayer.stop(); playingMessageId.value = null; return
        }
        if (busy) return
        launchTask {
            status.value = "Skapar röst…"
            speakInternal(messageId, waitForEnd = false)
        }
    }

    private suspend fun speakInternal(messageId: String, waitForEnd: Boolean) {
        val m = current()?.messages?.firstOrNull { it.id == messageId } ?: return
        if (m.text.isBlank()) return
        val path = m.audioPath?.takeIf { java.io.File(it).exists() } ?: run {
            val gen = ai.speak(repo.character(m.characterId), stripActions(m.text))
            updateMessage(messageId) { it.copy(audioPath = gen.file.absolutePath, audioOrigin = gen.origin) }
            gen.file.absolutePath
        }
        playingMessageId.value = messageId
        if (waitForEnd) {
            try {
                AudioPlayer.playAndWait(path)
            } finally {
                playingMessageId.value = null
            }
        } else {
            AudioPlayer.play(path) { playingMessageId.value = null }
        }
    }

    /** Tar bort *handlingar* så att de inte läses upp. */
    private fun stripActions(text: String) =
        text.replace(Regex("\\*[^*]+\\*"), " ").replace(Regex("\\s+"), " ").trim().ifBlank { text }

    // ------------------------------------------------------------ bild & video

    /**
     * Genererar en bild eller video och lägger den i chatten.
     * @param prompt egen prompt, eller tom för att låta AI:n beskriva scenen.
     * @param senderId karaktär som "skickar" mediet, eller null för dig själv.
     */
    fun generateMedia(type: MediaType, prompt: String, senderId: String?) = launchTask {
        val chat = current() ?: return@launchTask
        val finalPrompt = prompt.trim().ifBlank {
            status.value = "Beskriver scenen…"
            ai.scenePrompt(chat, forVideo = type == MediaType.VIDEO)
        }
        // Skickas mediet av en karaktär används dess porträtt som utgångspunkt (Ex-Human).
        val face = senderId?.let { repo.character(it)?.avatarPath }?.let { File(it) }
        val gen = when (type) {
            MediaType.IMAGE -> {
                status.value = "Genererar bild…"
                ai.generateImage(finalPrompt, face)
            }
            MediaType.VIDEO -> {
                status.value = "Genererar video… (kan ta några minuter)"
                ai.generateVideo(finalPrompt, identity = face) { p -> status.value = p }
            }
        }
        addMessage(
            Message(
                sender = if (senderId == null) Sender.USER else Sender.CHARACTER,
                characterId = senderId,
                media = Media(type, gen.file.absolutePath, finalPrompt, gen.origin),
            )
        )
    }

    // ------------------------------------------------------------ inställningar för chatten

    fun toggleActive(characterId: String) = repo.updateChat(chatId) { c ->
        val active = if (characterId in c.activeIds) c.activeIds - characterId else c.activeIds + characterId
        c.copy(activeIds = active)
    }

    fun setParticipants(ids: List<String>) = repo.updateChat(chatId) { c ->
        val added = ids - c.participantIds.toSet()
        c.copy(participantIds = ids, activeIds = c.activeIds.filter { it in ids } + added)
    }

    fun setAutoReply(on: Boolean) = repo.updateChat(chatId) { it.copy(autoReply = on) }
    fun setAutoSpeak(on: Boolean) = repo.updateChat(chatId) { it.copy(autoSpeak = on) }
    fun setAllowImages(on: Boolean) = repo.updateChat(chatId) { it.copy(allowImages = on) }

    val headerExpanded = repo.settings.map { it.chatHeaderExpanded }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.settings.value.chatHeaderExpanded)

    fun toggleHeader() = repo.saveSettings(repo.settings.value.let { it.copy(chatHeaderExpanded = !it.chatHeaderExpanded) })
    fun setScene(title: String, scenario: String) =
        repo.updateChat(chatId) { it.copy(title = title, scenario = scenario) }

    fun clearMessages() = repo.updateChat(chatId) { it.copy(messages = emptyList()) }

    override fun onCleared() {
        AudioPlayer.stop()
    }
}
