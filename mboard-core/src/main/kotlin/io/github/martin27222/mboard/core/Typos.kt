// Fehler-Tabelle: welche Tippfehler-Schritte (Buchstabe statt Buchstabe, fehlt, zu viel, vertauscht) wie oft bestätigt wurden.
// WHY: häufige eigene Vertipper ("m statt n") sollen weniger kosten als seltene; ersetzt nach und nach den festen Wert je Tippfehler.
// WHY auf WordStore aufgesetzt (wie PairStore): Punkte, Verblassen und Lern-Tagebuch gelten ohne zweite Implementierung.
// WHY nur Buchstaben, keine Wörter: aus der Tabelle ist kein getippter Text ablesbar (README_MBOARD_CORE.md "Datenschutz").
package io.github.martin27222.mboard.core

import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

/**
 * Ein Tippfehler-Schritt vom Getippten zum gemeinten Wort, Buchstaben klein.
 * [before]: Buchstabe davor im gemeinten Wort, [Typos.START] am Wortanfang.
 * [key]: Schlüssel in der Tabelle ohne den Buchstaben davor; [label]: Text fürs Entscheidungs-Protokoll.
 */
sealed interface Edit {
    val before: Char
    val key: String
    val label: String

    /** Schlüssel mit dem Buchstaben davor: derselbe Fehler an derselben Art Stelle. */
    val contextKey: String get() = "$key|$before"

    /** [typed] getippt, [meant] gemeint. */
    data class Replaced(val typed: Char, val meant: Char, override val before: Char) : Edit {
        override val key: String get() = "r:$typed$meant"
        override val label: String get() = "$typed statt $meant"
    }

    /** [meant] fehlt im Getippten. */
    data class Omitted(val meant: Char, override val before: Char) : Edit {
        override val key: String get() = "o:$meant"
        override val label: String get() = "$meant fehlt"
    }

    /** [typed] ist zu viel. */
    data class Extra(val typed: Char, override val before: Char) : Edit {
        override val key: String get() = "x:$typed"
        override val label: String get() = "$typed zu viel"
    }

    /** Gemeint war [first][second], getippt wurde [second][first]. */
    data class Swapped(val first: Char, val second: Char, override val before: Char) : Edit {
        override val key: String get() = "s:$first$second"
        override val label: String get() = "$first$second vertauscht"
    }

    /**
     * Umlaut oder ß ohne eigene Taste umschrieben ([typed] "ss" statt [meant] "ß", "ae" statt "ä"); nur im Wahrscheinlichkeitsmodell.
     * WHY ein Schritt: "grossen" statt "großen" ist eine übliche Ersatzschreibung, kein doppelter Tippfehler ("s statt ß" + "s zu viel");
     *     als 2 Schritte gewann der gelernte Tippfehler "hrossen" (Gerät 2026-12-04).
     * WHY Schlüssel von "Buchstabe statt Buchstabe" mit dem LETZTEN getippten Buchstaben ("r:sß", "r:eä"): unter genau diesem Schlüssel lernt
     *     [Typos.learnable] die Umschreibung (2 Schritte: erster Buchstabe zu viel, zweiter statt Umlaut); mit dem ersten ("r:aä") würde bei
     *     ae/oe/ue nie eine gelernte Quote gelesen.  Test: transcriptionReadsTheKeyThatLearningWrites.
     */
    data class Transcribed(val typed: String, val meant: Char, override val before: Char) : Edit {
        override val key: String get() = "r:${typed.last()}$meant"
        override val label: String get() = "$typed statt $meant"
    }

