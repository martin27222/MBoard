# MBoard Wahrscheinlichkeitsmodell — Formeln und Startwerte

Zweites Bewertungs-Modell neben dem Punkte-Modell (Umschalter).  Entscheidungen, Schritte, Fertig-Kriterium: `plans/F5_wahrscheinlichkeitsmodell.md`.  Regeln des Punkte-Modells: `README_MBOARD_CORE.md`.
Stand: Schritte 1–4 gebaut: Häufigkeit und Entscheidung (`ProbabilityModel.kt`), Fehler-Modell (`ErrorModel.kt`: Zähler „gemeint“, Quoten, Glockenkurve, Korrektur-Paare, Groß/klein), Wortfamilie, eigene Wort-Trennung, Wort davor (eigene Paare, Folgewort-Daten), Lernen nach Sicherheit, Einstellungs-Seite „Wahrscheinlichkeitsmodell“ (Startwerte, Umrechnung je Wörterbuch-Sprache).  Alle Zahlen sind Startwerte (`ProbabilityConfig`), geprüft nur im Nachbau und in Kern-Tests (`ProbabilityTest`; Gerätefälle 2026-12-04: `DeviceCasesTest`), nicht im Alltag.

## Grundidee

Gewicht eines Kandidaten = Wahrscheinlichkeit, dass man sich so vertippt × Häufigkeit des Worts.  Das Getippte tritt immer mit an (0 Tippfehler).  Korrigiert wird, wenn der beste Kandidat mindestens X-mal so viel wiegt.

Beispiel „aondern“ (20.000 eigene Punkte, Fehlerquote 2 %): „sondern“ = 0,02 × 0,027 % gegen „oder“ = 0,02³ × 0,36 % → „sondern“ gewinnt etwa 180-fach, ohne Score-Umrechnung.

## Formeln

Alle Gewichte relativ zu „genau so gemeint“ = 1.

**Häufigkeit**
`H(w) = (c(w) × Profil-Faktor + α × D(w)) ÷ (N + α) + B × bewusst(w) ÷ (N + α)`
- `c(w)`: eigene Punkte (verblasst).  `bewusst(w)`: nur für das Getippte; 1 je Zurücknehmen, Neu-Tippen, drittem Wort (eigene Ablage, verblasst gleich, wird mit dem Wort zurückgenommen).  Ohne Profil-Faktor (WHY: bewusst Getipptes soll in keinem Satz wegkorrigiert werden, wie der Schutz im Punkte-Modell).  Korrektur gelöscht und neu getippt: zählt schon beim Tippen als 1, gespeichert erst beim Übernehmen.
- `N`: Summe aller eigenen Punkte.
- Eigene Punkte eines Kandidaten: bei groß Getipptem (Satzanfang oder Großbuchstabe von Hand) zählt auch die klein gelernte Form.  WHY: der Kandidat steht dann groß da, gelernt ist er klein.
- Korrektur gelöscht und neu getippt, Getipptes gewinnt: Grund „Neu-Tippen“ → am Satzanfang nicht wieder großgeschrieben (wie im Punkte-Modell).
- `D(w)`: Wörterbuch-Anteil × Sprach-Faktor; bei mehreren Sprachen der größte Wert.  Sprach-Faktor und Profil-Faktor wie bisher (`Language.kt`).
- Wörterbuch-Anteil aus dem Häufigkeitswert f (0…255) je geladenem Wörterbuch, verankert am stärksten Ankerwort der Sprache (Anker-f, abgefragt je Entscheidung): Log-Skala `Anteil = Anker-Anteil × 1,07^(f − Anker-f)`; Ungarisch nach Rang (Zipf) `Anteil = 1 ÷ (12 × Rang)`, `Rang = 80 + 256 × (Anker-f − f)`.  Kein Ankerwort im Wörterbuch: Anker-f = 254.  Höchstens 1.
  WHY Anker statt fester Spitze: die Spitze liegt je Wörterbuch woanders (Messung 2026-12-04, s. Tabelle); feste Konstanten je Sprache wären nach Wechsel auf das eigene DE-Wörterbuch um Faktor ≈ 15 falsch.  WHY Ungarisch nach Rang: dort steigt f linear mit dem Rang, nicht mit dem Logarithmus; Log-Skala gäbe „döntést“ 2,7 % statt ≈ 0,004 %.

  | Wörterbuch | Wörter | höchstes f | Skala (Steigung ln(Rang) über f) | Beispiel |
  |---|---|---|---|---|
  | DE eingebaut | 206.000 | 216 („der“) | Log, Stufe 1,070–1,075 | „ich“ f 139, „sondern“ 159 |
  | DE eigenes (Lauf 4) | 1,34 Mio. | 254 („die“) | Log, Stufe 1,05–1,07 | „ich“ f 249, „sondern“ 195 |
  | EN-US / ES | 161.000 / 236.000 | 222 / 225 | Log, Stufe 1,066–1,083 | |
  | HU | 65.000 | 254, 160 Wörter gleichauf | linear im Rang: Rang ≈ 80 + 256 × (254 − f) | „döntést“ f 246 |

  Probe: Summe aller Anteile DE eingebaut 0,84, eigenes DE 1,07 (sollte 1 sein).
