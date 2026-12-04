# F5 Wahrscheinlichkeitsmodell

Ergebnis der Grill-Session vom 2026-12-04 (Martin).  Ersetzt die Zeile „Stufe 5“ im Fahrplan (`README_MBOARD_CORE.md`) als Arbeitsgrundlage.

## Ziel

Jeder Kandidat bekommt ein Gewicht = **Wahrscheinlichkeit des Vertippens × Häufigkeit des Worts**.  Eine Skala für eigene Wörter und Wörterbuch-Wörter.  Entfällt im neuen Modell: Grundwert 1, ×0,25 je Fehler, Score-Umrechnung (Wurzel), Schutz ab 1,5 Punkten, beide Mindestgewichte.

## Vorher lesen

`README_MBOARD_CORE.md` (Regeln, Anschlussstellen) | `README_MBOARD_MODELL.md` (Formeln, Startwerte) | `mboard-core/…/Decision.kt`, `Typos.kt`, `Touch.kt`, `FingerOffset.kt`, `PairStore.kt`, `WordStore.kt`, `CoreConfig.kt` | Branch `claude/project-thread-ajnvoo`: `tools/dict/build.py` (Umrechnung Zählung → Häufigkeitswert).

## Feste Entscheidungen

| # | Entscheidung | WHY |
|---|---|---|
| E1 | Das Getippte ist immer Kandidat.  Korrigiert wird, wenn der beste Kandidat mindestens X-mal so viel wiegt (Start X = 2). | Eine Regel statt 4 Sonderregeln.  X > 1, weil eine falsche Korrektur mehr stört als eine fehlende |
| E2 | Bewusste Punkte (Zurücknehmen, Neu-Tippen) zählen B-fach (Start 50), nur wenn das Wort das Getippte ist.  Eigener Zähler je Wort, verblasst gleich. | Vorgabe Martin: über Scores, keine feste Sperre.  Nur fürs Getippte, sonst zöge das Wort fremde Tippfehler an |
| E3 | α = 10.000 (Gewicht des ganzen Wörterbuchs in getippten Wörtern). | Neues Wort hat nach 1 Tipp mehr Punkte als ein mittelhäufiges Wörterbuch-Wort (0,1) |
| E4 | Eigener Zähler „Buchstabe gemeint“ je Buchstabe und je (Buchstabe davor, Buchstabe).  Finger-Versatz bleibt unverändert. | Nenner der Fehlerquote.  Finger-Zähler verblassen anders (Deckel 2.000) und fehlen ohne Fingerpunkt |
| E5 | „Buchstabe statt Buchstabe“ = g × Glockenkurve + (1 − g) × Fehler-Tabelle, g = 0,7 (Vorgabe Martin). | Glockenkurve allein gäbe fernen Tasten fast 0; die Tabelle ist die Untergrenze |
| E6 | Alle Vorschläge des Originals (bis 20) werden gewogen.  Das Urteil „korrigieren ja/nein“ des Originals entfällt.  Kein Bonus für Platz 1; bei Gleichstand gilt seine Reihenfolge. | Tasten-Nähe und Häufigkeit rechnet der Kern jetzt selbst; Bonus = doppelt gezählt.  Verworfen: ö/o als halber Fehler (Martin: nicht relevant) |
| E7 | Eigene Paare und Folgewort-Daten des Wörterbuchs, beides in dieser Stufe. | Vorgabe Martin: Satzzusammenhang wirkt beim getippten Wort |
| E8 | Umschalter Punkte-Modell / Wahrscheinlichkeitsmodell, dauerhaft (Vorgabe Martin).  Protokoll zeigt beide Ergebnisse. | Vergleich im Alltag.  Preis: jede Änderung an der Bewertung für 2 Modelle |
| E9 | Folgefehler-Quote: der 2. und jeder weitere Tippfehler im Wort ist F-mal so wahrscheinlich (Start 3).  Hochzahl λ auf der Häufigkeit als Regler, Start 1. | Tippfehler kommen gehäuft.  Für λ gibt es keinen belegten Wert |
| E10 | Lernen nach Sicherheit: ein getipptes, stehen gelassenes Wort bekommt als Punkt den Anteil „wie sicher war es gemeint“ = Gewicht des Getippten ÷ Summe aller Kandidaten-Gewichte (Werte der Entscheidung, eingefroren).  Bewusste Punkte (E2) immer voll. | Vorgabe Martin: stehen gelassene Tippfehler nur minimal lernen, manuell Korrigiertes deutlich stärker.  Neues Wort ohne ähnlichen Kandidaten → voller Punkt.  Verworfen: feste Grenze 1,5 |

