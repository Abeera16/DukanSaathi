"""Stock cover, stock-out risk, supplier visit cycles and reorder quantities (plan §8).

* Supplier visit cycle = median gap between that supplier's stock_in days;
  next expected visit = last visit + median gap.
* Days of cover = stock / forecast daily demand.
* Stock-out risk until the next visit: P(demand > stock), demand ~ Normal(μ·T, σ·√T).
  Flagged when the item is in the shop's own top decile of risk AND an actual
  shortfall is expected — no fixed % threshold.
* Reorder qty = forecast over the cycle + z·σ·√cycle − stock at the visit,
  rounded up to the item's observed pack size (mode of past stock_in quantities).
  z comes from the per-shop service_level config.
"""

from __future__ import annotations

import math
from datetime import date, timedelta

import numpy as np
import pandas as pd
from scipy import stats

from .common import history_confidence, r2, result, rs
from .data import ShopData
from .forecast import forecast_days, item_model


def supplier_cycles(shop: ShopData) -> dict[str, dict]:
    if "supplier_cycles" in shop.cache:
        return shop.cache["supplier_cycles"]
    out: dict[str, dict] = {}
    sl = shop.stock_in_lines
    for sid, grp in sl.groupby("supplier_id"):
        visits = sorted(set(grp["day"]))
        gaps = [(b - a).days for a, b in zip(visits, visits[1:])]
        gap = float(np.median(gaps)) if gaps else None
        last = visits[-1]
        nxt = last + timedelta(days=round(gap)) if gap else None
        overdue = bool(nxt is not None and nxt <= shop.last_day)
        out[str(sid)] = {"visits": len(visits), "median_gap_days": gap, "last_visit": last,
                         "next_visit": nxt, "overdue": overdue,
                         "order_values": grp.groupby("record_id")["value"].sum().tolist()}
    shop.cache["supplier_cycles"] = out
    return out


def item_supplier(shop: ShopData, item_id: str) -> str | None:
    sl = shop.stock_in_lines
    g = sl[sl["item_id"] == item_id]
    if g.empty or g["supplier_id"].isna().all():
        return None
    return str(g["supplier_id"].mode().iloc[0])


def pack_size(shop: ShopData, item_id: str) -> float:
    sl = shop.stock_in_lines
    q = sl.loc[sl["item_id"] == item_id, "qty"]
    if len(q) >= 2:
        return float(q.mode().iloc[0])
    ps = shop.items.at[item_id, "pack_size"] if item_id in shop.items.index else None
    return float(ps) if ps and not pd.isna(ps) else 1.0


def days_to_next_visit(shop: ShopData, supplier_id: str | None) -> tuple[int | None, date | None]:
    """Whole days from last_day until the supplier's next visit (at least 1)."""
    cyc = supplier_cycles(shop).get(supplier_id or "")
    if not cyc or cyc["next_visit"] is None:
        return None, None
    nxt = cyc["next_visit"]
    if nxt <= shop.last_day:  # visit is overdue: assume tomorrow
        nxt = shop.last_day + timedelta(days=1)
    return (nxt - shop.last_day).days, nxt


def _risk(stock: float, mu: float, sd: float) -> tuple[float, float]:
    """(P(demand > stock), expected shortfall units) under a normal approximation."""
    if sd <= 1e-9:
        return (1.0 if mu > stock else 0.0), max(mu - stock, 0.0)
    z = (stock - mu) / sd
    p = float(1 - stats.norm.cdf(z))
    shortfall = float(sd * (stats.norm.pdf(z) - z * (1 - stats.norm.cdf(z))))
    return p, max(shortfall, 0.0)


def item_risk(shop: ShopData, item_id: str, fallback_horizon: int = 7) -> dict:
    it = shop.items.loc[item_id]
    stock = float(it.get("stock_qty") or 0)
    sup = item_supplier(shop, item_id)
    t, nxt = days_to_next_visit(shop, sup)
    horizon = t if t else fallback_horizon
    fc = forecast_days(shop, item_id, shop.last_day + timedelta(days=1), horizon)
    mu = float(sum(fc))
    sigma = item_model(shop, item_id)["sigma"]
    sd = sigma * math.sqrt(horizon)
    p, short = _risk(stock, mu, sd)
    per_day = mu / horizon if horizon else 0.0
    price = float(it.get("sale_price") or 0)
    cost = it.get("last_cost")
    cost = float(cost) if cost is not None and not pd.isna(cost) else None
    margin = price - cost if cost is not None else None
    return {
        "item_id": item_id, "name": it.get("name"), "stock": r2(stock),
        "forecast_per_day": r2(per_day), "cover_days": r2(stock / per_day) if per_day > 0 else None,
        "supplier_id": sup, "supplier": shop.supplier_label(sup),
        "next_supplier_visit": nxt, "days_to_next_visit": t,
        "demand_until_visit": r2(mu), "stockout_prob": r2(p, 3), "expected_shortfall_units": r2(short),
        "lost_sales_rs": rs(short * price), "impact_rs": rs(short * margin) if margin is not None else None,
        "sale_price": rs(price), "unit_margin_rs": r2(margin),
    }


