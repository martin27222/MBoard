"""Baut main_de neu: zählt Wörter und Wortpaare aus Leipzig + OpenSubtitles in EINEM Durchlauf und vergleicht mit main_de.
WHY Neuzählen statt Mischen: eine Zählung = eine einheitliche Häufigkeitsskala (f) für alle Quellen."""
import gzip
import json
import math
import os
import subprocess
import sys
import time
from array import array
from collections import Counter

import numpy as np
import regex

DATA = sys.argv[1]
OUT = sys.argv[2]
sys.path.insert(0, DATA)
from wordlist_combined import DictionaryHeader, WordlistCombined  # noqa: E402

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from check_dict import BODY_LIMIT, body_size, find_problems  # noqa: E402

# ---- Konfiguration (alle Schwellen an EINER Stelle) ----
TEST_EVERY = 50            # jede 50. Zeile = Testsatz, nie gezählt
MAX_TEST_PAIRS = 400_000   # je Quellgruppe
NEW_WORD_MIN_COUNT = int(os.environ.get("NWMC", 30))    # neues Wort nur bei ≥30 Vorkommen außerhalb Satzanfang ...
NEW_WORD_MIN_LEIPZIG = 5   # ... davon ≥5 in Leipzig
NEW_WORD_MAX_CHECK = 150_000  # ... und nur die häufigsten Kandidaten prüfen (Hunspell ist langsam)
PAIR_MIN_COUNT = 3         # Wortpaar erst ab 3 (gewichteten) Vorkommen
PAIR_MIN_PROB = 0.002      # und P(b|a) ≥ 0,2 %
MAX_NEXT = 12              # Folgewörter je Wort.  WHY >3: Paare stützen auch die Korrektur, nicht nur die Leiste
BIGRAM_P_FLOOR = 1e-3      # P(b|a) → Stufe 0..1 auf log-Skala zwischen 0,1 % und 100 %
F_MIN, F_MAX = 15, 254     # wie HeliBoard-Skript (Werte < 15 sind Sonderwerte)
ID_BITS = 21               # Wort-ID ≤ 2^21 (2,09 Mio.)
CHUNK_TOKENS = 20_000_000
N_BUCKETS = 16
BODY_TARGET = int(BODY_LIMIT * 0.97)  # Zielgröße Wörterbuch-Körper.  WHY: Format v2 adressiert nur 3 Byte (< 16 MiB), Rest = Puffer
BYTES_PER_PAIR_EST = 4     # Startschätzung je Paar (1 Flag + ≤3 Byte Abstand); ab 2. Versuch gemessen
MAX_BUILD_ATTEMPTS = 5
DIAGNOSE = os.environ.get("DIAGNOSE") == "1"  # 1 = nur Liste unbekannter Wörter ausgeben, kein Wörterbuch bauen
DIAG_TOP = 300_000         # Diagnose: so viele häufigste unbekannte Wörter in die Liste
DIAG_THRESHOLDS = [(mc, ml, hs) for mc in (3, 5, 10, 20, 30) for ml in (0, 2, 5) for hs in (False, True)]
TMP = os.environ.get("RUNNER_TEMP", "/tmp") + "/pairs"
V_OLD = 0

WORD_RE = regex.compile(r"^\p{L}[\p{L}'-]*(?<!['-])$")
LEAD = "\"'„“”‚‘»«([{<*_¿¡"
TRAIL = "\"'„“”‚‘»«)]}>*_"
END = ".!?…"
BREAK = ",;:"


def log(*a) -> None:
    print(time.strftime("%H:%M:%S"), *a, flush=True)


def open_text(path: str):
    if path.endswith(".gz"):
        return gzip.open(path, "rt", encoding="utf-8", errors="replace")
    return open(path, encoding="utf-8", errors="replace")


def lines_of(src: dict):
    """Liefert (ist_test, text).  Leipzig: 'id<TAB>satz'."""
    with open_text(src["path"]) as f:
        for i, line in enumerate(f):
            if src["kind"] == "leipzig":
                line = line.split("\t", 1)[-1]
            yield i % TEST_EVERY == 0, line


