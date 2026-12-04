// Wortpaare: (Wort davor, Wort) -> Score, mit denselben Regeln wie einzelne Wörter (Punkte, Verblassen, Zurücknehmen).
// WHY auf WordStore aufgesetzt: ein Paar ist ein Eintrag mit dem Schlüssel "davor wort" -> Punkte, Verblassen und Lern-Tagebuch
//     gelten ohne zweite Implementierung.  Das Leerzeichen kann in keinem gelernten Wort vorkommen ([WordForms.isLearnable]).
// WHY Wort davor klein: "Guten Morgen" am Satzanfang und "guten Morgen" mitten im Satz sind dasselbe Paar.
package io.github.martin27222.mboard.core

import java.util.Locale

class PairStore(private val store: WordStore) {
    val size: Int get() = store.size

    fun scoreAt(prev: String, word: String, nowMs: Long, halfLifeDays: Double): Double =
        store.scoreAt(key(prev, word), nowMs, halfLifeDays)

    /**
     * Eigene Paare nach jedem Wort aus [prevs]: Wort davor (klein) -> (Wort -> aktueller Score), in einem Durchlauf.
     * WHY ein Durchlauf für alle: das Wahrscheinlichkeitsmodell braucht Paare(davor) und die Folgewörter jedes Trennungs-Teils ([OwnWords]).
     */
    fun followersOf(prevs: Set<String>, nowMs: Long, halfLifeDays: Double): Map<String, Map<String, Double>> {
        val wanted: Set<String> = prevs.map { normalizedPrev(it) }.toSet()
        if (wanted.isEmpty()) return emptyMap()
        return store.snapshot()
            .mapNotNull { entry ->
                val cut: Int = entry.word.indexOf(SEPARATOR)
                val prev: String = if (cut > 0) entry.word.substring(0, cut) else return@mapNotNull null
                if (prev in wanted) Triple(prev, entry.word.substring(cut + 1), Decay.scoreAt(entry, nowMs, halfLifeDays)) else null
            }
            .groupBy({ it.first }, { it.second to it.third })
            .mapValues { (_, followers) -> followers.toMap() }
    }

    fun add(prev: String, word: String, points: Double, nowMs: Long, halfLifeDays: Double) {
        store.add(key(prev, word), points, nowMs, halfLifeDays, parts = emptyMap())
    }

    fun subtract(prev: String, word: String, points: Double, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double) {
        store.subtract(key(prev, word), points, nowMs, halfLifeDays, deleteThreshold)
    }

    fun undoSince(sinceMs: Long, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int =
        store.undoSince(sinceMs, nowMs, halfLifeDays, deleteThreshold)

    /** Löscht alle Paare, in denen [word] vorkommt (Wort wurde von Hand gelöscht). */
    fun removeWord(word: String) {
        val asPrev: String = normalizedPrev(word) + SEPARATOR
        val asWord: String = SEPARATOR + word
        store.snapshot().map { it.word }.filter { it.startsWith(asPrev) || it.endsWith(asWord) }.forEach { store.remove(it) }
    }

    fun clear() {
        store.clear()
    }

    /**
     * Löscht verblasste Paare und, wenn danach mehr als [maxPairs] bleiben, die schwächsten.  Liefert die Anzahl.
     * WHY Obergrenze: fast jedes getippte Wort erzeugt ein neues Paar; alle liegen im Arbeitsspeicher.
     */
    fun prune(nowMs: Long, halfLifeDays: Double, deleteThreshold: Double, maxPairs: Int): Int {
        val faded: Int = store.prune(nowMs, halfLifeDays, deleteThreshold)
        val weakest: List<String> = store.snapshot()
            .sortedBy { Decay.scoreAt(it, nowMs, halfLifeDays) }
            .take(maxOf(0, store.size - maxPairs))
            .map { it.word }
        weakest.forEach { store.remove(it) }
        return faded + weakest.size
    }

    companion object {
        private const val SEPARATOR: String = " "

        fun normalizedPrev(prev: String): String = prev.lowercase(Locale.ROOT)

        private fun key(prev: String, word: String): String = normalizedPrev(prev) + SEPARATOR + word

        /**
         * [prev], wenn es als "Wort davor" eines Paars zählt, sonst null.  Eine Stelle für Lernen und Bewerten.
         * Nur echte Wörter (keine Zahlen, Adressen, Satzzeichen); nicht über den Satzanfang hinweg; nicht bei abgeschaltetem Baustein.
         */
        fun usablePrev(prev: String?, atSentenceStart: Boolean, config: CoreConfig): String? =
            prev?.takeIf { config.pairsEnabled && !atSentenceStart && WordForms.isLearnable(it) }
    }
}
