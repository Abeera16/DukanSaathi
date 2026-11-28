"""Agent machinery tests with a scripted fake Claude client (no API keys, no network).

What is real here: the tool loop, analytics tools on the generated demo shop, card building,
Jaanch Stage A, retries, Wasooli guardrails, briefing, storage and the API routes.
What is faked: the model's choices (scripted below). Stage B (second Claude model) is disabled except in its own tests.
"""

from __future__ import annotations

import json
import sys
from datetime import date, datetime
from pathlib import Path
from types import SimpleNamespace as NS

import pytest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "seed"))

from generate_shop import generate  # noqa: E402

from agents import jaanch  # noqa: E402
from agents.briefing import build_briefing, rank  # noqa: E402
from agents.cards import ActionCard, Evidence  # noqa: E402
from agents.mashwara import run_mashwara  # noqa: E402
from agents.wasooli import in_quiet_hours, run_wasooli  # noqa: E402
from app.store import LocalStore  # noqa: E402
from tools.analytics import PKT, ShopData  # noqa: E402

END = date(2026, 11, 27)
AS_OF = datetime(2026, 11, 27, 23, 30, tzinfo=PKT)


@pytest.fixture(scope="module")
def raw_shop() -> dict:
    return generate(END, weeks=6, seed=42)


@pytest.fixture
def demo(raw_shop) -> ShopData:
    return ShopData(json.loads(json.dumps(raw_shop)), as_of=AS_OF)


# ---------------------------------------------------------------- fake Claude
class FakeClaude:
    """Each script step is fn(last_tool_results: dict[name -> parsed json]) -> list of (tool_name, input),
    or a str for a final text answer."""

    def __init__(self, script):
        self.script = list(script)
        self.calls = 0
        self.requests: list[dict] = []
        self.messages = NS(create=self._create)
        self.beta = NS(messages=NS(create=self._create))
        self._names: dict[str, str] = {}

    def _create(self, **req):
        self.requests.append(req)
        last = req["messages"][-1]
        results = {}
        if isinstance(last["content"], list):
            for r in last["content"]:
                if r.get("type") == "tool_result":
                    results[self._names[r["tool_use_id"]]] = json.loads(r["content"])
        step = self.script.pop(0)
        out = step(results)
        usage = NS(input_tokens=100, output_tokens=50, cache_read_input_tokens=0)
        if isinstance(out, str):
            return NS(stop_reason="end_turn", content=[NS(type="text", text=out)], usage=usage)
        blocks = []
        for name, inp in out:
            self.calls += 1
            tid = f"tu_{self.calls}"
            self._names[tid] = name
            blocks.append(NS(type="tool_use", id=tid, name=name, input=inp))
        return NS(stop_reason="tool_use", content=blocks, usage=usage)


def _row(res: dict, item_id: str) -> dict:
    return next(r for r in res["data"]["items"] if r["item_id"] == item_id)


# ---------------------------------------------------------------- Jaanch Stage A
def _card(text_title, text_body, ev_id, impact=None):
    return ActionCard(agent="mashwara", type="restock", title_ur=text_title, body_ur=text_body, impact_rs=impact,
                      urgency="today", evidence=[Evidence(evidence_id=ev_id, tool="t", summary="s")])


def test_stage_a_passes_supported_and_rounded_numbers():
    ev = {"ev_1": {"data": {"cover_days": 1.75, "lost_sales_rs": 1553, "item": "Pepsi 1.5L", "next": "2026-11-30"}}}
    card = _card("Cheeni 2 din ki bachi hai", "Pepsi 1.5L. 30 November tak Rs 1,550 ka nuqsaan.", "ev_1", 1553)
    assert jaanch.stage_a(card, ev)["verdict"] == "pass"


