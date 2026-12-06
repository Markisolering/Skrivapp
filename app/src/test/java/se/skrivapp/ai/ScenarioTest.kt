package se.skrivapp.ai

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import se.skrivapp.data.Gender
import se.skrivapp.data.Provider
import se.skrivapp.data.Repository

class ScenarioTest {
    private val sample = """
        Här är ditt scenario:
        ```json
        {"title": "Mord på Orientexpressen",
         "setting": "Ett tåg genom Alperna 1928. Snöstorm.",
         "goal": "Hitta mördaren innan tåget når Wien.",
         "characters": [
           {"name": "Greta", "gender": "female", "appearance": "red curly hair, glasses", "persona": "Skarp journalist."},
           {"name": "Olof", "gender": "male", "appearance": "tall, grey suit", "persona": "Nervös konduktör."}
         ],
         "relationships": [{"between": ["Greta", "Olof"], "description": "Gamla klasskamrater som inte litar på varandra"}]}
        ```
    """.trimIndent()

    @Test
    fun parsesEvenWithTextAroundTheJson() {
        val s = Scenario.parse(sample)
        assertEquals("Mord på Orientexpressen", s.title)
        assertEquals(listOf("Greta", "Olof"), s.characters.map { it.name })
        assertEquals(listOf(Gender.FEMALE, Gender.MALE), s.characters.map { it.gender })
        assertEquals("Greta", s.relationships.single().a)
        assertTrue(s.scenarioText().contains("Mål: Hitta mördaren"))
        assertTrue(s.scenarioText().contains("- Greta & Olof: Gamla klasskamrater"))
        assertEquals("Skarp journalist.\n\nRelationer: Med Olof: Gamla klasskamrater som inte litar på varandra.",
            s.personaWithRelations(s.characters[0]))
    }

    @Test(expected = AiException::class)
    fun noJsonGivesClearError() {
        Scenario.parse("Jag kan tyvärr inte det.")
    }

    @Test
    fun promptFollowsChosenParts() {
        val req = ScenarioRequest(
            slots = listOf(ScenarioSlot(Gender.FEMALE, "Greta", "red hair"), ScenarioSlot()),
            theme = "deckare", fillAppearance = false, relationships = false, setting = true, goal = true,
        )
        val (system, turns) = Scenario.prompt(req)
        assertTrue(system.contains("exakt 2 karaktärer"))
        assertTrue(system.contains("använd exakt det angivna utseendet"))
        assertTrue(system.contains("\"relationships\": []"))
        assertTrue(system.contains("ett tydligt mål"))
        val user = turns.single().text
        assertTrue(user.contains("Tema: deckare"))
        assertTrue(user.contains("Plats 1: namn: Greta; kön: kvinna; utseende: red hair"))
        assertTrue(user.contains("Plats 2: namn: valfritt; kön: valfritt; utseende: valfritt"))
    }

    @Test
    fun yourChoicesWinAndExHumanFallsBack() = runTest {
        val server = MockWebServer()
        val escaped = sample.substringAfter("```json").substringBefore("```").trim()
            .replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        server.enqueue(MockResponse().setBody("data: {\"choices\":[{\"delta\":{\"content\":\"$escaped\"}}]}\n\ndata: [DONE]\n\n"))
        server.start()
        val repo = Repository(kotlin.io.path.createTempDirectory().toFile()).apply { load() }
        // Standard-AI:n är Ex-Human (kan bara rollspela) → OpenAI används för att skapa scenariot.
        repo.saveSettings(repo.settings.value.copy(
            chatProvider = Provider.EXHUMAN, openAiApiKey = "k", openAiBaseUrl = server.url("/v1").toString(),
        ))
        val ai = AiService(repo)
        assertEquals(Provider.OPENAI, ai.toolTextProvider())
        val s = ai.generateScenario(ScenarioRequest(
            slots = listOf(ScenarioSlot(Gender.MALE, "Gustav", "bald"), ScenarioSlot()),
            fillAppearance = false,
        ))
        assertEquals("Gustav", s.characters[0].name)          // ditt namn
        assertEquals(Gender.MALE, s.characters[0].gender)     // ditt kön
        assertEquals("bald", s.characters[0].appearance)      // ditt utseende (AI:n fick inte fylla i)
        assertEquals("", s.characters[1].appearance)          // tomt och "fyll i" av → tomt
        assertEquals("/v1/chat/completions", server.takeRequest().path)
        server.shutdown()

        // Ingen annan text-AI → tydligt fel.
        repo.saveSettings(repo.settings.value.copy(openAiApiKey = ""))
        assertFalse(runCatching { ai.toolTextProvider() }.isSuccess)
    }
}
