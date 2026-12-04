// Bewertungsschicht: entscheidet je getipptem Wort, ob und wohin korrigiert wird.
// WHY Bericht (explain) statt nur Ergebnis: das Entscheidungs-Protokoll zeigt Grund und Gewichte; decide ist dieselbe Rechnung.
// WHY reine Funktionen: einzige Stelle, die entscheidet; das Original führt nur aus (Constitution "Entscheiden ≠ Ausführen").
// WHY Formel Gewicht = Tippfehler-Faktor × (Sprach-Faktor + Score' × Profil-Faktor + pairBonus × Paar-Score'): gleicher Maßstab
//     für alle Kandidaten.  Der Grundwert 1 zählt nach der Wörterbuch-Sprache des Worts, die gelernten Punkte nach der Sprache der
//     Sätze, in denen sie gelernt wurden (Sprachprofil).  Ohne persönliche Daten gewinnt der Kandidat mit weniger Tippfehlern in der Satzsprache.
//     Tippfehler-Faktor = Produkt je Tippfehler-Schritt; ein nie bestätigter Schritt zählt distanceFactor, bestätigte mehr,
//     Finger nah an der gemeinten Taste mehr, fern weniger ([TypoTable.weighEdit]).
//     ' = gelernte Punkte nach [CoreConfig.scoreScale] (Standard Wurzel).
package io.github.martin27222.mboard.core

sealed interface Decision {
    /** Getipptes bleibt stehen, keine Autokorrektur. */
    data object KeepTyped : Decision

    /** Entscheidung des Originals gilt unverändert. */
    data object UseOriginal : Decision

    /** Autokorrektur auf [word]: eigenes Wort oder ein anderer Vorschlag des Originals als sein erster. */
    data class Correct(val word: String) : Decision
}

/** Alle Werte werden EINMAL zum Entscheidungszeitpunkt erhoben und hier eingefroren. */
data class DecisionInput(
    val typed: String,
    /** Wort steht am Satzanfang (Tastatur-Automatik oder Text davor, [SentenceStart]). */
    val atSentenceStart: Boolean,
    /** Getipptes steht in einem Wörterbuch des Originals. */
    val typedInDictionary: Boolean,
    /** Wort, auf das das Original korrigieren würde; null = keine Autokorrektur. */
    val originalCorrection: String?,
    /** Feld und Zustand erlauben Autokorrektur (Einstellung an, kein Bearbeiten eines alten Worts). */
    val correctionAllowed: Boolean,
    val appMode: AppMode,
    val nowMs: Long,
    /** Wort direkt davor, wie das Original es für seine Vorhersage liest; null ohne Wort davor (Feld-/Satzanfang). */
    val prevWord: String?,
    /** Vorschläge des Originals in seiner Reihenfolge (bester zuerst), ohne das Getippte. */
    val originalSuggestions: List<String>,
    /** Fingerpunkte und Tastenlage; null = nicht verfügbar (z.B. Wort wieder aufgenommen, Cursor mitten im Wort). */
    val touch: TouchInput?,
)

/**
 * Gelerntes und Sprachlage, gegen die eine Eingabe bewertet wird.
 * Nur vom Wahrscheinlichkeitsmodell gelesen: [conscious] (Zähler "bewusst" je Wort, E2), [meant] (Zähler "gemeint", E4),
 * [corrections] (Korrektur-Paare, E11), [fingers] (Streuung der Tipps für die Glockenkurve, E5).
 */
class ScoringData(
    val words: WordStore,
    val pairs: PairStore,
    val typos: TypoTable,
    val conscious: WordStore,
    val meant: MeantCounts,
    val corrections: CorrectionPairs,
    val fingers: FingerOffsets,
    val language: LanguageContext,
)

/** Gelernte Punkte eines Worts samt Sprachprofil ([Scoring.personal]). */
class Personal(val score: Double, val profile: Map<String, Double>)

/** Herkunft eines Kandidaten.  Reihenfolge = Vorrang bei gleichem Gewicht (später gewinnt): im Zweifel ändert sich am wenigsten. */
enum class CandidateSource { OWN, ORIGINAL, TYPED }

