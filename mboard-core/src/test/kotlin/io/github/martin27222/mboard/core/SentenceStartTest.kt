package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SentenceStartTest {
    private fun at(text: String, complete: Boolean = true): Boolean = SentenceStart.isAt(text, complete)

    @Test fun afterSentenceEndMarks() {
        assertTrue(at("Das war gut. hallo"))
        assertTrue(at("Wirklich? hallo"))
        assertTrue(at("Super! hal"))
        assertTrue(at("Er sagte „Ja.“ dann"))
        assertTrue(at("Ende.  \"hallo"))
    }

    @Test fun fieldStartAndNewLine() {
        assertTrue(at("hallo"))
        assertTrue(at("  hallo"))
        assertFalse(at("hallo", complete = false))
        assertTrue(at("Liebe Grüße\nmartin"))
    }

    @Test fun twoOrMoreDotsAreNoSentenceEnd() {
        assertFalse(at("naja.. hallo"))
        assertFalse(at("naja... hallo"))
        assertFalse(at("naja… hallo"))
    }

    @Test fun abbreviationsAndOrdinalsAreNoSentenceEnd() {
        assertFalse(at("das z.B. hier"))
        assertFalse(at("das z. B. hier"))
        assertFalse(at("am 3. mai"))
        assertFalse(at("das bzw. jenes"))
        assertFalse(at("bei M. xinner"))
    }

    @Test fun insideSentenceOrAttached() {
        assertFalse(at("das ist hallo"))
        assertFalse(at("Komma, hallo"))
        assertFalse(at("Ende.weiter"))
    }

    @Test fun wordAttachedToDigitsIsNoSentenceStart() {
        assertFalse(at("1x"))
        assertFalse(at("Gut. 3d"))
        assertTrue(at("abc123"))
        assertTrue(at("Gut. x1"))
    }
}
