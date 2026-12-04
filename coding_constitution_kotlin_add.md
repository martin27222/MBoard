<!-- AUTO-SYNC aus martin27222/mzCodingConstitution (files/coding_constitution_kotlin_add.md). Hier NICHT ändern, sondern dort per PR. -->
# Coding Constitution – Zusatz Kotlin (Android/JVM)

Ergänzt `coding_constitution.md` (gilt immer).  Nur Umsetzung der sprachneutralen Regeln.  Gilt für eigenen Code; Fremdcode folgt dem Original-Stil.

| Constitution-Regel | Kotlin-Umsetzung |
|---|---|
| Explizite Typen | Öffentliche Funktionen mit Rückgabetyp; kein `Any` als Platzhalter; keine ungeprüften Casts (`as` nur nach `is`) |
| Null-Sicherheit / fail fast | Kein `!!`.  Nullable explizit behandeln; Pflichtwert fehlt → `?: error(...)` |
| Fallunterscheidung | `sealed class`/`enum` + erschöpfendes `when` (statt Flags/Strings) |
| Pure Funktionen | Entscheidungslogik in eigenem Modul ohne Android-Abhängigkeit → reine JVM-Tests ohne Robolectric |
| Debug-Logs | nur mit `if (BuildConfig.DEBUG)`; nie Nutzerinhalte in Release-Logs |
| Imports | Explizit je Klasse, keine Wildcards (`import x.*`) |
| Konfiguration | Zahlen/Schwellen als benannte Keys mit Default an EINER Stelle |
| Collections | `filter`/`map`/`sortedBy…`; Index-Schleifen nur bei messbarem Performance-Bedarf, mit WHY |
| UI | Compose; Farben/Größen aus Theme, keine festen Werte |
| Java | Eigener Code ausschließlich Kotlin |
| Threads | Kein Datei-/Datenbankzugriff auf dem UI-Thread |

**Mechanisch geprüft in CI** (`.github/mz_rules_check.py`, Workflow „MZ Rules"): `!!`, Wildcard-Imports.  Vor Commit lokal: `python3 .github/mz_rules_check.py`.

Tests: einzelne Klasse `./gradlew :<modul>:test --tests '<Klasse>'`.  Befehle je Projekt → `README.md`.
