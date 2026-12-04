// Sprache des Satzes: Anteil je Sprache aus den letzten Wörtern (Sprach-Vektor) und Sprachen eines Worts.
// WHY Anteile statt "die aktuelle Sprache": Deutsch und Englisch werden gemischt getippt; eine harte Umschaltung korrigiert das erste Wort der anderen Sprache weg.
// WHY nur Sprach-Mengen merken, keine Wörter: der Verlauf liegt im Arbeitsspeicher und soll keinen Text enthalten.
package io.github.martin27222.mboard.core

import kotlin.math.pow

/** Anteil je Sprache (z.B. "de" -> 0,8), Summe 1.  Leer = Baustein aus oder keine Sprache geladen: Sprache wirkt nicht. */
data class LanguageShares(val shares: Map<String, Double>) {
    /**
     * Wie gut ein Sprachprofil zu diesem Satz passt (0..1), hoch [exponent]: Überlappung = Summe je Sprache min(Profil-Anteil, Satz-Anteil).
     * Der Teil ohne Sprache (alte Wörter, gelernt ohne Baustein) zählt voll.
     * WHY Überlappung (Vorgabe Martin): gleiche Verteilung beim Lernen und Anwenden ergibt immer 1, egal welche Sprache führt;
     *     die DE/EN-Untergrenze steckt in beiden Verteilungen und hebt sich auf.  Beispiel Profil de 1,0 im Satz de 0,875 / en 0,125: 0,875.
     * WHY 1 ohne Anteile: Baustein aus, Sprache wirkt nicht.
     */
    fun overlap(profile: Map<String, Double>, exponent: Double): Double {
        if (shares.isEmpty()) return 1.0
        val known: Double = profile.values.sum()
        val matched: Double = profile.entries.sumOf { (language, part) -> minOf(part, shares[language] ?: 0.0) }
        return (matched + maxOf(0.0, 1.0 - known)).pow(exponent)
    }

    /**
     * Aufteilung eines gelernten Punkts auf die Sprachen = Anteile des Satzes, ungekürzt.  Ohne Anteile: leer = Punkt ohne Sprache.
     * WHY ungekürzt: die Untergrenze steht beim Lernen wie beim Anwenden in der Verteilung, [overlap] vergleicht Gleiches mit Gleichem.
     */
    fun learnParts(): Map<String, Double> = shares.filterValues { it > 0.0 }

    companion object {
        val NONE: LanguageShares = LanguageShares(emptyMap())
    }
}

/** Sprachprofil eines gelernten Worts als Text für die Datenbank: "de:0.8,en:0.2"; leer = kein Profil. */
object LanguageProfile {
    fun encode(profile: Map<String, Double>): String? =
        if (profile.isEmpty()) null else profile.entries.joinToString(",") { "${it.key}:${it.value}" }

    /** WHY unlesbare Teile überspringen statt abbrechen: ein Fehler beim Laden würde die ganze Bewertungsschicht abschalten; ohne Profil ist das Wort sprachneutral. */
    fun decode(text: String?): Map<String, Double> = text.orEmpty().split(',').mapNotNull { part ->
        val language: String = part.substringBefore(':', "")
        val share: Double? = part.substringAfter(':', "").toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
        if (language.isEmpty() || share == null) null else language to share
    }.toMap()
}

/**
 * Sprachen eines Vorschlags je Wort: ein Teil je Wort; mehrere bei Mehrwort-Vorschlägen des Originals ("Bach korrekt úr").
 * [common]: Sprachen, in denen alle Wörter mit Sprache stehen (Wörter ohne Sprache, z.B. Namen, zählen nicht); leer = keine gemeinsame.
 * WHY je Wort: der ganze Text steht in keinem Wörterbuch und wäre sonst sprachneutral (Faktor 1), also nie schlechter als ein Wort der Satzsprache.
 */
data class WordLanguages(val parts: List<Set<String>>) {
    val common: Set<String> = parts.filter { it.isNotEmpty() }.reduceOrNull { a, b -> a intersect b } ?: emptySet()

    companion object {
        fun single(languages: Set<String>): WordLanguages = WordLanguages(listOf(languages))
    }
}