def test_stage_a_catches_invented_numbers_and_impact():
    ev = {"ev_1": {"data": {"cover_days": 1.75, "lost_sales_rs": 1553}}}
    bad = _card("Cheeni 2 din ki bachi hai", "Dhai hazaar ka nuqsaan hoga", "ev_1", 9999)
    v = jaanch.stage_a(bad, ev)
    assert v["verdict"] == "fail"
    assert any("2500" in r for r in v["reasons"]) and any("impact_rs" in r for r in v["reasons"])
    assert jaanch.stage_a(_card("ok", "ok", "ev_missing"), ev)["verdict"] == "fail"


@pytest.mark.parametrize("text,expected", [
    ("Aslam ne saadhe chhe sau ka saman liya", [650]), ("dhai hazaar", [2500]), ("pandra sau", [1500]),
    ("sawa do sau", [225]), ("dedh lakh", [150000]), ("do hazaar paanch sau", [2500]),
    ("۲۵ کلو", [25]), ("Rs 5,310", [5310]), ("mangwa do bhai", []),
])
def test_urdu_number_words(text, expected):
    assert jaanch.extract_numbers(text) == expected


def test_stage_b_skipped_without_key(monkeypatch):
    monkeypatch.delenv("ANTHROPIC_API_KEY", raising=False)
    monkeypatch.delenv("ANTHROPIC_AUTH_TOKEN", raising=False)
    ev = {"ev_1": {"data": {"x": 2}}}
    v = jaanch.check(_card("2 din", "ok", "ev_1"), ev, use_stage_b=True)
    assert v["verdict"] == "pass" and v.get("stage_b_skipped")


# ---------------------------------------------------------------- Mashwara
def test_mashwara_submit_check_retry(demo):
    def step1(_):
        return [("stock_cover", {"top_n_risk": 5}), ("margin_changes", {})]

    def step2(res):
        sc, mc = res["stock_cover"], res["margin_changes"]
        ch = _row(sc, "itm_cheeni_1kg")
        surf = mc["data"]["items"][0]
        return [("submit_cards", {"cards": [
            {"type": "restock", "title_ur": "Cheeni 2 din ki bachi hai",
             "body_ur": f"Haji Rasheed {ch['days_to_next_visit']} din baad aayenge. Abhi mangwa lein.",
             "impact_rs": ch["lost_sales_rs"], "urgency": "today",
             "evidence": [{"evidence_id": sc["evidence_id"], "summary": "cheeni cover"}],
             "target": {"item_id": "itm_cheeni_1kg", "supplier_id": "sup_haji"},
             "action": {"kind": "open_whatsapp", "message_text": "Haji sahib, cheeni jaldi bhej dein."}},
            {"type": "price_review", "title_ur": "Surf ki qeemat dekhein",
             "body_ur": "Surf ka rate 12% barh gaya.",  # invented number -> must fail
             "impact_rs": surf["weekly_margin_loss_rs"], "urgency": "this_week",
             "evidence": [{"evidence_id": mc["evidence_id"], "summary": "surf cost up"}],
             "target": {"item_id": "itm_surf_excel_1kg"},
             "action": {"kind": "update_price", "new_price": surf["price_to_keep_old_margin_pct"]}},
        ]})]

    def step3(res):
        out = res["submit_cards"]
        assert [r["status"] for r in out["results"]] == ["passed", "failed"]
        assert out["done"] is False and "12" in out["results"][1]["reasons"][0]
        return [("submit_cards", {"cards": [
            {"type": "price_review", "title_ur": "Surf ki qeemat dekhein",
             "body_ur": "Surf Excel 1kg ka cost 7% barh gaya, rate wohi hai.",
             "impact_rs": SURF["weekly_margin_loss_rs"], "urgency": "this_week",
             "evidence": [{"evidence_id": SURF["eid"], "summary": "surf cost up"}],
             "target": {"item_id": "itm_surf_excel_1kg"},
             "action": {"kind": "update_price", "new_price": SURF["price_to_keep_old_margin_pct"]}}]})]

    def step4(res):
        assert res["submit_cards"]["done"] is True
        return "done"

    SURF: dict = {}

    def capture(res):
        out = step2(res)
        SURF.update(res["margin_changes"]["data"]["items"][0], eid=res["margin_changes"]["evidence_id"])
        return out

    fake = FakeClaude([step1, capture, step3, step4])
    cards, run = run_mashwara(demo, use_stage_b=False, client=fake)
    assert run.error is None, run.error
    assert len(cards) == 2 and all(c.status == "verified" for c in cards)
    restock = next(c for c in cards if c.type == "restock")
    assert restock.action.kind == "open_whatsapp"
    assert restock.action.payload["phone"] == "+923005551201"  # from the shop, not the model
    assert restock.action.payload["url"].startswith("https://wa.me/923005551201?text=")
    assert restock.evidence[0].values["item_id"] == "itm_cheeni_1kg"
    price = next(c for c in cards if c.type == "price_review")
    assert price.action.payload["new_price"] == 696
    assert sum(v["verdict"] == "fail" for v in run.verdicts) == 1
    # every agent runs on Haiku 5.5 at low effort; Sonnet only as fallback
    assert fake.requests[0]["model"] == "claude-haiku-5-5"
    assert fake.requests[0]["output_config"] == {"effort": "low"}
    assert "tool_choice" not in fake.requests[0] and run.fallback_used is None


