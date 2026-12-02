package se.skrivapp.chat

import android.os.Looper
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import se.skrivapp.SkrivApp
import se.skrivapp.data.Chat
import se.skrivapp.data.Provider
import se.skrivapp.data.Sender
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Bilder byggs i bakgrunden: de blockerar inte nästa svar, och det du skriver under tiden besvaras. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackgroundMediaTest {
    private val chatCalls = AtomicInteger()

    private fun setup(chatDelayMs: Long, imageDelayMs: Long, firstReply: String): SkrivApp {
        val app = RuntimeEnvironment.getApplication() as SkrivApp
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path!!.endsWith("/chat/completions") -> {
                    val n = chatCalls.incrementAndGet()
                    val text = if (n == 1) firstReply else "Svar $n"
                    val escaped = text.replace("\"", "\\\"").replace("\n", "\\n")
                    MockResponse().setBodyDelay(chatDelayMs, TimeUnit.MILLISECONDS)
                        .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"$escaped\"}}]}\n\ndata: [DONE]\n\n")
                }
                request.path!!.endsWith("/images/generations") -> MockResponse()
                    .setBodyDelay(imageDelayMs, TimeUnit.MILLISECONDS)
                    .setBody("""{"data":[{"b64_json":"${Base64.getEncoder().encodeToString(byteArrayOf(1))}"}]}""")
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        app.repo.saveSettings(app.repo.settings.value.copy(
            chatProvider = Provider.OPENAI, imageProvider = Provider.OPENAI,
            openAiBaseUrl = server.url("/v1").toString(), openAiApiKey = "k",
        ))
        val a = app.repo.characters.value[0]
        app.repo.createChat(Chat(id = "bg", participantIds = listOf(a.id)))
        return app
    }

    private fun pump(ms: Long, until: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end && !until()) {
            shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun slowImageDoesNotBlockNextReply() {
        val app = setup(chatDelayMs = 0, imageDelayMs = 3_000, firstReply = "Här!\n[BILD: a cat]")
        app.engine.send("bg", "Skicka en bild!")
        pump(5_000) { !app.engine.isBusy("bg") }
        // Svaret är klart men bilden byggs fortfarande.
        var msgs = app.repo.chat("bg")!!.messages
        assertTrue(app.engine.hasMediaJobs())
        assertTrue(msgs.last().media!!.pending)

        // Du skriver vidare – det avbryter inte bilden och besvaras direkt.
        app.engine.send("bg", "Hur mår du?")
        pump(5_000) { !app.engine.isBusy("bg") }
        msgs = app.repo.chat("bg")!!.messages
        assertEquals("Svar 2", msgs.last().text)

        pump(10_000) { !app.engine.hasMediaJobs() }
        val withImage = app.repo.chat("bg")!!.messages.single { it.media != null }
        assertTrue(!withImage.media!!.pending && withImage.media!!.path.isNotBlank())
    }

    @Test
    fun messageWrittenWhileTheyAnswerIsQueued() {
        val app = setup(chatDelayMs = 1_500, imageDelayMs = 0, firstReply = "Första svaret")
        app.engine.send("bg", "Ett")
        pump(300) { false }
        assertTrue(app.engine.isBusy("bg"))
        app.engine.send("bg", "Två")          // medan de svarar
        pump(10_000) { chatCalls.get() >= 2 && !app.engine.isBusy("bg") }
        val msgs = app.repo.chat("bg")!!.messages
        assertEquals(listOf("Ett", "Två"), msgs.filter { it.sender == Sender.USER }.map { it.text })
        assertEquals(2, chatCalls.get())
        assertEquals("Svar 2", msgs.last().text)
    }
}
