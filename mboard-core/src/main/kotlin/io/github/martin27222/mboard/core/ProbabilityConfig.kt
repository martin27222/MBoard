// Zahlen des Wahrscheinlichkeitsmodells und Umrechnung der Wörterbuch-Häufigkeitswerte (README_MBOARD_MODELL.md "Startwerte").
// WHY eigene Datei neben CoreConfig: eigener Satz Startwerte, der nur für ein Modell gilt; CoreConfig bleibt die eine Stelle für alle Defaults.
package io.github.martin27222.mboard.core

import kotlin.math.pow

/** Bewertungs-Modell der Entscheidung ([CoreConfig.scoringModel]). */
enum class ScoringModel {
    /** Punkte-Modell (Stufe 1 bis 3): Grundwert 1 + Score' je Kandidat, × 0,25 je Tippfehler. */
    POINTS,

    /** Wahrscheinlichkeitsmodell (Stufe 5): Vertippen × Häufigkeit, eine Skala für eigene und Wörterbuch-Wörter. */
    PROBABILITY,
}

/** Art der Umrechnung f -> Anteil ([DictScale]); gespeichert als Name (Einstellungen). */
enum class DictScaleKind { LOG, RANK }

/**
 * Umrechnung des Häufigkeitswerts f (0..255) eines Hauptwörterbuchs in einen Anteil am Text (0..1).
 * [anchors]: häufige Wörter der Sprache; das stärkste davon im geladenen Wörterbuch legt fest, wo die Skala liegt (Anker-f).
 * WHY Anker statt fester Spitze: die Spitze liegt je Wörterbuch woanders (DE eingebaut "der" f 216, eigenes DE "die" f 254 = Faktor ≈ 15).
 */
sealed interface DictScale {
    val anchors: List<String>

    /** Anteil eines Worts mit [f], wenn das stärkste Ankerwort [anchorF] hat; höchstens 1. */
    fun share(f: Int, anchorF: Int): Double

    val kind: DictScaleKind

    /**
     * f logarithmisch (DE, EN, ES): Anteil = [anchorShare] × [step]^(f − Anker-f).
     * WHY step 1,07: Steigung von ln(Rang) über f in den Wörterbüchern DE (1,073), EN-US und ES (1,07–1,08), eigenes DE (1,06–1,07).
     */
    data class Log(override val anchors: List<String>, val anchorShare: Double, val step: Double) : DictScale {
        init {
            require(anchorShare > 0.0 && anchorShare <= 1.0) { "anchorShare must be in (0,1], was $anchorShare" }
            require(step > 1.0) { "step must be > 1, was $step" }
        }

        override val kind: DictScaleKind get() = DictScaleKind.LOG

        override fun share(f: Int, anchorF: Int): Double = minOf(1.0, anchorShare * step.pow(f - anchorF))
    }

    /**
     * f linear im Rang (HU: 160 Wörter gleichauf bei 254, darunter Rang ≈ 80 + 256 × (254 − f)).
     * Rang = [anchorRank] + [ranksPerStep] × (Anker-f − f), mindestens 1; Anteil nach Zipf = 1 ÷ ([zipfSum] × Rang).
     * WHY nicht [Log]: mit Log-Skala bekäme "döntést" (f 246) 2,7 % statt ≈ 0,004 %; ungarische Vorschläge schlügen jedes Wort der Satzsprache.
     */
    data class Rank(override val anchors: List<String>, val anchorRank: Double, val ranksPerStep: Double, val zipfSum: Double) : DictScale {
        init {
            require(anchorRank >= 1.0) { "anchorRank must be >= 1, was $anchorRank" }
            require(ranksPerStep > 0.0) { "ranksPerStep must be > 0, was $ranksPerStep" }
            require(zipfSum >= 1.0) { "zipfSum must be >= 1, was $zipfSum" }
        }

        override val kind: DictScaleKind get() = DictScaleKind.RANK

        override fun share(f: Int, anchorF: Int): Double =
            minOf(1.0, 1.0 / (zipfSum * maxOf(1.0, anchorRank + ranksPerStep * (anchorF - f))))
    }

