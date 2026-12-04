package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Finger-Versatz: Rechnung (Anteil w, Stufen, Obergrenze) und Lernen aus bestätigten Wörtern. */
class FingerOffsetTest {
    private val config = POINTS_CONFIG

    /** Ausschnitt QWERTZ in Tasten-Einheiten: a s d nebeneinander, w schräg über a/s, k a n m für "kann"/"kamn". */
    private val keys: Map<Char, KeyPoint> = mapOf(
        'w' to KeyPoint(1.5, 0.5), 'e' to KeyPoint(2.5, 0.5), 't' to KeyPoint(4.5, 0.5),
        'a' to KeyPoint(1.0, 1.5), 's' to KeyPoint(2.0, 1.5), 'd' to KeyPoint(3.0, 1.5), 'h' to KeyPoint(6.0, 1.5), 'k' to KeyPoint(8.0, 1.5),
        'n' to KeyPoint(6.5, 2.5), 'm' to KeyPoint(7.5, 2.5),
    )

    private fun table(vararg samples: TapSample): FingerOffsets =
        FingerOffsets(emptyList(), MemoryPersistence().fingers).also { it.add(samples.toList(), config) }

    /** [count] Tipps auf [key] nach [prev], abwechselnd [dx] ± [spread] (Mittelwert [dx], Streuung [spread]). */
    private fun taps(prev: Char, key: Char, count: Int, dx: Double, spread: Double = 0.3): List<TapSample> =
        List(count) { i -> TapSample(FingerKey(Posture.PORTRAIT, prev, key), dx + if (i % 2 == 0) spread else -spread, 0.0) }

    @Test fun weightIsHalfAfterHalfTapsWithNormalSpread() {
        assertEquals(0.5, FingerMath.weight(n = 30.0, variance = 0.09, totalVariance = 0.09, halfTaps = 30.0), 1e-9)
        assertEquals(0.25, FingerMath.weight(n = 10.0, variance = 0.09, totalVariance = 0.09, halfTaps = 30.0), 1e-9)
        assertEquals(0.0, FingerMath.weight(n = 0.0, variance = 0.0, totalVariance = 0.09, halfTaps = 30.0), 1e-9)
    }

    // doppelte Streuung -> 4-fache Varianz -> mehr Tipps nötig (aufgefüllt mit 10 Tipps Gesamtstreuung: 120×0,36+10×0,09 / 130)
    @Test fun largerSpreadGivesSmallerWeight() {
        val calm: Double = FingerMath.weight(120.0, 0.09, 0.09, 30.0)
        val shaky: Double = FingerMath.weight(120.0, 0.36, 0.09, 30.0)
        assertEquals(0.8, calm, 1e-9)
        assertEquals(120.0 / (120.0 + 30.0 * (120.0 * 0.36 + 10.0 * 0.09) / 130.0 / 0.09), shaky, 1e-9)
        assertTrue(shaky < calm)
    }

    // Zahlen wie im abgestimmten Beispiel: Stufe 1 (s allein) 400, Stufe 2 (s nach a oder Nachbar w) 60, Stufe 3 (s nach a) 12; d ist kein Nachbar von a
    @Test fun stagesShrinkFromCoarseToFine() {
        val fingers: FingerOffsets = table(*(taps('d', 's', 340, 0.2) + taps('w', 's', 48, 0.3) + taps('a', 's', 12, 0.4)).toTypedArray())
        val estimate: OffsetEstimate = fingers.estimate(Posture.PORTRAIT, 'a', 's', keys, config)
        val n1 = 400.0
        val mean1: Double = (340 * 0.2 + 48 * 0.3 + 12 * 0.4) / n1
        val n2 = 60.0
        val n3 = 12.0
        assertEquals(listOf(n1, n2, n3), estimate.levels.map { it.n })
        val level1: Double = estimate.levels[0].offsetX
        assertTrue(level1 > 0.9 * mean1 && level1 < mean1)
        assertTrue(estimate.levels[2].offsetX > estimate.levels[1].offsetX) // a-Tipps liegen weiter rechts
        assertTrue(estimate.levels[2].weightX < 0.5) // nur 12 Tipps
        assertEquals(estimate.levels[2].offsetX, estimate.x, 1e-12)
    }

