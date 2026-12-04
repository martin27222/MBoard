// Wahrscheinlichkeitsmodell (Stufe 5, plans/F5_wahrscheinlichkeitsmodell.md): Gewicht = Vertippen × Häufigkeit^λ, Formeln README_MBOARD_MODELL.md.
// WHY eigene Datei neben dem Punkte-Modell (Scoring): beide Modelle bleiben dauerhaft umschaltbar (E8); gemeinsam sind nur Regeln vor der
//     Bewertung, Kandidaten-Suche unter den eigenen Wörtern und Schreibweise.
// Vertippen: ErrorModel (Schritt 2).  Häufigkeit mit Wort davor: FrequencyModel (Schritt 3).
package io.github.martin27222.mboard.core

import kotlin.math.pow

/**
 * Häufigkeit H eines Worts samt Teilen (README_MBOARD_MODELL.md "Häufigkeit", "Mit Wort davor").
 * [own]: eigene Punkte × Profil-Faktor.  [conscious]: bewusste Punkte (nur beim Getippten).
 * [family]: eigene Punkte der Wortfamilie × Profil-Faktor × Familien-Faktor (nur beim Getippten aus dem Wörterbuch), in [value] wie [own].
 * [dictionary]: Wörterbuch-Anteil × Sprach-Faktor, beste Sprache [dictionaryLanguage]; 0 = in keinem Wörterbuch.
 * [dictionaryAfterPrev]: [dictionary] stammt aus den Folgewort-Daten (Paar mit dem Wort davor steht im Wörterbuch).
 * [pair]: eigene Paar-Punkte (Wort davor, Wort); null = ohne nutzbares Wort davor.
 */
data class Frequency(
    val own: Double,
    val family: Double,
    val conscious: Double,
    val dictionary: Double,
    val dictionaryLanguage: String?,
    val dictionaryAfterPrev: Boolean,
    val pair: Double?,
    val value: Double,
)

/**
 * [typo]: Vertippen-Wahrscheinlichkeit ([ErrorModel.weigh]); [correctionPoints]: Punkte des Korrektur-Paars "getippt -> dieses Wort".
 * [frequency]: bei Mehrwort-Vorschlägen das schwächste Wort.
 */
data class ProbabilityCandidate(
    val word: String,
    val source: CandidateSource,
    val rank: Int,
    val typo: TypoWeight,
    val correctionPoints: Double,
    val frequency: Frequency,
    val weight: Double,
)

/**
 * [typed]: Häufigkeit des Getippten (H₀ mindestens U, [FrequencyModel.ofTyped]); [typedWeight] = H^λ.  [ownTotal]: N (Summe eigener Punkte).
 * [prev]: Wort davor, wie es zählt (null = keins); [pairsAfterPrev]: Paare(davor), Summe eigener Paar-Punkte nach [prev].
 * [candidates]: gewogen, schwerster zuerst.  [threshold]: Gewicht, ab dem korrigiert wird (X × [typedWeight]).
 * [certainty]: Anteil "so gemeint" = [typedWeight] ÷ ([typedWeight] + Summe der Kandidaten-Gewichte); Lernen nach Sicherheit (E10).
 */
data class ProbabilityDetails(
    val typed: Frequency,
    val typedWeight: Double,
    val ownTotal: Double,
    val prev: String?,
    val pairsAfterPrev: Double,
    val candidates: List<ProbabilityCandidate>,
    val threshold: Double,
    val certainty: Double,
)

/**
 * Eigene Wörter und Paare einer Entscheidung, einmal erhoben: Wörter mit aktuellem Score, N, Paare nach dem Wort davor und nach jedem
 * möglichen linken Teil der eigenen Wort-Trennung.
 * WHY: vorher lief jeder Tastendruck über alle eigenen Wörter für N, ähnliche Wörter, Wortfamilie und noch einmal je Schnittstelle der
 *     Trennung (bei 13 Buchstaben 10-mal); Gerät 2026-12-04: 12 bis 30 ms je Tastendruck.  Jetzt ein Durchlauf über die Wörter, einer über die Paare.
 * WHY eingefroren: alle Teile der Entscheidung sehen denselben Stand.
 */
