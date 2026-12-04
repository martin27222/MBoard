// Schreibweisen-Helfer: Groß-/Kleinschreibung am Wortanfang, lernbare Wörter.
// Exports: WordForms.  Dependencies: keine.
// WHY Locale.ROOT: Ergebnis darf nicht von der Systemsprache abhängen (türkisches i).
package io.github.martin27222.mboard.core

import java.util.Locale

object WordForms {
    private const val MIN_LEARN_LENGTH: Int = 2
    private const val MAX_LEARN_LENGTH: Int = 48
    private val INNER_CONNECTORS: Set<Char> = setOf('\'', '’', '-')
    private val TRAILING_PUNCTUATION: CharArray = charArrayOf('.', ',', '!', '?', ';', ':')

    fun lowerFirst(word: String): String =
        if (word.isEmpty()) word else word.substring(0, 1).lowercase(Locale.ROOT) + word.substring(1)

    fun upperFirst(word: String): String =
        if (word.isEmpty()) word else word.substring(0, 1).uppercase(Locale.ROOT) + word.substring(1)

    /**
     * Wortfamilie: gemeinsamer Anfang mindestens [minStem] Buchstaben, danach je Wort höchstens [maxEnding] Buchstaben ("vertippe", "vertippen",
     * "vertippt", "Vertipper"); ohne Groß/klein.  Gleiche Wörter (bis auf Groß/klein) gehören nicht zur Familie (die zählt das Wort selbst).
     * WHY nur Endungen: deutsche, englische, spanische Beugung hängt fast nur hinten an.
     */
    fun sameFamily(a: String, b: String, minStem: Int, maxEnding: Int): Boolean {
        val x: String = a.lowercase(Locale.ROOT)
        val y: String = b.lowercase(Locale.ROOT)
        val stem: Int = x.zip(y).takeWhile { (c, d) -> c == d }.size
        return x != y && stem >= minStem && x.length - stem <= maxEnding && y.length - stem <= maxEnding
    }

    fun startsLowercase(word: String): Boolean = word.isNotEmpty() && word[0].isLowerCase()

    fun startsUppercase(word: String): Boolean = word.isNotEmpty() && word[0].isUpperCase()

    /**
     * Schreibweise am Satzanfang: erster Buchstabe groß, nur wenn das erste Wort ein reines Wort ist.
     * WHY nicht bei Großbuchstaben im Wort ("iPhone", "eBay"): Schreibweise ist dort Absicht (wie das Original).
     * WHY nicht bei Adressen/Zahlen ("max@example.org", "https://…", "3d"): Kürzel-Ziele, Großschreibung wäre falsch.
     */
    fun sentenceCase(text: String): String {
        val first: String = text.takeWhile { !it.isWhitespace() }.trimEnd(*TRAILING_PUNCTUATION)
        val plainWord: Boolean = first.isNotEmpty() && first.first().isLetter()
            && first.all { it.isLetter() || it in INNER_CONNECTORS } && first.drop(1).none { it.isUpperCase() }
        return if (plainWord) upperFirst(text) else text
    }

    /** Nur echte Wörter lernen: Buchstaben, innen auch Apostroph/Bindestrich.  Keine Ziffern, Leerzeichen, Adressen. */
    fun isLearnable(word: String): Boolean =
        word.length in MIN_LEARN_LENGTH..MAX_LEARN_LENGTH
            && word.first().isLetter() && word.last().isLetter()
            && word.all { it.isLetter() || it in INNER_CONNECTORS }

    /**
     * Schreibweise, unter der ein übernommenes Wort ([committed]) gespeichert wird.
     * Am Satzanfang: klein getippt -> kleine Form (der Großbuchstabe kam von der Tastatur);
     * groß getippt -> kleine Form, wenn sie bekannt ist, sonst wie getippt (Namen, Nomen).
     */
    fun storedForm(typed: String, committed: String, atSentenceStart: Boolean, isLowerKnown: (String) -> Boolean): String {
        if (!atSentenceStart) return committed
        val lower: String = lowerFirst(committed)
        return if (lower != committed && (startsLowercase(typed) || isLowerKnown(lower))) lower else committed
    }
}
