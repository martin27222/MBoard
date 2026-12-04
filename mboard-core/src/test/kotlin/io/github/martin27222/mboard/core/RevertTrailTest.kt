package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Ältere Autokorrektur zurückholen: "wwrt1" -> "wort1", weitergetippt, bis an "wort1" zurückgelöscht. */
class RevertTrailTest {
    private val trail = RevertTrail<String>()

    // Text "Das wort1 wort2": "wort1" endet an Stelle 9, danach Leerzeichen
    private fun rememberWort1() = trail.remember(committed = "wort1", separator = " ", endPos = 9, payload = "wwrt1")

    @Test fun deletingBackToSeparatorFindsCorrection() {
        rememberWort1()
        assertEquals("wwrt1", trail.takeAfterSeparator("Das wort1 ", cursor = 10, reachWords = 3))
    }

    @Test fun correctionIsTakenOnlyOnce() {
        rememberWort1()
        trail.takeAfterSeparator("Das wort1 ", cursor = 10, reachWords = 3)
        assertNull(trail.takeAfterSeparator("Das wort1 ", cursor = 10, reachWords = 3))
    }

    @Test fun cursorFurtherRightDoesNotMatch() {
        rememberWort1()
        assertNull(trail.takeAfterSeparator("Das wort1 wort2 ", cursor = 16, reachWords = 3))
    }

    @Test fun sameWordAtOtherPlaceDoesNotMatch() {
        rememberWort1()
        assertNull(trail.takeAfterSeparator("Das wort1 und wort1 ", cursor = 20, reachWords = 3))
    }

    @Test fun changedTextAtRememberedPlaceDoesNotMatch() {
        rememberWort1()
        assertNull(trail.takeAfterSeparator("Das worte ", cursor = 10, reachWords = 3))
    }

    @Test fun otherSeparatorThanRememberedDoesNotMatch() {
        rememberWort1()
        assertNull(trail.takeAfterSeparator("Das wort1.", cursor = 10, reachWords = 3))
    }

    @Test fun wordMustStartAtWordBoundary() {
        // gemerkt ist "ort1", im Text steht an der Stelle aber das längere "wort1"
        trail.remember(committed = "ort1", separator = " ", endPos = 9, payload = "x")
        assertNull(trail.takeAfterSeparator("Das wort1 ", cursor = 10, reachWords = 3))
    }

    @Test fun matchesAtStartOfField() {
        trail.remember(committed = "Wort1", separator = " ", endPos = 5, payload = "Wwrt1")
        assertEquals("Wwrt1", trail.takeAfterSeparator("Wort1 ", cursor = 6, reachWords = 3))
    }

    @Test fun truncatedTextIsNotMistakenForStartOfField() {
        rememberWort1()
        // nur das Textende geliefert, Zeichen vor dem Wort unbekannt -> keine Wortgrenze belegt
        assertNull(trail.takeAfterSeparator("wort1 ", cursor = 10, reachWords = 3))
    }

    @Test fun selectionDeletedUpToWordEndFindsCorrection() {
        rememberWort1()
        assertNull(trail.takeAtWordEnd("Das wort1 ", cursor = 10, reachWords = 3))
        assertEquals("wwrt1", trail.takeAtWordEnd("Das wort1", cursor = 9, reachWords = 3))
    }

    @Test fun commitWithoutSeparatorOnlyMatchesAtWordEnd() {
        trail.remember(committed = "wort1", separator = "", endPos = 9, payload = "wwrt1")
        assertNull(trail.takeAfterSeparator("Das wort1", cursor = 9, reachWords = 3))
        assertEquals("wwrt1", trail.takeAtWordEnd("Das wort1", cursor = 9, reachWords = 3))
    }