class OwnWords private constructor(val scored: List<ScoredWord>, private val followers: Map<String, Map<String, Double>>) {
    /**
     * N: Summe aller eigenen Punkte.
     * WHY je Entscheidung neu statt mitgeführt: jeder Eintrag verblasst ab seinem eigenen Zeitpunkt; eine laufende Summe bräuchte eine zweite Buchführung.
     */
    val total: Double = scored.sumOf { it.score }

    /** Eigene Folgewörter nach [prev] mit Paar-Score; nur für das Wort davor und die linken Trennungs-Teile erhoben. */
    fun followersOf(prev: String): Map<String, Double> = followers[PairStore.normalizedPrev(prev)] ?: emptyMap()

    /** Paare(davor): Summe der eigenen Paar-Punkte nach [prev]. */
    fun pairsAfter(prev: String): Double = followersOf(prev).values.sum()

    companion object {
        fun of(input: DecisionInput, data: ScoringData, config: CoreConfig): OwnWords {
            val scored: List<ScoredWord> = data.words.snapshot().map { ScoredWord(it, Decay.scoreAt(it, input.nowMs, config.halfLifeDays)) }
            val prevs: Set<String> = (listOfNotNull(PairStore.usablePrev(input.prevWord, input.atSentenceStart, config)) +
                ProbabilityModel.splitLefts(input.typed, config)).toSet()
            return OwnWords(scored, data.pairs.followersOf(prevs, input.nowMs, config.halfLifeDays))
        }
    }
}

