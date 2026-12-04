// Text eines Protokoll-Eintrags, gleich für Anzeige und "Kopieren".
// WHY hier statt in Android-Ressourcen: eine Quelle für Liste und Zwischenablage, testbar ohne Android; Debug-Text, keine Übersetzung.
package io.github.martin27222.mboard.core

import java.util.Locale

object DecisionLogText {
    private val LOCALE: Locale = Locale.GERMANY

    /** So viele Kandidaten des Wahrscheinlichkeitsmodells je Eintrag (schwerste zuerst).  WHY: bis 20 Vorschläge + eigene Wörter machen den Eintrag sonst unlesbar. */
    private const val PROBABILITY_LINES: Int = 8

    /** Erste Zeile: Getipptes → Übernommenes und Art.  [time]: Uhrzeit, von der Android-Seite formatiert. */
    fun title(entry: LogEntry, time: String): String =
        "$time  ${entry.input.typed} → ${entry.committed}  (${kindText(entry.kind)})"

    /** Alle weiteren Zeilen. */
    fun details(entry: LogEntry): List<String> {
        val input: DecisionInput = entry.input
        val original: OriginalView = entry.original
        val head: List<String> = listOf(
            "Entscheidung (${modelText(entry.report.model)}): ${verdictText(entry.report)}",
            "Vergleich (${modelText(entry.comparison.model)}): ${verdictText(entry.comparison)}",
            "Rechenzeit: ${entry.decideMicros} µs letzter Tastendruck, ${entry.slowestMicros} µs langsamster im Wort",
            "Getippt: ${yesNo(input.typedInDictionary, "im Wörterbuch", "nicht im Wörterbuch")}" +
                " | Satzanfang: ${yesNo(input.atSentenceStart, "ja", "nein")} | App: ${appModeText(input.appMode)}",
            "Sprache: ${sharesText(entry.report.languages)} | Getipptes: ${languagesText(entry.typedLanguages)}" +
                " | Wort davor: ${input.prevWord?.let { "„$it“" } ?: "keins"}",
            "Original: korrigiert ${yesNo(original.hasCorrection, "ja", "nein")}" +
                " | Vorprüfung ${yesNo(original.allowsCorrection, "erlaubt", "verbietet")}" +
                " | Schwelle norm. ${original.threshold?.let { num(it.toDouble(), 3) } ?: "aus"}" +
                " | Score-Grenze ${original.scoreLimit}",
        )
        val suggestions: List<String> = original.suggestions.mapIndexed { index, s ->
            "  ${index + 1}. ${s.word}  Score ${s.score}  norm. ${num(s.normalizedScore.toDouble(), 3)}  (${s.source})" +
                "  Sprache ${wordLanguagesText(entry.suggestionLanguages[s.word] ?: WordLanguages(emptyList()))}"
        }
        val own: List<String> = entry.similarOwn.map { o ->
            "  ${o.word}  ${typoText(o.distance, o.typoFactor, o.edits)}  Score ${scaledText(o.personalScore, o.scaledScore)} ×${num(o.profileFactor, 2)}" +
                " (${profileText(o.profile)})  Paar ${num(o.pairScore, 2)}" +
                "  Sprache ×${num(o.languageFactor, 2)}  Gewicht ${num(o.weight, 4)} → ${ownStatusText(o.status)}"
        }
        val points: DecisionReport = listOf(entry.report, entry.comparison).first { it.model == ScoringModel.POINTS }
        val probability: DecisionReport = listOf(entry.report, entry.comparison).first { it.model == ScoringModel.PROBABILITY }
        return head + fingerLines(input) +
            "Vorschläge Original (Punkte-Modell wiegt Platz 1 und je Sprache den ersten, Wahrscheinlichkeit alle):" + suggestions.ifEmpty { listOf("  keine") } +
            probabilityLines(probability) +
            "Punkte-Modell, Kandidaten (Gewicht = Tippfehler-Faktor × (Sprache + Score × Profil + Paar-Bonus × Paar), Score/Paar nach Umrechnung →):" +
            pointsLines(points) +
            "Eigene ähnliche Wörter (Punkte-Modell): ${ownBlockText(entry.ownBlock)}" + own.ifEmpty { listOf("  keine") }
    }

    private fun pointsLines(report: DecisionReport): List<String> = report.candidates.map { w ->
        val c: Candidate = w.candidate
        "  ${c.word} [${sourceText(c.source, c.rank)}]  ${typoText(c.distance, c.typoFactor, c.edits)}  Score ${scaledText(c.personalScore, w.scaledScore)} ×${num(w.profileFactor, 2)}" +
            " (${profileText(c.profile)})  Paar ${scaledText(c.pairScore, w.scaledPair)}" +
            "  Sprache ${wordLanguagesText(c.languages)} ×${num(w.languageFactor, 2)}  Gewicht ${num(w.weight, 4)}"
    }.ifEmpty { listOf("  keine gewogen") }

