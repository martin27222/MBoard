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

/**
 * Umrechnung des Häufigkeitswerts f (0..255) eines Hauptwörterbuchs in einen Anteil am Text (0..1).
 * [anchors]: häufige Wörter der Sprache; das stärkste davon im geladenen Wörterbuch legt fest, wo die Skala liegt (Anker-f).
 * WHY Anker statt fester Spitze: die Spitze liegt je Wörterbuch woanders (DE eingebaut "der" f 216, eigenes DE "die" f 254 = Faktor ≈ 15).
 */
sealed interface DictScale {
    val anchors: List<String>

    /** Anteil eines Worts mit [f], wenn das stärkste Ankerwort [anchorF] hat; höchstens 1. */
    fun share(f: Int, anchorF: Int): Double

    /**
     * f logarithmisch (DE, EN, ES): Anteil = [anchorShare] × [step]^(f − Anker-f).
     * WHY step 1,07: Steigung von ln(Rang) über f in den Wörterbüchern DE (1,073), EN-US und ES (1,07–1,08), eigenes DE (1,06–1,07).
     */
    data class Log(override val anchors: List<String>, val anchorShare: Double, val step: Double) : DictScale {
        init {
            require(anchorShare > 0.0 && anchorShare <= 1.0) { "anchorShare must be in (0,1], was $anchorShare" }
            require(step > 1.0) { "step must be > 1, was $step" }
        }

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

        override fun share(f: Int, anchorF: Int): Double =
            minOf(1.0, 1.0 / (zipfSum * maxOf(1.0, anchorRank + ranksPerStep * (anchorF - f))))
    }

    companion object {
        /** Anker-f, wenn kein Ankerwort im Wörterbuch steht: oberstes Ende der Skala (Bauskripte von HeliBoard und MBoard: 15..254). */
        const val TOP_F: Int = 254

        /**
         * Startwerte je Sprache.  Anker-Anteile: Größenordnung häufigster Wörter (unbelegt, keine Quelle nachgeprüft).
         * Probe 2026-12-04: Summe aller Anteile DE eingebaut 0,84, eigenes DE 1,07 (sollte 1 sein).
         */
        val DEFAULTS: Map<String, DictScale> = mapOf(
            "de" to Log(listOf("der", "die", "und"), anchorShare = 0.03, step = 1.07),
            "en" to Log(listOf("the"), anchorShare = 0.04, step = 1.07),
            "es" to Log(listOf("de", "que"), anchorShare = 0.04, step = 1.07),
            // WHY 80: mittlerer Rang der 160 gleichauf liegenden Wörter; zipfSum 12 ≈ ln(65.000 Wörter) + 0,58 -> Summe ≈ 1
            "hu" to Rank(listOf("a", "az", "és"), anchorRank = 80.0, ranksPerStep = 256.0, zipfSum = 12.0),
        )

        /** Sprachen ohne eigenen Eintrag: Log-Skala wie DE, Anker = [TOP_F].  **Annahme**: Wörterbuch nach HeliBoard-Bauskript (Log-Skala). */
        val FALLBACK: DictScale = Log(emptyList(), anchorShare = 0.03, step = 1.07)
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
        listOf(substituteNear, substituteFar, omitted, extra, swapped, spaceMissing).forEach { rate ->
            require(rate > 0.0 && rate < 1.0) { "typo rates must be in (0,1), was $rate" }
        }
        require(neighbourRadius > 0.0) { "neighbourRadius must be > 0, was $neighbourRadius" }
    }

    fun scaleOf(language: String): DictScale = dictionaryScales[language] ?: DictScale.FALLBACK
}