/**
 * [pairScore]: Score des Paars (Wort davor, dieses Wort).
 * [languages]: Sprachen je Wort (Hauptwörterbücher); ein Teil bei einem Wort, mehrere bei Mehrwort-Vorschlägen; leere Menge = sprachneutral.
 * [profile]: Sprachprofil der gelernten Punkte ([WordEntry.profile]).
 * [rank]: Platz in der Vorschlagsliste des Originals (0 = erster); nur bei [CandidateSource.ORIGINAL], sonst 0.
 * [typoFactor], [edits]: Tippfehler-Faktor und die Schritte dahinter ([TypoTable.weigh]).
 */
data class Candidate(
    val word: String,
    val distance: Int,
    val typoFactor: Double,
    val edits: List<WeighedEdit>,
    val personalScore: Double,
    val profile: Map<String, Double>,
    val pairScore: Double,
    val languages: WordLanguages,
    val source: CandidateSource,
    val rank: Int,
)

/** Regel, die die Entscheidung bestimmt hat (Reihenfolge = Prüfreihenfolge). */
enum class DecisionReason {
    SCORING_OFF, APP_BLOCKS_CORRECTION, CORRECTION_NOT_ALLOWED, INTENDED_RETYPE, TYPED_PROTECTED, NO_CANDIDATE, TYPED_WINS, ORIGINAL_WINS, ORIGINAL_OTHER_WINS, OWN_WINS,
    ORIGINAL_TOO_WEAK,

    /** Wahrscheinlichkeitsmodell: bester Kandidat wiegt mindestens X-mal so viel wie das Getippte. */
    PROBABLE_CORRECTION,

    /** Wahrscheinlichkeitsmodell: kein Kandidat wiegt X-mal so viel wie das Getippte. */
    TYPED_PROBABLE,
}

/**
 * [languageFactor]: Faktor des Grundwerts (Wörterbuch-Sprache).  [profileFactor]: Faktor der gelernten Punkte (Sprachprofil).
 * [scaledScore], [scaledPair]: Score und Paar-Score, wie sie ins Gewicht gehen ([CoreConfig.scoreScale]).
 */
data class WeightedCandidate(
    val candidate: Candidate,
    val languageFactor: Double,
    val profileFactor: Double,
    val scaledScore: Double,
    val scaledPair: Double,
    val weight: Double,
)

/** Rechnung hinter einer Entscheidung, je Modell; [None], wenn eine Regel vor der Bewertung entschieden hat. */
sealed interface ModelDetails {
    data object None : ModelDetails

    /** Punkte-Modell: alle gewogenen Kandidaten. */
    data class Points(val candidates: List<WeightedCandidate>) : ModelDetails

    /** Wahrscheinlichkeitsmodell ([ProbabilityModel]). */
    data class Probability(val details: ProbabilityDetails) : ModelDetails
}

/**
 * [model]: Modell, das gerechnet hat.  [details]: seine Rechnung.
 * [languages]: Sprach-Anteile zum Entscheidungszeitpunkt (nur fürs Protokoll).
 * [capitalized]: Ergebnis wurde am Satzanfang großgeschrieben ([Scoring.capitalizedAtSentenceStart]).
 */
data class DecisionReport(
    val decision: Decision,
    val reason: DecisionReason,
    val model: ScoringModel,
    val languages: LanguageShares,
    val details: ModelDetails = ModelDetails.None,
    val capitalized: Boolean = false,
) {
    /** Gewogene Kandidaten des Punkte-Modells; leer beim Wahrscheinlichkeitsmodell oder wenn eine frühere Regel entschieden hat. */
    val candidates: List<WeightedCandidate> get() = (details as? ModelDetails.Points)?.candidates ?: emptyList()
}

/** Gelerntes Wort mit aktuellem (verblasstem) Score. */
class ScoredWord(val entry: WordEntry, val score: Double)

/** Gelerntes Wort im erlaubten Abstand zum Getippten ([Scoring.nearOwnWords]). */
class NearWord(val entry: WordEntry, val score: Double, val distance: Int)

/** Warum für das Getippte keine eigenen Wörter als Kandidaten zugelassen sind. */
enum class OwnCandidateBlock { NONE, TYPED_IN_DICTIONARY, TOO_SHORT, NOT_ONLY_LETTERS, SEVERAL_UPPERCASE }

enum class OwnStatus { CANDIDATE, SCORE_TOO_LOW, WEIGHT_TOO_LOW, BLOCKED }

