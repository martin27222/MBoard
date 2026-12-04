"""Prüft ein Haupt-Wörterbuch (Format v2, .dict) auf Zeiger, die die Engine falsch lesen würde.
WHY: dicttool schreibt Abstände mit max. 3 Byte und kürzt größere still (mod 2^24) → Engine liest Müll und stürzt ab
(SIGABRT „stack corruption" in NgramListenerForPrediction::onVisitEntry).  Aufruf: python check_dict.py <datei.dict>"""
import sys

BODY_LIMIT = 1 << 24       # 3-Byte-Abstände: Körper ab 16 MiB nicht mehr sicher adressierbar
MAX_WORD_LENGTH = 48       # Engine-Puffer (defines.h)
MAX_REPORTED = 20


def _read_header_size(d: bytes) -> int:
    if d[:4] != b"\x9b\xc1\x3a\xfe":
        raise ValueError("kein HeliBoard/AOSP-Wörterbuch (Magic falsch)")
    if int.from_bytes(d[4:6], "big") != 202:
        raise ValueError("nur Format v2 (202) wird geprüft")
    return int.from_bytes(d[8:12], "big")


def body_size(path: str) -> int:
    d = open(path, "rb").read()
    return len(d) - _read_header_size(d)


def find_problems(path: str) -> list[str]:
    """Läuft den ganzen Baum ab.  Leere Liste = Engine kann jedes Wort und jedes Folgewort korrekt lesen."""
    d = open(path, "rb").read()
    body = d[_read_header_size(d):]
    size = len(body)
    problems: list[str] = []
    if size >= BODY_LIMIT:
        problems.append(f"Körper {size:,} Byte ≥ {BODY_LIMIT:,} (3-Byte-Abstände laufen über)")

    def read_cp(pos: int) -> tuple[int, int]:
        b = body[pos]
        if b == 0x1F:
            return -1, pos + 1
        if b < 0x20:
            return int.from_bytes(body[pos:pos + 3], "big"), pos + 3
        return b, pos + 1  # WHY ohne Tabelle: dicttool v2 schreibt keine codePointTable

    terminals: set[int] = set()
    bigram_targets: list[tuple[int, int]] = []
    seen_arrays: set[int] = set()
    stack: list[tuple[int, int]] = [(0, 0)]  # (Array-Position, Präfixlänge)
    while stack and len(problems) < MAX_REPORTED:
        pos, depth = stack.pop()
        if pos in seen_arrays or not 0 <= pos < size:
            problems.append(f"Kind-Array {pos} ungültig oder doppelt")
            continue
        seen_arrays.add(pos)
        n = body[pos]
        pos += 1
        if n >= 0x80:
            n = ((n & 0x7F) << 8) | body[pos]
            pos += 1
        for _ in range(n):
            start = pos
            if pos >= size:
                problems.append(f"Knoten {start} hinter Dateiende")
                break
            fl = body[pos]
            pos += 1
            c, pos = read_cp(pos)
            length = 1
            if c == -1 or c > 0x10FFFF:
                problems.append(f"Knoten {start}: ungültiges Zeichen (Zeiger zeigt vermutlich in Datenmüll)")
                break
            if fl & 0x20:
                while True:
                    c, pos = read_cp(pos)
                    if c == -1:
                        break
                    if c > 0x10FFFF or length > MAX_WORD_LENGTH:
                        problems.append(f"Knoten {start}: ungültige Zeichenfolge")
                        break
                    length += 1
            word_len = depth + length
            if word_len > MAX_WORD_LENGTH:
                problems.append(f"Knoten {start}: Wort länger als {MAX_WORD_LENGTH} Zeichen")
            if fl & 0x10:
                pos += 1
                terminals.add(start)
            ct = fl & 0xC0
            if ct:
                sz = {0x40: 1, 0x80: 2, 0xC0: 3}[ct]
                stack.append((pos + int.from_bytes(body[pos:pos + sz], "big"), word_len))
                pos += sz
            if fl & 0x08:
                pos += int.from_bytes(body[pos:pos + 2], "big")
            if fl & 0x04:
                while True:
                    bf = body[pos]
                    pos += 1
                    origin = pos
                    sz = {0x10: 1, 0x20: 2, 0x30: 3}.get(bf & 0x30, 0)
                    off = int.from_bytes(body[pos:pos + sz], "big")
                    pos += sz
                    bigram_targets.append((start, origin - off if bf & 0x40 else origin + off))
                    if not bf & 0x80:
                        break
    bad = [(s, t) for s, t in bigram_targets if t not in terminals]
    if bad:
        problems.append(f"{len(bad):,} Folgewort-Zeiger zeigen auf kein Wort, z.B. {bad[:3]}")
    return problems


if __name__ == "__main__":
    found = find_problems(sys.argv[1])
    print("\n".join(found) if found else "ok")
    sys.exit(1 if found else 0)
