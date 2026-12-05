# Wörterbücher bauen (Best Practices)

Wie MBoard-Wörterbücher (`main_<sprache>_mboard.dict`) entstehen und was dabei gelernt wurde.  Sprachen: Deutsch, Englisch (`tools/dict/`, Branch `dict-de`).  Alles Sprachabhängige steht in `tools/dict/languages.py`; neue Sprache → § „Neue Sprache“.

## Ablauf

1. **Lauf nur in GitHub Actions** (Workflow „Dict“, Datei `dict-de.yml`, nur manuell, Eingabe `lang`).  WHY: Korpus-Server (Leipzig, Codeberg, OPUS) sind aus der Claude-Cloud gesperrt; Artefakt-Downloads auch → Ergebnis wird in `results/<sprache>/` des Branches committet.
2. `download.py`: Basis-Wortliste (HeliBoard `main_<sprache>.combined`), dicttool, Hunspell, Korpora → Actions-Cache (Schlüssel = Sprache + Hash von `download.py` und `languages.py`; Änderung = alles neu laden, DE ~10 min, EN ~18 min).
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
| OpenSubtitles2024 (OPUS) | ODC-BY | genutzt (Umgangssprache); EN nur jede 4. Zeile (1,14 Mrd. Zeilen, 4× DE) |
| HeliBoard `main_<sprache>` | wie HeliBoard-Dictionaries | Basis-Wortliste + Attribute |
| Hunspell (LibreOffice) | GPL/LGPL/MPL je Sprache | nur als Filter, nicht ausgeliefert |
| FineWeb-2 | ODC-BY | Reserve, falls mehr Text nötig (sehr groß, nur Ausschnitt) |
| Wikipedia-Dump, Wiktionary | CC BY-SA | kaum Mehrwert (Leipzig enthält Wikipedia; Wiktionary ohne Häufigkeiten) |
| DeReWo (IDS) | kommerzielle Nutzung verboten | verworfen: unvereinbar mit GPL |
| Google Books Ngrams | widersprüchlich (CC BY 3.0 vs. CC BY-NC-SA) | verworfen, solange unklar |
| EN: BNC, COCA, Reddit-Dumps | Lizenz verbietet Weitergabe bzw. unklar | verworfen |
| EN: Project Gutenberg | gemeinfrei | verworfen: Sprache 19. Jh., schadet Tastatur-Häufigkeiten |

EN-Leipzig (2026-12 vorhanden): `eng_news` 2025/24/23/20/19/18, `eng_newscrawl-public_2018`, `eng_wikipedia_2016`, `eng_web_2014`; `eng-us_web`, `eng-com_web`, `eng_mixed-typical` gibt es nicht als 1M.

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
- **KI-Durchsicht (DE 2026-12, umgesetzt):** Grauzone ab 10 Treffern (131.000 Wörter: mögliche Namen, Komposita, „englisch“, „tippfehler“, Bindestrich/Apostroph, `ok_klein`) alphabetisch in 27 Pakete à 5.000 → je 1 Sonnet-Subagent nach `tools/dict/review/<sprache>/rules.md`; Ausgabe nur Abweichungen von der Heuristik.  Ergebnis `review/<sprache>/add.txt` / `drop.txt` (DE 11.900 / 4.800), der Bau liest sie (`load_review`, überstimmt den Filter).  WHY Listen: wiederholbar, von Hand korrigierbar, gelten unabhängig von der Schwelle.  Pakete schneidet `review_batches.py`.
  - Kosten: ~190.000 Tokens je 5.000 Wörter (≈ 38 je Wort), 3× mehr als geschätzt → vorher an einem Paket messen.
  - Sonnet markiert unsichere Wörter (~0,3 %) separat → Opus entscheidet sie.  Erst ab Paket 19 eingeführt.
  - Opus-Stichprobe 500 Wörter blind: 12,4 % Abweichung (Ziel < 3 % verfehlt).  Muster: Sonnet lehnt kleine Orte, Vornamen und Anglizismen ab, die laut Regeln rein sollen (50 von 62); umgekehrt nur 12.  Folge: Fehler sind überwiegend fehlende seltene Wörter, kaum falsche.  Nächstes Mal: Regeln zu Orten/Vornamen mit mehr Beispielen oder Opus für Großgeschriebenes.
  - Namen-Regel (Empfehlung, unbestätigt): häufige Vornamen und Orte rein, Nachnamen und Filmfiguren raus.
  - Beispiel Korrektheit: „Benützung“ = süddeutsch/österreichisch/schweizerisch korrekt, kein Fehler.