def test_mashwara_rejects_unknown_ids_and_unsupported_price(demo):
    def step1(_):
        return [("slow_movers", {})]

    def step2(res):
        sm = res["slow_movers"]
        return [("submit_cards", {"cards": [
            {"type": "slow_mover", "title_ur": "Purana maal", "body_ur": "x", "impact_rs": None, "urgency": "later",
             "evidence": [{"evidence_id": "ev_made_up", "summary": "?"}], "target": {"item_id": "itm_tang_500g"},
             "action": {"kind": "none"}},
            {"type": "price_review", "title_ur": "Rate", "body_ur": "x", "impact_rs": None, "urgency": "later",
             "evidence": [{"evidence_id": sm["evidence_id"], "summary": "?"}], "target": {"item_id": "nope"},
             "action": {"kind": "none"}}]})]

    def step3(res):
        reasons = [r["reasons"][0] for r in res["submit_cards"]["results"]]
        assert "was not returned" in reasons[0] and "does not exist" in reasons[1]
        return "giving up"

    cards, run = run_mashwara(demo, use_stage_b=False, client=FakeClaude([step1, step2, step3]))
    assert cards == []


# ---------------------------------------------------------------- Wasooli
def test_wasooli_decisions_and_guardrails(demo):
    def step1(_):
        return [("get_due_and_overdue", {})]

    def step2(res):
        due = {c["customer_id"]: c for c in res["get_due_and_overdue"]["data"]["customers"]}
        eid = res["get_due_and_overdue"]["evidence_id"]
        b, r, a = due["c_1"], due["c_2"], due["c_17"]
        return [
            ("decide", {"customer_id": "c_1", "decision": "remind_now", "tone": "firm",
                        "title_ur": "Bashir sahib ko yaad dilayein",
                        "body_ur": f"{b['days_overdue']} din se Rs {b['balance_rs']:,} baqi hain.",
                        "message_text": f"Bashir sahib, assalam o alaikum. Rs {b['balance_rs']:,} ka hisaab "
                                        f"{b['promise_date'][8:]} tareekh ko tha. Jab mauqa mile de dein. Shukriya.",
                        "evidence_ids": [eid]}),
            ("decide", {"customer_id": "c_2", "decision": "wait", "tone": "none", "title_ur": "Rafiq bhai: intezar",
                        "body_ur": f"Rafiq hamesha {2} din baad dete hain.", "evidence_ids": [eid]}),
            ("decide", {"customer_id": "c_17", "decision": "remind_now", "tone": "soft",
                        "title_ur": "Akram ko yaad dilayein", "body_ur": f"Rs {a['balance_rs']:,} baqi.",
                        "message_text": f"Akram bhai, Rs {a['balance_rs']:,} baqi hain.", "evidence_ids": [eid]}),
        ]

    def step3(res):
        return [("finish", {})]

    cards, run = run_wasooli(demo, use_stage_b=False, client=FakeClaude([step1, step2, step3]))
    assert run.error is None, run.error
    dec = run.extra["decisions"]
    assert dec["c_1"]["decision"] == "remind_now"
    assert dec["c_2"]["decision"] == "wait"
    # Akram got a reminder ~12h ago -> code overrides remind_now to wait (48h rule)
    assert dec["c_17"]["decision"] == "wait" and "hours ago" in dec["c_17"]["overridden_because"]
    bashir = next(c for c in cards if c.target.customer_id == "c_1")
    assert bashir.action.kind == "open_whatsapp" and bashir.action.payload["send_after"] == "09:00"  # 23:30 = quiet
    assert bashir.impact_rs and bashir.impact_rs < 6175  # balance × recovery prob
    assert any(e.tool == "collection_impact" for e in bashir.evidence)
    assert run.model == "claude-haiku-5-5"


