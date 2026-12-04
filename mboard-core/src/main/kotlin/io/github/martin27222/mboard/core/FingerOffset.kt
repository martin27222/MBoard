// Persönlicher Finger-Versatz: wo der Finger je Taste im Mittel neben der Tastenmitte aufkommt, gelernt aus bestätigten Wörtern.
// WHY: Tastatur und eigener Tipp-Ort-Faktor rechnen mit der Tastenmitte; ein fester persönlicher Versatz (z.B. immer etwas
//     zu weit rechts) macht Fingerpunkte scheinbar ungenau.  Zurückgeschobener Punkt = näher an der gemeinten Taste.
// Rechnung (mit Martin abgestimmt, README_MBOARD_CORE.md "Regeln"): 3 Stufen von grob nach fein, jede nur zum Anteil w genutzt.
package io.github.martin27222.mboard.core

import kotlin.math.hypot
import kotlin.math.sqrt

/** Haltung: Hoch- und Querformat werden getrennt gelernt.  WHY: andere Handhaltung, andere Tastengröße. */
enum class Posture { PORTRAIT, LANDSCAPE }

/** Kontext eines Tipps: Haltung, Taste davor ([FingerOffsets.WORD_START] am Wortanfang) und gemeinte Taste (Buchstaben klein). */
data class FingerKey(val posture: Posture, val prev: Char, val key: Char)

/**
 * Summen der Versätze (Fingerpunkt − Tastenmitte, in Tasten) für Mittelwert und Streuung.
 * WHY Summen: Zurücknehmen = abziehen.  WHY [n] als Double: Verblassen verkleinert alle Summen anteilig.
 */
data class FingerStats(val n: Double, val sumX: Double, val sumY: Double, val sumXX: Double, val sumYY: Double) {
    operator fun plus(other: FingerStats): FingerStats =
        FingerStats(n + other.n, sumX + other.sumX, sumY + other.sumY, sumXX + other.sumXX, sumYY + other.sumYY)

    operator fun minus(other: FingerStats): FingerStats =
        FingerStats(n - other.n, sumX - other.sumX, sumY - other.sumY, sumXX - other.sumXX, sumYY - other.sumYY)

    fun scaled(factor: Double): FingerStats = FingerStats(n * factor, sumX * factor, sumY * factor, sumXX * factor, sumYY * factor)

    val meanX: Double get() = if (n > 0.0) sumX / n else 0.0
    val meanY: Double get() = if (n > 0.0) sumY / n else 0.0

    /** Streuung² um den eigenen Mittelwert; WHY ≥ 0: Rundung beim Abziehen. */
    val varX: Double get() = if (n > 0.0) (sumXX / n - meanX * meanX).coerceAtLeast(0.0) else 0.0
    val varY: Double get() = if (n > 0.0) (sumYY / n - meanY * meanY).coerceAtLeast(0.0) else 0.0

    companion object {
        val ZERO: FingerStats = FingerStats(0.0, 0.0, 0.0, 0.0, 0.0)

        fun of(dx: Double, dy: Double): FingerStats = FingerStats(1.0, dx, dy, dx * dx, dy * dy)
    }
}

data class FingerRow(val key: FingerKey, val stats: FingerStats)

interface FingerSink {
    fun upsert(row: FingerRow)
    fun delete(key: FingerKey)
    fun deleteAll()
}

/** Ein gelernter Tipp: Kontext und Versatz vom Rohpunkt zur Mitte der gemeinten Taste (in Tasten). */
data class TapSample(val key: FingerKey, val dx: Double, val dy: Double)

/** Eine Stufe der Rechnung (fürs Protokoll): Anzahl Tipps, Mittelwert, Anteil w und Versatz danach, je Achse. */
data class OffsetLevel(
    val level: Int,
    val n: Double,
    val meanX: Double,
    val meanY: Double,
    val weightX: Double,
    val weightY: Double,
    val offsetX: Double,
    val offsetY: Double,
)

/** Versatz, um den der Fingerpunkt zurückgeschoben wird (in Tasten), mit Rechenweg. */
data class OffsetEstimate(val x: Double, val y: Double, val levels: List<OffsetLevel>, val capped: Boolean) {
    companion object {
        /** Kein Versatz (Baustein aus oder keine Daten). */
        val NONE: OffsetEstimate = OffsetEstimate(0.0, 0.0, emptyList(), capped = false)
    }
}