- **KI-Durchsicht EN (2026-12):** Großgeschriebenes ab 20 Treffern (58.000, fast nur Namen) → Opus, Kleingeschriebenes ab 10 (39.000) → Sonnet; Sonnet-Unsichere (108) + 500er-Stichprobe → Opus entscheidet endgültig.  Ergebnis 6.464 rein, 4.389 raus.
  - Kosten gemessen: Opus ~120.000–140.000 Tokens je 5.000 Wörter (≈ 26 je Wort), Sonnet ~180.000–190.000 (≈ 37).  Opus ist bei Namen genauer UND braucht weniger Tokens.
  - Stichprobe Sonnet gegen Opus: 8,8 % Abweichung (DE 12,4 %), jetzt beidseitig (19 zu viel, 25 zu wenig).  Sonnet hält ausdrückliche Regeln nicht immer ein („callin“, „calibre“ aufgenommen).  Nächstes Mal: alles mit Opus erwägen.
  - Heuristik „tippfehler“ trifft auch echte Wörter (ok, shh, cmd, env) → gehört in die Grauzone.  Seltene echte Wörter nahe an häufigen („wether“/„whether“) sind unkritisch: das Wahrscheinlichkeitsmodell korrigiert nach Häufigkeit (`README_MBOARD_MODELL.md`).
  - EN-Entscheidungen: Ziel en-US → britische Schreibungen raus (eigenes en-GB-Wörterbuch existiert); Kurzformen ohne Apostroph (dont, im) und ohne g (goin) raus, damit die Tastatur sie korrigiert.

## Ergebnisse

| | DE (Lauf 6) | EN (Lauf 8) |
|---|---|---|
| Basis HeliBoard: Wörter / Paare | 1.343.314 / 140.208 | 160.715 / 481.875 |
| Neue Wörter (ab 10) | 49.355 | 58.239 |
| Paare | 1.386.772 | 1.568.348 |
| Folgewort unter Top-3 (News / Untertitel), alt → neu | 5,6 → 18,9 % / 6,7 → 21,1 % | 13,4 → 25,3 % / 16,1 → 25,3 % |
| Folgewort in Liste, alt → neu | 5,6 → 33,1 % / 6,7 → 38,4 % | 13,4 → 39,9 % / 16,1 → 45,2 % |
| Unbekannte Testwörter, alt → neu | 6,9 → 5,1 % / 7,2 → 4,0 % | 7,6 → 3,9 % / 6,6 → 5,5 % |
| Dateigröße | 16,1 MB | 7,7 MB |

## Paare gegen Wörter

- Kürzen der seltensten Paare kostet kaum Trefferquote (DE: 3,48 Mio. → 1,38 Mio. Paare, Trefferquote fast gleich).
- EN 2026-12 (Lauf 8): Grenze nicht erreicht (Körper 7,7 MB von 16 MiB) → Paare begrenzen nur `PAIR_MIN_COUNT`/`PAIR_MIN_PROB`/`MAX_NEXT`.  Reserve für mehr Folgewörter je Wort ungenutzt (nicht gemessen).
- Neue Wörter verdrängen Paare.  Ein Lauf misst das: Varianten mit verschiedener Mindestanzahl (`NEW_WORD_VARIANTS`, plus „keine neuen Wörter“) aus derselben Zählung, je Paare, Trefferquote, Anteil unbekannter Wörter.  Ausgeliefert wird `NEW_WORD_FINAL`.

## Neue Sprache

Eintrag in `tools/dict/languages.py` (Basis-Wortliste, Leipzig-Korpusnamen `<iso3>_…`, OPUS-Sprache, Hunspell, Filter-Schalter, Grauzone) + Option im Workflow + `review/<sprache>/rules.md`.  Lizenzen je Quelle neu prüfen.  Erst Diagnose, dann KI-Durchsicht, dann Bau.
- Kompositum-Regel und Umschrift nur DE (EN: aus).  Fremdsprachfilter (DE: Hunspell en_US) für EN aus.
- Basis-Dateiname in aosp-dictionaries nicht aus der Cloud prüfbar → `base_wordlists` probiert Kandidaten; EN = `main_en_US.combined` (160.715 Wörter, 481.875 Paare).
- Groß-Kleinregel gilt vor Apostroph-/Bindestrich-Regel („Don't“ = Großform von „don't“).  EN: Großformen wie „New“, „United“ werden aufgenommen → Paare „New York“ zählen.

## Fallen

- Push auf einen Arbeitszweig startet „MBoard APK“ (nur `dict-de` ausgenommen) → Lauf abbrechen oder direkt auf `dict-de` arbeiten.
- Workflow-Datei heißt `dict-de.yml`, obwohl sprachunabhängig: umbenannte, nur manuell startbare Workflows sind per API nicht startbar (404), solange sie nicht auf `main` liegen.
- EN-Laufzeit: Download ~18 min, Diagnose ~45 min, Bau ~2 h 45 min.
- Kandidaten-Anzahlen seltener Wörter leicht zu niedrig (Einmal-Vorkommen werden zwischendurch verworfen, Speicher).
