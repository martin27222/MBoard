# Aufgabe: Wortliste für eine deutsche Handy-Tastatur prüfen

Eingabe-Datei: TSV `wort<TAB>anzahl<TAB>heuristik`. `anzahl` = Vorkommen in 850 Mio. Wörtern deutschem Text (Nachrichten, Web, Filmuntertitel).
`heuristik` = Vorentscheidung eines Filters: beginnt mit `ok_` = würde aufgenommen, sonst = würde abgelehnt.

Frage je Wort: Soll es ins Tastatur-Wörterbuch (wird vorgeschlagen und nicht wegkorrigiert)?

**REIN**
- Echte deutsche Wörter in heutiger Rechtschreibung, alle Beugungsformen, Komposita (auch seltene, auch vulgäre)
- Gängige Umgangssprache / Chat: nen, nem, ner, wär, kenn, würd, nix, ne, ok, sowas, rausfinden, heut, hab's, find's, geht's
- Im Deutschen gebräuchliche Anglizismen und Fremdwörter: Make-up, Know-how, Start-up, E-Scooter, Highschool, Cops, Date, Team-Building
- Gängige Abkürzungen ohne Punkt: Mio, Mrd, Nr, Dr, bzw, usw
- Häufige Vornamen (Nico, Lena, Ari), Länder, Städte, Regionen, Flüsse, bekannte Orte (auch kleinere deutsche Orte)
- Bekannte Marken/Produkte/Organisationen, die im Alltag getippt werden (WhatsApp, Netflix, Bundesliga-Vereine)

**RAUS**
- Nachnamen (Herrmann, Nagelsmann, Verstappen, Ortmann), Figurennamen aus Filmen/Serien (Reddington, Clemenza), Fantasienamen
- Englische Wörter/Phrasen, die im Deutschen nicht als Wort benutzt werden (the, you, said, I'm, it's, lovely)
- Tippfehler, OCR-Fehler (lhre statt Ihre, Iist), kaputte Trennungen (Verwaltungs, lichen)
- Alte Rechtschreibung (daß, muß, laßt), Schweizer ss statt ß (weiss, Strasse), ae/oe/ue statt Umlaut
- Reiner Dialekt, der kein Chat-Standard ist (ned, g'sagt, isch), andere Sprachen (Französisch, Spanisch, Luxemburgisch)

Unsicher → Heuristik beibehalten (nichts ausgeben).

**Ausgabe:** NUR Abweichungen von der Heuristik in die Ausgabe-Datei schreiben, eine Zeile je Wort:
- `add<TAB>wort` = Heuristik lehnt ab, Wort soll aber REIN
- `drop<TAB>wort` = Heuristik nimmt auf (`ok_…`), Wort soll aber RAUS
Wort exakt wie in der Eingabe (Groß-/Kleinschreibung!). Keine Kopfzeile, keine Kommentare.

**Unsicher (nur wenn ausdrücklich verlangt):** Wörter, bei denen die Entscheidung wirklich unklar ist, zusätzlich in die Unsicher-Datei schreiben: `wort<TAB>kurzer Grund`. Diese Wörter NICHT in die Abweichungs-Datei. Ziel: höchstens ~3 % der Wörter.
