"""Language utilities for Pakistani shop speech: script-independent name matching and
Urdu/Roman-Urdu/English number-word parsing.

Everything here is language data plus deterministic code. No shop-specific rules.
"""

from __future__ import annotations

import re
import unicodedata
from decimal import Decimal

from rapidfuzz import fuzz

# --------------------------------------------------------------------------------------
# Phonetic skeleton: lets "Aslam", "aslum" and "اسلم" compare equal.
# Vowels and semivowels are dropped because Roman Urdu spells them inconsistently and
# Urdu script often omits them; consonant classes merge letters Roman spelling merges.
# --------------------------------------------------------------------------------------

_URDU_MAP = {
    "ب": "b",
    "پ": "p",
    "ت": "t",
    "ٹ": "t",
    "ط": "t",
    "ث": "s",
    "س": "s",
    "ص": "s",
    "ج": "j",
    "چ": "C",
    "ح": "h",
    "ہ": "h",
    "ۂ": "h",
    "ة": "h",
    "خ": "x",
    "د": "d",
    "ڈ": "d",
    "ذ": "z",
    "ز": "z",
    "ض": "z",
    "ظ": "z",
    "ژ": "z",
    "ر": "r",
    "ڑ": "r",
    "ش": "S",
    "غ": "G",
    "ف": "f",
    "ق": "k",
    "ک": "k",
    "ك": "k",
    "گ": "g",
    "ل": "l",
    "م": "m",
    "ن": "n",
    "ں": "n",
    # vowels / semivowels / aspiration marker -> dropped
    "ا": "",
    "آ": "",
    "أ": "",
    "إ": "",
    "ع": "",
    "ء": "",
    "ئ": "",
    "ؤ": "",
    "و": "",
    "ی": "",
    "ي": "",
    "ے": "",
    "ى": "",
    "ھ": "",
}

_ROMAN_DIGRAPHS = [
    ("kh", "x"),
    ("gh", "G"),
    ("sh", "S"),
    ("ch", "C"),
    ("th", "t"),
    ("dh", "d"),
    ("ph", "f"),
    ("bh", "b"),
    ("jh", "j"),
    ("zh", "z"),
    ("rh", "r"),
    ("kk", "k"),
    ("ck", "k"),
]
_ROMAN_SINGLE = {"q": "k", "c": "k", "x": "ks", "v": "", "w": "", "y": "", "a": "", "e": "", "i": "", "o": "", "u": ""}

_ARABIC_SCRIPT = re.compile(r"[؀-ۿݐ-ݿﭐ-﷿ﹰ-﻿]")


def has_urdu_script(text: str) -> bool:
    return bool(_ARABIC_SCRIPT.search(text or ""))


