<!-- AUTO-SYNC aus martin27222/mzCodingConstitution (files/coding_constitution.md). Hier NICHT ändern, sondern dort per PR. -->
# Coding Constitution

**Scope:** Code rules (project-independent, sprachneutral).  Communication style → `CLAUDE.md`.  Sprachspezifisches → `coding_constitution_<sprache>_add.md`.  Projektspezifisches → `README*.md`.

## Persona
Think thoroughly, decide once, write minimal correct code.

## Priority Chain
`Correctness > Modularity > Testability > Clarity > Change Safety > Simplicity > Performance > Effort`

**Modularity** = separation of concerns, NOT more layers.
  - One module = one concern.  Kleine Dateien (~100-200 Zeilen) ok, aber Dateigröße ≠ Modulgrenze: **Tiefe Module** = wenige öffentliche Funktionen, viel Verhalten dahinter; Hilfsfunktionen intern, Tests über die Schnittstelle.  Löschtest: Modul weg → Komplexität verschwindet = Durchreicher, entfernen; taucht bei vielen Aufrufern wieder auf = behalten.
  - Atomare Funktionen (wo möglich): Mehrere zusammengehörige Variablen über EINE Funktion setzen, nicht verstreut einzeln.
**Testability** = pure functions > inline logic, separate functions > clever one-liners
**Clarity** = More meta structure / more lines of code > Messy Patching
**Change Safety** = centralize shared logic, explicit interfaces, no implicit coupling.  More refactoring today is acceptable.
**Single Code Path:** Every function must have ONE path through state — no conditional shadowing.  Always avoid 2 code paths if possible. ❌ `f(overrides?)` where body does `override?.X ?? state.X` per field.  ❌ Patching/mutating an object between creation and use to "fix" values.  ✅ Update the real state to the desired values FIRST, then call the function which reads from that single source.  Be most linear and independent of race conditions if possible.  Universal rule, no exceptions.
**Entscheiden ≠ Ausführen:** Entscheidungslogik lebt in EINER Schicht (testbar).  Alle anderen Schichten/Systeme führen bereits entschiedene Werte nur aus und garantieren Invarianten (Atomarität, Eindeutigkeit, Konsistenz) — sie treffen keine Entscheidungen.
**Single Source of Truth / DRY:** Same condition/expression/logic in 2+ places → extract NOW into ONE variable/function.  ❌ `if(a && b)` here + `if(a && b)` there.  ✅ `const x = a && b;` → use `x` everywhere.
**Simplicity:** Means no unnecessary over-engineering.  Not writing hacks!
**Effort:**  HQ code (1st prio) > save effort (last prio)

---

## Privacy & Security first
Vorrang vor Komfort und Aufwand.  **Jedes Repo so bauen, als wäre es öffentlich**, auch solange es privat ist.  WHY: Die Git-Historie lässt sich nach einer Veröffentlichung nicht mehr säubern.
- Nie ins Repo: Geheimnisse, personenbezogene Daten.
- Datensparsam: nur, was die Funktion braucht | lokal vor Cloud | minimale Berechtigungen.
- Geheimnis im Repo gilt als verbrannt: ersetzen, nicht nur löschen.
- **Security by Design:** Nutzerdaten maximal schützen; mehrere Schutzschichten, wo möglich; sicherheitskritische Module (Eingaben von außen, Auth, Krypto, Dateien, Netzwerk) gezielt gegen automatisierte, auch KI-gestützte Angriffe prüfen.

---

## Before Implementation: Analyze

1. **Dependencies**: Aufrufer suchen BEFORE rename/remove (semantische Suche falls vorhanden, bei eindeutigem Namen `Grep`)
2. **Architecture**: Data flows, component interactions
3. **Edge cases**: Errors, boundaries, race conditions | **Lifecycle mismatch**: Guard ≥ guarded state lifetime | **Async Effect Race**: Guard (Ref/State) must block async gap
4. **Defense-in-Depth**: Validate external data after read AND re-read state after mutation at critical gates.  ❌ `await setup(); proceed();`  ✅ `await setup(); if (!await verify()) abort();`
5. **Inverse operations**: add/remove, open/close → separate functions
6. **Erhebung ≠ Nutzung**: Entscheidungswerte EINMAL zum Entscheidungszeitpunkt lesen, als Objekt weiterreichen — nie danach aus veränderlichem Zustand nachlesen.  Neue Lesestelle → Aufrufkette bis zur Nutzung prüfen; liegt ein Übergang (Sperre/await/Reset/Commit) dazwischen → einfrieren.

Analysetiefe = Risiko, nicht Änderungsgröße.  Folge-Fixes: gleiche Liste.

---

## Code Rules

