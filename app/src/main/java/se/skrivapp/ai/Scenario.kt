package se.skrivapp.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import se.skrivapp.data.Gender

/** En plats för en karaktär i ett slumpat scenario. Tomma fält = AI:n väljer. */
data class ScenarioSlot(
    /** [Gender.FEMALE], [Gender.MALE] eller tomt för slumpat. */
    val gender: String = Gender.UNSPECIFIED,
    val name: String = "",
    /** Utseende (helt eller delvis), eller tomt. */
    val appearance: String = "",
)

/** Vad AI:n ska skapa. Personligheter skapas alltid. */
data class ScenarioRequest(
    val slots: List<ScenarioSlot>,
    val theme: String = "",
    /** Låt AI:n fylla i/utveckla utseendet. Av = utseendet används som det är. */
    val fillAppearance: Boolean = true,
    val relationships: Boolean = true,
    val setting: Boolean = true,
    val goal: Boolean = false,
)

data class ScenarioCharacter(
    val name: String,
    val gender: String,
    val appearance: String,
    val persona: String,
)

data class ScenarioRelation(val a: String, val b: String, val description: String)

data class Scenario(
    val title: String,
    val setting: String,
    val goal: String,
    val characters: List<ScenarioCharacter>,
    val relationships: List<ScenarioRelation>,
) {
    /** Text till chattens "Scen / bakgrund". */
    fun scenarioText(): String = buildString {
        if (setting.isNotBlank()) appendLine(setting.trim())
        if (relationships.isNotEmpty()) {
            if (isNotEmpty()) appendLine()
            appendLine("Relationer:")
            relationships.forEach { appendLine("- ${it.a} & ${it.b}: ${it.description}") }
        }
        if (goal.isNotBlank()) {
            if (isNotEmpty()) appendLine()
            appendLine("Mål: ${goal.trim()}")
        }
    }.trim()

    /** Karaktärens personlighet, med de relationer som rör just den. */
    fun personaWithRelations(c: ScenarioCharacter): String {
        val mine = relationships.filter { it.a.equals(c.name, true) || it.b.equals(c.name, true) }
        if (mine.isEmpty()) return c.persona.trim()
        return c.persona.trim() + "\n\nRelationer: " + mine.joinToString(" ") { r ->
            val other = if (r.a.equals(c.name, true)) r.b else r.a
            "Med $other: ${r.description.trim().trimEnd('.')}."
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }

        /** Tolkar AI:ns svar. Tål text runt JSON:en och ```-block. */
        fun parse(text: String): Scenario {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            if (start < 0 || end <= start) throw AiException("AI:n svarade inte med ett scenario. Försök igen.")
            val root = runCatching { json.parseToJsonElement(text.substring(start, end + 1)).jsonObject }
                .getOrElse { throw AiException("Kunde inte läsa scenariot från AI:n. Försök igen.") }
            fun JsonObject.str(k: String) = this[k]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }.orEmpty()
            val chars = (root["characters"] as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val name = o.str("name").trim()
                if (name.isEmpty()) return@mapNotNull null
                ScenarioCharacter(
                    name = name,
                    gender = when (o.str("gender").lowercase()) {
                        "female", "kvinna", "woman", "f" -> Gender.FEMALE
                        "male", "man", "m" -> Gender.MALE
                        else -> Gender.UNSPECIFIED
                    },
                    appearance = o.str("appearance").trim(),
                    persona = o.str("persona").trim(),
                )
            }
            if (chars.isEmpty()) throw AiException("Scenariot saknade karaktärer. Försök igen.")
            val rels = (root["relationships"] as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val between = (o["between"] as? JsonArray)?.mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
                val a = between?.getOrNull(0) ?: o.str("a")
                val b = between?.getOrNull(1) ?: o.str("b")
                val d = o.str("description")
                if (a.isBlank() || b.isBlank() || d.isBlank()) null else ScenarioRelation(a, b, d)
            }
            return Scenario(
                title = root.str("title").trim(),
                setting = root.str("setting").trim(),
                goal = root.str("goal").trim(),
                characters = chars,
                relationships = rels,
            )
        }

        /** Prompt till text-AI:n. */
        fun prompt(req: ScenarioRequest): Pair<String, List<Turn>> {
            val system = buildString {
                appendLine("Du skapar karaktärer och scenarier för en svensk gruppchatt med AI-karaktärer.")
                appendLine("Svara ENDAST med giltig JSON (ingen annan text) enligt detta schema:")
                appendLine("""{"title": "kort titel på svenska",""")
                appendLine(""" "setting": ${if (req.setting) "\"plats, situation och bakgrund på svenska (3–6 meningar)\"" else "\"\""},""")
                appendLine(""" "goal": ${if (req.goal) "\"ett tydligt mål som karaktärerna strävar mot, med något som står i vägen (1–3 meningar, svenska)\"" else "\"\""},""")
                appendLine(""" "characters": [{"name": "...", "gender": "female|male",""")
                appendLine("""   "appearance": "utseende på ENGELSKA, konkret och visuellt (används för bildgenerering)",""")
                appendLine("""   "persona": "personlighet, bakgrund, mål, hemligheter och sätt att prata, på svenska (4–8 meningar)"}],""")
                appendLine(""" "relationships": ${if (req.relationships) "[{\"between\": [\"Namn1\", \"Namn2\"], \"description\": \"hur de känner varandra och vad som spänner mellan dem, på svenska\"}]" else "[]"}}""")
                appendLine()
                appendLine("Regler:")
                appendLine("- Skapa exakt ${req.slots.size} karaktärer, i samma ordning som platserna nedan.")
                appendLine("- Följ allt som är angivet för en plats (namn, kön, utseende). Tomt = du väljer fritt.")
                if (req.fillAppearance) {
                    appendLine("- Utseende: behåll angivna drag och lägg till fler så att beskrivningen blir fullständig.")
                } else {
                    appendLine("- Utseende: använd exakt det angivna utseendet (översatt till engelska); är det tomt, lämna \"appearance\" tomt.")
                }
                appendLine("- Gör karaktärerna olika varandra, levande och med något som skapar spänning eller humor.")
                if (req.relationships) appendLine("- Beskriv en relation för varje par som spelar roll (minst en per karaktär).")
                if (req.goal) appendLine("- Målet ska ge berättelsen riktning och vara något karaktärerna kan arbeta mot i chatten.")
            }
            val user = buildString {
                if (req.theme.isNotBlank()) appendLine("Tema: ${req.theme.trim()}") else appendLine("Tema: valfritt, överraska mig.")
                appendLine()
                req.slots.forEachIndexed { i, s ->
                    val gender = when (s.gender) { Gender.FEMALE -> "kvinna"; Gender.MALE -> "man"; else -> "valfritt" }
                    appendLine("Plats ${i + 1}: namn: ${s.name.ifBlank { "valfritt" }}; kön: $gender; utseende: ${s.appearance.ifBlank { "valfritt" }}")
                }
            }
            return system to listOf(Turn(Role.USER, user))
        }
    }
}
