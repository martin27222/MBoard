// Fehler-Modell des Wahrscheinlichkeitsmodells (Stufe 5 Schritt 2): Wahrscheinlichkeit, ein gemeintes Wort als das Getippte zu tippen.
// WHY eigene Datei: Quoten aus eigenen Zählern (Fehler ÷ gemeint), Glockenkurve um die Tasten und Korrektur-Paare sind ein Thema;
//     ProbabilityModel kombiniert nur noch Vertippen × Häufigkeit.  Formeln: README_MBOARD_MODELL.md "Vertippen".
// WHY Zähler "gemeint" und Korrektur-Paare auf WordStore (wie PairStore): Punkte, Verblassen, Lern-Tagebuch ohne zweite Implementierung.
package io.github.martin27222.mboard.core

import java.util.Locale
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln

/**
 * Zähler "Buchstabe gemeint" (E4): Nenner der eigenen Fehlerquote.  Je gelerntem Wort zählt jeder Buchstabe unter "m:b" und unter
 * "m:b|davor" (davor = Buchstabe davor, [Typos.START] am Wortanfang), dazu "m:^" (Wörter) und "m:*" (alle Buchstaben).
 * WHY nur Buchstaben, keine Wörter: aus dem Zähler ist kein getippter Text ablesbar (wie [TypoTable]).
 */
class MeantCounts(private val store: WordStore) {
    val size: Int get() = store.size

    fun add(word: String, points: Double, nowMs: Long, halfLifeDays: Double) {
        keysOf(word).forEach { (key, count) -> store.add(key, points * count, nowMs, halfLifeDays, parts = emptyMap()) }
    }

    fun subtract(word: String, points: Double, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double) {
        keysOf(word).forEach { (key, count) -> store.subtract(key, points * count, nowMs, halfLifeDays, deleteThreshold) }
    }

    fun pointsOf(key: String, nowMs: Long, halfLifeDays: Double): Double = store.scoreAt(key, nowMs, halfLifeDays)

    /**
     * Erstbefüllung aus den schon gelernten Wörtern [words]: jedes Wort zählt seine Buchstaben mit seinen aktuellen Punkten.
     * WHY: die Fehler-Tabelle (Zähler der Quote) ist älter als dieser Zähler (Nenner); mit leerem Nenner wäre jede schon
     *     gelernte Fehlerquote um ein Vielfaches zu hoch (30 Punkte "m statt n" = 12 % statt 0,17 %).
     * WHY je Schlüssel summiert: ein Schreibvorgang je Schlüssel statt je Wort.
     */
    fun seed(words: List<WordEntry>, nowMs: Long, halfLifeDays: Double) {
        words.flatMap { entry ->
            val points: Double = Decay.scoreAt(entry, nowMs, halfLifeDays)
            keysOf(entry.word).map { (key, count) -> key to points * count }
        }.groupBy({ it.first }, { it.second })
            .forEach { (key, points) -> store.add(key, points.sum(), nowMs, halfLifeDays, parts = emptyMap()) }
    }