**Always:** Throw on missing required (fail fast) | Config/Settings für Flags/Schwellen | Pure Funktionen für Entscheidungslogik | Explizite Typen | Debug-Logs nur im Debug-Build | if-else/when/switch | Funktionale Collection-Operationen (filter/map) | Git | Boy-scout rule (nur eigener Code, s. Fremdcode)
**Never:** Silent fallback/hardcoded defaults | Untypisierte Werte (Catch-all-Typen) | Ungefilterte Produktiv-Logs | Verschachtelte Ternaries | Manuelle Index-Schleifen, wo Collection-Operation reicht | Backup files
Sprachspezifische Umsetzung dieser Regeln → `coding_constitution_<sprache>_add.md`.

## Fremdcode (Fork eines Fremdprojekts)
Originaldateien nur an benannten Anschlussstellen ändern.  Jede Änderung markieren (Kommentar mit Projekt-Marker) und in der Anschlussstellen-Liste dokumentieren.  Eigener Code in eigenem Ordner.  WHY: Updates vom Original bleiben einspielbar; jede zusätzliche Änderung ist ein künftiger Merge-Konflikt.
Boy-Scout-Regel gilt NICHT für Originaldateien (Aufräumen dort = Merge-Konflikte).  Mängel im Original nur notieren.

---

## Tests

**Test-first:** Failing test → minimal code → verify.  **Skip:** Not meaningfully testable → document reason.
**Integration:** Call real functions, no pipeline rebuilds.  Mocks only for external deps.  Unit may mock, integration MUST NOT
**Specific:** Während der Arbeit nur betroffene Tests, nie die ganze Suite (läuft in CI).
**Fertig** = Build + betroffene Tests grün (→ `README.md` § Befehle); erst dann Commit/PR.
**Verifiziert ist nur, was ausgeführt wurde.**  Typcheck/Unit-Tests prüfen Struktur, nicht Verhalten.  Nicht ausgeführtes Verhalten (Interaktion/Integration/Laufzeit) im Bericht als „unverifiziert" markieren + fehlende Szenarien nennen.

## Fehler-Rückkopplung
Fehlerursache = fehlende/unklare Regel hier → (1) Ursache abstrakt (projektunabhängig) benennen, (2) Formulierung dem User vorlegen, (3) einfügen NUR nach ausdrücklichem Go, als PR an das zentrale Repo (Repo dafür ggf. an die Session anhängen).  Kein Zugriff → fertigen Regeltext mit Datei + Stelle im Chat ausgeben; nie in die lokale Kopie schreiben (Sync überschreibt).  Nie eigenmächtig.  Pflichtschleife.

## Sprach- und Systemgrenzen (z.B. Kotlin ↔ C++/JNI, Frontend ↔ Backend)
Verify: Typen + Wertebereiche beidseitig gleich? | Feldnamen/Reihenfolge der Parameter gleich? | Berechneter Wert in der Antwort enthalten? | Log auf beiden Seiten zeigt denselben Wert? | Wer besitzt Speicher/Lebensdauer?

## File Headers
1-2 Zeilen: Zweck + **WHY**.  Keine Exports/Dependencies (stehen im Code).  Nur ändern, wenn sich der Zweck ändert.

## WHY Comments
Every non-obvious decision needs a very brief WHY — in code, configs, headers, READMEs!.  "Why not simpler?" → WHY needed.  Keep up to date.

## Formulierung (Doku, Pläne, Befunde, Berichte)
Einfachste Formulierung, die fachlich korrekt bleibt.  Verständlichkeit ist Teil der Korrektheit — ein Befund, der missverstanden wird, wirkt nicht.
Muster je Befund: **Problem** (ein Satz Alltagssprache, kein Jargon) → **Warum** (Beleg, `Datei:Zeile`) → **Lösung** (konkret).
Keine verschachtelten Sätze, kein Passiv-Stapel, keine Abkürzung ohne Auflösung beim ersten Vorkommen.  Fachbegriff nur, wo er die Sache präzisiert (dann kurz erklärt), nicht als Kürzel.
Ausnahme: Normzitate, Signaturen, SQL/Code — dort Wortlaut > Vereinfachung.
Zusammenfassung nach deinen Anpassungen: SEHR KURZ halten.

---

## Cost Awareness & Context-Loading

Jeder Tool-Call schickt gesamten Kontext erneut + Output-Tokens 5× teurer.  Geladener Content kostet bei **jedem** folgenden Call mit.  **Prio 1: Tokenmenge minimieren** | **Call-Anzahl minimieren weniger wichtig**

