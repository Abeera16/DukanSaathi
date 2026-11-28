import json
from datetime import date

import pytest

from tests.fixture_shop import CUSTOMERS, ITEMS, RECORDS, SUPPLIERS, ms
from tools.munshi_tools import MunshiContext, munshi_toolset, normalize_pk_mobile
from tools.registry import ToolError

TOOLS = munshi_toolset(lean=False)  # includes the helper tools so they stay tested


def ctx(**kw) -> MunshiContext:
    return MunshiContext(
        shop_id="s",
        shop={"languages": ["roman_ur"], "config": {"max_promise_days": 120}},
        today=date(2026, 11, 28),
        now_ms=ms(0),
        items={d["id"]: dict(d) for d in ITEMS},
        customers={d["id"]: dict(d) for d in CUSTOMERS},
        suppliers={d["id"]: dict(d) for d in SUPPLIERS},
        records=list(RECORDS),
        **kw,
    )


async def call(c, name, **args):
    return await TOOLS.get(name).call(c, args)


async def test_find_customer_flags_two_aslams():
    out = await call(ctx(), "find_customer", query="اسلم")
    ids = [m["customer_id"] for m in out["data"]["matches"][:2]]
    assert set(ids) == {"c_aslam_doodh", "c_aslam_driver"}
    assert out["data"]["ambiguous"] is True
    driver = next(m for m in out["data"]["matches"] if m["customer_id"] == "c_aslam_driver")
    assert driver["balance_rs"] == 700.0
    assert out["evidence_id"].startswith("ev_find_customer_")


async def test_find_customer_with_descriptor_prefers_nickname():
    out = await call(ctx(), "find_customer", query="Aslam driver")
    assert out["data"]["matches"][0]["customer_id"] == "c_aslam_driver"


async def test_find_item_size_hint():
    c = ctx()
    big = await call(c, "find_item", query="lipton", size_hint="large")
    assert big["data"]["matches"][0]["item_id"] == "i_lipton_l"
    small = await call(c, "find_item", query="لپٹن", size_hint="small")
    assert small["data"]["matches"][0]["item_id"] == "i_lipton_s"
    sugar = await call(c, "find_item", query="sugar")
    assert sugar["data"]["matches"][0]["item_id"] == "i_cheeni"
    assert sugar["data"]["matches"][0]["stock_qty"] == 36


async def test_price_cart_is_exact():
    out = await call(ctx(), "price_cart", lines=[{"item_id": "i_cheeni", "qty": 2.5}, {"item_id": "i_anday", "qty": 0.5}])
    assert out["data"]["total"] == 580.0  # 2.5*160 + 0.5*360
    out = await call(ctx(), "price_cart", lines=[{"item_id": "i_cheeni", "qty": 2}], override_total=300)
    assert out["data"]["total"] == 300.0 and out["data"]["difference_from_catalog"] == -20.0


async def test_unknown_ids_are_errors_not_guesses():
    with pytest.raises(ToolError):
        await call(ctx(), "price_cart", lines=[{"item_id": "i_made_up", "qty": 1}])
    with pytest.raises(ToolError):
        await call(ctx(), "propose_payment", customer_id="c_ghost", amount=100)


async def test_propose_udhaar_with_promise_and_new_customer():
    c = ctx()
    out = await call(c, "propose_udhaar", customer_id="c_aslam_driver", amount=650, promise_date="2026-12-04")
    rec = c.proposals[-1]["record"]
    assert rec["type"] == "udhaar" and rec["amount"] == 650 and rec["promise_date"] == "2026-12-04"
    assert "Jumma 4 December" in c.proposals[-1]["display"]["lines_ur"]
    assert out["data"]["promise_date"] == "2026-12-04"

    c2 = ctx()
    await call(c2, "propose_udhaar", new_customer={"name": "Rafiq", "phone": "0345 1234567"}, lines=[{"item_id": "i_doodh", "qty": 2}])
    kinds = [p["kind"] for p in c2.proposals]
    assert kinds == ["customer", "record"]
    cust, rec = c2.proposals[0]["customer"], c2.proposals[1]["record"]
    assert cust["phone"] == "+923451234567" and rec["customer_id"] == cust["id"] and rec["amount"] == 560.0
    with pytest.raises(ToolError):
        await call(ctx(), "propose_udhaar", customer_id="c_kamran", amount=100, promise_date="2026-11-01")


async def test_propose_payment_shows_balance_after():
    c = ctx()
    out = await call(c, "propose_payment", customer_id="c_aslam_driver", amount=300)
    assert out["data"]["balance_before"] == 700.0 and out["data"]["balance_after"] == 400.0
    assert "Baqi: Rs 400" in c.proposals[0]["display"]["lines_ur"]


