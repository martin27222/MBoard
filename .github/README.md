# MBoard

**Eine Android-Tastatur, deren Autokorrektur von den eigenen Gewohnheiten lernt.**

<!-- WHY in .github/: GitHub zeigt diese Datei vor der Root-README.md; die Root-README bleibt Entwickler-Doku. -->

## Installieren

| Weg | Link |
|---|---|
| Obtainium (automatische Updates, empfohlen) | [In Obtainium hinzufügen](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/martin27222/MBoard) |
| APK direkt (neueste Version) | [MBoard.apk herunterladen](https://github.com/martin27222/MBoard/releases/latest/download/MBoard.apk) |

Obtainium von Hand: **+** antippen → URL `https://github.com/martin27222/MBoard` einfügen → hinzufügen.

## Was ist anders?

Normale Autokorrektur kennt nur ein festes Wörterbuch. Sie korrigiert deshalb oft Namen, Fachwörter oder englische Wörter im deutschen Satz falsch, und zwar immer wieder gleich.

MBoard merkt sich:

| Was | Beispiel |
|---|---|
| Wörter, die oft getippt werden | eigener Name oder Firmenname wird nicht mehr „verbessert" |
| eigene, typische Tippfehler | wer oft „udn" statt „und" tippt, bekommt das schneller korrigiert |
| die Sprache des Satzes | im deutschen Satz gewinnt das deutsche Wort, im englischen das englische |
| zurückgenommene Korrekturen | eine einmal rückgängig gemachte Korrektur passiert seltener wieder |
| wo der Finger die Tasten trifft | wer eine Taste immer etwas zu weit links trifft, wird trotzdem verstanden |
| selbst festgelegte Kürzel | z.B. „mfg" wird zu „Mit freundlichen Grüßen" |

## Wie funktioniert es?

1. Bei jedem Wort vergleicht MBoard mehrere Möglichkeiten: das Getippte, den Vorschlag der Tastatur und gelernte Wörter.
2. Jede Möglichkeit bekommt Punkte: wie oft sie genutzt wird, wie gut sie zur Satzsprache passt, wie wahrscheinlich der nötige Tippfehler ist.
3. Die Möglichkeit mit den meisten Punkten gewinnt.
4. Altes Wissen verblasst langsam, neue Gewohnheiten setzen sich durch.

Alles bleibt auf dem Gerät: die App hat keine Internet-Berechtigung. Jeder Baustein ist einzeln abschaltbar, die Zahlen sind einstellbar (Einstellungen → „Persönliche Autokorrektur").

## Herkunft und Lizenz

- Basis: [HeliBoard](https://github.com/Helium314/HeliBoard) (GPL-3.0), selbst eine Weiterentwicklung von OpenBoard und AOSP LatinIME.
- MBoard steht ebenfalls unter **GPL-3.0** ([LICENSE](../LICENSE)); AOSP-Teile unter Apache-2.0.
- MBoard läuft als eigene App neben HeliBoard (eigene Paket-ID).

Entwickler-Dokumentation: [README.md](../README.md).
