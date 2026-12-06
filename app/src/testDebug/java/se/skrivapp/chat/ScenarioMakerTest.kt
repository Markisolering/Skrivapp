package se.skrivapp.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import se.skrivapp.SkrivApp
import se.skrivapp.ai.Scenario
import se.skrivapp.ai.ScenarioCharacter
import se.skrivapp.ai.ScenarioRelation
import se.skrivapp.data.Gender

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScenarioMakerTest {
    @Test
    fun createsCharactersAndChat() {
        val app = RuntimeEnvironment.getApplication() as SkrivApp
        val before = app.repo.characters.value.size
        val scenario = Scenario(
            title = "Tågmysteriet", setting = "Ett tåg i snöstorm.", goal = "Hitta mördaren.",
            characters = listOf(
                ScenarioCharacter("Greta", Gender.FEMALE, "red hair", "Journalist."),
                ScenarioCharacter("Olof", Gender.MALE, "grey suit", "Konduktör."),
            ),
            relationships = listOf(ScenarioRelation("Greta", "Olof", "Gamla rivaler")),
        )
        val chatId = app.scenarios.create(scenario, portraits = false)

        val chars = app.repo.characters.value.drop(before)
        assertEquals(listOf("Greta", "Olof"), chars.map { it.name })
        assertEquals(Gender.FEMALE, chars[0].gender)
        assertTrue(chars[0].persona.contains("Med Olof: Gamla rivaler"))
        val chat = app.repo.chat(chatId)!!
        assertEquals("Tågmysteriet", chat.title)
        assertEquals(chars.map { it.id }, chat.participantIds)
        assertTrue(chat.scenario.contains("Mål: Hitta mördaren."))
    }
}
