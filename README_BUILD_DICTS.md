# Wörterbücher bauen (Best Practices)

Wie MBoard-Wörterbücher (`main_<sprache>_mboard.dict`) entstehen und was dabei gelernt wurde.  Erstes Beispiel: Deutsch (`tools/dict/`, Branch `dict-de`).  Für eine neue Sprache: dieses Vorgehen übernehmen, § „Neue Sprache“ beachten.

## Ablauf

1. **Lauf nur in GitHub Actions** (Workflow „Dict DE“, nur manuell).  WHY: Korpus-Server (Leipzig, Codeberg) sind aus der Claude-Cloud gesperrt; Artefakt-Downloads auch → Ergebnis wird in `results/` des Branches committet.
2. `download.py`: Basis-Wortliste (HeliBoard `main_<sprache>.combined`), dicttool, Hunspell, Korpora → Actions-Cache (Schlüssel = Hash von `download.py`; Änderung = alles neu laden, ~10 min).
3. `build.py`: Durchlauf 1 zählt unbekannte Wörter → Filter → Kandidatenliste.  Durchlauf 2 zählt Wörter + Paare über alle Quellen in EINER Skala.  Dann je Variante Wörterbuch bauen, auf Größe kürzen, prüfen, messen.
4. **Erst diagnostizieren, dann bauen:** Option „diagnose“ (~30 min) liefert nur `candidates.tsv.gz` + `filter_report.json`.  WHY: Schwellen nach Daten wählen statt raten.
5. Jede Entscheidung über Wortmengen mit Messwerten aus `report.json` → „varianten“ treffen (s. Paare gegen Wörter).

## Format-Grenzen (harte Fallen)

- **Wörterbuch-Körper < 16 MiB.**  Format v2 speichert Abstände mit 3 Byte; dicttool kürzt größere still → App-Absturz (SIGABRT in `NgramListenerForPrediction::onVisitEntry`).  `build.py` kürzt Paare bis unter die Grenze, `check_dict.py` prüft.  Zwei Wörterbücher für eine Sprache als Ausweg: verworfen (HeliBoard nutzt sie nicht zusammen, Aussage Martin 2026-12).
- Nur Wortpaare, keine 3er-Ketten (Format v2).
- Wort-IDs < 2^21 (`ID_BITS`).
- Folgewort-`f` kodiert P(b|a) in den 16 Stufen der Engine (`probability_utils.h`).

## Quellen und Lizenzen

Repo ist öffentlich → nur Quellen, deren Lizenz die Weitergabe abgeleiteter Häufigkeiten erlaubt.  Namensnennung im Wörterbuch-Text/README.
| Quelle | Lizenz | Status |
|---|---|---|
| Leipzig Corpora Collection (news, web, wikipedia, mixed; auch `deu-ch`, `deu-at`) | CC BY | genutzt; CH/AT möglich |
| OpenSubtitles2024 (OPUS) | ODC-BY | genutzt (Umgangssprache) |
| HeliBoard `main_<sprache>` | wie HeliBoard-Dictionaries | Basis-Wortliste + Attribute |
| Hunspell (LibreOffice) | GPL/LGPL/MPL je Sprache | nur als Filter, nicht ausgeliefert |
| FineWeb-2 | ODC-BY | Reserve, falls mehr Text nötig (sehr groß, nur Ausschnitt) |
| Wikipedia-Dump, Wiktionary | CC BY-SA | kaum Mehrwert (Leipzig enthält Wikipedia; Wiktionary ohne Häufigkeiten) |
| DeReWo (IDS) | kommerzielle Nutzung verboten | verworfen: unvereinbar mit GPL |
| Google Books Ngrams | widersprüchlich (CC BY 3.0 vs. CC BY-NC-SA) | verworfen, solange unklar |

## Zählung

- Eine Zählung über alle Quellen = eine Häufigkeitsskala.  Quellgruppen so gewichtet, dass jede etwa die Hälfte beiträgt (ganzzahlig).
- Jede 50. Zeile = Testsatz, nie gezählt → Trefferquote (echtes Folgewort unter Top-3 / in der Liste) und Anteil unbekannter Wörter.
- Satzanfang: großgeschriebenes Wort → Kleinform, falls bekannt; unbekannte Wörter am Satzanfang zählen nicht als Kandidat.

## Neue Wörter

