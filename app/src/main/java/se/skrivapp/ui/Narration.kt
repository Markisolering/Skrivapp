package se.skrivapp.ui

/**
 * Delar upp ett meddelande i repliker och handlingar. Handlingar skrivs mellan
 * *asterisker* och visas som berättarrader mellan pratbubblorna.
 */
object Narration {
    data class Segment(val text: String, val action: Boolean)

    private val ACTION = Regex("""\*([^*\n]+)\*""")
    private val ONLY_PUNCTUATION = Regex("""^[\p{P}\p{S}\s]*$""")

    /**
     * @param actor namnet som läggs till före en handling utan subjekt
     *   ("*rättar till glasögonen*" → "Astrid rättar till glasögonen"), eller null.
     */
    fun split(text: String, actor: String?): List<Segment> {
        val out = mutableListOf<Segment>()
        fun speech(s: String) {
            // En ensam * betyder att en handling håller på att skrivas (strömmande svar).
            val open = s.indexOf('*')
            val said = if (open >= 0) s.substring(0, open) else s
            val t = said.trim()
            if (t.isNotEmpty() && !ONLY_PUNCTUATION.matches(t)) out += Segment(t, action = false)
            if (open >= 0) action(s.substring(open + 1), out, actor)
        }
        var last = 0
        ACTION.findAll(text).forEach { m ->
            speech(text.substring(last, m.range.first))
            action(m.groupValues[1], out, actor)
            last = m.range.last + 1
        }
        speech(text.substring(last))
        return out
    }

    private fun action(raw: String, out: MutableList<Segment>, actor: String?) {
        val t = raw.trim().trimEnd('*').trim()
        if (t.isEmpty()) return
        val withActor = if (actor != null && t.first().isLowerCase() && !t.startsWith(actor, ignoreCase = true)) {
            "$actor $t"
        } else t
        out += Segment(withActor, action = true)
    }
}