    /**
     * Erster Buchstabe groß statt klein oder umgekehrt ("leben" getippt, "Leben" gemeint); nur im Wahrscheinlichkeitsmodell.
     * WHY eigener Schritt: [Typos.align] vergleicht ohne Groß-/Kleinschreibung; die Variante kostete sonst nichts und gewänne schon bei doppelter Häufigkeit.
     * Nicht gelernt (feste Quote [ProbabilityConfig.caseChanged]).
     */
    data class CaseChanged(val meant: Char) : Edit {
        override val before: Char get() = Typos.START
        override val key: String get() = "c:"
        override val label: String get() = "$meant groß/klein"
    }
}

/** Schritt samt Stelle im Getippten: [typedIndex] = Index des betroffenen getippten Zeichens (bei [Edit.Omitted]: des folgenden). */
class PlacedEdit(val edit: Edit, val typedIndex: Int)

/** Günstigste Zerlegung in Schritte; [cost]: Summe der Kosten. */
class Alignment(val placed: List<PlacedEdit>, val cost: Double) {
    val edits: List<Edit> get() = placed.map { it.edit }
}

/** Schritt mit seinem Faktor; [keyDistance]: Abstand Fingerpunkt -> gemeinte Taste in Tasten, null = nicht verwendet. */
class WeighedEdit(val edit: Edit, val factor: Double, val keyDistance: Double?)

/** [factor]: Anteil, mit dem die Tippfehler das Gewicht eines Kandidaten mindern (1 = kein Tippfehler). */
class TypoWeight(val factor: Double, val edits: List<WeighedEdit>)

object Typos {
    const val START: Char = '^'

    /** Vorgänger einer Zelle der Matrix; [edit] null = Buchstaben gleich. */
    private class Step(val edit: PlacedEdit?, val fromTyped: Int, val fromMeant: Int, val cost: Double)

    private fun before(meant: String, index: Int): Char = if (index > 0) meant[index - 1] else START

    /**
     * Zerlegt den Weg von [typed] zu [meant] in Schritte mit der kleinsten Kostensumme ([cost] je Schritt und Stelle, > 0).
     * Ohne Groß-/Kleinschreibung, wie [Similarity.distance].
     */
    fun align(typed: String, meant: String, transcriptions: Boolean = false, cost: (PlacedEdit) -> Double): Alignment {
        val s: String = typed.lowercase(Locale.ROOT)
        val t: String = meant.lowercase(Locale.ROOT)
        val origin = Step(null, 0, 0, 0.0)
        val cells: Array<Array<Step>> = Array(s.length + 1) { Array(t.length + 1) { origin } }
        // WHY Index-Schleifen: Matrix, jede Zelle braucht ihre Nachbarn (coding_constitution_kotlin_add.md "Collections").
        for (i in 0..s.length) {
            for (j in 0..t.length) {
                if (i == 0 && j == 0) continue
                cells[i][j] = stepsInto(s, t, i, j, transcriptions).map { (edit, fromI, fromJ) ->
                    // WHY fromI: erstes getipptes Zeichen, das der Schritt verbraucht
                    val placed: PlacedEdit? = edit?.let { PlacedEdit(it, fromI) }
                    Step(placed, fromI, fromJ, cells[fromI][fromJ].cost + (placed?.let(cost) ?: 0.0))
                }.minBy { it.cost }
            }
        }
        val path: List<Step> = generateSequence(cells[s.length][t.length]) { step ->
            if (step.fromTyped == 0 && step.fromMeant == 0) null else cells[step.fromTyped][step.fromMeant]
        }.toList()
        return Alignment(path.mapNotNull { it.edit }.reversed(), cells[s.length][t.length].cost)
    }

    /** Umschreibungen ohne eigene Taste ([Edit.Transcribed]): gemeinter Buchstabe -> getippte Ersatzschreibung. */
    val TRANSCRIPTIONS: Map<Char, String> = mapOf('ß' to "ss", 'ä' to "ae", 'ö' to "oe", 'ü' to "ue")