    /**
     * z.B. "Wahrscheinlichkeit: Getipptes H 1,2e-09 (…) Gewicht 1,2e-09, korrigiert ab 2,4e-09, N 20000" und je Kandidat
     * "  sondern [Original Platz 1]  Vertippen 6,7e-03 (s statt a 0,17 %)  H 2,7e-04 (…)  Gewicht 1,8e-06".
     */
    private fun probabilityLines(report: DecisionReport): List<String> {
        val details: ProbabilityDetails = (report.details as? ModelDetails.Probability)?.details
            ?: return listOf("Wahrscheinlichkeit: nicht gerechnet (Regel davor entschied)")
        val prevText: String = details.prev?.let { ", nach \"$it\" (Paare ${num(details.pairsAfterPrev, 2)})" } ?: ""
        val typed: String = "Wahrscheinlichkeit (Gewicht = Vertippen × H; H₀ = (eigen + α × Wörterbuch) ÷ (N + α), " +
            "mit Wort davor (Paar + Kp × H₀) ÷ (Paare + Kp), dazu B × bewusst ÷ (N + α)): " +
            "Getipptes ${frequencyText(details.typed)} Gewicht ${sci(details.typedWeight)}, korrigiert ab ${sci(details.threshold)}, " +
            "N ${num(details.ownTotal, 0)}$prevText, so gemeint ${percent(details.certainty)}"
        val candidates: List<String> = details.candidates.take(PROBABILITY_LINES).map { c ->
            "  ${c.word} [${sourceText(c.source, c.rank)}]  Vertippen ${sci(c.typo.factor)}" +
                (if (c.typo.edits.isEmpty()) "" else " (${c.typo.edits.joinToString(", ") { "${it.edit.label} ${percent(it.factor)}" }})") +
                (if (c.correctionPoints > 0.0) " Korrektur-Paar ${num(c.correctionPoints, 2)}" else "") +
                "  ${frequencyText(c.frequency)}  Gewicht ${sci(c.weight)}"
        }
        return listOf(typed) + candidates.ifEmpty { listOf("  keine Kandidaten") }
    }

    /** z.B. "H 2,7e-04 (eigen 1,00, Wörterbuch de 0,027 %, Paar 2,00)". */
    private fun frequencyText(f: Frequency): String {
        val parts: List<String> = listOfNotNull(
            "eigen ${num(f.own, 2)}",
            if (f.family > 0.0) "Familie ${num(f.family, 2)}" else null,
            if (f.conscious > 0.0) "bewusst ${num(f.conscious, 2)}" else null,
            f.dictionaryLanguage?.let { "Wörterbuch $it ${percent(f.dictionary)}" + if (f.dictionaryAfterPrev) " nach Wort davor" else "" } ?: "kein Wörterbuch",
            f.pair?.let { "Paar ${num(it, 2)}" },
        )
        return "H ${sci(f.value)} (${parts.joinToString(", ")})"
    }

    private fun sci(value: Double): String = String.format(LOCALE, "%.2e", value)

    private fun percent(share: Double): String = String.format(LOCALE, "%.3g %%", share * 100.0)

    private fun verdictText(report: DecisionReport): String =
        "${decisionText(report.decision)} – ${reasonText(report.reason)}" + yesNo(report.capitalized, " – am Satzanfang großgeschrieben", "")

    private fun modelText(model: ScoringModel): String = when (model) {
        ScoringModel.POINTS -> "Punkte"
        ScoringModel.PROBABILITY -> "Wahrscheinlichkeit"
    }

    /**
     * Zeile der Seite "Gelernter Finger-Versatz", z.B. "s  400 Tipps  Versatz +0,19|-0,05  Streuung 0,30|0,25  w 0,93|0,93".
     * Versatz = Stufe 1 (Taste allein), wie er ohne Taste davor wirkt.
     */
    fun fingerSummary(summary: FingerKeySummary): String {
        val w: String = summary.offset.levels.firstOrNull()?.let { "  w ${num(it.weightX, 2)}|${num(it.weightY, 2)}" } ?: ""
        return "${summary.key}  ${num(summary.n, 0)} Tipps  Versatz ${signedPair(summary.offset.x, summary.offset.y)}" +
            "  Streuung ${pair(summary.sdX, summary.sdY)}$w"
    }

