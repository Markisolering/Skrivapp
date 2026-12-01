package se.skrivapp.ai

/**
 * Karaktärer ber om en bild genom att skriva "[BILD: beskrivning]" sist i sin replik.
 * Fungerar med alla textmodeller (Claude, OpenAI, egna API:er).
 */
object ImageTag {
    const val EXAMPLE = "[BILD: a detailed English description of the image]"

    private val TAG = Regex("""\[\s*(?:BILD|IMAGE|FOTO|PHOTO)\s*:\s*([^\]]+)\]""", RegexOption.IGNORE_CASE)
    private val OPEN = Regex("""\[\s*(?:B(?:I(?:L(?:D)?)?)?|I(?:M(?:A(?:G(?:E)?)?)?)?|F(?:O(?:T(?:O)?)?)?|P(?:H(?:O(?:T(?:O)?)?)?)?)?\s*:?[^\]]*$""", RegexOption.IGNORE_CASE)

    fun format(prompt: String) = "[BILD: $prompt]"

    /** Första bildbeskrivningen i texten, om någon. */
    fun prompt(text: String): String? = TAG.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }

    /** Texten utan bildtaggar. */
    fun strip(text: String): String = TAG.replace(text, "").replace(Regex("\n{3,}"), "\n\n").trim()

    /**
     * Det som ska visas medan svaret strömmar: färdiga taggar tas bort, och en
     * påbörjad tagg i slutet döljs så att den inte blinkar förbi.
     */
    fun visible(streaming: String): String {
        val s = TAG.replace(streaming, "").trimEnd()
        val start = s.lastIndexOf('[')
        return if (start >= 0 && OPEN.matches(s.substring(start))) s.substring(0, start).trimEnd() else s
    }
}
