package io.github.martin27222.mboard.core

import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Tipp-Ort: Abstand vom Fingerpunkt zur gemeinten Taste im Tippfehler-Faktor. */
class TouchTest {
    private val config = POINTS_CONFIG

    /** Ausschnitt einer Tastatur in Tasten-Einheiten: untere Reihe b n m nebeneinander, q weit weg. */
    private val keys: Map<Char, KeyPoint> = mapOf(
        'q' to KeyPoint(0.5, 0.5), 'a' to KeyPoint(0.5, 1.5), 's' to KeyPoint(1.5, 1.5), 'p' to KeyPoint(9.5, 0.5),
        'b' to KeyPoint(5.5, 2.5), 'n' to KeyPoint(6.5, 2.5), 'm' to KeyPoint(7.5, 2.5),
    )

    /** Fingerpunkt nur für das Zeichen an [index]. */
    private fun touchAt(index: Int, point: KeyPoint, length: Int): TouchInput =
        TouchInput(List(length) { if (it == index) point else null }, keys)

    private fun factor(typed: String, word: String, touch: TouchInput?, config: CoreConfig = this.config): Double =
        newCore().typos.weigh(typed, word, 1, touch, 0L, config).factor

    @Test fun withoutTouchEveryTypoCostsTheSame() {
        assertEquals(0.25, factor("kamn", "kann", touch = null), 1e-9)
    }

    // "m" getippt, Finger 0,4 Tasten links der m-Mitte -> 0,6 Tasten bis zur n-Mitte
    @Test fun fingerNearTheMeantKeyCostsLess() {
        assertEquals(0.25.pow(0.6), factor("kamn", "kann", touchAt(2, KeyPoint(7.1, 2.5), 4)), 1e-9)
    }

    @Test fun centreOfOwnKeyCostsLikeBefore() {
        assertEquals(0.25, factor("kamn", "kann", touchAt(2, KeyPoint(7.5, 2.5), 4)), 1e-9)
    }

    // q liegt 7 Tasten entfernt -> Obergrenze 2
    @Test fun farKeyIsCappedAtTwoTypos() {
        assertEquals(0.0625, factor("kamn", "kaqn", touchAt(2, KeyPoint(7.5, 2.5), 4)), 1e-9)
    }

    @Test fun unknownKeyOrPointOrSwitchedOffCostsLikeBefore() {
        assertEquals(0.25, factor("kamn", "kaän", touchAt(2, KeyPoint(7.1, 2.5), 4)), 1e-9)
        assertEquals(0.25, factor("kamn", "kann", touchAt(0, KeyPoint(7.1, 2.5), 4)), 1e-9)
        assertEquals(0.25, factor("kamn", "kann", touchAt(2, KeyPoint(7.1, 2.5), 4), POINTS_CONFIG.copy(touchEnabled = false)), 1e-9)
    }

    @Test fun missingLetterIgnoresTouch() {
        assertEquals(0.25, factor("kan", "kann", touchAt(2, KeyPoint(7.1, 2.5), 3)), 1e-9)
    }

    // "hsus": s getippt, Finger nah an a -> "haus" schlägt "hpus" bei gleichem Score
    @Test fun ownWordOnTheNeighbourKeyWins() {
        val core: MBoardCore = newCore(config = POINTS_CONFIG.copy(decisionLogEnabled = true))
        repeat(3) {
            core.type("hpus")
            core.type("haus")
        }
        val touch: TouchInput = touchAt(1, KeyPoint(1.1, 1.5), 4)
        assertEquals(Decision.Correct("haus"), core.decide(input("hsus", touch = touch)))
        core.decide(input("hsus", touch = touch)) { originalView() }
        core.commit("hsus", "haus")
        val text: String = DecisionLogText.details(core.decisionLog.snapshot().first()).joinToString("\n")
        assertTrue("(s statt a ×0,44 Finger 0,6 Tasten)" in text, text)
        assertTrue("(s statt p ×0,06 Finger 8,5 Tasten)" in text, text)
    }
}
