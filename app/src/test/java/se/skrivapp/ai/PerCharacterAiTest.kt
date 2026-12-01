package se.skrivapp.ai

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.Interaction
import se.skrivapp.data.Message
import se.skrivapp.data.Provider
import se.skrivapp.data.Repository
import se.skrivapp.data.Sender

class PerCharacterAiTest {
    private val a = Character(id = "a", name = "Astrid")
    private val v = Character(id = "v", name = "Viktor")
    private val chat = Chat(id = "c", participantIds = listOf("a", "v"), messages = listOf(
        Message(sender = Sender.USER, text = "Gammal fråga"),
        Message(sender = Sender.CHARACTER, characterId = "v", text = "Gammalt svar"),
        Message(sender = Sender.USER, text = "Ny fråga"),
        Message(sender = Sender.CHARACTER, characterId = "v", text = "Viktors nya svar"),
    ))

    @Test
    fun independentModeHidesOthersAnswersInThisRound() {
        val (sysInd, ind) = PromptBuilder.forCharacter(chat, a, listOf(a, v), "Kalle", interaction = Interaction.INDEPENDENT)
        val all = ind.joinToString("\n") { it.text }
        assertTrue(all.contains("Gammalt svar"))       // tidigare omgångar syns
        assertFalse(all.contains("Viktors nya svar"))  // men inte svar i den här omgången
        assertTrue(sysInd.contains("Kommentera inte"))

        val (sysReact, react) = PromptBuilder.forCharacter(chat, a, listOf(a, v), "Kalle", interaction = Interaction.REACT)
        assertTrue(react.joinToString("\n") { it.text }.contains("Viktors nya svar"))
        assertTrue(sysReact.contains("reagera på vad de andra"))

        val (sysConv, _) = PromptBuilder.forCharacter(chat, a, listOf(a, v), "Kalle", interaction = Interaction.CONVERSATION)
        assertTrue(sysConv.contains("prata med varandra"))
    }

    @Test
    fun characterWithOwnAiUsesThatProvider() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(
            "data: {\"model\":\"gpt-test\",\"choices\":[{\"delta\":{\"content\":\"Hej från OpenAI\"}}]}\n\ndata: [DONE]\n\n"
        ))
        server.start()
        val repo = Repository(kotlin.io.path.createTempDirectory().toFile()).apply { load() }
        // Standard är Anthropic (utan nyckel) – Astrid har OpenAI som egen AI.
        repo.saveSettings(repo.settings.value.copy(
            chatProvider = Provider.ANTHROPIC, anthropicApiKey = "",
            openAiBaseUrl = server.url("/v1").toString(), openAiApiKey = "k", openAiChatModel = "gpt-test",
        ))
        val astrid = a.copy(chatProvider = Provider.OPENAI)
        repo.upsertCharacter(astrid); repo.upsertCharacter(v)
        val ai = AiService(repo)

        val result = ai.reply(chat, astrid) {}
        assertEquals("Hej från OpenAI", result.text)
        assertEquals("OpenAI", result.origin?.provider)
        assertEquals("gpt-test", result.origin?.model)
        assertEquals("/v1/chat/completions", server.takeRequest().path)

        // Viktor följer standard (Anthropic) – utan nyckel ska det ge ett tydligt fel, inte gå till OpenAI.
        val err = runCatching { ai.reply(chat, v) {} }.exceptionOrNull()
        assertTrue("$err", err is AiException && err.message!!.contains("Anthropic"))
        assertEquals(1, server.requestCount)
        server.shutdown()
    }
}