    companion object {
        /** Anker-f, wenn kein Ankerwort im Wörterbuch steht: oberstes Ende der Skala (Bauskripte von HeliBoard und MBoard: 15..254). */
        const val TOP_F: Int = 254

        /**
         * Rang-Skala, gemessen am eingebauten HU-Wörterbuch; auch Vorlage, wenn eine andere Sprache auf Rang umgestellt wird.
         * WHY 80: mittlerer Rang der 160 gleichauf liegenden Wörter; zipfSum 12 ≈ ln(65.000 Wörter) + 0,58 -> Summe ≈ 1
         */
        private val RANK_TEMPLATE: Rank = Rank(emptyList(), anchorRank = 80.0, ranksPerStep = 256.0, zipfSum = 12.0)

        /**
         * Startwerte je Sprache.  Anker-Anteile: Größenordnung häufigster Wörter (unbelegt, keine Quelle nachgeprüft).
         * Probe 2026-12-04: Summe aller Anteile DE eingebaut 0,84, eigenes DE 1,07 (sollte 1 sein).
         */
        val DEFAULTS: Map<String, DictScale> = mapOf(
            "de" to Log(listOf("der", "die", "und"), anchorShare = 0.03, step = 1.07),
            "en" to Log(listOf("the"), anchorShare = 0.04, step = 1.07),
            "es" to Log(listOf("de", "que"), anchorShare = 0.04, step = 1.07),
            "hu" to RANK_TEMPLATE.copy(anchors = listOf("a", "az", "és")),
        )

        /** Sprachen ohne eigenen Eintrag: Log-Skala wie DE, Anker = [TOP_F].  **Annahme**: Wörterbuch nach HeliBoard-Bauskript (Log-Skala). */
        val FALLBACK: Log = Log(emptyList(), anchorShare = 0.03, step = 1.07)

        fun defaultOf(language: String): DictScale = DEFAULTS[language] ?: FALLBACK

        /**
         * Startwerte einer Skala der Art [kind] für [language] (Einstellungen): Startwert der Sprache bei gleicher Art, sonst Vorlage mit
         * den Ankerwörtern der Sprache.  WHY Anker behalten: sie hängen an der Sprache, nicht an der Art der Umrechnung.
         */
        fun templateOf(language: String, kind: DictScaleKind): DictScale {
            val default: DictScale = defaultOf(language)
            if (default.kind == kind) return default
            return when (kind) {
                DictScaleKind.LOG -> FALLBACK.copy(anchors = default.anchors)
                DictScaleKind.RANK -> RANK_TEMPLATE.copy(anchors = default.anchors)
            }
        }
    }
}

/**
 * Startwerte: README_MBOARD_MODELL.md "Startwerte" (geprüft im Nachbau, nicht im Alltag).
 * Quoten = Wahrscheinlichkeit je gemeintem Buchstaben; Gewichte relativ zu "genau so gemeint" = 1.
 */
