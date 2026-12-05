"""Alles Sprachabhängige des Wörterbuch-Baus an EINER Stelle (Quellen, Filter-Regeln, Review-Listen).
WHY: download.py, build.py und review_batches.py bleiben für jede Sprache gleich; neue Sprache = neuer Eintrag hier."""
import os
from dataclasses import dataclass

from word_filter import FilterConfig

CODEBERG = "https://codeberg.org/Helium314/aosp-dictionaries/raw/branch/main"
LIBREOFFICE = "https://raw.githubusercontent.com/LibreOffice/dictionaries/master"
OPUS = "https://object.pouta.csc.fi/OPUS-OpenSubtitles"
HERE = os.path.dirname(os.path.abspath(__file__))


@dataclass(frozen=True)
class Language:
    code: str                      # Dateinamen: main_<code>_mboard.dict, review/<code>/
    base_wordlists: tuple          # Kandidaten-Namen der HeliBoard-Basis in aosp-dictionaries/wordlists, erste vorhandene gilt
    hunspell: str                  # Pfad unter LibreOffice/dictionaries ohne .dic/.aff (Filter „Rechtschreibung“)
    foreign_hunspell: str | None   # Wortliste einer Fremdsprache als Filter („fremdsprache“); None = kein solcher Filter
    leipzig: dict                  # Leipzig-Korpustyp → Anzahl neuester Jahrgänge
    opus_lang: str                 # OpenSubtitles-Sprachcode
    subtitle_every: int            # nur jede n-te Untertitelzeile.  WHY: EN-Untertitel ~4× größer als DE → gleiche Laufzeit
    filter: FilterConfig
    description: str               # Wörterbuch-Kopf (in HeliBoard sichtbar)
    sample: tuple                  # Beispielwörter für report.json (alte/neue Folgewörter)
    grey_reasons: frozenset        # Filter-Gründe der Grauzone für die KI-Durchsicht (review_batches.py)

    def review_path(self, name: str) -> str:
        """review/<code>/add.txt, drop.txt, rules.md."""
        return os.path.join(HERE, "review", self.code, name)


DE = Language(
    code="de",
    base_wordlists=("main_de.combined",),
    hunspell="de/de_DE_frami",
    foreign_hunspell="en/en_US",  # WHY: englische Wörter/Namen in deutschen Texten (Zitate, Untertitel) fernhalten
    leipzig={"deu_news": 4, "deu_newscrawl-public": 2, "deu_wikipedia": 1, "deu-de_web": 1,
             "deu-de_web-public": 1, "deu_web": 1, "deu_mixed-typical": 1},
    opus_lang="de",
    subtitle_every=1,
    filter=FilterConfig(case_ratio=0.05, typo_ratio=50, min_part=3, max_abbrev=5,
                        alphabet="abcdefghijklmnopqrstuvwxyzäöüß",
                        umschrift=(("ae", "ä"), ("oe", "ö"), ("ue", "ü"), ("Ae", "Ä"), ("Oe", "Ö"), ("Ue", "Ü"),
                                   ("ss", "ß")),
                        compounds=True),
    description="Deutsch (MBoard: Leipzig + OpenSubtitles)",
    sample=("ich", "das", "nicht", "ist", "guten", "Guten", "bis", "kannst", "wir", "heute", "danke", "was",
            "wie", "auf", "Ich", "mit", "schon", "noch", "haben", "nach"),
    grey_reasons=frozenset({"name_oder_unbekannt", "ok_kompositum", "ok_rechtschreibung", "fremdsprache",
                            "tippfehler", "ok_bindestrich", "bindestrich_unbekannt", "ok_apostroph",
                            "apostroph_unbekannt", "ok_klein"}),
)

EN = Language(
    code="en",
    # WHY mehrere Namen: Benennung in aosp-dictionaries nicht aus der Cloud prüfbar (Codeberg gesperrt); App nutzt main_en-US
    base_wordlists=("main_en_US.combined", "main_en-US.combined", "main_en.combined"),
    hunspell="en/en_US",
    foreign_hunspell=None,  # WHY: Fremdwortfilter wäre für Englisch die eigene Sprache; Fremdsprachiges klärt die KI-Durchsicht
    # WHY 6 news-Jahrgänge + mehrere web-Typen: Leipzig hat EN-Korpora je Land (us/uk/au/...), US-Web passt zur Basis en-US
    leipzig={"eng_news": 6, "eng_newscrawl-public": 2, "eng_wikipedia": 1, "eng-us_web": 1, "eng_web": 1,
             "eng-com_web": 1, "eng_mixed-typical": 1},
    opus_lang="en",
    subtitle_every=4,
    filter=FilterConfig(case_ratio=0.05, typo_ratio=50, min_part=3, max_abbrev=5,
                        alphabet="abcdefghijklmnopqrstuvwxyz",
                        umschrift=(),
                        compounds=False),  # WHY: englische Komposita werden getrennt oder klein geschrieben
    description="English (US) (MBoard: Leipzig + OpenSubtitles)",
    sample=("I", "you", "the", "it", "don't", "I'm", "thank", "good", "how", "what", "see", "going", "want",
            "let's", "have", "will", "can", "in", "of", "at"),
    grey_reasons=frozenset({"name_oder_unbekannt", "ok_rechtschreibung", "tippfehler", "ok_bindestrich",
                            "bindestrich_unbekannt", "ok_apostroph", "apostroph_unbekannt", "ok_klein"}),
)

LANGUAGES = {lang.code: lang for lang in (DE, EN)}


def from_env() -> Language:
    """Sprache aus Umgebungsvariable DICT_LANG (Workflow-Eingabe).  Fehlt sie → Abbruch statt Standardsprache."""
    code = os.environ.get("DICT_LANG")
    if code not in LANGUAGES:
        raise SystemExit(f"DICT_LANG muss eins von {sorted(LANGUAGES)} sein, ist {code!r}")
    return LANGUAGES[code]
