package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PairTest {
    private val persistence = MemoryPersistence()
    private val core: MBoardCore = newCore(persistence)
    private val halfLife: Double = POINTS_CONFIG.halfLifeDays

    private fun pair(prev: String, word: String, nowMs: Long = 0L): Double = core.pairs.scoreAt(prev, word, nowMs, halfLife)

    // ---------------------------------------------------------------- Lernen

    @Test fun pairGetsSamePointsAsWord() {
        core.type("Morgen", prev = "guten")
        assertEquals(1.0, pair("guten", "Morgen"), 1e-9)
        assertEquals(setOf("guten Morgen"), persistence.savedPairs.keys)
    }

    @Test fun prevWordIgnoresCase() {
        core.type("Morgen", prev = "Guten")
        assertEquals(1.0, pair("guten", "Morgen"), 1e-9)
    }

    @Test fun pairFadesLikeWords() {
        core.type("Morgen", prev = "guten")
        assertEquals(0.5, pair("guten", "Morgen", nowMs = 90 * DAY_MS), 1e-9)
    }

    @Test fun noPairWithoutUsablePrevWord() {
        core.type("Morgen")
        core.type("Morgen", prev = "12")
        core.type("Morgen", prev = "a")
        assertEquals(0, core.pairs.size)
    }

    @Test fun noPairAcrossSentenceStart() {
        val learning: MBoardCore = newCore(config = POINTS_CONFIG.copy(learnSentenceStart = true))
        learning.type("Morgen", atSentenceStart = true, prev = "guten")
        assertEquals(1, learning.words.size)
        assertEquals(0, learning.pairs.size)
    }

    @Test fun switchedOffLearnsNoPairs() {
        val off: MBoardCore = newCore(config = POINTS_CONFIG.copy(pairsEnabled = false))
        off.type("Morgen", prev = "guten")
        assertEquals(0, off.pairs.size)
    }

    @Test fun deletedWordTakesPairPointBack() {
        core.type("Morgen", prev = "guten")
        core.onUnlearned("Morgen", 0L)
        assertEquals(0, core.pairs.size)
        assertTrue(persistence.savedPairs.isEmpty())
    }

    // Autokorrektur "hoer" -> "hier" nach "ich" zurückgenommen: das Paar des Getippten zählt wie das Wort, das der Korrektur verfällt
    @Test fun revertedCorrectionMovesPairPointsToTyped() {
        core.commit("hoer", "hier", prev = "ich")
        assertEquals(1.0, pair("ich", "hier"), 1e-9)
        core.onReverted("hoer", context())
        core.onUnlearned("hier", 0L)
        assertEquals(0.0, pair("ich", "hier"), 1e-9)
        assertEquals(2.0, pair("ich", "hoer"), 1e-9)
    }

    @Test fun retypedAfterRevertTakesPairPointsBack() {
        core.commit("hoer", "hier", prev = "ich")
        core.onReverted("hoer", context())
        core.onUnlearned("hier", 0L)
        core.type("hör", prev = "ich")
        assertEquals(0.0, pair("ich", "hoer"), 1e-9)
        assertEquals(1.0, pair("ich", "hör"), 1e-9)
    }

    // ---------------------------------------------------------------- Bewerten

    // "Morgan" (Score 3) wiegt 0,25 × 4 = 1,0; "Morgen" (Score 2) 0,75, nach "guten" mit Paar 2: 0,25 × 5 = 1,25
    @Test fun frequentSuccessorWins() {
        repeat(3) { core.type("Morgan") }
        repeat(2) { core.type("Morgen", prev = "guten") }
        assertEquals(Decision.UseOriginal, core.decide(input("Morgn", original = "Morgan")))
        assertEquals(Decision.Correct("Morgen"), core.decide(input("Morgn", original = "Morgan", prev = "guten")))
        assertEquals(Decision.Correct("Morgen"), core.decide(input("Morgn", original = "Morgan", prev = "Guten")))
    }

    @Test fun pairBonusIsAdjustableAndSwitchable() {
        repeat(3) { core.type("Morgan") }
        repeat(2) { core.type("Morgen", prev = "guten") }
        val input: DecisionInput = input("Morgn", original = "Morgan", prev = "guten")
        core.config = POINTS_CONFIG.copy(pairBonus = 0.0)
        assertEquals(Decision.UseOriginal, core.decide(input))
        core.config = POINTS_CONFIG.copy(pairsEnabled = false)
        assertEquals(Decision.UseOriginal, core.decide(input))
    }

    @Test fun pairDoesNotCountAtSentenceStart() {
        repeat(3) { core.type("Morgan") }
        repeat(2) { core.type("Morgen", prev = "guten") }
        val decision: Decision = core.decide(input("Morgn", original = "Morgan", prev = "guten", atSentenceStart = true))
        assertEquals(Decision.UseOriginal, decision)
    }

    // einmal stehen gelassener Tippfehler: Wort 1 + Paar 1 schützt nicht (Schwelle 1,5 gilt nur für das Wort)
    @Test fun pairDoesNotProtectTyped() {
        core.type("Morgne", prev = "guten")
        assertEquals(Decision.UseOriginal, core.decide(input("Morgne", original = "Morgen", prev = "guten")))
    }

    // ---------------------------------------------------------------- Pflege

    @Test fun removingWordRemovesItsPairs() {
        core.type("Morgen", prev = "guten")
        core.type("Abend", prev = "Morgen")
        core.type("Abend", prev = "guten")
        core.removeWord("Morgen")
        assertEquals(setOf("guten Abend"), persistence.savedPairs.keys)
    }

    @Test fun clearWordsClearsPairs() {
        core.type("Morgen", prev = "guten")
        core.clearWords()
        assertEquals(0, core.pairs.size)
        assertTrue(persistence.savedPairs.isEmpty())
        assertTrue(persistence.pairJournal.saved.isEmpty())
    }

    @Test fun undoLearningAlsoUndoesPairs() {
        val now: Long = 10 * DAY_MS
        core.type("Morgen", nowMs = now - 5 * DAY_MS, prev = "guten")
        core.type("Morgen", nowMs = now - 60_000L, prev = "guten")
        core.type("Abend", nowMs = now - 60_000L, prev = "guten")
        core.undoLearningSince(now - 3_600_000L, now)
        assertEquals(setOf("guten Morgen"), persistence.savedPairs.keys)
        assertEquals(Decay.factor(5 * DAY_MS, halfLife), pair("guten", "Morgen", now), 1e-6)
    }

    @Test fun pairsSurviveRestart() {
        core.type("Morgen", prev = "guten")
        val restarted = MBoardCore(persistence.state(), persistence, POINTS_CONFIG)
        assertEquals(1.0, restarted.pairs.scoreAt("guten", "Morgen", 0L, halfLife), 1e-9)
    }

    @Test fun pruneKeepsOnlyStrongestPairsAboveLimit() {
        val limited: MBoardCore = newCore(persistence, POINTS_CONFIG.copy(maxPairs = 2))
        repeat(3) { limited.type("Morgen", prev = "guten") }
        repeat(2) { limited.type("Abend", prev = "guten") }
        limited.type("Tag", prev = "guten")
        limited.prune(0L)
        assertEquals(setOf("guten Morgen", "guten Abend"), persistence.savedPairs.keys)
    }
}