| E11 | Manuelle Korrektur als Signal: Wort übernommen (nicht autokorrigiert), mit der Löschtaste gelöscht, direkt danach ein ähnliches Wort getippt → Korrektur-Paar „getippt → gemeint“ bekommt Punkte (verblasst gleich, eigenes Lern-Tagebuch, Ablage auf `WordStore`).  Das Paar erhöht den Vertippen-Faktor genau dieses Kandidaten (Faktor M je Punkt, Start 7, bewusst kleiner als B = 50, Vorgabe Martin).  Wird die daraus folgende Autokorrektur zurückgenommen, verliert das Paar Punkte. | Vorgabe Martin.  Einziges Signal für „dieses gültige Wort ist bei mir meist ein Tippfehler“ („is“ → „ist“); ohne es lernt nur das Wort-davor-Paar |

## Formeln und Startwerte

→ `README_MBOARD_MODELL.md` (Formeln, Startwerte mit Begründung, Ergebnis des Nachbaus).

## Was bleibt

Kürzel | Satzanfang groß | App-Ausnahmen | „gewolltes Neu-Tippen“ | Sprach-Vektor und Sprachprofil | Punkte 1 / 2 / 2 und Halbwertszeit | Lernen über `Learner` | Finger-Versatz | Punkte-Modell komplett (E8).

## Schritte (je ein PR mit APK)

1. **Häufigkeit und Entscheidung.** (gebaut; Abweichungen: Modell-Wahl als `ScoringModel` + `when` statt Schnittstelle `WeightModel`; Folgefehler F schon hier; Wörterbuch-Umrechnung über Ankerwörter je Wörterbuch, HU nach Rang, s. README_MBOARD_MODELL.md)  `CoreConfig.languageFloor` Standard 0,08 statt 0,125 (Vorgabe Martin, gilt für beide Modelle; README_MBOARD_CORE.md und Tests anpassen).  `WeightModel` mit 2 Umsetzungen (Punkte = heutiger Code, Wahrscheinlichkeit); Kandidaten-Sammlung gemeinsam; Config-Wert `scoringModel`.  Brücke liefert f je Kandidat und Sprache (`Dictionary.getFrequency`, Erweiterung Anschlussstelle 10).  Zähler „bewusst“ als Ablage auf `WordStore` (wie `PairStore`).  Vertippen vorerst nur mit Startquoten.  Protokoll: beide Modelle nebeneinander (nur je übernommenem Wort gerechnet).
2. **Fehler-Modell.** (gebaut, mit 3 und 4 in einem PR, Vorgabe Martin; Abweichungen: Zähler „gemeint“ als eigene Klasse `MeantCounts` auf `WordStore`; Lernen aus Korrekturen schon ab 2 Buchstaben, sonst wäre „is“ → „ist“ nie lernbar; Groß/klein als eigener Schritt, Quote 0,2, Ergebnis der Prüfung von PR 37)  Korrektur-Paare (E11): Erkennung als Erweiterung der Regel „drittes Wort“ auf nicht autokorrigierte Wörter (gleiche Ähnlichkeits-Prüfung).  Zähler „gemeint“ (auf `WordStore`, gelernt unter denselben Bedingungen wie die Fehler-Tabelle, auch bei Punkte-Modell), Quoten, Folgefehler, Glockenkurve.
3. **Paare.** (gebaut; Abweichung: bewusst außerhalb der Paar-Mischung, s. README_MBOARD_MODELL.md)  Summe je Wort davor im `PairStore`; Folgewort-Abfrage über die Brücke (`BinaryDictionary.getNgramProbability`, heute von keiner Klasse des Originals nach außen gegeben → neue Funktion an Anschlussstelle 10).
4. **Abgleich.** (gebaut: Tests, Einstellungs-Seite mit Startwerten und Umrechnung je Sprache, README; offen: Startwerte am Alltag nachstellen.  E10 hier mit umgesetzt, nur beim Wahrscheinlichkeitsmodell)  Fehlfälle als Tests, Startwerte nachstellen, Einstellungen, README (Regeln, Fahrplan, Datenbank-Version).

