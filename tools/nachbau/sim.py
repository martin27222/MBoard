"""Rechen-Nachbau Punkte-Modell und Wahrscheinlichkeitsmodell auf echten Wörterbuch-Häufigkeiten (kein App-Code).
WHY: Startwerte prüfen, bevor das Modell gebaut wird.  Vereinfachungen und Ergebnis: README_MBOARD_MODELL.md.  Aufruf: python3 sim.py"""
import math, sys, pickle, os
sys.path.insert(0, os.path.dirname(__file__))
from dictread import read_words, shares

HERE = os.path.dirname(os.path.abspath(__file__))
D = os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'assets', 'dicts', '')
DICTS = {'de': ('main_de.dict', 0.035), 'en': ('main_en-US.dict', 0.05)}
DE_OLD = False
FLOOR = 0.08   # Mindestanteil Deutsch/Englisch (CoreConfig.languageFloor)
SENT = {'de': {'de': 1 - FLOOR, 'en': FLOOR}, 'en': {'en': 1 - FLOOR, 'de': FLOOR}, 'mix': {'de': .5, 'en': .5}}

def load():
    p = os.path.join(HERE, 'words.pkl')
    if os.path.exists(p): return pickle.load(open(p, 'rb'))
    lex = {}   # lower -> {lang: (share, form)}
    for lang, (file, top) in DICTS.items():
        w = read_words(file if file.startswith('/') else D + file)
        if top: sh, _ = shares(w, top)
        else:   # hu: Skala des alten Wörterbuchs unklar -> feste Stufe 1,075, normiert
            fm = max(w.values()); raw = {x: 1.075 ** (f - fm) for x, f in w.items()}; s = sum(raw.values())
            sh = {x: v / s for x, v in raw.items()}
        for form, v in sh.items():
            e = lex.setdefault(form.lower(), {})
            if lang not in e or e[lang][0] < v: e[lang] = (v, form)
    pickle.dump(lex, open(p, 'wb'))
    return lex
LEX = load()

# ---- Tastatur QWERTZ (Tastenbreite = 1) ----
KEYS = {}
for i, c in enumerate('qwertzuiopü'): KEYS[c] = (i, 0.0)
for i, c in enumerate('asdfghjklöä'): KEYS[c] = (i, 1.0)
for i, c in enumerate('yxcvbnm'): KEYS[c] = (i + 2.0, 2.0)
def kdist(a, b):
    if a not in KEYS or b not in KEYS: return None
    return math.dist(KEYS[a], KEYS[b])

def profile(lang, floor=FLOOR):
    p = {'de': floor, 'en': floor}
    p[lang] = p.get(lang, 0) + 1 - 2 * floor
    return p
def lang_factor(lang, sent):
    p = profile(lang)
    return sum(min(p.get(l, 0), sent.get(l, 0)) for l in set(p) | set(sent))

N_OWN = 20000.0
def _sub(path):
    rows = [l.split() for l in open(path, encoding='utf-8')]
    tot = sum(int(c) for _, c in rows)
    return {w: int(c) / tot for w, c in rows}
SUB = {'de': _sub(os.path.join(HERE, 'de_50k.txt')), 'en': _sub(os.path.join(HERE, 'en_50k.txt'))}
def own_parts(w, extra):
    """Eigene Punkte je Sprache: als hätte Martin 20.000 Wörter Alltagstext getippt (85 % deutsch, 15 % englisch)."""
    if w in extra: return {'de': extra[w]} if extra[w] else {}
    parts = {'de': N_OWN * 0.85 * SUB['de'].get(w, 0), 'en': N_OWN * 0.15 * SUB['en'].get(w, 0)}
    return parts if sum(parts.values()) >= 0.3 else {}
def own_count(w, extra): return sum(own_parts(w, extra).values())

def osa(s, t, mx):
    if abs(len(s) - len(t)) > mx: return mx + 1
    prev2, prev = None, list(range(len(t) + 1))
    for i in range(1, len(s) + 1):
        cur = [i] + [0] * len(t)
        for j in range(1, len(t) + 1):
            b = min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (s[i - 1] != t[j - 1]))
            if i > 1 and j > 1 and s[i - 1] == t[j - 2] and s[i - 2] == t[j - 1]: b = min(b, prev2[j - 2] + 1)
            cur[j] = b
        if min(cur) > mx: return mx + 1
        prev2, prev = prev, cur
    return prev[-1]

