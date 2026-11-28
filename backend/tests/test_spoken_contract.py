"""Spoken-text contract: Urdu in Urdu script, English/brands in English letters, numbers read in English,
phone numbers digit by digit."""

import pytest

from app.speech.spoken import speakable, spell_phone
from tests.test_munshi_tools import call, ctx
from tools.orthography import enforce, shop_allowlist
from tools.registry import ToolError


def test_roman_urdu_words_are_rewritten_in_urdu_script():
    allow = shop_allowlist("Surf Excel", "Coca Cola", "Aslam")
    fixed, bad = enforce("Aslam ka udhaar wapas aaya, Surf Excel khatam hai.", allow)
    assert fixed == "Aslam کا ادھار واپس آیا, Surf Excel ختم ہے."
    assert bad == []


def test_unknown_latin_words_are_reported():
    fixed, bad = enforce("اسلم ka paisa jaldi", shop_allowlist("Aslam"))
    assert bad == ["paisa", "jaldi"] and "کا" in fixed


def test_english_words_and_months_stay_english():
    fixed, bad = enforce("driver کا stock 4 December تک cash میں", set())
    assert bad == [] and fixed == "driver کا stock 4 December تک cash میں"


@pytest.mark.parametrize(
    "raw,spoken",
    [
        ("03001234567", "zero three zero zero, one two three four five six seven"),
        ("+923001234567", "plus nine two, three zero zero, one two three four five six seven"),
        ("0345-1234567", "zero three four five, one two three four five six seven"),
    ],
)
def test_phone_digit_by_digit(raw, spoken):
    assert spell_phone(raw) == spoken
    assert speakable(f"نمبر {raw} ہے") == f"نمبر {spoken} ہے"


def test_amounts_still_read_as_amounts():
    assert speakable("Rs 1500000") == "fifteen lakh rupees"
    assert speakable("650 روپے") == "six hundred fifty روپے"


async def test_terminal_tools_enforce_contract():
    c = ctx()
    await call(c, "propose_payment", customer_id="c_kamran", amount=200)
    await call(
        c, "finish_turn", readback_roman="Kamran ne 200 diye. Theek hai?", readback_urdu="Kamran ne 200 rupay wapas diye. Theek hai?"
    )
    # known Roman-Urdu words were rewritten by code, the name stays in English letters
    assert c.terminal["readback_ur_script"] == "Kamran نے 200 روپے واپس دیے. ٹھیک ہے?"
    c2 = ctx()
    await call(c2, "stock_status")
    with pytest.raises(ToolError, match="Urdu script"):
        await call(c2, "answer_owner", answer_roman="Coke khatam", answer_urdu="Coca Cola bilkul khalaas")