def segments(line: str):
    """Zerlegt eine Zeile in Ketten zusammenhängender Wörter: Liste von (wort, satzanfang).
    Kette bricht bei Satzzeichen, Zahlen, Nicht-Wörtern."""
    chain: list = []
    start = True
    for raw in line.replace("’", "'").split():
        if raw in ("-", "–", "—"):
            if chain:
                yield chain
            chain, start = [], True
            continue
        core = raw.lstrip(LEAD)
        lead_cut = len(core) != len(raw)
        stripped = core.rstrip(TRAIL + END + BREAK)
        tail = core[len(stripped):]
        core = stripped
        if lead_cut and chain:
            yield chain
            chain = []
        if core and WORD_RE.match(core) and len(core) < 48:
            chain.append((core, start))
            start = False
        else:
            if chain:
                yield chain
            chain = []
        if tail:
            if chain:
                yield chain
            chain = []
            if any(c in END for c in tail):
                start = True
    if chain:
        yield chain


def resolve(word: str, at_start: bool, vocab: dict):
    """Wort → ID.  Satzanfang: kleingeschriebene Form bevorzugen, falls bekannt."""
    if at_start and word[0].isupper():
        low = word[0].lower() + word[1:]
        if low in vocab:
            return vocab[low]
    return vocab.get(word)


def read_vocab() -> tuple[list[str], dict[str, int], dict[str, list[str]]]:
    """Liest main_de.combined schlank: Wörter + alte Folgewörter (Reihenfolge = Rang)."""
    words, old_next, cur = [], {}, None
    with open(f"{DATA}/main_de.combined", encoding="utf-8") as f:
        for line in f:
            s = line.strip()
            if s.startswith("word="):
                cur = s[5:].split(",f=")[0]
                words.append(cur)
            elif s.startswith("bigram=") and cur is not None:
                b, fv = s[7:].rsplit(",f=", 1)
                old_next.setdefault(cur, []).append((int(fv), b))
    old_next = {a: [b for _, b in sorted(v)] for a, v in old_next.items()}
    return words, {w: i for i, w in enumerate(words)}, old_next


def count_oov(sources: list, vocab: dict) -> tuple[dict[str, Counter], dict[str, int]]:
    """Durchlauf 1: Tokens je Quellart zählen + unbekannte Wörter (nicht am Satzanfang) je Quellart.
    Einmal-Vorkommen werden alle 2 Mio. Zeilen verworfen (Speicher) → seltene Anzahlen leicht zu niedrig."""
    oov: dict[str, Counter] = {"leipzig": Counter(), "subtitles": Counter()}
    tokens = {"leipzig": 0, "subtitles": 0}
    for src in sources:
        log("oov", src["name"])
        o = oov[src["kind"]]
        n = 0
        for is_test, line in lines_of(src):
            if is_test:
                continue
            for chain in segments(line):
                tokens[src["kind"]] += len(chain)
                for w, st in chain:
                    if not st and w not in vocab:
                        o[w] += 1
            n += 1
            if n % 2_000_000 == 0:
                oov[src["kind"]] = o = Counter({k: v for k, v in o.items() if v > 1})  # WHY: Speicher
    log(f"tokens je Quellart {tokens}")
    return oov, tokens


def lower_known(w: str, vocab: dict) -> bool:
    """WHY: „Wunderbar" neben „wunderbar" = falsche Großschreibung, kein neues Wort."""
    return (w[0].lower() + w[1:]) in vocab


def hunspell_ok(words: list[str]) -> set[str]:
    """Wörter, die Hunspell de_DE kennt.  Langsam (spylls) → nur für begrenzte Kandidatenlisten."""
    from spylls.hunspell import Dictionary
    d = Dictionary.from_files(f"{DATA}/de_DE_frami")
    ok = set()
    t0 = time.time()
    for i, w in enumerate(words):
        if d.lookuper(w, capitalization=False, allow_nosuggest=False):
            ok.add(w)
        if i % 10000 == 0:
            log(f"hunspell {i}/{len(words)} ok={len(ok)} {time.time() - t0:.0f}s")
    return ok