def test_quiet_hours():
    q = {"start": "21:00", "end": "09:00"}
    assert in_quiet_hours(datetime(2026, 11, 27, 23, 0, tzinfo=PKT), q)
    assert in_quiet_hours(datetime(2026, 11, 27, 7, 30, tzinfo=PKT), q)
    assert not in_quiet_hours(datetime(2026, 11, 27, 12, 0, tzinfo=PKT), q)


# ---------------------------------------------------------------- briefing, jobs, API
def test_briefing_ranks_and_keeps_numbers_honest(demo):
    ev = [Evidence(evidence_id="e", tool="t", summary="s", values={"x": 1})]
    cards = [ActionCard(agent="mashwara", type="trend", title_ur=f"Kaam {i}", body_ur="Theek hai.", impact_rs=imp,
                        urgency=u, evidence=ev, status="verified")
             for i, (imp, u) in enumerate([(1000, "later"), (500, "today"), (2000, "this_week"), (100, "today")])]
    top = rank(cards)
    assert [c["impact_rs"] for c in top] == [2000, 500, 1000, 100]  # 1200, 500, 300, 100
    b = build_briefing(demo, cards)
    assert b["date"] == "2026-11-28" and len(b["cards"]) == 3
    assert b["script_ur"].startswith("Assalam o alaikum!") and "Kal ki sale" in b["script_ur"]
    assert "Pehla: Kaam 2" in b["script_ur"]


def test_nightly_job_and_api(tmp_path, raw_shop, monkeypatch):
    seed = tmp_path / "shop.json"
    seed.write_text(json.dumps(raw_shop))
    store = LocalStore(root=tmp_path / "data", seed_path=seed)

    def step1(_):
        return [("lost_demand_report", {"days": 7})]

    def step2(res):
        ld = res["lost_demand_report"]
        d = ld["data"]["items"][0]
        return [("submit_cards", {"cards": [{
            "type": "lost_demand", "title_ur": "Dalda maangi ja rahi hai",
            "body_ur": f"Is hafte {d['asks']} log Dalda 1kg maang ke gaye. Haji Rasheed se mangwa lein.",
            "impact_rs": d["est_lost_sales_rs"], "urgency": "today",
            "evidence": [{"evidence_id": ld["evidence_id"], "summary": "dalda asks"}],
            "target": {"item_id": "itm_dalda_1kg", "supplier_id": "sup_haji"},
            "action": {"kind": "open_whatsapp", "message_text": "Haji sahib, Dalda 1kg bhej dein."}}]})]

    from agents import jobs

    out = jobs.run_nightly("demo_shop", as_of=AS_OF, use_stage_b=False, store=store, tts=None,
                           client=FakeClaude([step1, step2, lambda r: "ok"]))
    assert out["runs"][0]["cards"] == 1 and out["runs"][0]["error"] is None
    b = out["briefing"]
    assert b["date"] == "2026-11-28" and "Pehla: Dalda maangi ja rahi hai." in b["script_ur"]

    import app.store as store_mod
    from fastapi.testclient import TestClient

    from fastapi import FastAPI

    from app.errors import ApiError, api_error_handler
    from app.uswa_routes import router

    app = FastAPI()  # the router on its own (main.py adds X-Shop-Token auth; tested in tests/munshi/)
    app.add_exception_handler(ApiError, api_error_handler)
    app.include_router(router)
    monkeypatch.setattr(store_mod, "_store", store)
    c = TestClient(app)
    h = {"X-Shop-Id": "demo_shop"}
    acts = c.get("/v1/actions", headers=h).json()["actions"]
    assert len(acts) == 1
    card_id = acts[0]["id"]
    brief = c.get("/v1/briefing/today?date=2026-11-28", headers=h).json()
    assert brief["cards"][0]["id"] == card_id
    run = c.get(f"/v1/agent_runs/{acts[0]['run_id']}", headers=h).json()
    assert run["agent"] == "mashwara" and run["steps"][0]["tool"] == "lost_demand_report"
    r = c.post(f"/v1/actions/{card_id}/status", json={"status": "executed"}, headers=h)
    assert r.status_code == 200 and r.json()["action"]["status"] == "executed"
    assert c.get("/v1/actions", headers=h).json()["actions"] == []
    assert c.post("/v1/actions/nope/status", json={"status": "shown"}, headers=h).status_code == 404


