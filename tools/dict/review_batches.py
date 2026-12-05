"""Schneidet die Grauzone aus candidates.tsv.gz in Pakete für die KI-Durchsicht (README_BUILD_DICTS.md § Neue Wörter).
WHY Skript: Auswahl wiederholbar.  Großgeschriebenes getrennt (→ Opus), weil Sonnet in DE bei Namen/Orten am häufigsten
falsch lag; passt für EN (groß ≈ Namen), für DE wären es fast alle Nomen → dort anders aufteilen.
Aufruf: DICT_LANG=en python review_batches.py <candidates.tsv.gz> <ausgabe-ordner>"""
import gzip
import os
import sys

from languages import from_env

MIN_COUNT = 10        # WHY wie DE: darunter selten genug, dass ein Fehler kaum auffällt
MIN_COUNT_UPPER = 20  # Großgeschriebenes (→ Opus).  WHY: EN 10–19 Treffer = 32.000 meist seltene Nachnamen; Ablehnung ist
                      # dort fast immer richtig, Opus-Prüfung kostet ~1,2 Mio. Tokens
MIN_LEIPZIG = 2       # wie build.py NEW_WORD_MIN_LEIPZIG: nur Wörter, die überhaupt aufgenommen werden könnten
BATCH_SIZE = 5_000    # WHY: ~190.000 Tokens je Paket (DE gemessen) passt in einen Subagenten


def grey_zone(path: str, reasons: frozenset) -> list[tuple[str, int, str]]:
    """(wort, anzahl, grund) der Grauzone, alphabetisch.  WHY alphabetisch: Varianten eines Worts landen im selben Paket."""
    out = []
    with gzip.open(path, "rt", encoding="utf-8") as f:
        next(f)  # Kopfzeile
        for line in f:
            w, total, lz, _, reason = line.rstrip("\n").split("\t")
            if reason in reasons and int(total) >= MIN_COUNT and int(lz) >= MIN_LEIPZIG:
                out.append((w, int(total), reason))
    return sorted(out)


def write_batches(rows: list, out_dir: str, prefix: str) -> int:
    os.makedirs(out_dir, exist_ok=True)
    chunks = [rows[i:i + BATCH_SIZE] for i in range(0, len(rows), BATCH_SIZE)]
    for n, chunk in enumerate(chunks, 1):
        with open(f"{out_dir}/{prefix}_{n:02d}.tsv", "w", encoding="utf-8") as f:
            f.write("wort\tanzahl\theuristik\n")
            f.writelines(f"{w}\t{c}\t{r}\n" for w, c, r in chunk)
    return len(chunks)


def main() -> None:
    lang = from_env()
    rows = grey_zone(sys.argv[1], lang.grey_reasons)
    upper = [r for r in rows if r[0][0].isupper() and r[1] >= MIN_COUNT_UPPER]
    lower = [r for r in rows if not r[0][0].isupper()]
    print(f"grauzone {len(rows):,}: gross {len(upper):,} → Pakete opus_*, klein {len(lower):,} → Pakete sonnet_*")
    print(f"opus {write_batches(upper, sys.argv[2], 'opus')} Pakete, sonnet {write_batches(lower, sys.argv[2], 'sonnet')} Pakete")


if __name__ == "__main__":
    main()
