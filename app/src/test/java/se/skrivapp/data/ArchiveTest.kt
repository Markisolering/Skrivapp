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
}