def stock_cover(shop: ShopData, top_n_risk: int = 10, item_id: str | None = None) -> dict:
    """Per item: stock, days of cover, next supplier visit, stock-out probability and impact."""
    args = {"top_n_risk": top_n_risk, "item_id": item_id}
    if item_id:
        iid = shop.resolve_item(item_id)
        if iid is None:
            return result(shop, "stock_cover", args, {"error": f"item not found: {item_id}"}, "low")
        return result(shop, "stock_cover", args, {"item": item_risk(shop, iid)}, history_confidence(shop))

    rows = [item_risk(shop, iid) for iid in shop.items.index
            if bool(shop.items.at[iid, "is_active"]) is not False]
    probs = np.array([r["stockout_prob"] or 0 for r in rows])
    cutoff = float(np.quantile(probs, 0.9)) if len(probs) else 1.0
    for r in rows:
        r["at_risk"] = bool((r["stockout_prob"] or 0) >= cutoff and (r["expected_shortfall_units"] or 0) >= 1)
    rows.sort(key=lambda r: (-(r["stockout_prob"] or 0), -(r["lost_sales_rs"] or 0), r["item_id"]))
    data = {
        "risk_cutoff_prob": r2(cutoff, 3),
        "n_items": len(rows), "n_at_risk": sum(r["at_risk"] for r in rows),
        "items": rows[:top_n_risk],
    }
    return result(shop, "stock_cover", args, data, history_confidence(shop))


def reorder_suggestions(shop: ShopData, supplier_id: str) -> dict:
    """Quantities to order from one distributor at its next visit (pack-rounded)."""
    args = {"supplier_id": supplier_id}
    if supplier_id not in shop.suppliers.index:
        return result(shop, "reorder_suggestions", args, {"error": f"supplier not found: {supplier_id}"}, "low")
    cyc = supplier_cycles(shop).get(supplier_id)
    if not cyc or not cyc["median_gap_days"]:
        return result(shop, "reorder_suggestions", args,
                      {"error": "not enough visits from this supplier to learn its cycle"}, "low")
    t, nxt = days_to_next_visit(shop, supplier_id)
    cycle = int(round(cyc["median_gap_days"]))
    service = float(shop.config("service_level", 0.95))
    z = float(stats.norm.ppf(service))

    lost = shop.lost[shop.lost["day"] >= shop.last_day - timedelta(days=13)]
    asks = lost.groupby("lost_item_id")["lost_count"].sum().to_dict() if not lost.empty else {}

    lines = []
    for iid in shop.items.index:
        if item_supplier(shop, iid) != supplier_id:
            continue
        it = shop.items.loc[iid]
        stock = float(it.get("stock_qty") or 0)
        before = sum(forecast_days(shop, iid, shop.last_day + timedelta(days=1), max(t - 1, 0)))
        stock_at_visit = max(stock - before, 0.0)
        fc_cycle = forecast_days(shop, iid, nxt, cycle)
        demand = float(sum(fc_cycle))
        asked = float(asks.get(iid, 0))
        asked_per_day = asked / 14
        if asked_per_day * cycle > demand:  # sales were blocked by a stock-out: use asks as demand
            demand = asked_per_day * cycle
        sigma = item_model(shop, iid)["sigma"]
        need = demand + z * sigma * math.sqrt(cycle) - stock_at_visit
        if need <= 0.5:
            continue
        pack = pack_size(shop, iid)
        qty = math.ceil(need / pack) * pack
        cost = it.get("last_cost")
        cost = float(cost) if cost is not None and not pd.isna(cost) else None
        reasons = []
        if asked:
            reasons.append(f"customers asked {int(asked)} times in 14 days")
        if stock_at_visit < demand:
            reasons.append(f"stock at visit {r2(stock_at_visit, 1)} < demand over {cycle} days {r2(demand, 1)}")
        p, short = _risk(stock_at_visit, demand, sigma * math.sqrt(cycle))
        margin = float(it.get("sale_price") or 0) - (cost or 0)
        lines.append({
            "item_id": iid, "name": it.get("name"), "qty": qty, "pack_size": pack,
            "stock_now": r2(stock), "stock_at_visit": r2(stock_at_visit, 1),
            "demand_over_cycle": r2(demand, 1), "unit_cost": rs(cost),
            "line_cost_rs": rs(qty * cost) if cost else None,
            "impact_rs": rs(short * margin), "reason": "; ".join(reasons) or "top up to cover the cycle",
        })
    lines.sort(key=lambda r: (-(r["impact_rs"] or 0), r["item_id"]))  # ties: stable across stores
    data = {
        "supplier_id": supplier_id, "supplier": shop.supplier_label(supplier_id),
        "phone": shop.suppliers.at[supplier_id, "phone"], "next_visit": nxt, "days_to_next_visit": t,
        "cycle_days": cycle, "service_level": service, "lines": lines,
        "order_total_rs": rs(sum(l["line_cost_rs"] or 0 for l in lines)),
    }
    return result(shop, "reorder_suggestions", args, data, history_confidence(shop))


def supplier_profile(shop: ShopData, supplier_id: str) -> dict:
    args = {"supplier_id": supplier_id}
    if supplier_id not in shop.suppliers.index:
        return result(shop, "supplier_profile", args, {"error": f"supplier not found: {supplier_id}"}, "low")
    cyc = supplier_cycles(shop).get(supplier_id, {})
    t, nxt = days_to_next_visit(shop, supplier_id)
    items = [iid for iid in shop.items.index if item_supplier(shop, iid) == supplier_id]
    vals = cyc.get("order_values") or []
    data = {
        "supplier_id": supplier_id, "supplier": shop.supplier_label(supplier_id),
        "phone": shop.suppliers.at[supplier_id, "phone"], "visits": cyc.get("visits", 0),
        "median_visit_gap_days": cyc.get("median_gap_days"), "last_visit": cyc.get("last_visit"),
        "next_visit": nxt, "days_to_next_visit": t, "visit_overdue": cyc.get("overdue", False),
        "avg_order_rs": rs(float(np.mean(vals))) if vals else None,
        "items_supplied": [{"item_id": i, "name": shop.item_name(i)} for i in items],
    }
    conf = "ok" if cyc.get("visits", 0) >= 3 else "low"
    return result(shop, "supplier_profile", args, data, conf)