# ---------------------------------------------------------------- Jaanch Stage B (Claude, faked)
class FakeChecker:
    """behaviour(model) -> "pass" | "fail" | "refusal" | an exception to raise."""

    def __init__(self, behaviour=lambda model: "pass"):
        from agents.jaanch import Verdict
        self.calls = []

        def parse(beta, **req):
            self.calls.append({"beta": beta, **req})
            b = behaviour(req["model"])
            if isinstance(b, Exception):
                raise b
            out = None if b == "refusal" else Verdict(verdict=b, reasons=["r"], fix_hint="h")
            return NS(stop_reason="refusal" if b == "refusal" else "end_turn", parsed_output=out,
                      usage=NS(input_tokens=500, output_tokens=40))
        self.messages = NS(parse=lambda **r: parse(False, **r))
        self.beta = NS(messages=NS(parse=lambda **r: parse(True, **r)))


def _ok_card(agent):
    return ActionCard(agent=agent, type="collect" if agent == "wasooli" else "restock", title_ur="2 din",
                      body_ur="ok", urgency="today", evidence=[Evidence(evidence_id="ev_1", tool="t", summary="s")])


def test_stage_b_runs_on_haiku_low_effort():
    ev = {"ev_1": {"data": {"x": 2}}}
    f = FakeChecker()
    for agent in ("mashwara", "wasooli", "khareedari"):
        v = jaanch.check(_ok_card(agent), ev, client=f)
        assert v["verdict"] == "pass" and v["stage"] == "A+B" and v["model"] == "claude-haiku-5-5"
    assert all(c["model"] == "claude-haiku-5-5" and c["output_config"] == {"effort": "low"} and not c["beta"]
               for c in f.calls)
    assert v["tokens"] == {"input": 500, "output": 40}


def test_stage_b_falls_back_to_sonnet_low_effort():
    ev = {"ev_1": {"data": {"x": 2}}}
    f = FakeChecker(lambda m: "refusal" if m == "claude-haiku-5-5" else "pass")
    v = jaanch.check(_ok_card("mashwara"), ev, client=f)
    assert v["verdict"] == "pass" and v["model"] == "claude-sonnet-5-5" and "refusal" in v["fallback_from"]
    sonnet = f.calls[-1]
    assert sonnet["beta"] is True and sonnet["fallbacks"] == "default" and sonnet["output_config"] == {"effort": "low"}


