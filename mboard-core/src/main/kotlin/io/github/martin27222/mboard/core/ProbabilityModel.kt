// Wahrscheinlichkeitsmodell (Stufe 5, plans/F5_wahrscheinlichkeitsmodell.md): Gewicht = Vertippen × Häufigkeit^λ, Formeln README_MBOARD_MODELL.md.
// WHY eigene Datei neben dem Punkte-Modell (Scoring): beide Modelle bleiben dauerhaft umschaltbar (E8); gemeinsam sind nur Regeln vor der
//     Bewertung, Kandidaten-Suche unter den eigenen Wörtern und Schreibweise.
// Schritt 1: Vertippen nur mit Startquoten (ohne gelernte Fehler, ohne Glockenkurve), ohne Wortpaare.
package io.github.martin27222.mboard.core

import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow

/**
 * Häufigkeit H eines Worts samt Teilen: H = ([own] + B × [conscious] + α × [dictionary]) ÷ (N + α).
 * [own]: eigene Punkte × Profil-Faktor.  [conscious]: bewusste Punkte (nur beim Getippten).
 * [dictionary]: Wörterbuch-Anteil × Sprach-Faktor, beste Sprache [dictionaryLanguage]; 0 = in keinem Wörterbuch.
 */
data class Frequency(val own: Double, val conscious: Double, val dictionary: Double, val dictionaryLanguage: String?, val value: Double)

/**
 * [typo]: Vertippen-Wahrscheinlichkeit ([TypoWeight.factor]); Schritte mit ihren Startquoten vor dem Folgefehler-Faktor.
 * [frequency]: bei Mehrwort-Vorschlägen das schwächste Wort.
 */
data class ProbabilityCandidate(
    val word: String,
    val source: CandidateSource,
    val rank: Int,
    val typo: TypoWeight,
    val frequency: Frequency,
    val weight: Double,
)

/**
 * [typed]: Häufigkeit des Getippten; [typedWeight] = max(H, U)^λ.  [ownTotal]: N (Summe eigener Punkte).
 * [candidates]: gewogen, schwerster zuerst.  [threshold]: Gewicht, ab dem korrigiert wird (X × [typedWeight]).
 */
data class ProbabilityDetails(
    val typed: Frequency,
    val typedWeight: Double,
    val ownTotal: Double,
    val candidates: List<ProbabilityCandidate>,
    val threshold: Double,
)

/** Häufigkeiten für eine Entscheidung.  WHY eine Instanz je Entscheidung: N und Anker-f werden einmal erhoben und eingefroren. */
class FrequencyModel(private val input: DecisionInput, private val data: ScoringData, private val config: CoreConfig) {
    private val p: ProbabilityConfig = config.probability
    val ownTotal: Double = data.words.totalAt(input.nowMs, config.halfLifeDays)
    private val anchorF: MutableMap<String, Int> = HashMap()

    /**
     * WHY auch die klein gespeicherte Form bei groß Getipptem: Kandidaten stehen dann groß da ([Scoring.candidateForm], Original ebenso),
     *     ihre eigenen Punkte liegen aber unter der gelernten kleinen Form; ohne sie zählte ein eigenes Wort mitten im Satz 0 Punkte.
     */
    private val candidateLowerFormCounts: Boolean = input.atSentenceStart || WordForms.startsUppercase(input.typed)

    /** Häufigkeit des Getippten; [consciousPoints]: bewusste Punkte (E2). */
    fun ofTyped(consciousPoints: Double): Frequency = word(input.typed, input.atSentenceStart, consciousPoints)

    /** Häufigkeit eines Kandidaten; Mehrwort-Text: schwächstes Wort (README_MBOARD_MODELL.md "Mit Wort davor"). */
    fun ofCandidate(text: String): Frequency =
        text.split(' ').filter { it.isNotEmpty() }.map { word(it, candidateLowerFormCounts, consciousPoints = 0.0) }.minByOrNull { it.value }
            ?: error("empty candidate text")