async def test_stock_in_unit_cost_from_total():
    c = ctx()
    await call(c, "propose_stock_in", supplier_id="s_imran", lines=[{"item_id": "i_doodh", "qty": 12}], total_cost=3120)
    rec = c.proposals[0]["record"]
    assert rec["items"][0]["unit_cost"] == 260.0 and rec["amount"] == 3120.0


async def test_get_stock_cover():
    out = await call(ctx(), "get_stock", item_id="i_cheeni")
    d = out["data"]
    assert d["stock_qty"] == 36
    assert d["days_of_cover"] is not None and d["days_of_cover"] > 0
    assert out["confidence"] == "ok"


async def test_parse_amount_and_dates_tools():
    assert (await call(ctx(), "parse_amount", text="saadhe chhe sau"))["data"]["value"] == 650.0
    with pytest.raises(ToolError):
        await call(ctx(), "parse_amount", text="bohat saara")
    r = await call(ctx(), "resolve_date", weekday="friday")
    assert r["data"]["iso_date"] == "2026-12-04"


def test_phone_normalisation():
    assert normalize_pk_mobile("0300-1234567") == "+923001234567"
    assert normalize_pk_mobile("+92 300 1234567") == "+923001234567"
    assert normalize_pk_mobile("00923001234567") == "+923001234567"
    assert normalize_pk_mobile("۰۳۰۰۱۲۳۴۵۶۷") == "+923001234567"
    with pytest.raises(ToolError):
        normalize_pk_mobile("12345")


async def test_finish_turn_blocks_invented_numbers():
    c = ctx()
    await call(c, "propose_payment", customer_id="c_kamran", amount=200)
    await call(c, "finish_turn", readback_roman="Kamran ne 200 diye, baqi 360. Theek hai?", readback_urdu="کامران نے 200 دیے۔ ٹھیک ہے؟")
    assert c.terminal["readback_ur"].startswith("Kamran ne 200")
    c2 = ctx()
    await call(c2, "propose_payment", customer_id="c_kamran", amount=200)
    with pytest.raises(ToolError, match="Rs 200"):  # first: the model is told the right numbers
        await call(c2, "finish_turn", readback_roman="Kamran ne 250 diye. Theek hai?", readback_urdu="ٹھیک ہے؟")
    await call(c2, "finish_turn", readback_roman="Kamran ne 250 diye. Theek hai?", readback_urdu="ٹھیک ہے؟")
    assert c2.terminal["readback_replaced"] is True and "250" not in c2.terminal["readback_ur"]


async def test_spoken_amount_and_day_inside_proposal():
    c = ctx()
    out = await call(c, "propose_udhaar", customer_id="c_aslam_driver", amount_spoken="saadhe chhe sau", promise={"weekday": "friday"})
    assert out["data"]["amount"] == 650 and out["data"]["promise_date"] == "2026-12-04"
    out = await call(c, "propose_payment", customer_id="c_kamran", amount_spoken="sawa do sau")
    assert out["data"]["balance_after"] == 335.0
    with pytest.raises(ToolError, match="could not read"):
        await call(ctx(), "propose_payment", customer_id="c_kamran", amount_spoken="bohat saare")


async def test_ask_owner_limit():
    c = ctx(followups_used=3)
    with pytest.raises(ToolError):
        await call(c, "ask_owner", question_roman="Kaun sa?", question_urdu="کون سا؟")


def test_schemas_are_plain_json_schema():
    for s in TOOLS.schemas():
        text = json.dumps(s)
        assert "$ref" not in text and "$defs" not in text
        assert s["input_schema"]["type"] == "object"


async def test_readback_cannot_claim_a_day_that_was_not_recorded():
    c = ctx()
    await call(c, "propose_udhaar", customer_id="c_aslam_driver", amount=650)  # no promise date
    with pytest.raises(ToolError):
        await call(c, "finish_turn", readback_roman="Aslam driver 650, Jumme ko dega. Theek hai?", readback_urdu="اسلم 650، جمعے کو۔")
    c2 = ctx()
    await call(c2, "propose_udhaar", customer_id="c_aslam_driver", amount=650, promise={"weekday": "friday"})
    await call(
        c2, "finish_turn", readback_roman="Aslam driver 650, Jumma 4 December. Theek hai?", readback_urdu="اسلم 650، جمعہ 4 December۔"
    )
    assert c2.terminal["readback_ur"].startswith("Aslam driver 650")
