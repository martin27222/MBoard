"""Lädt alle Rohdaten für ein Wörterbuch (HeliBoard-Basis, Hunspell, Leipzig-Korpora, OpenSubtitles); Sprache aus DICT_LANG.
WHY eigenes Skript: Quellen liegen nur außerhalb der Claude-Cloud erreichbar → Lauf in GitHub Actions, Ergebnis im Cache."""
import gzip
import json
import os
import sys
import tarfile
import urllib.error
import urllib.request

from languages import CODEBERG, LIBREOFFICE, OPUS, Language, from_env

DATA = sys.argv[1] if len(sys.argv) > 1 else "data"
LEIPZIG = "https://downloads.wortschatz-leipzig.de/corpora"
YEARS = list(range(2025, 2009, -1))
OPUS_VERSIONS = ("v2024", "v2018")


def exists(url: str) -> bool:
    try:
        with urllib.request.urlopen(urllib.request.Request(url, method="HEAD"), timeout=30) as r:
            return r.status == 200
    except (urllib.error.URLError, TimeoutError):
        return False


def fetch(url: str, path: str) -> None:
    if os.path.exists(path):
        print(f"[cache] {path}")
        return
    print(f"[get] {url}", flush=True)
    tmp = path + ".part"
    with urllib.request.urlopen(url, timeout=120) as r, open(tmp, "wb") as f:
        while chunk := r.read(1 << 22):
            f.write(chunk)
    os.replace(tmp, path)


def leipzig_names(lang: Language) -> list[str]:
    names = []
    for typ, want in lang.leipzig.items():
        found = [f"{typ}_{y}_1M" for y in YEARS if exists(f"{LEIPZIG}/{typ}_{y}_1M.tar.gz")][:want]
        print(f"[leipzig] {typ}: {found}", flush=True)
        names += found
    if not names:
        raise SystemExit("Keine Leipzig-Korpora gefunden")
    return names


def extract_sentences(tar_path: str, out_path: str) -> None:
    if os.path.exists(out_path):
        return
    with tarfile.open(tar_path) as t:
        member = next((m for m in t.getmembers() if m.name.endswith("-sentences.txt")), None)
        if member is None:
            raise SystemExit(f"Keine sentences.txt in {tar_path}")
        src = t.extractfile(member)
        if src is None:
            raise SystemExit(f"Nicht lesbar: {member.name}")
        with open(out_path + ".part", "wb") as f:
            while chunk := src.read(1 << 22):
                f.write(chunk)
    os.replace(out_path + ".part", out_path)
    os.remove(tar_path)  # WHY: Platz sparen, nur Sätze werden gebraucht


def fixed_files(lang: Language) -> dict[str, str]:
    """Dateiname im Datenordner → URL.  Basis-Wortliste immer als base.combined (erster vorhandener Name)."""
    base = next((n for n in lang.base_wordlists if exists(f"{CODEBERG}/wordlists/{n}")), None)
    if base is None:
        raise SystemExit(f"Keine Basis-Wortliste gefunden: {lang.base_wordlists}")
    print(f"[basis] {base}", flush=True)
    files = {
        "base.combined": f"{CODEBERG}/wordlists/{base}",
        "wordlist_combined.py": f"{CODEBERG}/scripts/wordlist_combined.py",
        "dicttool_aosp.jar": f"{CODEBERG}/dicttool_aosp.jar",
        "spell.dic": f"{LIBREOFFICE}/{lang.hunspell}.dic",
        "spell.aff": f"{LIBREOFFICE}/{lang.hunspell}.aff",
    }
    if lang.foreign_hunspell is not None:
        # WHY: nur Filter gegen fremdsprachige Wörter/Namen unter den neuen Wörtern (word_filter.py), nicht ausgeliefert
        files["foreign.dic"] = f"{LIBREOFFICE}/{lang.foreign_hunspell}.dic"
    return files


def fetch_subtitles(url: str, path: str, every: int) -> int:
    """Streamt OpenSubtitles und behält jede every-te Zeile (gzip Stufe 1).  Gibt die Gesamtzahl der Zeilen zurück.
    WHY Streamen: EN-Datei passt nicht sinnvoll auf die Runner-Platte und in die Laufzeit; jede n-te statt erste n Zeilen
    → alle Filme/Jahrgänge vertreten."""
    print(f"[get] {url} (jede {every}. Zeile)", flush=True)
    tmp = path + ".part"
    total = 0
    with urllib.request.urlopen(url, timeout=120) as r, gzip.open(r, "rb") as src, \
            gzip.open(tmp, "wb", compresslevel=1) as dst:
        for line in src:
            if total % every == 0:
                dst.write(line)
            total += 1
            if total % 50_000_000 == 0:
                print(f"[untertitel] {total:,} Zeilen", flush=True)
    os.replace(tmp, path)
    print(f"[untertitel] {total:,} Zeilen gesamt, {total // every + 1:,} behalten", flush=True)
    return total


def main() -> None:
    lang = from_env()
    os.makedirs(f"{DATA}/corpora", exist_ok=True)
    for name, url in fixed_files(lang).items():
        fetch(url, f"{DATA}/{name}")
    sources = []
    for n in leipzig_names(lang):
        out = f"{DATA}/corpora/{n}.txt"
        if not os.path.exists(out):
            fetch(f"{LEIPZIG}/{n}.tar.gz", f"{DATA}/{n}.tar.gz")
            extract_sentences(f"{DATA}/{n}.tar.gz", out)
        sources.append({"name": n, "path": out, "kind": "leipzig"})
    version = next((v for v in OPUS_VERSIONS if exists(f"{OPUS}/{v}/mono/{lang.opus_lang}.txt.gz")), None)
    if version is None:
        raise SystemExit("OpenSubtitles nicht erreichbar")
    out = f"{DATA}/corpora/opensubtitles_{lang.opus_lang}.txt.gz"
    if not os.path.exists(out):
        fetch_subtitles(f"{OPUS}/{version}/mono/{lang.opus_lang}.txt.gz", out, lang.subtitle_every)
    sources.append({"name": f"{version}_{lang.opus_lang}_jede_{lang.subtitle_every}", "path": out, "kind": "subtitles"})
    with open(f"{DATA}/sources.json", "w") as f:
        json.dump(sources, f, indent=1)
    print(json.dumps(sources, indent=1))


if __name__ == "__main__":
    main()