    /**
     * Zeile je Taste davor unter [fingerSummary], z.B. "nach a  12 Tipps  Mittel +0,40|+0,02  wirkt +0,30|+0,01".
     * Mittel = eigene Tipps (Stufe 3); wirkt = Versatz beim Tippen nach allen Stufen.
     */
    fun fingerPrev(prev: FingerPrevSummary): String {
        val label: String = if (prev.prev == FingerOffsets.WORD_START) "Wortanfang" else "nach ${prev.prev}"
        return "$label  ${num(prev.n, 0)} Tipps  Mittel ${signedPair(prev.meanX, prev.meanY)}  wirkt ${signedPair(prev.offset.x, prev.offset.y)}" +
            yesNo(prev.offset.capped, " (begrenzt)", "")
    }

    /** Ein Eintrag als Klartext (Titel + Details).  WHY eigene Funktion: Einzel- und Gesamt-Kopie nutzen dasselbe Format. */
    fun entryText(entry: LogEntry, time: String): String = (listOf(title(entry, time)) + details(entry)).joinToString("\n")

    /** Ganzes Protokoll als Text, neuester Eintrag zuerst. */
    fun all(entries: List<LogEntry>, timeOf: (Long) -> String): String =
        entries.joinToString("\n\n") { item -> entryText(item, timeOf(item.timeMs)) }

    private fun num(value: Double, decimals: Int): String = String.format(LOCALE, "%.${decimals}f", value)

    /** z.B. "Abstand 2 ×0,1250 (m statt n ×0,50 Finger 0,5 Tasten, h statt g ×0,25)". */
    private fun typoText(distance: Int, factor: Double, edits: List<WeighedEdit>): String =
        "Abstand $distance ×${num(factor, 4)}" + if (edits.isEmpty()) "" else " (${edits.joinToString(", ") { editText(it) }})"

    private fun editText(edit: WeighedEdit): String =
        "${edit.edit.label} ×${num(edit.factor, 2)}" + (edit.keyDistance?.let { " Finger ${num(it, 1)} Tasten" } ?: "")

    /**
     * Je Buchstabe mit Finger-Versatz eine Zeile, z.B.
     * "  n nach a: roh 6,85|2,40 − Versatz +0,35|−0,10 → 6,50|2,50  (S1 n 400 w 0,98|0,97, S2 n 60 w 0,87|0,85, S3 n 12 w 0,57|0,55)".
     * Werte in Tasten, x|y.  Leer, wenn kein Buchstabe verschoben wurde.
     */
    private fun fingerLines(input: DecisionInput): List<String> {
        val touch: TouchInput = input.touch ?: return emptyList()
        val lines: List<String> = input.typed.indices.mapNotNull { index ->
            val offset: OffsetEstimate = touch.offsets.getOrNull(index)?.takeIf { it.levels.isNotEmpty() } ?: return@mapNotNull null
            val point: KeyPoint = touch.points.getOrNull(index) ?: return@mapNotNull null
            val raw: KeyPoint = touch.raw(index) ?: return@mapNotNull null
            val prev: String = if (index == 0) "Wortanfang" else "nach ${input.typed[index - 1].lowercaseChar()}"
            val levels: String = offset.levels.joinToString(", ") { l ->
                "S${l.level} n ${num(l.n, 0)} w ${num(l.weightX, 2)}|${num(l.weightY, 2)}"
            }
            "  ${input.typed[index].lowercaseChar()} $prev: roh ${pair(raw.x, raw.y)} − Versatz ${signedPair(offset.x, offset.y)}" +
                " → ${pair(point.x, point.y)}${yesNo(offset.capped, " (begrenzt)", "")}  ($levels)"
        }
        return if (lines.isEmpty()) emptyList() else listOf("Finger-Versatz (Tasten, x|y):") + lines
    }

    private fun pair(x: Double, y: Double): String = "${num(x, 2)}|${num(y, 2)}"

    private fun signedPair(x: Double, y: Double): String = "${String.format(LOCALE, "%+.2f", x)}|${String.format(LOCALE, "%+.2f", y)}"

    private fun yesNo(value: Boolean, yes: String, no: String): String = if (value) yes else no

    /** Anteile absteigend, z.B. "de 80 %, en 20 %". */
    private fun sharesText(languages: LanguageShares): String = percentText(languages.shares).ifEmpty { "aus" }

    /** Sprachprofil der gelernten Punkte, z.B. "Profil de 80 %, en 20 %". */
    private fun profileText(profile: Map<String, Double>): String = percentText(profile).ifEmpty { "ohne" }.let { "Profil $it" }