    @Test fun retypingAtSamePlaceReplacesOlderEntries() {
        rememberWort1()
        trail.remember(committed = "wort2", separator = " ", endPos = 15, payload = "wwrt2")
        // zurückgelöscht bis vor "wort1", dort neu getippt: "Das neues " -> alte Einträge ab Stelle 4 gelten nicht mehr
        trail.remember(committed = "neues", separator = " ", endPos = 9, payload = "neuse")
        assertNull(trail.takeAfterSeparator("Das neues wort2 ", cursor = 16, reachWords = 3))
        assertEquals("neuse", trail.takeAfterSeparator("Das neues ", cursor = 10, reachWords = 3))
    }

    @Test fun newestOfSeveralIsUsedFirst() {
        rememberWort1()
        trail.remember(committed = "wort2", separator = " ", endPos = 15, payload = "wwrt2")
        assertEquals("wwrt2", trail.takeAfterSeparator("Das wort1 wort2 ", cursor = 16, reachWords = 3))
        assertEquals("wwrt1", trail.takeAfterSeparator("Das wort1 ", cursor = 10, reachWords = 3))
    }

    @Test fun clearForgetsEverything() {
        rememberWort1()
        trail.clear()
        assertNull(trail.takeAfterSeparator("Das wort1 ", cursor = 10, reachWords = 3))
    }

    @Test fun correctionFurtherBackThanReachIsNotTaken() {
        rememberWort1()
        trail.remember(committed = "wort2", separator = " ", endPos = 15, payload = null)
        trail.remember(committed = "wort3", separator = " ", endPos = 21, payload = null)
        trail.remember(committed = "wort4", separator = " ", endPos = 27, payload = null)
        // "wort1" ist das viertletzte Wort -> außerhalb von 3, innerhalb von 4
        assertNull(trail.takeAfterSeparator("Das wort1 ", cursor = 10, reachWords = 3))
        assertEquals("wwrt1", trail.takeAfterSeparator("Das wort1 ", cursor = 10, reachWords = 4))
    }

    @Test fun thirdLastWordIsWithinReachThree() {
        rememberWort1()
        trail.remember(committed = "wort2", separator = " ", endPos = 15, payload = null)
        trail.remember(committed = "wort3", separator = " ", endPos = 21, payload = null)
        assertEquals("wwrt1", trail.takeAfterSeparator("Das wort1 ", cursor = 10, reachWords = 3))
    }

    @Test fun reachOneIsOnlyTheLastWord() {
        rememberWort1()
        trail.remember(committed = "wort2", separator = " ", endPos = 15, payload = null)
        assertNull(trail.takeAfterSeparator("Das wort1 ", cursor = 10, reachWords = 1))
    }

    @Test fun deletedAndRetypedWordCountsOnce() {
        rememberWort1()
        trail.remember(committed = "wort2", separator = " ", endPos = 15, payload = null)
        trail.remember(committed = "wort3", separator = " ", endPos = 21, payload = null)
        // "wort3" gelöscht und als "worte" neu getippt: weiterhin 2 Wörter hinter "wort1"
        trail.remember(committed = "worte", separator = " ", endPos = 21, payload = null)
        assertEquals("wwrt1", trail.takeAfterSeparator("Das wort1 ", cursor = 10, reachWords = 3))
    }

    @Test fun ordinaryWordIsNeverTaken() {
        trail.remember(committed = "wort1", separator = " ", endPos = 9, payload = null)
        assertNull(trail.takeAfterSeparator("Das wort1 ", cursor = 10, reachWords = 3))
    }

    @Test fun onlyLimitWordsAreKept() {
        // Text "ab ab ab ...": jedes Wort 2 Zeichen + Leerzeichen
        repeat(RevertTrail.LIMIT + 1) { i -> trail.remember(committed = "ab", separator = " ", endPos = 2 + 3 * i, payload = "t$i") }
        assertNull(trail.takeAfterSeparator("ab ", cursor = 3, reachWords = RevertTrail.LIMIT + 1))
        assertEquals("t1", trail.takeAfterSeparator("ab ab ", cursor = 6, reachWords = RevertTrail.LIMIT + 1))
    }
}