/** Eigenes Wort, das dem Getippten ähnelt, samt Grund, falls es kein Kandidat wurde (nur fürs Protokoll). */
data class OwnWord(
    val word: String,
    val distance: Int,
    val typoFactor: Double,
    val edits: List<WeighedEdit>,
    val personalScore: Double,
    val scaledScore: Double,
    val profile: Map<String, Double>,
    val pairScore: Double,
    val languageFactor: Double,
    val profileFactor: Double,
    val weight: Double,
    val status: OwnStatus,
)

object Scoring {
    /** Wörter mit mehreren Großbuchstaben (Abkürzungen, Absicht) bekommen keine eigenen Kandidaten. */
    private const val MAX_UPPERCASE_FOR_CANDIDATES: Int = 1

    /** Vorschlag des Originals mit Platz in dessen Liste und Wörterbuch-Sprachen. */
    private class Ranked(val word: String, val rank: Int, val languages: WordLanguages)

    /** [isIntendedRetype]: genau dieses Wort wurde eben korrigiert, die Korrektur gelöscht und es wird erneut getippt ([Learner.isIntendedRetype]). */
    fun decide(input: DecisionInput, data: ScoringData, config: CoreConfig, isIntendedRetype: Boolean = false): Decision =
        explain(input, data, config, isIntendedRetype).decision

    /** Regeln, nach denen auch am Satzanfang nichts großgeschrieben wird (Korrektur verboten bzw. ausdrücklich nicht gewollt). */
    private val NO_CAPITALIZATION: Set<DecisionReason> = setOf(
        DecisionReason.APP_BLOCKS_CORRECTION, DecisionReason.CORRECTION_NOT_ALLOWED, DecisionReason.INTENDED_RETYPE
    )

    /** Wie [decide], zusätzlich mit Grund und Gewichten.  [model]: anderes Modell als eingestellt nur fürs Protokoll (Vergleich). */
    fun explain(
        input: DecisionInput,
        data: ScoringData,
        config: CoreConfig,
        isIntendedRetype: Boolean = false,
        model: ScoringModel = config.scoringModel,
    ): DecisionReport = capitalizedAtSentenceStart(explainWord(input, data, config, isIntendedRetype, model), input, config)

    /**
     * Letzter Schritt: am Satzanfang beginnt das Ergebnis groß, egal welche Regel das Wort bestimmt hat.
     * WHY eigener Schritt statt in jeder Regel: Wortwahl und Schreibweise am Satzanfang sind getrennte Fragen.
     * WHY ohne Tastatur-Automatik: die schaltet die Umschalttaste schon vor dem Tippen um (Vorgabe Martin: aus).
     */
    fun capitalizedAtSentenceStart(report: DecisionReport, input: DecisionInput, config: CoreConfig): DecisionReport {
        if (!config.capitalizeSentenceStart || !input.atSentenceStart || report.reason in NO_CAPITALIZATION) return report
        val word: String = when (val decision: Decision = report.decision) {
            Decision.KeepTyped -> input.typed
            Decision.UseOriginal -> input.originalCorrection ?: input.typed
            is Decision.Correct -> decision.word
        }
        val capitalized: String = WordForms.sentenceCase(word)
        return if (capitalized == word) report else report.copy(decision = Decision.Correct(capitalized), capitalized = true)
    }

    /**
     * Regeln vor jeder Bewertung gelten für beide Modelle; danach rechnet [model].
     * WHY Neu-Tippen nur beim Punkte-Modell als feste Regel: das Wahrscheinlichkeitsmodell rechnet es als bewussten Punkt (E2, keine feste Sperre).
     */
    private fun explainWord(input: DecisionInput, data: ScoringData, config: CoreConfig, isIntendedRetype: Boolean, model: ScoringModel): DecisionReport {
        fun report(decision: Decision, reason: DecisionReason): DecisionReport = DecisionReport(decision, reason, model, data.language.shares)
        if (!config.scoringEnabled) return report(Decision.UseOriginal, DecisionReason.SCORING_OFF)
        if (input.appMode.blocksCorrection) return report(Decision.KeepTyped, DecisionReason.APP_BLOCKS_CORRECTION)
        if (!input.correctionAllowed) return report(Decision.UseOriginal, DecisionReason.CORRECTION_NOT_ALLOWED)
        return when (model) {
            ScoringModel.POINTS -> explainPoints(input, data, config, isIntendedRetype)
            ScoringModel.PROBABILITY -> ProbabilityModel.explain(input, data, config, isIntendedRetype)
        }
    }

