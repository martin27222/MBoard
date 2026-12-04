// Fassade der Bewertungsschicht: hält Zustand (Wörter, Wortpaare, Sprach-Verlauf, Kürzel, App-Ausnahmen, Zähler, Konfiguration)
// und bietet genau die Funktionen, die die Anschlussstellen im Original aufrufen.
// WHY eine Fassade: Anschlussstellen rufen je EINE Funktion; Android-Seite kennt keine Regeln.
package io.github.martin27222.mboard.core

/** Gespeicherter Zustand, einmal beim Start geladen. */
data class PersistedState(
    val words: List<WordEntry>,
    val shortcuts: Map<String, String>,
    val appRules: Map<String, AppMode>,
    val stats: Map<String, Long>,
    val journal: List<JournalEntry>,
    /** Wortpaare, Schlüssel "davor wort" im Feld [WordEntry.word] ([PairStore]). */
    val pairs: List<WordEntry>,
    val pairJournal: List<JournalEntry>,
    /** Fehler-Tabelle, Schlüssel eines Tippfehler-Schritts im Feld [WordEntry.word] ([TypoTable]). */
    val typos: List<WordEntry>,
    val typoJournal: List<JournalEntry>,
    /** Finger-Versatz ([FingerOffsets]). */
    val fingers: List<FingerRow>,
    /** Zähler "bewusst" je Wort ([ScoringData.conscious]). */
    val conscious: List<WordEntry>,
    val consciousJournal: List<JournalEntry>,
    /** Zähler "gemeint" je Buchstabe ([MeantCounts]). */
    val meant: List<WordEntry>,
    val meantJournal: List<JournalEntry>,
    /** Korrektur-Paare "getippt gemeint" ([CorrectionPairs]). */
    val corrections: List<WordEntry>,
    val correctionJournal: List<JournalEntry>,
)

/** Alles, was die Datenbank können muss. */
interface Persistence {
    val words: WordSink
    val shortcuts: ShortcutSink
    val appRules: AppRuleSink
    val stats: StatSink
    val journal: JournalSink
    val pairs: WordSink
    val pairJournal: JournalSink
    val typos: WordSink
    val typoJournal: JournalSink
    val fingers: FingerSink
    val conscious: WordSink
    val consciousJournal: JournalSink
    val meant: WordSink
    val meantJournal: JournalSink
    val corrections: WordSink
    val correctionJournal: JournalSink
}

/**
 * Wörterbücher des Originals: geladene Sprachen und Abfrage des Häufigkeitswerts f (0..255) je Sprache, in deren Hauptwörterbuch ein Wort steht.
 * WHY f statt nur "steht drin": eine Abfrage liefert Sprache (Sprach-Vektor) und Häufigkeit (Wahrscheinlichkeitsmodell).
 * [ngramFrequenciesOf]: (Wort davor, Wort) -> f nach dem Wort davor je Sprache (Folgewort-Daten; ohne Paar im Wörterbuch f allein).
 */
class LanguageSource(
    val available: Set<String>,
    val frequenciesOf: (String) -> Map<String, Int>,
    val ngramFrequenciesOf: (String, String) -> Map<String, Int>,
)

/** Entscheidung "Getipptes bleibt" mit Anteil "so gemeint" (E10), bis das Wort übernommen ist.  [word]: Wort, wie es stehen bleibt. */
private class KeptDecision(val typed: String, val word: String, val certainty: Double)

class MBoardCore(state: PersistedState, persistence: Persistence, initialConfig: CoreConfig) {
    /** Setzen wirkt sofort; Abschalten des Protokolls leert es. */
    @Volatile
    var config: CoreConfig = initialConfig
        set(value) {
            field = value
            decisionLog.onConfigChanged(value)
        }

    private val journal: Journal = Journal(state.journal, persistence.journal)
    val words: WordStore = WordStore(state.words, persistence.words, journal)
    val shortcuts: ShortcutTable = ShortcutTable(state.shortcuts, persistence.shortcuts)
    val appRules: AppRules = AppRules(state.appRules, persistence.appRules)
    val stats: Stats = Stats(state.stats, persistence.stats)
    private val pairJournal: Journal = Journal(state.pairJournal, persistence.pairJournal)
    val pairs: PairStore = PairStore(WordStore(state.pairs, persistence.pairs, pairJournal))
    private val typoJournal: Journal = Journal(state.typoJournal, persistence.typoJournal)
    val typos: TypoTable = TypoTable(WordStore(state.typos, persistence.typos, typoJournal))
    val fingers: FingerOffsets = FingerOffsets(state.fingers, persistence.fingers)
    private val consciousJournal: Journal = Journal(state.consciousJournal, persistence.consciousJournal)
    val conscious: WordStore = WordStore(state.conscious, persistence.conscious, consciousJournal)
    private val meantJournal: Journal = Journal(state.meantJournal, persistence.meantJournal)
    val meant: MeantCounts = MeantCounts(WordStore(state.meant, persistence.meant, meantJournal))
    private val correctionJournal: Journal = Journal(state.correctionJournal, persistence.correctionJournal)
    val corrections: CorrectionPairs = CorrectionPairs(WordStore(state.corrections, persistence.corrections, correctionJournal))
    private val learner: Learner = Learner(words, pairs, typos, conscious, meant, corrections, fingers, shortcuts, stats)