- Getipptes ohne Punkte und ohne Wörterbuch: fester Wert U (Start 10⁻¹⁰, einstellbar).  U ist die Untergrenze von H₀ des Getippten: mit Wort davor schrumpft es wie jedes dort nie gesehene Wort (WHY: sonst würden seltene Wörter nach häufigem Wort davor kaum korrigiert; nach „ich“ mit 2.000 Paar-Punkten Faktor 400).

**Mit Wort davor**
`H(w | davor) = (Paar(davor, w) + Kp × H₀) ÷ (Paare(davor) + Kp) + B × bewusst(w) ÷ (N + α)`
- `H₀` = H(w) ohne bewusst, wobei D(w) durch den Folgewort-Anteil des Wörterbuchs ersetzt wird, falls das Paar dort steht.  `Paare(davor)` = Summe aller eigenen Paar-Punkte nach diesem Wort.
- Folgewort-Anteil: `getNgramProbability` liefert ohne Paar keinen Wert (`PatriciaTriePolicy::getProbabilityOfWord`, dann zählt f allein), mit Paar ein f zwischen f allein und 255 (`ProbabilityUtils::computeProbabilityForBigram`).  „Paar steht im Wörterbuch“ = f nach dem Wort davor > f allein; umgerechnet mit derselben Skala wie f allein.  **Annahme**: dieser Wert ist auf derselben Skala, nur bedingt auf das Wort davor.  Ob die eingebauten bzw. das eigene DE-Wörterbuch Folgewort-Daten enthalten: unverifiziert.
- WHY bewusst außerhalb der Mischung: sonst höbe ein häufiges Paar eines Kandidaten den Schutz durch Zurücknehmen auf, weil H₀ mit Kp ÷ (Paare + Kp) schrumpft.
- `Kp` Start 5: nach 5 eigenen Beobachtungen zählt das Eigene zur Hälfte.  Ohne nutzbares Wort davor (Satzanfang, Zahl, Baustein „Wortpaare“ aus): H(w).  Paar-Punkte bei groß Getipptem auch von der klein beginnenden Form.
- Wortfamilie (nur Getipptes, nur wenn es im Wörterbuch steht): `eigen` + Familien-Faktor × eigene Punkte verwandter Formen (gleicher Anfang ≥ 4 Buchstaben, Endung je Wort ≤ 2 Buchstaben, ohne Groß/klein; z.B. „vertippe“ ← „vertippen“, „vertippt“, „Vertipper“).  WHY: sonst wird jede seltene Beugungsform zur häufig genutzten korrigiert; der gewollte Fall „sue“ → „sie“ bleibt (keine Familie).  WHY nur mit Wörterbuch: ein Tippfehler („vertippn“) bekäme sonst die Punkte seiner Familie.
- Eigene Wort-Trennung: linker Teil ein bekanntes Wort (Wörterbuch oder eigene Punkte), rechter Teil ein eigenes Wort im erlaubten Abstand, das schon nach dem linken Teil getippt wurde (eigenes Wortpaar > 0), Teile ≥ 2 Buchstaben („mussnich“ → „muss nicht“).  Gewogen wie ein Mehrwort-Vorschlag.  WHY: das Original bietet Trennung + Tippfehler im rechten Teil nicht an.  WHY nur bekanntes Wortpaar: ohne diese Bedingung wurde jede Zusammensetzung, die in keinem Wörterbuch steht, getrennt („Tastaturlayout“ → „Tastatur Layout“, „Wortfamilie“ → „Wort Familie“; Getipptes wiegt nur U).  Bleibt offen: schlägt das Original selbst die Trennung vor, wird sie weiter gewogen und gewinnt gegen U.
- Mehrwort-Vorschlag: kleinstes H der Wörter (schwächstes Glied, wie beim Sprach-Faktor) × Quote „Leerzeichen fehlt“ je Lücke; Wort davor nur für das erste Wort.  Verworfen: Produkt der H, weil 2 Wörter dann gegen 1 Wort immer verlieren („dothst“ → „do that“ scheiterte im Nachbau).

