// Fehlentscheidungen vom Gerät (Protokolle Martin 2026-12-04, Release ohne PR 39/40 und Release .109) als Regressionstests des Wahrscheinlichkeitsmodells.
// WHY eigene Datei: Werte (N ≈ 6.600 eigene Punkte, Anteile im Wörterbuch) stammen aus den Protokollen, nicht aus dem Nachbau wie in ProbabilityTest.
// Häufigkeitswerte f so gewählt, dass Anteil = 3 % × 1,07^(f − 216) den Protokoll-Anteil trifft (Anker "der" f 216).
package io.github.martin27222.mboard.core

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class DeviceCasesTest {
    private val config: CoreConfig = CoreConfig()

    private val dicts: LanguageSource = frequencies(
        "de" to mapOf(
            "der" to 216,
            // vertippe 2,3e-8, vertippen 4,3e-8, vertippt 3,7e-7
            "vertippe" to 8, "vertippen" to 17, "vertippt" to 49,
            // muss 0,19 %, nicht ≈ 0,6 %
            "muss" to 175, "nicht" to 192,
            // war 0,48 %, wäre 0,089 %, Ware 0,004 %
            "war" to 189, "wäre" to 164, "Ware" to 118, "richtig" to 160,
            // leben 0,020 %, Leben 0,060 %
            "leben" to 142, "Leben" to 158,
            // Weiterschauen 1,6e-8; klein steht es nicht im Wörterbuch
            "Weiterschauen" to 2,
            // bearbeiten 9,0e-6
            "bearbeiten" to 96, "Bearbeiten" to 96,
            "Tastatur" to 110, "Wahl" to 130,
            // Protokolle 12:39–12:42: hoffentlich 0,0049 %, funktionieren 0,0048 %, großen 0,037 %, Größen 0,0014 %
            "hoffentlich" to 121, "funktionieren" to 121, "großen" to 151, "Größen" to 103, "jetzt" to 170, "ohne" to 175, "gut" to 170,
        ),
    )

    private val language = LanguageContext(LanguageShares(mapOf("de" to 0.92, "en" to 0.08)), dicts.frequenciesOf, dicts.ngramFrequenciesOf)

    /** QWERTZ-Tastenmitten wie in ProbabilityTest. */
    private val qwertz: Map<Char, KeyPoint> = listOf("qwertzuiopü" to 0.5, "asdfghjklöä" to 0.75, "yxcvbnm" to 1.25)
        .flatMapIndexed { row, (letters, start) -> letters.mapIndexed { i, c -> c to KeyPoint(start + i, row + 0.5) } }
        .toMap()

    /** Kern mit N = 6.600 eigenen Punkten wie auf dem Gerät; [own] ist darin enthalten. */
    private fun deviceCore(own: Map<String, Double>): MBoardCore {
        val core: MBoardCore = newCore(config = config)
        // WHY Füllwort ohne ähnliche Wörter: macht N realistisch, ohne Kandidat zu sein
        core.words.add("qqqqqqqq", 6_600.0 - own.values.sum(), 0L, config.halfLifeDays, emptyMap())
        own.forEach { (word, points) -> core.words.add(word, points, 0L, config.halfLifeDays, emptyMap()) }
        return core
    }

    private fun MBoardCore.explain(
        typed: String,
        vararg suggestions: String,
        prev: String? = null,
        touch: TouchInput? = null,
        cfg: CoreConfig = config,
    ): Decision {
        val input: DecisionInput = input(typed, suggestions = suggestions.toList(), prev = prev, touch = touch)
        return Scoring.explain(input, scoringData(language), cfg, isIntendedRetype = false).decision
    }

    @Test fun rareInflectionStaysWhenOwnFamilyIsKnown() {
        // "vertippe" (gültig, selten) gegen eigenes "vertippen" (1 Buchstabe fehlt) und "Vertipper" (+ Groß/klein): Familie schützt das Getippte
        val core: MBoardCore = deviceCore(mapOf("vertippen" to 0.53, "vertippt" to 0.77, "Vertipper" to 1.71, "tippe" to 2.57, "getippt" to 4.72))
        assertEquals(Decision.KeepTyped, core.explain("vertippe", "vertippen", "vertippt"))
        // ohne Familie: "vertippen" wiegt etwa 8-mal so viel wie das Getippte
        val noFamily: CoreConfig = config.copy(probability = config.probability.copy(familyFactor = 0.0))
        assertEquals(Decision.Correct("vertippen"), core.explain("vertippe", "vertippen", "vertippt", cfg = noFamily))
    }

    @Test fun missingSpaceWithTypoInSecondWordIsSplit() {
        // Original bot "muss nicht" nicht an (Leerzeichen fehlt + t fehlt)
        val core: MBoardCore = deviceCore(mapOf("muss" to 11.82, "nicht" to 30.0))
        // ohne eigenes Wortpaar keine Trennung (sonst würde jede unbekannte Zusammensetzung getrennt)
        assertEquals(Decision.KeepTyped, core.explain("mussnich", "müssen", "musst"))
        core.pairs.add("muss", "nicht", 1.0, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("muss nicht"), core.explain("mussnich", "müssen", "musst"))
    }

    @Test fun unknownCompoundIsNotSplitIntoItsKnownParts() {
        // "Tastaturlayout" steht in keinem Wörterbuch; beide Teile sind bekannt, wurden aber nie als zwei Wörter hintereinander getippt
        val core: MBoardCore = deviceCore(mapOf("Layout" to 4.0, "Modell" to 5.0))
        assertEquals(Decision.KeepTyped, core.explain("Tastaturlayout"))
        // auch nicht mit Tippfehler-Abstand im rechten Teil (Mehrzahl)
        assertEquals(Decision.KeepTyped, core.explain("Wahlmodelle"))
    }

    @Test fun warwStaysWarUntilPairRichtigWaereIsLearned() {
        // Erwartung Martin: "wäre".  Ohne Satzzusammenhang ist "war" (w zu viel) rund 300-mal wahrscheinlicher als "wäre" (2 Fehler)
        val core: MBoardCore = deviceCore(mapOf("war" to 7.57, "wäre" to 18.04, "was" to 67.88))
        assertEquals(Decision.Correct("war"), core.explain("warw", "wäre", "Ware", "war", prev = "richtig"))
        // nach 3 eigenen Paaren "richtig wäre" gewinnt "wäre"
        core.pairs.add("richtig", "wäre", 3.0, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("wäre"), core.explain("warw", "wäre", "Ware", "war", prev = "richtig"))
    }

    @Test fun lowercaseValidWordIsNotCapitalized() {
        val core: MBoardCore = deviceCore(mapOf("Leben" to 0.91, "eben" to 6.84))
        assertEquals(Decision.KeepTyped, core.explain("leben", "Leben", "lieben"))
    }

    @Test fun lowercaseVerbOnlyKnownAsNounNeedsCaseRateBelowThreshold() {
        // Erwartung Martin: "weiterschauen" bleibt.  Mit Quote 0,08 (Vorgabe Martin) wiegt "Weiterschauen" noch ≈ 3,8-mal so viel wie U -> korrigiert
        val core: MBoardCore = deviceCore(emptyMap())
        assertEquals(Decision.Correct("Weiterschauen"), core.explain("weiterschauen", "Weiterschauen"))
        val low: CoreConfig = config.copy(probability = config.probability.copy(caseChanged = 0.02))
        assertEquals(Decision.KeepTyped, core.explain("weiterschauen", "Weiterschauen", cfg = low))
    }

    @Test fun twoNeighbourTyposOnKeyBordersAreCorrected() {
        // "bearbwiren": w und r lagen je auf der Grenze zu e und t (Protokoll: Finger 0,5 Tasten daneben)
        val points: List<KeyPoint?> = "bearbwiren".mapIndexed { i, _ ->
            when (i) {
                5 -> KeyPoint(2.0, 0.5) // zwischen w (1,5) und e (2,5)
                7 -> KeyPoint(4.0, 0.5) // zwischen r (3,5) und t (4,5)
                else -> null
            }
        }
        val core: MBoardCore = deviceCore(emptyMap())
        assertEquals(Decision.Correct("bearbeiten"), core.explain("bearbwiren", "bearbeiten", "Bearbeiten", touch = TouchInput(points, qwertz)))
        // ohne Fingerpunkte: 2 Nachbartasten-Fehler auf Startquote liegen unter U
        assertEquals(Decision.KeepTyped, core.explain("bearbwiren", "bearbeiten", "Bearbeiten", touch = TouchInput(points.map { null }, qwertz)))
    }

    /**
     * Zähler "gemeint" wie auf dem Gerät (N ≈ 6.900 Wörter ≈ 40.000 Buchstaben), Fehler-Tabelle ohne "zu viel":
     * die gelernte Quote "d zu viel" fällt dann auf ≈ 0,001 % (Protokoll 0,000935 %).
     */
    private fun MBoardCore.typedManyLetters() {
        val text: List<String> = "das ist jetzt aber wirklich gut und ohne fehler geschrieben wenn man sich hoffentlich nicht vertippt".split(' ')
        val letters: Int = text.sumOf { it.length }
        text.forEach { meant.add(it, 40_000.0 / letters, 0L, config.halfLifeDays) }
    }

    @Test fun longWordWithExtraLetterAndSwapIsCorrectedDespiteLowLearnedRates() {
        // Gerät 12:39:21: "hoffdentlcih" blieb ("d zu viel" gelernt 0,000935 %, "ic vertauscht" 0,0269 %)
        val core: MBoardCore = deviceCore(emptyMap())
        core.typedManyLetters()
        core.pairs.add("jetzt", "noch", 10.94, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("hoffentlich"), core.explain("hoffdentlcih", "hoffentlich", "h öffentlich", prev = "jetzt"))
        // ohne Untergrenze: wie auf dem Gerät
        val noFloor: CoreConfig = config.copy(probability = config.probability.copy(learnedRateFloor = 0.0))
        assertEquals(Decision.KeepTyped, core.explain("hoffdentlcih", "hoffentlich", "h öffentlich", prev = "jetzt", cfg = noFloor))
    }

    @Test fun missingLetterPlusExtraNeighbourIsCorrected() {
        // Gerät 12:42:46: "funtjionieren" blieb ("k fehlt" + "j zu viel" 0,000348 %)
        val core: MBoardCore = deviceCore(mapOf("funktionieren" to 0.98, "funfkioniert" to 0.98, "funktioniert" to 6.93))
        core.typedManyLetters()
        core.pairs.add("gut", "so", 16.94, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("funktionieren"), core.explain("funtjionieren", "funktionieren", "Funktionären", prev = "gut"))
        val noFloor: CoreConfig = config.copy(probability = config.probability.copy(learnedRateFloor = 0.0))
        assertEquals(Decision.KeepTyped, core.explain("funtjionieren", "funktionieren", "Funktionären", prev = "gut", cfg = noFloor))
    }

    @Test fun ssForSharpSIsOneStepAndBeatsLearnedTypo() {
        // Gerät 12:41:49: "grossen" -> "hrossen" (eigener, gelernter Tippfehler); "ss statt ß" kostete 2 Schritte
        val core: MBoardCore = deviceCore(mapOf("hrossen" to 0.98, "grosser" to 1.84, "grosse" to 0.57, "gross" to 5.0, "Größen" to 0.98))
        core.typedManyLetters()
        core.pairs.add("ohne", "dass", 1.99, 0L, config.halfLifeDays)
        assertEquals(Decision.Correct("großen"), core.explain("grossen", "Größen", "frissen", "großen", prev = "ohne"))
    }

    @Test fun transcriptionIsOneStepOnlyForProbabilityModel() {
        val edits: List<Edit> = Typos.align("grossen", "großen", transcriptions = true) { 1.0 }.edits
        assertEquals(listOf<Edit>(Edit.Transcribed("ss", 'ß', 'o')), edits)
        assertEquals(2, Typos.align("grossen", "großen") { 1.0 }.edits.size)
        assertEquals(listOf<Edit>(Edit.Transcribed("ue", 'ü', 'f')), Typos.align("fuer", "für", transcriptions = true) { 1.0 }.edits)
    }

    @Test fun transcriptionReadsTheKeyThatLearningWrites() {
        // Gelernt wird ohne Umschreibung (2 Schritte); einer davon muss der Schlüssel sein, den das Wahrscheinlichkeitsmodell liest
        listOf("grossen" to "großen", "maedchen" to "Mädchen", "schoener" to "schöner", "fuehren" to "führen").forEach { (typed, meant) ->
            val read: Edit = Typos.align(typed, meant, transcriptions = true) { 1.0 }.edits.single()
            val written: List<Edit> = Typos.learnable(typed, meant, config)
            assertTrue(read.contextKey in written.map { it.contextKey }, "$typed: ${read.contextKey} not in ${written.map { it.contextKey }}")
        }
    }

    @Test fun learnedTranscriptionRaisesItsRate() {
        // 5-mal "maedchen" -> "Mädchen" von Hand korrigiert: "ae statt ä" wird wahrscheinlicher als die Startquote
        val core: MBoardCore = deviceCore(emptyMap())
        fun rate(): Double {
            val report: DecisionReport = Scoring.explain(input("maedchen", suggestions = listOf("Mädchen")), core.scoringData(language), config, isIntendedRetype = false)
            val details: ModelDetails = report.details
            return if (details is ModelDetails.Probability) details.details.candidates.single().typo.factor else error("not the probability model")
        }
        val before: Double = rate()
        core.typos.add(Typos.learnable("maedchen", "Mädchen", config), 5.0, 0L, config.halfLifeDays)
        assertTrue(rate() > 2 * before, "before $before, after ${rate()}")
    }

    @Test fun familyMeansSameStemWithShortEndings() {
        assertTrue(WordForms.sameFamily("vertippe", "Vertipper", minStem = 4, maxEnding = 2))
        assertTrue(WordForms.sameFamily("vertippe", "vertippt", minStem = 4, maxEnding = 2))
        assertFalse(WordForms.sameFamily("die", "dies", minStem = 4, maxEnding = 2))
        assertFalse(WordForms.sameFamily("leben", "Leben", minStem = 4, maxEnding = 2))
        assertFalse(WordForms.sameFamily("vertippe", "getippt", minStem = 4, maxEnding = 2))
    }
}