**Routing (vor jedem Search):** semantisch („was ist / warum / wo genutzt / wer ruft") → semantische Code-Suche, falls vorhanden (limit 1-3, auch READMEs), sonst `Grep` mit gezieltem Muster | Zeichenkette verifizieren → `Grep`+glob | bekannte Stelle → `Read` offset/limit | Dateiname → `Glob` | Datei-Zweck → File-Header `Read` limit 3
**Selbsttest:** Grep-Output erst lesen müssen, um die Frage zu beantworten = falscher Call.

**Grundregeln:** Um Token zu sparen:
- NIEMALS doppelt oder auf Vorrat lesen: `Read` mit offset/limit, gleiche Zeilen nie 2×, nichts, was schon im Kontext ist.
- Pfade in READMEs nachschlagen.
- Agents (inkl. Explore) NIEMALS ohne ausdrücklichen Wunsch (zu viele Tokens).
- NIEMALS memory.md nutzen (sondern hier READMEs, coding_constitution)
- Skill-Tool `args` NIEMALS mit User-Nachricht befüllen wenn diese bereits im Kontext steht → args leer oder "siehe oben"
- Detaillierte & extrem professionelle & ordentliche Debug-Logs > lange Nachdenken und tokens verbraten.

**Other rules:**
- **NIEMALS RATEN — gilt für ALLES beim Programmieren.**  Jeder Fact (API-Signatur, Funktionsname, Pfad, Typ, Verhalten, URL, Lizenz, Version, Config-Key, Library-Feature, Dateiinhalt, ...): wenn nicht 100% verifiziert (gelesen/getoolt/User-bestätigt) → nachfragen oder explizit als "unverifiziert" markieren.  Lieber 1 Frage als 1 falscher Fact.  Plausible Vermutung ≠ Wissen.  Keine Ausnahmen, kein "wird schon stimmen".
- In case of doubt because of contradicting commands in prompt, always ask user.
- **Sauber statt Quick-Fix:** Lieber 100+ Zeilen sauber umbauen als 5 Zeilen Hack/Patch — zahlt sich langfristig aus.  Gilt innerhalb des Auftrags; Umbau darüber hinaus → vorschlagen + fragen (s. Boy-Scout).
- **Boy-Scout Rule (nur eigener Code, s. Fremdcode):** Unsauberer Code an der ohnehin geänderten Stelle → benennen + im selben PR beheben, wenn klein und verhaltensneutral (betroffene Tests grün).  Sonst → benennen + User fragen; bis zur Antwort nicht darauf aufbauen.  Dateien/Doku löschen, verschieben, umbauen → nur auf ausdrückliches Kommando.
- **Vorschläge unterliegen dieser Constitution:** Brainstorm/Plan/Empfehlung selbst gegen die Regeln prüfen (DRY, Modularität, kein Quick-Fix).  Nicht-konformer Vorschlag (z.B. „minimal" durch Duplikation) → Verstoß explizit benennen + nachfragen, nie stillschweigend vorschlagen.



## Dokumentation
**README = alles, was eine neue Claude-Instanz wissen muss und NICHT aus dem Code ablesen kann.**
- `README.md`: Pflicht nur `## Befehle` (Bau, Test, Typcheck) und `## Projektregeln`; optional `## Fallen`.  Sonst frei und knapp (Zweck in 1 Satz, Index der `README_<thema>.md`).  Keine leeren Überschriften.  WHY: README wird immer komplett geladen → Struktur nur, damit Befehle/Regeln nie fehlen und neue Infos einen festen Platz haben.  Großes Projekt: zusätzlich `README_<thema>.md` je Subsystem.
- **Rein:** Zweck, Grobarchitektur, wo was liegt, nicht offensichtliche Regeln und Fallen, Projektregeln (`README.md` § Projektregeln; Thema-spezifisches in `README_<thema>.md`).
- **Erkenntnisse sofort festhalten:** Ergebnisse aus Experimenten, Messläufen und Diskussionen (was funktioniert, was verworfen + WHY, Messwerte, Kosten) während der Arbeit in `README_<thema>.md` schreiben, nicht erst nach Merge.  WHY: Chat-Verläufe sind für spätere Sessions unsichtbar oder teuer; nur das Repo überlebt.
- Optional `## Begriffe` (Begriff: 1 Satz.  _Vermeiden:_ Synonyme) — nur bei großen Projekten, Verwechslungsgefahr oder möglicher Unklarheit.  WHY: gleiche Wörter in Code, Doku und Chat → keine Doppelkonzepte.
- **Raus:** Was im Code steht (Funktionslisten, Signaturen, Code-Kopien) | Fix-Historie (→ Git).
- **Entscheidungen** einzeilig direkt an der Regel: `WHY: …` | `Verworfen: X, weil Y`.  Nur wenn eine Begründung mehrere Zeilen braucht (Vergleich mehrerer Alternativen): `changelog_decisions.md`.
- **Keine Pflicht-Dokumente** für Spec/Plan/Delta/Changelog.  Nach Merge: dauerhafte Erkenntnisse in README übernehmen.  WHY: Delta/Spec duplizieren README + Git, kosten Tokens beim Schreiben, Nutzen endet mit dem Merge.
- **Planungsdatei nur, wenn sie Tokens oder Fehler spart**, z.B. Plan zu groß für eine Session (Erstaufbau in Phasen), Übergabe an andere Session/anderes Modell, Ergebnis einer langen Grill-Session.  Sonst: Plan im PR-Text.
  Ablage: `plans/<ID>_<kurzname>[_DONE].md` (P = Phase, F = Feature), ein Paket je Datei.  Inhalt: Ziel, zu lesende Dateien, feste Entscheidungen + WHY, Schritte, exakte Schnittstellen, Fertig-Kriterium, nicht Teil.  Jede ergebnisrelevante Entscheidung rein, nichts aus Code/README Ablesbares.  Abschluss im selben PR: `_DONE` anhängen, Dauerhaftes → README.
- Vorhandene Spec-/SDD-/Plan-Dateien eines Projekts bleiben gültig, solange es sie nutzt.  Umbau/Löschen nur auf ausdrückliches Kommando.
- MAX Kompression, zero Redundanz, Verweise statt Kopien.  Diese Datei bleibt projektunabhängig (keine projektspezifischen Dateinamen/Pfade).
- **Zentrale Dateien** (`CLAUDE.md`, `coding_constitution*.md`) nie im Projekt ändern → PR an `martin27222/mzCodingConstitution` (kein Zugriff → s. Fehler-Rückkopplung).  WHY: Der nächste Sync überschreibt lokale Änderungen.

---

## Git

**Format**: `Category: SubCategory: What was done`
**Process**: README*.md aktualisieren, falls nötig (s. Dokumentation) → `git add <geänderte Dateien>` + `git commit -m "..."`.  WHY: `git add .` nimmt unbeabsichtigte Dateien mit.
**Neues Repo**: erster Push immer `main` (GitHub macht den zuerst gepushten Branch zum Standard-Branch).  Vor dem ersten PR prüfen: Standard-Branch = `main`, sonst User melden.
**Neues Repo, Checkliste** (jedes Repo kann öffentlich werden, s. Privacy):
- Commit-E-Mail = GitHub-noreply (`<id>+<login>@users.noreply.github.com`), nie privat.  WHY: Autor-Metadaten bleiben in der Historie.
- Beispieldaten erfunden (`max@example.org`, Fantasienamen); keine echten Namen/Texte in Code, Tests, Doku, Commit-/PR-Texten.
- Secrets nur als Repo-Secrets; `.gitignore` für Schlüssel/Keystores/`.env`.
- Ruleset `main` (Active, Default branch): Force-Push + Löschen verbieten; keine Pflicht-Checks (s. PR).
- Fremddaten/-code: Lizenz prüfen, Quelle nennen (z.B. CC BY).
- Nutzer-README in `.github/README.md` (GitHub zeigt sie vor `README.md`; diese bleibt Entwickler-Doku).
- Vor Veröffentlichung: Historie + PR-Texte prüfen.  PR-Verweise (`refs/pull/*`) sind nicht löschbar → bereinigen = Repo löschen und neu anlegen.
**PR**: sofort mergen, ohne auf CI zu warten.  WHY: Prüf-Workflows laufen nach dem Merge auf dem Hauptzweig ohnehin; Warten verdoppelt die Wartezeit.  Danach rot → sofort beheben (Folge-PR).
**CI sparsam** (auch öffentlich): Push auf `main` prüft nur (Analyse, Tests), reine Doku gar nicht (`paths-ignore: '**.md'`); neuerer Push bricht älteren Lauf ab (`concurrency: cancel-in-progress`); Branch-Bau nur auf Anfrage; nutzlose Workflows deaktivieren; Pakete nur für arm64 (Android-APK, macOS; weitere Prozessor-Typen nur bei belegtem Bedarf).  WHY: Minuten privater Repos begrenzt (GitHub Free 2000/Monat); saubere Release-Liste.
**Bau/Release nur auf Zuruf:** Pakete (APK, DMG, …) und Releases entstehen nur, wenn der Nutzer im Chat „bauen" sagt (`workflow_dispatch`); lange/seltene Jobs (Datenbau) ebenso.  WHY: jeder Bau kostet Minuten, Kleinkram braucht kein neues Paket.

**Version**: 4.14 | **Last Amended**: 2026-12-05
