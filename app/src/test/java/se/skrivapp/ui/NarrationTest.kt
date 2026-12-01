package se.skrivapp.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class NarrationTest {
    private fun seg(t: String, a: Boolean) = Narration.Segment(t, a)

    @Test
    fun saysDoesSaysBecomesTwoBubblesWithActionBetween() {
        assertEquals(
            listOf(seg("Hej!", false), seg("Astrid rättar till glasögonen", true), seg("Vad vill du?", false)),
            Narration.split("Hej! *rättar till glasögonen* Vad vill du?", "Astrid"),
        )
    }

    @Test
    fun actionWithSubjectKeepsIt() {
        assertEquals(listOf(seg("Hon ler", true)), Narration.split("*Hon ler*", "Astrid"))
        assertEquals(listOf(seg("Astrid ler", true)), Narration.split("*Astrid ler*", "Astrid"))
    }

    @Test
    fun punctuationLeftOversAreDropped() {
        assertEquals(listOf(seg("Astrid skrattar", true)), Narration.split("*skrattar*.", "Astrid"))
    }

    @Test
    fun unfinishedActionWhileStreaming() {
        assertEquals(listOf(seg("Okej", false), seg("Astrid går mot", true)), Narration.split("Okej *går mot", "Astrid"))
    }

    @Test
    fun plainTextIsOneBubble() {
        assertEquals(listOf(seg("Bara text", false)), Narration.split("Bara text", "Astrid"))
        assertEquals(emptyList<Narration.Segment>(), Narration.split("", "Astrid"))
    }

    @Test
    fun userActionsGetNoName() {
        assertEquals(listOf(seg("vinkar", true), seg("Hej!", false)), Narration.split("*vinkar* Hej!", null))
    }
}
