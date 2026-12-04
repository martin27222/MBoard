// Lernen: übersetzt Ereignisse der Tastatur in Punkte für die Wort-Datenbank.
// Exports: CommitKind, LearnContext, Learner, StatSink, Stats.  Dependencies: WordStore, PairStore, ShortcutTable, WordForms, CoreConfig, AppMode.
// WHY Wortpaare hier mitgeführt: ein Paar bekommt und verliert seine Punkte immer zusammen mit dem Wort (eine Stelle, gleiche Regeln).
// WHY Tippfehler-Schritte hier mitgeführt: sie gehören zur Korrektur eines Worts und werden mit ihm zurückgenommen.
// WHY Merkliste der letzten Lernschritte: "Wort getippt, danach selbst geändert" zählt 0 -> der Punkt wird zurückgenommen,
//     sobald das Original meldet, dass das Wort gelöscht oder zurückgenommen wurde.
package io.github.martin27222.mboard.core

import java.util.ArrayDeque

enum class CommitKind {
    /** Getipptes unverändert übernommen (ohne Zutun der Tastatur). */
    TYPED,

    /** Vorschlag in der Leiste angetippt. */
    PICKED,

    /** Tastatur hat entschieden: Getipptes oder Autokorrektur. */
    DECIDED,
}

/** Zustand des Felds beim Ereignis, einmal erhoben. */
data class LearnContext(
    val appMode: AppMode,
    /** Feld verbietet Lernen: Inkognito, Passwort, Feld ohne Vorschläge, träge Verbindung zur App. */
    val fieldBlocksLearning: Boolean,
    val nowMs: Long,
    /** Inkognito, Passwort oder App verbietet Lernen: nichts protokollieren ([DecisionLog]). */
    val privateField: Boolean,
)

interface StatSink {
    fun save(name: String, value: Long)
}

/** Zähler für die Messung "Wie oft wird eine Autokorrektur zurückgenommen?" (README_MBOARD_CORE.md "Fahrplan"). */
class Stats(initial: Map<String, Long>, private val sink: StatSink) {
    private val values: MutableMap<String, Long> = initial.toMutableMap()

    @Synchronized
    fun get(name: String): Long = values[name] ?: 0L

    @Synchronized
    fun increment(name: String) {
        val next: Long = (values[name] ?: 0L) + 1L
        values[name] = next
        sink.save(name, next)
    }

    @Synchronized
    fun reset() {
        values.keys.toList().forEach { name ->
            values[name] = 0L
            sink.save(name, 0L)
        }
    }

    companion object {
        const val AUTO_CORRECTED: String = "auto_corrected"
        const val REVERTED: String = "reverted"
    }
}

