package se.skrivapp.ai

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.Provider
import se.skrivapp.data.Repository
import java.util.Base64

class GrokTest {
    @Test
    fun imageAsksForBase64AndSendsNoSize() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"data":[{"b64_json":"${Base64.getEncoder().encodeToString(byteArrayOf(4, 2))}"}]}"""))
        server.start()
        val bytes = GrokClient(OkHttpClient(), server.url("/v1").toString(), "k").image("grok-imagine-image", "a cat")
        assertTrue(bytes.contentEquals(byteArrayOf(4, 2)))
        val req = server.takeRequest()
        assertEquals("/v1/images/generations", req.path)
        assertEquals("Bearer k", req.getHeader("Authorization"))
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"response_format\":\"b64_json\""))
        assertFalse(body.contains("size"))
        server.shutdown()
    }

    @Test
    fun videoStartsPollsAndDownloads() = runTest {
        val server = MockWebServer()
        server.start()
        server.enqueue(MockResponse().setBody("""{"request_id":"r1"}"""))
        server.enqueue(MockResponse().setBody("""{"status":"pending"}"""))
        server.enqueue(MockResponse().setBody("""{"status":"done","video":{"url":"${server.url("/f/v.mp4")}"}}"""))
        server.enqueue(MockResponse().setBody("MP4"))
        val video = GrokClient(OkHttpClient(), server.url("/v1").toString(), "k").video("grok-imagine-video-1.5", "waves") {}
        assertEquals("MP4", String(video))
        assertEquals("/v1/videos/generations", server.takeRequest().path)
        assertEquals("/v1/videos/r1", server.takeRequest().path)
        assertEquals("/v1/videos/r1", server.takeRequest().path)
        assertEquals("/f/v.mp4", server.takeRequest().path)
        server.shutdown()
    }

    @Test
    fun failedVideoGivesClearError() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"request_id":"r2"}"""))
        server.enqueue(MockResponse().setBody("""{"status":"expired"}"""))
        server.start()
        val e = runCatching { GrokClient(OkHttpClient(), server.url("/v1").toString(), "k").video("m", "x") {} }.exceptionOrNull()
        assertTrue("$e", e is AiException && e.message!!.contains("expired"))
        server.shutdown()
    }

    @Test
    fun chatModelIsReplacedWhenItNoLongerExists() = runTest {
        val server = MockWebServer()
        val chatModels = mutableListOf<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                return when (request.path) {
                    "/v1/models" -> MockResponse().setBody("""{"data":[{"id":"grok-imagine-image"},{"id":"grok-5"},{"id":"grok-4.3"}]}""")
                    "/v1/chat/completions" -> {
                        val m = Regex("\"model\":\"([^\"]+)\"").find(body)!!.groupValues[1]
                        chatModels += m
                        if (m == "grok-old") MockResponse().setResponseCode(404)
                            .setBody("""{"error":"The model grok-old does not exist"}""")
                        else MockResponse().setBody("data: {\"choices\":[{\"delta\":{\"content\":\"Hej från Grok\"}}]}\n\ndata: [DONE]\n\n")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val repo = Repository(kotlin.io.path.createTempDirectory().toFile()).apply { load() }
        repo.saveSettings(repo.settings.value.copy(
            chatProvider = Provider.GROK, grokApiKey = "k", grokBaseUrl = server.url("/v1").toString(), grokChatModel = "grok-old",
        ))
        val a = Character(id = "a", name = "Astrid")
        repo.upsertCharacter(a)
        val result = AiService(repo).reply(Chat(participantIds = listOf("a")), a) {}
        assertEquals("Hej från Grok", result.text)
        assertEquals("Grok", result.origin?.provider)
        assertEquals(listOf("grok-old", "grok-5"), chatModels)   // nyaste chattmodellen valdes
        assertEquals("grok-5", repo.settings.value.grokChatModel) // och sparades
        server.shutdown()
    }

    private fun chatServer(rejectGuidelines: Boolean, bodies: MutableList<String>) = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                bodies += body
                return if (rejectGuidelines && body.contains("guidelines")) {
                    MockResponse().setResponseCode(400).setBody("""{"error":"Unknown field: guidelines"}""")
                } else {
                    MockResponse().setBody("data: {\"choices\":[{\"delta\":{\"content\":\"Hej\"}}]}\n\ndata: [DONE]\n\n")
                }
            }
        }
        start()
    }

    private suspend fun replyWith(server: MockWebServer, spicy: Boolean): ChatResult {
        val repo = Repository(kotlin.io.path.createTempDirectory().toFile()).apply { load() }
        repo.saveSettings(repo.settings.value.copy(
            chatProvider = Provider.GROK, grokApiKey = "k", grokBaseUrl = server.url("/v1").toString(), grokSpicy = spicy,
        ))
        val a = Character(id = "a", name = "Astrid")
        repo.upsertCharacter(a)
        return AiService(repo).reply(Chat(participantIds = listOf("a")), a) {}
    }

    @Test
    fun spicyOffSendsDeclineGuidelines() = runTest {
        val bodies = mutableListOf<String>()
        val server = chatServer(rejectGuidelines = false, bodies = bodies)
        replyWith(server, spicy = false)
        assertTrue(bodies.single(), bodies.single().contains(
            "\"guidelines\":[{\"type\":\"policy\",\"category\":\"nsfw\",\"behavior\":\"decline\"}]"
        ))
        bodies.clear()
        replyWith(server, spicy = true)
        assertFalse(bodies.single().contains("guidelines"))
        server.shutdown()
    }

    @Test
    fun guidelinesRejectedFallsBackWithout() = runTest {
        val bodies = mutableListOf<String>()
        val server = chatServer(rejectGuidelines = true, bodies = bodies)
        val r = replyWith(server, spicy = false)
        assertEquals("Hej", r.text)
        assertEquals(2, bodies.size)
        assertFalse(bodies[1].contains("guidelines"))
        assertEquals("innehållsbegränsning stöds inte", r.origin?.detail)
        server.shutdown()
    }

    @Test
    fun moderatedImageGivesFriendlyMessage() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(400).setBody(
            """{"code":"imagine:content-moderated","error":"Generated image rejected by content moderation."}"""
        ))
        server.start()
        val e = runCatching { GrokClient(OkHttpClient(), server.url("/v1").toString(), "k").image("m", "x") }.exceptionOrNull()
        assertTrue("$e", e is AiException && e.message!!.startsWith("Grok:s innehållsfilter stoppade bilden"))
        server.shutdown()
    }
}
