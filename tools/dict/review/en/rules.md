# Task: review a word list for an English (US) phone keyboard

Input file: TSV `wort<TAB>anzahl<TAB>heuristik`.  `anzahl` = occurrences in ~1.5 billion words of English text (news, web, Wikipedia, movie subtitles).
`heuristik` = pre-decision of a filter: starts with `ok_` = would be added, otherwise = would be rejected.

Question per word: should it go into the keyboard dictionary (gets suggested and is never auto-corrected away)?

**IN**
- Real English words in current US spelling, all inflections, also rare and vulgar ones (fucking, asshole)
- Common informal / chat English: ok, gonna, wanna, gotta, kinda, outta, y'all, ain't, lol, omg, btw, nope, yup, hmm, aww
- Heuristic `tippfehler` only means a similar word is much more frequent; real words with that label (ok, auth, shh) → add
- Contractions and possessives of real words (should've, they'd, nothing's, mom's)
- Loanwords used in English (café, jalapeño, déjà, schadenfreude, sushi), common abbreviations without dots (approx, govt, dept)
- Common first names (Kayla, Raj, Mateo), countries, US states, cities, regions, rivers, well-known places (also small US towns)
- Well-known brands, products, organizations, people typed in everyday life (WhatsApp, Netflix, Spotify, Obama)
- Hyphenated forms in common use (well-known, follow-up, e-mail, x-ray)

**OUT**
- Surnames (Hendricks, Kowalski), fictional character names (Frodo, Reddington), fantasy names
- British-only spellings when a US form exists (colour, realise, centre, travelled).  WHY: separate en-GB dictionary exists
- Typos, OCR errors, broken words (teh, lnformation, ing)
- Contractions without apostrophe (dont, wouldnt, youre, im) and dropped-g forms (goin, nothin, fuckin).  WHY: the keyboard should correct them to don't, going
- Stutter / sound forms with hyphens (I-I, w-what, la-la, da-da)
- Words of other languages not used in English (que, das, nicht, porque)
- Stretched spellings (sooooo, nooooo, hmmmmm) beyond two repeated letters; random letter strings; archaic forms (thou, hath) only if the filter adds them

Unsure → keep the heuristic (output nothing).

**Output:** ONLY deviations from the heuristic, one line per word:
- `add<TAB>word` = heuristic rejects, but word should be IN
- `drop<TAB>word` = heuristic accepts (`ok_…`), but word should be OUT
Word exactly as in the input (case!).  No header, no comments.

**Unsure file:** words where the decision is really unclear go to the unsure file as `word<TAB>short reason`.  Do NOT put them in the deviation file.  Target: at most ~3 % of the words.
