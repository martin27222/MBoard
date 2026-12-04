package io.github.martin27222.mboard.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LanguageTest {
    // WHY 0,2 statt Vorgabe 0,125: prüft die Mechanik der Untergrenze, runde Zahlen sind leichter nachzurechnen
    private val config = POINTS_CONFIG.copy(languageFloor = 0.2)
    private val de: Set<String> = setOf("de")
    private val en: Set<String> = setOf("en")
    private val es: Set<String> = setOf("es")

    private fun shares(observations: List<Set<String>>, available: Set<String>, config: CoreConfig = this.config): Map<String, Double> =
        LanguageVector.of(observations, available, config).shares

    private fun assertShares(expected: Map<String, Double>, actual: Map<String, Double>) {
        assertEquals(expected.keys, actual.keys)
        expected.forEach { (language, share) -> assertEquals(share, actual.getValue(language), 1e-9, language) }
        assertEquals(1.0, actual.values.sum(), 1e-9)
    }

    // ---------------------------------------------------------------- Sprach-Vektor

    @Test fun withoutWordsAllLanguagesAreEqual() {
        assertShares(mapOf("de" to 0.5, "en" to 0.5), shares(emptyList(), setOf("de", "en")))
    }

    @Test fun germanSentenceKeepsEnglishAtFloor() {
        assertShares(mapOf("de" to 0.8, "en" to 0.2), shares(List(5) { de }, setOf("de", "en")))
    }

    @Test fun newestWordCountsMost() {
        // en 1 | de 0,7 + 0,49 + 0,343 + 0,2401 = 1,7731
        val result: Map<String, Double> = shares(listOf(en, de, de, de, de), setOf("de", "en"))
        assertEquals(1.0 / 2.7731, result.getValue("en"), 1e-9)
    }

    @Test fun wordCountsForEveryLanguageItIsIn() {
        assertShares(mapOf("de" to 0.5, "en" to 0.5), shares(listOf(setOf("de", "en")), setOf("de", "en")))
    }

    @Test fun onlyWindowCounts() {
        assertShares(mapOf("de" to 0.8, "en" to 0.2), shares(List(5) { de } + List(5) { en }, setOf("de", "en")))
    }

    @Test fun spanishHasNoFloor() {
        assertShares(mapOf("de" to 1.0, "es" to 0.0), shares(List(5) { de }, setOf("de", "es")))
    }

    @Test fun floorHoldsForBothWhenThirdLanguageDominates() {
        assertShares(mapOf("de" to 0.2, "en" to 0.2, "es" to 0.6), shares(List(5) { es }, setOf("de", "en", "es")))
    }

    // Anheben von Englisch drückt Deutsch (0,22 × 0,8) unter die Untergrenze -> zweite Runde
    @Test fun floorIsReappliedWhenScalingPushesSecondLanguageBelow() {
        val result: Map<String, Double> = shares(listOf(es, es, es, de, es), setOf("de", "en", "es"))
        assertShares(mapOf("de" to 0.2, "en" to 0.2, "es" to 0.6), result)
    }

    @Test fun languagesNotLoadedAreIgnored() {
        assertShares(mapOf("de" to 1.0), shares(listOf(en, de), setOf("de")))
    }

    @Test fun noLanguageLoadedGivesNoShares() {
        assertEquals(LanguageShares.NONE, LanguageVector.of(listOf(de), emptySet(), config))
    }

    // ---------------------------------------------------------------- Sprach-Faktor

    // Beispiele Martin: gleiche Verteilung = 1, egal welche Sprache führt
    @Test fun overlapIsOneForSameDistribution() {
        assertEquals(1.0, LanguageShares(mapOf("de" to 0.8, "en" to 0.2)).overlap(mapOf("de" to 0.8, "en" to 0.2), 1.0), 1e-9)
        assertEquals(1.0, LanguageShares(mapOf("de" to 0.2, "en" to 0.2, "es" to 0.6)).overlap(mapOf("de" to 0.2, "en" to 0.2, "es" to 0.6), 1.0), 1e-9)
        assertEquals(0.8, LanguageShares(mapOf("de" to 0.8, "en" to 0.2)).overlap(mapOf("de" to 1.0), 1.0), 1e-9)
        assertEquals(0.7, LanguageShares(mapOf("de" to 0.5, "en" to 0.5)).overlap(mapOf("de" to 0.8, "en" to 0.2), 1.0), 1e-9)
        assertEquals(0.0, LanguageShares(mapOf("de" to 0.0, "es" to 1.0)).overlap(mapOf("de" to 1.0), 1.0), 1e-9)
    }

    @Test fun overlapWithoutProfileOrSharesIsOne() {
        assertEquals(1.0, LanguageShares(mapOf("de" to 0.2, "en" to 0.8)).overlap(emptyMap(), 1.0), 1e-9)
        assertEquals(1.0, LanguageShares.NONE.overlap(mapOf("de" to 1.0), 1.0), 1e-9)
    }

    @Test fun overlapIsRaisedToStrength() {
        val english = LanguageShares(mapOf("de" to 0.125, "en" to 0.875))
        assertEquals(0.0625, english.overlap(mapOf("de" to 0.875, "en" to 0.125), 2.0), 1e-9)
        assertEquals(1.0, english.overlap(mapOf("de" to 0.875, "en" to 0.125), 0.0), 1e-9) // Stärke 0 = Sprache wirkt nicht
    }

    // Grundwert: Wörterbuch-Wort hat das Profil eines rein einsprachigen Satzes (Vorgabe Untergrenze 0,125)
    @Test fun dictionaryFactorComparesWithTypicalSentence() {
        val defaults = POINTS_CONFIG
        val available: Set<String> = setOf("de", "en", "es")
        val german = LanguageContext(LanguageVector.of(List(5) { de }, available, defaults), { emptyMap() }, LanguageContext.NO_NGRAMS)
        assertEquals(1.0, german.factor(de, defaults), 1e-9)
        assertEquals(0.25, german.factor(en, defaults), 1e-9)
        assertEquals(1.0, german.factor(setOf("de", "en"), defaults), 1e-9) // beste Sprache zählt
        assertEquals(1.0, german.factor(emptySet(), defaults), 1e-9) // sprachneutral (Namen)
        val spanish = LanguageContext(LanguageVector.of(List(5) { es }, available, defaults), { emptyMap() }, LanguageContext.NO_NGRAMS)
        assertEquals(1.0, spanish.factor(es, defaults), 1e-9)
        assertEquals(0.25, spanish.factor(de, defaults), 1e-9) // de 0,125 + en 0,125
        assertEquals(1.0, LanguageContext.NONE.factor(en, defaults), 1e-9)
    }

    @Test fun lowercaseFormCountsForLanguage() {
        val context = LanguageContext(LanguageShares(mapOf("de" to 0.5, "en" to 0.5)), { if (it == "the") en.associateWith { ANY_F } else emptyMap() }, LanguageContext.NO_NGRAMS)
        assertEquals(en, context.of("The"))
        assertTrue(LanguageContext(LanguageShares.NONE, { en.associateWith { ANY_F } }, LanguageContext.NO_NGRAMS).of("the").isEmpty())
    }

    // ---------------------------------------------------------------- Entscheidung

    private val dictionaries: LanguageSource = dictionaries(
        "de" to setOf("das", "ist", "ein", "sehr", "gutes", "die", "sie", "wir", "dei"),
        "en" to setOf("the", "sue", "meeting", "this", "is", "a", "very", "good"),
    )

    private fun germanCore(config: CoreConfig = POINTS_CONFIG): MBoardCore = newCore(config = config).also { core ->
        listOf("das", "ist", "ein", "sehr", "gutes").forEach { core.type(it, atSentenceStart = true, languages = dictionaries) }
    }

    // Fertig-Kriterium Stufe 2: Original will "the" im deutschen Satz auf "die" ändern
    @Test fun englishWordInGermanSentenceStays() {
        assertEquals(Decision.KeepTyped, germanCore().decide(input("the", original = "die", typedInDictionary = true), dictionaries))
    }

    @Test fun languageSwitchedOffLeavesDecisionToOriginal() {
        val core: MBoardCore = germanCore(POINTS_CONFIG.copy(languageEnabled = false))
        assertEquals(Decision.UseOriginal, core.decide(input("the", original = "die", typedInDictionary = true), dictionaries))
    }

    // "sue" ist ein englisches Wort, aber nie benutzt; "sie" ist viel benutzt und nur 1 Tippfehler entfernt
    @Test fun typoThatIsAnEnglishWordIsCorrectedToUsedGermanWord() {
        val core: MBoardCore = germanCore()
        repeat(3) { core.type("sie") }
        assertEquals(Decision.UseOriginal, core.decide(input("sue", original = "sie", typedInDictionary = true), dictionaries))
    }

    @Test fun equalWeightKeepsTyped() {
        // "sue" 0 Tippfehler × Sprache 0,25 = "sie" 1 Tippfehler (0,25) × Sprache 1
        assertEquals(Decision.KeepTyped, germanCore().decide(input("sue", original = "sie", typedInDictionary = true), dictionaries))
    }

    @Test fun correctionWithinSameLanguageStaysWithOriginal() {
        val core: MBoardCore = germanCore()
        assertEquals(Decision.UseOriginal, core.decide(input("dei", original = "die", typedInDictionary = true), dictionaries))
    }

    @Test fun germanWordIsNotCorrectedToEnglish() {
        val core: MBoardCore = germanCore()
        repeat(10) { core.type("the") }
        assertEquals(Decision.KeepTyped, core.decide(input("die", original = "the", typedInDictionary = true), dictionaries))
    }

    private val english: List<String> = listOf("this", "is", "a", "very", "good")
    private val german: List<String> = listOf("das", "ist", "ein", "sehr", "gutes")

    private fun MBoardCore.typeSentence(words: List<String>) {
        words.forEach { type(it, atSentenceStart = true, languages = dictionaries) }
    }

    // Im englischen Satz gelernt: 0,25 × (1 + 2 × 1) = 0,75.  Im deutschen Satz: 0,25 × (0,25 + 2 × 0,25) = 0,19 < Mindestgewicht 0,5
    @Test fun ownCandidateCountsLessInOtherLanguage() {
        val core: MBoardCore = newCore()
        core.typeSentence(english)
        repeat(2) { core.type("meeting", languages = dictionaries) }
        assertEquals(Decision.Correct("meeting"), core.decide(input("meetimg"), dictionaries))
        core.typeSentence(german)
        assertEquals(Decision.UseOriginal, core.decide(input("meetimg"), dictionaries))
    }

    // ---------------------------------------------------------------- Sprachprofil je gelerntem Wort

    private fun profile(core: MBoardCore, word: String): Map<String, Double> = core.words.get(word)?.profile ?: error("$word not learned")

    @Test fun pointIsSplitBySentenceSharesIncludingFloor() {
        val core: MBoardCore = germanCore()
        core.type("Standup", languages = dictionaries)
        assertShares(mapOf("de" to 0.875, "en" to 0.125), profile(core, "Standup"))
    }

    @Test fun profileIsAveragedOverPoints() {
        val core: MBoardCore = germanCore()
        core.type("Standup", languages = dictionaries)
        core.typeSentence(english)
        core.type("Standup", languages = dictionaries)
        assertShares(mapOf("de" to 0.5, "en" to 0.5), profile(core, "Standup"))
        assertEquals(2.0, core.words.get("Standup")?.score)
    }

    // "Kowalczyk" ohne Sprache gelernt (alt), dann 1 Punkt im deutschen Satz: die Hälfte der Punkte bleibt sprachneutral
    @Test fun pointsLearnedWithoutLanguageStayNeutral() {
        val core: MBoardCore = germanCore()
        core.type("Kowalczyk")
        core.type("Kowalczyk", languages = dictionaries)
        val kowalczyk: Map<String, Double> = profile(core, "Kowalczyk")
        assertEquals(0.4375, kowalczyk.getValue("de"), 1e-9)
        assertEquals(0.0625, kowalczyk.getValue("en"), 1e-9)
        // englischer Satz: min(0,4375; 0,125) + min(0,0625; 0,875) + 0,5 ohne Sprache
        assertEquals(0.125 + 0.0625 + 0.5, LanguageShares(mapOf("de" to 0.125, "en" to 0.875)).overlap(kowalczyk, 1.0), 1e-9)
    }

    @Test fun learnPartsAreSharesWithoutZeros() {
        assertEquals(mapOf("de" to 0.875, "en" to 0.125), LanguageShares(mapOf("de" to 0.875, "en" to 0.125, "es" to 0.0)).learnParts())
        assertTrue(LanguageShares.NONE.learnParts().isEmpty())
    }

    @Test fun revertedWordGetsProfileOfItsSentence() {
        val core: MBoardCore = germanCore()
        core.onCommitted("hoer", "hier", CommitKind.DECIDED, false, null, { false }, dictionaries, context())
        core.onReverted("hoer", context())
        assertShares(mapOf("de" to 0.875, "en" to 0.125), profile(core, "hoer"))
    }

    @Test fun protectionIgnoresSentenceLanguage() {
        val core: MBoardCore = newCore()
        core.typeSentence(english)
        repeat(2) { core.type("the", languages = dictionaries) }
        core.typeSentence(german)
        assertEquals(Decision.KeepTyped, core.decide(input("the", original = "die", typedInDictionary = true), dictionaries))
    }

    @Test fun profileTextRoundTrip() {
        val stored: Map<String, Double> = mapOf("de" to 0.8, "en" to 0.2)
        assertEquals(stored, LanguageProfile.decode(LanguageProfile.encode(stored)))
        assertEquals(null, LanguageProfile.encode(emptyMap()))
        assertTrue(LanguageProfile.decode(null).isEmpty())
        assertTrue(LanguageProfile.decode("de").isEmpty()) // alter Wert (Tastatursprache) ist kein Profil
    }

    @Test fun ownWordInNoDictionaryIsLanguageNeutral() {
        val core: MBoardCore = germanCore()
        repeat(2) { core.type("Kowalczyk") }
        assertEquals(Decision.Correct("Kowalczyk"), core.decide(input("kowalcyk"), dictionaries))
    }
}