    private fun explainPoints(input: DecisionInput, data: ScoringData, config: CoreConfig, isIntendedRetype: Boolean): DecisionReport {
        fun report(decision: Decision, reason: DecisionReason, candidates: List<WeightedCandidate> = emptyList()): DecisionReport =
            DecisionReport(decision, reason, ScoringModel.POINTS, data.language.shares,
                if (candidates.isEmpty()) ModelDetails.None else ModelDetails.Points(candidates))
        if (isIntendedRetype) return report(Decision.KeepTyped, DecisionReason.INTENDED_RETYPE)
        if (isProtected(input, data.words, config)) return report(Decision.KeepTyped, DecisionReason.TYPED_PROTECTED)
        val weighted: List<WeightedCandidate> = candidates(input, data, config).map { weigh(it, data.language, config) }
        // WHY Platz als letzter Vergleich: bei gleichem Gewicht gilt die Reihenfolge des Originals (sie enthält die Tasten-Nähe)
        val best: WeightedCandidate = weighted.maxWithOrNull(
            compareBy<WeightedCandidate> { it.weight }.thenBy { it.candidate.source }.thenByDescending { it.candidate.rank }
        ) ?: return report(Decision.UseOriginal, DecisionReason.NO_CANDIDATE)
        // WHY nach der Wahl: ist schon der beste Kandidat zu schwach, sind es alle; Gewichte bleiben fürs Protokoll erhalten
        if (input.originalCorrection != null && best.weight < config.originalCorrectionMinWeight) {
            return report(Decision.KeepTyped, DecisionReason.ORIGINAL_TOO_WEAK, weighted)
        }
        return when (best.candidate.source) {
            CandidateSource.TYPED -> report(Decision.KeepTyped, DecisionReason.TYPED_WINS, weighted)
            CandidateSource.ORIGINAL ->
                if (best.candidate.word == input.originalCorrection) report(Decision.UseOriginal, DecisionReason.ORIGINAL_WINS, weighted)
                else report(Decision.Correct(best.candidate.word), DecisionReason.ORIGINAL_OTHER_WINS, weighted)
            CandidateSource.OWN -> report(Decision.Correct(best.candidate.word), DecisionReason.OWN_WINS, weighted)
        }
    }

    /** Score eines Worts; am Satzanfang zählt auch die klein geschriebene Form. */
    fun personalScore(word: String, atSentenceStart: Boolean, nowMs: Long, words: WordStore, config: CoreConfig): Double =
        personal(word, atSentenceStart, nowMs, words, config).score

    /**
     * Wie [personalScore], mit dem Sprachprofil der Form, die den Score liefert.  [store]: Wörter oder Zähler "bewusst" ([ScoringData.conscious]).
     * WHY Satzanfang auch klein: dort wird ein klein gelerntes Wort automatisch großgeschrieben getippt.
     */
    fun personal(word: String, atSentenceStart: Boolean, nowMs: Long, store: WordStore, config: CoreConfig): Personal {
        val exact = Personal(store.scoreAt(word, nowMs, config.halfLifeDays), store.profileOf(word))
        if (!atSentenceStart) return exact
        val lowerWord: String = WordForms.lowerFirst(word)
        val lower = Personal(store.scoreAt(lowerWord, nowMs, config.halfLifeDays), store.profileOf(lowerWord))
        return if (lower.score > exact.score) lower else exact
    }

    /**
     * WHY Gesamtpunkte ohne Sprachprofil: ein bewusst getipptes Wort soll in keinem Satz wegkorrigiert werden.
     * WHY ohne Paar-Bonus: ein einmal stehen gelassener Tippfehler wäre nach demselben Wort davor sofort geschützt
     * (Wort 1 + Paar 1 liegt über der Schwelle); der Schutz soll mehrere Nutzungen brauchen.
     */
    fun isProtected(input: DecisionInput, words: WordStore, config: CoreConfig): Boolean =
        personalScore(input.typed, input.atSentenceStart, input.nowMs, words, config) >= config.protectThreshold

    /** Score des Paars (Wort davor, [word]); 0 ohne nutzbares Wort davor oder bei abgeschaltetem Baustein. */
    fun pairScore(word: String, input: DecisionInput, pairs: PairStore, config: CoreConfig): Double {
        val prev: String = PairStore.usablePrev(input.prevWord, input.atSentenceStart, config) ?: return 0.0
        return pairs.scoreAt(prev, word, input.nowMs, config.halfLifeDays)
    }

