// Alle Zahlen und Schalter der Bewertungsschicht an EINER Stelle (Defaults = Startwerte).
// Exports: CoreConfig.  Dependencies: keine.
// WHY Double: Rechnung in Double; die Android-Seite wandelt beim Lesen aus den Einstellungen (Float) um.
package io.github.martin27222.mboard.core

import kotlin.math.log2
import kotlin.math.sqrt

data class CoreConfig(
    /** Baustein A (Kürzel) aktiv. */
    val shortcutsEnabled: Boolean = true,
    /** Baustein B: Wörter lernen. */
    val learningEnabled: Boolean = true,
    /** Baustein B: Schutz vor Wegkorrigieren + eigene Kandidaten. */
    val scoringEnabled: Boolean = true,
    /** Bis an eine ältere Autokorrektur zurückgelöscht -> Getipptes kommt zurück (wie beim letzten Wort). */
    val revertOlderEnabled: Boolean = true,
    /** Reichweite dafür in Wörtern: 3 = die Korrektur darf das drittletzte Wort sein. */
    val revertOlderWords: Int = 3,
    /** Am Satzanfang groß korrigieren (ohne Umschalt-Automatik der Tastatur).  Satzanfang: [SentenceStart]. */
    val capitalizeSentenceStart: Boolean = true,
    /**
     * Wörter am Satzanfang lernen (Zurücknehmen einer Korrektur zählt immer).
     * WHY aus (Vorgabe Martin): am Satzanfang ist unklar, ob groß Absicht (Nomen, Name) oder nur Satzanfang ist.
     */
    val learnSentenceStart: Boolean = false,
    /** So viele zuletzt übernommene Wörter verlieren ihren Punkt wieder, wenn sie gelöscht oder geändert werden. */
    val unlearnReachWords: Int = 16,
    /** Wort getippt und stehen gelassen. */
    val pointsTyped: Double = 1.0,
    /** Autokorrektur von Hand zurückgenommen. */
    val pointsReverted: Double = 2.0,
    /** Vorschlag in der Leiste angetippt. */
    val pointsPicked: Double = 2.0,
    /** Nach so vielen Tagen ist ein Score halbiert. */
    val halfLifeDays: Double = 90.0,
    /** Ab diesem Score wird das Getippte nicht mehr wegkorrigiert. */
    val protectThreshold: Double = 1.5,
    /** Ab diesem Score darf ein eigenes Wort Korrekturziel sein. */
    val candidateMinScore: Double = 1.5,
    /** Unter diesem Score wird ein Wort aus der Datenbank gelöscht. */
    val deleteThreshold: Double = 0.1,
    /**
     * Mindestgewicht ([Scoring.weight]), ab dem ein eigenes Wort oder (wenn das Original nicht korrigiert) einer seiner Vorschläge
     * korrigieren darf. 0,5 = bei 2 unbestätigten Tippfehlern erst ab Score 7 (linear), 49 (Wurzel) bzw. 127 (Log) ([scoreScale]). Startwert ohne Beleg.
     */
    val ownCorrectionMinWeight: Double = 0.5,
    /**
     * Wie gelernte Punkte (Score und Paar-Score) ins Gewicht gehen ([ScoreScale]); Standard Wurzel: 79 Punkte zählen 8,9, nicht 79.
     * WHY (mit Martin abgestimmt): Wörterbuch-Wörter haben nur Grundwert 1 ohne ihre echte Häufigkeit; linear überholt ein oft genutztes
     *     eigenes Wort mit 3 Tippfehlern ein Wörterbuch-Wort mit 1 ("aondern" -> "oder" statt "sondern"), und die Schieflage wächst mit den Scores.
     *     Log wählbar, nicht Standard: macht oft und selten fast gleich (Score 650 vs. 65: 1,6-fach) und eigene Wörter mit 2 Tippfehlern korrigieren erst ab Score 139.
     * Schutz des Getippten und Mindest-Score nutzen weiter die rohen Punkte.
     */
    val scoreScale: ScoreScale = ScoreScale.SQRT,
    /**
     * Mindestgewicht für das Korrekturziel des Originals (und seine übrigen Vorschläge), wenn das Original korrigiert; darunter bleibt das Getippte.
     * 0,02 liegt zwischen 3 unbestätigten Tippfehlern auf fernen Tasten (0,25³ × 0,875 = 0,014, gesperrt) und 2 (0,055, erlaubt).
     * WHY: ohne Grenze gewann "Bach korrekt úr" (4 Tippfehler, Gewicht 0,0037) für "Nachkorrektur", weil sonst kein Kandidat da war.
     * 0 = wie vorher, das Original darf immer.  Startwert ohne Beleg.
     */
    val originalCorrectionMinWeight: Double = 0.02,
    /** Gewicht je noch nie bestätigtem Tippfehler-Schritt (0,25 = ein Fehler mehr zählt wie 4-fach weniger Nutzung). Startwert ohne Beleg. */
    val distanceFactor: Double = 0.25,
    /** Baustein E: Tippfehler-Schritte aus bestätigten Korrekturen lernen ([TypoTable]) und häufige Fehler billiger machen. */
    val typosEnabled: Boolean = true,
    /** Wie schnell ein bestätigter Tippfehler billiger wird ([TypoTable.factor]); 0 = jeder Fehler kostet gleich. Startwert ohne Beleg. */
    val typoStrength: Double = 0.2,
    /** 1 erlaubter Tippfehler je so vielen Buchstaben ([Similarity.maxDistanceFor]). Startwert ohne Beleg. */
    val lettersPerTypo: Int = 3,
    /** Baustein F: Tipp-Ort (Fingerpunkt je Buchstabe, [TouchInput]) in den Tippfehler-Faktor einrechnen. */
    val touchEnabled: Boolean = true,
    /** Ab diesem Abstand (in Tasten) vom Fingerpunkt zur gemeinten Taste wird nicht weiter unterschieden; 2 = ferne Taste zählt wie 2 Tippfehler. Startwert ohne Beleg. */
    val touchMaxSteps: Double = 2.0,
    /**
     * Baustein G: gelernten Finger-Versatz ([FingerOffsets]) vom Fingerpunkt abziehen, bevor Tastatur und Tipp-Ort-Faktor ihn sehen.
     * Gelernt wird auch, wenn aus (WHY: Vergleich an/aus ohne Datenverlust).
     */
    val fingerOffsetEnabled: Boolean = true,
    /**
     * K in w = n ÷ (n + K × Streuungsverhältnis): nach so vielen Tipps wird der Mittelwert einer Stufe zur Hälfte genutzt.
     * WHY 30: Yin et al. 2013 (Google) fanden ein persönliches Modell je Taste erst ab ca. 55 Tipps besser; Teil-Nutzung erlaubt früher.
     */
    val fingerHalfTaps: Double = 30.0,
    /** Höchstens so viele Tasten wird ein Fingerpunkt verschoben.  WHY: Sicherheitsnetz gegen falsch gelernte Daten. */
    val fingerMaxShift: Double = 0.5,
    /** Stufe 2: Tasten davor, deren Mitte höchstens so weit (in Tasten) von der echten Taste davor liegt.  WHY 1,2: schräge Nachbarn liegen 1,12 entfernt. */
    val fingerNeighbourRadius: Double = 1.2,
    /** Darüber verblassen die alten Tipps einer Taste anteilig.  WHY: neue Haltung oder Hülle wird gelernt. */
    val fingerMaxTapsPerKey: Double = 2000.0,
    /** Baustein C: Sprache des Satzes schätzen ([LanguageVector]) und Kandidaten damit gewichten. */
    val languageEnabled: Boolean = true,
    /** So viele letzte Wörter bestimmen die Sprache. */
    val languageWindowWords: Int = 5,
    /** Gewicht je Wort weiter zurück (0,7 = das vorletzte Wort zählt 70 % des letzten). Startwert ohne Beleg. */
    val languageRecency: Double = 0.7,
    /**
     * Mindestanteil für Deutsch und Englisch ([LanguageVector.FLOOR_LANGUAGES]), beim Lernen und Anwenden.  Vorgabe Martin: 0,08 (vorher 0,125).
     * Folge: deutsches Wort im englischen Satz = Überlappung 2 × 0,08 = 0,16 (vorher 0,25 = 1 Tippfehler im Punkte-Modell).
     */
    val languageFloor: Double = 0.08,
    /** Stärke der Sprache im Gewicht: Faktor = Überlappung^Wert ([LanguageShares.overlap]).  0 = Sprache wirkt nicht. Startwert ohne Beleg. */
    val languageWeight: Double = 1.0,
    /** Baustein D: Wortpaare lernen und häufige Nachfolger bevorzugen. */
    val pairsEnabled: Boolean = true,
    /** So viel zählt ein Punkt des Paars (Wort davor, Kandidat) gegenüber einem Punkt des Worts. Startwert ohne Beleg. */
    val pairBonus: Double = 1.0,
    /** Obergrenze gespeicherter Wortpaare; beim Start werden die schwächsten darüber gelöscht. Startwert ohne Beleg. */
    val maxPairs: Int = 20_000,
    /**
     * So viele Vorschläge des Originals werden mitbewertet ([Scoring.candidates]); 1 = nur sein Korrekturziel (wie vor Stufe 3).
     * WHY Obergrenze: je Vorschlag eine Wörterbuch-Abfrage je Sprache, bei jedem Tastendruck.
     */
    val originalSuggestionsConsidered: Int = MAX_ORIGINAL_SUGGESTIONS,
    /** Entscheidungs-Protokoll der letzten Wörter führen.  WHY aus: speichert Getipptes im Arbeitsspeicher (nur zum Debuggen). */
    val decisionLogEnabled: Boolean = false,
    /**
     * So viele letzte Wörter behält das Protokoll (Vorgabe Martin: 50, höchstens 500).
     * WHY 50: ein Fehler soll noch im Protokoll stehen, wenn er erst nach weiterem Tippen gemeldet wird.
     */
    val decisionLogWords: Int = 50,
    /**
     * Bewertungs-Modell ([ScoringModel]); der Umschalter wirkt ohne Neustart.  Das Protokoll rechnet immer beide.
     * WHY Wahrscheinlichkeit als Start: Ziel von Stufe 5 (plans/F5_wahrscheinlichkeitsmodell.md, E8); Punkte bleibt zum Vergleich.
     */
    val scoringModel: ScoringModel = ScoringModel.PROBABILITY,
    /** Werte des Wahrscheinlichkeitsmodells (README_MBOARD_MODELL.md "Startwerte"). */
    val probability: ProbabilityConfig = ProbabilityConfig(),
) {
    init {
        require(halfLifeDays > 0.0) { "halfLifeDays must be > 0, was $halfLifeDays" }
        require(revertOlderWords in 1..RevertTrail.LIMIT) { "revertOlderWords must be in 1..${RevertTrail.LIMIT}, was $revertOlderWords" }
        require(unlearnReachWords in 1..MAX_UNLEARN_REACH_WORDS) { "unlearnReachWords must be in 1..$MAX_UNLEARN_REACH_WORDS, was $unlearnReachWords" }
        require(distanceFactor > 0.0 && distanceFactor < 1.0) { "distanceFactor must be in (0,1), was $distanceFactor" }
        require(originalCorrectionMinWeight >= 0.0) { "originalCorrectionMinWeight must be >= 0, was $originalCorrectionMinWeight" }
        require(typoStrength >= 0.0) { "typoStrength must be >= 0, was $typoStrength" }
        require(lettersPerTypo in MIN_LETTERS_PER_TYPO..MAX_LETTERS_PER_TYPO) {
            "lettersPerTypo must be in $MIN_LETTERS_PER_TYPO..$MAX_LETTERS_PER_TYPO, was $lettersPerTypo"
        }
        require(touchMaxSteps in 1.0..MAX_TOUCH_STEPS) { "touchMaxSteps must be in 1..$MAX_TOUCH_STEPS, was $touchMaxSteps" }
        require(fingerHalfTaps in 0.0..MAX_FINGER_HALF_TAPS) { "fingerHalfTaps must be in 0..$MAX_FINGER_HALF_TAPS, was $fingerHalfTaps" }
        require(fingerMaxShift in 0.0..MAX_FINGER_SHIFT) { "fingerMaxShift must be in 0..$MAX_FINGER_SHIFT, was $fingerMaxShift" }
        require(fingerNeighbourRadius in 0.0..MAX_FINGER_RADIUS) { "fingerNeighbourRadius must be in 0..$MAX_FINGER_RADIUS, was $fingerNeighbourRadius" }
        require(fingerMaxTapsPerKey >= MIN_FINGER_TAPS_PER_KEY) { "fingerMaxTapsPerKey must be >= $MIN_FINGER_TAPS_PER_KEY, was $fingerMaxTapsPerKey" }
        require(languageWindowWords in 1..LanguageTracker.LIMIT) { "languageWindowWords must be in 1..${LanguageTracker.LIMIT}, was $languageWindowWords" }
        require(languageRecency > 0.0 && languageRecency <= 1.0) { "languageRecency must be in (0,1], was $languageRecency" }
        require(languageFloor in 0.0..MAX_LANGUAGE_FLOOR) { "languageFloor must be in 0..$MAX_LANGUAGE_FLOOR, was $languageFloor" }
        require(languageWeight >= 0.0) { "languageWeight must be >= 0, was $languageWeight" }
        require(pairBonus >= 0.0) { "pairBonus must be >= 0, was $pairBonus" }
        require(maxPairs >= 0) { "maxPairs must be >= 0, was $maxPairs" }
        require(originalSuggestionsConsidered in 1..MAX_ORIGINAL_SUGGESTIONS) {
            "originalSuggestionsConsidered must be in 1..$MAX_ORIGINAL_SUGGESTIONS, was $originalSuggestionsConsidered"
        }
        require(decisionLogWords in 1..MAX_DECISION_LOG_WORDS) { "decisionLogWords must be in 1..$MAX_DECISION_LOG_WORDS, was $decisionLogWords" }
    }

    companion object {
        /** Obergrenze für [unlearnReachWords].  WHY: Merkliste liegt im Arbeitsspeicher, gelöschter Text wird nur so weit zerlegt. */
        const val MAX_UNLEARN_REACH_WORDS: Int = 100

        /** Obergrenze für [languageFloor].  WHY unter 0,5: zwei Sprachen mit Untergrenze müssen zusammen unter 100 % bleiben. */
        const val MAX_LANGUAGE_FLOOR: Double = 0.45

        /** Grenzen für [lettersPerTypo].  WHY ab 2: bei 1 wäre jedes Wort gleicher Länge ein Kandidat. */
        const val MIN_LETTERS_PER_TYPO: Int = 2
        const val MAX_LETTERS_PER_TYPO: Int = 10

        /** Obergrenze für [touchMaxSteps]. */
        const val MAX_TOUCH_STEPS: Double = 4.0

        /** Grenzen für den Finger-Versatz.  WHY 1 Taste: weiter verschoben läge der Punkt auf einer anderen Taste. */
        const val MAX_FINGER_HALF_TAPS: Double = 1000.0
        const val MAX_FINGER_SHIFT: Double = 1.0
        const val MAX_FINGER_RADIUS: Double = 3.0
        const val MIN_FINGER_TAPS_PER_KEY: Double = 50.0

        /** Obergrenze für [originalSuggestionsConsidered].  **Annahme**: die Liste des Originals ist selten länger. */
        const val MAX_ORIGINAL_SUGGESTIONS: Int = 20

        /** Obergrenze für [decisionLogWords].  WHY: das Protokoll liegt im Arbeitsspeicher der Tastatur. */
        const val MAX_DECISION_LOG_WORDS: Int = 500
    }
}

/**
 * Umrechnung gelernter Punkte fürs Gewicht ([CoreConfig.scoreScale]).
 * [LINEAR]: Punkte wie gezählt (rechnerisch richtig nur bei realistischem Tippfehler-Faktor und Häufigkeit auch für Wörterbuch-Wörter).
 * [SQRT]: Wurzel, staucht große Scores (Mittelweg).  [LOG]: log2(1 + Punkte), staucht am stärksten.
 */
enum class ScoreScale {
    LINEAR, SQRT, LOG;

    fun apply(points: Double): Double = when (this) {
        LINEAR -> points
        SQRT -> sqrt(maxOf(0.0, points))
        LOG -> log2(1.0 + maxOf(0.0, points))
    }
}
