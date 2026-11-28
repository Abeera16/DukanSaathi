from decimal import Decimal

import pytest

from tools.urdu_text import NumberParseError, name_score, parse_number_words, skeleton


@pytest.mark.parametrize(
    "text,expected",
    [
        ("saadhe chhe sau", 650),
        ("sawa do sau", 225),
        ("paune teen hazaar", 2750),
        ("dhai hazaar", 2500),
        ("dedh lakh", 150000),
        ("pandra sau", 1500),
        ("sawa sau", 125),
        ("do hazaar paanch sau", 2500),
        ("saadhe teen hazaar do sau", 3700),
        ("aadha", Decimal("0.5")),
        ("1,500", 1500),
        ("1,50,000", 150000),
        ("2k", 2000),
        ("650 rupay", 650),
        ("five hundred", 500),
        ("ساڑھے تین سو", 350),
        ("ڈھائی ہزار", 2500),
        ("۱۲۰۰", 1200),
        ("pachaas", 50),
        ("ek sau bees", 120),
    ],
)
def test_number_words(text, expected):
    assert parse_number_words(text) == Decimal(str(expected))


@pytest.mark.parametrize("text", ["", "kuch bhi", "sawa", "saadhe sawa do", "chai"])
def test_number_words_rejects_garbage(text):
    with pytest.raises(NumberParseError):
        parse_number_words(text)


def test_skeleton_is_script_independent():
    assert skeleton("Muhammad Aslam") == skeleton("محمد اسلم")
    assert skeleton("Sattar") == skeleton("Satar")


def test_name_score_cross_script_and_spelling():
    assert name_score("aslam", "اسلم") >= 90
    assert name_score("aslum", "Aslam") >= 90
    assert name_score("Bashir", "بشیر") >= 90
    assert name_score("Aslam", "Akram") < name_score("Aslam", "Aslam")
    assert name_score("cheeni", "چینی") >= 90