def max_dist(n): return max(1, min(4, n // 3))

def neighbours(typed, extra_words):
    mx = max_dist(len(typed)); out = []
    tl = typed.lower(); ts = set(tl)
    for w in list(LEX) + [x for x in extra_words if x not in LEX]:
        if abs(len(w) - len(tl)) > mx or w == tl: continue
        if len(ts - set(w)) > mx: continue
        d = osa(tl, w, mx)
        if d <= mx: out.append(w)
    return out

def align(typed, meant, cost):
    """Beste Zerlegung (höchstes Produkt).  cost(kind, typed_index, typed_char, meant_char) -> Faktor.  Liefert Liste der Faktoren."""
    n, m = len(typed), len(meant)
    best = [[None] * (m + 1) for _ in range(n + 1)]
    best[0][0] = (0.0, [])
    for i in range(n + 1):
        for j in range(m + 1):
            if best[i][j] is None: continue
            lg, ed = best[i][j]
            def put(a, b, f, tag):
                v = lg + (math.log(f) if f > 0 else -1e9)
                if best[a][b] is None or v > best[a][b][0]: best[a][b] = (v, ed + ([(tag, f)] if tag else []))
            if i < n and j < m:
                if typed[i] == meant[j]: put(i + 1, j + 1, 1.0, None)
                else: put(i + 1, j + 1, cost('sub', i, typed[i], meant[j]), 'sub')
            if i < n: put(i + 1, j, cost('extra', i, typed[i], None), 'extra')
            if j < m: put(i, j + 1, cost('omit', i, None, meant[j]), 'omit')
            if i + 1 < n and j + 1 < m and typed[i] == meant[j + 1] and typed[i + 1] == meant[j] and typed[i] != typed[i + 1]:
                put(i + 2, j + 2, cost('swap', i, None, None), 'swap')
    return [f for _, f in best[n][m][1]]

def touch_points(typed, intended, mode):
    """Fingerpunkt je getipptem Buchstaben.  'real': bei Nachbartasten-Fehler 0,25 von der Grenze in der falschen Taste; 'mitte': Tastenmitte."""
    tl = typed.lower(); pts = [KEYS.get(c) for c in tl]
    if mode == 'real' and intended and len(intended) == len(tl):
        for i, (a, b) in enumerate(zip(tl, intended.lower())):
            d = kdist(a, b)
            if a != b and d and d <= 1.2:
                ax, ay = KEYS[a]; bx, by = KEYS[b]
                pts[i] = (ax + (bx - ax) * 0.25 / d, ay + (by - ay) * 0.25 / d)
    return pts

DEF = dict(alpha=10000.0, U=1e-10, Pneu=0.03, q=1/26, Umin=1e-12, X=2.0, B=50.0, F=3.0, g=0.7, sigma=0.3, sub_near=0.0017, sub_far=0.0002,
           omit=0.0067, extra=0.0013, swap=0.002, space=0.002, lam=1.0)

def new_typo(typed, meant, pts, P):
    def cost(kind, i, tc, mc):
        if kind == 'sub':
            d = kdist(tc, mc)
            rate = P['sub_near'] if d is not None and d <= 1.2 else P['sub_far']
            if pts[i] is None or mc not in KEYS or tc not in KEYS: return rate
            dm = math.dist(pts[i], KEYS[mc]) ** 2; dt = math.dist(pts[i], KEYS[tc]) ** 2
            ratio = math.exp(-(dm - dt) / (2 * P['sigma'] ** 2))
            return min(1.0, P['g'] * ratio + (1 - P['g']) * rate)
        return P[kind]
    fs = align(typed.lower(), meant.lower(), cost)
    prod = 1.0
    for k, f in enumerate(sorted(fs, reverse=True)): prod *= f if k == 0 else min(1.0, f * P['F'])
    return prod, len(fs)

def old_typo(typed, meant, pts):
    def cost(kind, i, tc, mc):
        if kind == 'sub' and pts[i] is not None and mc in KEYS:
            return 0.25 ** min(2.0, max(0.25, math.dist(pts[i], KEYS[mc])))
        return 0.25
    fs = align(typed.lower(), meant.lower(), cost)
    return math.prod(fs), len(fs)

def freq(w, sent, extra, P, typed_bonus=0.0):
    """H(w) nach Plan.  w klein geschrieben."""
    e = LEX.get(w, {})
    Dw = max((v[0] * lang_factor(l, sent) for l, v in e.items()), default=0.0)
    c = sum(v * lang_factor(l, sent) for l, v in own_parts(w, extra).items()) + typed_bonus
    return (c + P['alpha'] * Dw) / (N_OWN + P['alpha'])

def form(w, typed):
    e = LEX.get(w)
    f = max(e.values())[1] if e else w
    return f[0].upper() + f[1:] if typed[0].isupper() else f

def run_new(t, P, mode='real', cache={}):
    typed = t['typed']; tl = typed.lower(); sent = SENT[t['sent']]; extra = t.get('own', {})
    key = typed + '|' + ','.join(extra)
    if key not in cache: cache[key] = neighbours(typed, extra)
    pts = touch_points(typed, t.get('meant'), mode)
    hT = freq(tl, sent, extra, P, typed_bonus=P['B'] * t.get('bewusst', 0.0))
    U = P['U'] if P['U'] else max(P['Umin'], P['Pneu'] * P['q'] ** len(tl))
    wT = max(hT, U) ** P['lam']
    cands = []
    for w in cache[key]:
        tf, n = new_typo(typed, w, pts, P)
        cands.append((tf * freq(w, sent, extra, P) ** P['lam'], form(w, typed), n))
    for words in t.get('multi', []):   # Mehrwort-Vorschlag: Produkt der Wörter × Leerzeichen-Quote
        joined = ''.join(words)
        tf, n = new_typo(typed, joined, pts + [None] * 9, P) if joined != tl else (1.0, 0)
        hs = [freq(x.lower(), sent, extra, P) for x in words]
        h = (min(hs) if P.get('multi_min', True) else math.prod(hs)) * P['space'] ** (len(words) - 1)
        tf = tf if n == 0 else min(1.0, tf * P['F'])   # Leerzeichen zählt als erster Fehler
        cands.append((tf * h ** P['lam'], ' '.join(words), n + len(words) - 1))
    cands.sort(reverse=True)
    best = cands[0] if cands else (0, None, 0)
    out = best[1] if best[0] >= P['X'] * wT else typed
    return out, wT, cands[:3]

def run_old(t, mode='real', cache={}):
    typed = t['typed']; tl = typed.lower(); sent = SENT[t['sent']]; extra = t.get('own', {})
    if own_count(tl, extra) + 2 * t.get('bewusst', 0) >= 1.5: return typed, 'geschützt'
    in_dict = tl in LEX
    key = typed + '|' + ','.join(extra)
    if key not in cache: cache[key] = neighbours(typed, extra)
    pts = touch_points(typed, t.get('meant'), mode)
    def weight(w, tf):
        e = LEX.get(w, {})
        base = max((lang_factor(l, sent) for l in e), default=0.0)
        op = own_parts(w, extra); tot = sum(op.values())
        pf = sum(v * lang_factor(l, sent) for l, v in op.items()) / tot if tot else 0.0
        return tf * (base + math.sqrt(tot) * pf)
    scored = []
    for w in cache[key]:
        tf, n = old_typo(typed, w, pts)
        scored.append((w, tf, n))
    # "Original": je Sprache sein erster Vorschlag ~ wenigste Fehler, dann häufigstes Wort (Annahme)
    reps = set()
    for lang in DICTS:
        c = [(n, -LEX[w][lang][0], w) for w, tf, n in scored if lang in LEX.get(w, {})]
        if c: reps.add(min(c)[2])
    if in_dict:
        # Original korrigiert ein gültiges Wort nicht (Annahme) -> nur Sprachwechsel-Regel greift nicht ohne Korrektur
        return typed, 'gültig, Original korrigiert nicht'
    cands = []
    for w, tf, n in scored:
        wt = weight(w, tf)
        if w in reps: cands.append((wt, form(w, typed)))
        elif own_count(w, extra) >= 1.5 and wt >= 0.5 and len(tl) >= 3 and n <= max_dist(len(tl)): cands.append((wt, form(w, typed)))
    for words in t.get('multi', []):
        tf, n = old_typo(typed, ''.join(words), pts + [None] * 9)
        lf = min(max((lang_factor(l, sent) for l in LEX.get(x.lower(), {})), default=1.0) for x in words)
        cands.append((tf * lf, ' '.join(words)))
    if not cands: return typed, 'kein Kandidat'
    wt, w = max(cands)
    return (w, '%.3g' % wt) if wt >= 0.02 else (typed, 'zu schwach %.3g' % wt)

T = lambda typed, sent, want, **k: dict(typed=typed, sent=sent, want=want if isinstance(want, (set, list)) else {want}, **k)
MARTIN = [
    T('aondern', 'de', 'sondern', meant='sondern'),
    T('dothst', 'mix', 'do that', multi=[['do', 'that']]),
    T('Nachkorrektur', 'de', 'Nachkorrektur', multi=[['Bach', 'korrekt', 'úr']]),
    T('hoer', 'de', 'hier', meant='hier'),
    T('wortlämhe', 'de', {'Wortlänge', 'wortlänge'}, meant='wortlänge'),
    T('sue', 'de', 'sie', meant='sie'),
    T('is', 'en', 'is'),
    T('is', 'de', 'ist', own={'is': 0.0}),
    T('dei', 'de', 'die', own={'dei': 0.0}),
    T('dei', 'de', 'dei', own={'dei': 0.0}, bewusst=1.0),
    T('Obtainium', 'de', 'Obtainium', own={'obtainium': 2.0}),
    T('Haus', 'de', 'Haus', own={'hans': 5.0}),
]
OWN = [
    T('udn', 'de', 'und'), T('nciht', 'de', 'nicht'), T('villeicht', 'de', 'vielleicht'), T('heuet', 'de', 'heute'),
    T('fpr', 'de', 'für', meant='für'), T('dsa', 'de', 'das'), T('morgne', 'de', 'morgen'), T('danek', 'de', 'danke'),
    T('shcon', 'de', 'schon'), T('hbae', 'de', 'habe'), T('kanst', 'de', 'kannst'), T('Wochenede', 'de', 'Wochenende'),
    T('nich', 'de', 'nicht'), T('ih', 'de', 'ich'), T('bim', 'de', 'bin', meant='bin'), T('wier', 'de', {'wir', 'wie', 'wieder', 'hier', 'vier'}),
    T('teh', 'en', 'the'), T('meetign', 'de', 'meeting'), T('Meeting', 'de', 'Meeting'),
    T('Xinner', 'de', 'Xinner'), T('Xinner', 'de', 'Xinner', bewusst=1.0), T('Tastaturlayout', 'de', 'Tastaturlayout'),
    T('thx', 'de', 'thx'), T('seit', 'de', 'seit'), T('uns', 'de', 'uns'), T('Mahd', 'de', 'Mahd'),
    T('Tehrmin', 'de', 'Termin'), T('ubd', 'de', 'und', meant='und'), T('gestenr', 'de', 'gestern'), T('weis', 'de', {'weiß', 'weis'}),
]

NEW = [
    T('abr', 'de', 'aber'), T('vieleicht', 'de', 'vielleicht'), T('zusamen', 'de', 'zusammen'), T('einfch', 'de', 'einfach'),
    T('warscheinlich', 'de', 'wahrscheinlich'), T('dannn', 'de', 'dann'), T('undd', 'de', 'und'), T('habben', 'de', 'haben'),
    T('kan', 'de', 'kann'), T('imer', 'de', 'immer'), T('bite', 'de', 'bitte'), T('jetz', 'de', 'jetzt'), T('scho', 'de', 'schon'),
    T('wen', 'de', 'wen'), T('den', 'de', 'den'), T('man', 'de', 'man'), T('hab', 'de', 'hab'),
    T('wih', 'en', 'with'), T('becuase', 'en', 'because'), T('adn', 'en', 'and'),
]

def table(tests, P=DEF, mode='real', show=True):
    okn = oko = 0
    for t in tests:
        n, wT, top = run_new(t, P, mode); o, why = run_old(t, mode)
        a, b = n.lower() in {x.lower() for x in t['want']}, o.lower() in {x.lower() for x in t['want']}
        okn += a; oko += b
        if show:
            tops = ' | '.join('%s %.1e (%d)' % (c[1], c[0], c[2]) for c in top)
            tag = t['typed'] + ('+bewusst' if t.get('bewusst') else '') + '/' + t['sent']
            print(f"{tag:22} soll {sorted(t['want'])[0]:14} alt {o:15} {'ok' if b else 'FALSCH':7} neu {n:15} {'ok' if a else 'FALSCH':7} Getippt {wT:.1e} || {tops}")
    return okn, oko

if __name__ == '__main__':
    ALL = MARTIN + OWN + NEW
    new_ok, old_ok = table(ALL)
    print('richtig: Wahrscheinlichkeit', new_ok, '| Punkte', old_ok, '| von', len(ALL))