/** Häufigkeiten für eine Entscheidung.  WHY eine Instanz je Entscheidung: N, Paare(davor) und Anker-f werden einmal erhoben und eingefroren. */
class FrequencyModel(
    private val input: DecisionInput,
    private val data: ScoringData,
    private val config: CoreConfig,
    private val own: OwnWords = OwnWords.of(input, data, config),
) {
    private val p: ProbabilityConfig = config.probability
    val ownTotal: Double = own.total
    val prev: String? = PairStore.usablePrev(input.prevWord, input.atSentenceStart, config)
    val pairsAfterPrev: Double = prev?.let { own.pairsAfter(it) } ?: 0.0
    private val anchorF: MutableMap<String, Int> = HashMap()

    /**
     * WHY auch die klein gespeicherte Form bei groß Getipptem: Kandidaten stehen dann groß da ([Scoring.candidateForm], Original ebenso),
     *     ihre eigenen Punkte liegen aber unter der gelernten kleinen Form; ohne sie zählte ein eigenes Wort mitten im Satz 0 Punkte.
     */
    private val candidateLowerFormCounts: Boolean = input.atSentenceStart || WordForms.startsUppercase(input.typed)

    /** Häufigkeit des Getippten; [consciousPoints]: bewusste Punkte (E2). */
    /**
     * WHY U als Untergrenze von H₀ statt des fertigen Gewichts: nach einem häufigen Wort davor schrumpft jedes dort nie gesehene Wort um
     *     Kp ÷ (Paare + Kp); bliebe U davon ausgenommen, würden seltene Wörter nach "ich" kaum noch korrigiert (gleicher Maßstab für alle).
     */
    fun ofTyped(consciousPoints: Double): Frequency =
        word(input.typed, input.atSentenceStart, consciousPoints, afterPrev = true, floor = p.unknownWeight, withFamily = true)

    /** Häufigkeit eines Kandidaten; Mehrwort-Text: schwächstes Wort, Wort davor nur fürs erste (README_MBOARD_MODELL.md "Mit Wort davor"). */
    fun ofCandidate(text: String): Frequency =
        text.split(' ').filter { it.isNotEmpty() }
            .mapIndexed { index, word -> word(word, candidateLowerFormCounts, consciousPoints = 0.0, afterPrev = index == 0, floor = 0.0, withFamily = false) }
            .minByOrNull { it.value }
            ?: error("empty candidate text")

    /**
     * H₀ = (eigen + α × Wörterbuch) ÷ (N + α); mit Wort davor H = (Paar + Kp × H₀) ÷ (Paare(davor) + Kp); dazu B × bewusst ÷ (N + α).
     * WHY bewusst außerhalb der Paar-Mischung: sonst höbe ein häufiges Paar eines Kandidaten mit dem Wort davor den Schutz (E2) auf,
     *     weil H₀ mit Kp ÷ (Paare + Kp) schrumpft.
     * [lowerFormCounts]: eigene Punkte und Paare auch von der klein beginnenden Form ([Scoring.personal]).
     * [floor]: Untergrenze von H₀ (U beim Getippten, 0 bei Kandidaten).
     * [withFamily]: eigene Punkte der Wortfamilie mitzählen ([familyPoints]); nur beim Getippten, nur wenn es im Wörterbuch steht.
     * WHY nur Getipptes: Kandidaten werden schon über ihre eigenen Punkte gefunden; beim Getippten fehlt sonst jeder Beleg für eine
     *     seltene Beugungsform.  WHY nur mit Wörterbuch: sonst bekäme ein Tippfehler ("vertippn") Punkte seiner Familie.
     */
    private fun word(word: String, lowerFormCounts: Boolean, consciousPoints: Double, afterPrev: Boolean, floor: Double, withFamily: Boolean): Frequency {
        val personal: Personal = Scoring.personal(word, lowerFormCounts, input.nowMs, data.words, config)
        val own: Double = personal.score * data.language.profileFactor(personal.profile, config)
        val usedPrev: String? = if (afterPrev) prev else null
        val dictionary: DictionaryShare? = dictionaryShare(word, usedPrev)
        val shareValue: Double = dictionary?.share ?: 0.0
        val family: Double = if (withFamily && dictionary != null) p.familyFactor * familyPoints(word) else 0.0
        val denominator: Double = ownTotal + p.alpha
        val base: Double = maxOf((own + family + p.alpha * shareValue) / denominator, floor)
        val pair: Double? = usedPrev?.let { pairPoints(it, word, lowerFormCounts) }
        val mixed: Double = if (pair == null) base else (pair + p.pairPrior * base) / (pairsAfterPrev + p.pairPrior)
        val value: Double = mixed + p.consciousFactor * consciousPoints / denominator
        return Frequency(own, family, consciousPoints, shareValue, dictionary?.language, dictionary?.afterPrev == true, pair, value)
    }

    /** Eigene Punkte × Profil-Faktor aller Wörter derselben Familie ([WordForms.sameFamily]).  WHY Profil-Faktor: wie [own]. */
    private fun familyPoints(word: String): Double = own.scored
        .filter { WordForms.sameFamily(word, it.entry.word, p.familyMinStem, p.familyMaxEnding) }
        .sumOf { it.score * data.language.profileFactor(it.entry.profile, config) }

    private fun pairPoints(prev: String, word: String, lowerFormCounts: Boolean): Double {
        val forms: List<String> = if (lowerFormCounts) listOf(word, WordForms.lowerFirst(word)).distinct() else listOf(word)
        return forms.maxOf { data.pairs.scoreAt(prev, it, input.nowMs, config.halfLifeDays) }
    }

    private class DictionaryShare(val language: String, val share: Double, val afterPrev: Boolean)

    /**
     * Wörterbuch-Anteil × Sprach-Faktor, beste Sprache.  Mit [prev]: f nach dem Wort davor, wenn größer als f allein (Paar steht im Wörterbuch).
     * WHY "größer": ohne Paar liefert das Original f allein; mit Paar liegt f zwischen f allein und 255 (`ProbabilityUtils::computeProbabilityForBigram`).
     *     **Annahme**: dieses f steht auf derselben Skala wie f allein, nur bedingt auf das Wort davor.
     */
    private fun dictionaryShare(word: String, prev: String?): DictionaryShare? {
        val plain: Map<String, Int> = data.language.frequencies(word)
        if (plain.isEmpty()) return null
        val afterPrev: Map<String, Int> = prev?.let { data.language.ngramFrequencies(it, word) } ?: emptyMap()
        return plain.map { (language, f) ->
            val ngram: Int? = afterPrev[language]?.takeIf { it > f }
            val share: Double = p.scaleOf(language).share(ngram ?: f, anchorOf(language)) * data.language.factor(setOf(language), config)
            DictionaryShare(language, share, ngram != null)
        }.maxByOrNull { it.share }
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
        val own: OwnWords = OwnWords.of(input, data, config)
        val frequencies = FrequencyModel(input, data, config, own)
        val errors: ErrorModel = errorModel(input, data, config)
        val conscious: Double = Scoring.personal(input.typed, input.atSentenceStart, input.nowMs, data.conscious, config).score +
            if (isIntendedRetype) 1.0 else 0.0
        val typed: Frequency = frequencies.ofTyped(conscious)
        val typedWeight: Double = typed.value.pow(p.frequencyExponent)
        val candidates: List<ProbabilityCandidate> = candidateWords(input, data, own, config)
            .map { weigh(it, input, frequencies, errors, config) }
            // WHY Quelle und Platz als Gleichstand-Regel: dann gilt die Reihenfolge des Originals (E6), eigene Wörter zuletzt
            .sortedWith(compareByDescending<ProbabilityCandidate> { it.weight }.thenByDescending { it.source }.thenBy { it.rank })
        val threshold: Double = p.correctionRatio * typedWeight
        val certainty: Double = typedWeight / (typedWeight + candidates.sumOf { it.weight })
        val details = ModelDetails.Probability(
            ProbabilityDetails(typed, typedWeight, frequencies.ownTotal, frequencies.prev, frequencies.pairsAfterPrev, candidates, threshold, certainty)
        )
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

    /** Glockenkurve nur mit Fingerpunkten und eingeschaltetem Baustein "Tipp-Ort" (wie im Punkte-Modell, [TypoTable.weighEdit]). */
    private fun errorModel(input: DecisionInput, data: ScoringData, config: CoreConfig): ErrorModel {
        val touch: TouchInput? = input.touch
        val spreads: KeySpreads? = if (config.touchEnabled && touch != null) data.fingers.spreads(touch.posture, config.probability.defaultSpread) else null
        return ErrorModel(data.typos, data.meant, data.corrections, spreads, input.nowMs, config)
    }

    /** Kandidat vor dem Wiegen. */
    private class Word(val word: String, val source: CandidateSource, val rank: Int)

    /**
     * Alle Vorschläge des Originals (E6, bis [CoreConfig.originalSuggestionsConsidered]) und ähnliche eigene Wörter, ohne das Getippte.
     * WHY Formsperre ([Scoring.shapeBlock]) für Vorschläge nur, wenn das Original nicht korrigiert: Zahlen, Adressen, Abkürzungen korrigiert
     *     das Original nach seiner Vorprüfung nie; ohne Sperre würde z.B. "x12" auf einen Vorschlag gebogen.  Zu kurze Wörter ("is") bleiben erlaubt.
     * WHY eigene Wörter auch bei gültigem Getippten: die Häufigkeit entscheidet, nicht "steht im Wörterbuch" (README_MBOARD_MODELL.md).
     */
    private fun candidateWords(input: DecisionInput, data: ScoringData, own: OwnWords, config: CoreConfig): List<Word> {
        val shape: OwnCandidateBlock = Scoring.shapeBlock(input.typed, config)
        val originalsAllowed: Boolean = input.originalCorrection != null || shape == OwnCandidateBlock.NONE || shape == OwnCandidateBlock.TOO_SHORT
        val originals: List<Word> = if (!originalsAllowed) emptyList() else
            (listOfNotNull(input.originalCorrection) + input.originalSuggestions)
                .filter { it.isNotBlank() && it != input.typed }
                .distinct()
                .take(config.originalSuggestionsConsidered)
                .mapIndexed { rank, word -> Word(word, CandidateSource.ORIGINAL, rank) }
        val originalWords: Set<String> = originals.map { it.word }.toSet()
        val ownNear: List<Word> = if (shape != OwnCandidateBlock.NONE) emptyList() else
            Scoring.nearAmong(input.typed, own.scored.asSequence(), config, minScore = 0.0)
                .map { Scoring.candidateForm(it.entry.word, input.typed) }
                .filter { it != input.typed && it !in originalWords }
                .distinct()
                .map { Word(it, CandidateSource.OWN, 0) }
        val ownWords: Set<String> = ownNear.map { it.word }.toSet()
        val splits: List<Word> = if (shape != OwnCandidateBlock.NONE) emptyList() else
            splitWords(input, data, own, config)
                .filter { it !in originalWords && it !in ownWords }
                .distinct()
                .map { Word(it, CandidateSource.OWN, 0) }
        return originals + ownNear + splits
    }

    /**
     * Eigene Wort-Trennung ("mussnich" -> "muss nicht"): linker Teil ist ein bekanntes Wort (Wörterbuch oder eigene Punkte), rechter Teil
     * ein eigenes Wort im erlaubten Abstand (auch genau gleich), das schon nach dem linken Teil getippt wurde (eigenes Wortpaar).
     * Gewogen wie Mehrwort-Vorschläge des Originals (Leerzeichen fehlt je Lücke).
     * WHY nur bekanntes Wortpaar: eine Zusammensetzung, die in keinem Wörterbuch steht ("Tastaturlayout", "Wortfamilie"), besteht auch aus
     *     zwei bekannten Wörtern und würde sonst immer getrennt (Getipptes wiegt nur U).  Ihre Teile stehen nie als zwei Wörter hintereinander,
     *     "muss nicht" schon.  Ohne Baustein "Wortpaare": keine eigene Trennung.
     * WHY eigene: das Original bietet eine Trennung mit zusätzlichem Tippfehler im rechten Teil nicht an (2 Fehler), eigene Wörter nie.
     * WHY rechts nur eigene Wörter: genau gleiche Wörterbuch-Teile schlägt das Original schon selbst vor; eigene Wörter sind wenige (Zeitbedarf).
     * WHY Schreibweise des rechten Teils wie gelernt: nach dem Leerzeichen steht ein Nomen groß, alles andere wie gespeichert.
     */
    private fun splitWords(input: DecisionInput, data: ScoringData, own: OwnWords, config: CoreConfig): List<String> =
        splitLefts(input.typed, config).filter { isKnownWord(it, input, data, config) }.flatMap { left ->
            // WHY nur eigene Folgewörter von [left] prüfen: die Bedingung "Wortpaar bekannt" steht fest, bevor der Abstand gerechnet wird
            val followers: Sequence<ScoredWord> = own.followersOf(left).asSequence()
                .filter { (_, pairScore) -> pairScore > 0.0 }
                .mapNotNull { (word, _) -> data.words.get(word)?.let { ScoredWord(it, Decay.scoreAt(it, input.nowMs, config.halfLifeDays)) } }
            Scoring.nearAmong(input.typed.substring(left.length), followers, config, minScore = 0.0).map { "$left ${it.entry.word}" }
        }

    /** Mögliche linke Teile einer eigenen Wort-Trennung: Anfänge mit mindestens [ProbabilityConfig.splitMinPart] Buchstaben je Teil, als Wort davor nutzbar. */
    fun splitLefts(typed: String, config: CoreConfig): List<String> {
        val minPart: Int = config.probability.splitMinPart
        if (typed.length < 2 * minPart) return emptyList()
        return (minPart..typed.length - minPart).map { typed.substring(0, it) }
            .filter { PairStore.usablePrev(it, atSentenceStart = false, config) != null }
    }

    /** Wort steht in einem Wörterbuch oder hat eigene Punkte (am Satzanfang auch klein gelernt, [Scoring.personal]). */
    private fun isKnownWord(word: String, input: DecisionInput, data: ScoringData, config: CoreConfig): Boolean =
        data.language.frequencies(word).isNotEmpty() || Scoring.personal(word, input.atSentenceStart, input.nowMs, data.words, config).score > 0.0

    private fun weigh(word: Word, input: DecisionInput, frequencies: FrequencyModel, errors: ErrorModel, config: CoreConfig): ProbabilityCandidate {
        val typo: ProbabilityTypo = errors.weigh(input.typed, word.word, input.touch, input.atSentenceStart)
        val frequency: Frequency = frequencies.ofCandidate(word.word)
        val weight: Double = typo.weight.factor * frequency.value.pow(config.probability.frequencyExponent)
        return ProbabilityCandidate(word.word, word.source, word.rank, typo.weight, typo.correctionPoints, frequency, weight)
    }
}
