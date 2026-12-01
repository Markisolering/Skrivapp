package se.skrivapp.ai

import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.jsonMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.Media
import se.skrivapp.data.MediaType
import se.skrivapp.data.Message
import se.skrivapp.data.Sender

class PromptBuilderTest {
    private val astrid = Character(id = "a", name = "Astrid", persona = "Bibliotekarie")
    private val viktor = Character(id = "v", name = "Viktor", persona = "Sjökapten")
    private val all = listOf(astrid, viktor)

    private fun chat(vararg m: Message) = Chat(id = "c", participantIds = listOf("a", "v"), messages = m.toList())

    @Test
    fun othersBecomeUserTurnsAndOwnBecomeAssistant() {
        val c = chat(
            Message(sender = Sender.USER, text = "Hej allihop"),
            Message(sender = Sender.CHARACTER, characterId = "a", text = "Hej!"),
            Message(sender = Sender.CHARACTER, characterId = "v", text = "Ahoj!"),
        )
        val (system, turns) = PromptBuilder.forCharacter(c, astrid, all, "Kalle")
        assertTrue(system.contains("Astrid"))
        assertTrue(system.contains("Viktor"))
        assertTrue(system.contains("Kalle"))
        assertEquals(listOf(Role.USER, Role.ASSISTANT, Role.USER), turns.map { it.role })
        assertEquals("[Kalle]: Hej allihop", turns[0].text)
        assertEquals("[Viktor]: Ahoj!", turns[2].text)
    }

    @Test
    fun alwaysStartsAndEndsWithUser() {
        val c = chat(Message(sender = Sender.CHARACTER, characterId = "a", text = "Jag börjar."))
        val (_, turns) = PromptBuilder.forCharacter(c, astrid, all, "Kalle")
        assertEquals(Role.USER, turns.first().role)
        assertEquals(Role.USER, turns.last().role)
        // Inga två turer i rad med samma roll.
        turns.zipWithNext().forEach { (x, y) -> assertFalse(x.role == y.role) }

        val (_, empty) = PromptBuilder.forCharacter(chat(), astrid, all, "Kalle")
        assertEquals(1, empty.size)
        assertEquals(Role.USER, empty[0].role)
    }

    @Test
    fun mediaIsDescribed() {
        val c = chat(Message(sender = Sender.USER, media = Media(MediaType.IMAGE, "/x.png", "a cat")))
        val (_, turns) = PromptBuilder.forCharacter(c, viktor, all, "Kalle")
        assertEquals("[Kalle]: (skickade en bild: a cat)", turns[0].text)
    }

    @Test
    fun cleanReplyRemovesNamePrefix() {
        assertEquals("Hej", PromptBuilder.cleanReply("Astrid: Hej", "Astrid"))
        assertEquals("Hej", PromptBuilder.cleanReply("[Astrid]: Hej", "Astrid"))
        assertEquals("Astrids bok", PromptBuilder.cleanReply("Astrids bok", "Astrid"))
    }

    @Test
    fun anthropicRequestBody() {
        val client = AnthropicOkHttpClient.builder().apiKey("test").build()
        val backend = AnthropicBackend(client, "claude-opus-5-5", "low")
        val params = backend.buildParams("sys", listOf(Turn(Role.USER, "hej"), Turn(Role.ASSISTANT, "hallå"), Turn(Role.USER, "?")))
        val body = jsonMapper().writeValueAsString(params._body())
        println(body)
        println(params._headers().values("anthropic-beta"))
        assertTrue(body.contains("\"model\":\"claude-opus-5-5\""))
        assertTrue(body.contains("\"fallbacks\":\"default\""))
        assertTrue(body.contains("\"effort\":\"low\""))
        assertTrue(params._headers().values("anthropic-beta").any { it.contains("server-side-fallback-2026-07-01") })

        val haiku = AnthropicBackend(client, "claude-haiku-5-5", "").buildParams("s", listOf(Turn(Role.USER, "x")))
        val hb = jsonMapper().writeValueAsString(haiku._body())
        assertFalse(hb.contains("fallbacks"))
        assertFalse(hb.contains("effort"))
    }
}
