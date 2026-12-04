// Lern-Tagebuch: je Wort und Zeitfenster die Summe der Score-Änderungen.  Grundlage für
// "Gelerntes der letzten Stunde / von heute zurücknehmen" (Testen, Fehlbedienung).
// Exports: JournalEntry, JournalSink, Journal.  Dependencies: Decay.
// WHY Zeitfenster statt einzelner Ereignisse: die Reihenfolge der Wörter innerhalb eines Fensters wird nicht
//     gespeichert (README_MBOARD_CORE.md "Datenschutz"), und häufige Wörter belegen nur eine Zeile je Fenster.
// WHY Änderung auf den Fensteranfang zurückgerechnet: beim Zurücknehmen ergibt Abwerten ab Fensteranfang
//     wieder genau den Wert zum Zeitpunkt des Lernens -> kein Rest durch die Fensterbreite.
package io.github.martin27222.mboard.core

/** [delta]: Summe der Änderungen von [word] im Fenster, umgerechnet auf den Fensteranfang [bucketMs]. */
data class JournalEntry(val word: String, val bucketMs: Long, val delta: Double)

interface JournalSink {
    fun upsert(entry: JournalEntry)
    fun deleteWord(word: String)

    /** Löscht alle Fenster ab [bucketMs] (einschließlich). */
    fun deleteFrom(bucketMs: Long)

    /** Löscht alle Fenster vor [bucketMs]. */
    fun deleteBefore(bucketMs: Long)
    fun deleteAll()
}

class Journal(initial: Collection<JournalEntry>, private val sink: JournalSink) {
    private data class Key(val word: String, val bucketMs: Long)

    private val map: MutableMap<Key, Double> = initial.associateTo(HashMap()) { Key(it.word, it.bucketMs) to it.delta }

    /** Merkt eine Score-Änderung [delta] von [word] zum Zeitpunkt [timeMs]. */
    @Synchronized
    fun record(word: String, delta: Double, timeMs: Long, halfLifeDays: Double) {
        val bucketMs: Long = bucketOf(timeMs)
        val key = Key(word, bucketMs)
        val sum: Double = (map[key] ?: 0.0) + delta / Decay.factor(timeMs - bucketMs, halfLifeDays)
        map[key] = sum
        sink.upsert(JournalEntry(word, bucketMs, sum))
    }

    /** Entnimmt alle Einträge ab dem Fenster, in dem [sinceMs] liegt. */
    @Synchronized
    fun takeFrom(sinceMs: Long): List<JournalEntry> {
        val fromBucket: Long = bucketOf(sinceMs)
        val taken: List<JournalEntry> = map.entries
            .filter { it.key.bucketMs >= fromBucket }
            .map { JournalEntry(it.key.word, it.key.bucketMs, it.value) }
        if (taken.isEmpty()) return taken
        taken.forEach { map.remove(Key(it.word, it.bucketMs)) }
        sink.deleteFrom(fromBucket)
        return taken
    }

    /** Wort wurde von Hand gelöscht oder ist verblasst -> seine Einträge sind gegenstandslos. */
    @Synchronized
    fun forget(word: String) {
        if (map.keys.removeAll { it.word == word }) sink.deleteWord(word)
    }

    @Synchronized
    fun clear() {
        map.clear()
        sink.deleteAll()
    }

    /** Löscht Einträge, die älter als [RETENTION_MS] sind. */
    @Synchronized
    fun prune(nowMs: Long) {
        val firstKept: Long = bucketOf(nowMs - RETENTION_MS)
        if (map.keys.removeAll { it.bucketMs < firstKept }) sink.deleteBefore(firstKept)
    }

    companion object {
        /** Fensterbreite.  WHY 5 Minuten: teilt jede Zeitzonen-Verschiebung (Vielfache von 15 Minuten) -> "heute" beginnt exakt um 0 Uhr. */
        const val BUCKET_MS: Long = 5L * 60_000L

        /** So lange lässt sich Gelerntes zurücknehmen ("heute" braucht höchstens 24 Stunden). */
        const val RETENTION_MS: Long = 2L * 24L * 3_600_000L

        fun bucketOf(timeMs: Long): Long = Math.floorDiv(timeMs, BUCKET_MS) * BUCKET_MS
    }
}