    /** [lowerFormCounts]: eigene Punkte auch von der klein beginnenden Form ([Scoring.personal]). */
    private fun word(word: String, lowerFormCounts: Boolean, consciousPoints: Double): Frequency {
        val personal: Personal = Scoring.personal(word, lowerFormCounts, input.nowMs, data.words, config)
        val own: Double = personal.score * data.language.profileFactor(personal.profile, config)
        val dictionary: Pair<String, Double>? = data.language.frequencies(word)
            .map { (language, f) -> language to p.scaleOf(language).share(f, anchorOf(language)) * data.language.factor(setOf(language), config) }
            .maxByOrNull { it.second }
        val shareValue: Double = dictionary?.second ?: 0.0
        val value: Double = (own + p.consciousFactor * consciousPoints + p.alpha * shareValue) / (ownTotal + p.alpha)
        return Frequency(own, consciousPoints, shareValue, dictionary?.first, value)
    }

    /** f des stärksten Ankerworts im Wörterbuch von [language]; keins gefunden: [DictScale.TOP_F]. */
    private fun anchorOf(language: String): Int = anchorF.getOrPut(language) {
        p.scaleOf(language).anchors.mapNotNull { data.language.frequencies(it)[language] }.maxOrNull() ?: DictScale.TOP_F
    }
}

object ProbabilityModel {
    /**
     * Entscheidung nach dem Wahrscheinlichkeitsmodell (Regeln davor: [Scoring.explain]).
     * [isIntendedRetype]: Korrektur gelöscht und neu getippt; zählt schon jetzt als 1 bewusster Punkt (gelernt wird er erst beim Übernehmen).
     */
    fun explain(input: DecisionInput, data: ScoringData, config: CoreConfig, isIntendedRetype: Boolean): DecisionReport {
        val p: ProbabilityConfig = config.probability
        val frequencies = FrequencyModel(input, data, config)
        val conscious: Double = Scoring.personal(input.typed, input.atSentenceStart, input.nowMs, data.conscious, config).score +
            if (isIntendedRetype) 1.0 else 0.0
        val typed: Frequency = frequencies.ofTyped(conscious)
        val typedWeight: Double = maxOf(typed.value, p.unknownWeight).pow(p.frequencyExponent)
        val candidates: List<ProbabilityCandidate> = candidateWords(input, data, config)
            .map { weigh(it, input, frequencies, config) }
            // WHY Quelle und Platz als Gleichstand-Regel: dann gilt die Reihenfolge des Originals (E6), eigene Wörter zuletzt
            .sortedWith(compareByDescending<ProbabilityCandidate> { it.weight }.thenByDescending { it.source }.thenBy { it.rank })
        val threshold: Double = p.correctionRatio * typedWeight
        val details = ModelDetails.Probability(ProbabilityDetails(typed, typedWeight, frequencies.ownTotal, candidates, threshold))
        val best: ProbabilityCandidate? = candidates.firstOrNull()
        return if (best != null && best.weight >= threshold) {
            DecisionReport(Decision.Correct(best.word), DecisionReason.PROBABLE_CORRECTION, ScoringModel.PROBABILITY, data.language.shares, details)
        } else {
            val reason: DecisionReason = when {
                // WHY eigener Grund: gelöscht und neu getippt = Schreibweise gewollt -> am Satzanfang nicht wieder großschreiben
                //     ([Scoring.capitalizedAtSentenceStart]); die Wortwahl selbst kommt aus dem bewussten Punkt (E2, keine feste Sperre)
                isIntendedRetype -> DecisionReason.INTENDED_RETYPE
                best == null -> DecisionReason.NO_CANDIDATE
                else -> DecisionReason.TYPED_PROBABLE
            }
            DecisionReport(Decision.KeepTyped, reason, ScoringModel.PROBABILITY, data.language.shares, details)
        }
    }

    /** Kandidat vor dem Wiegen. */
    private class Word(val word: String, val source: CandidateSource, val rank: Int)

