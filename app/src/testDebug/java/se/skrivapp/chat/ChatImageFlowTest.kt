package se.skrivapp.chat

import android.os.Looper
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/** Hela flödet: chatt-AI svarar med [BILD: …] → bild-AI skapar bilden → bilden hamnar i chatten. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChatImageFlowTest {

    private fun run(replyText: String, imageFails: Boolean = false): Pair<SkrivApp, List<String>> {
        val app = RuntimeEnvironment.getApplication() as SkrivApp
        val requests = CopyOnWriteArrayList<String>()
        val server = MockWebServer()
        val escaped = replyText.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += "${request.path} ${request.body.readUtf8()}"
                return when {
                    request.path!!.endsWith("/chat/completions") -> MockResponse().setBody(
                        "data: {\"model\":\"gpt-x\",\"choices\":[{\"delta\":{\"content\":\"$escaped\"}}]}\n\ndata: [DONE]\n\n"
                    )
                    request.path == "/image/v1/generate_avatar" && imageFails ->
                        MockResponse().setResponseCode(422).setBody("""{"detail":"prompt rejected"}""")
                    request.path == "/image/v1/generate_avatar" ->
                        MockResponse().setBody("""{"image_b64":"${Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))}"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        app.repo.saveSettings(app.repo.settings.value.copy(
            chatProvider = Provider.OPENAI, openAiBaseUrl = server.url("/v1").toString(), openAiApiKey = "k",
            openAiChatModel = "gpt-x",
            imageProvider = Provider.EXHUMAN, exHumanBaseUrl = server.url("/").toString(), exHumanApiKey = "k",
        ))
        val (a, v) = app.repo.characters.value
        app.repo.createChat(Chat(id = "img", participantIds = listOf(a.id, v.id)))

        app.engine.send("img", "Skicka en bild!")
        val deadline = System.currentTimeMillis() + 15_000
        do {
            shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20)
        } while ((app.engine.isBusy("img") || app.engine.hasMediaJobs()) && System.currentTimeMillis() < deadline)
        shadowOf(Looper.getMainLooper()).idle()
        server.shutdown()
        return app to requests
    }

    @Test
    fun imageRequestWithoutNamesEndsUpInChat() {
        val (app, requests) = run("Här kommer en bild!\n[BILD: a sunny beach with two friends]")
        val error = app.engine.errors.value["img"]
        val msgs = app.repo.chat("img")!!.messages
        println("Fel: $error")
        msgs.forEach { println("${it.sender} ${it.characterId}: '${it.text}' media=${it.media?.path} people=${it.media?.people}") }
        requests.forEach { println("REQ ${it.take(400)}") }

        val withImage = msgs.filter { it.media != null }
        assertTrue("Inga bilder skapades. Fel: $error", withImage.isNotEmpty())
        assertNotNull(withImage.first().media!!.origin)
    }

    @Test
    fun forgottenTagStillGivesOneImage() {
        // Modellen "låtsas" skicka en bild utan [BILD: …]-raden.
        val (app, requests) = run("*tar en selfie och skickar en bild från stranden*")
        val msgs = app.repo.chat("img")!!.messages
        val images = msgs.filter { it.media != null }
        requests.forEach { println("REQ ${it.take(200)}") }
        // Reserven ger en bild – men bara en per omgång, fast båda karaktärerna "skickar".
        assertEquals(1, images.size)
        assertEquals(1, requests.count { it.startsWith("/image/v1/generate_avatar") })
    }

    @Test
    fun recognisesImageRequestsAndReminds() {
        assertTrue(se.skrivapp.ai.ImageTag.asksForImage("Skicka en bild!"))
        assertTrue(se.skrivapp.ai.ImageTag.asksForImage("Kan ni ta en selfie?"))
        assertTrue(!se.skrivapp.ai.ImageTag.asksForImage("Hur mår ni idag?"))
        assertTrue(!se.skrivapp.ai.ImageTag.asksForImage("Vad är det för bildning?"))
        // Bad du om en bild får karaktären en påminnelse sist i prompten.
        val a = se.skrivapp.data.Character(id = "a", name = "Astrid")
        val chat = Chat(participantIds = listOf("a"), messages = listOf(
            se.skrivapp.data.Message(sender = se.skrivapp.data.Sender.USER, text = "Skicka en bild!"),
        ))
        val (_, turns) = se.skrivapp.ai.PromptBuilder.forCharacter(chat, a, listOf(a), "Kalle", canSendImages = true)
        assertTrue(turns.last().text.contains("Påminnelse"))
        val (_, noImages) = se.skrivapp.ai.PromptBuilder.forCharacter(chat, a, listOf(a), "Kalle", canSendImages = false)
        assertTrue(!noImages.last().text.contains("Påminnelse"))
    }

    @Test
    fun failedImageShowsReasonInMessage() {
        val (app, _) = run("Varsågod!\n[BILD: a beach]", imageFails = true)
        val msgs = app.repo.chat("img")!!.messages.filter { it.sender == se.skrivapp.data.Sender.CHARACTER }
        msgs.forEach { println("'${it.text}'") }
        assertTrue(msgs.first().text.contains("⚠️ Bilden kunde inte skapas"))
        assertTrue(msgs.first().text.contains("422"))
    }
}
