package se.skrivapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ArchiveTest {
    @Test
    fun archiveListsEverythingAndDeleteRemovesEverywhere() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val repo = Repository(dir).apply { load() }
        fun file(name: String) = File(dir, name).apply { writeBytes(byteArrayOf(1)) }
        val onlyImage = file("a.png"); val withText = file("b.png"); val studio = file("c.png"); val keep = file("d.png")

        val chat = Chat(id = "c1", title = "Fika", messages = listOf(
            Message(sender = Sender.USER, text = "Hej", timestamp = 1),
            Message(sender = Sender.CHARACTER, media = Media(MediaType.IMAGE, onlyImage.path, "p1"), timestamp = 2),
            Message(sender = Sender.CHARACTER, text = "Titta!", media = Media(MediaType.IMAGE, withText.path, "p2"), timestamp = 3),
            Message(sender = Sender.USER, media = Media(MediaType.VIDEO, keep.path, "p4"), timestamp = 4),
        ))
        repo.createChat(chat)
        repo.addStudioItem(StudioItem(media = Media(MediaType.IMAGE, studio.path, "p3"), createdAt = 5))

        val archive = repo.archive()
        assertEquals(listOf(studio.path, keep.path, withText.path, onlyImage.path), archive.map { it.media.path })
        assertEquals("Studio", archive[0].source)
        assertEquals("Fika", archive[1].source)

        repo.deleteMedia(setOf(onlyImage.path, withText.path, studio.path))

        val msgs = repo.chat("c1")!!.messages
        // Meddelandet som bara var en bild är borta; texten i det andra finns kvar utan bild.
        assertEquals(3, msgs.size)
        assertFalse(msgs.any { it.media?.path == onlyImage.path })
        val titta = msgs.first { it.text == "Titta!" }
        assertNull(titta.media)
        assertTrue(repo.studio.value.isEmpty())
        assertEquals(listOf(keep.path), repo.archive().map { it.media.path })
    }

    @Test
    fun deletingChatKeepsImagesInArchive() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val repo = Repository(dir).apply { load() }
        val img = File(dir, "img.png").apply { writeBytes(byteArrayOf(1)) }
        val audio = File(dir, "tal.mp3").apply { writeBytes(byteArrayOf(2)) }
        repo.createChat(Chat(id = "c1", title = "Fika", messages = listOf(
            Message(sender = Sender.CHARACTER, text = "Titta!", media = Media(MediaType.IMAGE, img.path, "p"), audioPath = audio.path),
        )))

        repo.deleteChat("c1")
        assertNull(repo.chat("c1"))
        val entry = repo.archive().single()
        assertEquals(img.path, entry.media.path)
        assertEquals("Från borttagen chatt: Fika", entry.source)
        assertNull(entry.chatId)

        // Vänta tills allt skrivits till disk, och kontrollera att det finns kvar efter omstart.
        val deadline = System.currentTimeMillis() + 5_000
        while ((audio.exists() || !File(dir, "archive.json").exists() || File(dir, "chats/c1.json").exists()) &&
            System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertTrue(img.exists())
        assertFalse(audio.exists())
        val reloaded = Repository(dir).apply { load() }
        assertEquals(listOf(img.path), reloaded.archive().map { it.media.path })

        // Radera i arkivet → borta på riktigt.
        reloaded.deleteMedia(setOf(img.path))
        assertTrue(reloaded.archive().isEmpty())
        val end = System.currentTimeMillis() + 5_000
        while (img.exists() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertFalse(img.exists())
    }
}
