package se.skrivapp.chat

import se.skrivapp.data.Character

/**
 * Tar reda på vem ett meddelande riktar sig till.
 *
 * - Namn först i meddelandet ("Astrid, …", "Hej Viktor!", "@Astrid", "Astrid och Viktor: …")
 *   → bara de svarar.
 * - Annars: namn som nämns någonstans i meddelandet → de svarar.
 * - Inga namn → null (alla aktiva svarar som vanligt).
 *
 * Bara hela namnet räknas, så "Astrids bok" tilltalar inte Astrid.
 */
object Addressees {

    private val GREETINGS = setOf(
        "hej", "hejsan", "hallå", "halla", "tja", "tjena", "tjenare", "god", "morgon", "kväll", "dag",
        "hey", "hi", "hello", "yo", "ok", "okej", "okay", "kära", "snälla", "du", "ni", "och", "&", "and",
    )

    fun find(text: String, participants: List<Character>): List<String>? {
        val named = participants.filter { it.name.isNotBlank() }
        if (named.isEmpty()) return null

        // Alla omnämnanden med position, i den ordning de förekommer.
        val mentions = named.mapNotNull { c ->
            Regex("(?<![\\p{L}\\p{N}])@?${Regex.escape(c.name)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
                .find(text)?.let { it.range.first to c }
        }.sortedBy { it.first }
        if (mentions.isEmpty()) return null

        // Namn i början: hoppa över hälsningsord och skiljetecken, ta sedan namn i följd.
        val leading = mutableListOf<Character>()
        var rest = text
        while (true) {
            rest = rest.trimStart { !it.isLetterOrDigit() && it != '@' && it != '&' }
            if (rest.isEmpty()) break
            val match = named.firstOrNull { c ->
                Regex("^@?${Regex.escape(c.name)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE).containsMatchIn(rest)
            }
            if (match != null) {
                if (match !in leading) leading += match
                rest = rest.replaceFirst(Regex("^@?${Regex.escape(match.name)}", RegexOption.IGNORE_CASE), "")
                continue
            }
            val word = Regex("^[\\p{L}&]+").find(rest)?.value?.lowercase() ?: break
            if (word in GREETINGS) {
                rest = rest.substring(word.length)
                continue
            }
            break
        }
        val chosen = leading.ifEmpty { mentions.map { it.second } }
        return chosen.map { it.id }.distinct()
    }
}
