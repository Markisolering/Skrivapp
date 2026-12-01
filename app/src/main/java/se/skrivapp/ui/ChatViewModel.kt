package se.skrivapp.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import se.skrivapp.SkrivApp
import se.skrivapp.data.Chat
import se.skrivapp.data.Interaction
import se.skrivapp.data.MediaType
import java.io.File

/**
 * Tunn koppling mellan chattskärmen och [se.skrivapp.chat.ChatEngine]. Själva arbetet
 * körs i appen, så det fortsätter även om man lämnar chatten eller appen.
 */
class ChatViewModel(private val app: SkrivApp, private val chatId: String) : ViewModel() {

    private val repo = app.repo
    private val engine = app.engine

    val chat: StateFlow<Chat?> = repo.chats
        .map { list -> list.firstOrNull { it.id == chatId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.chat(chatId))

    val characters = repo.characters

    /** Vad som pågår just nu, t.ex. "Astrid skriver…". null = inget. */
    val status: StateFlow<String?> = engine.status.map { it[chatId] }
        .stateIn(viewModelScope, SharingStarted.Eagerly, engine.status.value[chatId])
    val error: StateFlow<String?> = engine.errors.map { it[chatId] }
        .stateIn(viewModelScope, SharingStarted.Eagerly, engine.errors.value[chatId])
    val playingMessageId = engine.playingMessageId

    fun clearError() = engine.setError(chatId, null)

    fun send(text: String) = engine.send(chatId, text)
    fun runRound() = engine.runRound(chatId)
    fun askCharacter(characterId: String) = engine.askCharacter(chatId, characterId)
    fun regenerate(messageId: String) = engine.regenerate(chatId, messageId)
    fun stop() = engine.stop(chatId)
    fun speak(messageId: String) = engine.speak(chatId, messageId)
    fun generateMedia(type: MediaType, prompt: String, senderId: String?) =
        engine.generateMedia(chatId, type, prompt, senderId)

    fun deleteMessage(messageId: String) {
        val m = repo.chat(chatId)?.messages?.firstOrNull { it.id == messageId }
        repo.updateChat(chatId) { c -> c.copy(messages = c.messages.filterNot { it.id == messageId }) }
        m?.media?.path?.let { File(it).delete() }
        m?.audioPath?.let { File(it).delete() }
    }

    fun editMessage(messageId: String, text: String) = repo.updateChat(chatId) { c ->
        c.copy(messages = c.messages.map { if (it.id == messageId) it.copy(text = text, edited = true, audioPath = null) else it })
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

    /** Vilken AI som skriver karaktärernas repliker just nu (visas i rubriken). */
    val textAi: StateFlow<String> = combine(repo.settings, repo.characters, chat) { s, chars, c ->
        // Har karaktärerna olika AI visas alla, t.ex. "Anthropic + OpenAI".
        val providers = c?.participantIds.orEmpty()
            .map { id -> app.ai.chatProviderFor(chars.firstOrNull { it.id == id }, s) }
            .ifEmpty { listOf(s.chatProvider) }
            .distinct()
        providers.joinToString(" + ") { app.ai.providerName(it, s) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, app.ai.providerName(repo.settings.value.chatProvider))

    /** Använder karaktärerna i chatten olika text-AI? Då visas knappen för AI-samtal. */
    val mixedAi: StateFlow<Boolean> = combine(repo.settings, repo.characters, chat) { s, chars, c ->
        c?.participantIds.orEmpty()
            .map { id -> app.ai.chatProviderFor(chars.firstOrNull { it.id == id }, s) }
            .distinct().size > 1
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Synkad med inställningen "Reagerar karaktärerna på varandra?". */
    val conversationOn: StateFlow<Boolean> = repo.settings.map { it.characterInteraction == Interaction.CONVERSATION }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.settings.value.characterInteraction == Interaction.CONVERSATION)

    /** Pratar karaktärerna med varandra just nu? (Start/stopp-knappen i rubriken.) */
    val conversing: StateFlow<Boolean> = engine.conversing.map { chatId in it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun startConversation() = engine.startConversation(chatId)

    fun toggleConversation() = repo.saveSettings(repo.settings.value.let { s ->
        if (s.characterInteraction == Interaction.CONVERSATION) {
            s.copy(characterInteraction = s.interactionBeforeConversation)
        } else {
            s.copy(characterInteraction = Interaction.CONVERSATION, interactionBeforeConversation = s.characterInteraction)
        }
    })

    val headerExpanded = repo.settings.map { it.chatHeaderExpanded }
        .stateIn(viewModelScope, SharingStarted.Eagerly, repo.settings.value.chatHeaderExpanded)

    fun toggleHeader() = repo.saveSettings(repo.settings.value.let { it.copy(chatHeaderExpanded = !it.chatHeaderExpanded) })
    fun setSystemPrompt(text: String) = repo.updateChat(chatId) { it.copy(systemPrompt = text) }

    fun setScene(title: String, scenario: String) =
        repo.updateChat(chatId) { it.copy(title = title, scenario = scenario) }

    fun clearMessages() = repo.updateChat(chatId) { it.copy(messages = emptyList()) }
}
