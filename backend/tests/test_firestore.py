"""FirestoreStore, load_from_firestore and seed/load_to_firestore against an in-memory fake.

Checks that the Firestore layout of plan §13.2 round-trips: a shop loaded into "Firestore"
gives the same analytics as the local JSON, and cards/briefings/runs/reminders persist.
"""

from __future__ import annotations

import json
import sys
from datetime import date, datetime
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "seed"))

from generate_shop import generate  # noqa: E402
from load_to_firestore import load  # noqa: E402

from app.datastore import FirestoreStore  # noqa: E402
from tools.analytics import PKT, ShopData, call_tool  # noqa: E402

from .fake_firestore import FakeFirestore  # noqa: E402

AS_OF = datetime(2026, 11, 27, 23, 30, tzinfo=PKT)


@pytest.fixture(scope="module")
def raw_shop() -> dict:
    return generate(date(2026, 11, 27), weeks=6, seed=42)


@pytest.fixture
def fs(raw_shop):
    db = FakeFirestore()
    load(db, json.loads(json.dumps(raw_shop)), log=lambda *_: None)
    return db, FirestoreStore(client=db)


def test_loader_writes_plan_layout(fs, raw_shop):
    db, _ = fs
    shop = db.collection("shops").document("demo_shop")
    assert shop.get().to_dict()["profile"]["name"] == "Madina General Store"
    for name in ("items", "customers", "suppliers", "records", "reminder_log"):
        assert len(list(shop.collection(name).stream())) == len(raw_shop[name]), name
    rec = raw_shop["records"][0]
    assert shop.collection("records").document(rec["id"]).get().to_dict() == rec  # doc id = record id


def test_firestore_shop_matches_local_json(fs, raw_shop):
    _, store = fs
    remote = store.load_shop("demo_shop", as_of=AS_OF)
    local = ShopData(json.loads(json.dumps(raw_shop)), as_of=AS_OF)
    assert remote.profile["config"]["max_reminders"] == 3
    assert (remote.data_days, remote.last_day) == (local.data_days, local.last_day)
    for name, args in (("udhaar_overview", {}), ("sales_summary", {"range": "week"}),
                       ("stock_cover", {"item_id": "itm_cheeni_1kg"}), ("lost_demand_report", {"days": 7})):
        assert call_tool(remote, name, args)["data"] == call_tool(local, name, args)["data"], name
    assert store.list_shop_ids() == ["demo_shop"]


def test_firestore_store_round_trips_agent_outputs(fs):
    _, store = fs
    card = {"id": "card_1", "agent": "mashwara", "status": "verified", "created_at": "2026-11-27T23:40:00+05:00",
            "target": {"customer_id": "c_1"}}
    store.save_cards("demo_shop", [card, {**card, "id": "card_2", "status": "dismissed"}])
    assert [c["id"] for c in store.list_actions("demo_shop", status="verified")] == ["card_1"]
    assert store.update_action("demo_shop", "card_1", {"status": "executed"})["status"] == "executed"
    assert store.update_action("demo_shop", "missing", {"status": "executed"}) is None
    assert store.get_action("demo_shop", "card_1")["updated_at"]

    store.save_briefing("demo_shop", "2026-11-28", {"date": "2026-11-28", "script_ur": "Assalam o alaikum!"})
    assert store.get_briefing("demo_shop", "2026-11-28")["script_ur"] == "Assalam o alaikum!"
    assert store.get_briefing("demo_shop", "2026-11-29") is None

    for i, t in enumerate(["2026-11-27T18:00:00+00:00", "2026-11-27T19:00:00+00:00"]):
        store.save_agent_run("demo_shop", {"run_id": f"run_{i}", "agent": "mashwara", "started_at": t,
                                           "steps": [], "when": datetime(2026, 11, 27)})  # non-JSON value is stringified
    assert [r["run_id"] for r in store.list_agent_runs("demo_shop", limit=5)] == ["run_1", "run_0"]
    assert store.get_agent_run("demo_shop", "run_0")["when"] == "2026-11-27 00:00:00"

    before = len(list(store._shop("demo_shop").collection("reminder_log").stream()))
    store.add_reminder("demo_shop", {"customer_id": "c_1", "card_id": "card_1", "tone": "firm",
                                     "sent_at": "2026-11-28T10:00:00+05:00", "outcome": "pending"})
    shop = store.load_shop("demo_shop", as_of=datetime(2026, 11, 28, 12, 0, tzinfo=PKT))
    assert len(shop.reminders) == before + 1  # Wasooli sees the reminder the owner just sent
