package se.skrivapp.studio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import se.skrivapp.ai.ScenarioRequest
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

    /** Läget för slumpningen – lever i appen, så den fortsätter när man lämnar skärmen eller appen. */
    sealed interface State {
        data object Idle : State
        data class Running(val provider: String) : State
        data class Done(val scenario: Scenario, val provider: String) : State
        data class Failed(val message: String) : State
    }

    val state = MutableStateFlow<State>(State.Idle)

    /** Senaste formuläret, så att det finns kvar när man kommer tillbaka. */
    var lastRequest: ScenarioRequest? = null
        private set
    var lastProvider: String? = null
        private set
    var lastPortraits: Boolean = false

    private var job: Job? = null

    /**
     * Slumpar i bakgrunden med vald text-AI. Ligger appen i bakgrunden när den är klar
     * kommer en notis som öppnar förhandsvisningen.
     */
    fun generate(req: ScenarioRequest, provider: String) {
        if (job?.isActive == true) return
        lastRequest = req
        lastProvider = provider
        val name = ai.providerName(provider)
        state.value = State.Running(provider)
        val token = work.begin("Slumpar scenario med $name…")
        job = scope.launch {
            var done: String? = null
            try {
                val scenario = ai.generateScenario(req, provider)
                state.value = State.Done(scenario, provider)
                done = "Ditt scenario${scenario.title.takeIf { it.isNotBlank() }?.let { " \"$it\"" }.orEmpty()} är klart – tryck för att se det"
            } catch (e: CancellationException) {
                state.value = State.Idle
                throw e
            } catch (e: Exception) {
                state.value = State.Failed(e.message ?: "Något gick fel")
                done = "Slumpningen misslyckades: ${e.message}"
            } finally {
                work.end(token, done, route = "scenario")
            }
        }
    }

    fun cancel() {
        job?.cancel()
        state.value = State.Idle
    }

    /** Tillbaka till formuläret (t.ex. efter att chatten skapats). */
    fun clear() {
        if (job?.isActive != true) state.value = State.Idle
    }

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