/** Übersicht je Taste für die Einstellungen: Tipps, Versatz der Stufe 1, Streuung und je Taste davor ([prevs], meiste Tipps zuerst). */
data class FingerKeySummary(
    val key: Char,
    val n: Double,
    val offset: OffsetEstimate,
    val sdX: Double,
    val sdY: Double,
    val prevs: List<FingerPrevSummary>,
)

/** Je Taste davor: eigene Tipps und Mittelwert (Stufe 3) und der Versatz, der beim Tippen wirkt (alle Stufen). */
data class FingerPrevSummary(val prev: Char, val n: Double, val meanX: Double, val meanY: Double, val offset: OffsetEstimate)

/** Reine Rechnung (ohne Zustand), einzeln testbar. */
object FingerMath {
    /**
     * Streuung einer Stufe wird mit der Gesamtstreuung aufgefüllt, als wären es so viele Tipps.
     * WHY: 3 zufällig gleiche Tipps hätten Streuung 0 und gälten sonst als "sehr sicher".
     */
    const val PRIOR_TAPS: Double = 10.0

    /** Unter dieser Gesamtstreuung² gilt das Verhältnis der Streuungen als 1.  WHY: Division durch 0 bei fehlenden Daten. */
    private const val MIN_VARIANCE: Double = 1e-9

    /**
     * Anteil w = n ÷ (n + K × σ²_Stufe ÷ σ²_gesamt), σ²_Stufe aufgefüllt mit [PRIOR_TAPS] × σ²_gesamt.
     * [halfTaps] = K: bei normaler Streuung wird nach K Tipps die Hälfte genutzt; 0 = sofort ganz.
     */
    fun weight(n: Double, variance: Double, totalVariance: Double, halfTaps: Double): Double {
        if (n <= 0.0) return 0.0
        val pooled: Double = pooled(n, variance, totalVariance)
        val ratio: Double = if (totalVariance <= MIN_VARIANCE) 1.0 else pooled / totalVariance
        return n / (n + halfTaps * ratio)
    }

    /** Streuung² aus [n] Tipps mit [variance], aufgefüllt mit [PRIOR_TAPS] Tipps der Streuung² [prior]. */
    fun pooled(n: Double, variance: Double, prior: Double): Double = (n * variance + PRIOR_TAPS * prior) / (n + PRIOR_TAPS)

    /** Versatz dieser Stufe = Versatz darunter + w × (Mittelwert − Versatz darunter). */
    fun shrink(parent: Double, mean: Double, weight: Double): Double = parent + weight * (mean - parent)

    /** Gesamtstreuung² je Achse: Streuung jeder Taste um ihren eigenen Mittelwert, über alle Tipps gemittelt. */
    fun pooledVariance(perKey: Collection<FingerStats>): Pair<Double, Double> {
        val n: Double = perKey.sumOf { it.n }
        if (n <= 0.0) return Pair(0.0, 0.0)
        return Pair(perKey.sumOf { it.varX * it.n } / n, perKey.sumOf { it.varY * it.n } / n)
    }
}

class FingerOffsets(rows: List<FingerRow>, private val sink: FingerSink) {
    private val table: MutableMap<FingerKey, FingerStats> = rows.associate { it.key to it.stats }.toMutableMap()

    /**
     * Versatz für einen Tipp auf [key] nach [prev] ([WORD_START] am Wortanfang; null = nur Stufe 1, z.B. Übersicht).
     * Stufe 1 = Taste allein, 2 = Taste nach [prev] oder einer Nachbartaste von [prev] (Umkreis [CoreConfig.fingerNeighbourRadius]),
     * 3 = Taste nach genau [prev].  Stufe 2 entfällt, wenn [prev] keine Taste hat (Wortanfang, Zeichen aus dem Aufklapp-Menü).
     */
    @Synchronized
    fun estimate(posture: Posture, prev: Char?, key: Char, keys: Map<Char, KeyPoint>, config: CoreConfig): OffsetEstimate {
        val ofPosture: List<Map.Entry<FingerKey, FingerStats>> = table.entries.filter { it.key.posture == posture }
        val perKey: Collection<FingerStats> = ofPosture.groupBy({ it.key.key }, { it.value })
            .values.map { list -> list.fold(FingerStats.ZERO) { sum, s -> sum + s } }
        val (totalVarX, totalVarY) = FingerMath.pooledVariance(perKey)
        val ofKey: List<Map.Entry<FingerKey, FingerStats>> = ofPosture.filter { it.key.key == key }
        val neighbours: Set<Char>? = prev?.let { p -> neighboursOf(p, keys, config.fingerNeighbourRadius) }
        val stages: List<Pair<Int, FingerStats>> = listOfNotNull(
            Pair(1, sum(ofKey) { true }),
            neighbours?.let { set -> Pair(2, sum(ofKey) { it in set }) },
            prev?.let { p -> Pair(3, sum(ofKey) { it == p }) },
        )
        var x = 0.0
        var y = 0.0
        val levels: List<OffsetLevel> = stages.map { (level, stats) ->
            val weightX: Double = FingerMath.weight(stats.n, stats.varX, totalVarX, config.fingerHalfTaps)
            val weightY: Double = FingerMath.weight(stats.n, stats.varY, totalVarY, config.fingerHalfTaps)
            x = FingerMath.shrink(x, stats.meanX, weightX)
            y = FingerMath.shrink(y, stats.meanY, weightY)
            OffsetLevel(level, stats.n, stats.meanX, stats.meanY, weightX, weightY, x, y)
        }
        val length: Double = hypot(x, y)
        if (length <= config.fingerMaxShift) return OffsetEstimate(x, y, levels, capped = false)
        val factor: Double = config.fingerMaxShift / length
        return OffsetEstimate(x * factor, y * factor, levels, capped = true)
    }