    private fun percentText(parts: Map<String, Double>): String =
        parts.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.key} ${num(it.value * 100.0, 0)} %" }

    private fun languagesText(languages: Set<String>): String = languages.sorted().joinToString("+").ifEmpty { "–" }

    /** Ein Wort wie [languagesText]; Mehrwort-Vorschlag je Wort, z.B. "de / de+hu / hu". */
    private fun wordLanguagesText(languages: WordLanguages): String =
        if (languages.parts.size <= 1) languagesText(languages.common) else languages.parts.joinToString(" / ") { languagesText(it) }

    /** Gelernte Punkte und, falls umgerechnet ([CoreConfig.scoreScale]), der Wert im Gewicht: "79,16→8,90". */
    private fun scaledText(raw: Double, scaled: Double): String =
        if (scaled == raw) num(raw, 2) else "${num(raw, 2)}→${num(scaled, 2)}"

    private fun sourceText(source: CandidateSource, rank: Int): String = when (source) {
        CandidateSource.TYPED -> "getippt"
        CandidateSource.ORIGINAL -> "Original Platz ${rank + 1}"
        CandidateSource.OWN -> "eigen"
    }

    private fun kindText(kind: CommitKind): String = when (kind) {
        CommitKind.TYPED -> "getippt"
        CommitKind.PICKED -> "Vorschlag angetippt"
        CommitKind.DECIDED -> "von der Tastatur entschieden"
    }

    private fun decisionText(decision: Decision): String = when (decision) {
        Decision.KeepTyped -> "Getipptes bleibt"
        Decision.UseOriginal -> "Original entscheidet"
        is Decision.Correct -> "korrigieren auf „${decision.word}“"
    }

    private fun reasonText(reason: DecisionReason): String = when (reason) {
        DecisionReason.SCORING_OFF -> "Bewertung ausgeschaltet"
        DecisionReason.APP_BLOCKS_CORRECTION -> "App-Ausnahme „nicht korrigieren“"
        DecisionReason.CORRECTION_NOT_ALLOWED -> "Feld/Zustand erlaubt keine Autokorrektur"
        DecisionReason.INTENDED_RETYPE -> "Korrektur gelöscht und neu getippt = Absicht"
        DecisionReason.TYPED_PROTECTED -> "Getipptes geschützt (eigener Score)"
        DecisionReason.NO_CANDIDATE -> "kein Kandidat"
        DecisionReason.TYPED_WINS -> "Getipptes wiegt am meisten (Korrektur wäre andere Sprache)"
        DecisionReason.ORIGINAL_WINS -> "Korrekturziel des Originals wiegt am meisten"
        DecisionReason.ORIGINAL_OTHER_WINS -> "anderer Vorschlag des Originals wiegt am meisten (passt besser zur Satzsprache)"
        DecisionReason.OWN_WINS -> "eigenes Wort wiegt am meisten"
        DecisionReason.ORIGINAL_TOO_WEAK -> "Korrekturziel des Originals unter Mindestgewicht (zu viele Tippfehler)"
        DecisionReason.PROBABLE_CORRECTION -> "Kandidat wiegt mindestens X-mal so viel wie das Getippte"
        DecisionReason.TYPED_PROBABLE -> "kein Kandidat wiegt X-mal so viel wie das Getippte"
    }

    private fun appModeText(mode: AppMode): String = when (mode) {
        AppMode.NORMAL -> "normal"
        AppMode.NO_LEARN -> "nicht lernen"
        AppMode.NO_CORRECT -> "nicht korrigieren"
        AppMode.NO_LEARN_NO_CORRECT -> "nicht lernen, nicht korrigieren"
    }

    private fun ownBlockText(block: OwnCandidateBlock): String = when (block) {
        OwnCandidateBlock.NONE -> "zugelassen"
        OwnCandidateBlock.TYPED_IN_DICTIONARY -> "gesperrt (Getipptes steht im Wörterbuch)"
        OwnCandidateBlock.TOO_SHORT -> "gesperrt (Getipptes zu kurz)"
        OwnCandidateBlock.NOT_ONLY_LETTERS -> "gesperrt (nicht nur Buchstaben)"
        OwnCandidateBlock.SEVERAL_UPPERCASE -> "gesperrt (mehrere Großbuchstaben)"
    }

    private fun ownStatusText(status: OwnStatus): String = when (status) {
        OwnStatus.CANDIDATE -> "Kandidat"
        OwnStatus.SCORE_TOO_LOW -> "Score unter Mindest-Score"
        OwnStatus.WEIGHT_TOO_LOW -> "Gewicht unter Mindestgewicht"
        OwnStatus.BLOCKED -> "gesperrt"
    }
}
