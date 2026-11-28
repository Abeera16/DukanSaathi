"""Hands-free wake word, owner settings, and "ask your shop" answers."""

from __future__ import annotations

import pytest

from tests.fixture_shop import CLIENT_TIME
from tests.test_munshi_agent import _client_with_shop, harness, msg, tool  # noqa: F401  (harness is a fixture)
from tests.test_munshi_tools import call, ctx
from tools.registry import ToolError
from tools.urdu_text import find_wake_word


@pytest.mark.parametrize(
    "heard,wake,found,rest",
    [
        ("dost aj kia kia stock mein khatam hai", "dost", True, "aj kia kia stock mein khatam hai"),
        ("Dost, Aslam ne 300 diye", "dost", True, "Aslam ne 300 diye"),
        ("دوست، آج کیا ختم ہے", "dost", True, "آج کیا ختم ہے"),
        ("acha dost Kamran ne 500 diye", "dost", True, "Kamran ne 500 diye"),
        ("Kamran ne 500 diye", "dost", False, "Kamran ne 500 diye"),
        ("Munshi ji, Dalda nahi tha", "munshi ji", True, "Dalda nahi tha"),
        ("dost", "dost", True, ""),
    ],
)
def test_find_wake_word(heard, wake, found, rest):
    assert find_wake_word(heard, wake) == (found, rest)


async def test_stock_status_numbers():
    out = await call(ctx(), "stock_status")
    d = out["data"]
    assert {r["item_id"] for r in d["out_of_stock"]} == {"i_surf_l", "i_lipton_s", "i_lipton_l", "i_tapal", "i_anday", "i_bread", "i_coke"}
    low = d["running_low_first"]
    assert low[0]["item_id"] == "i_cheeni" and low[0]["stock_qty"] == 36 and low[0]["days_of_cover"] == 54.0
    assert d["data_days"] == 21


async def test_sales_and_udhaar_summaries():
    s = (await call(ctx(), "sales_summary", period="yesterday"))["data"]
    assert s["cash_sales_rs"] == 1120 and s["cash_sales_count"] == 1
    u = (await call(ctx(), "udhaar_summary"))["data"]
    assert u["total_outstanding_rs"] == 1260  # 700 (Aslam driver) + 560 (Kamran)
    assert u["overdue"][0]["customer_id"] == "c_aslam_driver" and u["overdue"][0]["days_overdue"] == 3


async def test_answer_owner_rejects_numbers_not_from_tools():
    c = ctx()
    await call(c, "stock_status")
    await call(c, "answer_owner", answer_roman="Coke aur Bread khatam hain. Cheeni 54 din ki hai.", answer_urdu="کوک ختم ہے۔")
    assert c.terminal["type"] == "answer"
    c2 = ctx()
    await call(c2, "stock_status")
    with pytest.raises(ToolError, match="99"):
        await call(c2, "answer_owner", answer_roman="Cheeni 99 kilo bachi hai.", answer_urdu="چینی")


def test_listen_mode_ignores_and_wakes(harness):  # noqa: F811
    app, store, fake = harness([])
    c, h = _client_with_shop(app, store)
    r = c.post("/v1/munshi/turn", headers=h, json={"text": "bhai do Coke dena", "mode": "listen"}).json()
    assert r["type"] == "ignored" and fake.messages.calls == []  # background talk never reaches Claude
    r = c.post("/v1/munshi/turn", headers=h, json={"text": "Dost", "mode": "listen"}).json()
    assert r["type"] == "wake" and r["reply_ur"] and fake.messages.calls == []
    c.__exit__(None, None, None)


def test_listen_mode_question_answered(harness):  # noqa: F811
    script = [
        msg(tool("stock_status")),
        msg(
            tool(
                "answer_owner",
                answer_roman="Coke, Bread aur Anday khatam hain. Cheeni 54 din ki bachi hai.",
                answer_urdu="کوک، بریڈ اور انڈے ختم ہیں۔",
            )
        ),
    ]
    app, store, fake = harness(script)
    c, h = _client_with_shop(app, store)
    r = c.post(
        "/v1/munshi/turn", headers=h, json={"text": "dost aj kia kia stock mein khatam hai", "mode": "listen", "client_time": CLIENT_TIME}
    ).json()
    assert r["type"] == "answer", r
    assert r["answer_ur"].startswith("Coke")
    first_user = " ".join(b["text"] for b in fake.messages.calls[0]["messages"][0]["content"])
    assert 'Owner said: "aj kia kia stock mein khatam hai"' in first_user  # wake word stripped
    c.__exit__(None, None, None)


def test_awake_skips_wake_word(harness):  # noqa: F811
    script = [msg(tool("ask_owner", question_roman="Kitne ka?", question_urdu="کتنے کا؟"))]
    app, store, fake = harness(script)
    c, h = _client_with_shop(app, store)
    r = c.post("/v1/munshi/turn", headers=h, json={"text": "Kamran ne udhaar liya", "mode": "listen", "awake": True}).json()
    assert r["type"] == "question"
    c.__exit__(None, None, None)


def test_change_wake_word(client, shop):
    assert client.get("/v1/shop", headers=shop["headers"]).json()["wake_word"] == "dost"
    r = client.patch("/v1/shop", headers=shop["headers"], json={"wake_word": "  Munshi   ji "})
    assert r.status_code == 200 and r.json()["wake_word"] == "Munshi ji"
    assert client.patch("/v1/shop", headers=shop["headers"], json={"wake_word": "a b c d"}).status_code == 422
    assert client.patch("/v1/shop", headers=shop["headers"], json={"wake_word": "dost123"}).status_code == 422


def test_spoken_haan_confirms_without_model(harness):  # noqa: F811
    script = [
        msg(
            tool("propose_payment", customer_id="c_kamran", amount=200),
            tool("finish_turn", readback_roman="Kamran ne 200 diye. Theek hai?", readback_urdu="کامران نے 200 دیے۔ ٹھیک ہے؟"),
        )
    ]
    app, store, fake = harness(script)
    c, h = _client_with_shop(app, store)
    r1 = c.post("/v1/munshi/turn", headers=h, json={"text": "Kamran ne 200 diye"}).json()
    assert r1["type"] == "proposal"
    r2 = c.post(
        "/v1/munshi/turn", headers=h, json={"text": "Haan ji", "session_id": r1["session_id"], "mode": "listen", "awake": True}
    ).json()
    assert r2["type"] == "confirm" and r2["proposals"][0]["record"]["amount"] == 200
    assert len(fake.messages.calls) == 1  # the "haan" never went to the model
    c.__exit__(None, None, None)


def test_wake_word_in_mixed_script():
    # ElevenLabs sometimes writes the first letter in Urdu and the rest in English.
    assert find_wake_word("دost Aslam driver نے 650 دیے", "dost") == (True, "Aslam driver نے 650 دیے")
    assert find_wake_word("دost آج کیا ختم ہے؟", "dost")[0] is True


async def test_answer_may_use_sizes_from_item_names():
    c = ctx()
    await call(c, "stock_status")
    await call(
        c, "answer_owner", answer_roman="Lipton 190g aur Coca Cola 1.5L khatam hain.", answer_urdu="Lipton 190g اور Coca Cola 1.5L ختم ہیں۔"
    )
    assert c.terminal["type"] == "answer"