    /** Lernt [samples]; übersteigt eine Taste [CoreConfig.fingerMaxTapsPerKey] um mehr als 10 %, werden ihre Tipps anteilig auf die Grenze verkleinert. */
    @Synchronized
    fun add(samples: List<TapSample>, config: CoreConfig) {
        samples.forEach { sample -> put(sample.key, (table[sample.key] ?: FingerStats.ZERO) + FingerStats.of(sample.dx, sample.dy)) }
        samples.map { Pair(it.key.posture, it.key.key) }.distinct().forEach { (posture, key) ->
            val entries: List<Map.Entry<FingerKey, FingerStats>> = table.entries.filter { it.key.posture == posture && it.key.key == key }.toList()
            val n: Double = entries.sumOf { it.value.n }
            // WHY Spielraum: sonst würden ab der Grenze bei jedem Wort alle Einträge der Taste neu geschrieben
            if (n > config.fingerMaxTapsPerKey * (1.0 + FADE_HEADROOM)) {
                val factor: Double = config.fingerMaxTapsPerKey / n
                entries.forEach { put(it.key, it.value.scaled(factor)) }
            }
        }
    }

    /**
     * Umkehrung von [add] (Wort gelöscht oder Korrektur zurückgenommen).
     * Nach dem Verblassen bleibt ein kleiner Rest ungenau; Einträge unter [MIN_TAPS] Tipps werden gelöscht.
     */
    @Synchronized
    fun subtract(samples: List<TapSample>) {
        samples.forEach { sample ->
            val current: FingerStats = table[sample.key] ?: return@forEach
            val next: FingerStats = current - FingerStats.of(sample.dx, sample.dy)
            if (next.n < MIN_TAPS) {
                table.remove(sample.key)
                sink.delete(sample.key)
            } else {
                put(sample.key, next)
            }
        }
    }

    @Synchronized
    fun clear() {
        table.clear()
        sink.deleteAll()
    }

    /**
     * Je Taste der [posture]: Anzahl Tipps, Versatz der Stufe 1, Streuung und je Taste davor; nach Taste sortiert.
     * [keys] leer = Stufe 2 fehlt im wirksamen Versatz je Taste davor (Tastenlage unbekannt).
     */
    @Synchronized
    fun summary(posture: Posture, keys: Map<Char, KeyPoint>, config: CoreConfig): List<FingerKeySummary> =
        table.entries.filter { it.key.posture == posture }.groupBy { it.key.key }
            .map { (key, entries) ->
                val stats: FingerStats = entries.fold(FingerStats.ZERO) { sum, e -> sum + e.value }
                val prevs: List<FingerPrevSummary> = entries.sortedByDescending { it.value.n }.map { e ->
                    FingerPrevSummary(e.key.prev, e.value.n, e.value.meanX, e.value.meanY, estimate(posture, e.key.prev, key, keys, config))
                }
                FingerKeySummary(key, stats.n, estimate(posture, null, key, keys, config), sqrt(stats.varX), sqrt(stats.varY), prevs)
            }
            .sortedBy { it.key }

