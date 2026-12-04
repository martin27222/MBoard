// Test-Hilfen: Persistenz im Speicher, feste Uhr.
package io.github.martin27222.mboard.core

const val DAY_MS: Long = 86_400_000L

class MemoryWordSink : WordSink {
    val saved: MutableMap<String, WordEntry> = mutableMapOf()
    override fun upsert(entry: WordEntry) { saved[entry.word] = entry }
    override fun delete(word: String) { saved.remove(word) }
    override fun deleteAll() { saved.clear() }
}

class MemoryJournalSink : JournalSink {
    val saved: MutableList<JournalEntry> = mutableListOf()
    override fun upsert(entry: JournalEntry) {
        saved.removeAll { it.word == entry.word && it.bucketMs == entry.bucketMs }
        saved.add(entry)
    }
    override fun deleteWord(word: String) { saved.removeAll { it.word == word } }
    override fun deleteFrom(bucketMs: Long) { saved.removeAll { it.bucketMs >= bucketMs } }
    override fun deleteBefore(bucketMs: Long) { saved.removeAll { it.bucketMs < bucketMs } }
    override fun deleteAll() { saved.clear() }
}

class MemoryPersistence : Persistence {
    override val words: MemoryWordSink = MemoryWordSink()
    override val journal: MemoryJournalSink = MemoryJournalSink()
    override val pairs: MemoryWordSink = MemoryWordSink()
    override val pairJournal: MemoryJournalSink = MemoryJournalSink()
    val savedWords: MutableMap<String, WordEntry> get() = words.saved
    val savedJournal: MutableList<JournalEntry> get() = journal.saved
    val savedPairs: MutableMap<String, WordEntry> get() = pairs.saved
    override val typos: MemoryWordSink = MemoryWordSink()
    override val typoJournal: MemoryJournalSink = MemoryJournalSink()
    override val conscious: MemoryWordSink = MemoryWordSink()
    override val consciousJournal: MemoryJournalSink = MemoryJournalSink()
    override val meant: MemoryWordSink = MemoryWordSink()
    override val meantJournal: MemoryJournalSink = MemoryJournalSink()
    override val corrections: MemoryWordSink = MemoryWordSink()
    override val correctionJournal: MemoryJournalSink = MemoryJournalSink()
    val savedFingers: MutableMap<FingerKey, FingerStats> = mutableMapOf()
    override val fingers: FingerSink = object : FingerSink {
        override fun upsert(row: FingerRow) { savedFingers[row.key] = row.stats }
        override fun delete(key: FingerKey) { savedFingers.remove(key) }
        override fun deleteAll() { savedFingers.clear() }
    }
    val savedShortcuts: MutableMap<String, String> = mutableMapOf()
    val savedRules: MutableMap<String, AppMode> = mutableMapOf()
    val savedStats: MutableMap<String, Long> = mutableMapOf()

    override val shortcuts: ShortcutSink = object : ShortcutSink {
        override fun upsert(key: String, target: String) { savedShortcuts[key] = target }
        override fun delete(key: String) { savedShortcuts.remove(key) }
    }
    override val appRules: AppRuleSink = object : AppRuleSink {
        override fun upsert(packageName: String, mode: AppMode) { savedRules[packageName] = mode }
        override fun delete(packageName: String) { savedRules.remove(packageName) }
    }
    override val stats: StatSink = object : StatSink {
        override fun save(name: String, value: Long) { savedStats[name] = value }
    }

    /** Stand, wie ihn ein Neustart laden würde. */
    fun state(): PersistedState = PersistedState(
        savedWords.values.toList(), savedShortcuts.toMap(), savedRules.toMap(), savedStats.toMap(), savedJournal.toList(),
        savedPairs.values.toList(), pairJournal.saved.toList(), typos.saved.values.toList(), typoJournal.saved.toList(),
        savedFingers.map { FingerRow(it.key, it.value) }, conscious.saved.values.toList(), consciousJournal.saved.toList(),
        meant.saved.values.toList(), meantJournal.saved.toList(), corrections.saved.values.toList(), correctionJournal.saved.toList(),
    )
}

/** Kein Wörterbuch geladen: Sprache wirkt nicht (Tests, die nur Wort-Scores prüfen). */
val NO_LANGUAGES: LanguageSource = LanguageSource(emptySet(), { emptyMap() }, LanguageContext.NO_NGRAMS)

/** Häufigkeitswert für Wörter aus [dictionaries] (Tests, in denen nur "steht im Wörterbuch" zählt). */
const val ANY_F: Int = 150

/** Hauptwörterbücher je Sprache, z.B. `dictionaries("de" to setOf("und"), "en" to setOf("and"))`; jedes Wort mit [ANY_F]. */
fun dictionaries(vararg byLanguage: Pair<String, Set<String>>): LanguageSource =
    frequencies(*byLanguage.map { (language, words) -> language to words.associateWith { ANY_F } }.toTypedArray())

/**
 * Hauptwörterbücher mit Häufigkeitswert f je Wort, z.B. `frequencies("de" to mapOf("der" to 216, "sondern" to 159))`.
 * [ngrams]: f nach dem Wort davor, Schlüssel "davor wort" je Sprache; fehlendes Paar = f allein (wie das Original).
 */
