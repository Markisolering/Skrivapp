package se.skrivapp.studio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import se.skrivapp.ai.AiService
import se.skrivapp.ai.Scenario
import se.skrivapp.background.BackgroundWork
import se.skrivapp.data.Character
import se.skrivapp.data.Chat
import se.skrivapp.data.Gender
import se.skrivapp.data.Repository

/** Gör om ett slumpat scenario till riktiga karaktärer och en chatt. */
class ScenarioMaker(private val repo: Repository, private val ai: AiService, private val work: BackgroundWork) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /**
     * Skapar karaktärerna och chatten och returnerar chattens id.
     * Med [portraits] skapas porträtten i bakgrunden (chatten kan användas direkt).
     */
    fun create(scenario: Scenario, portraits: Boolean): String {
        val start = repo.characters.value.size
        val characters = scenario.characters.mapIndexed { i, c ->
            Character(
                name = c.name,
                persona = scenario.personaWithRelations(c),
                appearance = c.appearance,
                gender = c.gender,
                colorIndex = start + i,
            )
        }
        characters.forEach { repo.upsertCharacter(it) }
        val chat = Chat(
            title = scenario.title.ifBlank { characters.joinToString(", ") { it.name } },
            scenario = scenario.scenarioText(),
            participantIds = characters.map { it.id },
            activeIds = characters.map { it.id },
        )
        repo.createChat(chat)
        if (portraits) characters.forEach { portrait(it) }
        return chat.id
    }

    private fun portrait(c: Character) {
        val token = work.begin("Skapar porträtt av ${c.name}…")
        scope.launch {
            var done: String? = null
            try {
                val who = Gender.english(c.gender).let { if (it.isBlank()) "" else "$it, " }
                val prompt = "Portrait of ${c.name}, $who${c.appearance.ifBlank { c.persona.take(300) }}. " +
                    "Head and shoulders, expressive, high quality digital illustration."
                val gen = ai.generateImage(prompt)
                // Läs om karaktären – den kan ha ändrats under tiden.
                repo.character(c.id)?.let { repo.upsertCharacter(it.copy(avatarPath = gen.file.absolutePath)) }
                done = "Porträttet av ${c.name} är klart"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                done = "Porträttet av ${c.name} kunde inte skapas: ${e.message}"
            } finally {
                work.end(token, done)
            }
        }
    }
}