    /**
     * Streuung je Taste der [posture] für die Glockenkurve des Wahrscheinlichkeitsmodells ([ErrorModel]).
     * Zweistufig aufgefüllt wie beim Versatz ([FingerMath.PRIOR_TAPS]): Gesamtstreuung mit [defaultSpread], Taste mit der Gesamtstreuung.
     * WHY auffüllen: 3 zufällig gleiche Tipps hätten Streuung 0 -> Glockenkurve beliebig schmal.
     */
    @Synchronized
    fun spreads(posture: Posture, defaultSpread: Double): KeySpreads {
        val perKey: Map<Char, FingerStats> = table.entries.filter { it.key.posture == posture }
            .groupBy({ it.key.key }, { it.value })
            .mapValues { (_, list) -> list.fold(FingerStats.ZERO) { sum, s -> sum + s } }
        val totalN: Double = perKey.values.sumOf { it.n }
        val (totalVarX, totalVarY) = FingerMath.pooledVariance(perKey.values)
        val prior: Double = defaultSpread * defaultSpread
        val baseX: Double = FingerMath.pooled(totalN, totalVarX, prior)
        val baseY: Double = FingerMath.pooled(totalN, totalVarY, prior)
        val spreads: Map<Char, KeySpread> = perKey.mapValues { (_, s) ->
            KeySpread(sqrt(FingerMath.pooled(s.n, s.varX, baseX)), sqrt(FingerMath.pooled(s.n, s.varY, baseY)))
        }
        return KeySpreads(spreads, KeySpread(sqrt(baseX), sqrt(baseY)))
    }

    /** Anzahl gelernter Tipps je Haltung (gerundet). */
    @Synchronized
    fun taps(posture: Posture): Double = table.entries.filter { it.key.posture == posture }.sumOf { it.value.n }

    private fun put(key: FingerKey, stats: FingerStats) {
        table[key] = stats
        sink.upsert(FingerRow(key, stats))
    }

    private fun sum(entries: List<Map.Entry<FingerKey, FingerStats>>, prevMatches: (Char) -> Boolean): FingerStats =
        entries.filter { prevMatches(it.key.prev) }.fold(FingerStats.ZERO) { total, entry -> total + entry.value }

    companion object {
        /** Kontext "Wortanfang": Finger kommt meist von der Leertaste. */
        const val WORD_START: Char = ' '

        /** Verblassen erst ab Grenze + 10 %. */
        const val FADE_HEADROOM: Double = 0.1

        /** Reste unter einem Zehntel Tipp werden gelöscht. */
        const val MIN_TAPS: Double = 0.1

        /**
         * Tipp weiter als so viele Tasten von der gemeinten Taste: kein Zielfehler, sondern anderer Fehler (z.B. vertauschte
         * Buchstaben "teh" → "the") → nicht lernen.  WHY 1,5: die Nachbartaste liegt 1 Taste entfernt; ein Fehltipp auf sie bleibt drin.
         */
        const val PLAUSIBLE_TAP: Double = 1.5

        /** [prev] und alle Tasten, deren Mitte höchstens [radius] Tasten von der Mitte von [prev] liegt; null, wenn [prev] keine Taste hat. */
        fun neighboursOf(prev: Char, keys: Map<Char, KeyPoint>, radius: Double): Set<Char>? {
            val centre: KeyPoint = keys[prev] ?: return null
            return keys.filter { (_, p) -> hypot(p.x - centre.x, p.y - centre.y) <= radius }.keys
        }

        /**
         * Lernbare Tipps aus einem bestätigten Wort: [typed] und [committed] gleich lang (nur Buchstabe statt Buchstabe),
         * gemeinte Taste = Buchstabe in [committed], Kontext = Taste davor im Getippten (dort kam der Finger her).
         * WHY auch Fehltipps einer bestätigten Korrektur: nur Treffer zu zählen unterschätzt den Versatz (Tipps über die Grenze fehlten).
         */
        fun samples(typed: String, committed: String, touch: TouchInput): List<TapSample> {
            if (typed.length != committed.length || touch.points.size != typed.length) return emptyList()
            return committed.indices.mapNotNull { index ->
                val meant: Char = committed[index].lowercaseChar()
                val centre: KeyPoint = touch.keys[meant] ?: return@mapNotNull null
                val raw: KeyPoint = touch.raw(index) ?: return@mapNotNull null
                val dx: Double = raw.x - centre.x
                val dy: Double = raw.y - centre.y
                if (hypot(dx, dy) > PLAUSIBLE_TAP) return@mapNotNull null
                val prev: Char = if (index == 0) WORD_START else typed[index - 1].lowercaseChar()
                TapSample(FingerKey(touch.posture, prev, meant), dx, dy)
            }
        }
    }
}