/**
 * Sprachlage zum Entscheidungszeitpunkt: [shares] eingefroren, [lookup] fragt die Hauptwörterbücher des Originals:
 * Häufigkeitswert f (0..255) je Sprache, in deren Hauptwörterbuch das Wort steht.
 */
/**
 * [lookup]: Häufigkeitswert f je Sprache ([LanguageSource.frequenciesOf]).
 * [ngramLookup]: f des Worts nach dem Wort davor je Sprache ([LanguageSource.ngramFrequenciesOf]).
 */
class LanguageContext(
    val shares: LanguageShares,
    private val lookup: (String) -> Map<String, Int>,
    private val ngramLookup: (String, String) -> Map<String, Int>,
) {
    /**
     * Sprachen, in deren Hauptwörterbuch [word] steht; auch die klein beginnende Form zählt ("The" am Satzanfang -> "the").
     * Leer bei abgeschaltetem Baustein (ohne Abfrage).
     */
    fun of(word: String): Set<String> = if (shares.shares.isEmpty()) emptySet() else frequencies(word).keys

    /**
     * Häufigkeitswert f je Sprache für [word] oder seine klein beginnende Form (der größere zählt); leer = in keinem Hauptwörterbuch.
     * WHY auch bei abgeschaltetem Baustein Sprache: das Wahrscheinlichkeitsmodell braucht die Häufigkeit unabhängig vom Sprach-Vektor.
     */
    fun frequencies(word: String): Map<String, Int> = withLowerForm(word, lookup)

    /**
     * f von [word] nach [prev] je Sprache (Folgewort-Daten des Wörterbuchs), auch die klein beginnende Form (der größere zählt).
     * Steht das Paar nicht im Wörterbuch, liefert das Original f des Worts allein (Rückfall ohne Abschlag, `ProbabilityUtils::backoff`).
     */
    fun ngramFrequencies(prev: String, word: String): Map<String, Int> = withLowerForm(word) { ngramLookup(prev, it) }

    /** [query] für [word] und seine klein beginnende Form; je Sprache der größere Wert. */
    private fun withLowerForm(word: String, query: (String) -> Map<String, Int>): Map<String, Int> {
        val lower: String = WordForms.lowerFirst(word)
        if (lower == word) return query(word)
        val exact: Map<String, Int> = query(word)
        val lowered: Map<String, Int> = query(lower)
        return (exact.keys + lowered.keys).associateWith { maxOf(exact[it] ?: 0, lowered[it] ?: 0) }
    }

    /** Sprachen je Wort von [text] (an Leerzeichen getrennt); ein einzelnes Wort ergibt genau [of]. */
    fun ofText(text: String): WordLanguages = WordLanguages(text.split(' ').filter { it.isNotEmpty() }.map { of(it) })

    /**
     * Faktor des Grundwerts eines Vorschlags: der kleinste Faktor seiner Wörter ([factor] je Wort).
     * WHY kleinster (Vorgabe Martin, "schwächstes Glied"): ein ungarisches Wort im Mehrwort-Vorschlag macht den ganzen Vorschlag fremdsprachig.
     */
    fun factor(languages: WordLanguages, config: CoreConfig): Double = languages.parts.minOfOrNull { factor(it, config) } ?: 1.0

    /**
     * Faktor des Grundwerts für ein Wort der Wörterbücher [languages]: Überlappung des Satzes mit einem rein [languages]-sprachigen Satz
     * ([LanguageVector.typical]); bei mehreren Wörterbüchern die beste.
     * WHY typischer Satz als Profil: ein Wörterbuch-Wort hat keine Lern-Geschichte; so bekommt es im Satz seiner Sprache Faktor 1,
     *     genau wie ein gelerntes Wort.  WHY 1 ohne Sprache: Namen und eigene Wörter stehen in keinem Wörterbuch und passen in jeden Satz.
     */
    fun factor(languages: Set<String>, config: CoreConfig): Double =
        languages.maxOfOrNull { shares.overlap(LanguageVector.typical(it, shares.shares.keys, config), config.languageWeight) } ?: 1.0

    fun profileFactor(profile: Map<String, Double>, config: CoreConfig): Double = shares.overlap(profile, config.languageWeight)

    companion object {
        /** Ohne Folgewort-Daten. */
        val NO_NGRAMS: (String, String) -> Map<String, Int> = { _, _ -> emptyMap() }

        val NONE: LanguageContext = LanguageContext(LanguageShares.NONE, { emptyMap() }, NO_NGRAMS)
    }
}