**Mehr Text hilft wenig, der Filter entscheidet.**  Diagnose DE 2026-12: 1,35 Mrd. Tokens, ~7 % der Testwörter unbekannt; alter Filter nahm nur 1.085 Wörter auf.
- **Nicht nur Hunspell:** lehnte 92 % der häufigen unbekannten Wörter ab, auch echte (Komposita, Umgangssprache, Apostroph-Formen).
- **Großformen bekannter Wörter** („Sie“, „Hause“) fehlten ganz → Paare wie „haben Sie“ nie gezählt.  Regel: Groß-/Kleinvariante eines bekannten Worts nur ab 5 % von dessen Anzahl (trennt „Sie“ von „Die“ nach Doppelpunkt).
- Filter (`word_filter.py`, getestet): raus GROSSBUCHSTABEN, Englisch (Hunspell en_US), Umschrift (ae/ue/ss), Tippfehler (Nachbarwort 1 Fehler entfernt ≥ 50× häufiger, Endungen ausgenommen); Großgeschriebenes nur als Kompositum aus bekannten Teilen oder laut Hunspell (hält Namen draußen).
- Mindestens 2 Treffer in Leipzig.  WHY: reine Untertitel-Wörter sind oft Namen oder Vulgäres.
- Neue Wörter `possibly_offensive` → gelten als gültig, werden bei aktivem Filter aber nicht vorgeschlagen.
- **KI-Durchsicht (DE 2026-12, umgesetzt):** Grauzone ab 10 Treffern (131.000 Wörter: mögliche Namen, Komposita, „englisch“, „tippfehler“, Bindestrich/Apostroph, `ok_klein`) alphabetisch in 27 Pakete à 5.000 → je 1 Sonnet-Subagent nach `tools/dict/review_rules.md`; Ausgabe nur Abweichungen von der Heuristik.  Ergebnis `tools/dict/review_add.txt` (11.900) / `review_drop.txt` (4.800), der Bau liest sie (`load_review`, überstimmt den Filter).  WHY Listen: wiederholbar, von Hand korrigierbar, gelten unabhängig von der Schwelle.
  - Kosten: ~190.000 Tokens je 5.000 Wörter (≈ 38 je Wort), 3× mehr als geschätzt → vorher an einem Paket messen.
  - Sonnet markiert unsichere Wörter (~0,3 %) separat → Opus entscheidet sie.  Erst ab Paket 19 eingeführt.
  - Opus-Stichprobe 500 Wörter blind: 12,4 % Abweichung (Ziel < 3 % verfehlt).  Muster: Sonnet lehnt kleine Orte, Vornamen und Anglizismen ab, die laut Regeln rein sollen (50 von 62); umgekehrt nur 12.  Folge: Fehler sind überwiegend fehlende seltene Wörter, kaum falsche.  Nächstes Mal: Regeln zu Orten/Vornamen mit mehr Beispielen oder Opus für Großgeschriebenes.
  - Namen-Regel (Empfehlung, unbestätigt): häufige Vornamen und Orte rein, Nachnamen und Filmfiguren raus.
  - Beispiel Korrektheit: „Benützung“ = süddeutsch/österreichisch/schweizerisch korrekt, kein Fehler.

## Paare gegen Wörter

- Kürzen der seltensten Paare kostet kaum Trefferquote (DE: 3,48 Mio. → 1,38 Mio. Paare, Trefferquote fast gleich).
- Neue Wörter verdrängen Paare.  Ein Lauf misst das: Varianten mit verschiedener Mindestanzahl (`NEW_WORD_VARIANTS`, plus „keine neuen Wörter“) aus derselben Zählung, je Paare, Trefferquote, Anteil unbekannter Wörter.  Ausgeliefert wird `NEW_WORD_FINAL`.

## Neue Sprache

Anpassen: Basis-Wortliste, Leipzig-Korpusnamen (`<iso3>_…`), OPUS-Sprache, Hunspell-Datei.  Prüfen, ob Regeln passen: Groß-/Kleinregel und Kompositum-Regel sind deutsch-spezifisch; Englisch-Filter entfällt für Englisch selbst.  Lizenzen je Quelle neu prüfen.

## Fallen

- Push auf einen Arbeitszweig startet „MBoard APK“ (nur `dict-de` ausgenommen) → Lauf abbrechen oder direkt auf `dict-de` arbeiten.
- Kandidaten-Anzahlen seltener Wörter leicht zu niedrig (Einmal-Vorkommen werden zwischendurch verworfen, Speicher).