    /**
     * Mögliche letzte Schritte in die Zelle ([i] Buchstaben getippt, [j] gemeint): Schritt und Vorgänger-Zelle.
     * [transcriptions]: auch [Edit.Transcribed] (nur Wahrscheinlichkeitsmodell; WHY: Punkte-Modell bleibt als Vergleich unverändert, E8).
     */
    private fun stepsInto(s: String, t: String, i: Int, j: Int, transcriptions: Boolean): List<Triple<Edit?, Int, Int>> = listOfNotNull(
        if (i > 0 && j > 0 && s[i - 1] == t[j - 1]) Triple(null, i - 1, j - 1) else null,
        if (i > 0 && j > 0 && s[i - 1] != t[j - 1]) Triple(Edit.Replaced(s[i - 1], t[j - 1], before(t, j - 1)), i - 1, j - 1) else null,
        if (i > 0) Triple(Edit.Extra(s[i - 1], before(t, j)), i - 1, j) else null,
        if (j > 0) Triple(Edit.Omitted(t[j - 1], before(t, j - 1)), i, j - 1) else null,
        if (i > 1 && j > 1 && s[i - 1] != s[i - 2] && s[i - 1] == t[j - 2] && s[i - 2] == t[j - 1])
            Triple(Edit.Swapped(t[j - 2], t[j - 1], before(t, j - 2)), i - 2, j - 2) else null,
        if (transcriptions && i > 1 && j > 0) transcribed(s, t, i, j)?.let { Triple(it, i - 2, j - 1) } else null,
    )

    /** Schritt "die letzten 2 getippten Buchstaben umschreiben den gemeinten Buchstaben j − 1", sonst null. */
    private fun transcribed(s: String, t: String, i: Int, j: Int): Edit.Transcribed? {
        val replacement: String = TRANSCRIPTIONS[t[j - 1]] ?: return null
        return if (s.substring(i - 2, i) == replacement) Edit.Transcribed(replacement, t[j - 1], before(t, j - 1)) else null
    }

    /**
     * Schritte, die aus "[typed] getippt, [meant] gemeint" gelernt werden; leer, wenn das kein plausibler Tippfehler ist
     * (Baustein aus, nicht nur Buchstaben, mehr Fehler als für die Wortlänge erlaubt).
     * WHY gleiche Kosten je Schritt: beim Lernen zählt die Zerlegung mit den wenigsten Schritten, unabhängig vom bisher Gelernten.
     */
    fun learnable(typed: String, meant: String, config: CoreConfig): List<Edit> {
        if (!config.typosEnabled || !typed.all { it.isLetter() } || !meant.all { it.isLetter() }) return emptyList()
        val max: Int = Similarity.maxLearnDistanceFor(typed.length, config.lettersPerTypo)
        if (max < 0 || Similarity.distance(typed, meant, max) > max) return emptyList()
        return align(typed, meant) { 1.0 }.edits
    }

    /** Kleinster Abstand, der noch unterschieden wird.  WHY: näher als 1/4 Taste an der fremden Mitte hätte die fremde Taste ausgelöst. */
    const val MIN_TOUCH_STEPS: Double = 0.25
}

class TypoTable(private val store: WordStore) {
    val size: Int get() = store.size

    /** Jeder Schritt zählt unter seinem Schlüssel und unter dem Schlüssel mit Buchstabe davor. */
    fun add(edits: List<Edit>, points: Double, nowMs: Long, halfLifeDays: Double) {
        keys(edits).forEach { store.add(it, points, nowMs, halfLifeDays, parts = emptyMap()) }
    }

    fun subtract(edits: List<Edit>, points: Double, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double) {
        keys(edits).forEach { store.subtract(it, points, nowMs, halfLifeDays, deleteThreshold) }
    }

    private fun keys(edits: List<Edit>): List<String> = edits.flatMap { listOf(it.key, it.contextKey) }

