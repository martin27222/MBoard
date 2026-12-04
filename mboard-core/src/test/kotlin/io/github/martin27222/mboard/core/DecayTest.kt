package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DecayTest {
    @Test fun halfAfterHalfLife() {
        assertEquals(0.5, Decay.factor(90 * DAY_MS, 90.0), 1e-9)
        assertEquals(0.25, Decay.factor(180 * DAY_MS, 90.0), 1e-9)
    }

    @Test fun noDecayAtZeroOrNegativeAge() {
        assertEquals(1.0, Decay.factor(0, 90.0), 1e-9)
        assertEquals(1.0, Decay.factor(-5 * DAY_MS, 90.0), 1e-9)
    }

    // 2,0 · 0,5^(t/90) ≥ 1,5 ⇒ t ≤ 37
    @Test fun specExampleProtectedDays() {
        val days: Double = Decay.daysAbove(2.0, 1.5, 90.0)
        assertTrue(days > 37.0 && days < 38.0, "days=$days")
        assertEquals(0.0, Decay.daysAbove(1.0, 1.5, 90.0), 1e-9)
    }
}