    fun undoSince(sinceMs: Long, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int =
        store.undoSince(sinceMs, nowMs, halfLifeDays, deleteThreshold)

    fun prune(nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int = store.prune(nowMs, halfLifeDays, deleteThreshold)

    fun clear() {
        store.clear()
    }

    companion object {
        const val ALL_LETTERS: String = "m:*"

        fun letterKey(letter: Char): String = "m:$letter"

        fun contextKey(letter: Char, before: Char): String = "m:$letter|$before"

        /** Schlüssel und Anzahl je Wort.  WHY zusammengefasst: ein Schreibvorgang je Schlüssel statt je Buchstabe. */
        private fun keysOf(word: String): Map<String, Int> {
            val lower: String = word.lowercase(Locale.ROOT)
            val letters: List<String> = lower.indices.flatMap { i ->
                val before: Char = if (i > 0) lower[i - 1] else Typos.START
                listOf(letterKey(lower[i]), contextKey(lower[i], before))
            }
            return (letters + letterKey(Typos.START)).groupingBy { it }.eachCount() + (ALL_LETTERS to lower.length)
        }
    }
}

/**
 * Korrektur-Paare (E11): "getippt -> gemeint" bekommt Punkte, wenn ein Wort von Hand durch ein ähnliches ersetzt wurde.
 * Schlüssel "getippt gemeint", getippt klein, gemeint in gespeicherter Form.  Das Leerzeichen kommt in keinem lernbaren Wort vor.
 */
class CorrectionPairs(private val store: WordStore) {
    val size: Int get() = store.size

    /** Punkte für "[typed] -> [meant]"; auch die klein beginnende Form von [meant] (Kandidat steht am Satzanfang groß da). */
    fun pointsOf(typed: String, meant: String, nowMs: Long, halfLifeDays: Double): Double =
        forms(meant).maxOf { store.scoreAt(key(typed, it), nowMs, halfLifeDays) }

    fun add(typed: String, meant: String, points: Double, nowMs: Long, halfLifeDays: Double) {
        store.add(key(typed, meant), points, nowMs, halfLifeDays, parts = emptyMap())
    }

    /** Zieht Punkte von der vorhandenen Form ab (genau, sonst klein beginnend); liefert die Form oder null, wenn kein Paar existiert. */
    fun subtract(typed: String, meant: String, points: Double, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): String? {
        val form: String = forms(meant).firstOrNull { store.contains(key(typed, it)) } ?: return null
        store.subtract(key(typed, form), points, nowMs, halfLifeDays, deleteThreshold)
        return form
    }

    /** Löscht alle Paare, in denen [word] gemeint ist (Wort wurde von Hand gelöscht). */
    fun removeWord(word: String) {
        store.snapshot().map { it.word }.filter { it.endsWith(SEPARATOR + word) }.forEach { store.remove(it) }
    }

    fun undoSince(sinceMs: Long, nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int =
        store.undoSince(sinceMs, nowMs, halfLifeDays, deleteThreshold)

    fun prune(nowMs: Long, halfLifeDays: Double, deleteThreshold: Double): Int = store.prune(nowMs, halfLifeDays, deleteThreshold)

    fun clear() {
        store.clear()
    }

    private companion object {
        const val SEPARATOR: String = " "

        fun key(typed: String, meant: String): String = typed.lowercase(Locale.ROOT) + SEPARATOR + meant

        fun forms(meant: String): List<String> = listOf(meant, WordForms.lowerFirst(meant)).distinct()
    }
}

/** Streuung der Tipps um eine Tastenmitte, je Achse in Tasten (Standardabweichung). */
data class KeySpread(val sdX: Double, val sdY: Double)

/** Streuung je Taste ([FingerOffsets.spreads]); Tasten ohne Tipps: [fallback] (Gesamtstreuung). */
class KeySpreads(private val perKey: Map<Char, KeySpread>, val fallback: KeySpread) {
    fun of(key: Char): KeySpread = perKey[key.lowercaseChar()] ?: fallback
}

/**
 * Vertippen-Rechnung für eine Entscheidung.  WHY eine Instanz je Entscheidung: Zeitpunkt und Streuung werden einmal erhoben.
 * [spreads]: null = ohne Glockenkurve (kein Fingerpunkt oder Baustein "Tipp-Ort" aus).
 */
class ErrorModel(
    private val typos: TypoTable,
    private val meant: MeantCounts,
    private val corrections: CorrectionPairs,
    private val spreads: KeySpreads?,
    private val nowMs: Long,
    private val config: CoreConfig,
) {
    private val p: ProbabilityConfig = config.probability

    /**
     * Wahrscheinlichkeit, [candidate] als [typed] zu tippen: Produkt der Quoten der wahrscheinlichsten Zerlegung, ab dem 2. Schritt × F,
     * dazu Groß-/Kleinschreibung (nicht am Satzanfang) und Korrektur-Paar × (1 + M × Punkte), höchstens 1.
     * WHY F auf alle außer dem wahrscheinlichsten Schritt: unabhängig von der Reihenfolge im Wort (wie im Nachbau).
     * WHY Groß/klein nicht am Satzanfang: dort bestimmt die Satzanfang-Regel die Schreibweise, nicht der Tippende.
     * WHY Groß/klein außerhalb von F: sonst würde die Quote 0,2 zum "ersten" Schritt und machte den Buchstaben-Fehler 3-mal billiger
     *     ("vertippe" -> "Vertipper": Groß/klein wirkte nur noch × 0,6 statt × 0,2).
     */
    fun weigh(typed: String, candidate: String, touch: TouchInput?, atSentenceStart: Boolean): ProbabilityTypo {
        val letters: List<WeighedEdit> = Typos.align(typed, candidate, transcriptions = true) { -ln(rate(it, touch)) }.placed.map { WeighedEdit(it.edit, rate(it, touch), keyDistance(it, touch)) }
        val case: WeighedEdit? = if (!atSentenceStart && caseDiffers(typed, candidate))
            WeighedEdit(Edit.CaseChanged(candidate.first()), p.caseChanged, keyDistance = null) else null
        val edits: List<WeighedEdit> = letters + listOfNotNull(case)
        val factors: List<Double> = letters.map { it.factor }.sortedDescending()
        val letterProduct: Double = factors.drop(1).fold(factors.firstOrNull() ?: 1.0) { acc, f -> acc * minOf(1.0, f * p.followUpFactor) }
        val product: Double = letterProduct * (case?.factor ?: 1.0)
        val pairPoints: Double = if (typed == candidate) 0.0 else corrections.pointsOf(typed, candidate, nowMs, config.halfLifeDays)
        return ProbabilityTypo(TypoWeight(minOf(1.0, product * (1.0 + p.correctionPairFactor * pairPoints)), edits), pairPoints)
    }

    /**
     * Quote eines Schritts: (Fehler + K × Startquote) ÷ (gemeint + K) je Buchstabe, darüber auf dieselbe Art je (Buchstabe davor, Buchstabe),
     * mindestens Untergrenze × Startquote.
     * Buchstabe statt Buchstabe mit Fingerpunkt: g × Dichte(Punkt | gemeinte Taste) ÷ Dichte(Punkt | getroffene Taste) + (1 − g) × Quote, höchstens 1.
     */
    private fun rate(placed: PlacedEdit, touch: TouchInput?): Double {
        val edit: Edit = placed.edit
        val start: Double = startRate(edit, touch)
        val keys: MeantKeys = meantKeys(edit) ?: return start
        val halfLife: Double = config.halfLifeDays
        val letterRate: Double = (typos.pointsOf(edit.key, nowMs, halfLife) + p.meantPrior * start) /
            (meant.pointsOf(keys.letter, nowMs, halfLife) + p.meantPrior)
        val learned: Double = (typos.pointsOf(edit.contextKey, nowMs, halfLife) + p.meantPrior * letterRate) /
            (meant.pointsOf(keys.context, nowMs, halfLife) + p.meantPrior)
        // WHY Untergrenze: gezählt werden nur korrigierte Fehler, eine sinkende Quote ist kein Beleg ([ProbabilityConfig.learnedRateFloor])
        val rate: Double = maxOf(learned, p.learnedRateFloor * start)
        val ratio: Double = touchRatio(placed, touch) ?: return minOf(1.0, rate)
        return minOf(1.0, p.touchShare * ratio + (1.0 - p.touchShare) * rate)
    }

    /** Nenner einer Quote; null = feste Quote (Leerzeichen fehlt, Groß/klein). */
    private class MeantKeys(val letter: String, val context: String)

    private fun meantKeys(edit: Edit): MeantKeys? = when (edit) {
        is Edit.Replaced -> MeantKeys(MeantCounts.letterKey(edit.meant), MeantCounts.contextKey(edit.meant, edit.before))
        is Edit.Transcribed -> MeantKeys(MeantCounts.letterKey(edit.meant), MeantCounts.contextKey(edit.meant, edit.before))
        is Edit.Omitted -> if (edit.meant == ' ') null else MeantKeys(MeantCounts.letterKey(edit.meant), MeantCounts.contextKey(edit.meant, edit.before))
        // WHY Buchstabe zu viel: jeder gemeinte Buchstabe ist eine Gelegenheit; mit Buchstabe davor: Gelegenheiten = Vorkommen des Buchstabens davor
        is Edit.Extra -> MeantKeys(MeantCounts.ALL_LETTERS, MeantCounts.letterKey(edit.before))
        is Edit.Swapped -> MeantKeys(MeantCounts.letterKey(edit.first), MeantCounts.contextKey(edit.first, edit.before))
        is Edit.CaseChanged -> null
    }

    /**
     * Startquote eines Schritts.  Buchstabe statt Buchstabe: Nachbartaste oder ferne Taste nach den Tastenmitten.
     * WHY ohne Tastenlage (Wort wieder aufgenommen) Nachbartaste: die meisten Tauschfehler treffen Nachbarn; ferne Quote würde fast jede Korrektur sperren.  **Annahme**.
     */
    private fun startRate(edit: Edit, touch: TouchInput?): Double = when (edit) {
        is Edit.Replaced -> {
            val keys: Map<Char, KeyPoint> = touch?.keys ?: emptyMap()
            val a: KeyPoint? = keys[edit.typed]
            val b: KeyPoint? = keys[edit.meant]
            if (a == null || b == null || hypot(a.x - b.x, a.y - b.y) <= p.neighbourRadius) p.substituteNear else p.substituteFar
        }
        // WHY wie Nachbartaste: Ersatzschreibung ist üblich, kein Griff auf die ferne Taste.  **Annahme**, ohne Beleg
        is Edit.Transcribed -> p.substituteNear
        is Edit.Omitted -> if (edit.meant == ' ') p.spaceMissing else p.omitted
        is Edit.Extra -> p.extra
        is Edit.Swapped -> p.swapped
        is Edit.CaseChanged -> p.caseChanged
    }

    /**
     * Dichte(Punkt | gemeinte Taste) ÷ Dichte(Punkt | getroffene Taste), 2D-Glockenkurve je Taste und Achse; null = nicht berechenbar
     * (kein Fingerpunkt, Taste ohne Lage, kein "Buchstabe statt Buchstabe").  WHY im Logarithmus: weit entfernte Punkte unterlaufen sonst zu 0 ÷ 0.
     */
    private fun touchRatio(placed: PlacedEdit, touch: TouchInput?): Double? {
        val edit: Edit.Replaced = placed.edit as? Edit.Replaced ?: return null
        val table: KeySpreads = spreads ?: return null
        val point: KeyPoint = touch?.points?.getOrNull(placed.typedIndex) ?: return null
        val meantCentre: KeyPoint = touch.keys[edit.meant] ?: return null
        val typedCentre: KeyPoint = touch.keys[edit.typed] ?: return null
        return exp(logDensity(point, meantCentre, table.of(edit.meant)) - logDensity(point, typedCentre, table.of(edit.typed)))
    }

    private fun keyDistance(placed: PlacedEdit, touch: TouchInput?): Double? {
        val edit: Edit.Replaced = placed.edit as? Edit.Replaced ?: return null
        return if (spreads == null) null else touch?.distance(placed.typedIndex, edit.meant)
    }

    companion object {
        /** Erster Buchstabe unterscheidet sich nur in Groß-/Kleinschreibung. */
        fun caseDiffers(typed: String, candidate: String): Boolean {
            val a: Char = typed.firstOrNull() ?: return false
            val b: Char = candidate.firstOrNull() ?: return false
            return a != b && a.lowercaseChar() == b.lowercaseChar()
        }

        /** Logarithmus der 2D-Glockenkurve ohne den gemeinsamen Faktor 1 ÷ 2π. */
        fun logDensity(point: KeyPoint, centre: KeyPoint, spread: KeySpread): Double {
            val dx: Double = (point.x - centre.x) / spread.sdX
            val dy: Double = (point.y - centre.y) / spread.sdY
            return -0.5 * (dx * dx + dy * dy) - ln(spread.sdX * spread.sdY)
        }
    }
}

/** Vertippen eines Kandidaten samt Punkten seines Korrektur-Paars (fürs Protokoll). */
class ProbabilityTypo(val weight: TypoWeight, val correctionPoints: Double)
