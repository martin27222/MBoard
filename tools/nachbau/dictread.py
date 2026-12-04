"""Liest Wörter + Häufigkeitswert f aus einem .dict (Format v2).  Nur für die Simulation."""
import math
def read_words(path):
    d = open(path, "rb").read()
    assert d[:4] == b"\x9b\xc1\x3a\xfe" and int.from_bytes(d[4:6], "big") == 202
    body = d[int.from_bytes(d[8:12], "big"):]
    def cp(pos):
        b = body[pos]
        if b == 0x1F: return -1, pos + 1
        if b < 0x20: return int.from_bytes(body[pos:pos+3], "big"), pos + 3
        return b, pos + 1
    out = {}
    stack = [(0, "")]
    seen = set()
    while stack:
        pos, prefix = stack.pop()
        if pos in seen or not 0 <= pos < len(body): continue
        seen.add(pos)
        try: _array(body, cp, pos, prefix, out, stack)
        except (ValueError, IndexError, KeyError): pass   # defekter Zeiger (Datei > 16 MiB): Teilbaum auslassen
    return {w: f for w, f in out.items() if w.replace('-', '').replace("'", '').isalpha() and len(w) <= 40}
def _array(body, cp, pos, prefix, out, stack):
    if True:
        n = body[pos]; pos += 1
        if n >= 0x80:
            n = ((n & 0x7F) << 8) | body[pos]; pos += 1
        for _ in range(n):
            fl = body[pos]; pos += 1
            c, pos = cp(pos); chars = [c]
            if fl & 0x20:
                while True:
                    c, pos = cp(pos)
                    if c == -1: break
                    chars.append(c)
            w = prefix + "".join(map(chr, chars))
            if fl & 0x10:
                f = body[pos]; pos += 1
                if not fl & 0x03: out[w] = f      # 0x02 not-a-word, 0x01 possibly offensive: beide weg
                elif fl & 0x01 and not fl & 0x02: out[w] = f
            if len(w) > 48 or any(c > 0x10FFFF for c in chars): raise ValueError
            ct = fl & 0xC0
            if ct:
                sz = {0x40: 1, 0x80: 2, 0xC0: 3}[ct]
                stack.append((pos + int.from_bytes(body[pos:pos+sz], "big"), w)); pos += sz
            if fl & 0x08: pos += int.from_bytes(body[pos:pos+2], "big")
            if fl & 0x04:
                while True:
                    bf = body[pos]; pos += 1
                    pos += {0x10: 1, 0x20: 2, 0x30: 3}.get(bf & 0x30, 0)
                    if not bf & 0x80: break
def shares(words, top_share):
    """f -> Anteil: Anteil ∝ exp(k·f); k so, dass Summe = 1 und häufigstes Wort = top_share."""
    fmax = max(words.values())
    lo, hi = 0.001, 0.5
    for _ in range(60):
        k = (lo + hi) / 2
        s = sum(math.exp(k * (f - fmax)) for f in words.values())
        if 1 / s < top_share: lo = k
        else: hi = k
    return {w: math.exp(k * (f - fmax)) / s for w, f in words.items()}, k