    /**
     * Letzte Entscheidung "Getipptes bleibt" des Wahrscheinlichkeitsmodells, eingefroren für das Lernen nach Sicherheit (E10).
     * WHY nur beim Wahrscheinlichkeitsmodell: das Punkte-Modell bleibt als Vergleich unverändert (E8).
     */
    @Volatile
    private var lastKept: KeptDecision? = null
    val decisionLog: DecisionLog = DecisionLog()

    /**
     * WHY über Feldwechsel hinweg behalten: die Sprache des letzten Texts schätzt die des nächsten besser als "alle gleich";
     * nach wenigen Wörtern hat sie sich angepasst.
     */
    private val languageTracker: LanguageTracker = LanguageTracker()

    /**
     * Schritt 1: Kürzel-Treffer oder null.  [separator]: das Zeichen, das das Wort gerade beendet.
     * Am Satzanfang beginnt der Zieltext groß, wenn "Satzanfang groß" an ist (gleiche Regel wie [Scoring.capitalizedAtSentenceStart]).
     */
    fun expandShortcut(typed: String, atSentenceStart: Boolean, separator: String = ""): ShortcutHit? {
        val current: CoreConfig = config
        if (!current.shortcutsEnabled) return null
        val hit: ShortcutHit = shortcuts.expand(typed, atSentenceStart, separator) ?: return null
        return if (atSentenceStart && current.capitalizeSentenceStart) hit.copy(target = WordForms.sentenceCase(hit.target)) else hit
    }

    /** Schritte 3-5: Entscheidung über die Autokorrektur.  [original]: Werte des Originals fürs Protokoll, nur bei Bedarf erhoben. */
    fun decide(input: DecisionInput, languages: LanguageSource, original: () -> OriginalView): Decision {
        val startNs: Long = System.nanoTime()
        val current: CoreConfig = config
        val language: LanguageContext = languageContext(languages, current)
        val intendedRetype: Boolean = learner.isIntendedRetype(input.typed)
        val report: DecisionReport = Scoring.explain(input, scoringData(language), current, intendedRetype)
        lastKept = keptDecision(input, report)
        // WHY Zeit ohne Protokoll-Erhebung: gemessen wird, was jeder Tastendruck kostet (Fertig-Kriterium "Zeitbedarf je Tastendruck")
        decisionLog.onDecided(input, report, language, intendedRetype, original, current, (System.nanoTime() - startNs) / NANOS_PER_MICRO)
        return report.decision
    }

    private fun scoringData(language: LanguageContext): ScoringData =
        ScoringData(words, pairs, typos, conscious, meant, corrections, fingers, language)

    /** Anteil "so gemeint", wenn das Getippte stehen bleibt (auch nur am Satzanfang großgeschrieben); sonst null. */
    private fun keptDecision(input: DecisionInput, report: DecisionReport): KeptDecision? {
        val details: ProbabilityDetails = (report.details as? ModelDetails.Probability)?.details ?: return null
        val word: String = when (val decision: Decision = report.decision) {
            Decision.KeepTyped -> input.typed
            is Decision.Correct -> if (report.capitalized && report.reason != DecisionReason.PROBABLE_CORRECTION) decision.word else return null
            Decision.UseOriginal -> return null
        }
        return KeptDecision(input.typed, word, details.certainty)
    }

    /**
     * Tastendruck: Versatz, um den der Fingerpunkt auf [key] nach [prev] zurückgeschoben wird; [OffsetEstimate.NONE] bei Baustein aus.
     * [keys]: Tastenmitten in Tasten-Einheiten ([TouchInput.keys]).
     */
    fun fingerOffset(posture: Posture, prev: Char, key: Char, keys: Map<Char, KeyPoint>): OffsetEstimate {
        val current: CoreConfig = config
        return if (current.fingerOffsetEnabled) fingers.estimate(posture, prev, key, keys, current) else OffsetEstimate.NONE
    }

    /**
     * Sprachlage jetzt: Anteile aus den letzten Wörtern eingefroren; ohne Baustein C wirkt Sprache nicht (keine Anteile).
     * WHY Wörterbuch-Abfrage auch ohne Baustein C: das Wahrscheinlichkeitsmodell braucht die Häufigkeit ([LanguageContext.frequencies]).
     */
    private fun languageContext(languages: LanguageSource, config: CoreConfig): LanguageContext {
        val shares: LanguageShares =
            if (config.languageEnabled) LanguageVector.of(languageTracker.snapshot(), languages.available, config) else LanguageShares.NONE
        return LanguageContext(shares, languages.frequenciesOf, languages.ngramFrequenciesOf)
    }