def _strip_diacritics(text: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFKD", text) if not unicodedata.combining(c))


_SCRIPT_RUNS = re.compile(r"[؀-ۿݐ-ݿﭐ-﷿ﹰ-﻿]+|[^؀-ۿݐ-ݿﭐ-﷿ﹰ-﻿]+")


def _skeleton_word(word: str) -> str:
    # Speech recognisers sometimes mix scripts inside one word ("دost"): skeleton each script run.
    runs = _SCRIPT_RUNS.findall(word)
    if len(runs) > 1:
        return re.sub(r"(.)+", r"", "".join(_skeleton_run(r) for r in runs))
    return _skeleton_run(word)


def _skeleton_run(word: str) -> str:
    if has_urdu_script(word):
        out = "".join(_URDU_MAP.get(ch, "") for ch in word)
        if word.endswith(("ہ", "ۂ", "ة")):
            out = out[:-1] if out.endswith("h") else out
    else:
        w = re.sub(r"[^a-z]", "", _strip_diacritics(word).lower())
        if w.endswith("h") and len(w) > 2 and w[-2] in "aeiou":
            w = w[:-1]  # Roman "Aishah"/"Rehmah" final h is silent like Urdu gol-he
        for a, b in _ROMAN_DIGRAPHS:
            w = w.replace(a, b)
        out = "".join(_ROMAN_SINGLE.get(ch, ch) for ch in w)
    return re.sub(r"(.)\1+", r"\1", out)  # collapse doubled consonants (Sattar == Satar)


def skeleton(text: str) -> str:
    return " ".join(s for s in (_skeleton_word(w) for w in (text or "").split()) if s)


def roman_norm(text: str) -> str:
    t = _strip_diacritics(text or "").lower()
    return " ".join(re.sub(r"[^a-z0-9؀-ۿ ]", " ", t).split())


def name_score(query: str, candidate: str) -> float:
    """0..100 similarity between a spoken/typed query and a stored name, across scripts."""
    q, c = roman_norm(query), roman_norm(candidate)
    if not q or not c:
        return 0.0
    direct = fuzz.WRatio(q, c) if not (has_urdu_script(q) ^ has_urdu_script(c)) else 0.0
    sq, sc = skeleton(query), skeleton(candidate)
    phon = 0.0
    if sq and sc:
        # token_set handles "Aslam driver" vs "Aslam"; ratio penalises extra letters.
        phon = max(fuzz.ratio(sq, sc), fuzz.token_set_ratio(sq, sc) * 0.97)
    return round(max(direct, phon * 0.95), 1)


# --------------------------------------------------------------------------------------
# Number words. "saadhe chhe sau" -> 650, "sawa do sau" -> 225, "dhai hazaar" -> 2500,
# "paune teen hazaar" -> 2750, "dedh lakh" -> 150000, "1,500" -> 1500, "five hundred" -> 500
# --------------------------------------------------------------------------------------

_ROMAN_NUMBERS: dict[int, tuple[str, ...]] = {
    0: ("sifar", "zero"),
    1: ("ek", "aik", "ik", "one"),
    2: ("do", "dou", "two"),
    3: ("teen", "tin", "three"),
    4: ("char", "chaar", "four"),
    5: ("panch", "paanch", "panj", "five"),
    6: ("chhe", "che", "chay", "chhay", "chey", "chhey", "chhah", "six"),
    7: ("saat", "sat", "seven"),
    8: ("aath", "ath", "aat", "eight"),
    9: ("nau", "naw", "nine"),
    10: ("das", "dus", "ten"),
    11: ("gyarah", "gyara", "giyara", "gyaara", "eleven"),
    12: ("barah", "baara", "twelve"),
    13: ("terah", "tera", "thirteen"),
    14: ("chaudah", "chauda", "choda", "chodah", "fourteen"),
    15: ("pandrah", "pandra", "pundra", "fifteen"),
    16: ("solah", "sola", "sixteen"),
    17: ("satrah", "satra", "seventeen"),
    18: ("atharah", "athara", "attharah", "eighteen"),
    19: ("unees", "unnees", "unis", "nineteen"),
    20: ("bees", "bis", "twenty"),
    21: ("ikkees", "ikees", "ikis"),
    22: ("baees", "bais", "baaees"),
    23: ("teyees", "teis", "tais"),
    24: ("chaubees", "chobees", "chaubis"),
    25: ("pachees", "pachchees", "pachis"),
    26: ("chhabbees", "chabbees", "chhabees"),
    27: ("sattaees", "sataees", "sattais"),
    28: ("atthaees", "athaees", "athais"),
    29: ("untees", "unatees", "untis"),
    30: ("tees", "tis", "thirty"),
    31: ("ikattees", "iktees", "ikatees"),
    32: ("battees", "batees"),
    33: ("taintees", "tetees", "tentees"),
    34: ("chauntees", "chontees"),
    35: ("paintees", "pentees"),
    36: ("chhattees", "chhatees"),
    37: ("saintees", "sentees"),
    38: ("adtees", "artees", "arrtees"),
    39: ("untaalees", "untalees"),
    40: ("chaalees", "chalees", "chalis", "forty"),
    41: ("iktaalees", "iktalees"),
    42: ("bayaalees", "bayalees"),
    43: ("taintaalees", "tentalees"),
    44: ("chawaalees", "chawalees"),
    45: ("paintaalees", "pentalees"),
    46: ("chhiyaalees", "chhiyalees"),
    47: ("saintaalees", "sentalees"),
    48: ("artaalees", "artalees"),
    49: ("unchaas", "unchas"),
    50: ("pachaas", "pachas", "fifty"),
    51: ("ikyaavan", "ikyawan"),
    52: ("baavan", "bawan"),
    53: ("tirpan", "tirepan"),
    54: ("chauvan", "chowan"),
    55: ("pachpan",),
    56: ("chhappan", "chappan"),
    57: ("sattaavan", "sattawan"),
    58: ("atthaavan", "athawan"),
    59: ("unsath", "unsaath"),
    60: ("saath", "sath", "sixty"),
    61: ("iksath",),
    62: ("basath",),
    63: ("tirsath",),
    64: ("chausath", "chonsath"),
    65: ("painsath", "pensath"),
    66: ("chhiyaasath", "chiyasath"),
    67: ("sarsath",),
    68: ("arsath",),
    69: ("unhattar",),
    70: ("sattar", "seventy"),
    71: ("ikhattar",),
    72: ("bahattar",),
    73: ("tihattar",),
    74: ("chauhattar", "chohattar"),
    75: ("pachattar", "pachhattar"),
    76: ("chhihattar",),
    77: ("sathattar",),
    78: ("athattar",),
    79: ("unaasi", "unasi"),
    80: ("assi", "assee", "eighty"),
    81: ("ikyaasi", "ikyasi"),
    82: ("bayaasi", "bayasi"),
    83: ("tiraasi", "tirasi"),
    84: ("chauraasi", "chorasi"),
    85: ("pachaasi", "pachasi"),
    86: ("chhiyaasi", "chiyasi"),
    87: ("sattaasi", "sattasi"),
    88: ("athaasi", "athasi"),
    89: ("nawaasi", "nawasi"),
    90: ("nabbe", "nawway", "nabbay", "ninety"),
    91: ("ikyaanave", "ikyanwe"),
    92: ("baanave", "banwe"),
    93: ("tiraanave", "tiranwe"),
    94: ("chauraanave", "choranwe"),
    95: ("pachaanave", "pachanwe"),
    96: ("chhiyaanave", "chiyanwe"),
    97: ("sattaanave", "sattanwe"),
    98: ("atthaanave", "athanwe"),
    99: ("ninnaanave", "ninanwe"),
}

_URDU_NUMBERS = {
    "ایک": 1,
    "دو": 2,
    "تین": 3,
    "چار": 4,
    "پانچ": 5,
    "چھ": 6,
    "چھے": 6,
    "سات": 7,
    "آٹھ": 8,
    "نو": 9,
    "دس": 10,
    "گیارہ": 11,
    "بارہ": 12,
    "تیرہ": 13,
    "چودہ": 14,
    "پندرہ": 15,
    "سولہ": 16,
    "سترہ": 17,
    "اٹھارہ": 18,
    "انیس": 19,
    "بیس": 20,
    "پچیس": 25,
    "تیس": 30,
    "پینتیس": 35,
    "چالیس": 40,
    "پینتالیس": 45,
    "پچاس": 50,
    "پچپن": 55,
    "ساٹھ": 60,
    "پینسٹھ": 65,
    "ستر": 70,
    "پچھتر": 75,
    "اسی": 80,
    "پچاسی": 85,
    "نوے": 90,
    "پچانوے": 95,
}

# Multipliers. 100 multiplies the running group; larger ones close the group.
_MULTIPLIERS = {
    "sau": 100,
    "so": 100,
    "sao": 100,
    "hundred": 100,
    "سو": 100,
    "hazar": 1000,
    "hazaar": 1000,
    "hajar": 1000,
    "hazzar": 1000,
    "thousand": 1000,
    "k": 1000,
    "ہزار": 1000,
    "lakh": 100_000,
    "lac": 100_000,
    "laakh": 100_000,
    "لاکھ": 100_000,
    "crore": 10_000_000,
    "karor": 10_000_000,
    "karod": 10_000_000,
    "کروڑ": 10_000_000,
}

# Whole fractional numbers.
_FRACTION_NUMBERS = {
    "dedh": Decimal("1.5"),
    "derh": Decimal("1.5"),
    "ڈیڑھ": Decimal("1.5"),
    "dhai": Decimal("2.5"),
    "dhaai": Decimal("2.5"),
    "arhai": Decimal("2.5"),
    "adhai": Decimal("2.5"),
    "ڈھائی": Decimal("2.5"),
    "aadha": Decimal("0.5"),
    "adha": Decimal("0.5"),
    "half": Decimal("0.5"),
    "آدھا": Decimal("0.5"),
}

# Modifiers applied to the next number (or to 1 if a multiplier follows directly).
_MODIFIERS = {
    "sawa": Decimal("0.25"),
    "sava": Decimal("0.25"),
    "سوا": Decimal("0.25"),
    "saadhe": Decimal("0.5"),
    "sadhe": Decimal("0.5"),
    "sarhe": Decimal("0.5"),
    "saarhe": Decimal("0.5"),
    "sade": Decimal("0.5"),
    "ساڑھے": Decimal("0.5"),
    "paune": Decimal("-0.25"),
    "pone": Decimal("-0.25"),
    "pauney": Decimal("-0.25"),
    "پونے": Decimal("-0.25"),
}

_FILLER = {"rupay", "rupaye", "rupees", "rupee", "rs", "rs.", "ka", "ki", "ke", "aur", "and", "روپے", "کا", "کی", "کے", "اور"}

_DIGITS = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩", "01234567890123456789")


def _num_norm(tok: str) -> str:
    t = tok.lower()
    for a, b in (("aa", "a"), ("ee", "i"), ("ii", "i"), ("oo", "u")):
        t = t.replace(a, b)
    t = re.sub(r"(.)\1+", r"\1", t)
    if len(t) > 3 and t.endswith("h") and t[-2] in "aeiou":
        t = t[:-1]
    t = re.sub(r"(ay|ey)$", "e", t)
    return t.replace("w", "v").replace("q", "k")


_ROMAN_LOOKUP: dict[str, int] = {}
for _n, _words in _ROMAN_NUMBERS.items():
    for _w in _words:
        _ROMAN_LOOKUP.setdefault(_num_norm(_w), _n)
_MULT_LOOKUP = {(_num_norm(k) if k.isascii() else k): v for k, v in _MULTIPLIERS.items()}
_FRAC_LOOKUP = {(_num_norm(k) if k.isascii() else k): v for k, v in _FRACTION_NUMBERS.items()}
_MOD_LOOKUP = {(_num_norm(k) if k.isascii() else k): v for k, v in _MODIFIERS.items()}
_FILLER_LOOKUP = {(_num_norm(k) if k.isascii() else k) for k in _FILLER}


class NumberParseError(ValueError):
    pass


def _tokenize(text: str) -> list[str]:
    t = (text or "").translate(_DIGITS).replace("٬", ",").replace("،", " ")
    t = re.sub(r"(?<=\d),(?=\d{2,3}\b)", "", t)  # 1,500 / 1,50,000
    t = re.sub(r"(\d)(k)\b", r"\1 k", t, flags=re.I)  # 2k -> 2 k
    return [w for w in re.split(r"[\s\-/]+", t.strip()) if w]


def parse_number_words(text: str) -> Decimal:
    """Parse one spoken amount. Raises NumberParseError on any word it does not understand,
    so callers never get a silently wrong number."""
    tokens = _tokenize(text)
    if not tokens:
        raise NumberParseError("empty")
    total = Decimal(0)
    group = Decimal(0)
    modifier: Decimal | None = None
    seen_number = False
    for raw in tokens:
        tok = raw if not raw.isascii() else _num_norm(raw.strip(".,"))
        if re.fullmatch(r"\d+(\.\d+)?", raw):
            val = Decimal(raw)
        elif tok in _FILLER_LOOKUP:
            continue
        elif tok in _MOD_LOOKUP:
            if modifier is not None:
                raise NumberParseError(f"two modifiers in a row near {raw!r}")
            modifier = _MOD_LOOKUP[tok]
            continue
        elif tok in _MULT_LOOKUP:
            mult = _MULT_LOOKUP[tok]
            base = group
            if base == 0:
                base = Decimal(1)
            if modifier is not None:  # "sawa sau" = 125, "saadhe hazaar" = 1500
                base += modifier
                modifier = None
            if mult == 100:
                group = base * 100
            else:
                total += base * mult
                group = Decimal(0)
            seen_number = True
            continue
        elif tok in _FRAC_LOOKUP:
            val = _FRAC_LOOKUP[tok]
        elif tok in _ROMAN_LOOKUP:
            val = Decimal(_ROMAN_LOOKUP[tok])
        elif raw in _URDU_NUMBERS:
            val = Decimal(_URDU_NUMBERS[raw])
        else:
            raise NumberParseError(f"not a number word: {raw!r}")
        if modifier is not None:
            if modifier < 0 and val < 1:
                raise NumberParseError("'paune' needs a whole number after it")
            val += modifier
            modifier = None
        group += val
        seen_number = True
    if modifier is not None:
        raise NumberParseError("modifier without a number")
    if not seen_number:
        raise NumberParseError("no number found")
    return total + group


# --------------------------------------------------------------------------------------
# Wake word ("dost", "munshi ji", ...): chosen by the owner, matched across scripts and
# spellings in the first few words of what was heard, then stripped from the command.
# --------------------------------------------------------------------------------------

_EDGE_PUNCT = " \t,.!?;:'\"،۔؟!-–—"
WAKE_MATCH = 85.0  # similarity needed to accept a spoken word as the wake word
WAKE_SEARCH_WORDS = 4  # the wake word may follow a filler ("acha dost ...", "haan dost ...")


def wake_score(heard: str, wake_word: str) -> float:
    """Whole-word similarity (no partial matching: "do" must not wake "dost"), in either script."""
    direct = fuzz.ratio(roman_norm(heard), roman_norm(wake_word))
    sh, sw = skeleton(heard), skeleton(wake_word)
    phon = fuzz.ratio(sh, sw) if sh and sw else 0.0
    return max(direct, phon)


def find_wake_word(text: str, wake_word: str) -> tuple[bool, str]:
    """Returns (found, command_without_wake_word)."""
    words = (text or "").split()
    wake = [w.strip(_EDGE_PUNCT) for w in (wake_word or "").split() if w.strip(_EDGE_PUNCT)]
    if not words or not wake:
        return False, (text or "").strip()
    n = len(wake)
    target = " ".join(wake)
    for i in range(0, min(WAKE_SEARCH_WORDS, len(words) - n + 1)):
        cand = " ".join(w.strip(_EDGE_PUNCT) for w in words[i : i + n])
        if cand and wake_score(cand, target) >= WAKE_MATCH:
            return True, " ".join(words[i + n :]).strip(_EDGE_PUNCT)
    return False, text.strip()


# --------------------------------------------------------------------------------------
# Short confirmations after a read-back ("haan", "ji theek hai", "nahi", "rehne do")
# --------------------------------------------------------------------------------------

_YES = {
    "haan",
    "han",
    "haa",
    "ha",
    "hanji",
    "theek",
    "thik",
    "ok",
    "okay",
    "sahi",
    "yes",
    "done",
    "save",
    "likh",
    "likho",
    "ہاں",
    "ہا",
    "ٹھیک",
    "صحیح",
    "اوکے",
}
_NO = {"nahi", "nahin", "nai", "na", "no", "cancel", "mat", "galat", "ghalat", "نہیں", "نہ", "مت", "غلط"}
_NEUTRAL = {
    "ji",
    "jee",
    "hai",
    "he",
    "bilkul",
    "kar",
    "karo",
    "do",
    "de",
    "dein",
    "do.",
    "sab",
    "rehne",
    "jee.",
    "جی",
    "ہے",
    "بالکل",
    "کر",
    "دو",
    "دیں",
    "رہنے",
}


def yes_or_no(text: str) -> str | None:
    """'yes' / 'no' for a short reply made only of confirmation words, else None (it is a real sentence,
    e.g. "Nahi, 700 tha" goes to the agent as a correction)."""
    words = [w.strip(_EDGE_PUNCT).lower() for w in (text or "").split()]
    words = [w for w in words if w]
    if not words or len(words) > 4:
        return None
    yes = sum(w in _YES for w in words)
    no = sum(w in _NO for w in words)
    if any(w not in _YES | _NO | _NEUTRAL for w in words):
        return None
    if no and not yes:
        return "no"
    if yes and not no:
        return "yes"
    if not yes and not no and words in (["ji"], ["jee"], ["جی"]):
        return "yes"
    return None
