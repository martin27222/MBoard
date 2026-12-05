# MBoard

Android-Tastatur auf Basis von [HeliBoard](https://github.com/Helium314/HeliBoard) (GPL-3.0) mit persönlicher Autokorrektur.  Eigene App neben HeliBoard.

Kotlin + Java (UI/Logik) | C++ via JNI (Wörterbuch-Engine, `app/src/main/jni/`) | Gradle Kotlin DSL | minSdk 21

| Merkmal | Wert |
|---|---|
| App-Name | MBoard (Debug: MBoard debug) |
| Paket-ID | `io.github.martin27222.mboard` (Debug: `.debug`).  Später nicht änderbar ohne Neuinstallation |
| Kotlin-Namespace | `helium314.keyboard.*` unverändert (WHY: Umbenennen = Konflikt bei jedem Upstream-Update) |
| Lizenz | GPL-3.0 (`LICENSE`); AOSP-Teile Apache-2.0 (`LICENSE-Apache-2.0`) |
| Basis | HeliBoard 4.3-beta2 (`upstream/main`, 2026-11-15) |

## Befehle

- **CI (Standardweg):** `.github/workflows/mboard-apk.yml`: Push auf main (nicht bei reinen `.md`-Änderungen) führt nur `:mboard-core:test` aus.  APK (`assembleRelease` → Artefakt `MBoard-release`) + Release nur per „Run workflow“ (Actions → MBoard APK) bzw. Zuruf „bauen“: Claude startet `gh api -X POST repos/martin27222/MBoard/actions/workflows/mboard-apk.yml/dispatches -f ref=main` (getestet 2026-12-05, Release-Schritt ok).  WHY: Constitution „Bau/Release nur auf Zuruf“.  Neuerer Lauf bricht älteren ab.  Upstream-Workflow „Test build“ (läuft bei jedem PR) in Actions deaktivieren (WHY: dauerhaft rot, s. Fallen; per Klick statt Dateiänderung, damit Upstream-Updates konfliktfrei bleiben).
- **Release / Obtainium:** Jeder Bau-Lauf erstellt ein GitHub-Release `v<version>-mboard.<build>` mit der APK als `MBoard.apk` (`main` → Release, manueller Lauf auf anderem Branch → Pre-Release).  Obtainium: App-URL `https://github.com/martin27222/MBoard` (öffentlich, kein Token nötig); Pre-Releases nur bei Bedarf einschließen.  Nutzer-Startseite: `.github/README.md` (GitHub zeigt sie vor dieser Datei).  „Neueste“ = main-Release mit höchster Build-Nummer (Release-Schritt serialisiert, s. Workflow).
- **Version:** CI setzt Build-Nummer = Laufnummer + `MBOARD_BUILD_OFFSET` (100, WHY: Repo 2026-12 neu angelegt, altes endete bei .83), `versionCode = upstream × 1000 + Build-Nummer`, `versionName = <upstream>-mboard.<build>` (`MBOARD_BUILD_NUMBER`) → jedes Release ist ein Update.
- **Signatur:** Repo-Secrets `MBOARD_KEYSTORE_BASE64`, `MBOARD_KEYSTORE_PASSWORD`, `MBOARD_KEY_ALIAS`, `MBOARD_KEY_PASSWORD`.  Ohne Secrets: Debug-Schlüssel je Lauf → APK installierbar, aber nicht als Update über eine frühere.  Schlüssel nie ändern (sonst Neuinstallation = gelernte Daten weg, außer per Export).
- **Lokal:** `./gradlew assembleRelease` (Android SDK + NDK nötig).  In Claude-Cloud-Sessions nicht möglich (`dl.google.com` gesperrt) → CI.
- **Tests:** Eigene Logik `./gradlew :mboard-core:test` (läuft in CI vor dem APK-Bau).  Original (Robolectric): `./gradlew testRunTestsUnitTest --tests '<Klasse>'`, nur betroffene Klasse; Variante `runTests` überspringt bekannte Upstream-Fehlschläge.

## Ordner

```
app/src/main/java/helium314/keyboard/   — Original (nur an Anschlussstellen ändern → README_MBOARD_CORE.md)
app/src/main/java/io/github/martin27222/mboard/ — eigener Android-Code: Brücke, Ablage, Einstellungen
mboard-core/                            — eigene Entscheidungs- und Lernlogik (reines Kotlin, mit Tests)
app/src/main/jni/                       — C++ Wörterbuch-Engine (Original, nicht ändern)
```

## READMEs

Autokorrektur (Ziel, Regeln, Fahrplan, Anschlussstellen, Grenzen): `README_MBOARD_CORE.md` | Wahrscheinlichkeitsmodell (Formeln, Startwerte, Nachbau): `README_MBOARD_MODELL.md` | Upstream-Updates: `README_UPSTREAM.md` | Original-README: `README_HELIBOARD.md`

## Projektregeln
- PRs sofort mergen, ohne auf CI zu warten (Vorgabe Martin).  WHY: main prüft nach dem Merge ohnehin.  Ein Release entsteht nur bei „bauen“ und grünem Bau.
- Merge-Methode immer **Merge-Commit**, nie Squash/Rebase.  WHY: Squash trennt den HeliBoard-Verlauf → jedes Upstream-Update wird zum Großkonflikt.

## Fallen
- Upstream-Workflow „Test build" ist rot: 12 Testklassen scheitern beim Start mit `UnsupportedOperationException at DefaultSdkProvider.java:170`.  Ursache Upstream: Robolectric `sdk=36` verlangt vermutlich Java 21; mit Java 21 hängen die Tests >2 h → zurückgenommen.  Eigene Logik ist unabhängig davon (`:mboard-core:test` in „MBoard APK“).
- Pre-Releases (manuelle Branch-Läufe) haben eigene Laufnummern zwischen den main-Releases.  Pre-Release installiert (z.B. `.27`) → Obtainium kann ein älteres main-Release (`.26`) nicht installieren (kleinerer versionCode); erst ein höheres main-Release passt.
- Build-Nummer muss < 1000 bleiben (`versionCode = upstream × 1000 + Build`), sonst überschneidet sie sich mit der nächsten Upstream-Version.  Bei ~900 Schema anpassen.
