package se.skrivapp.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import se.skrivapp.ai.AiException
import se.skrivapp.ai.AiService
import se.skrivapp.ai.ImageTag
import se.skrivapp.background.BackgroundWork
import se.skrivapp.data.Chat
import se.skrivapp.data.Interaction
import se.skrivapp.data.Pace
import se.skrivapp.data.Media
import se.skrivapp.data.MediaType
import se.skrivapp.data.Message
import se.skrivapp.data.Repository
import se.skrivapp.data.Sender
import se.skrivapp.ui.AudioPlayer
import java.io.File

/**
 * Kör allt som tar tid i chattarna: svar, bilder, video och röst.
 *
 * Lever i appen (inte i en skärm), så arbetet fortsätter när man lämnar chatten
 * eller appen. [BackgroundWork] håller appen vid liv med en förgrundstjänst.
 */
class ChatEngine(
    private val repo: Repository,
    private val ai: AiService,
    private val work: BackgroundWork,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val jobs = mutableMapOf<String, Job>()
    /** Meddelanden du skrev medan karaktärerna svarade (värde = tilltalade, null = alla). */
    private val queued = mutableMapOf<String, List<String>?>()

    /** Vad som pågår per chatt, t.ex. "Astrid skriver…". */
    val status = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Senaste fel per chatt (visas och rensas av chattskärmen). */
    val errors = MutableStateFlow<Map<String, String>>(emptyMap())
    val playingMessageId = MutableStateFlow<String?>(null)

    fun isBusy(chatId: String) = jobs[chatId]?.isActive == true

    /** Skapas bilder/videor i bakgrunden just nu? */
    fun hasMediaJobs() = mediaJobs.values.any { it.isActive }

    private fun setStatus(chatId: String, text: String?) {
        status.update { if (text == null) it - chatId else it + (chatId to text) }
        if (text != null) work.update(text)
    }

    fun setError(chatId: String, text: String?) =
        errors.update { if (text == null) it - chatId else it + (chatId to text) }

    private fun current(chatId: String): Chat? = repo.chat(chatId)
    private fun title(chatId: String) = current(chatId)?.title?.ifBlank { "chatten" } ?: "chatten"

    private fun addMessage(chatId: String, m: Message, persist: Boolean = true) {
        repo.updateChat(chatId, persist) { it.copy(messages = it.messages + m, updatedAt = System.currentTimeMillis()) }
        repo.touchAndSort()
    }

    private fun updateMessage(chatId: String, id: String, persist: Boolean = true, f: (Message) -> Message) {
        repo.updateChat(chatId, persist) { c -> c.copy(messages = c.messages.map { if (it.id == id) f(it) else it }) }
    }

    /**
     * Startar ett jobb för chatten. [doneText] blir en notis om appen ligger i bakgrunden
     * när jobbet är klart.
     */
    private fun launch(chatId: String, label: String, doneText: (() -> String?)? = null, block: suspend () -> Unit) {
        if (isBusy(chatId)) return
        val token = work.begin(label)
        var self: Job? = null
        self = scope.launch {
            var done: String? = null
            try {
                block()
                done = doneText?.invoke()
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                setError(chatId, e.message)
                done = "Något gick fel i ${title(chatId)}: ${e.message}"
            } catch (e: Exception) {
                setError(chatId, "Fel: ${e.message ?: e.javaClass.simpleName}")
                done = "Något gick fel i ${title(chatId)}."
            } finally {
                setStatus(chatId, null)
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
                // Ta bara bort jobbet om det fortfarande är vårt (ett nytt kan redan ha startat).
                if (jobs[chatId] === self) jobs.remove(chatId)
                work.end(token, done, chatId)
                // Skrev du något medan de svarade? Svara på det nu.
                if (queued.containsKey(chatId) && !isBusy(chatId)) {
                    val only = queued.remove(chatId)
                    runRound(chatId, only, conversation = only == null)
                }
            }
        }
        jobs[chatId] = self
    }

    // ------------------------------------------------------------ meddelanden

    fun send(chatId: String, text: String) {
        val chat = current(chatId) ?: return
        // Pratar karaktärerna med varandra avbryts samtalet när du skriver – de svarar dig i stället.
        if (chatId in conversing.value) stop(chatId)
        if (text.isNotBlank()) addMessage(chatId, Message(sender = Sender.USER, text = text.trim()))
        if (!chat.autoReply) return
        // Nämner du någon vid namn svarar bara den/de (även om de är pausade).
        val participants = chat.participantIds.mapNotNull { repo.character(it) }
        val addressed = if (text.isNotBlank()) Addressees.find(text, participants) else null
        if (isBusy(chatId)) {
            // Karaktärerna håller på att svara: besvara ditt meddelande direkt när de är klara.
            queued[chatId] = addressed
            return
        }
        runRound(chatId, addressed, conversation = addressed == null)
    }

    /**
     * Karaktärerna svarar i tur och ordning: [only] om angivet (tilltalade vid namn),
     * annars alla aktiva.
     */
    fun runRound(chatId: String, only: List<String>? = null, conversation: Boolean = false) =
        launch(chatId, "Karaktärerna svarar…", { "Nya svar i ${title(chatId)}" }) {
            val chat = current(chatId) ?: return@launch
            val speakers = only?.filter { it in chat.participantIds }
                ?: chat.participantIds.filter { it in chat.activeIds }
            if (speakers.isEmpty()) {
                setError(chatId, "Ingen aktiv karaktär. Tryck på en deltagare överst för att aktivera.")
                return@launch
            }
            for (id in speakers) replyAs(chatId, id)

            // Läget "Pratar med varandra": fortsätt några rundor sinsemellan.
            val settings = repo.settings.value
            if (conversation && speakers.size > 1 && settings.characterInteraction == Interaction.CONVERSATION) {
                converse(chatId, speakers, settings.conversationRounds.coerceIn(1, 3))
            }
        }

    /** Karaktärer som pratar med varandra just nu (per chatt) – styr start/stopp-knappen. */
    val conversing = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Start-knappen: karaktärerna pratar med varandra utan att du skriver något,
     * tills du trycker stopp (högst [MAX_CONVERSATION_ROUNDS] rundor).
     */
    fun startConversation(chatId: String) {
        val chat = current(chatId) ?: return
        val speakers = chat.participantIds.filter { it in chat.activeIds }
        if (speakers.size < 2) {
            setError(chatId, "Minst två aktiva karaktärer behövs för att de ska prata med varandra.")
            return
        }
        launch(chatId, "Karaktärerna pratar med varandra…", { "Karaktärerna har pratat klart i ${title(chatId)}" }) {
            converse(chatId, speakers, MAX_CONVERSATION_ROUNDS, pauseFirst = false)
        }
    }

    /** Rundor där karaktärerna svarar varandra i lugnt tempo. */
    private suspend fun converse(chatId: String, speakers: List<String>, rounds: Int, pauseFirst: Boolean = true) {
        conversing.update { it + chatId }
        try {
            var first = true
            repeat(rounds) {
                for (id in speakers) {
                    if (!first || pauseFirst) pauseBefore(chatId, id)
                    first = false
                    replyAs(chatId, id)
                }
            }
        } finally {
            conversing.update { it - chatId }
        }
    }

    /** Paus före nästa replik, som om karaktären läste och funderade. */
    private suspend fun pauseBefore(chatId: String, characterId: String) {
        val name = repo.character(characterId)?.name ?: return
        val previous = current(chatId)?.messages?.lastOrNull()?.text?.length ?: 0
        setStatus(chatId, "$name funderar…")
        delay(Pace.delayMillis(repo.settings.value.conversationPace, previous))
    }

    /** Låt en specifik karaktär svara. */
    fun askCharacter(chatId: String, characterId: String) {
        val name = repo.character(characterId)?.name ?: "Karaktären"
        launch(chatId, "$name svarar…", { "$name har svarat i ${title(chatId)}" }) { replyAs(chatId, characterId) }
    }

    private suspend fun replyAs(chatId: String, characterId: String) {
        val speaker = repo.character(characterId) ?: return
        val chat = current(chatId) ?: return
        setStatus(chatId, "${speaker.name} skriver…")
        val msg = Message(sender = Sender.CHARACTER, characterId = speaker.id, pending = true)
        addMessage(chatId, msg, persist = false)

        val sb = StringBuilder()
        val result = ai.reply(chat, speaker) { delta ->
            sb.append(delta)
            updateMessage(chatId, msg.id, persist = false) { it.copy(text = ImageTag.visible(sb.toString())) }
        }
        // Karaktären kan be om en bild med "[BILD: …]" i sin replik.
        val allowImages = current(chatId)?.allowImages != false
        var imagePrompt = ImageTag.prompt(result.text)?.takeIf { allowImages }
        val replyText = ImageTag.strip(result.text)

        // Reserv: du bad om en bild och karaktären säger att den skickar en men glömde raden
        // [BILD: …] – skapa bilden ändå (högst en sådan per omgång). Prompten skrivs i bakgrunden.
        val fallback = imagePrompt == null && allowImages && replyText.isNotBlank() && ai.canGenerateImages() &&
            userAskedForImage(chatId) && ImageTag.claimsSending(replyText) && !imageSentThisRound(chatId, msg.id)
        // Är alla på bilden redan med på en bild i den här omgången (de är tillsammans) behövs ingen ny.
        val people = imagePrompt?.let { ai.peopleIn(it, current(chatId), speaker) }.orEmpty()
        val duplicate = imagePrompt != null && alreadyPictured(chatId, msg.id, people)
        val wantsImage = (imagePrompt != null && !duplicate) || fallback
        val finalText = when {
            replyText.isNotBlank() -> replyText
            duplicate -> "📷 ↑"
            wantsImage -> ""
            result.refused -> "(Svaret stoppades av modellens säkerhetsfilter.)"
            else -> "…"
        }
        updateMessage(chatId, msg.id) {
            it.copy(
                text = finalText,
                pending = false,
                error = result.refused && result.text.isBlank(),
                origin = result.origin,
                // Platshållare: bilden skapas i bakgrunden och dyker upp när den är klar.
                media = if (wantsImage) Media(MediaType.IMAGE, "", imagePrompt.orEmpty(), null, people, pending = true) else it.media,
            )
        }
        if (wantsImage) {
            val prompt = imagePrompt
            startMediaJob(
                chatId, msg.id, MediaType.IMAGE, sender = speaker,
                doneText = "${speaker.name} skickade en bild i ${title(chatId)}",
            ) {
                prompt ?: ai.imagePromptFromReply(current(chatId) ?: chat, speaker, replyText)
            }
        }

        // Ex-Human kan svara med en bild direkt (på karaktären själv).
        result.image?.let { img ->
            updateMessage(chatId, msg.id) {
                it.copy(media = Media(MediaType.IMAGE, img.file.absolutePath, result.imagePrompt.orEmpty(), img.origin, listOf(speaker.id)))
            }
        }

        if (current(chatId)?.autoSpeak == true && result.text.isNotBlank()) {
            setStatus(chatId, "${speaker.name} pratar…")
            speakInternal(chatId, msg.id, waitForEnd = true)
        }
    }

    /**
     * Är alla [people] redan med på en bild som skickats i den här omgången
     * (efter ditt senaste meddelande)?
     */
    /** Bad du om en bild i ditt senaste meddelande? */
    private fun userAskedForImage(chatId: String): Boolean =
        current(chatId)?.messages?.lastOrNull { it.sender == Sender.USER && it.media == null }
            ?.let { ImageTag.asksForImage(it.text) } == true

    /** Har någon redan skickat en bild sedan ditt senaste meddelande? */
    private fun imageSentThisRound(chatId: String, exceptId: String): Boolean {
        val msgs = current(chatId)?.messages ?: return false
        val start = msgs.indexOfLast { it.sender == Sender.USER && it.media == null } + 1
        return msgs.drop(start).any { it.id != exceptId && it.media?.type == MediaType.IMAGE }
    }

    private fun alreadyPictured(chatId: String, exceptId: String, people: List<String>): Boolean =
        alreadyPictured(current(chatId)?.messages.orEmpty(), exceptId, people)

    companion object {
        /** Högsta antal rundor när du trycker start (så att det inte pågår i evighet). */
        const val MAX_CONVERSATION_ROUNDS = 10

        /** Ren funktion (testbar): är alla [people] redan med på en bild sedan ditt senaste meddelande? */
        fun alreadyPictured(messages: List<Message>, exceptId: String, people: List<String>): Boolean {
            if (people.isEmpty()) return false
            val roundStart = messages.indexOfLast { it.sender == Sender.USER && it.media == null } + 1
            val pictured = messages.drop(roundStart)
                .filter { it.id != exceptId && it.media?.type == MediaType.IMAGE }
                .flatMap { it.media!!.people }
                .toSet()
            return pictured.containsAll(people)
        }
    }

    fun regenerate(chatId: String, messageId: String) {
        val m = current(chatId)?.messages?.firstOrNull { it.id == messageId } ?: return
        val charId = m.characterId ?: return
        repo.updateChat(chatId) { c -> c.copy(messages = c.messages.filterNot { it.id == messageId }) }
        askCharacter(chatId, charId)
    }

    fun stop(chatId: String) {
        queued.remove(chatId)
        jobs.remove(chatId)?.cancel()
        conversing.update { it - chatId }
        AudioPlayer.stop()
        playingMessageId.value = null
    }

    // ------------------------------------------------------------ röst

    fun speak(chatId: String, messageId: String) {
        if (playingMessageId.value == messageId) {
            AudioPlayer.stop(); playingMessageId.value = null; return
        }
        launch(chatId, "Skapar röst…") {
            setStatus(chatId, "Skapar röst…")
            speakInternal(chatId, messageId, waitForEnd = false)
        }
    }

    private suspend fun speakInternal(chatId: String, messageId: String, waitForEnd: Boolean) {
        val m = current(chatId)?.messages?.firstOrNull { it.id == messageId } ?: return
        if (m.text.isBlank()) return
        val path = m.audioPath?.takeIf { File(it).exists() } ?: run {
            val gen = ai.speak(repo.character(m.characterId), stripActions(m.text))
            updateMessage(chatId, messageId) { it.copy(audioPath = gen.file.absolutePath, audioOrigin = gen.origin) }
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
    fun generateMedia(chatId: String, type: MediaType, prompt: String, senderId: String?) {
        val what = if (type == MediaType.IMAGE) "bild" else "video"
        val sender = senderId?.let { repo.character(it) }
        // Meddelandet läggs in direkt; bilden/videon byggs i bakgrunden och fylls i när den är klar.
        val msg = Message(
            sender = if (senderId == null) Sender.USER else Sender.CHARACTER,
            characterId = senderId,
            media = Media(type, "", prompt.trim(), null, pending = true),
        )
        addMessage(chatId, msg)
        startMediaJob(chatId, msg.id, type, sender = sender, doneText = "Din $what i ${title(chatId)} är klar") {
            prompt.trim().ifBlank { ai.scenePrompt(current(chatId) ?: error("Chatten finns inte"), forVideo = type == MediaType.VIDEO) }
        }
    }

    /** Pågående bild-/videojobb per meddelande – de avbryts inte när du skriver eller lämnar appen. */
    private val mediaJobs = mutableMapOf<String, Job>()

    /**
     * Skapar en bild/video i bakgrunden, oberoende av chattens svar. Platshållaren i
     * meddelandet [messageId] ersätts med resultatet, eller med ett felmeddelande.
     */
    private fun startMediaJob(
        chatId: String,
        messageId: String,
        type: MediaType,
        sender: se.skrivapp.data.Character?,
        doneText: String,
        prompt: suspend () -> String,
    ) {
        val what = if (type == MediaType.IMAGE) "bild" else "video"
        val token = work.begin("Skapar $what…")
        var self: Job? = null
        self = scope.launch {
            var done: String? = null
            try {
                val finalPrompt = prompt()
                val prepared = ai.prepareImage(finalPrompt, current(chatId), sender = sender)
                val gen = when (type) {
                    MediaType.IMAGE -> ai.generateImage(prepared.prompt, references = prepared.references)
                    MediaType.VIDEO -> ai.generateVideo(prepared.prompt, references = prepared.references) { p -> work.update(p) }
                }
                val media = Media(type, gen.file.absolutePath, finalPrompt, gen.origin, prepared.people)
                if (current(chatId)?.messages?.any { it.id == messageId } == true) {
                    updateMessage(chatId, messageId) { it.copy(media = media) }
                } else {
                    // Chatten eller meddelandet raderades medan den skapades: spara den i arkivet.
                    repo.keepInArchive(se.skrivapp.data.ArchiveEntry(media, System.currentTimeMillis(), "Från borttagen chatt", null))
                }
                done = doneText
            } catch (e: CancellationException) {
                updateMessage(chatId, messageId) { it.copy(media = null) }
                throw e
            } catch (e: Exception) {
                val reason = "⚠️ ${if (type == MediaType.IMAGE) "Bilden" else "Videon"} kunde inte skapas: ${e.message ?: e.javaClass.simpleName}"
                updateMessage(chatId, messageId) {
                    it.copy(media = null, text = if (it.text.isBlank()) reason else it.text + "\n\n" + reason)
                }
                setError(chatId, reason.removePrefix("⚠️ "))
                done = "Något gick fel med en $what i ${title(chatId)}"
            } finally {
                if (mediaJobs[messageId] === self) mediaJobs.remove(messageId)
                work.end(token, done, chatId)
            }
        }
        mediaJobs[messageId] = self
    }
}
