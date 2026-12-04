package io.github.martin27222.mboard.core

import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Stufe 3: Fehler-Tabelle, Vorschläge ohne Korrektur des Originals, Ersetzen durch ein drittes Wort. */
class TypoTest {
    private val config = POINTS_CONFIG
    private val core: MBoardCore = newCore()

    private fun evidence(edit: Edit, core: MBoardCore = this.core): Double = core.typos.evidence(edit, 0L, config.halfLifeDays)

    private fun edits(typed: String, meant: String): List<Edit> = Typos.align(typed, meant) { 1.0 }.edits

    // ---------------------------------------------------------------- Schritte erkennen

    @Test fun wrongLettersWithLetterBefore() {
        assertEquals(listOf(Edit.Replaced('m', 'n', 'ä'), Edit.Replaced('h', 'g', 'n')), edits("wortlämhe", "Wortlänge"))
    }

    @Test fun missingExtraAndSwappedLetters() {
        assertEquals(listOf(Edit.Omitted('z', 'c')), edits("kowalcyk", "Kowalczyk"))
        assertEquals(listOf(Edit.Extra('l', 'a')), edits("halllo", "hallo"))
        assertEquals(listOf(Edit.Swapped('c', 'h', 's')), edits("shcön", "schön"))
        assertEquals(listOf(Edit.Replaced('g', 'h', Typos.START)), edits("gallo", "hallo"))
    }

    @Test fun equalWordsHaveNoEdits() = assertTrue(edits("Hallo", "hallo").isEmpty())

    @Test fun onlyPlausibleTyposAreLearnable() {
        assertEquals(1, Typos.learnable("scjön", "schön", config).size)
        assertTrue(Typos.learnable("abc", "xyz", config).isEmpty())
        assertTrue(Typos.learnable("x12", "x13", config).isEmpty())
        assertTrue(Typos.learnable("scjön", "schön", POINTS_CONFIG.copy(typosEnabled = false)).isEmpty())
    }

    // ---------------------------------------------------------------- Lernen

    private val jForH = Edit.Replaced('j', 'h', 'c')

    @Test fun autoCorrectionConfirmsItsEdits() {
        core.commit("scjön", "schön")
        // 1 Punkt unter "j statt h" + 1 Punkt unter "j statt h nach c"
        assertEquals(2.0, evidence(jForH), 1e-9)
        assertEquals(1.0, evidence(Edit.Replaced('j', 'h', 'a')), 1e-9)
    }

    @Test fun revertedAutoCorrectionConfirmsNothing() {
        core.autoCorrectAndRevert("scjön", "schön")
        assertEquals(0.0, evidence(jForH), 1e-9)
    }

    @Test fun nothingIsLearnedWhenSwitchedOff() {
        val off: MBoardCore = newCore(config = POINTS_CONFIG.copy(typosEnabled = false))
        off.commit("scjön", "schön")
        assertEquals(0.0, evidence(jForH, off), 1e-9)
    }

    @Test fun confirmedEditCostsLess() {
        assertEquals(0.25, core.typos.factor(jForH, 0L, config), 1e-9)
        repeat(5) { core.commit("scjön", "schön") }
        // 10 Bestätigungen, Stärke 0,2 -> 0,25^(1/3)
        assertEquals(0.25.pow(1.0 / 3.0), core.typos.factor(jForH, 0L, config), 1e-9)
    }

    // Fertig-Kriterium Stufe 3: "wortlämhe" -> "Wortlänge"
    @Test fun ownWordWinsOnceItsTyposAreConfirmed() {
        repeat(3) { core.type("Wortlänge") }
        // 2 unbestätigte Tippfehler: 0,0625 × (1 + √3) = 0,17 < Mindestgewicht 0,5
        assertEquals(Decision.UseOriginal, core.decide(input("wortlämhe")))
        // je 4 Bestätigungen: 0,25^(1/1,8) = 0,46 je Schritt -> 0,21 × 2,73 = 0,59
        repeat(4) {
            core.commit("kamn", "kann")
            core.commit("sahte", "sagte")
        }
        assertEquals(Decision.Correct("Wortlänge"), core.decide(input("wortlämhe")))
    }

    // ---------------------------------------------------------------- Vorschläge, wenn das Original nicht korrigiert

    private val english: LanguageSource = dictionaries("en" to setOf("the", "is", "a", "very", "good", "then", "when"), "de" to setOf("dann"))

    private fun englishCore(): MBoardCore = newCore().also { core ->
        listOf("the", "is", "a", "very", "good").forEach { core.type(it, atSentenceStart = true, languages = english) }
    }

    @Test fun suggestionCorrectsOnceItsTypoIsConfirmed() {
        val core: MBoardCore = englishCore()
        val input: DecisionInput = input("thsn", original = null, suggestions = listOf("then"))
        assertEquals(Decision.UseOriginal, core.decide(input, english))
        repeat(3) { core.commit("whsn", "when") }
        // "s statt e nach h": 6 Bestätigungen -> 0,25^(1/2,2) = 0,53 ≥ 0,5
        assertEquals(Decision.Correct("then"), core.decide(input, english))
        assertEquals(Decision.UseOriginal, core.decide(input.copy(typedInDictionary = true), english))
    }

    // ---------------------------------------------------------------- Ersetzen durch ein drittes Wort

    private val oForI = Edit.Replaced('o', 'i', 'h')

    @Test fun deletedCorrectionReplacedBySimilarWordConfirmsThatTypo() {
        core.commit("hoer", "hör")
        core.onUnlearned("hör", 0L)
        core.type("hier")
        // 2 Punkte (von Hand berichtigt) unter beiden Schlüsseln
        assertEquals(4.0, evidence(oForI), 1e-9)
        assertEquals(0.0, evidence(Edit.Omitted('e', 'o')), 1e-9)
        assertEquals(2.0, core.words.scoreAt("hier", 0L, config.halfLifeDays), 1e-9)
        assertEquals(1L, core.stats.get(Stats.REVERTED))
    }

    @Test fun revertedCorrectionEditedToSimilarWordConfirmsThatTypo() {
        core.autoCorrectAndRevert("hoer", "hör")
        core.type("hier")
        assertEquals(4.0, evidence(oForI), 1e-9)
        assertEquals(1L, core.stats.get(Stats.REVERTED))
    }

    @Test fun unrelatedWordAfterDeletedCorrectionConfirmsNothing() {
        core.commit("hoer", "hör")
        core.onUnlearned("hör", 0L)
        core.type("auto")
        assertEquals(0, core.typos.size)
        assertEquals(1.0, core.words.scoreAt("auto", 0L, config.halfLifeDays), 1e-9)
        assertEquals(0L, core.stats.get(Stats.REVERTED))
    }

    @Test fun deletingTheThirdWordTakesItsTypoBack() {
        core.commit("hoer", "hör")
        core.onUnlearned("hör", 0L)
        core.type("hier")
        core.onUnlearned("hier", 0L)
        assertEquals(0.0, evidence(oForI), 1e-9)
    }

    @Test fun undoAndClearCoverTheTypoTable() {
        core.commit("scjön", "schön")
        core.undoLearningSince(0L, 0L)
        assertEquals(0, core.typos.size)
        core.commit("scjön", "schön")
        core.clearWords()
        assertEquals(0, core.typos.size)
    }
}
