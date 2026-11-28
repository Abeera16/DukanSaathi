"""Unit tests for every analytics tool on the tiny fixture shop (see conftest.py for the numbers)."""

from __future__ import annotations

import pytest

from tools.analytics import TOOLS, ShopData, call_tool
from tools.analytics.sales import _bh

from .conftest import AS_OF, make_shop


def data(shop, name, **args):
    res = call_tool(shop, name, args)
    assert "error" not in res, res
    assert "error" not in res["data"], res["data"]
    assert res["evidence_id"].startswith(f"ev_{name}_")
    return res["data"], res["confidence"]


def test_views(shop):
    assert shop.last_day.isoformat() == "2026-11-21"
    assert shop.data_days == 21


def test_sales_summary_week(shop):
    d, conf = data(shop, "sales_summary", range="week")
    cur = d["current"]
    # days 15..21 (index 14..20): 7 × 200 cash + udhaar 400 (day 15)
    assert cur["revenue_rs"] == 1800
    assert cur["transactions"] == 8
    assert cur["cash_rs"] == 1400 and cur["udhaar_rs"] == 400
    assert cur["avg_basket_rs"] == 225
    # previous week index 7..13: 7 × 200 + udhaar 300 (day 8)
    assert d["previous"]["revenue_rs"] == 1700
    assert conf == "ok"


def test_item_velocity_constant_item(shop):
    d, conf = data(shop, "item_velocity", item_id="A")
    assert d["item"]["forecast_per_day"] == pytest.approx(2.0, abs=0.35)
    assert d["item"]["sigma_per_day"] == 0
    assert d["item"]["units_last_7d"] == 14
    assert conf == "ok"


def test_item_velocity_resolves_alias(shop):
    d, _ = data(shop, "item_velocity", item_id="a wala")
    assert d["item"]["item_id"] == "A"


def test_stock_cover(shop):
    d, _ = data(shop, "stock_cover", item_id="A")
    it = d["item"]
    assert it["cover_days"] == pytest.approx(5.0, abs=0.9)
    assert it["supplier_id"] == "S"
    assert it["days_to_next_visit"] == 1  # visits every 7 days, last on day index 14 (Nov 15) -> Nov 22
    assert it["next_supplier_visit"] == "2026-11-22"
    assert it["stockout_prob"] == 0


def test_lost_demand(shop):
    d, _ = data(shop, "lost_demand_report", days=7)
    a = next(r for r in d["items"] if r["item_id"] == "A")
    assert a["asks"] == 3
    assert a["typical_units_per_sale"] == 2
    assert a["est_lost_sales_rs"] == 3 * 2 * 100
    p = next(r for r in d["items"] if not r["in_catalog"])
    assert p["item_text"] == "Pampers" and p["est_lost_sales_rs"] is None


def test_slow_movers(shop):
    d, _ = data(shop, "slow_movers")
    ids = {r["item_id"]: r for r in d["items"]}
    assert set(ids) == {"B", "C"}
    assert ids["B"]["days_since_sale"] == 18 and ids["B"]["typical_gap_days"] == 2
    assert ids["B"]["stock_value_rs"] == 200
    assert ids["C"]["stock_value_rs"] == 60


def test_margin_changes(shop):
    d, _ = data(shop, "margin_changes", days=30)
    (a,) = d["items"]
    assert a["item_id"] == "A" and a["old_cost"] == 80 and a["new_cost"] == 88
    assert a["price_unchanged"] is True
    assert a["cost_change_pct"] == 10.0
    assert a["weekly_margin_loss_rs"] == pytest.approx(8 * 14, rel=0.2)


def test_udhaar_profiles_fifo(shop):
    x, conf = data(shop, "customer_profile", customer_id="X")
    assert x["balance_rs"] == 400 and x["days_overdue"] == 1
    assert x["on_time_rate"] == 0.5 and x["median_delay_days"] == 1.0
    assert conf == "low"  # only 2 closed entries
    y, _ = data(shop, "customer_profile", customer_id="Y")
    assert y["balance_rs"] == 0 and y["delays_last_5"] == [3]
    # shop-wide on-time rate = 1/3 → prior; X: (1 + 4/3) / (2 + 4)
    assert x["recovery_prob"] == pytest.approx((1 + 4 / 3) / 6, abs=1e-3)


def test_due_and_overdue(shop):
    d, _ = data(shop, "get_due_and_overdue")
    (x,) = d["customers"]
    assert x["customer_id"] == "X" and x["days_overdue"] == 1 and x["balance_rs"] == 400
    assert x["reminders_since_due"] == 1
    assert x["hours_since_last_reminder"] == 12.0


def test_udhaar_overview(shop):
    d, _ = data(shop, "udhaar_overview")
    assert d["total_outstanding_rs"] == 400
    assert [r["customer_id"] for r in d["overdue"]] == ["X"]
    assert d["recovered_this_week_rs"] == 0  # last payment was Nov 11
    assert d["new_udhaar_this_week_rs"] == 400


def test_customer_history_and_reminders(shop):
    h, _ = data(shop, "customer_history", customer_id="Xavier")
    assert [e["kind"] for e in h["timeline"]] == ["udhaar", "payment", "udhaar", "payment", "udhaar"]
    r, _ = data(shop, "reminder_log", customer_id="X")
    assert r["count"] == 1


def test_supplier_profile_and_reorder(shop):
    p, _ = data(shop, "supplier_profile", supplier_id="S")
    assert p["median_visit_gap_days"] == 7 and p["visits"] == 3
    r, _ = data(shop, "reorder_suggestions", supplier_id="S")
    (line,) = r["lines"]
    assert line["item_id"] == "A" and line["qty"] % 14 == 0  # rounded to observed pack size
    assert line["qty"] >= 14


def test_trend_shifts_needs_five_weeks(shop):
    d, conf = data(shop, "trend_shifts", level="category")
    assert conf == "low" and d["items"] == []


def test_peak_hours(shop):
    d, _ = data(shop, "peak_hours")
    assert 18 in d["peaks"]


def test_low_confidence_with_little_data():
    raw = make_shop()
    raw["records"] = [r for r in raw["records"] if r["created_at"] >= "2026-11-17"]
    s = ShopData(raw, as_of=AS_OF)
    assert s.data_days == 5
    assert call_tool(s, "item_velocity", {"item_id": "A"})["confidence"] == "low"
    assert call_tool(s, "stock_cover", {})["confidence"] == "low"


def test_every_tool_survives_empty_shop(empty_shop):
    for name, spec in TOOLS.items():
        req = spec["schema"]["required"]
        args = {k: "missing" for k in req}
        res = call_tool(empty_shop, name, args)
        assert "evidence_id" in res or "error" in res, name
        assert not str(res.get("error", "")).startswith(f"{name} failed"), res


def test_evidence_ids_are_deterministic(shop):
    a = call_tool(shop, "slow_movers", {})
    b = call_tool(ShopData(make_shop(), as_of=AS_OF), "slow_movers", {})
    assert a["evidence_id"] == b["evidence_id"]
    assert a["evidence_id"] != call_tool(shop, "sales_summary", {"range": "week"})["evidence_id"]


def test_unknown_args_rejected(shop):
    assert "error" in call_tool(shop, "slow_movers", {"foo": 1})


def test_benjamini_hochberg():
    import numpy as np
    q = _bh(np.array([0.01, 0.04, 0.03, 0.5]))
    assert list(np.round(q, 4)) == [0.04, 0.0533, 0.0533, 0.5]