    @Test fun wordStartSkipsNeighbourStage() {
        val fingers: FingerOffsets = table(*taps(FingerOffsets.WORD_START, 's', 20, 0.2).toTypedArray())
        assertEquals(listOf(1, 3), fingers.estimate(Posture.PORTRAIT, FingerOffsets.WORD_START, 's', keys, config).levels.map { it.level })
    }

    @Test fun shiftIsCappedAtMaxShift() {
        val fingers: FingerOffsets = table(*taps('a', 's', 2000, 0.9, spread = 0.05).toTypedArray())
        val estimate: OffsetEstimate = fingers.estimate(Posture.PORTRAIT, 'a', 's', keys, config)
        assertTrue(estimate.capped)
        assertEquals(0.5, estimate.x, 1e-9)
    }

    @Test fun postureIsLearnedSeparately() {
        val fingers: FingerOffsets = table(*taps('a', 's', 100, 0.3).toTypedArray())
        assertEquals(0.0, fingers.estimate(Posture.LANDSCAPE, 'a', 's', keys, config).x, 1e-12)
    }

    @Test fun oldTapsFadeAboveMaxTapsPerKey() {
        val fingers = FingerOffsets(emptyList(), MemoryPersistence().fingers)
        val small: CoreConfig = config.copy(fingerMaxTapsPerKey = 100.0)
        fingers.add(taps('a', 's', 100, 0.0), small)
        fingers.add(taps('a', 's', 100, 0.4), small)
        assertEquals(100.0, fingers.taps(Posture.PORTRAIT), 1e-9)
        // 200 Tipps -> alle Summen × 0,5: Mittel (100×0 + 100×0,4) ÷ 200; ein weiterer Block würde die alten erneut halbieren
        assertEquals(0.2, fingers.estimate(Posture.PORTRAIT, null, 's', keys, config.copy(fingerHalfTaps = 0.0)).x, 1e-9)
    }

    @Test fun samplesUseMeantKeyAndPrevTypedKey() {
        // "kamn" getippt, "kann" gemeint: Finger auf m, nahe n
        val touch = TouchInput(
            points = listOf(KeyPoint(8.0, 1.5), KeyPoint(1.1, 1.5), KeyPoint(7.1, 2.5), KeyPoint(6.5, 2.5)),
            keys = keys,
            offsets = List(4) { OffsetEstimate.NONE },
        )
        val samples: List<TapSample> = FingerOffsets.samples("kamn", "kann", touch)
        assertEquals(4, samples.size)
        assertEquals(FingerKey(Posture.PORTRAIT, 'a', 'n'), samples[2].key)
        assertEquals(0.6, samples[2].dx, 1e-9)
        assertEquals(FingerKey(Posture.PORTRAIT, FingerOffsets.WORD_START, 'k'), samples[0].key)
    }

    @Test fun samplesUseRawPointBeforeOffset() {
        val touch = TouchInput(listOf(KeyPoint(2.0, 1.5)), keys, listOf(OffsetEstimate(0.2, 0.0, emptyList(), false)))
        assertEquals(0.2, FingerOffsets.samples("s", "s", touch).single().dx, 1e-9)
    }

    @Test fun unknownRawPointIsNotLearned() {
        assertTrue(FingerOffsets.samples("s", "s", TouchInput(listOf(KeyPoint(2.0, 1.5)), keys)).isEmpty())
    }

    // "teh" -> "the": Tipp auf e ist 3 Tasten von h entfernt -> kein Zielfehler, nicht lernen
    @Test fun farTapIsNotLearned() {
        val touch = TouchInput(listOf(KeyPoint(4.5, 0.5), KeyPoint(2.5, 0.5), KeyPoint(6.0, 1.5)), keys, List(3) { OffsetEstimate.NONE })
        assertEquals(listOf('t'), FingerOffsets.samples("teh", "the", touch).map { it.key.key })
    }

    private fun touchFor(word: String, dx: Double): TouchInput = TouchInput(
        word.map { c -> keys.getValue(c).let { KeyPoint(it.x + dx, it.y) } }, keys, List(word.length) { OffsetEstimate.NONE },
    )

