package se.skrivapp.ai

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.Media
import se.skrivapp.data.MediaType
import se.skrivapp.data.Message
import se.skrivapp.data.Sender

class ImageFeaturesTest {

    @Test
    fun imageTagIsExtractedAndStripped() {
        val reply = "Klart! Här är kaffekoppen ☕\n[BILD: a steaming cup of coffee on a wooden table, morning light]"
        assertEquals("a steaming cup of coffee on a wooden table, morning light", ImageTag.prompt(reply))
        assertEquals("Klart! Här är kaffekoppen ☕", ImageTag.strip(reply))
        assertNull(ImageTag.prompt("Bara text [Viktor] utan bild"))
        assertEquals("x", ImageTag.strip("x [image: a cat]"))
    }

    @Test
    fun partialTagIsHiddenWhileStreaming() {
        assertEquals("Här kommer den", ImageTag.visible("Här kommer den\n[BI"))
        assertEquals("Här kommer den", ImageTag.visible("Här kommer den\n[BILD: a cup of"))
        assertEquals("Här kommer den", ImageTag.visible("Här kommer den\n[BILD: a cup]"))
        assertEquals("Hej [Viktor] där", ImageTag.visible("Hej [Viktor] där"))
    }

    @Test
    fun promptTeachesImageTagOnlyWhenImagesAvailable() {
        val a = Character(id = "a", name = "Astrid")
        val chat = Chat(
            participantIds = listOf("a"),
            messages = listOf(
                Message(sender = Sender.USER, text = "Skicka en bild"),
                Message(sender = Sender.CHARACTER, characterId = "a", text = "Varsågod",
                    media = Media(MediaType.IMAGE, "/x.png", "a cup of coffee")),
            ),
        )
        val (withImages, turns) = PromptBuilder.forCharacter(chat, a, listOf(a), "Kalle", canSendImages = true)
        assertTrue(withImages.contains("[BILD:"))
        // Egna tidigare bilder visas i taggformat så att modellen lär sig formatet.
        assertEquals("Varsågod\n[BILD: a cup of coffee]", turns[1].text)
        val (without, _) = PromptBuilder.forCharacter(chat, a, listOf(a), "Kalle", canSendImages = false)
        assertFalse(without.contains("[BILD:"))
    }

    @Test
    fun appearancesAddedForNamedCharacters() {
        val a = Character(id = "a", name = "Astrid", appearance = "silver hair, round glasses")
        val c = Character(id = "c", name = "Cecilia", appearance = "red curls")
        val chat = Chat(participantIds = listOf("a", "c"))
        val p = PromptBuilder.withAppearances("Cecilia on a beach", a, chat, listOf(a, c))
        assertTrue(p.contains("Cecilia looks like: red curls"))
        assertFalse(p.contains("silver hair"))
    }

    @Test
    fun modelPickerPrefersNewestImageModel() {
        val available = listOf("gpt-4.1-mini", "gpt-image-1-mini", "gpt-image-2", "gpt-image-2.5-flare", "tts-1")
        assertEquals("gpt-image-2.5-flare", ModelPicker.pick(ModelPicker.Kind.IMAGE, available))
        assertEquals("tts-1", ModelPicker.pick(ModelPicker.Kind.TTS, available))
        assertNull(ModelPicker.pick(ModelPicker.Kind.VIDEO, available))
    }

    /** Exakt det fel som OpenAI gav för gpt-image-1. */
    private val retiredBody = """{
  "error": {
    "message": "The model 'gpt-image-1' does not exist.",
    "type": "image_generation_user_error",
    "param": "model",
    "code": "invalid_value"
  }
}"""

    @Test
    fun retiredModelIsRecognised() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(400).setBody(retiredBody))
        server.start()
        val client = OpenAiMediaClient(OkHttpClient(), server.url("/v1").toString(), "key")
        val e = runCatching { client.image("gpt-image-1", "a cat", "1024x1024") }.exceptionOrNull()
        assertTrue("fick $e", e is ModelNotFoundException)
        assertEquals("gpt-image-1", (e as ModelNotFoundException).model)
        server.shutdown()
    }

    @Test
    fun listsModels() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"gpt-image-2"},{"id":"gpt-4.1-mini"}]}"""))
        server.start()
        val models = listModels(OkHttpClient(), server.url("/v1").toString(), "key")
        assertEquals(listOf("gpt-4.1-mini", "gpt-image-2"), models)
        assertEquals("/v1/models", server.takeRequest().path)
        server.shutdown()
    }
}