    fun weigh(candidate: Candidate, language: LanguageContext, config: CoreConfig): WeightedCandidate {
        val languageFactor: Double = language.factor(candidate.languages, config)
        val profileFactor: Double = language.profileFactor(candidate.profile, config)
        val scaledScore: Double = config.scoreScale.apply(candidate.personalScore)
        val scaledPair: Double = config.scoreScale.apply(candidate.pairScore)
        val weight: Double = candidate.typoFactor * (languageFactor + scaledScore * profileFactor + config.pairBonus * scaledPair)
        return WeightedCandidate(candidate, languageFactor, profileFactor, scaledScore, scaledPair, weight)
    }

    fun weight(candidate: Candidate, language: LanguageContext, config: CoreConfig): Double = weigh(candidate, language, config).weight

    /** Kandidaten des Originals, ggf. das Getippte selbst, plus ähnliche eigene Wörter. */
    fun candidates(input: DecisionInput, data: ScoringData, config: CoreConfig): List<Candidate> {
        val originals: List<Candidate> = originalCandidates(input, data, config)
        val originalWords: Set<String> = originals.map { it.word }.toSet()
        val own: List<Candidate> = personalCandidates(input, data, config).filter { it.word !in originalWords }
        val correction: Candidate? = originals.firstOrNull { it.word == input.originalCorrection }
        return listOfNotNull(typedCandidate(input, correction, data, config)) + originals + own
    }

    /**
     * Gewogene Vorschläge des Originals ([originalRepresentatives]).  Korrigiert das Original nicht, gilt für sie dieselbe
     * Schwelle wie für eigene Wörter ([CoreConfig.ownCorrectionMinWeight]).
     * WHY Schwelle: ohne Korrektur des Originals fehlt sein Urteil "das ist ein Tippfehler"; erst genug Gewicht
     *     (bestätigte Tippfehler-Schritte, eigene Punkte) rechtfertigt die Korrektur.
     */
    private fun originalCandidates(input: DecisionInput, data: ScoringData, config: CoreConfig): List<Candidate> {
        val candidates: List<Candidate> = originalRepresentatives(input, data.language, config).map { ranked ->
            val personal: Personal = personal(ranked.word, input.atSentenceStart, input.nowMs, data.words, config)
            val distance: Int = Similarity.distance(input.typed, ranked.word, Similarity.MAX_DISTANCE)
            val typo: TypoWeight = data.typos.weigh(input.typed, ranked.word, distance, input.touch, input.nowMs, config)
            Candidate(
                word = ranked.word,
                distance = distance,
                typoFactor = typo.factor,
                edits = typo.edits,
                personalScore = personal.score,
                profile = personal.profile,
                pairScore = pairScore(ranked.word, input, data.pairs, config),
                languages = ranked.languages,
                source = CandidateSource.ORIGINAL,
                rank = ranked.rank,
            )
        }
        return if (input.originalCorrection != null) candidates
            else candidates.filter { weight(it, data.language, config) >= config.ownCorrectionMinWeight }
    }

