"""Baut main_<sprache> neu: zählt Wörter und Wortpaare aus Leipzig + OpenSubtitles in EINEM Durchlauf und vergleicht mit
der HeliBoard-Basis.  Sprache aus DICT_LANG (languages.py).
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
from languages import from_env  # noqa: E402
from word_filter import Lexicon, classify, is_ok  # noqa: E402

# ---- Konfiguration (alle Schwellen an EINER Stelle) ----
TEST_EVERY = 50            # jede 50. Zeile = Testsatz, nie gezählt
MAX_TEST_PAIRS = 400_000   # je Quellgruppe
# Neue Wörter: Filter (word_filter.py) + Anzahl außerhalb Satzanfang.  WHY Varianten: ein Lauf misst, was mehr Wörter
# an Paaren kosten (gleiche Zählung, je Variante eigenes Wörterbuch + Trefferquote); ausgeliefert wird FINAL.
NO_NEW_WORDS = 10 ** 12            # Variante „keine neuen Wörter“ = Vergleichsbasis (alle Paare für alte Wörter)
NEW_WORD_VARIANTS = (10, 20, 30, NO_NEW_WORDS)   # Mindestanzahl je Variante
NEW_WORD_FINAL = 10                # Variante, die als main_<sprache>_mboard.dict ausgegeben wird
NEW_WORD_MIN_LEIPZIG = 2           # davon in Leipzig.  WHY: reine Untertitel-Wörter sind oft Namen oder Vulgäres
CANDIDATE_LIST_MIN = 5             # candidates.tsv.gz: alle unbekannten Wörter ab dieser Anzahl, mit Filter-Grund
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
DIAGNOSE = os.environ.get("DIAGNOSE") == "1"  # 1 = nur Kandidatenliste ausgeben, kein Wörterbuch bauen
TMP = os.environ.get("RUNNER_TEMP", "/tmp") + "/pairs"
V_OLD = 0
LANG = from_env()
NAME = f"main_{LANG.code}_mboard"   # Ausgabedateien NAME.dict / NAME.combined.gz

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
    """Liest die Basis-Wortliste schlank: Wörter + alte Folgewörter (Reihenfolge = Rang)."""
    words, old_next, cur = [], {}, None
    with open(f"{DATA}/base.combined", encoding="utf-8") as f:
        for line in f:
            s = line.strip()
            if s.startswith("word="):
                cur = s[5:].split(",f=")[0]
                words.append(cur)
            elif s.startswith("bigram=") and cur is not None:
                b, fv = s[7:].rsplit(",f=", 1)
                old_next.setdefault(cur, []).append((int(fv), b))
    old_next = {a: [b for _, b in sorted(v, reverse=True)] for a, v in old_next.items()}  # WHY reverse: höchstes f = Rang 1
    return words, {w: i for i, w in enumerate(words)}, old_next


def count_oov(sources: list, vocab: dict) -> tuple[dict[str, Counter], dict[str, int], list[int]]:
    """Durchlauf 1: Tokens je Quellart + Anzahl je Wort außerhalb Satzanfang: unbekannte je Quellart, bekannte je ID.
    Einmal-Vorkommen unbekannter Wörter werden alle 2 Mio. Zeilen verworfen (Speicher) → seltene Anzahlen leicht zu niedrig."""
    oov: dict[str, Counter] = {"leipzig": Counter(), "subtitles": Counter()}
    known = [0] * len(vocab)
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
                    if st:
                        continue
                    i = vocab.get(w)
                    if i is None:
                        o[w] += 1
                    else:
                        known[i] += 1
            n += 1
            if n % 2_000_000 == 0:
                oov[src["kind"]] = o = Counter({k: v for k, v in o.items() if v > 1})  # WHY: Speicher
    log(f"tokens je Quellart {tokens}")
    return oov, tokens, known


def hunspell_lookup():
    """Hunspell der Sprache als Funktion (spylls, langsam → nur bei Bedarf aufrufen)."""
    from spylls.hunspell import Dictionary
    d = Dictionary.from_files(f"{DATA}/spell")
    return lambda w: bool(d.lookuper(w, capitalization=False, allow_nosuggest=False))


def load_foreign() -> frozenset:
    """Wörter + Stämme der Fremdsprachen-Hunspell-Liste (.dic ohne Affix-Auflösung); leer, wenn die Sprache keine hat.
    Nur Filter, wird nicht ausgeliefert."""
    if LANG.foreign_hunspell is None:
        return frozenset()
    with open(f"{DATA}/foreign.dic", encoding="utf-8", errors="replace") as f:
        next(f)  # erste Zeile = Anzahl
        return frozenset(line.split("/")[0].strip() for line in f if line.strip())


def load_review() -> dict[str, str]:
    """KI-Durchsicht (README_BUILD_DICTS.md): Wort → Grund, überstimmt den Filter.  Ein Wort je Zeile.
    WHY Dateien im Repo: Bau bleibt wiederholbar, Listen von Hand korrigierbar."""
    out: dict[str, str] = {}
    for name, reason in (("drop.txt", "ki_raus"), ("add.txt", "ok_ki")):
        with open(LANG.review_path(name), encoding="utf-8") as f:
            for line in f:
                w = line.strip()
                if w in out:
                    raise SystemExit(f"{w} steht in beiden Review-Listen")
                if w:
                    out[w] = reason
    log(f"review: {len(out):,} Wörter überstimmt")
    return out


def classify_candidates(oov: dict[str, Counter], words: list[str], known: list[int]) -> list[tuple]:
    """Alle unbekannten Wörter ab CANDIDATE_LIST_MIN mit Filter-Grund: (wort, gesamt, leipzig, untertitel, grund)."""
    total = oov["leipzig"] + oov["subtitles"]
    lex = Lexicon(known=dict(zip(words, known)), foreign=load_foreign(), spelled_ok=hunspell_lookup())
    override = load_review()
    cands = [(w, c) for w, c in total.most_common() if c >= CANDIDATE_LIST_MIN]
    log(f"kandidaten ab {CANDIDATE_LIST_MIN}: {len(cands):,}")
    out = []
    t0 = time.time()
    for n, (w, c) in enumerate(cands):
        reason = override[w] if w in override else classify(w, c, lex, LANG.filter)
        out.append((w, c, oov["leipzig"][w], oov["subtitles"][w], reason))
        if n % 50_000 == 0:
            log(f"filter {n:,}/{len(cands):,} {time.time() - t0:.0f}s")
    return out


def selected(cands: list[tuple], min_count: int) -> list[str]:
    """Aufzunehmende neue Wörter einer Variante, häufigste zuerst."""
    return [w for w, c, lz, _, reason in cands if is_ok(reason) and c >= min_count and lz >= NEW_WORD_MIN_LEIPZIG]


def write_candidates(cands: list[tuple], tokens: dict[str, int]) -> dict:
    """candidates.tsv.gz + Übersicht je Grund (Wörter, Anteil an allen Tokens).  Gibt die Übersicht zurück."""
    with gzip.open(f"{OUT}/candidates.tsv.gz", "wt", encoding="utf-8") as f:
        f.write("wort\tgesamt\tleipzig\tuntertitel\tgrund\n")
        f.writelines(f"{w}\t{c}\t{lz}\t{st}\t{r}\n" for w, c, lz, st, r in cands)
    all_tokens = sum(tokens.values())
    summary: dict[str, dict] = {}
    for m in sorted(set(NEW_WORD_VARIANTS) | {CANDIDATE_LIST_MIN}):
        per: dict[str, list] = {}
        for w, c, lz, _, r in cands:
            if c >= m and lz >= NEW_WORD_MIN_LEIPZIG:
                e = per.setdefault(r, [0, 0, []])
                e[0] += 1
                e[1] += c
                if len(e[2]) < 15:
                    e[2].append(w)
        summary[f"ab_{m}"] = {r: {"woerter": n, "tokens_%": round(100 * t / all_tokens, 3), "beispiele": ex}
                              for r, (n, t, ex) in sorted(per.items(), key=lambda kv: -kv[1][0])}
    return summary


def count(sources: list, vocab: dict, V: int, weights: dict[str, int]):
    """Durchlauf 2: Wort- und Paarzählung (Training) + Testpaare sammeln."""
    uni = [0] * V
    n_flush = 0
    buf = array("q")
    os.makedirs(TMP, exist_ok=True)
    test: dict[str, list] = {"leipzig": [], "subtitles": []}
    test_tokens = {"leipzig": [0, 0, 0], "subtitles": [0, 0, 0]}  # gesamt, oov_alt, oov_neu
    test_uni = {"leipzig": [0] * V, "subtitles": [0] * V}  # WHY: unbekannt-Anteil je Variante ohne neue Zählung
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
        tu = test_uni[src["kind"]]
        for is_test, line in lines_of(src):
            for chain in segments(line):
                if is_test:
                    ids = []
                    for w, st in chain:
                        tt[0] += 1
                        i = resolve(w, st, vocab)
                        if i is None:
                            tt[2] += 1
                        else:
                            tu[i] += 1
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
    return np.array(uni, dtype=np.int64), flush_weights, test, test_tokens, test_uni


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


def make_dict(wl, words: list, ids: list[int], nxt: dict, dict_path: str) -> int:
    """Schreibt .combined (Wörter ids), ruft dicttool, gibt Körpergröße zurück."""
    for i in ids:
        wl.words[words[i]].bigrams = {words[b]: fv for b, fv, _ in nxt.get(i, [])}
    comb = f"{OUT}/{NAME}.combined"
    wl.write_to_file(comb)
    r = subprocess.run(["java", "-Xmx5g", "-jar", f"{DATA}/dicttool_aosp.jar", "makedict", "-s", comb, "-d", dict_path],
                       capture_output=True, text=True)
    warn = (r.stdout + r.stderr).splitlines()
    log(f"dicttool exit {r.returncode}, {len(warn)} Meldungen; erste: {warn[:15]}")
    if r.returncode != 0 or not os.path.exists(dict_path):
        raise SystemExit("dicttool fehlgeschlagen")
    return body_size(dict_path)


def build_within_limit(wl, words: list, ids: list[int], nxt: dict, dict_path: str) -> dict:
    """Baut mit so vielen Paaren wie unter BODY_TARGET passen; prüft das Ergebnis.  Gibt die verwendeten Paare zurück.
    WHY Schleife: Größe je Paar hängt von Abstandslängen ab → erst messen, dann linear nachschätzen."""
    n = sum(map(len, nxt.values()))
    points: list[tuple[int, int]] = []
    for attempt in range(MAX_BUILD_ATTEMPTS):
        used = limit_pairs(nxt, n)
        n_used = sum(map(len, used.values()))
        size = make_dict(wl, words, ids, used, dict_path)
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


def wordlist_for(ids: list[int], words: list, f: np.ndarray):
    """Ausgabe-Wortliste einer Variante: Attribute der Basis behalten, f neu, neue Wörter dazu."""
    wl = WordlistCombined.read_from_file(f"{DATA}/base.combined")
    for i in ids:
        w = words[i]
        attr = wl.words.get(w)
        if attr is None:
            # WHY possibly_offensive: neue Wörter sind ungeprüft (z.B. Schimpfwörter aus Untertiteln) → gelten als
            # gültig (keine Fehlkorrektur), werden bei aktivem Filter aber nicht vorgeschlagen
            wl.add_word(w, int(f[i]), possibly_offensive=True)
        elif not attr.not_a_word:  # WHY: reine Kürzel-Einträge behalten ihr f
            attr.f = int(f[i])
    old_h = wl.header
    wl.header = DictionaryHeader(old_h.locale, old_h.type, LANG.description,
                                 old_h.version + 1, int(time.time()))
    return wl


def build_variant(min_count: int, cands: list[tuple], words: list, vocab: dict, f: np.ndarray, all_next: dict,
                  test: dict, test_tokens: dict, test_uni: dict, old_next: dict, dict_path: str) -> tuple[dict, dict]:
    """Baut das Wörterbuch einer Variante (neue Wörter ab min_count) unter der Größengrenze und misst es.
    Gibt (Messwerte, verwendete Paare) zurück.  Paare mit ausgeschlossenen Wörtern fallen weg (wie ohne diese Wörter gezählt)."""
    new_ids = [vocab[w] for w in selected(cands, min_count)]
    ids = list(range(V_OLD)) + new_ids
    keep = set(ids)
    nxt = {a: [e for e in lst if e[0] in keep] for a, lst in all_next.items() if a in keep}
    nxt = {a: lst for a, lst in nxt.items() if lst}
    log(f"variante ab {min_count}: {len(new_ids):,} neue Wörter, {sum(map(len, nxt.values())):,} paare vor grenze")
    used = build_within_limit(wordlist_for(ids, words, f), words, ids, nxt, dict_path)
    unknown = {k: round(100 * (tt[0] - sum(test_uni[k][i] for i in ids)) / max(tt[0], 1), 2)
               for k, tt in test_tokens.items()}
    return {
        "min_anzahl": min_count, "neue_woerter": len(new_ids),
        "paare_vor_grenze": sum(map(len, nxt.values())), "paare": sum(map(len, used.values())),
        "dict_koerper_byte": body_size(dict_path),
        "trefferquote_%": evaluate(test, old_next, used, words),
        "unbekannt_test_%": unknown,
        "neue_woerter_beispiele": [words[i] for i in new_ids[:100]],
    }, used


def main() -> None:
    os.makedirs(OUT, exist_ok=True)
    sources = json.load(open(f"{DATA}/sources.json"))
    global V_OLD
    words, vocab, old_next = read_vocab()
    V_OLD = len(words)
    log(f"basis {LANG.code}: {V_OLD:,} Wörter, {len(old_next):,} mit Folgewörtern, "
        f"{sum(map(len, old_next.values())):,} Paare")

    oov, tokens, known = count_oov(sources, vocab)
    cands = classify_candidates(oov, words, known)
    filter_summary = write_candidates(cands, tokens)
    json.dump(filter_summary, open(f"{OUT}/filter_report.json", "w"), ensure_ascii=False, indent=1)
    if DIAGNOSE:
        return
    # Gewichtung: Leipzig und Untertitel tragen je etwa die Hälfte bei (ganzzahlig → Zählung bleibt exakt)
    weights = {"subtitles": 1, "leipzig": max(1, round(tokens["subtitles"] / max(tokens["leipzig"], 1)))}
    log(f"gewichte {weights}")
    for w in selected(cands, min(NEW_WORD_VARIANTS)):
        vocab[w] = len(words)
        words.append(w)
    V = len(words)
    if V >= 1 << ID_BITS:
        raise SystemExit("Zu viele Wörter für ID_BITS")

    uni, flush_weights, test, test_tokens, test_uni = count(sources, vocab, V, weights)
    f = unigram_f(uni)
    all_next = select_bigrams(uni, flush_weights, f)

    # WHY FINAL zuletzt: .combined und Paare der ausgelieferten Variante bleiben übrig
    variants = []
    final_next: dict = {}
    for m in sorted(NEW_WORD_VARIANTS, key=lambda m: m == NEW_WORD_FINAL):
        metrics, used = build_variant(m, cands, words, vocab, f, all_next, test, test_tokens, test_uni, old_next,
                                      f"{OUT}/{NAME}.dict")
        variants.append(metrics)
        final_next = used
    subprocess.run(["gzip", "-f", f"{OUT}/{NAME}.combined"])

    examples = {w: {"alt": old_next.get(w, [])[:5],
                    "neu": [words[b] for b, _, _ in final_next.get(vocab[w], [])][:5] if w in vocab else []}
                for w in LANG.sample}
    report = {
        "sprache": LANG.code, "quellen": [s["name"] for s in sources], "gewichte": weights, "tokens_je_quellart": tokens,
        "woerter_alt": V_OLD, "paare_alt": sum(map(len, old_next.values())), "tokens_training": int(uni.sum()),
        "unbekannt_test_alt_%": {k: round(100 * v[1] / max(v[0], 1), 2) for k, v in test_tokens.items()},
        "ausgeliefert": f"ab_{NEW_WORD_FINAL}", "varianten": sorted(variants, key=lambda v: v["min_anzahl"]),
        "dict_groesse_mb": round(os.path.getsize(f"{OUT}/{NAME}.dict") / 1e6, 1),
        "beispiele": examples,
    }
    json.dump(report, open(f"{OUT}/report.json", "w"), ensure_ascii=False, indent=1)
    print(json.dumps(report, ensure_ascii=False, indent=1))  # WHY komplett: Log bleibt lesbar, falls Ergebnis-Push scheitert


if __name__ == "__main__":
    main()
