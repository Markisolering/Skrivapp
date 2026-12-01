package se.skrivapp.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import se.skrivapp.ai.PromptBuilder
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.Media
import se.skrivapp.data.MediaType
import se.skrivapp.data.Message
import se.skrivapp.data.Sender

class GroupImageTest {
    private fun img(by: String, vararg people: String) =
        Message(sender = Sender.CHARACTER, characterId = by, media = Media(MediaType.IMAGE, "/x.png", "p", people = people.toList()))

    @Test
    fun togetherOneImageIsEnough() {
        val msgs = listOf(Message(sender = Sender.USER, text = "Skicka en bild på er båda"), img("a", "a", "c"))
        // Cecilia vill skicka en bild på dem båda – Astrids bild räcker.
        assertTrue(ChatEngine.alreadyPictured(msgs, "new", listOf("c", "a")))
        assertTrue(ChatEngine.alreadyPictured(msgs, "new", listOf("c")))
    }

    @Test
    fun differentPlacesEachSendsOwn() {
        val msgs = listOf(Message(sender = Sender.USER, text = "Skicka en bild var ni är"), img("a", "a"))
        // Astrids bild visar bara henne – Cecilia får skicka sin egen.
        assertFalse(ChatEngine.alreadyPictured(msgs, "new", listOf("c")))
    }

    @Test
    fun onlyCountsCurrentRound() {
        val msgs = listOf(
            Message(sender = Sender.USER, text = "Bild!"), img("a", "a", "c"),
            Message(sender = Sender.USER, text = "En till bild!"),
        )
        assertFalse(ChatEngine.alreadyPictured(msgs, "new", listOf("a", "c")))
        assertFalse(ChatEngine.alreadyPictured(msgs, "new", emptyList()))
    }

    @Test
    fun othersSeeWhoIsInTheImage() {
        val a = Character(id = "a", name = "Astrid")
        val c = Character(id = "c", name = "Cecilia")
        val chat = Chat(participantIds = listOf("a", "c"), messages = listOf(
            Message(sender = Sender.USER, text = "Bild på er båda!"), img("a", "a", "c"),
        ))
        val (system, turns) = PromptBuilder.forCharacter(chat, c, listOf(a, c), "Kalle", canSendImages = true)
        assertTrue(system.contains("Är ni på samma plats"))
        assertTrue(turns.last().text, turns.last().text.contains("med på bilden: Astrid, Cecilia"))
    }
}