**Vertippen** (Produkt je Schritt, Zerlegung mit dem höchsten Produkt wie bisher)
- Quote eines Fehlers: `(Fehler + K × Startquote) ÷ (Zähler gemeint + K)`, zuerst je Buchstabe, dann je (Buchstabe davor, Buchstabe) auf dieselbe Art darüber.  K Start 500 Buchstaben.
  Untergrenze: gelernte Quote mindestens Untergrenze × Startquote (Start 1 = nie unter die Startquote).  WHY: gezählt werden nur korrigierte Fehler (Autokorrektur, Korrektur von Hand), der Nenner zählt jeden Buchstaben; korrigiert die Tastatur nicht, sinkt die Quote weiter (selbstverstärkend).  Gerät 2026-12-04: „zu viel“ ≈ 0,001 % statt 0,13 %, „hoffdentlcih“ und „funtjionieren“ blieben stehen.  Verworfen: ohne Untergrenze (s. Grund); nach unten Gelerntes ist kein Beleg.  Nachgerechnet (40.000 Buchstaben, alle Fehler gezählt, wahre Quote = Startquote): „zu viel“ läge trotzdem bei ≈ 0,006 % statt 0,13 % (Startquote gilt je konkretem Buchstaben, 26 Buchstaben × 0,13 % = 3,4 % statt 0,13 % in Summe), „vertauscht“ bei ≈ der Hälfte (Nenner zählt den ersten Buchstaben, nicht das Paar).  Folge: das Absinken belegt nicht allein fehlende Zählung; mit Untergrenze 1 lernen diese beiden Schritte praktisch nichts.
  Fehler = Punkte der Fehler-Tabelle (gemeinsam mit dem Punkte-Modell).  Zähler „gemeint“ leer, aber Wörter gelernt (Update): einmalige Erstbefüllung aus den Wörtern beim Start (WHY: die Fehler-Tabelle ist älter; ohne Nenner wären gelernte Quoten vielfach zu hoch).  Zähler „gemeint“: jedes gelernte Wort zählt seine Buchstaben je Buchstabe, je (davor, Buchstabe), dazu Wörter und alle Buchstaben, mit den Punkten des Worts (gleiche Bedingungen wie die Fehler-Tabelle, beide Modelle).  Nenner: statt/fehlt = gemeinter Buchstabe; vertauscht = erster der beiden; zu viel = alle Buchstaben bzw. Vorkommen des Buchstabens davor.  Leerzeichen fehlt und Groß/klein: feste Quote.
