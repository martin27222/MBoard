package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DecisionTest {
    private val core: MBoardCore = newCore()
    private fun typeTimes(word: String, times: Int, nowMs: Long = 0L) = repeat(times) { core.type(word, nowMs) }

    // Abnahme Stufe 1: "Ausser" einmal zurückgeändert -> 2,0 -> ca. 37 Tage geschützt
    @Test fun ausserIsProtectedFor37Days() {
        core.autoCorrectAndRevert(typed = "Ausser", corrected = "Außer")
        assertEquals(Decision.KeepTyped, core.decide(input("Ausser", original = "Außer", nowMs = 0L)))
        assertEquals(Decision.KeepTyped, core.decide(input("Ausser", original = "Außer", nowMs = 37 * DAY_MS)))
        assertEquals(Decision.UseOriginal, core.decide(input("Ausser", original = "Außer", nowMs = 38 * DAY_MS)))
    }

    @Test fun everyFurtherUseExtendsProtection() {
        core.autoCorrectRevertAndContinue(typed = "Ausser", corrected = "Außer", finalWord = "Ausser")
        core.type("Ausser", nowMs = 30 * DAY_MS)
        assertEquals(Decision.KeepTyped, core.decide(input("Ausser", original = "Außer", nowMs = 100 * DAY_MS)))
    }

    // Regel: einmaliger Tippfehler hat 1,0 und ist nie geschützt
    @Test fun wordTypedOnceIsNeverProtected() {
        core.type("Tipfehler")
        assertEquals(Decision.UseOriginal, core.decide(input("Tipfehler", original = "Tippfehler")))
    }

    @Test fun protectionIsCaseSensitive() {
        typeTimes("Ausser", 3)
        assertEquals(Decision.UseOriginal, core.decide(input("ausser", original = "außer", typedInDictionary = true)))
    }

    @Test fun sentenceStartIsProtectedByLowerForm() {
        typeTimes("ausser", 3)
        assertEquals(Decision.KeepTyped, core.decide(input("Ausser", original = "Außer", atSentenceStart = true)))
        assertEquals(Decision.UseOriginal, core.decide(input("Ausser", original = "Außer", typedInDictionary = true)))
    }

    // Abnahme Stufe 1: "kowalcyk" bei Score 3 für "Kowalczyk" ergibt "Kowalczyk"
    @Test fun kowalcykBecomesKowalczyk() {
        typeTimes("Kowalczyk", 3)
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowalcyk")))
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowalcyk", original = "Kowalski")))
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowalczyk")))
    }

    @Test fun ownWordBelowMinScoreIsNoCandidate() {
        typeTimes("Kowalczyk", 1)
        assertEquals(Decision.UseOriginal, core.decide(input("kowalcyk")))
        typeTimes("Kowalczyk", 2)
        // 3,0 fällt nach 90 Tagen auf 1,5 (noch Kandidat), danach darunter
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowalcyk", nowMs = 90 * DAY_MS)))
        assertEquals(Decision.UseOriginal, core.decide(input("kowalcyk", nowMs = 91 * DAY_MS)))
    }

    @Test fun validDictionaryWordIsNeverBentToOwnWord() {
        typeTimes("Hans", 5)
        assertEquals(Decision.UseOriginal, core.decide(input("Haus", typedInDictionary = true)))
    }

    // Mindestgewicht 0,5: bei 2 Tippfehlern (0,0625) erst ab Score 7
    @Test fun twoErrorsNeedHighScore() {
        typeTimes("Kowalczyk", 48) // Wurzel: 0,0625 · (1 + 6,93) = 0,496 < 0,5
        assertEquals(Decision.UseOriginal, core.decide(input("kowlacyk")))
        typeTimes("Kowalczyk", 1) // 0,0625 · (1 + 7) = 0,5
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowlacyk")))
    }

    @Test fun fartherOwnWordBeatsCloserOriginalOnlyWithEnoughScore() {
        typeTimes("Kowalczyk", 49) // 0,5 > Original mit 1 Tippfehler und Score 0: 0,25
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowlacyk", original = "kowlacyl")))
        typeTimes("kowlacyl", 2) // Original jetzt 0,25 · (1 + 1,41) = 0,60
        assertEquals(Decision.UseOriginal, core.decide(input("kowlacyk", original = "kowlacyl")))
    }

    @Test fun originalWinsOnEqualWeight() {
        typeTimes("hallo", 3)
        typeTimes("halle", 3)
        assertEquals(Decision.UseOriginal, core.decide(input("hallx", original = "hallo")))
    }

    @Test fun originalWithHigherPersonalScoreWins() {
        typeTimes("hallo", 9)
        typeTimes("halle", 2)
        assertEquals(Decision.UseOriginal, core.decide(input("hallx", original = "hallo")))
        assertEquals(Decision.Correct("hallo"), core.decide(input("hallx", original = "halle")))
    }

    @Test fun sentenceStartCapitalizesOwnCandidate() {
        typeTimes("hallo", 3)
        assertEquals(Decision.Correct("Hallo"), core.decide(input("Hsllo", atSentenceStart = true)))
    }

    // Fehler aus dem Alltag: von Hand groß getippt (Automatik aus), klein gelernt -> wurde klein korrigiert
    @Test fun capitalTypedWordIsNeverCorrectedToLowerOwnWord() {
        typeTimes("xyzab", 3)
        assertEquals(Decision.UseOriginal, core.decide(input("Xyzab")))
        assertEquals(Decision.Correct("Xyzab"), core.decide(input("Xyzsb")))
    }

    @Test fun sentenceStartCapitalizesTypedWord() {
        assertEquals(Decision.Correct("Hallo"), core.decide(input("hallo", typedInDictionary = true, atSentenceStart = true)))
        assertEquals(Decision.UseOriginal, core.decide(input("Hallo", typedInDictionary = true, atSentenceStart = true)))
    }

    @Test fun sentenceStartCapitalizesOriginalCorrection() {
        assertEquals(Decision.Correct("Hallo"), core.decide(input("hsllo", original = "hallo", atSentenceStart = true)))
    }

    @Test fun sentenceStartCapitalizesProtectedWord() {
        typeTimes("xyzab", 3)
        assertEquals(Decision.Correct("Xyzab"), core.decide(input("xyzab", original = "xyz", atSentenceStart = true)))
    }

    @Test fun sentenceStartKeepsInnerCapitalsAndNumbers() {
        assertEquals(Decision.UseOriginal, core.decide(input("iPhone", typedInDictionary = true, atSentenceStart = true)))
        assertEquals(Decision.UseOriginal, core.decide(input("3d", atSentenceStart = true)))
    }

    @Test fun sentenceStartCapitalizationRespectsSwitchAndBlocks() {
        assertEquals(Decision.KeepTyped, core.decide(input("hallo", atSentenceStart = true, appMode = AppMode.NO_CORRECT)))
        assertEquals(Decision.UseOriginal, core.decide(input("hallo", atSentenceStart = true, correctionAllowed = false)))
        core.config = POINTS_CONFIG.copy(capitalizeSentenceStart = false)
        assertEquals(Decision.UseOriginal, core.decide(input("hallo", typedInDictionary = true, atSentenceStart = true)))
    }

    @Test fun shortOrNonLetterOrCapsWordsGetNoOwnCandidates() {
        typeTimes("ab", 5)
        typeTimes("abcd", 5)
        assertEquals(Decision.UseOriginal, core.decide(input("ac")))
        assertEquals(Decision.UseOriginal, core.decide(input("abc1")))
        assertEquals(Decision.UseOriginal, core.decide(input("ABCE")))
        assertEquals(Decision.Correct("abcd"), core.decide(input("abce")))
    }

    @Test fun noCorrectionInExcludedApp() {
        typeTimes("Kowalczyk", 3)
        listOf(AppMode.NO_CORRECT, AppMode.NO_LEARN_NO_CORRECT).forEach { mode ->
            assertEquals(Decision.KeepTyped, core.decide(input("kowalcyk", original = "Kowalski", appMode = mode)))
        }
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowalcyk", appMode = AppMode.NO_LEARN)))
    }

    @Test fun originalDecidesWhenCorrectionNotAllowedOrScoringOff() {
        typeTimes("Kowalczyk", 3)
        assertEquals(Decision.UseOriginal, core.decide(input("kowalcyk", correctionAllowed = false)))
        core.config = POINTS_CONFIG.copy(scoringEnabled = false)
        assertEquals(Decision.UseOriginal, core.decide(input("kowalcyk")))
        assertEquals(Decision.UseOriginal, core.decide(input("Kowalczyk", original = "Kowalski")))
    }

    @Test fun appRulesDefaultAndRemoval() {
        assertEquals(AppMode.NORMAL, core.appRules.modeFor("org.example.app"))
        assertEquals(AppMode.NORMAL, core.appRules.modeFor(null))
        core.appRules.set("org.example.app", AppMode.NO_LEARN)
        assertEquals(AppMode.NO_LEARN, core.appRules.modeFor("org.example.app"))
        core.appRules.set("org.example.app", AppMode.NORMAL)
        assertEquals(emptyMap(), core.appRules.snapshot())
    }

    // Anlass: "aondern" -> "oder" (Abstand 3, Score 79) schlug "sondern" (Abstand 1); Wurzel staucht große Scores
    @Test fun scoreScaleCompressesLargeScores() {
        assertEquals(79.0, ScoreScale.LINEAR.apply(79.0), 1e-9)
        assertEquals(9.0, ScoreScale.SQRT.apply(81.0), 1e-9)
        assertEquals(3.0, ScoreScale.LOG.apply(7.0), 1e-9)
        assertEquals(0.0, ScoreScale.SQRT.apply(0.0), 1e-9)
    }
}
