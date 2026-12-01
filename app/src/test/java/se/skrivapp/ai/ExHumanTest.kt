package se.skrivapp.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.Message
import se.skrivapp.data.Sender

class ExHumanTest {
    @Test
    fun parsesPlainResponse() {
        val r = ExHumanClient.parse("""{"response": "Hej där!"}""")
        assertEquals("Hej där!", r.text)
        assertNull(r.imageUrl)
    }

    @Test
    fun parsesNestedTextAndImage() {
        val r = ExHumanClient.parse(
            """{"response": {"text": "Titta!", "image_url": "https://cdn.exh.ai/abc"}, "meta": {"x": 1}}"""
        )
        assertEquals("Titta!", r.text)
        assertEquals("https://cdn.exh.ai/abc", r.imageUrl)
    }

    @Test
    fun findsImageByExtension() {
        val r = ExHumanClient.parse("""{"message": "Här", "attachments": ["https://x.y/z.webp"]}""")
        assertEquals("https://x.y/z.webp", r.imageUrl)
    }

    @Test
    fun contextMapsTurns() {
        val a = Character(id = "a", name = "Astrid", persona = "Bibliotekarie")
        val v = Character(id = "v", name = "Viktor", persona = "Kapten")
        val chat = Chat(
            participantIds = listOf("a", "v"),
            messages = listOf(
                Message(sender = Sender.USER, text = "Hej"),
                Message(sender = Sender.CHARACTER, characterId = "a", text = "Tjena"),
                Message(sender = Sender.CHARACTER, characterId = "v", text = "Ahoj"),
            ),
        )
        val (desc, ctx) = PromptBuilder.forExHuman(chat, a, listOf(a, v), "Kalle")
        assertTrue(desc.contains("Bibliotekarie"))
        assertTrue(desc.contains("Viktor"))
        assertEquals(listOf("user", "bot", "user"), ctx.map { it.turn })
        assertEquals("[Kalle]: Hej", ctx[0].message)
        assertEquals("[Viktor]: Ahoj", ctx[2].message)

        // Ensam med användaren: användarens text skickas rakt av.
        val solo = chat.copy(participantIds = listOf("a"), messages = chat.messages.take(1))
        assertEquals("Hej", PromptBuilder.forExHuman(solo, a, listOf(a), "Kalle").second[0].message)
    }
}
