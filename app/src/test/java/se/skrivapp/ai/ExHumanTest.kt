package se.skrivapp.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        val r = ExHumanClient.parse("""{"response": "Hej där!", "image_response": null}""")
        assertEquals("Hej där!", r.text)
        assertNull(r.imageBytes)
    }

    @Test
    fun parsesImageResponse() {
        val b64 = java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        val r = ExHumanClient.parse("""{"response": "Titta!", "image_response": {"prompt": "a beach", "bs64": "$b64"}}""")
        assertEquals("Titta!", r.text)
        assertEquals("a beach", r.imagePrompt)
        assertTrue(r.imageBytes!!.contentEquals(byteArrayOf(1, 2, 3)))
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

    @Test
    fun requestFollowsDocumentedSchema() {
        val body = ExHumanClient.chatRequest(
            ExHumanProfile("c1:a", "Astrid", "Bibliotekarie", "silver hair"),
            ExHumanProfile("c1:user", "Kalle", ""),
            listOf(ExHumanTurn("user", "Hej"), ExHumanTurn("bot", "📷", "a cup")),
            ExHumanOptions(nsfw = true),
        ).toString()
        assertTrue(body, body.contains("\"bot_profile\":{\"id\":\"c1:a\",\"name\":\"Astrid\",\"description\":\"Bibliotekarie\",\"appearance\":\"silver hair\"}"))
        assertTrue(body, body.contains("{\"turn\":\"bot\",\"message\":\"📷\",\"image_prompt\":\"a cup\"}"))
        assertTrue(body, body.contains("\"chat_settings\":{\"model_name\":\"roleplay\",\"allow_nsfw\":true}"))
        assertTrue(body, body.contains("\"usage_mode\":\"on_user_request\""))
        assertTrue(body, body.contains("\"return_bs64\":true"))
        // Spicy av: allow_nsfw ska uttryckligen vara false (Ex-Humans standard är true).
        val off = ExHumanClient.chatRequest(
            ExHumanProfile("a", "A", ""), ExHumanProfile("u", "U", ""), emptyList(), ExHumanOptions(nsfw = false),
        ).toString()
        assertTrue(off, off.contains("\"allow_nsfw\":false"))
        assertFalse(off, off.contains("\"allow_nsfw\":true"))
    }

    @Test
    fun ttsSplitsLongTextAt400() {
        val text = (1..60).joinToString(" ") { "Mening nummer $it är här." }
        val parts = ExHumanClient.splitForTts(text, 400)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.length <= 400 })
        assertEquals(text, parts.joinToString(" "))
    }

    @Test
    fun wavFilesAreJoined() {
        fun wav(pcm: ByteArray): ByteArray {
            val b = java.nio.ByteBuffer.allocate(44 + pcm.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
            b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(16000).putInt(32000).putShort(2).putShort(16)
            b.put("data".toByteArray()).putInt(pcm.size).put(pcm)
            return b.array()
        }
        val joined = ExHumanClient.joinWav(listOf(wav(byteArrayOf(1, 2)), wav(byteArrayOf(3, 4, 5, 6))))
        val b = java.nio.ByteBuffer.wrap(joined).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(50, joined.size)
        assertEquals(42, b.getInt(4))
        assertEquals(6, b.getInt(40))
        assertTrue(joined.copyOfRange(44, 50).contentEquals(byteArrayOf(1, 2, 3, 4, 5, 6)))
    }

    @Test
    fun usesBaseUrlNotJsonForRequests() = kotlinx.coroutines.test.runTest {
        val server = okhttp3.mockwebserver.MockWebServer()
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"response":"Hej!"}"""))
        server.start()
        val client = ExHumanClient(okhttp3.OkHttpClient(), server.url("/").toString(), "key")
        val r = client.respond(ExHumanProfile("a", "A", ""), ExHumanProfile("u", "U", ""), emptyList(), ExHumanOptions(nsfw = false))
        assertEquals("Hej!", r.text)
        val req = server.takeRequest()
        assertEquals("/chatbot/v3/response", req.path)
        assertEquals("Bearer key", req.getHeader("Authorization"))
        server.shutdown()
    }

    @Test
    fun imageAndAnimationFlow() = kotlinx.coroutines.test.runTest {
        val server = okhttp3.mockwebserver.MockWebServer()
        server.start()
        val png = java.util.Base64.getEncoder().encodeToString(byteArrayOf(9, 9))
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"image_b64":"$png"}"""))
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"task_id":"t1","message":"ok"}"""))
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"status":"pending"}"""))
        val videoUrl = server.url("/files/v.mp4")
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"status":"completed","video_url":"$videoUrl"}"""))
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("MP4DATA"))
        val client = ExHumanClient(okhttp3.OkHttpClient(), server.url("/").toString(), "key")

        val img = client.generateAvatar("a woman on a beach", nsfw = false)
        assertTrue(img.contentEquals(byteArrayOf(9, 9)))
        val r1 = server.takeRequest()
        assertEquals("/image/v1/generate_avatar", r1.path)
        assertTrue(r1.body.readUtf8().contains("\"nsfw_policy\":\"filter\""))

        val video = client.animate(img, "she waves", "aura", 10) {}
        assertEquals("MP4DATA", String(video))
        val r2 = server.takeRequest()
        assertEquals("/animations/v3/jobs", r2.path)
        val body = r2.body.readUtf8()
        assertTrue(body, body.contains("\"animation_model\":\"aura\"") && body.contains("\"duration\":10"))
        assertEquals("/animations/v3/jobs/t1", server.takeRequest().path)
        assertEquals("/animations/v3/jobs/t1", server.takeRequest().path)
        assertEquals("/files/v.mp4", server.takeRequest().path)
        server.shutdown()
    }
}