    /**
     * Vorschläge des Originals, die gewogen werden: sein Korrekturziel (falls es korrigiert) und je Sprache der erste Vorschlag aus deren Hauptwörterbuch.
     * Korrigiert das Original nicht: nur, wenn auch eigene Wörter Kandidaten sein dürfen ([ownCandidateBlock]; ein gültiges Wort wird nie umgebogen).
     * WHY nur der erste je Sprache: innerhalb einer Sprache gilt die Reihenfolge des Originals (sein Score enthält die Tasten-Nähe,
     *     die hier noch fehlt); nur zwischen den Sprachen entscheidet der Sprach-Faktor.  Anlass: "do that" mit Tippfehlern wurde im
     *     deutsch-englischen Satz zum ungarischen "döntést", weil der englische Vorschlag weiter hinten nie gewogen wurde.
     * WHY Vorschläge ohne Wörterbuch-Sprache (Verlauf, Kontakte) nicht: sprachneutral = Faktor 1, sie schlügen in gemischten Sätzen
     *     jedes Wörterbuch-Wort; gelernte Wörter kommen als eigene Kandidaten.
     */
    private fun originalRepresentatives(input: DecisionInput, language: LanguageContext, config: CoreConfig): List<Ranked> {
        val correction: String? = input.originalCorrection
        if (correction == null && ownCandidateBlock(input, config) != OwnCandidateBlock.NONE) return emptyList()
        val ranked: List<Ranked> = (listOfNotNull(correction) + input.originalSuggestions.filter { it != correction && it != input.typed })
            .take(config.originalSuggestionsConsidered)
            .mapIndexed { rank, word -> Ranked(word, rank, language.ofText(word)) }
        // WHY gemeinsame Sprache: ein Mehrwort-Vorschlag vertritt nur eine Sprache, in der alle seine Wörter stehen
        val firstRankOf: Map<String, Int> = ranked
            .flatMap { entry -> entry.languages.common.map { it to entry.rank } }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.min() }
        return ranked.filter { entry -> entry.word == correction || entry.languages.common.any { firstRankOf[it] == entry.rank } }
    }

    /**
     * Das Getippte als Kandidat mit 0 Tippfehlern, nur wenn die Korrektur des Originals die Sprache wechseln würde
     * (Getipptes steht im Hauptwörterbuch einer anderen Sprache als das Korrekturziel).
     * WHY: ein englisches Wort im deutschen Satz ist meist Absicht; der Sprach-Faktor entscheidet, wie viel es gegen die Korrektur wiegt.
     * WHY nicht bei gleicher Sprache: dort bleibt die Abwägung des Originals (häufigeres Wort derselben Sprache) unverändert.
     * WHY keine feste Regel "gültiges Wort bleibt": Tippfehler, die zufällig ein Wort der anderen Sprache ergeben ("sue" statt "sie"), blieben sonst immer stehen.
     */
    private fun typedCandidate(input: DecisionInput, original: Candidate?, data: ScoringData, config: CoreConfig): Candidate? {
        if (original == null || original.languages.common.isEmpty()) return null
        val languages: Set<String> = data.language.of(input.typed)
        if (languages.isEmpty() || languages.any { it in original.languages.common }) return null
        val personal: Personal = personal(input.typed, input.atSentenceStart, input.nowMs, data.words, config)
        return Candidate(
            word = input.typed,
            distance = 0,
            typoFactor = 1.0,
            edits = emptyList(),
            personalScore = personal.score,
            profile = personal.profile,
            pairScore = pairScore(input.typed, input, data.pairs, config),
            languages = WordLanguages.single(languages),
            source = CandidateSource.TYPED,
            rank = 0,
        )
    }

    /**
     * Eigene Wörter, die dem Getippten ähneln, genug Score und genug Gewicht haben.
     * Nur wenn das Getippte in keinem Wörterbuch steht: ein gültiges Wort wird nie auf ein eigenes umgebogen.
     */
    fun personalCandidates(input: DecisionInput, data: ScoringData, config: CoreConfig): List<Candidate> {
        if (ownCandidateBlock(input, config) != OwnCandidateBlock.NONE) return emptyList()
        return nearOwnWords(input.typed, data.words, input.nowMs, config, config.candidateMinScore).asSequence()
            .map { ownCandidate(it, input, data, config) }
            .filter { it.word != input.typed }
            // Schwelle: schwache Treffer (weit weg, selten genutzt, fremde Sprache) korrigieren nicht
            .filter { weight(it, data.language, config) >= config.ownCorrectionMinWeight }
            .toList()
    }

    /** WHY erst nach dem Abstandsfilter: Sprache (Wörterbuch-Abfrage) und Paar nur für die wenigen ähnlichen Wörter. */
    private fun ownCandidate(near: NearWord, input: DecisionInput, data: ScoringData, config: CoreConfig): Candidate {
        val stored: String = near.entry.word
        val typo: TypoWeight = data.typos.weigh(input.typed, stored, near.distance, input.touch, input.nowMs, config)
        return Candidate(
            word = candidateForm(stored, input.typed),
            distance = near.distance,
            typoFactor = typo.factor,
            edits = typo.edits,
            personalScore = near.score,
            profile = near.entry.profile,
            pairScore = pairScore(stored, input, data.pairs, config),
            languages = WordLanguages.single(data.language.of(stored)),
            source = CandidateSource.OWN,
            rank = 0,
        )
    }

    fun ownCandidateBlock(input: DecisionInput, config: CoreConfig): OwnCandidateBlock =
        if (input.typedInDictionary) OwnCandidateBlock.TYPED_IN_DICTIONARY else shapeBlock(input.typed, config)

    /** Sperren nach der Form des Getippten (Länge, Zeichen, Großbuchstaben), ohne Blick ins Wörterbuch. */
    fun shapeBlock(typed: String, config: CoreConfig): OwnCandidateBlock = when {
        Similarity.maxDistanceFor(typed.length, config.lettersPerTypo) < 0 -> OwnCandidateBlock.TOO_SHORT
        !typed.all { it.isLetter() } -> OwnCandidateBlock.NOT_ONLY_LETTERS
        typed.count { it.isUpperCase() } > MAX_UPPERCASE_FOR_CANDIDATES -> OwnCandidateBlock.SEVERAL_UPPERCASE
        else -> OwnCandidateBlock.NONE
    }

    /**
     * Gelernte Wörter im erlaubten Abstand zum Getippten mit aktuellem Score mindestens [minScore].
     * WHY gespeicherter Score als Vorfilter: er ist die Obergrenze des aktuellen -> billig vor der Abstandsrechnung.
     */
    fun nearOwnWords(typed: String, words: WordStore, nowMs: Long, config: CoreConfig, minScore: Double): List<NearWord> =
        nearAmong(typed, words.snapshot().asSequence().filter { it.score >= minScore }.map { ScoredWord(it, Decay.scoreAt(it, nowMs, config.halfLifeDays)) },
            config, minScore)

    /** Wie [nearOwnWords], über schon bewertete Wörter ([OwnWords], ein Durchlauf je Entscheidung). */
    fun nearAmong(typed: String, scored: Sequence<ScoredWord>, config: CoreConfig, minScore: Double): List<NearWord> {
        val maxDistance: Int = Similarity.maxDistanceFor(typed.length, config.lettersPerTypo)
        if (maxDistance < 0) return emptyList()
        return scored
            .filter { it.score >= minScore }
            .map { NearWord(it.entry, it.score, Similarity.distance(typed, it.entry.word, maxDistance)) }
            .filter { it.distance <= maxDistance }
            .toList()
    }

    /** Schreibweise eines eigenen Worts als Kandidat: groß getipptes Wort wird nie klein korrigiert (wie das Original bei seinen Vorschlägen). */
    fun candidateForm(stored: String, typed: String): String =
        if (WordForms.startsUppercase(typed)) WordForms.upperFirst(stored) else stored

    /**
     * Die [limit] gewichtigsten eigenen Wörter im erlaubten Abstand zum Getippten, auch die abgelehnten (nur fürs Protokoll).
     * WHY nicht im Tastendruck-Pfad: rechnet den Abstand zu ALLEN gelernten Wörtern -> nur einmal je übernommenem Wort.
     */
    fun similarOwnWords(input: DecisionInput, data: ScoringData, config: CoreConfig, limit: Int): List<OwnWord> {
        val typed: String = input.typed
        val maxDistance: Int = Similarity.maxDistanceFor(typed.length, config.lettersPerTypo)
        if (maxDistance < 0) return emptyList()
        val blocked: Boolean = ownCandidateBlock(input, config) != OwnCandidateBlock.NONE
        return data.words.snapshot().asSequence()
            .filter { it.word != typed && !(WordForms.startsUppercase(typed) && WordForms.upperFirst(it.word) == typed) }
            .map { NearWord(it, Decay.scoreAt(it, input.nowMs, config.halfLifeDays), Similarity.distance(typed, it.word, maxDistance)) }
            .filter { it.distance <= maxDistance }
            .map { near ->
                val weighted: WeightedCandidate = weigh(ownCandidate(near, input, data, config), data.language, config)
                val status: OwnStatus = when {
                    blocked -> OwnStatus.BLOCKED
                    near.score < config.candidateMinScore -> OwnStatus.SCORE_TOO_LOW
                    weighted.weight < config.ownCorrectionMinWeight -> OwnStatus.WEIGHT_TOO_LOW
                    else -> OwnStatus.CANDIDATE
                }
                OwnWord(
                    near.entry.word, near.distance, weighted.candidate.typoFactor, weighted.candidate.edits, near.score, weighted.scaledScore,
                    near.entry.profile, weighted.candidate.pairScore,
                    weighted.languageFactor, weighted.profileFactor, weighted.weight, status,
                )
            }
            .sortedByDescending { it.weight }
            .take(limit)
            .toList()
    }
}
