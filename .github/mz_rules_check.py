# AUTO-SYNC aus martin27222/mzCodingConstitution (ci/mz_rules_check.py). Hier NICHT ändern, sondern dort per PR.
"""Prüft mechanische Constitution-Regeln im gesamten Repo; Exit 1 bei Verstoß (CI wird rot).
Exports: find_violations, main.  Lauf: python3 .github/mz_rules_check.py [pfade...]  (Standard: ganzes Repo)
WHY Skript statt Linter-Plugin: kein Eingriff in den Build, 0 Abhängigkeiten, zentral gepflegt.
WHY alle Dateien statt nur neue Zeilen: vorhandene Verstöße sollen auffallen und behoben werden (Vorgabe)."""
import re
import subprocess
import sys

# Dateiendung → [(Regel-ID, Muster auf Code ohne Strings/Kommentare, Hinweis)]
RULES = {
    ".kt": [
        ("kotlin-bang", re.compile(r"!!"), "kein `!!` → Nullable explizit behandeln (`?: error(...)`)"),
        ("kotlin-wildcard-import", re.compile(r"^\s*import\s+[\w.]+\.\*\s*$"), "keine Wildcard-Imports"),
    ],
}


def strip_strings_and_comments(text: str) -> str:
    """Ersetzt Strings, Zeichen-Literale und Kommentare durch Leerzeichen; Zeilenumbrüche bleiben (Zeilennummern stimmen).
    WHY: `!!` in Texten/Kommentaren ist kein Verstoß.  Grenze: Ausdrücke in `${...}` innerhalb von Strings werden nicht geprüft."""
    out, i, n = [], 0, len(text)
    blank = lambda s: re.sub(r"[^\n]", " ", s)
    while i < n:
        if text.startswith("//", i):
            j = text.find("\n", i)
            j = n if j == -1 else j
        elif text.startswith("/*", i):
            j = text.find("*/", i + 2)
            j = n if j == -1 else j + 2
        elif text.startswith('"""', i):
            j = text.find('"""', i + 3)
            j = n if j == -1 else j + 3
        elif text[i] in "\"'":
            q, j = text[i], i + 1
            while j < n and text[j] != q and text[j] != "\n":
                j += 2 if text[j] == "\\" else 1
            j = min(j + 1, n)
        else:
            out.append(text[i])
            i += 1
            continue
        out.append(blank(text[i:j]))
        i = j
    return "".join(out)


def find_violations(path: str, text: str) -> list[tuple[int, str, str]]:
    """Rückgabe: [(Zeile, Regel-ID, Hinweis)] für eine Datei."""
    rules = next((r for ext, r in RULES.items() if path.endswith(ext)), None)
    if not rules:
        return []
    code = strip_strings_and_comments(text)
    return [(no, rid, hint) for no, line in enumerate(code.splitlines(), 1) for rid, rx, hint in rules if rx.search(line)]


def main(paths: list[str]) -> int:
    # WHY -z: Dateinamen mit Leerzeichen.
    files = subprocess.run(["git", "ls-files", "-z", "--", *(paths or ["."])], capture_output=True, text=True, check=True).stdout.split("\0")
    found = []
    for f in files:
        if any(f.endswith(ext) for ext in RULES):
            with open(f, encoding="utf-8", errors="replace") as fh:
                found += [f"{f}:{no}: [{rid}] {hint}" for no, rid, hint in find_violations(f, fh.read())]
    print("\n".join(found) if found else "Keine Verstöße.")
    print(f"{len(found)} Verstoß/Verstöße." if found else "", file=sys.stderr)
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