class Learner(
    private val words: WordStore,
    private val pairs: PairStore,
    private val typos: TypoTable,
    private val conscious: WordStore,
    private val fingers: FingerOffsets,
    private val shortcuts: ShortcutTable,
    private val stats: Stats,
) {
    /**
     * [prev]: Wort davor, mit dem [stored] als Paar gelernt wurde; null = kein Paar ([PairStore.usablePrev]).
     * [edits]: Tippfehler-Schritte, die mit diesem Wort bestätigt wurden ([TypoTable]); bekommen dieselben Punkte.
     * [pendingRevert]: Wort steht nach dem Zurücknehmen wieder zur Bearbeitung im Feld; sein nächstes Übernehmen ist kein neues Tippen.
     */
    private data class Recent(
        val committed: String,
        val stored: String,
        val points: Double,
        val prev: String?,
        /** Aufteilung der Punkte auf Sprachen ([LanguageShares.learnParts]). */
        val parts: Map<String, Double>,
        val edits: List<Edit>,
        val pendingRevert: Boolean = false,
        /** Tipps fürs Finger-Versatz-Lernen ([FingerOffsets]); verschwinden mit dem Wort. */
        val taps: List<TapSample> = emptyList(),
        /** Bewusster Punkt (E2): Zurücknehmen oder Neu-Tippen; 1 je Ereignis, 0 sonst.  Verschwindet mit dem Wort. */
        val conscious: Double = 0.0,
    )

    /** Ergebnis von [settlePendingRevert]. */
    private sealed interface Settled {
        /** Kein offenes Zurücknehmen. */
        data object None : Settled

        /** Das zurückgeholte Wort wurde unverändert übernommen. */
        data object Same : Settled

        /** Statt des zurückgeholten [typed] wurde ein anderes Wort übernommen. */
        data class Replaced(val typed: String) : Settled
    }

    /**
     * Autokorrektur [typed] -> [committed] als [seq]-tes Wort; [deleted], sobald [committed] wieder aus dem Text entfernt wurde.
     * [prev], [parts]: Wort davor fürs Paar und Sprach-Aufteilung, falls [typed] zurückgeholt wird (dann nicht mehr bekannt).
     */
    private data class Correction(
        val typed: String,
        val committed: String,
        val seq: Long,
        val prev: String?,
        val parts: Map<String, Double>,
        val deleted: Boolean = false,
    )

    private val recent: ArrayDeque<Recent> = ArrayDeque()
    private val corrections: MutableList<Correction> = ArrayList()
    private var commitCount: Long = 0L

    /**
     * "Korrektur gelöscht und dasselbe nochmal getippt = Absicht": [typed] wurde vor höchstens [CORRECTION_WINDOW]
     * Wörtern korrigiert, die Korrektur seitdem gelöscht und seither kein anderes Wort übernommen.
     */
    @Synchronized
    fun isIntendedRetype(typed: String): Boolean = corrections.any { it.deleted && it.typed == typed }

    /**
     * Ein Wort wurde ins Textfeld übernommen.  [prevWord]: Wort direkt davor, null ohne ([DecisionInput.prevWord]).
     * [parts]: Aufteilung der Punkte auf Sprachen nach den Wörtern davor, leer = ohne Sprache.
     */
    @Synchronized
    fun onCommitted(
        typed: String,
        committed: String,
        kind: CommitKind,
        atSentenceStart: Boolean,
        prevWord: String?,
        parts: Map<String, Double>,
        isInDictionary: (String) -> Boolean,
        context: LearnContext,
        config: CoreConfig,
        touch: TouchInput? = null,
    ) {
        if (isShortcutKey(typed) || shortcuts.isStemOfSeparatorKey(typed, committed)) return
        val wasCorrected: Boolean = kind == CommitKind.DECIDED && committed != typed
        val intendedRetype: Boolean = committed == typed && isIntendedRetype(typed)
        commitCount++
        // "Drittes Wort": Korrektur gelöscht, jetzt folgt weder das Getippte noch die Korrektur.  WHY vor dem Verfall lesen: gilt nur für dieses Wort
        val replacedCorrection: Correction? = corrections.lastOrNull { it.deleted && it.typed != committed && it.committed != committed }
        // WHY gelöschte Korrekturen verfallen: die Absicht gilt nur für das erste Wort nach dem Löschen
        corrections.removeAll { it.deleted || commitCount - it.seq > CORRECTION_WINDOW }
        val prev: String? = PairStore.usablePrev(prevWord, atSentenceStart, config)
        if (wasCorrected) corrections.add(Correction(typed, committed, commitCount, prev, parts))
        if (!mayLearn(context, config)) return
        val settled: Settled = settlePendingRevert(committed, context, config)
        // Getipptes, das von der Tastatur falsch korrigiert und jetzt von Hand durch [committed] ersetzt wurde ("hoer" -> "hör" -> "hier")
        val replacedTyped: String? = when (settled) {
            Settled.Same -> return
            is Settled.Replaced -> settled.typed
            Settled.None -> replacedCorrection?.typed
        }
        // WHY nur bei ähnlichem Wort: sonst wurde nicht der Tippfehler berichtigt, sondern etwas anderes geschrieben
        val thirdWordEdits: List<Edit> = replacedTyped?.let { Typos.learnable(it, committed, config) }.orEmpty()
        val thirdWord: Boolean = thirdWordEdits.isNotEmpty()
        if (wasCorrected) stats.increment(Stats.AUTO_CORRECTED)
        // WHY nicht bei Settled.Replaced: das Zurücknehmen per Löschtaste wurde schon in onReverted gezählt
        if (intendedRetype || (thirdWord && settled == Settled.None)) stats.increment(Stats.REVERTED)
        if (!WordForms.isLearnable(committed)) return
        if (atSentenceStart && !config.learnSentenceStart) return
        val stored: String = WordForms.storedForm(typed, committed, atSentenceStart) { lower ->
            words.contains(lower) || isInDictionary(lower)
        }
        val points: Double = when {
            intendedRetype || thirdWord -> config.pointsReverted
            kind == CommitKind.PICKED -> config.pointsPicked
            else -> config.pointsTyped
        }
        val ownEdits: List<Edit> = if (wasCorrected) Typos.learnable(typed, committed, config) else emptyList()
        // WHY vor dem Lernen geprüft: ein Wort gilt erst als bestätigt, wenn es schon vorher bekannt war
        val verified: Boolean = kind != CommitKind.PICKED && !intendedRetype && !thirdWord &&
            (wasCorrected || isInDictionary(committed) || isInDictionary(stored) || words.scoreAt(stored, context.nowMs, config.halfLifeDays) >= config.candidateMinScore)
        val taps: List<TapSample> = if (verified && touch != null) FingerOffsets.samples(typed, committed, touch) else emptyList()
        // WHY bewusst nur bei Neu-Tippen und drittem Wort: nur dort hat der Nutzer das Wort ausdrücklich gegen eine Korrektur gesetzt
        val consciousPoint: Double = if (intendedRetype || thirdWord) CONSCIOUS_POINT else 0.0
        learn(Recent(committed, stored, points, prev, parts, ownEdits + thirdWordEdits, taps = taps, conscious = consciousPoint), context, config)
    }

    /** Eine Autokorrektur wurde per Löschtaste zurückgenommen: [typed] steht wieder im Feld. */
    @Synchronized
    fun onReverted(typed: String, context: LearnContext, config: CoreConfig) {
        // WHY: dieses Zurücknehmen zählt hier; das anschließend gemeldete Löschen der Korrektur darf nicht nochmal als Absicht gelten
        val correction: Correction? = corrections.lastOrNull { it.typed == typed }
        corrections.removeAll { it.typed == typed }
        if (!mayLearn(context, config)) return
        // WHY Wortteil ohne Zieltext-Prüfung: beim Zurückholen von "mz." steht nur "mz" wieder im Feld
        if (isShortcutKey(typed) || shortcuts.isStemOfSeparatorKey(typed)) return
        stats.increment(Stats.REVERTED)
        if (!WordForms.isLearnable(typed)) return
        learn(
            Recent(typed, typed, config.pointsReverted, correction?.prev, correction?.parts ?: emptyMap(), edits = emptyList(), pendingRevert = true,
                conscious = CONSCIOUS_POINT),
            context, config,
        )
    }

    /** Punkte für Wort, ggf. Paar und Tippfehler-Schritte vergeben und für ein späteres Zurücknehmen merken. */
    private fun learn(entry: Recent, context: LearnContext, config: CoreConfig) {
        words.add(entry.stored, entry.points, context.nowMs, config.halfLifeDays, entry.parts)
        if (entry.prev != null) pairs.add(entry.prev, entry.stored, entry.points, context.nowMs, config.halfLifeDays)
        typos.add(entry.edits, entry.points, context.nowMs, config.halfLifeDays)
        fingers.add(entry.taps, config)
        if (entry.conscious > 0.0) conscious.add(entry.stored, entry.conscious, context.nowMs, config.halfLifeDays, parts = emptyMap())
        recent.addFirst(entry)
        while (recent.size > config.unlearnReachWords) recent.removeLast()
    }

    /** Umkehrung von [learn]: Punkte von Wort, ggf. Paar und Tippfehler-Schritten zurücknehmen. */
    private fun unlearn(entry: Recent, nowMs: Long, config: CoreConfig) {
        words.subtract(entry.stored, entry.points, nowMs, config.halfLifeDays, config.deleteThreshold)
        if (entry.prev != null) pairs.subtract(entry.prev, entry.stored, entry.points, nowMs, config.halfLifeDays, config.deleteThreshold)
        typos.subtract(entry.edits, entry.points, nowMs, config.halfLifeDays, config.deleteThreshold)
        fingers.subtract(entry.taps)
        if (entry.conscious > 0.0) conscious.subtract(entry.stored, entry.conscious, nowMs, config.halfLifeDays, config.deleteThreshold)
    }

    /**
     * Schließt ein offenes Zurücknehmen ab.  [Settled.Same], wenn [committed] genau das zurückgenommene Wort ist
     * (schon mit pointsReverted gezählt -> kein zweiter Punkt).  Folgt stattdessen ein anderes Wort, wurde das
     * zurückgeholte weiterbearbeitet ("Mei" -> "Meier") oder ganz gelöscht und ersetzt ("hoer" -> "hier"):
     * "getippt, danach selbst geändert" -> Punkte des Zurücknehmens zurück.
     * WHY ohne Blick auf isResumed: wird das zurückgeholte Wort Buchstabe für Buchstabe gelöscht, meldet das Original
     *     kein Löschen; das nächste Wort ist dann ein frisches.  Sonst bliebe ein Tippfehler mit 2,0 geschützt.
     */
    private fun settlePendingRevert(committed: String, context: LearnContext, config: CoreConfig): Settled {
        val pending: Recent = recent.firstOrNull()?.takeIf { it.pendingRevert } ?: return Settled.None
        recent.removeFirst()
        if (committed == pending.committed) {
            recent.addFirst(pending.copy(pendingRevert = false))
            return Settled.Same
        }
        unlearn(pending, context.nowMs, config)
        return Settled.Replaced(pending.committed)
    }

    /**
     * Feldwechsel: das zurückgeholte Wort blieb stehen (z.B. direkt gesendet) -> Punkte gelten.
     * Merkliste der Korrekturen verfällt: sie gehört zum Text des alten Felds.
     */
    @Synchronized
    fun onFieldChanged() {
        val pending: Recent? = recent.firstOrNull()?.takeIf { it.pendingRevert }
        if (pending != null) {
            recent.removeFirst()
            recent.addFirst(pending.copy(pendingRevert = false))
        }
        corrections.clear()
    }

    /**
     * Das Original meldet: [text] wurde gelöscht, bearbeitet oder zurückgenommen -> letzten Lernschritt je Wort zurücknehmen.
     * [text] ist ein einzelnes Wort (Löschtaste) oder eine markierte Textstelle mit mehreren Wörtern (Wisch-Löschen, Auswahl).
     */
    @Synchronized
    fun onUnlearned(text: String, nowMs: Long, config: CoreConfig) {
        if (unlearnWord(text, nowMs, config)) return
        text.takeLast(MAX_UNLEARN_CHARS).split(WORD_SEPARATORS).forEach { word ->
            if (word.isNotEmpty() && word != text) unlearnWord(word, nowMs, config)
        }
    }

    /** Liefert true, wenn [word] ein kürzlich übernommenes Wort oder eine kürzliche Korrektur war. */
    private fun unlearnWord(word: String, nowMs: Long, config: CoreConfig): Boolean {
        val index: Int = corrections.indexOfLast { !it.deleted && it.committed == word }
        if (index >= 0) corrections[index] = corrections[index].copy(deleted = true)
        val entry: Recent = recent.firstOrNull { it.committed == word } ?: return index >= 0
        recent.remove(entry)
        unlearn(entry, nowMs, config)
        return true
    }

    /** Gelerntes wurde in den Einstellungen gelöscht oder zurückgenommen -> Merklisten passen nicht mehr zum Stand. */
    @Synchronized
    fun forgetRecent() {
        recent.clear()
        corrections.clear()
    }

    /**
     * Getipptes ist ein Kürzel -> weder Kürzel noch Zieltext bekommen Punkte (auch nicht das zurückgeholte Kürzel).
     * WHY beide Formen: beim Zurücknehmen/Wiederaufnehmen ist nicht mehr bekannt, ob automatisch großgeschrieben wurde.
     */
    private fun isShortcutKey(typed: String): Boolean =
        shortcuts.isShortcut(typed, atSentenceStart = false) || shortcuts.isShortcut(typed, atSentenceStart = true)

    private fun mayLearn(context: LearnContext, config: CoreConfig): Boolean =
        config.learningEnabled && !context.fieldBlocksLearning && !context.appMode.blocksLearning

    private companion object {
        /** Wert eines bewussten Ereignisses im Zähler "bewusst"; das Gewicht setzt B ([ProbabilityConfig.consciousFactor]). */
        const val CONSCIOUS_POINT: Double = 1.0

        /** So viele Wörter nach einer Autokorrektur gilt "gelöscht und erneut getippt" noch als Absicht. */
        const val CORRECTION_WINDOW: Long = 8L

        /** Von einer gelöschten Textstelle zählt nur das Ende: mehr als [CoreConfig.MAX_UNLEARN_REACH_WORDS] Wörter sind ohnehin nicht gemerkt. */
        const val MAX_UNLEARN_CHARS: Int = 2000

        /** Trennt eine Textstelle in Wörter; Apostroph und Bindestrich gehören zum Wort ([WordForms.isLearnable]). */
        val WORD_SEPARATORS: Regex = Regex("[^\\p{L}\\p{N}'’-]+")
    }
}