fun frequencies(vararg byLanguage: Pair<String, Map<String, Int>>, ngrams: Map<String, Map<String, Int>> = emptyMap()): LanguageSource {
    val lookup: (String) -> Map<String, Int> = { word -> byLanguage.mapNotNull { (language, words) -> words[word]?.let { language to it } }.toMap() }
    return LanguageSource(byLanguage.map { it.first }.toSet(), lookup) { prev, word ->
        lookup(word).mapValues { (language, f) -> ngrams[language]?.get("$prev $word") ?: f }
    }
}

/** Punkte-Modell (Stufe 1 bis 3).  WHY: die Tests vor Stufe 5 prüfen dessen Regeln; Standard ist jetzt das Wahrscheinlichkeitsmodell. */
// WHY Untergrenze 0,125: die Rechenbeispiele der Tests wurden damit aufgestellt (Start jetzt 0,08)
val POINTS_CONFIG: CoreConfig = CoreConfig(scoringModel = ScoringModel.POINTS, languageFloor = 0.125)

/** Daten der Bewertung wie im Kern ([MBoardCore.decide]), mit eigener Sprachlage. */
fun MBoardCore.scoringData(language: LanguageContext): ScoringData =
    ScoringData(words, pairs, typos, conscious, meant, corrections, fingers, language)

fun newCore(persistence: MemoryPersistence = MemoryPersistence(), config: CoreConfig = POINTS_CONFIG): MBoardCore =
    MBoardCore(MemoryPersistence().state(), persistence, config)

fun context(
    nowMs: Long = 0L,
    appMode: AppMode = AppMode.NORMAL,
    fieldBlocksLearning: Boolean = false,
    privateField: Boolean = false,
): LearnContext = LearnContext(appMode, fieldBlocksLearning, nowMs, privateField)

/** Werte des Originals, wie die Brücke sie fürs Protokoll erhebt. */
fun originalView(vararg suggestions: String, hasCorrection: Boolean = false): OriginalView = OriginalView(
    allowsCorrection = true,
    hasCorrection = hasCorrection,
    threshold = 0.2f,
    scoreLimit = 900_000,
    suggestions = suggestions.map { OriginalSuggestion(it, 1_000_000, 0.1f, "main") },
)

/** Entscheidung ohne Werte des Originals (Tests, die das Protokoll nicht prüfen). */
fun MBoardCore.decide(input: DecisionInput, languages: LanguageSource = NO_LANGUAGES): Decision = decide(input, languages) { originalView() }

/** Entscheidung ohne Wörterbücher (Tests, die das Protokoll, aber nicht die Sprache prüfen). */
fun MBoardCore.decide(input: DecisionInput, original: () -> OriginalView): Decision = decide(input, NO_LANGUAGES, original)

fun input(
    typed: String,
    original: String? = null,
    nowMs: Long = 0L,
    atSentenceStart: Boolean = false,
    typedInDictionary: Boolean = false,
    correctionAllowed: Boolean = true,
    appMode: AppMode = AppMode.NORMAL,
    prev: String? = null,
    suggestions: List<String> = listOfNotNull(original),
    touch: TouchInput? = null,
): DecisionInput = DecisionInput(typed, atSentenceStart, typedInDictionary, original, correctionAllowed, appMode, nowMs, prev, suggestions, touch)

/** Tippt [word] unverändert, wie die Tastatur es meldet. */
fun MBoardCore.type(
    word: String,
    nowMs: Long = 0L,
    atSentenceStart: Boolean = false,
    known: Set<String> = emptySet(),
    prev: String? = null,
    languages: LanguageSource = NO_LANGUAGES,
) {
    onCommitted(word, word, CommitKind.DECIDED, atSentenceStart, prev, { it in known }, languages, context(nowMs))
}

/** Tastatur übernimmt [committed] für das getippte [typed] (Autokorrektur oder angetippter Vorschlag). */
fun MBoardCore.commit(
    typed: String,
    committed: String,
    kind: CommitKind = CommitKind.DECIDED,
    context: LearnContext = context(),
    prev: String? = null,
) {
    onCommitted(typed, committed, kind, false, prev, { false }, NO_LANGUAGES, context)
}

/** Tastatur korrigiert [typed] zu [corrected], Nutzer nimmt es per Löschtaste zurück (Reihenfolge wie im Original). */
fun MBoardCore.autoCorrectAndRevert(typed: String, corrected: String, nowMs: Long = 0L) {
    commit(typed, corrected, context = context(nowMs))
    onReverted(typed, context(nowMs))
    onUnlearned(corrected, nowMs)
}

/** Wie [autoCorrectAndRevert], danach tippt der Nutzer weiter: das zurückgeholte Wort wird (ggf. verändert) erneut übernommen. */
fun MBoardCore.autoCorrectRevertAndContinue(typed: String, corrected: String, finalWord: String, nowMs: Long = 0L) {
    autoCorrectAndRevert(typed, corrected, nowMs)
    type(finalWord, nowMs)
}
