"""Uswa's advisor routes mounted in Esha's app/main.py: shop-token auth, shared store, error envelope.

No model is called: API keys are removed from the environment, so agent jobs stop at
"missing_api_key" before any request (and before any cost).
"""

from __future__ import annotations

import pytest
from fastapi.testclient import TestClient

from app import store as advisor_store
from app.main import create_app
from tests.fixture_shop import load_into, ms

AS_OF = "2026-11-28T22:00:00+05:00"


@pytest.fixture(autouse=True)
def no_claude_key(monkeypatch):
    for var in ("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN", "JOBS_OIDC_AUDIENCE"):
        monkeypatch.delenv(var, raising=False)


@pytest.fixture
def loaded(client, store, shop):
    client.portal.call(load_into, store, shop["id"])
    return shop


def test_advisor_routes_need_the_shop_token(client):
    for path in ("/v1/actions", "/v1/insights/dashboard", "/v1/agent_runs", "/v1/briefing/today"):
        r = client.get(path, headers={"X-Shop-Id": "demo_shop"})  # the dev-only header is not accepted here
        assert r.status_code == 401 and r.json()["error"]["code"] == "unauthorized", path


def test_dashboard_reads_the_synced_shop(client, loaded):
    r = client.get("/v1/insights/dashboard", params={"as_of": AS_OF}, headers=loaded["headers"])
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["shop"]["name"] == "Test Kiryana"
    assert body["sections"]["sales"]["data"]["current"]["revenue_rs"] > 0  # epoch-ms records parsed


def test_synced_sales_count_and_reversed_ones_do_not(client, loaded):
    h = loaded["headers"]

    def push(*records):
        r = client.post("/v1/sync/push", headers=h, json={"records": list(records)})
        assert r.json()["accepted"] == [x["id"] for x in records], r.text

    def week_rs() -> float:
        r = client.get("/v1/insights/dashboard", params={"as_of": AS_OF, "range": "week"}, headers=h)
        return r.json()["sections"]["sales"]["data"]["current"]["revenue_rs"]

    # app records carry item lines but no amount, and may omit the unit price (catalog price is used)
    push({"id": "adv_base", "type": "sale", "items": [{"item_id": "i_cheeni", "qty": 1, "unit_price": 160}],
          "payment_mode": "cash", "created_at": ms(0, 10)})
    before = week_rs()
    push({"id": "adv_sale", "type": "sale", "items": [{"item_id": "i_cheeni", "qty": 2, "unit_price": 160}],
          "payment_mode": "cash", "created_at": ms(0, 20)})
    assert week_rs() == pytest.approx(before + 320)
    push({"id": "adv_rev", "type": "reversal", "reverses_id": "adv_sale", "created_at": ms(0, 21)})
    assert week_rs() == pytest.approx(before)


def test_cards_round_trip_and_executed_reminder_is_logged(client, store, loaded):
    sid = loaded["id"]
    card = {"id": "card_w1", "agent": "wasooli", "type": "collect", "status": "verified", "decision": "remind_now",
            "created_at": "2026-11-28T07:30:00+05:00", "title_ur": "Yaad dihani", "target": {"customer_id": "c_x"},
            "action": {"kind": "whatsapp", "payload": {"text": "Salam", "tone": "soft"}}}
    advisor_store.get_store().save_cards(sid, [card])  # what the agent jobs do, through the shared store
    listed = client.get("/v1/actions", headers=loaded["headers"]).json()["actions"]
    assert [c["id"] for c in listed] == ["card_w1"]

    r = client.post("/v1/actions/card_w1/status", headers=loaded["headers"], json={"status": "executed"})
    assert r.status_code == 200 and r.json()["action"]["status"] == "executed"
    log = client.portal.call(store.list, sid, "reminder_log")
    assert any(e.get("card_id") == "card_w1" and e["customer_id"] == "c_x" for e in log)

    r = client.post("/v1/actions/nope/status", headers=loaded["headers"], json={"status": "executed"})
    assert r.status_code == 404 and r.json()["error"]["code"] == "not_found"  # plan §14 envelope


