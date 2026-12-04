package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LearnerTest {
    private val persistence = MemoryPersistence()
    private val core: MBoardCore = newCore(persistence)
    private fun score(word: String, nowMs: Long = 0L): Double = core.words.scoreAt(word, nowMs, 90.0)

    @Test fun typedOnceIsOne() {
        core.type("Kowalczyk")
        assertEquals(1.0, score("Kowalczyk"), 1e-9)
        assertEquals(1.0, persistence.savedWords.getValue("Kowalczyk").score, 1e-9)
    }

    @Test fun typedTwiceWithDecayBetween() {
        core.type("Kowalczyk", nowMs = 0L)
        core.type("Kowalczyk", nowMs = 90 * DAY_MS)
        assertEquals(1.5, score("Kowalczyk", 90 * DAY_MS), 1e-9)
    }

    @Test fun caseSensitiveInsideSentence() {
        core.type("Ausser")
        assertEquals(0.0, score("ausser"), 1e-9)
    }

    @Test fun revertedAutoCorrectionIsTwo() {
        core.autoCorrectAndRevert(typed = "Ausser", corrected = "Außer")
        assertEquals(2.0, score("Ausser"), 1e-9)
        // der Punkt für das zurückgenommene Korrekturwort ist wieder weg
        assertNull(core.words.get("Außer"))
        assertEquals(1L, core.stats.get(Stats.AUTO_CORRECTED))
        assertEquals(1L, core.stats.get(Stats.REVERTED))
    }

    // Original nimmt das zurückgeholte Wort wieder auf; Leertaste übernimmt es erneut -> bleibt bei 2,0
    @Test fun recommitAfterRevertAddsNoSecondPoint() {
        core.autoCorrectRevertAndContinue(typed = "Ausser", corrected = "Außer", finalWord = "Ausser")
        assertEquals(2.0, score("Ausser"), 1e-9)
        core.type("Ausser")
        assertEquals(3.0, score("Ausser"), 1e-9)
    }

    // Leertaste zu früh: "Mei" -> "Mein", zurückgenommen, weitergetippt zu "Meier" -> "Mei" zählt 0
    @Test fun revertedWordEditedAfterwardsIsZero() {
        core.autoCorrectRevertAndContinue(typed = "Mei", corrected = "Mein", finalWord = "Meier")
        assertNull(core.words.get("Mei"))
        assertEquals(1.0, score("Meier"), 1e-9)
        assertEquals(1L, core.stats.get(Stats.REVERTED))
    }

    @Test fun revertKeepsPointsWhenNextWordIsNewOne() {
        core.autoCorrectRevertAndContinue(typed = "Ausser", corrected = "Außer", finalWord = "Ausser")
        core.type("dem")
        assertEquals(2.0, score("Ausser"), 1e-9)
        assertEquals(1.0, score("dem"), 1e-9)
    }

    @Test fun revertedWordDeletedAfterwardsIsZero() {
        core.autoCorrectAndRevert(typed = "Ausser", corrected = "Außer")
        core.onUnlearned("Ausser", 0L)
        assertNull(core.words.get("Ausser"))
    }

    @Test fun acceptedAutoCorrectionCountsForCorrectedWord() {
        core.commit("hsllo", "hallo")
        assertEquals(1.0, score("hallo"), 1e-9)
        assertNull(core.words.get("hsllo"))
    }

    @Test fun pickedSuggestionIsTwo() {
        core.commit("hal", "hallo", CommitKind.PICKED)
        assertEquals(2.0, score("hallo"), 1e-9)
        assertEquals(0L, core.stats.get(Stats.AUTO_CORRECTED))
    }

    @Test fun typedThenDeletedIsZero() {
        core.type("Tipfehler")
        core.onUnlearned("Tipfehler", 0L)
        assertNull(core.words.get("Tipfehler"))
        assertNull(persistence.savedWords["Tipfehler"])
    }

    @Test fun deletingOnlyTakesBackTheLastPoint() {
        core.type("hallo")
        core.type("hallo")
        core.onUnlearned("hallo", 0L)
        assertEquals(1.0, score("hallo"), 1e-9)
    }

    @Test fun unlearnOfUnknownWordDoesNothing() {
        core.onUnlearned("nie", 0L)
        assertEquals(0, core.words.size)
    }

    // Vorgabe Martin: am Satzanfang ist unklar, ob groß Absicht ist -> standardmäßig nichts lernen
    @Test fun sentenceStartIsNotLearnedByDefault() {
        core.type("Kowalczyk", atSentenceStart = true)
        core.onCommitted("xyzab", "Xyzab", CommitKind.DECIDED, true, null, { false }, NO_LANGUAGES, context())
        assertEquals(0, core.words.size)
    }

    @Test fun deletingOnlyUnlearnsWithinReach() {
        core.config = POINTS_CONFIG.copy(unlearnReachWords = 2)
        core.type("eins")
        core.type("zwei")
        core.type("drei")
        core.onUnlearned("eins", 0L)
        core.onUnlearned("drei", 0L)
        assertEquals(1.0, score("eins"), 1e-9)
        assertNull(core.words.get("drei"))
    }

    @Test fun sentenceStartStoresLowerFormWhenKnownInDictionary() {
        core.config = POINTS_CONFIG.copy(learnSentenceStart = true)
        core.type("Das", atSentenceStart = true, known = setOf("das"))
        assertEquals(1.0, score("das"), 1e-9)
        assertNull(core.words.get("Das"))
    }

    @Test fun sentenceStartStoresLowerFormWhenKnownPersonally() {
        core.config = POINTS_CONFIG.copy(learnSentenceStart = true)
        core.type("kowalczykisch")
        core.type("Kowalczykisch", atSentenceStart = true)
        assertEquals(2.0, score("kowalczykisch"), 1e-9)
    }

    @Test fun sentenceStartKeepsCapitalWhenLowerFormUnknown() {
        core.config = POINTS_CONFIG.copy(learnSentenceStart = true)
        core.type("Kowalczyk", atSentenceStart = true)
        assertEquals(1.0, score("Kowalczyk"), 1e-9)
    }

    @Test fun sentenceStartCapitalizedByKeyboardIsStoredAsTyped() {
        core.config = POINTS_CONFIG.copy(learnSentenceStart = true)
        core.onCommitted("xyzab", "Xyzab", CommitKind.DECIDED, true, null, { false }, NO_LANGUAGES, context())
        assertEquals(1.0, score("xyzab"), 1e-9)
        assertNull(core.words.get("Xyzab"))
    }

    @Test fun deletedSentenceStartWordIsFoundByTypedForm() {
        core.config = POINTS_CONFIG.copy(learnSentenceStart = true)
        core.type("Das", atSentenceStart = true, known = setOf("das"))
        core.onUnlearned("Das", 0L)
        assertNull(core.words.get("das"))
    }

    @Test fun noLearningInIncognito() {
        core.commit("geheim", "geheim", context = context(fieldBlocksLearning = true))
        core.onReverted("geheim", context(fieldBlocksLearning = true))
        assertEquals(0, core.words.size)
        assertEquals(0L, core.stats.get(Stats.REVERTED))
    }

    @Test fun noLearningInExcludedApp() {
        listOf(AppMode.NO_LEARN, AppMode.NO_LEARN_NO_CORRECT).forEach { mode ->
            core.commit("wort", "wort", context = context(appMode = mode))
        }
        assertEquals(0, core.words.size)
        core.commit("wort", "wort", context = context(appMode = AppMode.NO_CORRECT))
        assertEquals(1, core.words.size)
    }

    @Test fun noLearningWhenDisabled() {
        core.config = POINTS_CONFIG.copy(learningEnabled = false)
        core.type("wort")
        assertEquals(0, core.words.size)
    }

    @Test fun shortcutsAreNotLearned() {
        core.shortcuts.put("mfg", "Mit freundlichen Grüßen")
        core.commit("mfg", "Mit freundlichen Grüßen")
        core.onReverted("mfg", context())
        core.type("mfg") // zurückgeholtes Kürzel bleibt als Text stehen
        core.type("Mfg")
        assertEquals(0, core.words.size)
        assertEquals(0L, core.stats.get(Stats.AUTO_CORRECTED))
        assertEquals(0L, core.stats.get(Stats.REVERTED))
    }

    @Test fun nonWordsAreNotLearned() {
        listOf("a", "x12", "in der", "a@b.de", "www.example.org", "-", "ok-").forEach { core.type(it) }
        assertEquals(0, core.words.size)
        listOf("geht's", "E-Mail", "ok").forEach { core.type(it) }
        assertEquals(3, core.words.size)
    }

    @Test fun pruneRemovesFadedWords() {
        core.type("alt", nowMs = 0L)
        core.type("neu", nowMs = 299 * DAY_MS)
        // 1,0 fällt nach 90·log2(10) ≈ 299 Tagen unter 0,1
        assertEquals(1, core.prune(300 * DAY_MS))
        assertNull(core.words.get("alt"))
        assertEquals(1, core.words.size)
        assertNull(persistence.savedWords["alt"])
    }
}
