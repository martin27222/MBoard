// Merkliste der letzten übernommenen Wörter mit ihrer Stelle im Text; rücknehmbare (Autokorrektur, Kürzel) tragen ein Objekt.
// Exports: RevertTrail.  Dependencies: keine.
// WHY: das Original kennt nur das zuletzt übernommene Wort.  Wird ein Fehler erst zwei, drei Wörter später bemerkt
//     und bis an das korrigierte Wort zurückgelöscht, soll das Getippte genauso zurückkommen wie direkt danach.
// WHY Stelle UND Text prüfen: dasselbe Wort kann mehrfach im Text stehen; nur die gemerkte Stelle ist die Korrektur.
// WHY generisch: der Kern kennt die Klassen des Originals nicht; die Brücke hängt ihr Objekt als [T] an.
package io.github.martin27222.mboard.core

class RevertTrail<T : Any> {
    /** [payload] null: gewöhnliches Wort, nicht rücknehmbar; zählt nur als "danach getippt". */
    private class Entry<T>(val committed: String, val separator: String, val endPos: Int, val payload: T?)

    private val entries: MutableList<Entry<T>> = ArrayList()

    /**
     * Merkt jedes übernommene Wort: [committed] endet an Textstelle [endPos], danach folgt [separator]
     * (leer, wenn keines eingefügt wird).  [payload] nur bei rücknehmbaren Übernahmen, sonst null.
     * Ältere Einträge ab dem Wortanfang verfallen: dort wurde neu geschrieben.
     */
    @Synchronized
    fun remember(committed: String, separator: String, endPos: Int, payload: T?) {
        entries.removeAll { it.endPos >= endPos - committed.length }
        entries.add(Entry(committed, separator, endPos, payload))
        if (entries.size > LIMIT) entries.removeAt(0)
    }

    /**
     * Cursor steht an [cursor] direkt hinter Wort + Trennzeichen einer gemerkten Übernahme (der nächste Löschschritt
     * träfe das Trennzeichen), und sie liegt höchstens [reachWords] Wörter zurück (1 = letztes Wort).
     * Liefert und entfernt sie; sonst null.  [textBeforeCursor]: Text bis zum Cursor (Ende genügt).
     */
    @Synchronized
    fun takeAfterSeparator(textBeforeCursor: CharSequence, cursor: Int, reachWords: Int): T? = take(reachWords) {
        it.separator.isNotEmpty() && matches(it.committed + it.separator, it.endPos + it.separator.length, textBeforeCursor, cursor)
    }

    /** Wie [takeAfterSeparator], aber der Cursor steht direkt am Wortende (Trennzeichen schon gelöscht). */
    @Synchronized
    fun takeAtWordEnd(textBeforeCursor: CharSequence, cursor: Int, reachWords: Int): T? = take(reachWords) {
        matches(it.committed, it.endPos, textBeforeCursor, cursor)
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    private fun take(reachWords: Int, predicate: (Entry<T>) -> Boolean): T? {
        val index: Int = entries.indexOfLast { it.payload != null && predicate(it) }
        if (index < 0) return null
        val entry: Entry<T> = entries[index]
        // WHY über Textstellen gezählt: gelöschte und neu getippte Wörter zählen so nur einmal
        val wordsAfter: Int = entries.count { it.endPos > entry.endPos }
        if (wordsAfter >= reachWords) return null
        entries.removeAt(index)
        return entry.payload
    }

    /** [expected] steht unmittelbar vor dem Cursor, beginnt an einer Wortgrenze und endet an der gemerkten Stelle. */
    private fun matches(expected: String, expectedCursor: Int, textBeforeCursor: CharSequence, cursor: Int): Boolean {
        if (cursor != expectedCursor || !textBeforeCursor.endsWith(expected)) return false
        val start: Int = textBeforeCursor.length - expected.length
        // WHY: ist der Text vor dem Wort nicht mitgeliefert, zählt nur der Feldanfang als Wortgrenze
        return if (start == 0) cursor == expected.length else !textBeforeCursor[start - 1].isLetterOrDigit()
    }

    companion object {
        /** So viele letzte Wörter werden gemerkt = größte einstellbare Reichweite. */
        const val LIMIT: Int = 20
    }
}