def select_new_words(oov: dict[str, Counter], vocab: dict) -> list[str]:
    """Neues Wort: ≥ NEW_WORD_MIN_COUNT, ≥ NEW_WORD_MIN_LEIPZIG in Leipzig, Hunspell kennt es.
    WHY Leipzig-Pflicht: reine Untertitel-Wörter sind oft Namen oder Vulgäres."""
    total = oov["leipzig"] + oov["subtitles"]
    cands = [w for w, c in total.most_common(NEW_WORD_MAX_CHECK)
             if c >= NEW_WORD_MIN_COUNT and oov["leipzig"][w] >= NEW_WORD_MIN_LEIPZIG and not lower_known(w, vocab)]
    log(f"oov kandidaten {len(cands)}")
    ok = hunspell_ok(cands)
    new = [w for w in cands if w in ok]
    log(f"neue Wörter {len(new)}; Beispiele: {new[:40]}")
    return new


def write_diagnosis(oov: dict[str, Counter], tokens: dict[str, int], vocab: dict) -> None:
    """Diagnose statt Bau: welche unbekannten Wörter wie oft vorkommen und was eine Schwelle bringen würde.
    Ausgabe: oov_top.tsv.gz (häufigste DIAG_TOP Wörter) + oov_report.json (Wirkung je Schwelle)."""
    total = oov["leipzig"] + oov["subtitles"]
    top = [(w, c) for w, c in total.most_common(DIAG_TOP)]
    checked = [w for w, _ in top[:NEW_WORD_MAX_CHECK] if not lower_known(w, vocab)]
    ok = hunspell_ok(checked)
    checked_set = set(checked)
    with gzip.open(f"{OUT}/oov_top.tsv.gz", "wt", encoding="utf-8") as f:
        f.write("wort\tgesamt\tleipzig\tuntertitel\tkleinform_bekannt\thunspell\n")
        for w, c in top:
            hs = ("1" if w in ok else "0") if w in checked_set else "-"
            f.write(f"{w}\t{c}\t{oov['leipzig'][w]}\t{oov['subtitles'][w]}\t{int(lower_known(w, vocab))}\t{hs}\n")

    oov_tokens = {k: sum(v.values()) for k, v in oov.items()}

    def effect(min_count: int, min_leipzig: int, need_hunspell: bool) -> dict:
        sel = [w for w, c in top if c >= min_count and oov["leipzig"][w] >= min_leipzig and not lower_known(w, vocab)
               and (not need_hunspell or w in ok)]
        return {"min_gesamt": min_count, "min_leipzig": min_leipzig, "hunspell": need_hunspell, "woerter": len(sel),
                "abgedeckt_%_aller_tokens": {k: round(100 * sum(oov[k][w] for w in sel) / max(tokens[k], 1), 3)
                                             for k in tokens}}

    report = {
        "tokens_je_quellart": tokens,
        "unbekannt_%_aller_tokens_ohne_satzanfang": {k: round(100 * oov_tokens[k] / max(tokens[k], 1), 2) for k in tokens},
        "unbekannte_typen": {k: len(v) for k, v in oov.items()},
        "liste": {"eintraege": len(top), "hunspell_geprueft": len(checked), "hunspell_ok": len(ok),
                  "kleinste_anzahl_in_liste": top[-1][1] if top else 0},
        "schwellen": [effect(mc, ml, hs) for mc, ml, hs in DIAG_THRESHOLDS],
    }
    json.dump(report, open(f"{OUT}/oov_report.json", "w"), ensure_ascii=False, indent=1)
    log(f"diagnose fertig: {json.dumps(report, ensure_ascii=False)}")


