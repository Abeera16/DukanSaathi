"""Make reply text sound right when spoken (shop convention, applied just before TTS):

- Numbers are spoken in English ("650" -> "six hundred fifty", "Rs 1,500" -> "one thousand five hundred
  rupees"), with Pakistani lakh/crore for large amounts, because owners and customers say prices in English.
- Phone numbers are read one digit at a time ("0300 1234567" -> "zero three zero zero, one two three ...").
- English words and brand names stay in Latin script (Surf Excel, Coca Cola, Olpers) so the voice
  pronounces them as English; Urdu words stay in Urdu script. The agent writes its spoken text that way.

Display text keeps digits; only the audio uses this.
"""

from __future__ import annotations

import re

_ONES = [
    "zero",
    "one",
    "two",
    "three",
    "four",
    "five",
    "six",
    "seven",
    "eight",
    "nine",
    "ten",
    "eleven",
    "twelve",
    "thirteen",
    "fourteen",
    "fifteen",
    "sixteen",
    "seventeen",
    "eighteen",
    "nineteen",
]
_TENS = ["", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"]
_URDU_DIGITS = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩", "01234567890123456789")


def _below_thousand(n: int) -> str:
    parts = []
    if n >= 100:
        parts.append(f"{_ONES[n // 100]} hundred")
        n %= 100
    if n >= 20:
        parts.append(_TENS[n // 10] + (f" {_ONES[n % 10]}" if n % 10 else ""))
    elif n or not parts:
        parts.append(_ONES[n])
    return " ".join(parts)


def int_to_english(n: int) -> str:
    """Pakistani English: 150000 -> 'one lakh fifty thousand', 12500000 -> 'one crore twenty five lakh'."""
    if n < 0:
        return "minus " + int_to_english(-n)
    if n == 0:
        return "zero"
    parts = []
    for size, word in ((10_000_000, "crore"), (100_000, "lakh"), (1_000, "thousand")):
        if n >= size:
            parts.append(f"{int_to_english(n // size) if size == 10_000_000 else _below_thousand(n // size)} {word}")
            n %= size
    if n:
        parts.append(_below_thousand(n))
    return " ".join(parts)


def number_to_english(token: str) -> str:
    token = token.replace(",", "")
    if "." in token:
        whole, frac = token.split(".", 1)
        frac = frac.rstrip("0")
        if not frac:
            return int_to_english(int(whole or 0))
        if frac == "5":
            return f"{int_to_english(int(whole or 0))} and a half"
        return f"{int_to_english(int(whole or 0))} point {' '.join(_ONES[int(d)] for d in frac)}"
    return int_to_english(int(token))


_PHONE = re.compile(r"(?<![\w+])\+?\d[\d\s-]{8,}\d(?![\w])")


def _is_phone(raw: str) -> bool:
    digits = re.sub(r"\D", "", raw)
    return 10 <= len(digits) <= 13 and (raw.startswith("+") or digits.startswith(("0", "3", "92")))


def spell_phone(raw: str) -> str:
    """+923001234567 -> 'plus nine two, three zero zero, one two three four five six seven'
    (one digit at a time, short pauses between the usual Pakistani groups)."""
    digits = re.sub(r"\D", "", raw)
    plus = raw.startswith("+")
    if digits.startswith("92") and (plus or len(digits) == 12):
        groups = ["92", digits[2:5], digits[5:]]
    elif digits.startswith("0") and len(digits) == 11:
        groups = [digits[:4], digits[4:]]
    elif len(digits) == 10:
        groups = [digits[:3], digits[3:]]
    else:
        groups = [digits]
    spoken = ", ".join(" ".join(_ONES[int(d)] for d in g) for g in groups)
    return ("plus " if plus else "") + spoken


_MONEY = re.compile(r"(?:Rs\.?|PKR|₹)\s*(\d[\d,]*(?:\.\d+)?)", re.I)
_NUMBER = re.compile(r"(?<![\w.])\d[\d,]*(?:\.\d+)?(?![\w])")


def speakable(text: str) -> str:
    t = (text or "").translate(_URDU_DIGITS)
    t = _PHONE.sub(lambda m: spell_phone(m.group(0)) if _is_phone(m.group(0)) else m.group(0), t)
    t = _MONEY.sub(lambda m: f"{number_to_english(m.group(1))} rupees", t)
    t = _NUMBER.sub(lambda m: number_to_english(m.group(0)), t)
    return re.sub(r"\s+", " ", t).strip()
