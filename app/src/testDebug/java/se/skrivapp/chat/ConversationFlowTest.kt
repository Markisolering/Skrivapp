package se.skrivapp.chat

import android.os.Looper
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import se.skrivapp.SkrivApp
import se.skrivapp.data.Chat
import se.skrivapp.data.Interaction
import se.skrivapp.data.Pace
import se.skrivapp.data.Provider
import se.skrivapp.data.Sender
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConversationFlowTest {
    private val calls = AtomicInteger()

    private fun setup(): SkrivApp {
        val app = RuntimeEnvironment.getApplication() as SkrivApp
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val n = calls.incrementAndGet()
                return MockResponse().setBody(
                    "data: {\"choices\":[{\"delta\":{\"content\":\"Replik $n\"}}]}\n\ndata: [DONE]\n\n"
                )
            }
        }
        server.start()
        app.repo.saveSettings(app.repo.settings.value.copy(
            chatProvider = Provider.OPENAI, openAiBaseUrl = server.url("/v1").toString(), openAiApiKey = "k",
            characterInteraction = Interaction.CONVERSATION, conversationPace = Pace.FAST,
        ))
        val (a, v) = app.repo.characters.value
        app.repo.createChat(Chat(id = "conv", participantIds = listOf(a.id, v.id)))
        return app
    }

    private fun pump(app: SkrivApp, ms: Long, until: () -> Boolean = { false }) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end && !until()) {
            shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun startThenStop() {
        val app = setup()
        app.engine.startConversation("conv")
        pump(app, 200)
        assertTrue(app.engine.conversing.value.contains("conv"))
        // Vänta tills minst 3 repliker kommit (snabbt tempo = 0,8 s paus).
        pump(app, 15_000) { calls.get() >= 3 }
        app.engine.stop("conv")
        pump(app, 300)
        assertFalse(app.engine.conversing.value.contains("conv"))
        val after = calls.get()
        pump(app, 2_000)
        assertEquals("Inga fler repliker efter stopp", after, calls.get())
    }

    @Test
    fun writingInterruptsAndTheyAnswerYou() {
        val app = setup()
        app.engine.startConversation("conv")
        pump(app, 15_000) { calls.get() >= 2 }
        app.engine.send("conv", "Astrid, vad tycker du?")
        pump(app, 10_000) { !app.engine.isBusy("conv") }
        val msgs = app.repo.chat("conv")!!.messages
        val lastUser = msgs.indexOfLast { it.sender == Sender.USER }
        val after = msgs.drop(lastUser + 1)
        // Bara Astrid (tilltalad vid namn) svarar efter ditt meddelande, och samtalet är stoppat.
        assertEquals(1, after.size)
        assertEquals(app.repo.characters.value[0].id, after.single().characterId)
        assertFalse(app.engine.conversing.value.contains("conv"))
    }

    @Test
    fun paceGetsSlowerWithLongerMessages() {
        assertEquals(800L, Pace.delayMillis(Pace.FAST, 500))
        assertTrue(Pace.delayMillis(Pace.CALM, 200) > Pace.delayMillis(Pace.CALM, 10))
        assertTrue(Pace.delayMillis(Pace.SLOW, 100) > Pace.delayMillis(Pace.CALM, 100))
        assertTrue(Pace.delayMillis(Pace.CALM, 100_000) <= 12_000L)
    }
}