    /**
     * Alle Vorschläge des Originals (E6, bis [CoreConfig.originalSuggestionsConsidered]) und ähnliche eigene Wörter, ohne das Getippte.
     * WHY Formsperre ([Scoring.shapeBlock]) für Vorschläge nur, wenn das Original nicht korrigiert: Zahlen, Adressen, Abkürzungen korrigiert
     *     das Original nach seiner Vorprüfung nie; ohne Sperre würde z.B. "x12" auf einen Vorschlag gebogen.  Zu kurze Wörter ("is") bleiben erlaubt.
     * WHY eigene Wörter auch bei gültigem Getippten: die Häufigkeit entscheidet, nicht "steht im Wörterbuch" (README_MBOARD_MODELL.md).
     */
    private fun candidateWords(input: DecisionInput, data: ScoringData, config: CoreConfig): List<Word> {
        val shape: OwnCandidateBlock = Scoring.shapeBlock(input.typed, config)
        val originalsAllowed: Boolean = input.originalCorrection != null || shape == OwnCandidateBlock.NONE || shape == OwnCandidateBlock.TOO_SHORT
        val originals: List<Word> = if (!originalsAllowed) emptyList() else
            (listOfNotNull(input.originalCorrection) + input.originalSuggestions)
                .filter { it.isNotBlank() && it != input.typed }
                .distinct()
                .take(config.originalSuggestionsConsidered)
                .mapIndexed { rank, word -> Word(word, CandidateSource.ORIGINAL, rank) }
        val originalWords: Set<String> = originals.map { it.word }.toSet()
        val own: List<Word> = if (shape != OwnCandidateBlock.NONE) emptyList() else
            Scoring.nearOwnWords(input.typed, data.words, input.nowMs, config, minScore = 0.0)
                .map { Scoring.candidateForm(it.entry.word, input.typed) }
                .filter { it != input.typed && it !in originalWords }
                .distinct()
                .map { Word(it, CandidateSource.OWN, 0) }
        return originals + own
    }

    private fun weigh(word: Word, input: DecisionInput, frequencies: FrequencyModel, config: CoreConfig): ProbabilityCandidate {
        val p: ProbabilityConfig = config.probability
        val typo: TypoWeight = typoWeight(input.typed, word.word, input.touch, p)
        val frequency: Frequency = frequencies.ofCandidate(word.word)
        return ProbabilityCandidate(word.word, word.source, word.rank, typo, frequency, typo.factor * frequency.value.pow(p.frequencyExponent))
    }

    /**
     * Wahrscheinlichkeit, [meant] als [typed] zu tippen: Produkt der Quoten der wahrscheinlichsten Zerlegung; ab dem 2. Schritt × F, höchstens 1.
     * WHY F auf alle außer dem wahrscheinlichsten Schritt: unabhängig von der Reihenfolge im Wort (wie im Nachbau).
     */
    fun typoWeight(typed: String, meant: String, touch: TouchInput?, p: ProbabilityConfig): TypoWeight {
        val edits: List<WeighedEdit> = Typos.align(typed, meant) { -ln(rate(it.edit, touch, p)) }
            .edits.map { WeighedEdit(it, rate(it, touch, p), keyDistance = null) }
        val factors: List<Double> = edits.map { it.factor }.sortedDescending()
        val product: Double = factors.drop(1).fold(factors.firstOrNull() ?: 1.0) { acc, f -> acc * minOf(1.0, f * p.followUpFactor) }
        return TypoWeight(product, edits)
    }

    /**
     * Startquote eines Schritts.  Buchstabe statt Buchstabe: Nachbartaste oder ferne Taste nach den Tastenmitten.
     * WHY ohne Tastenlage (Wort wieder aufgenommen) Nachbartaste: die meisten Tauschfehler treffen Nachbarn; ferne Quote würde fast jede Korrektur sperren.  **Annahme**.
     */
    private fun rate(edit: Edit, touch: TouchInput?, p: ProbabilityConfig): Double = when (edit) {
        is Edit.Replaced -> {
            val keys: Map<Char, KeyPoint> = touch?.keys ?: emptyMap()
            val a: KeyPoint? = keys[edit.typed]
            val b: KeyPoint? = keys[edit.meant]
            if (a == null || b == null || hypot(a.x - b.x, a.y - b.y) <= p.neighbourRadius) p.substituteNear else p.substituteFar
        }
        is Edit.Omitted -> if (edit.meant == ' ') p.spaceMissing else p.omitted
        is Edit.Extra -> p.extra
        is Edit.Swapped -> p.swapped
    }
}
