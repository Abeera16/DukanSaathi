"""seed/push_to_app.py: the 6-week demo shop loaded through the real API (signup + sync push)
gives the same analytics as the JSON file, so the planted situations survive the real path."""

from __future__ import annotations

import json
import sys
from datetime import date, datetime
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "seed"))
sys.path.insert(0, str(ROOT / "eval"))

from generate_shop import generate  # noqa: E402
from push_to_app import build_payload, push  # noqa: E402

from app import store as advisor_store  # noqa: E402
from tools.analytics import PKT, ShopData, call_tool  # noqa: E402

AS_OF = datetime(2026, 11, 27, 23, 30, tzinfo=PKT)


@pytest.fixture(scope="module")
def raw():
    return generate(date(2026, 11, 27), weeks=6, seed=42)


def test_demo_shop_round_trips_through_the_api(client, raw, monkeypatch):
    monkeypatch.delenv("ANTHROPIC_API_KEY", raising=False)
    payload = build_payload(json.loads(json.dumps(raw)))
    assert not payload["stock_short"]
    out = push(client, payload, log=lambda *_: None)
    assert out["rejected"] == {"entities": [], "records": []}

    remote = advisor_store.get_store().load_shop(out["shop_id"], as_of=AS_OF)
    local = ShopData(json.loads(json.dumps(raw)), as_of=AS_OF)
    assert remote.profile["name"] == "Madina General Store"
    # server-derived stock (records + opening stock) equals the generator's stock
    assert remote.items["stock_qty"].to_dict() == pytest.approx(local.items["stock_qty"].to_dict())
    assert int(remote.items.at["itm_cheeni_1kg", "pack_size"]) == 25  # kept for order rounding

    for name, args in (("stock_cover", {"item_id": "itm_cheeni_1kg"}), ("lost_demand_report", {"days": 7}),
                       ("sales_summary", {"range": "week"}), ("margin_changes", {"days": 30}),
                       ("reorder_suggestions", {"supplier_id": "sup_shakeel"}), ("trend_shifts", {"level": "category"})):
        assert call_tool(remote, name, args)["data"] == call_tool(local, name, args)["data"], name

    from run_agent_discovery_eval import tools_only

    found = tools_only(remote)
    assert all(found.values()), found  # all 7 planted situations, read from the app's own store
