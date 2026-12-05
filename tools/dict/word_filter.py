"""Entscheidet je unbekanntem Korpus-Wort, ob es ins Wörterbuch darf (reine Logik, ohne Dateizugriff → testbar).
WHY statt nur Hunspell: Hunspell lehnte 92 % der häufigen unbekannten Wörter ab, auch echte (Komposita, Umgangssprache)."""
from dataclasses import dataclass
from typing import Callable, Mapping

FUGEN_1 = "sne"                  # Krönung+s+ball, Hund+e+hütte
FUGEN_2 = ("es", "en", "er")


@dataclass(frozen=True)
class FilterConfig:
    case_ratio: float      # Groß-/Kleinvariante eines bekannten Worts: Anteil an dessen Anzahl, ab dem sie echt ist
    typo_ratio: float      # Nachbarwort (1 Tippfehler entfernt) mind. so viel häufiger → Tippfehler
    min_part: int          # Mindestlänge je Teil eines Kompositums
    max_abbrev: int        # Bindestrich-Teil in GROSSBUCHSTABEN bis zu dieser Länge = Abkürzung (SIM-Karte)
    alphabet: str          # Kleinbuchstaben der Sprache (Tippfehler-Nachbarn)
    umschrift: tuple       # (Ersatz, Original)-Paare, z.B. ("ae", "ä"); leer = Regel aus
    compounds: bool        # Großgeschriebenes als Kompositum bekannter Teile zulassen (DE ja, EN nein)


@dataclass(frozen=True)
class Lexicon:
    """known: Wort → Anzahl mitten im Satz (alle Wörter des Wörterbuchs, auch mit 0).  foreign: Wörter + Stämme einer
    Fremdsprache (DE: Englisch), leer = kein Fremdsprachfilter."""
    known: Mapping[str, int]
    foreign: frozenset
    spelled_ok: Callable[[str], bool]   # Hunspell; WHY Funktion: langsam → nur für die wenigen Wörter, die es brauchen


def is_ok(reason: str) -> bool:
    return reason.startswith("ok_")


def classify(w: str, total: int, lex: Lexicon, cfg: FilterConfig) -> str:
    """Grund als Text: „ok_…“ = aufnehmen, sonst Ablehnungsgrund.  Reihenfolge = Priorität.  Anzahl-Schwellen nicht hier
    (WHY: die Liste soll für jede Schwelle zeigen, was dazukäme)."""
    if len(w) < 2:
        return "zu_kurz"
    variant = _case_variant(w)
    # WHY vor Apostroph/Bindestrich: „Don't“ ist Großform von „don't“, nicht „Don“ + Endung
    if variant in lex.known:
        return "ok_gross_klein" if total >= cfg.case_ratio * lex.known[variant] else "gross_klein_selten"
    if "'" in w:
        return "ok_apostroph" if _apostrophe_ok(w, lex) else "apostroph_unbekannt"
    if "-" in w:
        return "ok_bindestrich" if _hyphen_ok(w, lex, cfg) else "bindestrich_unbekannt"
    if w.isupper():
        return "grossbuchstaben"
    if w in lex.foreign or w.lower() in lex.foreign:
        return "fremdsprache"
    if any(u in lex.known for u in _umschrift(w, cfg.umschrift)):
        return "umschrift"
    if _typo_of(w, total, lex, cfg):
        return "tippfehler"
    if w[0].islower():
        return "ok_klein"
    if cfg.compounds and is_compound(w, lex.known, cfg.min_part):
        return "ok_kompositum"
    if lex.spelled_ok(w):
        return "ok_rechtschreibung"
    return "name_oder_unbekannt"


def _case_variant(w: str) -> str:
    return (w[0].lower() if w[0].isupper() else w[0].upper()) + w[1:]


def _known_any_case(w: str, known: Mapping[str, int]) -> bool:
    return w in known or _case_variant(w) in known


def _apostrophe_ok(w: str, lex: Lexicon) -> bool:
    """geht's, hab's, versteh'n: Teil vor dem Apostroph bekannt, Rest kurz."""
    base, _, rest = w.partition("'")
    return len(base) >= 2 and len(rest) <= 3 and _known_any_case(base, lex.known)


def _hyphen_ok(w: str, lex: Lexicon, cfg: FilterConfig) -> bool:
    """Home-Office, SIM-Karten: jeder Teil bekannt, Abkürzung oder Kompositum.  Leerer Teil („Rock--Roll“) = nein."""
    return all(p != "" and (_known_any_case(p, lex.known) or (p.isupper() and len(p) <= cfg.max_abbrev)
               or (len(p) > 1 and p[0].isupper() and is_compound(p, lex.known, cfg.min_part)))
               for p in w.split("-"))


def _umschrift(w: str, pairs: tuple) -> list[str]:
    """wuerde → würde, Strasse → Straße."""
    return [w.replace(a, b) for a, b in pairs if a in w]


def _edits(w: str, alphabet: str) -> set[str]:
    """Alle Wörter 1 Tippfehler entfernt, außer Anhängen/Abschneiden am Ende.
    WHY: Endungen unterscheiden echte Beugungsformen (verpeilt/verpeilte), keine Tippfehler."""
    n = len(w)
    out = {w[:i] + w[i + 1:] for i in range(n - 1)}                                   # Auslassung (nicht am Ende)
    out |= {w[:i] + c + w[i:] for i in range(n) for c in alphabet}                     # Einfügung (nicht am Ende)
    out |= {w[:i] + c + w[i + 1:] for i in range(n) for c in alphabet if c != w[i]}    # Ersetzung
    out |= {w[:i] + w[i + 1] + w[i] + w[i + 2:] for i in range(n - 1) if w[i] != w[i + 1]}  # Vertauschung
    out.discard(w)
    return out


def _typo_of(w: str, total: int, lex: Lexicon, cfg: FilterConfig) -> bool:
    """muste → musste: ein Nachbarwort ist mindestens typo_ratio-mal häufiger."""
    limit = cfg.typo_ratio * total
    return any(lex.known.get(e, -1) >= limit for e in _edits(w, cfg.alphabet))


def _head_variants(h: str) -> set[str]:
    v = {h}
    if h[-1] in FUGEN_1:
        v.add(h[:-1])
    if h[-2:] in FUGEN_2:
        v.add(h[:-2])
    return v


def is_compound(w: str, known: Mapping[str, int], min_part: int) -> bool:
    """Krönungsball = Krönung+s + Ball: Wort lässt sich in bekannte Teile zerlegen, letzter Teil als Nomen bekannt.
    WHY: trennt neue Komposita von Namen (Holbrook), die sich nicht zerlegen lassen."""
    memo: dict[str, bool] = {}

    def split_ok(word: str) -> bool:
        if word not in memo:
            memo[word] = any(_head_ok(word[:i]) and _tail_ok(word[i:])
                             for i in range(min_part, len(word) - min_part + 1))
        return memo[word]

    def _head_ok(h: str) -> bool:
        return any(len(v) >= min_part and _known_any_case(v, known) for v in _head_variants(h))

    def _tail_ok(rest: str) -> bool:
        cap = rest[0].upper() + rest[1:]
        return cap in known or split_ok(cap)

    return split_ok(w)