data class ProbabilityConfig(
    /** α: Gewicht des ganzen Wörterbuchs in getippten Wörtern.  WHY 10.000: Nachbau 10.000 bis 30.000 gleich, darunter schlechter. */
    val alpha: Double = 10_000.0,
    /** U: Gewicht eines Getippten ohne eigene Punkte und ohne Wörterbuch; zugleich Untergrenze für Korrekturen.  Nachbau: 10⁻⁸ zu groß. */
    val unknownWeight: Double = 1e-10,
    /** X: ein Kandidat korrigiert, wenn er mindestens so viel mal mehr wiegt als das Getippte.  WHY > 1: falsche Korrektur stört mehr als fehlende. */
    val correctionRatio: Double = 2.0,
    /** B: bewusste Punkte (Zurücknehmen, Neu-Tippen) des Getippten zählen so viel mal (E2). */
    val consciousFactor: Double = 50.0,
    /** F: der 2. und jeder weitere Tippfehler im Wort ist so viel mal wahrscheinlicher (Tippfehler kommen gehäuft, E9). */
    val followUpFactor: Double = 3.0,
    /** λ: Hochzahl auf der Häufigkeit (Reserve-Regler, E9). */
    val frequencyExponent: Double = 1.0,
    /** Buchstabe statt Nachbartaste (1 % verteilt auf ca. 6 Nachbarn). */
    val substituteNear: Double = 0.0017,
    /** Buchstabe statt ferner Taste.  Wert des Nachbaus (10-fach höher: "thx" -> "the"). */
    val substituteFar: Double = 0.0002,
    /** Tasten, deren Mitten höchstens so weit auseinander liegen (in Tasten), gelten als Nachbarn.  WHY 1,2: schräge Nachbarn (Nachbau). */
    val neighbourRadius: Double = 1.2,
    /** Buchstabe fehlt.  fehlt : zu viel = 5 : 1 (Vorgabe Martin). */
    val omitted: Double = 0.0067,
    /** Buchstabe zu viel. */
    val extra: Double = 0.0013,
    /** Nachbarn vertauscht. */
    val swapped: Double = 0.002,
    /** Leerzeichen fehlt (je Lücke eines Mehrwort-Vorschlags). */
    val spaceMissing: Double = 0.002,
    /**
     * Groß-/Kleinschreibung des ersten Buchstabens anders als getippt ("leben" -> "Leben").
     * WHY 0,08: Mittelwert zwischen 0,2 ("leben" blieb, "weiterschauen" nicht) und 0,02 (beide bleiben), Vorgabe Martin 2026-12-04.
     *     Variante muss bei X = 2 mindestens 25-mal so häufig sein.
     */
    val caseChanged: Double = 0.08,
    /** K: gemeinte Buchstaben, bis die eigene Fehlerquote zur Hälfte zählt (README_MBOARD_MODELL.md "Vertippen"). */
    val meantPrior: Double = 500.0,
    /**
     * Untergrenze einer gelernten Fehlerquote als Anteil ihrer Startquote (1 = nie unter die Startquote; 0 = ohne Untergrenze).
     * WHY: der Zähler "Fehler" sieht nur Fehler, die korrigiert wurden (Autokorrektur, Korrektur von Hand), der Nenner jeden Buchstaben.
     *     Eine nach unten gelernte Quote ist daher kein Beleg; korrigiert die Tastatur nicht, sinkt sie weiter (selbstverstärkend:
     *     "zu viel" fiel auf dem Gerät auf ≈ 0,001 % statt 0,13 %, "hoffdentlcih" und "funtjionieren" blieben, 2026-12-04).
     */
    val learnedRateFloor: Double = 1.0,
    /** g: Anteil Glockenkurve gegen Fehler-Tabelle bei "Buchstabe statt Buchstabe" mit Fingerpunkt (E5, Vorgabe Martin). */
    val touchShare: Double = 0.7,
    /** Breite der Glockenkurve (Streuung in Tasten), solange keine Tipps gemessen sind.  WHY 0,3: Nachbau 0,3 bis 0,35 am besten. */
    val defaultSpread: Double = 0.3,
    /** M: Faktor je Punkt eines Korrektur-Paars "getippt -> gemeint" (E11).  WHY kleiner als B: Vorgabe Martin. */
    val correctionPairFactor: Double = 7.0,
    /** Kp: eigene Beobachtungen nach demselben Wort davor, bis das Eigene zur Hälfte zählt ("Mit Wort davor"). */
    val pairPrior: Double = 5.0,
    /**
     * Wortfamilie: eigene Punkte verwandter Formen (gleicher Anfang, Endung höchstens [familyMaxEnding] Buchstaben anders) zählen so viel mal
     * für ein Getipptes, das im Wörterbuch steht.  WHY: sonst wird jede seltene Beugungsform zur häufig genutzten korrigiert
     * ("vertippe" -> "vertippen", Vorgabe Martin 2026-12-04).  WHY 0,1: Startwert ohne Beleg.
     */
    val familyFactor: Double = 0.1,
    /** Höchstens so viele Buchstaben am Ende dürfen sich je Wort unterscheiden, damit zwei Wörter als verwandt gelten. */
    val familyMaxEnding: Int = 2,
    /** Gemeinsamer Anfang mindestens so lang.  WHY 4: kurze Wörter ("die", "dies") sind keine Beugungsformen voneinander. */
    val familyMinStem: Int = 4,
    /**
     * Eigene Wort-Trennung: beide Teile mindestens so viele Buchstaben ("mussnich" -> "muss nicht").
     * WHY 2: einbuchstabige Teile ("a", "I") gäben zu viele zufällige Trennungen.
     */
    val splitMinPart: Int = 2,
    /** Umrechnung f -> Anteil je Sprache; fehlende Sprachen: [DictScale.FALLBACK]. */
    val dictionaryScales: Map<String, DictScale> = DictScale.DEFAULTS,
) {
    init {
        require(alpha > 0.0) { "alpha must be > 0, was $alpha" }
        require(unknownWeight > 0.0 && unknownWeight < 1.0) { "unknownWeight must be in (0,1), was $unknownWeight" }
        require(correctionRatio >= 1.0) { "correctionRatio must be >= 1, was $correctionRatio" }
        require(consciousFactor >= 0.0) { "consciousFactor must be >= 0, was $consciousFactor" }
        require(followUpFactor >= 1.0) { "followUpFactor must be >= 1, was $followUpFactor" }
        require(frequencyExponent > 0.0) { "frequencyExponent must be > 0, was $frequencyExponent" }
        listOf(substituteNear, substituteFar, omitted, extra, swapped, spaceMissing, caseChanged).forEach { rate ->
            require(rate > 0.0 && rate < 1.0) { "typo rates must be in (0,1), was $rate" }
        }
        require(neighbourRadius > 0.0) { "neighbourRadius must be > 0, was $neighbourRadius" }
        require(meantPrior > 0.0) { "meantPrior must be > 0, was $meantPrior" }
        require(learnedRateFloor in 0.0..1.0) { "learnedRateFloor must be in [0,1], was $learnedRateFloor" }
        require(touchShare in 0.0..1.0) { "touchShare must be in [0,1], was $touchShare" }
        require(defaultSpread > 0.0) { "defaultSpread must be > 0, was $defaultSpread" }
        require(correctionPairFactor >= 0.0) { "correctionPairFactor must be >= 0, was $correctionPairFactor" }
        require(pairPrior > 0.0) { "pairPrior must be > 0, was $pairPrior" }
        require(familyFactor >= 0.0) { "familyFactor must be >= 0, was $familyFactor" }
        require(familyMaxEnding >= 0) { "familyMaxEnding must be >= 0, was $familyMaxEnding" }
        require(familyMinStem >= 1) { "familyMinStem must be >= 1, was $familyMinStem" }
        require(splitMinPart >= 1) { "splitMinPart must be >= 1, was $splitMinPart" }
    }

    fun scaleOf(language: String): DictScale = dictionaryScales[language] ?: DictScale.FALLBACK
}