- Umschreibung ohne eigene Taste: „ss“ statt „ß“, „ae“/„oe“/„ue“ statt „ä“/„ö“/„ü“ ist 1 Schritt (Quote und Schlüssel wie der Schritt, unter dem die Umschreibung gelernt wird: „s statt ß“, „e statt ä/ö/ü“; Startquote wie Nachbartaste, **Annahme**).  Nur im Wahrscheinlichkeitsmodell.  WHY: als 2 Schritte („s statt ß“ + „s zu viel“) gewann der gelernte Tippfehler „hrossen“ gegen „großen“ (Gerät 2026-12-04).
- Groß/klein (erster Buchstabe nur in der Schreibung anders, „leben“ → „Leben“): eigener Schritt mit Quote 0,08, nicht am Satzanfang, ohne F (WHY: sonst würde der Buchstaben-Fehler daneben 3-mal billiger, Groß/klein wirkte nur × 0,6; Fall „vertippe“ → „Vertipper“).  WHY 0,08: bei X = 2 muss die Variante 25-mal so häufig sein; Mittelwert zwischen 0,2 („weiterschauen“ → „Weiterschauen“) und 0,02 (bleibt), Vorgabe Martin 2026-12-04.  Mit 0,08 wird „weiterschauen“ weiter korrigiert (Variante ≈ 95-mal so häufig wie U).  WHY eigener Schritt: der Vergleich der Buchstaben ignoriert Groß/klein; die Variante kostete sonst nichts.
- Startquoten (ohne Beleg, Summe 2 % je Buchstabe): statt 1,0 % (verteilt auf die Nachbartasten) | fehlt 0,67 % | zu viel 0,13 % (5 : 1, Vorgabe Martin) | vertauscht 0,2 % | Leerzeichen fehlt 0,2 %.
- Buchstabe statt Buchstabe mit Fingerpunkt: `g × Dichte(Punkt | gemeinte Taste) ÷ Dichte(Punkt | getroffene Taste) + (1 − g) × Quote`, höchstens 1.  Dichte = 2D-Glockenkurve; Mitte = Tastenmitte (Versatz ist schon abgezogen), Breite = gemessene Streuung je Taste und Achse aus `FingerStats`, zweistufig aufgefüllt (10 Tipps): Gesamtstreuung mit Startbreite 0,3, Taste mit Gesamtstreuung.  Ohne Fingerpunkt oder Baustein „Tipp-Ort“ aus: nur die Quote.
- Ab dem 2. Schritt: Faktor × F, höchstens 1.
- Korrektur-Paar (E11): Vertippen × (1 + M × Punkte des Paars „getippt → dieser Kandidat“), höchstens 1.  +1 je Korrektur von Hand (Regel „drittes Wort“, auch nach nicht autokorrigiertem Wort), −1 je zurückgenommener Autokorrektur dieses Paars.  Beispiel „is“ im deutschen Satz: „is“ wiegt ca. 6-mal so viel wie „ist“ mit fehlendem „t“, nötig ist Faktor 2 × 6 = 12 → mit M = 7 nach 2 manuellen Korrekturen (1 + 7 × 2 = 15).  Wirkt von selbst nur in der passenden Sprache: im englischen Satz wiegt „is“ mehrere hundert Mal so viel wie das deutsche „ist“ (Sprach-Faktor), dafür reichen die Paar-Punkte nicht.  Kein eigenes Sprachprofil für Korrektur-Paare.

**Gewicht** = Vertippen × H^λ.  Entscheidung: E1.

**Lernen** (E10 im Plan): ein stehen gelassenes Wort bekommt als Punkt den Anteil Gewicht des Getippten ÷ (Gewicht des Getippten + Summe aller Kandidaten-Gewichte), Werte der Entscheidung eingefroren.  Gilt für Wort, Paar und Zähler „gemeint“ zusammen; Zurücknehmen zieht denselben Anteil ab.  Bewusste Punkte, Zurücknehmen, drittes Wort, angetippte Vorschläge: immer voll.  Nur beim Wahrscheinlichkeitsmodell (WHY: Punkte-Modell bleibt als Vergleich unverändert, E8).

## Startwerte

