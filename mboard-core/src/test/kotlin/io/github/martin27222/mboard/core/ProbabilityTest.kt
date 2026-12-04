// Wahrscheinlichkeitsmodell (Stufe 5, Schritt 1): Fertig-Fälle aus plans/F5_wahrscheinlichkeitsmodell.md mit Startwerten.
// Häufigkeitswerte f = echte Werte der eingebauten Wörterbücher main_de, main_en-US, main_hu (ausgelesen 2026-12-04).
// Eigene Punkte: N = 20.000 wie im Nachbau (README_MBOARD_MODELL.md), ohne Sprachprofil.
package io.github.martin27222.mboard.core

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
    ): DecisionReport {
        val language = LanguageContext(LanguageShares(mapOf("de" to 0.92, "en" to 0.08, "hu" to 0.0)), dicts.frequenciesOf)
        val input: DecisionInput = input(typed, atSentenceStart = atSentenceStart, suggestions = suggestions.toList())
        return Scoring.explain(input, ScoringData(words, pairs, typos, conscious, language), config, intendedRetype)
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

    @Test fun followUpFactorMakesSecondTypoCheaper() {
        val p = ProbabilityConfig()
        // "hoer" -> "hier": 1 Schritt (o statt i), "hoer" -> "her": o zu viel
        assertEquals(p.substituteNear, ProbabilityModel.typoWeight("hoer", "hier", null, p).factor, 1e-12)
        // 2 Schritte: zweiter × F
        assertEquals(p.swapped * p.substituteNear * p.followUpFactor, ProbabilityModel.typoWeight("deix", "dies", null, p).factor, 1e-12)
    }

    @Test fun farKeyCostsFarRateWhenLayoutIsKnown() {
        val p = ProbabilityConfig()
        val keys: Map<Char, KeyPoint> = mapOf('q' to KeyPoint(0.5, 0.5), 'w' to KeyPoint(1.5, 0.5), 'p' to KeyPoint(9.5, 0.5))
        val touch = TouchInput(listOf(null, null), keys)
        assertEquals(p.substituteNear, ProbabilityModel.typoWeight("qa", "wa", touch, p).factor, 1e-12)
        assertEquals(p.substituteFar, ProbabilityModel.typoWeight("qa", "pa", touch, p).factor, 1e-12)
    }

    @Test fun missingSpaceUsesSpaceRate() {
        val p = ProbabilityConfig()
        assertEquals(p.spaceMissing, ProbabilityModel.typoWeight("dothat", "do that", null, p).factor, 1e-12)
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
        val context = LanguageContext(LanguageShares.NONE, source.frequenciesOf)
        val frequency: Frequency = FrequencyModel(input("wort"), ScoringData(core.words, core.pairs, core.typos, core.conscious, context), config).ofCandidate("wort")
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
}
