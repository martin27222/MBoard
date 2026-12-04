// Wahrscheinlichkeitsmodell (Stufe 5, Schritte 1 bis 4): Fertig-Fälle aus plans/F5_wahrscheinlichkeitsmodell.md mit Startwerten.
// Häufigkeitswerte f = echte Werte der eingebauten Wörterbücher main_de, main_en-US, main_hu (ausgelesen 2026-12-04).
// Eigene Punkte: N = 20.000 wie im Nachbau (README_MBOARD_MODELL.md), ohne Sprachprofil.
package io.github.martin27222.mboard.core

import kotlin.math.exp
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

class ProbabilityTest {
    private val config: CoreConfig = CoreConfig()

    private val dicts: LanguageSource = frequencies(
        "de" to mapOf(
            "der" to 216, "die" to 211, "und" to 213, "das" to 195, "sondern" to 159, "oder" to 182, "sonder" to 72, "hier" to 160, "her" to 138,
            "hör" to 63, "sie" to 184, "sue" to 47, "ist" to 197, "is" to 120, "Haus" to 137, "Hans" to 134, "Bach" to 119, "korrekt" to 114,
            "do" to 123, "dort" to 163, "Kinder" to 139,
            // WHY Werte des eigenen DE-Wörterbuchs (README_MBOARD_MODELL.md "Offen"): dort ist die Groß-Variante häufiger
            "leben" to 186, "Leben" to 202,
        ),
        "en" to mapOf(
            "the" to 222, "it" to 184, "sue" to 100, "is" to 200, "do" to 155, "that" to 192, "this" to 200, "doth" to 73, "die" to 129,
            "dei" to 99, "Hans" to 107, "Bach" to 96, "inner" to 128,
        ),
        "hu" to mapOf("a" to 254, "az" to 254, "és" to 254, "döntést" to 246, "úr" to 253, "is" to 254, "die" to 85, "Bach" to 184),
    )

    /** Kern mit N ≈ 20.000 eigenen Punkten; [sentence] wird vorher getippt (setzt die Satzsprache). */
    private fun core(vararg sentence: String, own: Map<String, Double> = emptyMap()): MBoardCore {
        val core: MBoardCore = newCore(config = config)
        // WHY Füllwort ohne ähnliche Wörter: macht N realistisch, ohne Kandidat zu sein
        core.words.add("qqqqqqqq", 20_000.0, 0L, config.halfLifeDays, emptyMap())
        own.forEach { (word, points) -> core.words.add(word, points, 0L, config.halfLifeDays, emptyMap()) }
        sentence.forEach { core.type(it, languages = dicts) }
        return core
    }

    private val german: Array<String> = arrayOf("der", "die", "und", "das", "der")