| Wert | Start | Bedeutung | WHY / Befund im Nachbau (Treffer von 62, Start = 60) |
|---|---|---|---|
| α | 10.000 | Gewicht des ganzen Wörterbuchs in getippten Wörtern | 10.000 bis 30.000 gleich; 1.000 → 57, 3.000 → 58, 100.000 → 59.  Nicht unter 10.000 |
| U | 10⁻¹⁰ | Gewicht eines Getippten ohne Punkte und ohne Wörterbuch; zugleich Untergrenze für Korrekturen | 10⁻⁸ ließ „wortlämhe“ und „dothst“ stehen (59); kleiner als 10⁻¹⁰ ohne Wirkung.  Preis: unbekannter Name wird einmal korrigiert, bis er zurückgenommen ist |
| X | 2 | Kandidat muss so viel mehr wiegen als das Getippte | 1 und 3 bis 5 → 59, 10 → 58.  X > 1, weil eine falsche Korrektur mehr stört als eine fehlende |
| B | 50 | Faktor für bewusste Punkte des Getippten | 5 bis 200 gleich (im Nachbau nur 2 Fälle) |
| M | 7 | Faktor je Punkt eines Korrektur-Paars (manuelle Korrektur) | Vorgabe Martin: kleiner als B.  Nicht im Nachbau; Rechenbeispiel s. Formeln |
| F | 3 | 2. und weitere Tippfehler im Wort so viel wahrscheinlicher | 3 bis 10 gleich; 1 und 2 → 59 (Wort mit 2 Fehlern bleibt stehen) |
| λ | 1 | Hochzahl auf der Häufigkeit (Reserve-Regler) | 0,85 und 1,15 → 59; 0,7 und 1,3 → 58 |
| g | 0,7 | Anteil Glockenkurve gegen Fehler-Tabelle (Vorgabe Martin) | 0,7 bis 1,0 gleich; 0,3 und 0,5 → 59 |
| Breite Glockenkurve | gemessen; ohne Tipps 0,3 Tasten | Streuung der Tipps je Taste | Empfindlichster Wert: 0,3 bis 0,35 gut; 0,2 und 0,4 → 58; 0,5 → 56 |
| fehlt : zu viel | 5 : 1 (0,67 % : 0,13 %) | Vorgabe Martin: ein Buchstabe fehlt öfter, als einer zu viel ist | 3 : 1 bis 5 : 1 → 60; 1 : 1 → 58 („nich“ → „ich“, „kan“ → „an“); 10 : 1 → 59.  Kein belegter Wert aus Studien |
| statt (Nachbartaste) | 1,0 % gesamt, im Nachbau 0,17 % je Nachbartaste | Tabellen-Anteil ohne Fingerpunkt | 0,05 % bis 0,5 % gleich |
| statt (ferne Taste) | 0,02 % | nicht im Plan festgelegt, Wert des Nachbaus | 10-fach höher → 59 („thx“ → „the“) |
| vertauscht | 0,2 % | Nachbarn vertauscht | 0,05 % bis 1 % gleich |
| Leerzeichen fehlt | 0,2 % | je Lücke im Mehrwort-Vorschlag | 0,05 % bis 1 % gleich (nur 2 Fälle) |
| Nachbartaste | Mitten höchstens 1,2 Tasten auseinander | sonst ferne Taste; ohne Tastenlage gilt Nachbartaste (**Annahme**) | Wert des Nachbaus (schräge Nachbarn) |
| Anker-Anteil | DE der/die/und 3 %, EN „the“ 4 %, ES de/que 4 % | Anteil des stärksten Ankerworts | Größenordnung, ohne nachgeprüfte Quelle |
| Stufe Log-Skala | 1,07 (DE, EN, ES, andere) | Faktor je f-Stufe | gemessen, s. Tabelle oben |
| HU Rang-Skala | Rang 80 bei Anker-f, 256 Ränge je Stufe, Summe 12 | Zipf-Umrechnung | gemessen am eingebauten Wörterbuch |
| Mindestanteil Deutsch/Englisch | 8 % (`languageFloor`, bisher 12,5 %; gilt für beide Modelle) | Sprach-Faktor eines englischen Worts im deutschen Satz: 2 × 8 % = 0,16 statt 0,25 | Vorgabe Martin.  Im Nachbau ohne Änderung der Treffer; „is“ bleibt trotzdem (s. unten) |
| Groß/klein | 0,08 | Quote „erster Buchstabe falsch groß/klein“ | Vorgabe Martin (Mittelwert, s. Formeln).  Nicht im Nachbau |
| Familien-Faktor | 0,1 | eigene Punkte der Wortfamilie für ein Getipptes aus dem Wörterbuch | ohne Beleg; „vertippe“ bleibt ab 0,02 bei den Gerätewerten.  Nicht im Nachbau |
| Familie | Anfang ≥ 4 gleich, Endung je Wort ≤ 2 | wann zwei Wörter verwandt sind | ohne Beleg |
| Trennung | Teile ≥ 2 Buchstaben | eigene Wort-Trennung | ohne Beleg |
| K | 500 Buchstaben | Tipps, bis die eigene Fehlerquote zur Hälfte zählt | nicht im Nachbau |
| Untergrenze gelernter Quoten | 1 × Startquote | gelernte Quote fällt nicht darunter | Nachbau ohne gelernte Tabelle = Startquoten; Gerät ohne Untergrenze s. Formeln.  Vorgabe Martin offen (Karte 2026-12-04) |
| Umschreibung (ss/ae/oe/ue) | wie Nachbartaste (0,17 %) | Startquote, bis „s statt ß“ usw. gelernt ist | ohne Beleg |
| Kp | 5 | eigene Paar-Beobachtungen bis halbe Wirkung | nicht im Nachbau |

Summe der Startquoten je Buchstabe: 2 % (Größenordnung nach Palin et al. 2019, Zahl nicht nachgeprüft; misst Fehler nach Korrektur).  Die eigenen Zähler ersetzen sie.

## Nachbau (2026-12-04)