def test_stage_b_failures_never_pass_cards():
    import anthropic
    import httpx
    ev = {"ev_1": {"data": {"x": 2}}}
    assert jaanch.check(_ok_card("mashwara"), ev, client=FakeChecker(lambda m: "fail"))["verdict"] == "fail"
    assert jaanch.check(_ok_card("mashwara"), ev, client=FakeChecker(lambda m: "refusal"))["verdict"] == "fail"
    err = anthropic.APIConnectionError(request=httpx.Request("POST", "https://api.anthropic.com"))
    v = jaanch.check(_ok_card("mashwara"), ev, client=FakeChecker(lambda m: err))
    assert v["verdict"] == "fail" and v["infra_error"]


def test_runtime_falls_back_to_sonnet_on_refusal(demo):
    from agents.runtime import ToolOutcome, run_agent
    reqs = []

    def create(**req):
        reqs.append(req)
        usage = NS(input_tokens=10, output_tokens=5, cache_read_input_tokens=0)
        if req["model"] == "claude-haiku-5-5":
            return NS(stop_reason="refusal", stop_details=NS(category="test"), content=[], usage=usage)
        return NS(stop_reason="tool_use", usage=usage,
                  content=[NS(type="tool_use", id="t1", name="finish", input={})])
    client = NS(messages=NS(create=create), beta=NS(messages=NS(create=create)))
    run = run_agent(agent="x", system="s", tools=[], user_input="u", client=client,
                    handlers={"finish": lambda i: ToolOutcome({"ok": True}, stop=True)})
    assert run.error is None and "refusal" in run.fallback_used
    assert [r["model"] for r in reqs] == ["claude-haiku-5-5", "claude-sonnet-5-5"]
    assert reqs[1]["output_config"] == {"effort": "low"} and reqs[1]["fallbacks"] == "default"


# ---------------------------------------------------------------- Khareedari
def test_khareedari_finds_tomorrows_distributor(demo):
    from agents.khareedari import suppliers_due
    assert suppliers_due(demo) == ["sup_shakeel"]           # next visit 28 Nov = tomorrow
    assert "sup_haji" in suppliers_due(demo, lookahead_days=3)


def test_khareedari_order_rules(demo):
    from agents.khareedari import run_khareedari

    def step1(_):
        return [("reorder_suggestions", {"supplier_id": "sup_shakeel"})]

    def step2(res):
        rs_ = res["reorder_suggestions"]
        lines = rs_["data"]["lines"]
        a, b = lines[0], lines[1]
        STATE.update(rs=rs_)
        return [("submit_order", {  # inflated quantity + unknown item -> rejected
            "supplier_id": "sup_shakeel", "title_ur": "Kal Shakeel aayenge", "body_ur": "Order tayyar.",
            "lines": [{"item_id": a["item_id"], "qty": a["qty"] * 2}, {"item_id": "itm_cheeni_1kg", "qty": 25}],
            "message_text": "Shakeel bhai, order bhej dein.", "evidence_ids": [rs_["evidence_id"]]})]

    def step3(res):
        out = res["submit_order"]
        assert out["status"] == "failed" and "at most the suggested" in out["reasons"][0]
        lines = STATE["rs"]["data"]["lines"][:3]
        msg = "Shakeel bhai, assalam o alaikum. Kal ke liye:\n" + "\n".join(
            f"{l['name']}: {l['qty']:g}" for l in lines) + "\nShukriya."
        return [("submit_order", {
            "supplier_id": "sup_shakeel", "title_ur": "Kal Shakeel aayenge: order tayyar",
            "body_ur": f"{lines[0]['name']} kam ho raha hai.",
            "lines": [{"item_id": l["item_id"], "qty": l["qty"]} for l in lines],
            "message_text": msg, "evidence_ids": [STATE["rs"]["evidence_id"]]})]

    STATE: dict = {}
    fake = FakeClaude([step1, step2, step3])
    cards, run = run_khareedari(demo, use_stage_b=False, client=fake)
    assert run.error is None, run.error
    (card,) = cards
    assert card.agent == "khareedari" and card.type == "order" and card.urgency == "today"
    p = card.action.payload
    assert p["phone"] == "+923335551203" and p["url"].startswith("https://wa.me/923335551203?text=")
    assert len(p["order_lines"]) == 3 and p["order_total_rs"] > 0
    assert any(e.tool == "order_summary" for e in card.evidence)
    assert sum(v["verdict"] == "fail" for v in run.verdicts) == 1
    assert fake.requests[0]["model"] == "claude-haiku-5-5"


