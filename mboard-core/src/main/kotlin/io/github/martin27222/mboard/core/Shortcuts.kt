// Baustein A: Kürzel -> Zieltext.  Exakter Treffer wird am Wortende immer ersetzt (einzige feste Regel).
// Exports: ShortcutSink, ShortcutHit, ShortcutTable.  Dependencies: WordForms.
// WHY Sonderfall Satzanfang: die Tastatur schreibt dort automatisch groß ("Mfg"); das Kürzel soll trotzdem greifen.
// WHY Kürzel mit Zeichen am Ende ("mz."): Leer-/Satzzeichen beenden das Wort, die Tastatur kennt dann nur "mz".
//     Deshalb wird zusätzlich "Wort + auslösendes Zeichen" nachgeschlagen; bei Treffer gehört das Zeichen zum Kürzel.
package io.github.martin27222.mboard.core

import java.util.concurrent.ConcurrentHashMap

interface ShortcutSink {
    fun upsert(key: String, target: String)
    fun delete(key: String)
}

/** [consumesSeparator]: das auslösende Zeichen gehört zum Kürzel ("mz.") und wird nicht ins Feld geschrieben. */
data class ShortcutHit(val target: String, val consumesSeparator: Boolean)

class ShortcutTable(initial: Map<String, String>, private val sink: ShortcutSink) {
    private val map: ConcurrentHashMap<String, String> = ConcurrentHashMap(initial)

    /**
     * Treffer für [typed] oder null.  [separator]: das Zeichen, das das Wort gerade beendet (leer: keines bekannt).
     * Am Satzanfang zählt auch die kleine Form; der Zieltext beginnt dann groß.
     */
    fun expand(typed: String, atSentenceStart: Boolean, separator: String = ""): ShortcutHit? {
        // WHY zuerst mit Zeichen: "mz." ist genauer als "mz"
        if (separator.isNotEmpty()) lookup(typed + separator, atSentenceStart)?.let { return ShortcutHit(it, true) }
        return lookup(typed, atSentenceStart)?.let { ShortcutHit(it, false) }
    }

    fun isShortcut(typed: String, atSentenceStart: Boolean): Boolean = lookup(typed, atSentenceStart) != null

    /**
     * [typed] ist der Wortteil eines Kürzels mit Zeichen am Ende ("mz" von "mz.").
     * Mit [committed]: nur wenn [committed] dessen Zieltext ist (klein oder am Satzanfang groß).
     */
    fun isStemOfSeparatorKey(typed: String, committed: String? = null): Boolean {
        val lower: String = WordForms.lowerFirst(typed)
        return map.any { (key, target) ->
            key.length == typed.length + 1 && !key.last().isLetterOrDigit() && when {
                key.startsWith(typed) -> committed == null || committed == target || committed == WordForms.sentenceCase(target)
                key.startsWith(lower) -> committed == null || committed == WordForms.upperFirst(target)
                else -> false
            }
        }
    }

    private fun lookup(key: String, atSentenceStart: Boolean): String? {
        val exact: String? = map[key]
        if (exact != null) return exact
        if (!atSentenceStart) return null
        return map[WordForms.lowerFirst(key)]?.let { WordForms.upperFirst(it) }
    }

    fun put(key: String, target: String) {
        require(isValidKey(key)) { "invalid shortcut key: $key" }
        require(target.isNotEmpty()) { "empty shortcut target for $key" }
        map[key] = target
        sink.upsert(key, target)
    }

    fun remove(key: String) {
        if (map.remove(key) != null) sink.delete(key)
    }

    fun snapshot(): Map<String, String> = map.toMap()

    companion object {
        /**
         * Ein Kürzel beginnt mit einem Buchstaben, danach nur Buchstaben und Ziffern; am Ende ist EIN anderes
         * Zeichen erlaubt ("mz.", "tel#"), aber kein Leerraum.
         * WHY: nur so tippt die Tastatur es als EIN Wort (Wortbeginn = Buchstabe; Leer-/Satzzeichen beenden das Wort).
         *     Das eine Zeichen am Ende ist entweder genau dieses beendende Zeichen oder Teil des Wortes ("#").
         */
        fun isValidKey(key: String): Boolean {
            if (key.isEmpty() || !key.first().isLetter()) return false
            val last: Char = key.last()
            val lastOk: Boolean = last.isLetterOrDigit() || (key.length > 1 && !last.isWhitespace() && !last.isSurrogate())
            return lastOk && key.dropLast(1).all { it.isLetterOrDigit() }
        }
    }
}