    @Test fun verifiedWordIsLearnedAndUnlearnedWithIt() {
        val persistence = MemoryPersistence()
        val core: MBoardCore = newCore(persistence)
        core.onCommitted("sas", "sas", CommitKind.TYPED, false, null, { it == "sas" }, NO_LANGUAGES, context(), touchFor("sas", 0.1))
        assertEquals(3.0, core.fingers.taps(Posture.PORTRAIT), 1e-9)
        assertEquals(3, persistence.savedFingers.size) // s nach Wortanfang, a nach s, s nach a
        core.onUnlearned("sas", 0L)
        assertEquals(0.0, core.fingers.taps(Posture.PORTRAIT), 1e-9)
        assertTrue(persistence.savedFingers.isEmpty())
    }

    @Test fun unknownWordIsNotLearned() {
        val core: MBoardCore = newCore()
        core.onCommitted("sas", "sas", CommitKind.TYPED, false, null, { false }, NO_LANGUAGES, context(), touchFor("sas", 0.1))
        assertEquals(0.0, core.fingers.taps(Posture.PORTRAIT), 1e-9)
    }

    @Test fun confirmedCorrectionIsLearned() {
        val core: MBoardCore = newCore()
        val touch = TouchInput(
            listOf(KeyPoint(8.0, 1.5), KeyPoint(1.0, 1.5), KeyPoint(7.1, 2.5), KeyPoint(6.5, 2.5)), keys, List(4) { OffsetEstimate.NONE },
        )
        core.onCommitted("kamn", "kann", CommitKind.DECIDED, false, null, { false }, NO_LANGUAGES, context(), touch)
        val n: OffsetEstimate = core.fingers.estimate(Posture.PORTRAIT, 'a', 'n', keys, config.copy(fingerHalfTaps = 0.0))
        assertEquals(0.6, n.levels.last().meanX, 1e-9)
    }

    @Test fun privateFieldIsNotLearned() {
        val core: MBoardCore = newCore()
        core.onCommitted("sas", "sas", CommitKind.TYPED, false, null, { true }, NO_LANGUAGES, context(fieldBlocksLearning = true), touchFor("sas", 0.1))
        assertEquals(0.0, core.fingers.taps(Posture.PORTRAIT), 1e-9)
    }

    @Test fun learnedOffsetSurvivesRestart() {
        val persistence = MemoryPersistence()
        newCore(persistence).onCommitted("sas", "sas", CommitKind.TYPED, false, null, { true }, NO_LANGUAGES, context(), touchFor("sas", 0.1))
        val restarted = MBoardCore(persistence.state(), MemoryPersistence(), config)
        assertEquals(3.0, restarted.fingers.taps(Posture.PORTRAIT), 1e-9)
    }

    @Test fun switchedOffGivesNoOffsetButStillLearns() {
        val core: MBoardCore = newCore(config = config.copy(fingerOffsetEnabled = false))
        repeat(50) { core.onCommitted("sas", "sas", CommitKind.TYPED, false, null, { true }, NO_LANGUAGES, context(), touchFor("sas", 0.2)) }
        assertEquals(OffsetEstimate.NONE, core.fingerOffset(Posture.PORTRAIT, 'a', 's', keys))
        assertEquals(150.0, core.fingers.taps(Posture.PORTRAIT), 1e-9)
    }

    @Test fun neighboursIncludeDiagonalKeys() {
        assertEquals(setOf('a', 's', 'w'), FingerOffsets.neighboursOf('a', keys, 1.2))
        assertNull(FingerOffsets.neighboursOf(FingerOffsets.WORD_START, keys, 1.2))
    }

    @Test fun summaryListsPrevKeysWithEffectiveOffset() {
        val fingers: FingerOffsets = table(*(taps('d', 's', 40, 0.2) + taps('a', 's', 12, 0.4)).toTypedArray())
        val summary: FingerKeySummary = fingers.summary(Posture.PORTRAIT, keys, config).single()
        assertEquals(listOf('d', 'a'), summary.prevs.map { it.prev })
        val a: FingerPrevSummary = summary.prevs[1]
        assertEquals(0.4, a.meanX, 1e-9)
        assertEquals(fingers.estimate(Posture.PORTRAIT, 'a', 's', keys, config), a.offset)
        assertEquals("nach a  12 Tipps  Mittel +0,40|+0,00  wirkt ${String.format(java.util.Locale.GERMANY, "%+.2f", a.offset.x)}|+0,00", DecisionLogText.fingerPrev(a))
    }
}
