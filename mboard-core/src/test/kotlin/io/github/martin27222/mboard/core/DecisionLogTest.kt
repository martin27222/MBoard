package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DecisionLogTest {
    private val core: MBoardCore = newCore(config = POINTS_CONFIG.copy(decisionLogEnabled = true))

    /** Tippt [typed] (letzte Entscheidung je Tastendruck) und übernimmt [committed]. */
    private fun typeAndCommit(typed: String, committed: String, original: String? = null, context: LearnContext = context()) {
        core.decide(input(typed, original = original)) { originalView(original ?: typed, hasCorrection = original != null) }
        core.commit(typed, committed, context = context)
    }

    @Test fun commitCreatesEntryWithReasonAndWeights() {
        typeAndCommit("peinzipiell", "prinzipiell", original = "prinzipiell")
        val entry: LogEntry = core.decisionLog.snapshot().single()
        assertEquals("peinzipiell", entry.input.typed)
        assertEquals("prinzipiell", entry.committed)
        assertEquals(DecisionReason.ORIGINAL_WINS, entry.report.reason)
        assertEquals(0.25, entry.report.candidates.single().weight, 1e-9)
        assertEquals("prinzipiell", entry.original.suggestions.single().word)
    }

    @Test fun lastDecisionForSameTypedWordCounts() {
        core.decide(input("pei")) { originalView() }
        core.decide(input("peinzipiell", original = "prinzipiell")) { originalView("prinzipiell", hasCorrection = true) }
        core.commit("peinzipiell", "prinzipiell")
        assertEquals("peinzipiell", core.decisionLog.snapshot().single().input.typed)
    }

    @Test fun commitWithoutMatchingDecisionCreatesNoEntry() {
        core.decide(input("hallo")) { originalView() }
        core.commit("welt", "welt")
        assertTrue(core.decisionLog.snapshot().isEmpty())
    }

    @Test fun keepsOnlyNewestEntries() {
        val limit: Int = core.config.decisionLogWords
        assertEquals(50, limit) // Vorgabe Martin
        (1..limit + 5).forEach { typeAndCommit("wort$it", "wort$it") }
        val entries: List<LogEntry> = core.decisionLog.snapshot()
        assertEquals(limit, entries.size)
        assertEquals("wort${limit + 5}", entries.first().committed)
    }

    @Test fun lengthIsConfigurableAndShorteningTrimsAtOnce() {
        core.config = POINTS_CONFIG.copy(decisionLogEnabled = true, decisionLogWords = CoreConfig.MAX_DECISION_LOG_WORDS)
        (1..60).forEach { typeAndCommit("wort$it", "wort$it") }
        assertEquals(60, core.decisionLog.snapshot().size)
        core.config = POINTS_CONFIG.copy(decisionLogEnabled = true, decisionLogWords = 3)
        assertEquals(listOf("wort60", "wort59", "wort58"), core.decisionLog.snapshot().map { it.committed })
    }

    @Test fun privateFieldAndNoLearnAppAreNotRecorded() {
        typeAndCommit("geheim", "geheim", context = context(privateField = true))
        typeAndCommit("geheim", "geheim", context = context(appMode = AppMode.NO_LEARN))
        assertTrue(core.decisionLog.snapshot().isEmpty())
    }

    @Test fun switchedOffRecordsNothingAndSwitchingOffClears() {
        typeAndCommit("hallo", "hallo")
        core.config = POINTS_CONFIG.copy(decisionLogEnabled = false)
        assertTrue(core.decisionLog.snapshot().isEmpty())
        var originalRead = false
        core.decide(input("hallo")) { originalRead = true; originalView() }
        core.commit("hallo", "hallo")
        assertTrue(core.decisionLog.snapshot().isEmpty())
        assertEquals(false, originalRead)
    }

    @Test fun fieldChangeDropsOpenDecision() {
        core.decide(input("hallo")) { originalView() }
        core.onFieldChanged()
        core.commit("hallo", "hallo")
        assertTrue(core.decisionLog.snapshot().isEmpty())
    }

    // Ähnliche eigene Wörter zeigen den Stand zur Entscheidung, nicht den nach dem Lernen des Getippten
    @Test fun similarOwnWordsShowRejectedWithReason() {
        core.type("prinzipiell")
        typeAndCommit("peinzipiell", "peinzipiell")
        val entry: LogEntry = core.decisionLog.snapshot().single()
        assertEquals(OwnCandidateBlock.NONE, entry.ownBlock)
        val own: OwnWord = entry.similarOwn.single()
        assertEquals("prinzipiell", own.word)
        assertEquals(OwnStatus.SCORE_TOO_LOW, own.status)
    }

    @Test fun textNamesDecisionReasonAndOwnStatus() {
        core.type("prinzipiell")
        typeAndCommit("peinzipiell", "peinzipiell")
        val text: String = DecisionLogText.all(core.decisionLog.snapshot()) { "12:00:00" }
        assertTrue(text.startsWith("12:00:00  peinzipiell → peinzipiell"), text)
        assertTrue(text.contains("Original entscheidet – kein Kandidat"), text)
        assertTrue(text.contains("prinzipiell  Abstand 1 ×0,2500 (e statt r ×0,25)  Score 1,00 ×1,00 (Profil ohne)  Paar 0,00  Sprache ×1,00  Gewicht 0,5000 → Score unter Mindest-Score"), text)
    }

    @Test fun entryTextMatchesAllForSingleEntry() {
        typeAndCommit("peinzipiell", "peinzipiell")
        val entries: List<LogEntry> = core.decisionLog.snapshot()
        assertEquals(1, entries.size)
        assertEquals(DecisionLogText.all(entries) { "12:00:00" }, DecisionLogText.entryText(entries.single(), "12:00:00"))
    }

    @Test fun entryShowsLanguageSharesPrevWordAndPairScore() {
        val languages: LanguageSource = dictionaries("de" to setOf("die", "wir"), "en" to setOf("the"))
        core.type("wir", languages = languages)
        core.type("the", prev = "wir", languages = languages)
        core.decide(input("the", original = "die", prev = "wir"), languages) { originalView("die", hasCorrection = true) }
        core.commit("the", "the", prev = "wir")
        val entry: LogEntry = core.decisionLog.snapshot().first()
        assertEquals(DecisionReason.TYPED_WINS, entry.report.reason)
        assertEquals(setOf("en"), entry.typedLanguages)
        val text: String = DecisionLogText.details(entry).joinToString("\n")
        // neuestes Wort englisch (1), davor deutsch (0,7) -> en 59 %, de 41 %; "the" wurde nach einem deutschen Wort gelernt -> Profil de 87,5 / en 12,5
        // Überlappung: Profil 0,41 + 0,125 = 0,54 | Wörterbuch en (en 87,5 / de 12,5): 0,59 + 0,125 = 0,71 | de: 0,54
        assertTrue(text.contains("Sprache: en 59 %, de 41 % | Getipptes: en | Wort davor: „wir“"), text)
        assertTrue(text.contains("the [getippt]  Abstand 0 ×1,0000  Score 1,00 ×0,54 (Profil de 88 %, en 13 %)  Paar 1,00  Sprache en ×0,71  Gewicht 2,2500"), text)
        assertTrue(text.contains("die [Original Platz 1]  Abstand 2 ×0,0625 (t statt d ×0,25, h statt i ×0,25)  Score 0,00 ×1,00 (Profil ohne)  Paar 0,00  Sprache de ×0,54  Gewicht 0,0335"), text)
    }

    @Test fun entryShowsFingerOffsetPerLetter() {
        val keys: Map<Char, KeyPoint> = mapOf('a' to KeyPoint(1.0, 1.5), 's' to KeyPoint(2.0, 1.5))
        val level = OffsetLevel(3, 12.0, 0.4, 0.0, 0.57, 0.0, 0.35, -0.1)
        val touch = TouchInput(
            listOf(KeyPoint(1.0, 1.5), KeyPoint(2.0, 1.5)), keys, listOf(OffsetEstimate.NONE, OffsetEstimate(0.35, -0.1, listOf(level), capped = false)),
        )
        core.decide(input("as", touch = touch), NO_LANGUAGES) { originalView() }
        core.commit("as", "as")
        val text: String = DecisionLogText.details(core.decisionLog.snapshot().first()).joinToString("\n")
        assertTrue(text.contains("Finger-Versatz (Tasten, x|y):"), text)
        assertTrue(text.contains("  s nach a: roh 2,35|1,40 − Versatz +0,35|-0,10 → 2,00|1,50  (S3 n 12 w 0,57|0,00)"), text)
        assertTrue(!text.contains("  a Wortanfang"), text) // ohne Versatz keine Zeile
    }
}
