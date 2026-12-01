package se.skrivapp.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import se.skrivapp.data.Character

class AddresseesTest {
    private val a = Character(id = "a", name = "Astrid")
    private val v = Character(id = "v", name = "Viktor")
    private val c = Character(id = "c", name = "Cecilia")
    private val all = listOf(a, v, c)
    private fun find(t: String) = Addressees.find(t, all)

    @Test fun noNameEveryoneAnswers() {
        assertNull(find("Hej allihop, vad gör ni?"))
        assertNull(find("Vad tycker ni om Astrids bok?")) // genitiv räknas inte
    }

    @Test fun nameFirstOnlyThatOne() {
        assertEquals(listOf("a"), find("Astrid, vad tycker du?"))
        assertEquals(listOf("v"), find("Hej Viktor! Hur var stormen?"))
        assertEquals(listOf("a"), find("@astrid kan du skicka en bild?"))
        assertEquals(listOf("v"), find("Viktor, vad tycker du om Astrid?")) // Astrid nämns men tilltalas inte
        assertEquals(listOf("a", "c"), find("Astrid och Cecilia: vart ska vi åka?"))
        assertEquals(listOf("c"), find("Okej Cecilia, din tur."))
    }

    @Test fun nameLaterThoseNamed() {
        assertEquals(listOf("a"), find("Vad tycker du, Astrid?"))
        assertEquals(listOf("v", "c"), find("Jag undrar vad Viktor och Cecilia tycker."))
    }
}