`tools/nachbau/` rechnet beide Modelle in Python nach (kein App-Code): `python3 sim.py` (alle Fälle), `python3 sweep.py` (jeden Startwert einzeln verändern).  Braucht `de_50k.txt` und `en_50k.txt` (Untertitel-Häufigkeiten, [hermitdave/FrequencyWords](https://github.com/hermitdave/FrequencyWords), `content/2018/<sprache>/`) im selben Ordner; nicht im Repo (Lizenz CC BY-SA).

**Ergebnis:** 62 Fälle (12 von Martin, 50 eigene): Wahrscheinlichkeit 60 richtig, Punkte 49.
- Gewinn bei gültigen, aber unwahrscheinlichen Wörtern: „sue“ → „sie“, „dei“ → „die“, „dsa“ → „das“, „hoer“ → „hier“, „bim“ → „bin“, „bite“ → „bitte“.  Das Punkte-Modell lässt sie stehen, weil sie in einem Wörterbuch stehen.
- Bleibt falsch: „is“ im deutschen Satz bleibt (englisches Wort wiegt mehr als „ist“ mit fehlendem „t“; bewusst so gelassen, Vorgabe Martin.  Gelernt wird es über das Korrektur-Paar (E11) und das Wort-davor-Paar; beides nicht im Nachbau) | unbekannter Name „Xinner“ → „Inner“, bis er zurückgenommen ist.
- **Größter Hebel sind die Häufigkeiten:** mit eigenen Punkten nur aus dem zeitungslastigen Wörterbuch 29 von 42 (schlechter als das Punkte-Modell: „danek“ → „dank“, „kanst“ → „Kant“).  Gute eigene Zählung und ein Wörterbuch aus Alltagssprache sind Voraussetzung.

**Vereinfachungen** (Grenzen der Aussage):
- Eigene Punkte simuliert: 20.000 Wörter, 85 % deutsch, 15 % englisch, verteilt nach Untertitel-Häufigkeit.
- Wörterbücher: eingebaute `main_de`, `main_en-US`; Anteil aus f so, dass die Summe 1 ist und das häufigste Wort 3,5 % (DE) bzw. 5 % (EN) hat → Stufe ≈ 1,075.
- Kandidaten = alle Wörterbuch-Wörter im erlaubten Abstand, nicht die Vorschlagsliste des Originals.  Punkte-Modell: „Original korrigiert jedes unbekannte Wort, kein gültiges“ (Annahme).
- Fingerpunkt: Tastenmitte; bei Fehler auf der Nachbartaste 0,25 Tasten hinter der Grenze.  QWERTZ-Raster ohne echte Tastenmaße.
- Ohne Wort davor, ohne gelernte Fehler-Tabelle, ohne Lernen nach Sicherheit.
- Die Startwerte wurden an denselben 62 selbst gewählten Fällen geprüft, an denen sie eingestellt wurden → Hinweis, kein Beleg für den Alltag.

## Offen

- Groß/klein: wirkt nur, wenn das Original die Variante vorschlägt oder sie als eigenes Wort gelernt ist (auf dem Gerät unverifiziert).  Mit Quote 0,08 bleibt „leben“ gegen „Leben“ (16 f-Stufen ≈ 3-fach) stehen; erst ab ≈ 48 Stufen Abstand korrigiert.
- Lernen nach Sicherheit senkt die Punkte gültiger Wörter mit häufigem Nachbarn (z.B. „Haus“ neben eigenem „Hans“).  Folge für Wortpaare und Schutz im Punkte-Modell: keine (dort volle Punkte).
- Ungarisch: die 160 gleichauf liegenden häufigsten Wörter („a“, „és“, „is“) bekommen alle ≈ 0,1 % (Rang 80), echte Anteile liegen höher.  Folge: Ungarisch eher unterschätzt (sicherere Richtung).
- Mit Schritt 1 (nur Startquoten, ohne Glockenkurve) bleibt „wortlämhe“ stehen: „Wortlänge“ hat im eingebauten DE f 44 (Anteil ≈ 3 · 10⁻⁷), 2 Tippfehler auf Startquote reichen nicht über U.  Erwartung: Schritt 2 (Fingerpunkt) hebt die Quote; nicht nachgerechnet.
- Zeitbedarf je Tastendruck: Gerät 2026-12-04 12 bis 30 ms (vor dem Umbau).  Jetzt je Entscheidung ein Durchlauf über die eigenen Wörter und einer über die Paare (`OwnWords`); am PC 7,3 → 3,0 ms (7.000 Wörter, 13 Buchstaben).  Gerät neu messen.
- Weitere offene Punkte → Plan, Abschnitt „Offen / unverifiziert“.
