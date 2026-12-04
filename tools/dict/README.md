# DE-Wörterbuch (MBoard)

Baut `main_de_mboard.dict` neu: Wortliste und Attribute aus HeliBoard `main_de`, Häufigkeiten (`f`) und Folgewörter neu gezählt aus Leipzig-Korpora + OpenSubtitles (ein Durchlauf, eine Skala).  Lauf: Workflow „Dict DE" nur manuell (Actions → Dict DE → Run workflow, Branch dict-de) → Artefakt `main_de_mboard` + `report.json` (Trefferquote alt/neu).  Option „diagnose“: nur Kandidatenliste, kein Bau (~30 min).

- **Neue Wörter:** unbekannte Korpus-Wörter, gefiltert durch `word_filter.py` (Groß-/Kleinvariante bekannter Wörter nur ab 5 % Anteil, raus: GROSSBUCHSTABEN, Englisch laut Hunspell en_US, ae/ue-Umschrift, Tippfehler neben 50× häufigerem Wort; Großgeschriebenes nur als Kompositum aus bekannten Teilen oder laut Hunspell de_DE).  WHY nicht nur Hunspell: lehnte 92 % echter Wörter ab (Diagnose 2026-12).  Ergebnis: `candidates.tsv.gz` (jedes unbekannte Wort ab 5 Treffern mit Grund) + `filter_report.json`.
- **Varianten:** ein Lauf baut je Mindestanzahl (`NEW_WORD_VARIANTS`, plus „keine neuen Wörter“) ein Wörterbuch unter der Grenze und misst Paare + Trefferquote + Anteil unbekannter Wörter → `report.json` „varianten“.  Ausgeliefert: `NEW_WORD_FINAL`.  WHY: neue Wörter kosten Platz, den sonst seltene Paare nutzen.
- Testsätze: jede 50. Zeile, nie gezählt.  Trefferquote = Anteil echter Folgewörter unter den Top-3 (bzw. der Liste).
- Folgewort-`f` kodiert P(b|a) in den 16 Stufen der Engine (`probability_utils.h`), statt Rang 1..3 wie im HeliBoard-Skript.
- Nur Wortpaare: Haupt-Wörterbücher (Format v2) kennen keine 3er-Ketten.
- **Größengrenze:** Format v2 speichert Abstände mit max. 3 Byte → Wörterbuch-Körper muss < 16 MiB bleiben.  dicttool kürzt größere Abstände still → Zeiger in Datenmüll → App-Absturz (SIGABRT „stack corruption“ in `NgramListenerForPrediction::onVisitEntry`).  `build.py` kürzt deshalb die Paare (seltenste zuerst) bis unter die Grenze und prüft das Ergebnis mit `check_dict.py` (auch einzeln nutzbar).

## Quellen und Lizenzen

Abgeleitete Häufigkeiten, keine Originaltexte.  Namensnennung Pflicht bei Weitergabe des Wörterbuchs.
- [Leipzig Corpora Collection](https://wortschatz.uni-leipzig.de/en/download) (Universität Leipzig): Download-Korpora unter CC BY.
- [OpenSubtitles2024](https://huggingface.co/datasets/Helsinki-NLP/OpenSubtitles2024) (OPUS, Universität Helsinki): ODC-BY.
- Wortliste und Attribute: HeliBoard `main_de` (s. HeliBoard-Dictionaries).