## Fertig, wenn

Tests im Kern, Wahrscheinlichkeitsmodell mit Startwerten:

| Getippt | Erwartet |
|---|---|
| aondern | sondern (nicht „oder“ mit Score 79) |
| „do that“ mit Tippfehlern, deutsch-englischer Satz | englisches Wort, nicht „döntést“ |
| Nachkorrektur | bleibt (nicht „Bach korrekt úr“) |
| hoer | hier, wenn der Finger nah an „i“ lag |
| wortlämhe | Wortlänge |
| sue (deutscher Satz) | sie |
| is (englischer Satz) / is (deutscher Satz, „ist“ oft genutzt) | bleibt / ist |
| dei, nie zurückgenommen / einmal zurückgenommen | die / bleibt |
| is (deutscher Satz), 2-mal von Hand zu „ist“ geändert | ist |
| neues Wort, 2-mal getippt, kein häufiges Wort in der Nähe | bleibt |
| gültiges „Haus“, eigenes „Hans“ mit wenigen Punkten | bleibt |
| Gerätefälle 2026-12-04 (`DeviceCasesTest`): vertippe (eigenes „vertippen“, „Vertipper“) | bleibt (Wortfamilie) |
| mussnich | muss nicht (eigene Wort-Trennung, Vorgabe Martin 2026-12-04; nur wenn das Paar „muss nicht“ schon getippt wurde) |
| Tastaturlayout (in keinem Wörterbuch, Teile bekannt) | bleibt |
| leben (Leben 3-mal häufiger) | bleibt |
| bearbwiren, Finger auf den Tastengrenzen | bearbeiten |
| warw, Wort davor „richtig“ | war; nach 3 eigenen Paaren „richtig wäre“: wäre (Erwartung Martin: wäre) |
| weiterschauen (nur „Weiterschauen“ im Wörterbuch) | Weiterschauen bei Quote 0,08; bleibt erst ab 0,02 (Erwartung Martin: bleibt) |
| Gerätefälle .109: hoffdentlcih, funtjionieren (gelernte Quoten „zu viel“ ≈ 0,001 %) | hoffentlich, funktionieren (Untergrenze gelernter Quoten) |
| grossen, eigener Tippfehler „hrossen“ gelernt | großen (ss statt ß = 1 Schritt) |

Dazu: Umschalter wirkt ohne Neustart; Protokoll zeigt beide Modelle; Zeitbedarf je Tastendruck auf dem Gerät gemessen.

## Nicht Teil

Neuronale Modelle | 3er-Ketten | Nachkorrektur | Export (Stufe 4).

## Offen / unverifiziert

- E10 gilt für Wort, Paar und Zähler „gemeint“ gemeinsam (`Learner`); Zurücknehmen zieht denselben Anteil wieder ab (Anteil am Wort gemerkt).  Nur beim Wahrscheinlichkeitsmodell; das Punkte-Modell lernt volle Punkte.
- U aus dem Nachbau (`README_MBOARD_MODELL.md`): 10⁻⁸ ließ „wortlämhe“ und „dothst“ stehen, 10⁻¹⁰ korrigiert sie, dafür wird ein unbekannter Name („Xinner“ → „Inner“) einmal korrigiert, bis er zurückgenommen ist (E2).
- Abweichung von der Grill-Annahme „gemessene Quote neues Wort“: die Quote allein reicht nicht, weil sie sich auf unzählige mögliche neue Wörter verteilt → U.
- Skala von f geprüft (2026-12-04, README_MBOARD_MODELL.md "Häufigkeit").  Format des Rückgabewerts von `getNgramProbability` (vermutlich f des Paars, 16 Stufen zwischen f des Worts und 255).
- Zeitbedarf: eigene Wörter werden jetzt bei jedem Wort durchsucht (bisher nur bei unbekanntem Getippten), dazu bis ca. 25 Wörterbuch-Abfragen je Tastendruck und Sprache.
- Startquote 2 %: Größenordnung nach Palin et al. 2019 (Zahl nicht nachgeprüft; misst Fehler nach Korrektur, rohe Tastenfehler liegen vermutlich höher).  Wird durch die eigenen Zähler ersetzt.
- Rechenbeispiele dieser Datei nutzen angenommene Werte (N = 20.000).
