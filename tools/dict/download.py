"""Lädt alle Rohdaten für das DE-Wörterbuch (HeliBoard-Basis, Hunspell, Leipzig-Korpora, OpenSubtitles).
WHY eigenes Skript: Quellen liegen nur außerhalb der Claude-Cloud erreichbar → Lauf in GitHub Actions, Ergebnis im Cache."""
import json
import os
import sys
import tarfile
import urllib.error
import urllib.request

DATA = sys.argv[1] if len(sys.argv) > 1 else "data"
CODEBERG = "https://codeberg.org/Helium314/aosp-dictionaries/raw/branch/main"
FIXED = {
    "main_de.combined": f"{CODEBERG}/wordlists/main_de.combined",
    "wordlist_combined.py": f"{CODEBERG}/scripts/wordlist_combined.py",
    "dicttool_aosp.jar": f"{CODEBERG}/dicttool_aosp.jar",
    "de_DE_frami.dic": "https://raw.githubusercontent.com/LibreOffice/dictionaries/master/de/de_DE_frami.dic",
    "de_DE_frami.aff": "https://raw.githubusercontent.com/LibreOffice/dictionaries/master/de/de_DE_frami.aff",
    # WHY: nur als Filter gegen englische Wörter/Namen unter den neuen Wörtern (word_filter.py), wird nicht ausgeliefert
    "en_US.dic": "https://raw.githubusercontent.com/LibreOffice/dictionaries/master/en/en_US.dic",
}
LEIPZIG = "https://downloads.wortschatz-leipzig.de/corpora"
# Korpus-Typ → Anzahl neuester Jahrgänge.  WHY mehrere news-Jahrgänge: größte, sauberste Quelle.
LEIPZIG_TYPES = {
    "deu_news": 4,
    "deu_newscrawl-public": 2,
    "deu_wikipedia": 1,
    "deu-de_web": 1,
    "deu-de_web-public": 1,
    "deu_web": 1,
    "deu_mixed-typical": 1,
}
YEARS = list(range(2025, 2009, -1))
OPUS = ["https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2024/mono/de.txt.gz",
        "https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/de.txt.gz"]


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


def leipzig_names() -> list[str]:
    names = []
    for typ, want in LEIPZIG_TYPES.items():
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


def main() -> None:
    os.makedirs(f"{DATA}/corpora", exist_ok=True)
    for name, url in FIXED.items():
        fetch(url, f"{DATA}/{name}")
    sources = []
    for n in leipzig_names():
        out = f"{DATA}/corpora/{n}.txt"
        if not os.path.exists(out):
            fetch(f"{LEIPZIG}/{n}.tar.gz", f"{DATA}/{n}.tar.gz")
            extract_sentences(f"{DATA}/{n}.tar.gz", out)
        sources.append({"name": n, "path": out, "kind": "leipzig"})
    opus = next((u for u in OPUS if exists(u)), None)
    if opus is None:
        raise SystemExit("OpenSubtitles nicht erreichbar")
    out = f"{DATA}/corpora/opensubtitles_de.txt.gz"
    fetch(opus, out)
    sources.append({"name": opus.split("/")[-3] + "_de", "path": out, "kind": "subtitles"})
    with open(f"{DATA}/sources.json", "w") as f:
        json.dump(sources, f, indent=1)
    print(json.dumps(sources, indent=1))


if __name__ == "__main__":
    main()