    /** QWERTZ-Tastenmitten (Tasten-Einheiten, Reihen um 0,25 / 0,75 versetzt) ohne Fingerpunkte: nur Nachbarschaft zählt. */
    private val qwertz: Map<Char, KeyPoint> = listOf("qwertzuiopü" to 0.5, "asdfghjklöä" to 0.75, "yxcvbnm" to 1.25)
        .flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, c -> c to KeyPoint(start + i, row + 0.5) } }
        .toMap()

    private fun touch(typed: String): TouchInput = TouchInput(typed.map { null }, qwertz)

    private fun MBoardCore.decide(typed: String, vararg suggestions: String): Decision =
        decide(input(typed, suggestions = suggestions.toList(), touch = touch(typed)), dicts)

    /** Rechnung im festen deutschen Satz (de 92 %, en 8 %). */
    private fun MBoardCore.explainGerman(
        typed: String,
        vararg suggestions: String,
        atSentenceStart: Boolean = false,
        intendedRetype: Boolean = false,
        prev: String? = null,
    ): DecisionReport {
        val language = LanguageContext(LanguageShares(mapOf("de" to 0.92, "en" to 0.08, "hu" to 0.0)), dicts.frequenciesOf, dicts.ngramFrequenciesOf)
        val input: DecisionInput = input(typed, atSentenceStart = atSentenceStart, suggestions = suggestions.toList(), prev = prev)
        return Scoring.explain(input, scoringData(language), config, intendedRetype)
    }

    private fun MBoardCore.details(typed: String, vararg suggestions: String): ProbabilityDetails =
        (explainGerman(typed, *suggestions).details as ModelDetails.Probability).details

    @Test fun aondernBecomesSondernDespiteFrequentOwnOder() {
        val core: MBoardCore = core(*german, own = mapOf("oder" to 79.0))
        assertEquals(Decision.Correct("sondern"), core.decide("aondern", "sondern", "oder", "sonder"))
    }

    @Test fun nachkorrekturStaysInsteadOfMultiWordWithForeignWord() {
        assertEquals(Decision.KeepTyped, core(*german).decide("Nachkorrektur", "Bach korrekt úr"))
    }

    @Test fun mixedSentenceTakesEnglishMultiWordNotHungarian() {
        val core: MBoardCore = core("der", "the", "die", "it", "das")
        assertEquals(Decision.Correct("do that"), core.decide("dothst", "döntést", "do that", "doth"))
    }

    @Test fun hoerBecomesHier() {
        assertEquals(Decision.Correct("hier"), core(*german).decide("hoer", "hör", "hier", "her"))
    }

    @Test fun validButUnlikelyWordIsCorrected() {
        // "sue" steht im deutschen und englischen Wörterbuch, ist im deutschen Satz aber viel seltener als ein Tippfehler von "sie"
        assertEquals(Decision.Correct("sie"), core(*german).decide("sue", "sie"))
    }

    @Test fun isStaysInEnglishAndGermanSentence() {
        assertEquals(Decision.KeepTyped, core("the", "it", "this", "the").decide("is", "ist"))
        // WHY auch im deutschen Satz (Vorgabe Martin, README_MBOARD_MODELL.md "Ergebnis"): englisches "is" wiegt mehr als "ist" mit fehlendem "t"
        assertEquals(Decision.KeepTyped, core(*german, own = mapOf("ist" to 200.0)).decide("is", "ist"))
    }

    @Test fun deiBecomesDieUntilReverted() {
        val core: MBoardCore = core(*german)
        // WHY Tastenlage nötig: ohne sie gälte "i statt r" als Nachbartaste und "der" gewönne
        assertEquals(Decision.Correct("die"), core.decide("dei", "die", "der"))
        core.autoCorrectAndRevert("dei", "die")
        core.type("dei")
        assertTrue(core.conscious.scoreAt("dei", 0L, config.halfLifeDays) > 0.0)
        assertEquals(Decision.KeepTyped, core.decide("dei", "die", "der"))
    }

    @Test fun deletedCorrectionRetypedCountsAsConsciousAtOnce() {
        val core: MBoardCore = core(*german)
        core.commit("dei", "die")
        core.onUnlearned("die", 0L)
        // noch nicht übernommen, bewusster Punkt wirkt schon bei der Entscheidung
        assertEquals(Decision.KeepTyped, core.decide("dei", "die"))
    }

    @Test fun ownWordKeepsItsPointsWhenTypedCapitalizedMidSentence() {
        // gelernt klein ("hans"), groß getippt mitten im Satz: der Kandidat steht groß da, seine Punkte liegen unter der kleinen Form
        val core: MBoardCore = core(*german, own = mapOf("hans" to 300.0))
        assertEquals(Decision.Correct("Hans"), core.decide("Hsns"))
        assertEquals(Decision.Correct("hans"), core.decide("hsns"))
    }

    @Test fun deletedCorrectionRetypedIsNotCapitalizedAgainAtSentenceStart() {
        val core: MBoardCore = core(*german)
        core.commit("ebay", "Ebay")
        core.onUnlearned("Ebay", 0L)
        val report: DecisionReport = core.explainGerman("ebay", atSentenceStart = true, intendedRetype = true)
        assertEquals(Decision.KeepTyped, core.decide(input("ebay", atSentenceStart = true), dicts))
        assertEquals(DecisionReason.INTENDED_RETYPE, report.reason)
        // ohne Neu-Tippen gilt "Satzanfang groß" weiter
        assertEquals(Decision.Correct("Ebay"), core(*german).decide(input("ebay", atSentenceStart = true), dicts))
    }

    @Test fun unknownWordIsCorrectedAlikeAfterFrequentPreviousWord() {
        // "sonder" (selten) nie nach "die" gesehen: es schrumpft nach dem häufigen Wort davor genauso wie das unbekannte Getippte
        val core: MBoardCore = core(*german)
        assertEquals(Decision.Correct("sonder"), core.explainGerman("sonser", "sonder").decision)
        core.pairs.add("die", "qqqqqqqq", 2_000.0, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("sonder"), core.explainGerman("sonser", "sonder", prev = "die").decision)
    }

    @Test fun meantCountsAreSeededFromLearnedWordsOnce() {
        val persistence = MemoryPersistence()
        val core: MBoardCore = newCore(persistence, config)
        core.words.add("kann", 10.0, 0L, config.halfLifeDays, emptyMap())
        core.words.add("an", 5.0, 0L, config.halfLifeDays, emptyMap())
        assertEquals(0, core.meant.size)
        core.prune(0L)
        // n: 2 × 10 + 1 × 5; "n nach a": 10 + 5; alle Buchstaben: 4 × 10 + 2 × 5; Wörter: 10 + 5
        assertEquals(25.0, core.meant.pointsOf(MeantCounts.letterKey('n'), 0L, config.halfLifeDays), 1e-9)
        assertEquals(15.0, core.meant.pointsOf(MeantCounts.contextKey('n', 'a'), 0L, config.halfLifeDays), 1e-9)
        assertEquals(50.0, core.meant.pointsOf(MeantCounts.ALL_LETTERS, 0L, config.halfLifeDays), 1e-9)
        assertEquals(15.0, core.meant.pointsOf(MeantCounts.letterKey(Typos.START), 0L, config.halfLifeDays), 1e-9)
        core.prune(0L)
        assertEquals(25.0, core.meant.pointsOf(MeantCounts.letterKey('n'), 0L, config.halfLifeDays), 1e-9)
    }

    @Test fun newWordTypedTwiceStays() {
        val core: MBoardCore = core(*german)
        core.type("Xinner")
        core.type("Xinner")
        assertEquals(Decision.KeepTyped, core.decide("Xinner", "Inner", "Kinder", "inner"))
    }

    @Test fun validWordIsNotBentToRareOwnWord() {
        assertEquals(Decision.KeepTyped, core(*german, own = mapOf("Hans" to 3.0)).decide("Haus", "Hans"))
    }

    @Test fun unknownWordWithoutCandidateStays() {
        val report: DecisionReport = core(*german).explainGerman("xyzzy")
        assertEquals(Decision.KeepTyped, report.decision)
        assertEquals(DecisionReason.NO_CANDIDATE, report.reason)
    }

    @Test fun digitsAreNotBentWhenOriginalDoesNotCorrect() {
        assertEquals(Decision.KeepTyped, core(*german).decide("x12", "die"))
    }

    @Test fun switchingModelWorksWithoutRestart() {
        val core: MBoardCore = core(*german)
        assertEquals(Decision.Correct("sie"), core.decide("sue", "sie"))
        core.config = config.copy(scoringModel = ScoringModel.POINTS)
        // Punkte-Modell: Original korrigiert nicht, "sue" steht im Wörterbuch -> nichts zu tun
        assertEquals(Decision.UseOriginal, core.decide(input("sue", typedInDictionary = true, suggestions = listOf("sie")), dicts))
    }

    @Test fun typedWeightIsAtLeastUnknownWeight() {
        val details: ProbabilityDetails = core(*german).details("xyzzy")
        assertEquals(config.probability.unknownWeight, details.typedWeight, 0.0)
        assertEquals(config.probability.correctionRatio * config.probability.unknownWeight, details.threshold, 0.0)
    }

    @Test fun ownTotalIsSumOfOwnPoints() {
        val core: MBoardCore = core(own = mapOf("oder" to 79.0))
        assertEquals(20_079.0, core.details("aondern").ownTotal, 1e-6)
    }

    /** Vertippen ohne gelernte Zähler und ohne Glockenkurve (nur Startquoten). */
    private fun typo(
        typed: String,
        meant: String,
        touch: TouchInput? = null,
        atSentenceStart: Boolean = false,
        core: MBoardCore = newCore(config = config),
    ): Double {
        return ErrorModel(core.typos, core.meant, core.corrections, spreads = null, nowMs = 0L, config).weigh(typed, meant, touch, atSentenceStart).weight.factor
    }

    @Test fun followUpFactorMakesSecondTypoCheaper() {
        val p = ProbabilityConfig()
        // "hoer" -> "hier": 1 Schritt (o statt i), "hoer" -> "her": o zu viel
        assertEquals(p.substituteNear, typo("hoer", "hier"), 1e-12)
        // 2 Schritte: zweiter × F
        assertEquals(p.swapped * p.substituteNear * p.followUpFactor, typo("deix", "dies"), 1e-12)
    }

    @Test fun farKeyCostsFarRateWhenLayoutIsKnown() {
        val p = ProbabilityConfig()
        val keys: Map<Char, KeyPoint> = mapOf('q' to KeyPoint(0.5, 0.5), 'w' to KeyPoint(1.5, 0.5), 'p' to KeyPoint(9.5, 0.5))
        val touch = TouchInput(listOf(null, null), keys)
        assertEquals(p.substituteNear, typo("qa", "wa", touch), 1e-12)
        assertEquals(p.substituteFar, typo("qa", "pa", touch), 1e-12)
    }

    @Test fun missingSpaceUsesSpaceRate() {
        val p = ProbabilityConfig()
        assertEquals(p.spaceMissing, typo("dothat", "do that"), 1e-12)
    }

    @Test fun logScaleIsAnchoredPerDictionary() {
        val scale = DictScale.Log(listOf("der"), anchorShare = 0.03, step = 1.07)
        // gleicher Abstand zum Anker = gleicher Anteil, egal wo die Spitze des Wörterbuchs liegt (eingebaut 216, eigenes 254)
        assertEquals(scale.share(159, 216), scale.share(197, 254), 1e-15)
        assertEquals(0.03, scale.share(216, 216), 1e-15)
        assertEquals(1.0, scale.share(300, 216), 0.0)
    }

    @Test fun rankScaleFollowsZipf() {
        val hu = DictScale.DEFAULTS.getValue("hu")
        // "döntést" f 246: Rang 80 + 256 × 8 = 2.128 -> 1 ÷ (12 × 2.128)
        assertEquals(1.0 / (12.0 * 2128.0), hu.share(246, 254), 1e-12)
    }

    @Test fun anchorFallsBackToTopOfScale() {
        val core: MBoardCore = newCore(config = config)
        val source = frequencies("xx" to mapOf("wort" to 254))
        val context = LanguageContext(LanguageShares.NONE, source.frequenciesOf, source.ngramFrequenciesOf)
        val frequency: Frequency = FrequencyModel(input("wort"), core.scoringData(context), config).ofCandidate("wort")
        assertEquals(0.03, frequency.dictionary, 1e-12)
        assertEquals("xx", frequency.dictionaryLanguage)
    }

    @Test fun logShowsBothModelsAndTime() {
        val core: MBoardCore = core(*german)
        core.config = config.copy(decisionLogEnabled = true)
        core.decide(input("aondern", suggestions = listOf("sondern")), dicts) { originalView("sondern") }
        core.commit("aondern", "sondern")
        val entry: LogEntry = core.decisionLog.snapshot().first()
        assertEquals(ScoringModel.PROBABILITY, entry.report.model)
        assertEquals(ScoringModel.POINTS, entry.comparison.model)
        val text: String = DecisionLogText.details(entry).joinToString("\n")
        assertTrue(text.contains("Entscheidung (Wahrscheinlichkeit): korrigieren auf „sondern“"), text)
        assertTrue(text.contains("Vergleich (Punkte):"), text)
        assertTrue(text.contains("µs letzter Tastendruck"), text)
        assertTrue(text.contains("sondern [Original Platz 1]  Vertippen 1,70e-03 (a statt s 0,170 %)"), text)
    }

    private val halfLife: Double get() = config.halfLifeDays

    // --- Groß-/Kleinschreibung ---

    @Test fun caseVariantCostsCaseRateExceptAtSentenceStart() {
        assertEquals(config.probability.caseChanged, typo("leben", "Leben"), 1e-12)
        assertEquals(1.0, typo("leben", "Leben", atSentenceStart = true), 0.0)
    }

    @Test fun caseRateIsNotBoostedByFollowUpFactor() {
        // Fall "vertippe" -> "Vertipper" (Gerät 2026-12-04): Groß/klein zählt nicht als erster Schritt, der Buchstaben-Fehler bekommt kein F
        val p: ProbabilityConfig = config.probability
        assertEquals(p.omitted * p.caseChanged, typo("vertippe", "Vertipper"), 1e-12)
    }

    @Test fun lowercaseNounBecomesCapitalizedButFrequentLowercaseWordStays() {
        val core: MBoardCore = core(*german)
        assertEquals(Decision.Correct("Haus"), core.decide("haus", "Haus"))
        // "Leben" nur 16 Stufen (≈ 3-mal) häufiger als "leben": nötig wären 25-mal (Quote 0,08)
        assertEquals(Decision.KeepTyped, core.decide("leben", "Leben"))
    }

    // --- Schritt 2: Fehler-Modell ---

    @Test fun learnedErrorRateReplacesStartRate() {
        val core: MBoardCore = newCore(config = config)
        core.typos.add(listOf(Edit.Omitted('t', 's')), 100.0, 0L, halfLife)
        core.meant.add("ist", 100.0, 0L, halfLife)
        val k: Double = config.probability.meantPrior
        val letter: Double = (100.0 + k * config.probability.omitted) / (100.0 + k)
        val context: Double = (100.0 + k * letter) / (100.0 + k)
        assertEquals(context, typo("is", "ist", core = core), 1e-12)
    }

    @Test fun learnedWordCountsItsLettersAsMeant() {
        val core: MBoardCore = newCore(config = config)
        core.type("das")
        assertEquals(1.0, core.meant.pointsOf(MeantCounts.letterKey('d'), 0L, halfLife), 1e-9)
        assertEquals(1.0, core.meant.pointsOf(MeantCounts.contextKey('a', 'd'), 0L, halfLife), 1e-9)
        assertEquals(1.0, core.meant.pointsOf(MeantCounts.letterKey(Typos.START), 0L, halfLife), 1e-9)
        assertEquals(3.0, core.meant.pointsOf(MeantCounts.ALL_LETTERS, 0L, halfLife), 1e-9)
        core.onUnlearned("das", 0L)
        assertEquals(0.0, core.meant.pointsOf(MeantCounts.ALL_LETTERS, 0L, halfLife), 1e-9)
    }

    @Test fun fingerNearMeantKeyRaisesSubstitution() {
        val core: MBoardCore = newCore(config = config)
        val spread = KeySpread(0.3, 0.3)
        val errors = ErrorModel(core.typos, core.meant, core.corrections, KeySpreads(emptyMap(), spread), 0L, config)
        val o: KeyPoint = qwertz.getValue('o')
        val i: KeyPoint = qwertz.getValue('i')
        fun factor(point: KeyPoint): Double = errors.weigh("hoer", "hier", TouchInput(listOf(null, point, null, null), qwertz), false).weight.factor
        val nearI = KeyPoint(o.x - 0.45, o.y)
        val ratio: Double = exp(ErrorModel.logDensity(nearI, i, spread) - ErrorModel.logDensity(nearI, o, spread))
        val p: ProbabilityConfig = config.probability
        assertEquals(p.touchShare * ratio + (1.0 - p.touchShare) * p.substituteNear, factor(nearI), 1e-12)
        assertTrue(factor(nearI) > 10.0 * factor(o))
    }

    @Test fun spreadWithoutTapsIsDefault() {
        val spreads: KeySpreads = newCore(config = config).fingers.spreads(Posture.PORTRAIT, 0.3)
        assertEquals(KeySpread(0.3, 0.3), spreads.of('a'))
    }

    @Test fun manualCorrectionOfKeptWordCreatesCorrectionPair() {
        val core: MBoardCore = newCore(config = config)
        core.type("is")
        core.onUnlearned("is", 0L)
        core.type("ist")
        assertEquals(1.0, core.corrections.pointsOf("is", "ist", 0L, halfLife), 1e-9)
        // kein zurückgenommenes Eingreifen der Tastatur: weder Zähler noch bewusster Punkt
        assertEquals(0L, core.stats.get(Stats.REVERTED))
        assertEquals(0.0, core.conscious.scoreAt("ist", 0L, halfLife), 0.0)
    }

    @Test fun isBecomesIstAfterTwoManualCorrectionsInGermanSentence() {
        val core: MBoardCore = core(*german)
        assertEquals(Decision.KeepTyped, core.explainGerman("is", "ist").decision)
        repeat(2) {
            core.type("is")
            core.onUnlearned("is", 0L)
            core.type("ist")
        }
        assertEquals(Decision.Correct("ist"), core.explainGerman("is", "ist").decision)
    }

    @Test fun revertedCorrectionTakesPointFromCorrectionPair() {
        val core: MBoardCore = newCore(config = config)
        repeat(2) {
            core.type("is")
            core.onUnlearned("is", 0L)
            core.type("ist")
        }
        core.autoCorrectAndRevert("is", "ist")
        assertEquals(1.0, core.corrections.pointsOf("is", "ist", 0L, halfLife), 1e-9)
    }

    // --- Schritt 3: Wort davor ---

    private val handHans: Map<String, Int> = mapOf("hand" to 150, "hans" to 150)

    private fun MBoardCore.decideAfterMeine(source: LanguageSource): Decision =
        decide(input("hanx", prev = "meine", suggestions = listOf("hand", "hans")), source)

    @Test fun ownPairWithPreviousWordDecidesBetweenEqualCandidates() {
        val core: MBoardCore = newCore(config = config)
        val source: LanguageSource = frequencies("de" to handHans)
        assertEquals(Decision.Correct("hand"), core.decideAfterMeine(source))
        core.pairs.add("meine", "hans", 3.0, 0L, halfLife)
        assertEquals(Decision.Correct("hans"), core.decideAfterMeine(source))
    }

    @Test fun dictionaryPairWithPreviousWordDecidesBetweenEqualCandidates() {
        val source: LanguageSource = frequencies("de" to handHans, ngrams = mapOf("de" to mapOf("meine hans" to 200)))
        assertEquals(Decision.Correct("hans"), newCore(config = config).decideAfterMeine(source))
    }

    @Test fun pairFormulaMixesOwnPairsWithFrequency() {
        val core: MBoardCore = newCore(config = config)
        core.pairs.add("meine", "hans", 3.0, 0L, halfLife)
        core.pairs.add("meine", "katze", 5.0, 0L, halfLife)
        val source: LanguageSource = frequencies("de" to mapOf("hans" to 150))
        val context = LanguageContext(LanguageShares.NONE, source.frequenciesOf, source.ngramFrequenciesOf)
        val model = FrequencyModel(input("hanx", prev = "meine"), core.scoringData(context), config)
        val p: ProbabilityConfig = config.probability
        // N = 0: H₀ = Anteil; Anker fehlt -> Anker-f 254
        val base: Double = p.scaleOf("de").share(150, DictScale.TOP_F)
        assertEquals(8.0, model.pairsAfterPrev, 1e-9)
        assertEquals((3.0 + p.pairPrior * base) / (8.0 + p.pairPrior), model.ofCandidate("hans").value, 1e-12)
    }

    @Test fun noPairAtSentenceStart() {
        val core: MBoardCore = newCore(config = config)
        val model = FrequencyModel(input("hanx", prev = "meine", atSentenceStart = true), core.scoringData(LanguageContext.NONE), config)
        assertEquals(null, model.prev)
    }

    // --- E10: Lernen nach Sicherheit ---

    @Test fun keptWordWithStrongNeighbourLearnsLessThanFullPoint() {
        val core: MBoardCore = core(*german, own = mapOf("Hans" to 3.0))
        assertEquals(Decision.KeepTyped, core.decide("Haus", "Hans"))
        core.type("Haus", languages = dicts)
        val score: Double = core.words.scoreAt("Haus", 0L, halfLife)
        assertTrue(score > 0.0 && score < 1.0, "score $score")
    }

    @Test fun newWordWithoutCandidatesLearnsFullPoint() {
        val core: MBoardCore = core(*german)
        assertEquals(Decision.KeepTyped, core.decide("Zxqvw"))
        core.type("Zxqvw", languages = dicts)
        assertEquals(1.0, core.words.scoreAt("Zxqvw", 0L, halfLife), 1e-9)
    }

    @Test fun pointsModelKeepsFullPoint() {
        val core: MBoardCore = newCore(config = POINTS_CONFIG)
        core.words.add("Hans", 3.0, 0L, halfLife, emptyMap())
        core.decide(input("Haus", suggestions = listOf("Hans")), dicts)
        core.type("Haus", languages = dicts)
        assertEquals(1.0, core.words.scoreAt("Haus", 0L, halfLife), 1e-9)
    }
}
