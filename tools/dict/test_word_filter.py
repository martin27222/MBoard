"""Tests für word_filter (python3 -m unittest tools/dict/test_word_filter.py).  Beispiele aus der Diagnose 2026-12."""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from languages import DE, EN  # noqa: E402
from word_filter import Lexicon, classify, is_compound, is_ok  # noqa: E402

KNOWN = {"sie": 10_000_000, "die": 30_000_000, "Gefühl": 200_000, "musste": 300_000, "würde": 900_000,
         "Krönung": 500, "Ball": 9_000, "Gedanken": 50_000, "Leser": 8_000, "geht": 400_000, "Karten": 20_000,
         "Office": 300, "Home": 400, "Rum": 2_000, "lang": 90_000, "hause": 300, "verpeilt": 900}
CFG = DE.filter
LEX = Lexicon(known=KNOWN, foreign=frozenset({"lovely", "said", "anderson"}), spelled_ok=lambda w: w == "Haarteil")


def c(w: str, total: int = 100) -> str:
    return classify(w, total, LEX, CFG)


class WordFilterTest(unittest.TestCase):
    def test_accepts(self) -> None:
        self.assertEqual(c("Sie", 7_000_000), "ok_gross_klein")
        self.assertEqual(c("rum", 55_000), "ok_gross_klein")
        self.assertEqual(c("Hause", 350_000), "ok_gross_klein")
        self.assertEqual(c("geht's"), "ok_apostroph")
        self.assertEqual(c("SIM-Karten"), "ok_bindestrich")
        self.assertEqual(c("Home-Office"), "ok_bindestrich")
        self.assertEqual(c("Krönungsball"), "ok_kompositum")
        self.assertEqual(c("Gedankenleser"), "ok_kompositum")
        self.assertEqual(c("verpeilte"), "ok_klein")
        self.assertEqual(c("Haarteil"), "ok_rechtschreibung")

    def test_rejects(self) -> None:
        self.assertEqual(c("Die", 127_000), "gross_klein_selten")
        self.assertEqual(c("gefühl", 500), "gross_klein_selten")
        self.assertEqual(c("SONNTAG"), "grossbuchstaben")
        self.assertEqual(c("lovely"), "fremdsprache")
        self.assertEqual(c("Anderson"), "fremdsprache")
        self.assertEqual(c("wuerde"), "umschrift")
        self.assertEqual(c("muste", 35), "tippfehler")
        self.assertEqual(c("Holbrook"), "name_oder_unbekannt")
        self.assertEqual(c("Langner"), "name_oder_unbekannt")
        self.assertEqual(c("S"), "zu_kurz")
        self.assertEqual(c("Home--Office"), "bindestrich_unbekannt")

    def test_typo_needs_ratio(self) -> None:
        self.assertNotEqual(c("muste", 10_000), "tippfehler")  # Nachbar nur 30× häufiger

    def test_compound_needs_known_tail(self) -> None:
        self.assertFalse(is_compound("Langner", KNOWN, 3))
        self.assertTrue(is_compound("Gedankenkrönungsball", KNOWN, 3))
        self.assertTrue(is_ok("ok_klein"))
        self.assertFalse(is_ok("fremdsprache"))


class EnglishFilterTest(unittest.TestCase):
    """EN: keine Komposita, keine Umschrift, kein Fremdsprachfilter → Unbekanntes Großgeschriebenes = Name (Grauzone)."""
    KNOWN_EN = {"color": 900_000, "Color": 5_000, "don't": 2_000_000, "ball": 40_000, "Room": 10_000, "room": 300_000}
    LEX_EN = Lexicon(known=KNOWN_EN, foreign=frozenset(), spelled_ok=lambda w: w == "Ottawa")

    def c(self, w: str, total: int = 100) -> str:
        return classify(w, total, self.LEX_EN, EN.filter)

    def test_english(self) -> None:
        self.assertEqual(self.c("Ballroom"), "name_oder_unbekannt")  # WHY: Kompositum-Regel aus
        self.assertEqual(self.c("Ottawa"), "ok_rechtschreibung")
        self.assertEqual(self.c("colr", 50), "tippfehler")
        self.assertEqual(self.c("Don't", 400_000), "ok_gross_klein")
        self.assertEqual(self.c("rooms"), "ok_klein")
        self.assertEqual(self.c("strasse"), "ok_klein")  # WHY: Umschrift-Regel nur DE


if __name__ == "__main__":
    unittest.main()
