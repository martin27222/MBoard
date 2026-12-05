// Erkennt am Text vor dem Cursor, ob das aktuelle Wort einen Satz beginnt.
// WHY eigene Erkennung statt Umschalt-Automatik des Originals: die ist aus (Vorgabe Martin) und liefert dann nie "Satzanfang".
// WHY Heuristik ohne Sprachmodell: nur das Zeichen vor dem Wort zählt; Abkürzungen/Ordnungszahlen grob über Form und kurze Liste.
package io.github.martin27222.mboard.core

import java.util.Locale

object SentenceStart {
    /** So viel Text vor dem Cursor reicht für Wort + Lücke + Wort davor. */
    const val LOOK_BEHIND_CHARS: Int = 100

    private const val SENTENCE_END_MARKS: String = "!?‽"
    private const val OPENING_MARKS: String = "\"'„‚«»(["
    private const val CLOSING_MARKS: String = "\"'“”‘’»«)]"
    private val WORD_INNER: Set<Char> = setOf('\'', '’', '-')

    /**
     * Abkürzungen, nach denen der Satz fast nie endet (Vergleich klein, ohne Punkt).
     * WHY feste Liste: ohne Sprachmodell nicht ableitbar; nur eindeutige Fälle, "usw."/"etc." enden oft einen Satz -> nicht drin.
     */
    private val ABBREVIATIONS: Set<String> = setOf(
        "bzw", "ca", "vgl", "inkl", "exkl", "evtl", "ggf", "bspw", "sog", "nr", "dr", "prof", "hr", "fr", "str", "tel", "vs", "mr", "mrs", "ms",
    )

    /**
     * [textBeforeCursor]: Text vor dem Cursor, endet mit dem (Teil-)Wort, um das es geht.
     * [complete]: der Text reicht bis zum Feldanfang (kürzer als angefragt).
     * Satzanfang = Feldanfang, neue Zeile oder Wort davor endet mit . ! ?
     * Kein Satzanfang nach ".." oder "…" (Vorgabe Martin), Ordnungszahl ("3."), Initiale/Abkürzung ("z. B.", "d.h.", "bzw.").
     * Kein Satzanfang, wenn das Wort an Ziffern klebt ("1x").
     */
    fun isAt(textBeforeCursor: CharSequence, complete: Boolean): Boolean {
        val text: String = textBeforeCursor.toString()
        val token: String = text.takeLastWhile { it.isLetterOrDigit() || it in WORD_INNER }
        // WHY: Ziffern beginnen beim Original kein Wort (SpacingAndPunctuations.isWordCodePoint) -> beginnt das Zeichen-Stück
        // mit einer Ziffer, startet das getippte Wort mitten darin ("1x": Wort "x") und klebt an der Zahl wie "Ende.weiter".
        if (token.firstOrNull()?.isDigit() == true) return false
        val beforeWord: String = text.dropLast(token.length).dropLastWhile { it in OPENING_MARKS }
        if (beforeWord.isEmpty()) return complete
        if (!beforeWord.last().isWhitespace()) return false // "Ende.weiter", Wort klebt am Zeichen davor
        val gap: String = beforeWord.takeLastWhile { it.isWhitespace() }
        if ('\n' in gap) return true
        val before: String = beforeWord.dropLast(gap.length)
        if (before.isEmpty()) return complete
        return endsSentence(before.takeLastWhile { !it.isWhitespace() }.dropLastWhile { it in CLOSING_MARKS })
    }

    private fun endsSentence(token: String): Boolean {
        if (token.isEmpty()) return false
        val last: Char = token.last()
        if (last in SENTENCE_END_MARKS) return true
        if (last != '.' || token.endsWith("..")) return false
        val stem: String = token.dropLast(1).dropWhile { it in OPENING_MARKS }
        return when {
            stem.isEmpty() -> true // allein stehender Punkt
            '.' in stem -> false // "z.B.", "d.h."
            stem.all { it.isDigit() } -> false // Ordnungszahl "am 3. Mai"
            stem.length == 1 -> false // Initiale/Abkürzung "M. Xinner", "z. B."
            else -> stem.lowercase(Locale.ROOT) !in ABBREVIATIONS
        }
    }
}
