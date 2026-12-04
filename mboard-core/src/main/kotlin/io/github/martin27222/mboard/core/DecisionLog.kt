// Entscheidungs-Protokoll: die letzten übernommenen Wörter mit Entscheidung, Grund, Gewichten und Werten des Originals.
// WHY: Fehlentscheidungen ("peinzipiell" nicht korrigiert) am Gerät nachvollziehen, ohne Debug-Build.
// WHY nur Arbeitsspeicher: enthält Getipptes -> nie auf Platte, weg beim Neustart der Tastatur oder beim Abschalten.
package io.github.martin27222.mboard.core

/** Ein Vorschlag des Originals, wie es ihn für seine Autokorrektur bewertet. */
data class OriginalSuggestion(
    val word: String,
    /** Roh-Score des Wörterbuchs. */
    val score: Int,
    /** Normierter Score (Original vergleicht ihn mit [OriginalView.threshold]). */
    val normalizedScore: Float,
    /** Quelle, z.B. "main", "history", "contacts". */
    val source: String,
)

/** Werte des Originals zum Entscheidungszeitpunkt. */
data class OriginalView(
    /** Original lässt Autokorrektur für das Getippte überhaupt zu (Vorprüfung: Wörterbuch, Score-Grenze, @ und .). */
    val allowsCorrection: Boolean,
    /** Original würde korrigieren (auf den ersten Vorschlag). */
    val hasCorrection: Boolean,
    /** Mindestwert für den normierten Score; null = Autokorrektur in diesem Feld aus. */
    val threshold: Float?,
    /** Roh-Score, ab dem ein Vorschlag als gut gilt. */
    val scoreLimit: Int,
    /** Vorschläge, bester zuerst; so viele, wie mitbewertet werden ([CoreConfig.originalSuggestionsConsidered]). */
    val suggestions: List<OriginalSuggestion>,
)

data class LogEntry(
    val timeMs: Long,
    val committed: String,
    val kind: CommitKind,
    val input: DecisionInput,
    /** Rechnung des eingestellten Modells; danach entschieden. */
    val report: DecisionReport,
    /** Dieselbe Eingabe mit dem anderen Modell gerechnet (nur Vergleich, E8). */
    val comparison: DecisionReport,
    /** Rechenzeit der Entscheidung zum letzten Tastendruck des Worts, in Mikrosekunden (ohne Protokoll). */
    val decideMicros: Long,
    /** Langsamste Entscheidung seit dem vorigen Wort (alle Tastendrücke dieses Worts), in Mikrosekunden. */
    val slowestMicros: Long,
    /** Sprachen, in deren Hauptwörterbuch das Getippte steht; leer = keine oder Baustein Sprache aus. */
    val typedLanguages: Set<String>,
    val ownBlock: OwnCandidateBlock,
    /** Ähnliche eigene Wörter, auch abgelehnte. */
    val similarOwn: List<OwnWord>,
    val original: OriginalView,
    /** Wörterbuch-Sprachen je Vorschlag des Originals, je Wort; leer = keine (Verlauf, Kontakte) oder Baustein Sprache aus. */
    val suggestionLanguages: Map<String, WordLanguages>,
)

class DecisionLog {
    /** Letzte Entscheidung (je Tastendruck neu); wird beim Übernehmen des Worts zum Eintrag. */
    private class Pending(
        val input: DecisionInput,
        val report: DecisionReport,
        val language: LanguageContext,
        val intendedRetype: Boolean,
        val original: OriginalView,
        val micros: Long,
    )

    private var pending: Pending? = null

    /** Langsamste Entscheidung seit dem letzten übernommenen Wort.  WHY: der Zeitbedarf zählt je Tastendruck, nicht nur beim letzten. */
    private var slowestMicros: Long = 0L
    private val entries: ArrayDeque<LogEntry> = ArrayDeque()

    /**
     * Je Tastendruck.  [original] wird nur bei eingeschaltetem Protokoll erhoben (kostet Rechenzeit im Original).
     * [intendedRetype]: wie bei der Entscheidung, für die Vergleichsrechnung.  [micros]: Rechenzeit der Entscheidung.
     */
    @Synchronized
    fun onDecided(
        input: DecisionInput,
        report: DecisionReport,
        language: LanguageContext,
        intendedRetype: Boolean,
        original: () -> OriginalView,
        config: CoreConfig,
        micros: Long,
    ) {
        if (!config.decisionLogEnabled) {
            pending = null
            return
        }
        slowestMicros = maxOf(slowestMicros, micros)
        pending = Pending(input, report, language, intendedRetype, original(), micros)
    }

    /**
     * Wort übernommen: macht aus der letzten Entscheidung für genau dieses Getippte einen Eintrag.
     * WHY vor dem Lernen aufrufen: [Scoring.similarOwnWords] soll den Stand zur Entscheidung zeigen, nicht den danach.
     * WHY ähnliche Wörter und Vergleichsmodell erst hier: rechnen über alle gelernten Wörter -> einmal je Wort statt je Tastendruck.
     * [dataFor]: Gelerntes zur Sprachlage der Entscheidung.
     */
    @Synchronized
    fun onCommitted(
        typed: String,
        committed: String,
        kind: CommitKind,
        context: LearnContext,
        dataFor: (LanguageContext) -> ScoringData,
        config: CoreConfig,
    ) {
        val slowest: Long = slowestMicros
        slowestMicros = 0L
        val decided: Pending = pending?.takeIf { it.input.typed == typed } ?: return
        pending = null
        if (!mayRecord(context, config)) return
        val data: ScoringData = dataFor(decided.language)
        val other: ScoringModel = ScoringModel.entries.first { it != decided.report.model }
        entries.addFirst(LogEntry(
            timeMs = context.nowMs,
            committed = committed,
            kind = kind,
            input = decided.input,
            report = decided.report,
            comparison = Scoring.explain(decided.input, data, config, decided.intendedRetype, other),
            decideMicros = decided.micros,
            slowestMicros = slowest,
            typedLanguages = decided.language.of(typed),
            ownBlock = Scoring.ownCandidateBlock(decided.input, config),
            similarOwn = Scoring.similarOwnWords(decided.input, data, config, SIMILAR_LIMIT),
            original = decided.original,
            suggestionLanguages = decided.original.suggestions.associate { it.word to decided.language.ofText(it.word) },
        ))
        trim(config)
    }

    private fun trim(config: CoreConfig) {
        while (entries.size > config.decisionLogWords) entries.removeLast()
    }

    /** Feldwechsel: die offene Entscheidung gehört zum alten Feld. */
    @Synchronized
    fun onFieldChanged() {
        pending = null
        slowestMicros = 0L
    }

    /** Abschalten leert alles (Datenschutz); eine kleinere Länge kürzt sofort. */
    @Synchronized
    fun onConfigChanged(config: CoreConfig) {
        if (!config.decisionLogEnabled) clear() else trim(config)
    }

    @Synchronized
    fun clear() {
        pending = null
        slowestMicros = 0L
        entries.clear()
    }

    /** Neuester Eintrag zuerst. */
    @Synchronized
    fun snapshot(): List<LogEntry> = entries.toList()

    companion object {
        const val SIMILAR_LIMIT: Int = 5

        /** Nicht in Inkognito-/Passwort-Feldern und nicht in Apps mit Ausnahme "nicht lernen". */
        fun mayRecord(context: LearnContext, config: CoreConfig): Boolean =
            config.decisionLogEnabled && !context.privateField && !context.appMode.blocksLearning
    }
}
