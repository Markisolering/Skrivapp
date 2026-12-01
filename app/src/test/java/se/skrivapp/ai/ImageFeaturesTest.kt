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
    fun peopleAreFoundByNameAndSelfReference() {
        val a = Character(id = "a", name = "Astrid", appearance = "silver hair, round glasses")
        val c = Character(id = "c", name = "Cecilia", appearance = "red curls")
        val coffee = PromptBuilder.peopleInImage("a cup of coffee on a table", listOf(a, c), sender = a)
        assertTrue(coffee.isEmpty())
        val selfie = PromptBuilder.peopleInImage("a selfie of me at the beach", listOf(a, c), sender = a)
        assertEquals(listOf("a"), selfie.map { it.id })
        val named = PromptBuilder.peopleInImage("Cecilia and Astrid on a beach", listOf(a, c), sender = null)
        assertEquals(setOf("a", "c"), named.map { it.id }.toSet())
        // "Astridsson" ska inte räknas som Astrid.
        assertTrue(PromptBuilder.peopleInImage("Mr Astridsson", listOf(a), null).isEmpty())
        val p = PromptBuilder.withDescriptions("Cecilia on a beach", listOf(c))
        assertEquals("Cecilia on a beach. Cecilia looks like: red curls", p)
    }

    @Test
    fun likenessPromptForChatAi() {
        val a = Character(id = "a", name = "Astrid", appearance = "silver hair")
        val chat = Chat(participantIds = listOf("a"), messages = listOf(
            Message(sender = Sender.CHARACTER, characterId = "a", text = "Jag har klippt mig kort och färgat håret rött!"),
        ))
        val (system, turns) = PromptBuilder.forLikeness("Astrid at a party", listOf(a), chat, listOf(a), "Kalle")
        assertTrue(system.contains("Astrid: silver hair"))
        assertTrue(turns.single().text.contains("färgat håret rött"))
        assertTrue(turns.single().text.contains("Astrid at a party"))
    }

    @Test
    fun latestImageIsUsedAsReference() = runTest {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val repo = se.skrivapp.data.Repository(dir).apply { load() }
        val a = Character(id = "a", name = "Astrid", appearance = "silver hair")
        repo.upsertCharacter(a)
        val old = java.io.File(dir, "old.png").apply { writeBytes(byteArrayOf(1)) }
        val newest = java.io.File(dir, "new.png").apply { writeBytes(byteArrayOf(2)) }
        val other = java.io.File(dir, "other.png").apply { writeBytes(byteArrayOf(3)) }
        val chat = Chat(id = "c", participantIds = listOf("a"), messages = listOf(
            Message(sender = Sender.USER, media = Media(MediaType.IMAGE, old.path, "x", people = listOf("a"))),
            Message(sender = Sender.USER, media = Media(MediaType.IMAGE, newest.path, "x", people = listOf("a"))),
            Message(sender = Sender.USER, media = Media(MediaType.IMAGE, other.path, "a cat")),
        ))
        repo.createChat(chat)
        val ai = AiService(repo)

        repo.saveSettings(repo.settings.value.copy(imageLikeness = se.skrivapp.data.Likeness.LATEST_IMAGE))
        val latest = ai.prepareImage("Astrid in a garden", chat, sender = null)
        assertEquals(listOf(newest.path), latest.references.map { it.path })
        assertEquals(listOf("a"), latest.people)
        assertTrue(latest.prompt.contains("silver hair"))

        repo.saveSettings(repo.settings.value.copy(imageLikeness = se.skrivapp.data.Likeness.DESCRIPTION))
        val desc = ai.prepareImage("Astrid in a garden", chat, sender = null)
        assertTrue(desc.references.isEmpty())
        assertEquals("Astrid in a garden. Astrid looks like: silver hair", desc.prompt)
    }

    @Test
    fun referenceImagesAreSentToImagesEdits() = runTest {
        val server = MockWebServer()
        val b64 = java.util.Base64.getEncoder().encodeToString(byteArrayOf(7))
        server.enqueue(MockResponse().setBody("""{"data":[{"b64_json":"$b64"}]}"""))
        server.start()
        val ref = kotlin.io.path.createTempFile(suffix = ".png").toFile().apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val client = OpenAiMediaClient(OkHttpClient(), server.url("/v1").toString(), "key")
        val bytes = client.imageWithReferences("gpt-image-2.5-flare", "Astrid in a garden", "1024x1024", listOf(ref))
        assertTrue(bytes.contentEquals(byteArrayOf(7)))
        val req = server.takeRequest()
        assertEquals("/v1/images/edits", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains("name=\"image[]\""))
        assertTrue(body.contains("gpt-image-2.5-flare"))
        server.shutdown()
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
