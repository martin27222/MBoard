// Persönliche Wort-Datenbank im Speicher: Wort (exakte Schreibweise) -> Score, Zeitpunkt, Sprachprofil.
// Exports: WordEntry, WordSink, WordStore.  Dependencies: Decay, Journal.
// WHY im Speicher + Sink: Bewertung läuft bei jedem Tastendruck; die Datenbank wird nur asynchron nachgeführt.
// WHY ConcurrentHashMap: Lernen (UI-Thread) und Bewerten (Vorschlags-Thread) greifen gleichzeitig zu.
package io.github.martin27222.mboard.core

import java.util.concurrent.ConcurrentHashMap

/** [score] gilt zum Zeitpunkt [lastMs]; aktueller Wert -> [Decay.scoreAt]. */
/**
 * [profile]: Sprachprofil, Anteil der Punkte je Sprache ("de" -> 0,8); Summe höchstens 1, der Rest hat keine Sprache.
 * WHY Anteile statt Punkte je Sprache: verblassen und zurücknehmen ändern nur [score], das Profil bleibt gültig.
 */
data class WordEntry(val word: String, val score: Double, val lastMs: Long, val profile: Map<String, Double>)

/** Empfänger für Änderungen (Datenbank).  Wird nach jeder Änderung im Speicher aufgerufen. */
interface WordSink {
    fun upsert(entry: WordEntry)
    fun delete(word: String)
    fun deleteAll()
}

class WordStore(initial: Collection<WordEntry>, private val sink: WordSink, private val journal: Journal) {
    private val map: ConcurrentHashMap<String, WordEntry> =
        ConcurrentHashMap(initial.associateBy { it.word })

    val size: Int get() = map.size

    fun get(word: String): WordEntry? = map[word]

    fun contains(word: String): Boolean = map.containsKey(word)

    fun scoreAt(word: String, nowMs: Long, halfLifeDays: Double): Double =
        map[word]?.let { Decay.scoreAt(it, nowMs, halfLifeDays) } ?: 0.0

    fun profileOf(word: String): Map<String, Double> = map[word]?.profile ?: emptyMap()

    /**
     * Wertet den bisherigen Score auf [nowMs] ab und addiert [points].
     * [parts]: Aufteilung der neuen Punkte auf Sprachen (Summe 1) oder leer = ohne Sprache; das Profil wird nach Punkten gemittelt.
     */
    fun add(word: String, points: Double, nowMs: Long, halfLifeDays: Double, parts: Map<String, Double>): WordEntry {
        val updated: WordEntry = map.compute(word) { _, old ->
            val base: Double = old?.let { Decay.scoreAt(it, nowMs, halfLifeDays) } ?: 0.0
            val oldProfile: Map<String, Double> = old?.profile ?: emptyMap()
            val total: Double = base + points
            val profile: Map<String, Double> =
                if (total <= 0.0) oldProfile
                else (oldProfile.keys + parts.keys).associateWith { (base * (oldProfile[it] ?: 0.0) + points * (parts[it] ?: 0.0)) / total }
            WordEntry(word, total, nowMs, profile)
        } ?: error("compute returned null for $word")
        sink.upsert(updated)
        journal.record(word, points, nowMs, halfLifeDays)
        return updated
    }

    /** Nimmt [points] zurück (Wort wurde nachträglich geändert).  Fällt der Score unter [deleteThreshold], wird gelöscht. */
    fun subtract(word: String, points: Double, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double) {
        var applied = 0.0
        val updated: WordEntry? = map.computeIfPresent(word) { _, old ->
            val before: Double = Decay.scoreAt(old, nowMs, halfLifeDays)
            val rest: Double = before - points
            applied = if (rest < deleteThreshold) -before else -points
            if (rest < deleteThreshold) null else WordEntry(word, rest, nowMs, old.profile)
        }
        if (updated == null) sink.delete(word) else sink.upsert(updated)
        if (applied != 0.0) journal.record(word, applied, nowMs, halfLifeDays)
    }

    /**
     * Nimmt alle Score-Änderungen seit [sinceMs] zurück (auf [Journal.BUCKET_MS] genau, eher etwas mehr).
     * Wörter, die nur in dieser Zeit gelernt wurden, verschwinden; ältere bekommen ihren Stand von davor.
     * Liefert die Anzahl geänderter Wörter.
     */
    fun undoSince(sinceMs: Long, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int {
        val changes: Map<String, Double> = journal.takeFrom(sinceMs)
            .groupBy { it.word }
            .mapValues { (_, entries) -> entries.sumOf { it.delta * Decay.factor(nowMs - it.bucketMs, halfLifeDays) } }
            .filterValues { it != 0.0 }
        changes.forEach { (word, change) ->
            val updated: WordEntry? = map.compute(word) { _, old ->
                val rest: Double = (old?.let { Decay.scoreAt(it, nowMs, halfLifeDays) } ?: 0.0) - change
                // WHY UNDO_EPSILON: Rundungsreste eines vollständig zurückgenommenen Worts sollen nicht als Score 0,00 stehen bleiben
                if (rest < maxOf(deleteThreshold, UNDO_EPSILON)) null else WordEntry(word, rest, nowMs, old?.profile ?: emptyMap())
            }
            if (updated == null) sink.delete(word) else sink.upsert(updated)
        }
        return changes.size
    }

    /** Löscht [word] samt Tagebuch (von Hand oder verblasst; nicht zurücknehmbar). */
    fun remove(word: String) {
        if (map.remove(word) != null) sink.delete(word)
        journal.forget(word)
    }

    fun clear() {
        map.clear()
        sink.deleteAll()
        journal.clear()
    }

    /** Löscht alle Wörter, deren aktueller Score unter [deleteThreshold] liegt.  Liefert die Anzahl. */
    fun prune(nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int {
        val faded: List<String> = map.values
            .filter { Decay.scoreAt(it, nowMs, halfLifeDays) < deleteThreshold }
            .map { it.word }
        faded.forEach { remove(it) }
        return faded.size
    }

    fun snapshot(): List<WordEntry> = map.values.toList()

    /**
     * Summe aller aktuellen Scores (N im Wahrscheinlichkeitsmodell, [FrequencyModel]).
     * WHY je Aufruf neu statt mitgeführt: jeder Eintrag verblasst ab seinem eigenen Zeitpunkt; eine laufende Summe bräuchte eine zweite Buchführung.
     */
    fun totalAt(nowMs: Long, halfLifeDays: Double): Double = map.values.sumOf { Decay.scoreAt(it, nowMs, halfLifeDays) }

    /** Wie [totalAt], nur Einträge, deren Schlüssel mit [prefix] beginnt ([PairStore.totalAfter]).  WHY ohne [snapshot]: keine Kopie je Tastendruck. */
    fun totalWithPrefix(prefix: String, nowMs: Long, halfLifeDays: Double): Double =
        map.values.filter { it.word.startsWith(prefix) }.sumOf { Decay.scoreAt(it, nowMs, halfLifeDays) }

    private companion object {
        const val UNDO_EPSILON: Double = 1e-6
    }
}