    /**
     * Bestätigungen eines Schritts: Punkte des Fehlers + Punkte desselben Fehlers nach demselben Buchstaben.
     * WHY Summe: derselbe Fehler an derselben Art Stelle zählt doppelt, ohne dass seltene Stellen bei 0 anfangen.
     */
    /** Punkte genau eines Schlüssels ([Edit.key] oder [Edit.contextKey]); Wahrscheinlichkeitsmodell ([ErrorModel]). */
    fun pointsOf(key: String, nowMs: Long, halfLifeDays: Double): Double = store.scoreAt(key, nowMs, halfLifeDays)

    fun evidence(edit: Edit, nowMs: Long, halfLifeDays: Double): Double =
        store.scoreAt(edit.key, nowMs, halfLifeDays) + store.scoreAt(edit.contextKey, nowMs, halfLifeDays)

    /**
     * Faktor eines Schritts: distanceFactor^(Tipp-Ort / (1 + Stärke × Bestätigungen)).
     * Bestätigungen: ohne = distanceFactor, mit vielen nähert er sich 1.  Beispiel Stärke 0,2: 10 Bestätigungen -> 0,25^(1/3) = 0,63.
     * Tipp-Ort (nur "Buchstabe statt Buchstabe", Baustein an, Fingerpunkt bekannt): Abstand vom Fingerpunkt zur Mitte der gemeinten Taste
     * in Tasten, zwischen [Typos.MIN_TOUCH_STEPS] und [CoreConfig.touchMaxSteps]; sonst 1.  Beispiel: Finger auf der Grenze zur
     * Nachbartaste (0,5) -> 0,25^0,5 = 0,5; Mitte der eigenen Taste, gemeint Nachbar (1) -> 0,25; Taste weit weg (ab 2) -> 0,0625.
     */
    fun weighEdit(placed: PlacedEdit, touch: TouchInput?, nowMs: Long, config: CoreConfig): WeighedEdit {
        val edit: Edit = placed.edit
        val keyDistance: Double? = when {
            !config.touchEnabled || touch == null -> null
            edit is Edit.Replaced -> touch.distance(placed.typedIndex, edit.meant)
            else -> null
        }
        val steps: Double = keyDistance?.coerceIn(Typos.MIN_TOUCH_STEPS, config.touchMaxSteps) ?: 1.0
        val factor: Double = config.distanceFactor.pow(steps / (1.0 + config.typoStrength * evidence(edit, nowMs, config.halfLifeDays)))
        return WeighedEdit(edit, factor, keyDistance)
    }

    /** Faktor eines Schritts ohne Tipp-Ort. */
    fun factor(edit: Edit, nowMs: Long, config: CoreConfig): Double = weighEdit(PlacedEdit(edit, 0), touch = null, nowMs, config).factor

    /**
     * Tippfehler-Faktor für "[typed] getippt, [word] gemeint" bei [distance] Schritten: Produkt der Faktoren der günstigsten Zerlegung.
     * Ohne Baustein oder jenseits der Obergrenze: distanceFactor^[distance] (wie vor Stufe 3).
     */
    fun weigh(typed: String, word: String, distance: Int, touch: TouchInput?, nowMs: Long, config: CoreConfig): TypoWeight {
        if (distance == 0) return TypoWeight(1.0, emptyList())
        if (!config.typosEnabled || distance > Similarity.MAX_DISTANCE) return TypoWeight(config.distanceFactor.pow(distance), emptyList())
        val edits: List<WeighedEdit> = Typos.align(typed, word) { -ln(weighEdit(it, touch, nowMs, config).factor) }
            .placed.map { weighEdit(it, touch, nowMs, config) }
        return TypoWeight(edits.fold(1.0) { product, edit -> product * edit.factor }, edits)
    }

    fun undoSince(sinceMs: Long, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int =
        store.undoSince(sinceMs, nowMs, halfLifeDays, deleteThreshold)

    fun prune(nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int = store.prune(nowMs, halfLifeDays, deleteThreshold)

    fun clear() {
        store.clear()
    }
}
