package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Stufe 3 Teil 1: Vorschläge des Originals mitbewerten, je Sprache der erste. */
class OriginalSuggestionsTest {
    private val dictionaries: LanguageSource = dictionaries(
        "de" to setOf("dort"),
        "en" to setOf("the", "is", "a", "very", "good", "doth", "this", "then", "abyz"),
        "hu" to setOf("döntést", "abcx"),
    )

    /** Englischer Satz: en 87,5 %, de 12,5 % (Untergrenze), hu 0 %. */
    private fun englishCore(config: CoreConfig = POINTS_CONFIG.copy(decisionLogEnabled = true)): MBoardCore = newCore(config = config).also { core ->
        listOf("the", "is", "a", "very", "good").forEach { core.type(it, atSentenceStart = true, languages = dictionaries) }
    }

    private fun MBoardCore.report(input: DecisionInput): DecisionReport {
        decide(input, dictionaries) { originalView(*input.originalSuggestions.toTypedArray(), hasCorrection = input.originalCorrection != null) }
        commit(input.typed, input.typed)
        return decisionLog.snapshot().first().report
    }

    // Anlass: "do that" mit Tippfehlern wurde zum ungarischen "döntést"
    // döntést: 0,25^3 × 0,25 | dort: 0,25^3 × 0,25 | doth: 0,25^2 × 1
    @Test fun wordOfSentenceLanguageBeatsForeignFirstSuggestion() {
        val core: MBoardCore = englishCore()
        val input: DecisionInput = input("dothst", original = "döntést", suggestions = listOf("döntést", "dort", "doth"))
        assertEquals(Decision.Correct("doth"), core.decide(input, dictionaries))
        val report: DecisionReport = core.report(input)
        assertEquals(DecisionReason.ORIGINAL_OTHER_WINS, report.reason)
        assertEquals(listOf("döntést", "dort", "doth"), report.candidates.map { it.candidate.word })
        assertEquals(listOf(0, 1, 2), report.candidates.map { it.candidate.rank })
        assertEquals(0.0625, report.candidates.last().weight, 1e-9)
    }

    // "then" wäre näher (1 Tippfehler statt 2), aber innerhalb einer Sprache gilt die Reihenfolge des Originals
    @Test fun withinOneLanguageOriginalOrderStays() {
        val core: MBoardCore = englishCore()
        val input: DecisionInput = input("thsn", original = "this", suggestions = listOf("this", "then"))
        assertEquals(Decision.UseOriginal, core.decide(input, dictionaries))
        assertEquals(listOf("this"), core.report(input).candidates.map { it.candidate.word })
    }

    // abcx (hu, 1 Tippfehler): 0,25 × 0,25 = abyz (en, 2 Tippfehler): 0,0625 × 1
    @Test fun equalWeightKeepsOriginalCorrection() {
        val input: DecisionInput = input("abcd", original = "abcx", suggestions = listOf("abcx", "abyz"))
        assertEquals(Decision.UseOriginal, englishCore().decide(input, dictionaries))
    }

    @Test fun suggestionsAreIgnoredWhenOriginalDoesNotCorrect() {
        val core: MBoardCore = englishCore()
        val input: DecisionInput = input("dothst", original = null, suggestions = listOf("döntést", "doth"))
        assertEquals(Decision.UseOriginal, core.decide(input, dictionaries))
        assertEquals(DecisionReason.NO_CANDIDATE, core.report(input).reason)
    }

    @Test fun limitOneWeighsOnlyTheOriginalCorrection() {
        val core: MBoardCore = englishCore(POINTS_CONFIG.copy(originalSuggestionsConsidered = 1, originalCorrectionMinWeight = 0.0))
        val input: DecisionInput = input("dothst", original = "döntést", suggestions = listOf("döntést", "dort", "doth"))
        assertEquals(Decision.UseOriginal, core.decide(input, dictionaries))
    }

    // "dothy" steht in keinem Hauptwörterbuch (Verlauf, Kontakte): wird nicht gewogen
    @Test fun suggestionWithoutDictionaryLanguageIsNotWeighed() {
        val core: MBoardCore = englishCore(POINTS_CONFIG.copy(decisionLogEnabled = true, originalCorrectionMinWeight = 0.0))
        val input: DecisionInput = input("dothst", original = "döntést", suggestions = listOf("döntést", "dothy"))
        assertEquals(Decision.UseOriginal, core.decide(input, dictionaries))
        assertEquals(listOf("döntést"), core.report(input).candidates.map { it.candidate.word })
    }

    // Anlass: "Nachkorrektur" -> "Bach korrekt úr" (4 Tippfehler, Gewicht 0,0037), weil sonst kein Kandidat da war
    // döntést: 0,25^4 (Abstand 4) × 0,25 (ungarisch im englischen Satz) = 0,001 < 0,02
    @Test fun tooWeakOriginalCorrectionKeepsTyped() {
        val core: MBoardCore = englishCore()
        val input: DecisionInput = input("dothst", original = "döntést", suggestions = listOf("döntést"))
        assertEquals(Decision.KeepTyped, core.decide(input, dictionaries))
        assertEquals(DecisionReason.ORIGINAL_TOO_WEAK, core.report(input).reason)
        val unlimited: MBoardCore = englishCore(POINTS_CONFIG.copy(originalCorrectionMinWeight = 0.0))
        assertEquals(Decision.UseOriginal, unlimited.decide(input, dictionaries))
    }

    // Mehrwort-Vorschlag: kleinster Faktor seiner Wörter; ungarisches Wort im englischen Satz -> 0,125 + 0,125 = 0,25 statt sprachneutral 1
    @Test fun multiWordSuggestionTakesWeakestLanguage() {
        val core: MBoardCore = englishCore()
        val input: DecisionInput = input("thedöntést", original = "the döntést", suggestions = listOf("the döntést"))
        val candidate: WeightedCandidate = core.report(input).candidates.single()
        assertEquals(0.25, candidate.languageFactor, 1e-9)
        assertEquals(setOf<String>(), candidate.candidate.languages.common)
    }

    // gelerntes Wort, das auch Vorschlag des Originals ist, wird nur einmal gewogen (als Vorschlag, mit seinen Punkten)
    @Test fun learnedWordAmongSuggestionsIsWeighedOnce() {
        val core: MBoardCore = englishCore()
        repeat(3) { core.type("doth", languages = dictionaries) }
        val input: DecisionInput = input("dothst", original = "döntést", suggestions = listOf("döntést", "doth"))
        assertEquals(Decision.Correct("doth"), core.decide(input, dictionaries))
        assertEquals(1, core.report(input).candidates.count { it.candidate.word == "doth" })
    }

    @Test fun protocolShowsLanguageAndRankOfSuggestions() {
        val core: MBoardCore = englishCore()
        core.report(input("dothst", original = "döntést", suggestions = listOf("döntést", "dort", "doth")))
        val text: String = DecisionLogText.details(core.decisionLog.snapshot().first()).joinToString("\n")
        assertTrue("  3. doth  Score 1000000  norm. 0,100  (main)  Sprache en" in text, text)
        assertTrue("doth [Original Platz 3]" in text, text)
    }
}