    /** Schritt 6: Wort übernommen. */
    fun onCommitted(
        typed: String,
        committed: String,
        kind: CommitKind,
        atSentenceStart: Boolean,
        prevWord: String?,
        isInDictionary: (String) -> Boolean,
        languages: LanguageSource,
        context: LearnContext,
        touch: TouchInput? = null,
    ) {
        val current: CoreConfig = config
        // Sprachlage aus den Wörtern DAVOR: sie teilt die Punkte dieses Worts auf; erst danach zählt das Wort selbst mit
        val language: LanguageContext = languageContext(languages, current)
        decisionLog.onCommitted(typed, committed, kind, context, ::scoringData, current)
        // WHY nur für genau das stehen gelassene Wort: Erhebung bei der Entscheidung, Nutzung hier (Constitution "Erhebung ≠ Nutzung")
        val certainty: Double? = lastKept?.takeIf { it.typed == typed && it.word == committed && kind != CommitKind.PICKED }?.certainty
        lastKept = null
        learner.onCommitted(
            typed, committed, kind, atSentenceStart, prevWord, language.shares.learnParts(), isInDictionary, context, current, touch, certainty
        )
        // WHY nur lernbare Wörter: Zahlen, Adressen und mehrwortige Kürzel-Ziele haben keine Sprache
        if (WordForms.isLearnable(committed)) languageTracker.push(language.of(committed))
    }

    /** Schritt 6: Autokorrektur zurückgenommen. */
    fun onReverted(typed: String, context: LearnContext) {
        learner.onReverted(typed, context, config)
    }

    /** Schritt 6: [text] (ein Wort oder eine markierte Textstelle) nachträglich gelöscht oder geändert. */
    fun onUnlearned(text: String, nowMs: Long) {
        learner.onUnlearned(text, nowMs, config)
    }

    /** Feldwechsel: offenes Zurücknehmen gilt, Merkliste der Korrekturen verfällt. */
    fun onFieldChanged() {
        learner.onFieldChanged()
        decisionLog.onFieldChanged()
    }

    /** Verblasste Wörter und Paare, überzählige Paare und altes Tagebuch löschen (beim Start).  Liefert die Anzahl gelöschter Wörter. */
    fun prune(nowMs: Long): Int {
        val current: CoreConfig = config
        // WHY beim Start, nur bei leerem Zähler: einmalig nach dem Update auf das Fehler-Modell ([MeantCounts.seed]); danach lernt er mit jedem Wort mit
        if (meant.size == 0 && words.size > 0) meant.seed(words.snapshot(), nowMs, current.halfLifeDays)
        journal.prune(nowMs)
        pairJournal.prune(nowMs)
        typoJournal.prune(nowMs)
        consciousJournal.prune(nowMs)
        meantJournal.prune(nowMs)
        correctionJournal.prune(nowMs)
        conscious.prune(nowMs, current.halfLifeDays, current.deleteThreshold)
        meant.prune(nowMs, current.halfLifeDays, current.deleteThreshold)
        corrections.prune(nowMs, current.halfLifeDays, current.deleteThreshold)
        typos.prune(nowMs, current.halfLifeDays, current.deleteThreshold)
        pairs.prune(nowMs, current.halfLifeDays, current.deleteThreshold, current.maxPairs)
        return words.prune(nowMs, current.halfLifeDays, current.deleteThreshold)
    }

    /** Einstellungen: ein Wort von Hand löschen, samt seiner Paare. */
    fun removeWord(word: String) {
        words.remove(word)
        conscious.remove(word)
        pairs.removeWord(word)
        corrections.removeWord(word)
        learner.forgetRecent()
    }

    /** Einstellungen: alle gelernten Wörter, Paare, Tippfehler, bewussten Punkte, Zähler "gemeint" und Korrektur-Paare löschen. */
    fun clearWords() {
        words.clear()
        pairs.clear()
        typos.clear()
        conscious.clear()
        meant.clear()
        corrections.clear()
        learner.forgetRecent()
    }

    /** Einstellungen: gelernten Finger-Versatz löschen.  WHY eigener Knopf: unabhängig von Wörtern (z.B. neue Hülle, neues Handy). */
    fun clearFingerOffsets() {
        fingers.clear()
        learner.forgetRecent()
    }

    /** Einstellungen: alles seit [sinceMs] Gelernte zurücknehmen.  Liefert die Anzahl geänderter Wörter. */
    fun undoLearningSince(sinceMs: Long, nowMs: Long): Int {
        // WHY forgetRecent: ein späteres Löschen im Textfeld würde sonst Punkte abziehen, die schon zurückgenommen sind
        learner.forgetRecent()
        val current: CoreConfig = config
        pairs.undoSince(sinceMs, nowMs, current.halfLifeDays, current.deleteThreshold)
        typos.undoSince(sinceMs, nowMs, current.halfLifeDays, current.deleteThreshold)
        conscious.undoSince(sinceMs, nowMs, current.halfLifeDays, current.deleteThreshold)
        meant.undoSince(sinceMs, nowMs, current.halfLifeDays, current.deleteThreshold)
        corrections.undoSince(sinceMs, nowMs, current.halfLifeDays, current.deleteThreshold)
        return words.undoSince(sinceMs, nowMs, current.halfLifeDays, current.deleteThreshold)
    }

    private companion object {
        const val NANOS_PER_MICRO: Long = 1_000L
    }
}