def count(sources: list, vocab: dict, V: int, weights: dict[str, int]):
    """Durchlauf 2: Wort- und Paarzählung (Training) + Testpaare sammeln."""
    uni = [0] * V
    n_flush = 0
    buf = array("q")
    os.makedirs(TMP, exist_ok=True)
    test: dict[str, list] = {"leipzig": [], "subtitles": []}
    test_tokens = {"leipzig": [0, 0, 0], "subtitles": [0, 0, 0]}  # gesamt, oov_alt, oov_neu
    shift = ID_BITS

    def flush():
        nonlocal buf, n_flush
        if len(buf):
            k, c = np.unique(np.frombuffer(buf, dtype=np.int64), return_counts=True)
            bucket = (k >> shift) % N_BUCKETS
            for bi in range(N_BUCKETS):
                m = bucket == bi
                np.save(f"{TMP}/p{bi}_{n_flush}.npy", np.stack([k[m], c[m].astype(np.int64)]))
            n_flush += 1
            buf = array("q")

    flush_weights: list[int] = []
    for src in sources:
        log("count", src["name"])
        w_src = weights[src["kind"]]
        tp = test[src["kind"]]
        tt = test_tokens[src["kind"]]
        for is_test, line in lines_of(src):
            for chain in segments(line):
                if is_test:
                    ids = []
                    for w, st in chain:
                        tt[0] += 1
                        i = resolve(w, st, vocab)
                        if i is None:
                            tt[2] += 1
                        if i is None or i >= V_OLD:
                            tt[1] += 1
                        ids.append(i)
                    if len(tp) < MAX_TEST_PAIRS:
                        tp.extend((a, b) for a, b in zip(ids, ids[1:]) if a is not None)
                    continue
                prev = None
                for w, st in chain:
                    i = resolve(w, st, vocab)
                    if i is None:
                        prev = None
                        continue
                    uni[i] += w_src
                    if prev is not None:
                        buf.append((prev << shift) | i)
                    prev = i
            if len(buf) >= CHUNK_TOKENS:
                flush()
                flush_weights.append(w_src)
        if len(buf):
            flush()
            flush_weights.append(w_src)
    log(f"tokens {sum(uni):,}, {n_flush} Teilstücke")
    return np.array(uni, dtype=np.int64), flush_weights, test, test_tokens


def load_bucket(bi: int, flush_weights: list[int]):
    """Führt alle Teilstücke eines Buckets zusammen.  WHY Buckets: alle Paare auf einmal sprengen 8 GB RAM."""
    parts = [np.load(f"{TMP}/p{bi}_{n}.npy") for n in range(len(flush_weights))]
    k = np.concatenate([p[0] for p in parts])
    c = np.concatenate([p[1] * w for p, w in zip(parts, flush_weights)])
    del parts
    uk, inv = np.unique(k, return_inverse=True)
    return uk, np.bincount(inv, weights=c).astype(np.int64)


def unigram_f(uni: np.ndarray) -> np.ndarray:
    """log-Skala wie HeliBoard-Skript, +1 damit ungesehene (aber gültige) Wörter f=15 erhalten."""
    lc = np.log(uni + 1.0)
    return (lc / lc.max() * (F_MAX - F_MIN) + F_MIN).astype(np.int64)


def select_bigrams(uni: np.ndarray, flush_weights: list[int], f: np.ndarray):
    nxt: dict[int, list] = {}
    distinct = 0
    for bi in range(N_BUCKETS):
        k, c = load_bucket(bi, flush_weights)
        distinct += len(k)
        a, b = k >> ID_BITS, k & ((1 << ID_BITS) - 1)
        p = c / np.maximum(uni[a], 1)
        keep = (c >= PAIR_MIN_COUNT) & (p >= PAIR_MIN_PROB)
        a, b, c, p = a[keep], b[keep], c[keep], p[keep]
        order = np.lexsort((-c, a))
        a, b, c, p = a[order], b[order], c[order], p[order]
        first = np.r_[True, a[1:] != a[:-1]]
        grp_start = np.maximum.accumulate(np.where(first, np.arange(len(a)), 0))
        rank = np.arange(len(a)) - grp_start
        keep = rank < MAX_NEXT
        a, b, c, p = a[keep], b[keep], c[keep], p[keep]
        # Kodierung wie Engine: f_paar ∈ [f_b, 255]; 16 Stufen dazwischen (probability_utils.h computeProbabilityForBigram)
        s = np.clip((np.log(p) - math.log(BIGRAM_P_FLOOR)) / -math.log(BIGRAM_P_FLOOR), 0, 1)
        fb = f[b]
        fbig = np.minimum(255, fb + np.round((255 - fb) * s)).astype(np.int64)
        for ai, bj, fv, cv in zip(a.tolist(), b.tolist(), fbig.tolist(), c.tolist()):
            nxt.setdefault(ai, []).append((bj, fv, cv))
    log(f"paare verschieden {distinct:,}, behalten {sum(map(len, nxt.values())):,}")
    return nxt