def test_agent_runs_show_advisor_and_munshi_traces(client, store, loaded):
    sid = loaded["id"]
    advisor_store.get_store().save_agent_run(sid, {
        "run_id": "run_adv", "agent": "mashwara", "started_at": "2026-11-27T23:30:00+05:00",
        "steps": [{"tool": "stock_cover", "args": {"ids": [["nested"]]}}], "extra": {"evidence": {"ev_1": 1}}})
    client.portal.call(store.put, sid, "agent_runs", "run_munshi",
                       {"id": "run_munshi", "agent": "munshi", "steps_json": '[{"tool": "record_sale"}]'})

    adv = client.get("/v1/agent_runs/run_adv", headers=loaded["headers"]).json()
    assert adv["steps"][0]["args"]["ids"] == [["nested"]] and adv["extra"] == {"evidence": {"ev_1": 1}}
    mun = client.get("/v1/agent_runs/run_munshi", headers=loaded["headers"]).json()
    assert mun["steps"] == [{"tool": "record_sale"}]
    runs = client.get("/v1/agent_runs", headers=loaded["headers"]).json()["runs"]
    assert {r["id"] for r in runs} == {"run_adv", "run_munshi"} and all("extra" not in r for r in runs)
    assert client.get("/v1/agent_runs/missing", headers=loaded["headers"]).status_code == 404


def test_run_now_is_limited_to_the_owners_shop(client, loaded):
    r = client.post("/v1/jobs/nightly", headers=loaded["headers"],
                    json={"shop_ids": ["someone_else"], "as_of": AS_OF, "stage_b": False})
    assert r.status_code == 200, r.text
    results = r.json()["results"]
    assert [x["shop_id"] for x in results] == [loaded["id"]]
    runs = results[0]["runs"]
    assert runs and all(x["tokens"]["input"] == 0 for x in runs)  # no model was called
    assert any("missing_api_key" in (x["error"] or "") for x in runs)
    assert results[0]["briefing"] is None  # no cards + failed runs: no "all is well" briefing


def test_scheduler_needs_oidc_in_production(settings, store):
    settings.environment = "prod"
    with TestClient(create_app(settings=settings, store=store)) as c:
        r = c.post("/v1/jobs/nightly", json={})
        assert r.status_code == 401 and r.json()["error"]["code"] == "unauthenticated"


def test_shop_cache_reads_only_new_documents(client, store, loaded, monkeypatch):
    sid, h = loaded["id"], loaded["headers"]
    returned: list[int] = []
    real_list = store.list

    async def counting_list(shop_id, coll, since_ms=None):
        docs = await real_list(shop_id, coll, since_ms)
        returned.append(len(docs))
        return docs

    monkeypatch.setattr(store, "list", counting_list)
    bridge = advisor_store.get_store()
    first = bridge.load_shop(sid)
    full_reads = sum(returned)
    assert full_reads >= len(first.raw["records"]) > 0

    returned.clear()
    again = bridge.load_shop(sid)
    assert sum(returned) <= 5  # nothing changed: at most the boundary document of each collection
    assert len(again.raw["records"]) == len(first.raw["records"])

    sale = {"id": "cache_sale", "type": "sale", "items": [{"item_id": "i_cheeni", "qty": 1, "unit_price": 160}],
            "payment_mode": "cash", "created_at": ms(0, 19)}
    assert client.post("/v1/sync/push", headers=h, json={"records": [sale]}).json()["accepted"] == ["cache_sale"]
    returned.clear()
    after = bridge.load_shop(sid)
    assert any(r["id"] == "cache_sale" for r in after.raw["records"])
    assert sum(returned) <= 8 < full_reads  # the new record, touched items, boundary docs: not the whole shop