object LanguageVector {
    /**
     * Deutsch und Englisch gelten immer als gemischt (README_MBOARD_CORE.md "Regeln"): ihr Anteil fällt nie unter [CoreConfig.languageFloor].
     * WHY feste Liste: Vorgabe Martin, keine Zahl; die Höhe der Untergrenze ist einstellbar.
     */
    val FLOOR_LANGUAGES: Set<String> = setOf("de", "en")

    /**
     * [observations]: Sprach-Mengen der letzten Wörter, neuestes zuerst.  [available]: geladene Sprachen.
     * Ein Wort zählt für jede Sprache, in deren Wörterbuch es steht; das i-te Wort zurück zählt recency^i.
     * Ohne Beobachtung: alle geladenen Sprachen gleich.
     */
    fun of(observations: List<Set<String>>, available: Set<String>, config: CoreConfig): LanguageShares {
        if (available.isEmpty()) return LanguageShares.NONE
        val raw: Map<String, Double> = available.associateWith { language ->
            observations.take(config.languageWindowWords)
                .mapIndexed { index, languages -> if (language in languages) config.languageRecency.pow(index) else 0.0 }
                .sum()
        }
        val total: Double = raw.values.sum()
        val normalized: Map<String, Double> =
            if (total <= 0.0) available.associateWith { 1.0 / available.size } else raw.mapValues { it.value / total }
        return LanguageShares(withFloor(normalized, FLOOR_LANGUAGES.filter { it in available }.toSet(), config.languageFloor))
    }

    /** Anteile eines Satzes, der nur aus Wörtern der Sprache [language] besteht (mit Untergrenze); Profil eines Wörterbuch-Worts. */
    fun typical(language: String, available: Set<String>, config: CoreConfig): Map<String, Double> =
        of(listOf(setOf(language)), available, config).shares

    /**
     * Hebt [floorLanguages] auf mindestens [floor]; die übrigen teilen sich den Rest im alten Verhältnis.
     * WHY Wiederholung: das Verkleinern der übrigen kann die zweite Untergrenzen-Sprache unter [floor] drücken.
     */
    private tailrec fun withFloor(
        shares: Map<String, Double>,
        floorLanguages: Set<String>,
        floor: Double,
        pinned: Set<String> = emptySet(),
    ): Map<String, Double> {
        val low: List<String> = floorLanguages.filter { it !in pinned && (shares[it] ?: 0.0) < floor }
        if (low.isEmpty()) return shares
        val nowPinned: Set<String> = pinned + low
        val freeTotal: Double = shares.filterKeys { it !in nowPinned }.values.sum()
        // nur Untergrenzen-Sprachen geladen und beide darunter: unmöglich, solange floor < 1 / Anzahl (CoreConfig prüft)
        if (freeTotal <= 0.0) return shares
        val scale: Double = (1.0 - nowPinned.size * floor) / freeTotal
        return withFloor(shares.mapValues { (language, share) -> if (language in nowPinned) floor else share * scale }, floorLanguages, floor, nowPinned)
    }
}

/** Sprach-Mengen der zuletzt übernommenen Wörter (nur Arbeitsspeicher, kein Text). */
class LanguageTracker {
    private val recent: ArrayDeque<Set<String>> = ArrayDeque()

    /** Wort übernommen.  Wörter ohne Sprache (in keinem Wörterbuch) sagen nichts aus und zählen nicht. */
    @Synchronized
    fun push(languages: Set<String>) {
        if (languages.isEmpty()) return
        recent.addFirst(languages)
        while (recent.size > LIMIT) recent.removeLast()
    }

    /** Neuestes zuerst. */
    @Synchronized
    fun snapshot(): List<Set<String>> = recent.toList()

    @Synchronized
    fun clear() {
        recent.clear()
    }

    companion object {
        /** Größtes einstellbares Fenster ([CoreConfig.languageWindowWords]). */
        const val LIMIT: Int = 20
    }
}
