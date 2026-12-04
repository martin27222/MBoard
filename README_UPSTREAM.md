# Upstream (HeliBoard)

Original: `https://github.com/Helium314/HeliBoard` (GPL-3.0).  Verlauf ist vollständig enthalten; MBoard-Commits liegen obenauf.

## Einrichten (einmal je Klon)

```
git remote add upstream https://github.com/Helium314/HeliBoard.git
git fetch upstream --tags
```

## Update einspielen

1. `git fetch upstream --tags` → Ziel wählen (Release-Tag bevorzugt, z.B. `v4.3`).
2. Eigener Branch: `git checkout -b upstream-<tag> main && git merge <tag>`
3. Konflikte nur an markierten Stellen erwartet (Liste unten).  Regel: Upstream-Code übernehmen, MBoard-Änderung neu einsetzen.
4. Prüfen: `grep -rn "MBOARD" settings.gradle app/build.gradle.kts app/src` zeigt alle Code-Anschlussstellen; Liste unten muss vollständig erfüllt sein.  Danach `./gradlew :mboard-core:test`.
5. Neue Upstream-Übersetzungen mit „HeliBoard" in den 3 Namens-Strings: Branding-Befehl unten erneut ausführen.
6. Push → CI baut APK → auf Handy testen → PR nach `main`.

## Geänderte Original-Dateien (vollständige Liste)

| Datei | Änderung |
|---|---|
| `LICENSE` | unverändert GPL-3.0 (Apache-Datei des Initial-Commits per Merge verworfen) |
| `README.md` | ersetzt; Original → `README_HELIBOARD.md` |
| `app/src/test/…/InputTest.kt:101` | `!!` ergänzt, Upstream-Test kompilierte nicht |
| `app/build.gradle.kts` | `applicationId`, Signatur aus Secrets, APK-Dateiname, Version mit CI-Laufnummer, `testBuildType = "runTests"` (Marker `MBOARD:`) |
| `app/src/main/res/values/donottranslate.xml` | `english_ime_name` = MBoard |
| `app/src/{debug,debugNoMinify}/res/values/strings.xml` | „MBoard debug" |
| `app/src/{main,debug,debugNoMinify}/res/values/{clip_provider,gesture_data}.xml` | Provider-Authorities auf `io.github.martin27222.mboard…` (WHY: Android verweigert Installation bei doppelter Authority neben HeliBoard) |
| `app/src/main/res/values*/strings.xml` | „HeliBoard" → „MBoard" nur in `ime_settings`, `spell_checker_service_name`, `android_spell_checker_settings` |
| `settings.gradle`, `app/build.gradle.kts` | Modul `:mboard-core` eingebunden |
| `Suggest.kt`, `InputLogic.java`, `SettingsNavHost.kt`, `MainSettingsScreen.kt`, `DictionaryFacilitator.java` + beide Implementierungen | Anschlussstellen der Bewertungsschicht → Tabelle in `README_MBOARD_CORE.md` |

Nicht geändert (bewusst): Kotlin-Pakete `helium314.keyboard.*`, Broadcast-Aktion `helium314.keyboard.latin.ACTION_SEND_INTENT` (Kompatibilität mit Automations-Apps), Verweise auf das HeliBoard-Projekt (Wiki, Gestendaten-Projekt), Upstream-Workflows.

## Branding-Befehl (Übersetzungen)

```
python3 - <<'PY'
import re,glob
for f in glob.glob('app/src/main/res/values*/strings.xml'):
    s=open(f).read()
    t=re.sub(r'(<string name="(?:ime_settings|spell_checker_service_name|android_spell_checker_settings)"[^>]*>)([^<]*)</string>',lambda m:m.group(1)+m.group(2).replace('HeliBoard','MBoard')+'</string>',s)
    if t!=s: open(f,'w').write(t)
PY
```

## Hinweis

HeliBoard nimmt keine KI-erzeugten Beiträge an (`AI_USAGE.md`).  Betrifft nur Rückgabe an das Original.