def limit_pairs(nxt: dict, max_pairs: int) -> dict:
    """Behält global die max_pairs häufigsten Paare (gewichtete Anzahl); Reihenfolge je Wort bleibt.
    WHY häufigste: sie treffen am öftesten zu, seltene Paare tragen pro Byte am wenigsten bei."""
    counts = sorted((cv for lst in nxt.values() for _, _, cv in lst), reverse=True)
    if max_pairs >= len(counts):
        return nxt
    cut = counts[max_pairs]  # Anzahl des ersten Paars, das nicht mehr passt
    # WHY > statt >=: gleiche Anzahl an der Grenze komplett raus → Ergebnis ≤ max_pairs, unabhängig von Reihenfolge
    out = {a: [e for e in lst if e[2] > cut] for a, lst in nxt.items()}
    return {a: lst for a, lst in out.items() if lst}


def make_dict(wl, words: list, nxt: dict, dict_path: str) -> int:
    """Schreibt .combined, ruft dicttool, gibt Körpergröße zurück."""
    for i, w in enumerate(words):
        wl.words[w].bigrams = {words[b]: fv for b, fv, _ in nxt.get(i, [])}
    comb = f"{OUT}/main_de_mboard.combined"
    wl.write_to_file(comb)
    r = subprocess.run(["java", "-Xmx5g", "-jar", f"{DATA}/dicttool_aosp.jar", "makedict", "-s", comb, "-d", dict_path],
                       capture_output=True, text=True)
    warn = (r.stdout + r.stderr).splitlines()
    log(f"dicttool exit {r.returncode}, {len(warn)} Meldungen; erste: {warn[:15]}")
    if r.returncode != 0 or not os.path.exists(dict_path):
        raise SystemExit("dicttool fehlgeschlagen")
    return body_size(dict_path)


def build_within_limit(wl, words: list, nxt: dict, dict_path: str) -> dict:
    """Baut mit so vielen Paaren wie unter BODY_TARGET passen; prüft das Ergebnis.  Gibt die verwendeten Paare zurück.
    WHY Schleife: Größe je Paar hängt von Abstandslängen ab → erst messen, dann linear nachschätzen."""
    n = sum(map(len, nxt.values()))
    points: list[tuple[int, int]] = []
    for attempt in range(MAX_BUILD_ATTEMPTS):
        used = limit_pairs(nxt, n)
        n_used = sum(map(len, used.values()))
        size = make_dict(wl, words, used, dict_path)
        log(f"versuch {attempt + 1}: {n_used:,} paare → körper {size:,} byte (grenze {BODY_LIMIT:,})")
        if size < BODY_LIMIT:
            problems = find_problems(dict_path)
            if problems:
                raise SystemExit(f"Wörterbuch fehlerhaft: {problems}")
            return used
        points.append((n_used, size))
        if len(points) >= 2 and points[-1][0] != points[-2][0]:
            per_pair = (points[-2][1] - points[-1][1]) / (points[-2][0] - points[-1][0])
        else:
            per_pair = BYTES_PER_PAIR_EST
        n = max(0, n_used - math.ceil((size - BODY_TARGET) / max(per_pair, 1)))
    raise SystemExit(f"Wörterbuch nach {MAX_BUILD_ATTEMPTS} Versuchen noch ≥ {BODY_LIMIT:,} Byte")


def evaluate(test, old_next: dict, new_next: dict, words: list) -> dict:
    res = {}
    for kind, tp in test.items():
        n = len(tp)
        if n == 0:
            continue
        h = {"alt_top3": 0, "neu_top3": 0, "alt_liste": 0, "neu_liste": 0}
        for a, b in tp:
            if b is None:
                continue
            wa, wb = words[a], words[b]
            o = old_next.get(wa, [])
            nl = [words[x] for x, _, _ in new_next.get(a, [])]
            h["alt_top3"] += wb in o[:3]
            h["alt_liste"] += wb in o
            h["neu_top3"] += wb in nl[:3]
            h["neu_liste"] += wb in nl
        res[kind] = {"paare": n, **{k: round(100 * v / n, 2) for k, v in h.items()}}
    return res