def test_khareedari_rejects_partial_packs(demo):
    from agents.khareedari import Ordering
    from tools.analytics import EvidenceStore
    o = Ordering(demo, EvidenceStore(), ["sup_shakeel"], use_stage_b=False, checker=None)
    line = o.suggest["sup_shakeel"]["data"]["lines"][0]
    with pytest.raises(ValueError, match="whole packs"):
        o._lines("sup_shakeel", [{"item_id": line["item_id"], "qty": line["pack_size"] / 2}])


def test_khareedari_nothing_due(demo):
    from agents.khareedari import run_khareedari
    cards, run = run_khareedari(demo, lookahead_days=0, client=FakeClaude([]))
    assert cards == [] and run.final_text == "no distributor expected tomorrow"


# ---------------------------------------------------------------- impact rules, category target, wait checks
def test_impact_is_set_by_code_and_category_target(demo):
    from agents.mashwara import Submission
    from tools.analytics import EvidenceStore, call_tool
    store = EvidenceStore()
    sc = call_tool(demo, "stock_cover", {"top_n_risk": 5}, store)
    tr = call_tool(demo, "trend_shifts", {"level": "category"}, store)
    sm = call_tool(demo, "slow_movers", {}, store)
    sub = Submission(demo, store, {}, use_stage_b=False)
    ev = lambda r: [{"evidence_id": r["evidence_id"], "summary": "s"}]  # noqa: E731
    restock = sub.build({"type": "restock", "title_ur": "t", "body_ur": "b", "impact_rs": 99999, "urgency": "today",
                         "evidence": ev(sc), "target": {"item_id": "itm_cheeni_1kg"}, "action": {"kind": "none"}})
    assert restock.impact_rs == _row(sc, "itm_cheeni_1kg")["lost_sales_rs"]  # model's 99999 ignored
    trend = sub.build({"type": "trend", "title_ur": "t", "body_ur": "b", "urgency": "this_week", "evidence": ev(tr),
                       "target": {"category": "cold_drinks"}, "action": {"kind": "none"}})
    cold = next(r for r in tr["data"]["significant"] if r["key"] == "cold_drinks")
    assert trend.impact_rs == abs(cold["revenue_change_rs"]) and trend.evidence[0].values["category"] == "cold_drinks"
    slow = sub.build({"type": "slow_mover", "title_ur": "t", "body_ur": "b", "urgency": "later", "evidence": ev(sm),
                      "target": {"item_id": "itm_tang_500g"}, "action": {"kind": "none"}})
    assert slow.impact_rs is None  # money tied up is not ranked as a loss
    with pytest.raises(ValueError, match="category"):
        sub.build({"type": "trend", "title_ur": "t", "body_ur": "b", "urgency": "later", "evidence": ev(tr),
                   "target": {"category": "thanda"}, "action": {"kind": "none"}})


def test_wait_cards_skip_the_second_model(demo, monkeypatch):
    from agents import wasooli as w
    from tools.analytics import EvidenceStore
    calls = []
    monkeypatch.setattr(w.jaanch, "check", lambda c, ev, use_stage_b=True: calls.append((c.decision, use_stage_b))
                        or {"verdict": "pass", "reasons": [], "stage": "A", "model": None})
    col = w.Collection(demo, EvidenceStore(), use_stage_b=True, checker=None)
    eid = next(iter(col.store.items))
    for cid, dec in (("c_2", "wait"), ("c_1", "remind_now")):
        col.decide({"customer_id": cid, "decision": dec, "tone": "soft", "title_ur": "t", "body_ur": "b",
                    "message_text": "Assalam o alaikum", "evidence_ids": [eid]})
    assert calls == [("wait", False), ("remind_now", True)]