def main() -> None:
    os.makedirs(OUT, exist_ok=True)
    sources = json.load(open(f"{DATA}/sources.json"))
    global V_OLD
    words, vocab, old_next = read_vocab()
    V_OLD = len(words)
    log(f"main_de: {V_OLD:,} Wörter, {len(old_next):,} mit Folgewörtern, "
        f"{sum(map(len, old_next.values())):,} Paare")

    oov, tokens = count_oov(sources, vocab)
    if DIAGNOSE:
        write_diagnosis(oov, tokens, vocab)
        return
    new_words = select_new_words(oov, vocab)
    # Gewichtung: Leipzig und Untertitel tragen je etwa die Hälfte bei (ganzzahlig → Zählung bleibt exakt)
    weights = {"subtitles": 1, "leipzig": max(1, round(tokens["subtitles"] / max(tokens["leipzig"], 1)))}
    log(f"gewichte {weights}")
    for w in new_words:
        vocab[w] = len(words)
        words.append(w)
    V = len(words)
    if V >= 1 << ID_BITS:
        raise SystemExit("Zu viele Wörter für ID_BITS")

    uni, flush_weights, test, test_tokens = count(sources, vocab, V, weights)
    f = unigram_f(uni)
    all_next = select_bigrams(uni, flush_weights, f)

    # ---- Ausgabe-Wortliste: Attribute aus main_de behalten, f neu; Folgewörter in build_within_limit ----
    wl = WordlistCombined.read_from_file(f"{DATA}/main_de.combined")
    for i, w in enumerate(words):
        attr = wl.words.get(w)
        if attr is None:
            # WHY possibly_offensive: neue Wörter sind ungeprüft (z.B. Schimpfwörter aus Untertiteln) → gelten als
            # gültig (keine Fehlkorrektur), werden bei aktivem Filter aber nicht vorgeschlagen
            wl.add_word(w, int(f[i]), possibly_offensive=True)
        elif not attr.not_a_word:  # WHY: reine Kürzel-Einträge behalten ihr f
            attr.f = int(f[i])
    old_h = wl.header
    wl.header = DictionaryHeader(old_h.locale, old_h.type, "Deutsch (MBoard: Leipzig + OpenSubtitles)",
                                 old_h.version + 1, int(time.time()))
    dict_path = f"{OUT}/main_de_mboard.dict"
    new_next = build_within_limit(wl, words, all_next, dict_path)
    subprocess.run(["gzip", "-f", f"{OUT}/main_de_mboard.combined"])

    ev = evaluate(test, old_next, new_next, words)
    oov = {k: {"tokens": v[0], "unbekannt_alt_%": round(100 * v[1] / max(v[0], 1), 2),
               "unbekannt_neu_%": round(100 * v[2] / max(v[0], 1), 2)} for k, v in test_tokens.items()}


    sample = ["ich", "das", "nicht", "ist", "guten", "Guten", "bis", "kannst", "wir", "heute", "danke", "was",
              "wie", "auf", "Ich", "mit", "schon", "noch"]
    examples = {w: {"alt": old_next.get(w, [])[:5],
                    "neu": [words[b] for b, _, _ in new_next.get(vocab[w], [])][:5] if w in vocab else []}
                for w in sample}
    report = {
        "quellen": [s["name"] for s in sources], "gewichte": weights, "tokens_je_quellart": tokens,
        "woerter_alt": V_OLD, "woerter_neu": V, "neue_woerter": len(new_words),
        "woerter_mit_folgewort_alt": len(old_next), "woerter_mit_folgewort_neu": len(new_next),
        "paare_alt": sum(map(len, old_next.values())), "paare_neu": sum(map(len, new_next.values())),
        "paare_vor_groessengrenze": sum(map(len, all_next.values())),
        "tokens_training": int(uni.sum()),
        "trefferquote_%": ev, "unbekannte_woerter_test": oov,
        "dict_groesse_mb": round(os.path.getsize(dict_path) / 1e6, 1), "dict_koerper_byte": body_size(dict_path),
        "beispiele": examples, "neue_woerter_beispiele": new_words[:200],
    }
    json.dump(report, open(f"{OUT}/report.json", "w"), ensure_ascii=False, indent=1)
    print(json.dumps({k: v for k, v in report.items() if k != "neue_woerter_beispiele"}, ensure_ascii=False, indent=1))


if __name__ == "__main__":
    main()
