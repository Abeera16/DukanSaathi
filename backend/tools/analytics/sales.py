"""Sales summary, slow movers, margin squeeze, trend shifts and peak hours (plan §8)."""

from __future__ import annotations

from datetime import timedelta

import numpy as np
import pandas as pd
from scipy import stats

from .common import history_confidence, r2, result, rs
from .data import ShopData
from .forecast import daily_units, forecast_daily

RANGES = {"today": 1, "yesterday": 1, "week": 7, "month": 30}


def _period(shop: ShopData, rng: str):
    n = RANGES[rng]
    end = shop.last_day - timedelta(days=1) if rng == "yesterday" else shop.last_day
    start = end - timedelta(days=n - 1)
    return start, end, n


def _summ(shop: ShopData, start, end) -> dict:
    sr = shop.sales_records
    s = sr[(sr["day"] >= start) & (sr["day"] <= end)]
    lines = shop.sales_lines
    ln = lines[(lines["day"] >= start) & (lines["day"] <= end)]
    revenue = float(s["amount"].sum())
    n = int(len(s))
    top = (ln.groupby("item_id")["value"].sum().sort_values(ascending=False).head(5))
    return {
        "from": start, "to": end, "revenue_rs": rs(revenue), "transactions": n,
        "avg_basket_rs": rs(revenue / n) if n else 0,
        "cash_rs": rs(s.loc[s["type"] == "sale", "amount"].sum()),
        "udhaar_rs": rs(s.loc[s["type"] == "udhaar", "amount"].sum()),
        "units": r2(float(ln["qty"].sum())),
        "top_items": [{"item_id": i, "name": shop.item_name(i), "revenue_rs": rs(v)} for i, v in top.items()],
    }


def sales_summary(shop: ShopData, range: str = "week", compare: bool = True) -> dict:  # noqa: A002
    """Revenue, transactions, avg basket for a period, with change vs the previous period."""
    args = {"range": range, "compare": compare}
    if range not in RANGES:
        return result(shop, "sales_summary", args, {"error": f"range must be one of {list(RANGES)}"}, "low")
    start, end, n = _period(shop, range)
    data = {"range": range, "current": _summ(shop, start, end)}
    if compare:
        prev = _summ(shop, start - timedelta(days=n), start - timedelta(days=1))
        data["previous"] = prev
        cur_rev, prev_rev = data["current"]["revenue_rs"], prev["revenue_rs"]
        data["revenue_change_pct"] = r2(100 * (cur_rev - prev_rev) / prev_rev, 1) if prev_rev else None
    conf = "ok" if shop.data_days >= (2 * n if compare else n) else "low"
    return result(shop, "sales_summary", args, data, conf)


def slow_movers(shop: ShopData) -> dict:
    """Items whose days since last sale exceed 3× their own median gap between sales."""
    args: dict = {}
    lines = shop.sales_lines
    rows = []
    for iid, it in shop.items.iterrows():
        stock = float(it.get("stock_qty") or 0)
        if stock <= 0:
            continue
        days = sorted(set(lines.loc[lines["item_id"] == iid, "day"]))
        cost = it.get("last_cost")
        cost = float(cost) if cost is not None and not pd.isna(cost) else float(it.get("sale_price") or 0)
        if days:
            gaps = [(b - a).days for a, b in zip(days, days[1:])]
            typical = float(np.median(gaps)) if gaps else None
            since = (shop.last_day - days[-1]).days
            if typical is None:
                flag = since >= 21
            else:
                flag = since > 3 * max(typical, 1)
            last_sale = days[-1]
        else:
            typical, last_sale = None, None
            since = shop.data_days
            flag = shop.data_days >= 21
        if flag:
            rows.append({"item_id": iid, "name": it.get("name"), "days_since_sale": since,
                         "last_sale": last_sale, "typical_gap_days": typical, "stock": r2(stock),
                         "stock_value_rs": rs(stock * cost)})
    rows.sort(key=lambda r: r["stock_value_rs"] or 0, reverse=True)
    data = {"items": rows, "total_value_tied_rs": rs(sum(r["stock_value_rs"] or 0 for r in rows))}
    return result(shop, "slow_movers", args, data, "ok" if shop.data_days >= 21 else "low")


def margin_changes(shop: ShopData, days: int = 30) -> dict:
    """Cost went up at the distributor but the selling price stayed the same."""
    args = {"days": days}
    sl = shop.stock_in_lines.dropna(subset=["unit_cost"]).sort_values("ts")
    since = shop.last_day - timedelta(days=days - 1)
    rows = []
    for iid, g in sl.groupby("item_id"):
        costs = g[["day", "unit_cost"]].drop_duplicates("unit_cost", keep="first")
        recent = g[g["day"] >= since]
        if recent.empty or len(costs) < 2:
            continue
        new_cost = float(g["unit_cost"].iloc[-1])
        older = g[g["unit_cost"] != new_cost]
        if older.empty:
            continue
        old_cost = float(older["unit_cost"].iloc[-1])
        changed_on = g.loc[(g["unit_cost"] == new_cost) & (g["ts"] > older["ts"].iloc[-1]), "day"].min()
        if changed_on is None or changed_on < since or new_cost <= old_cost:
            continue
        it = shop.items.loc[iid] if iid in shop.items.index else None
        if it is None:
            continue
        price = float(it.get("sale_price") or 0)
        # selling price unchanged? compare price charged before vs after the cost change
        lines = shop.sales_lines[shop.sales_lines["item_id"] == iid]
        before = lines.loc[lines["day"] < changed_on, "unit_price"]
        after = lines.loc[lines["day"] >= changed_on, "unit_price"]
        p_before = float(before.median()) if len(before) else price
        p_after = float(after.median()) if len(after) else price
        price_unchanged = abs(p_after - p_before) < 0.5
        weekly_units = forecast_daily(shop, iid) * 7
        loss = (new_cost - old_cost) * weekly_units if price_unchanged else 0.0
        rows.append({
            "item_id": iid, "name": it.get("name"), "old_cost": r2(old_cost), "new_cost": r2(new_cost),
            "cost_change_pct": r2(100 * (new_cost - old_cost) / old_cost, 1), "changed_on": changed_on,
            "sale_price": rs(price), "price_unchanged": price_unchanged,
            "old_margin_rs": r2(p_before - old_cost), "new_margin_rs": r2(p_after - new_cost),
            "forecast_weekly_units": r2(weekly_units, 1), "weekly_margin_loss_rs": rs(loss),
            "price_to_keep_old_margin_pct": rs(new_cost * p_before / old_cost) if old_cost else None,
        })
    rows.sort(key=lambda r: r["weekly_margin_loss_rs"] or 0, reverse=True)
    return result(shop, "margin_changes", args, {"items": rows}, history_confidence(shop))


def _bh(pvals: np.ndarray) -> np.ndarray:
    """Benjamini–Hochberg q-values."""
    n = len(pvals)
    if n == 0:
        return pvals
    order = np.argsort(pvals)
    ranked = pvals[order] * n / (np.arange(n) + 1)
    q = np.minimum.accumulate(ranked[::-1])[::-1]
    out = np.empty(n)
    out[order] = np.clip(q, 0, 1)
    return out


def trend_shifts(shop: ShopData, level: str = "category", fdr: float = 0.10) -> dict:
    """This week vs the trailing 4-week mean; z-score with Benjamini–Hochberg across items/categories."""
    args = {"level": level}
    if level not in ("item", "category"):
        return result(shop, "trend_shifts", args, {"error": "level must be item or category"}, "low")
    mat = daily_units(shop)
    if shop.data_days < 35:
        return result(shop, "trend_shifts", args, {"items": [], "note": "need 5 weeks of data"}, "low")
    idx = pd.to_datetime(list(mat.index))
    week_no = ((pd.Timestamp(shop.last_day) - idx).days // 7).to_numpy()  # 0 = this week
    m = mat.copy()
    m.index = week_no
    weekly = m[(week_no <= 4)].groupby(level=0).sum()  # rows 0..4
    if level == "category":
        cats = shop.items["category"].reindex(weekly.columns).fillna("other")
        weekly = weekly.T.groupby(cats.values).sum().T
    prices = shop.items["sale_price"].astype(float)
    rows = []
    for key in weekly.columns:
        this = float(weekly.loc[0, key]) if 0 in weekly.index else 0.0
        base = weekly.loc[[w for w in (1, 2, 3, 4) if w in weekly.index], key].astype(float)
        mean = float(base.mean())
        if mean <= 0:
            continue
        sd = max(float(base.std(ddof=1)), float(np.sqrt(mean)))  # Poisson floor for small counts
        z = (this - mean) / sd
        p = float(2 * (1 - stats.norm.cdf(abs(z))))
        if level == "category":
            members = shop.items.index[shop.items["category"] == key]
            avg_price = float(prices.reindex(members).mean()) if len(members) else 0.0
            name = key
        else:
            avg_price = float(prices.get(key, 0))
            name = shop.item_name(key)
        ident = {"category": key} if level == "category" else {"item_id": key}
        rows.append({"key": key, **ident, "name": name, "this_week": r2(this), "baseline_weekly_mean": r2(mean),
                     "change_pct": r2(100 * (this - mean) / mean, 1), "z": r2(z), "p_value": p,
                     "revenue_change_rs": rs((this - mean) * avg_price)})
    if rows:
        q = _bh(np.array([r["p_value"] for r in rows]))
        for r, qv in zip(rows, q):
            r["q_value"] = r2(float(qv), 4)
            r["p_value"] = r2(r["p_value"], 4)
            r["significant"] = bool(qv < fdr)
    sig = sorted([r for r in rows if r["significant"]], key=lambda r: abs(r["z"]), reverse=True)
    data = {"level": level, "fdr": fdr, "week": {"from": shop.last_day - timedelta(days=6), "to": shop.last_day},
            "significant": sig, "n_tested": len(rows)}
    return result(shop, "trend_shifts", args, data, "ok")


def peak_hours(shop: ShopData) -> dict:
    """Hourly share of sales over 4 weeks; peaks = hours above mean + 1 sd of the shop's own profile."""
    args: dict = {}
    start, end = shop.window(28)
    sr = shop.sales_records
    s = sr[(sr["day"] >= start) & (sr["day"] <= end)]
    if s.empty:
        return result(shop, "peak_hours", args, {"hours": [], "peaks": []}, "low")
    by = s.groupby(s["ts"].dt.hour)["amount"].sum()
    share = by / by.sum()
    thr = float(share.mean() + share.std(ddof=0))
    hours = [{"hour": int(h), "share_pct": r2(100 * float(v), 1)} for h, v in share.items()]
    peaks = [int(h) for h, v in share.items() if v > thr]
    first = s.groupby("day")["ts"].min()
    opening = first.dt.hour * 60 + first.dt.minute
    med = int(np.median(opening))
    data = {"hours": hours, "peaks": peaks, "typical_opening_time": f"{med // 60:02d}:{med % 60:02d}"}
    return result(shop, "peak_hours", args, data, "ok" if shop.data_days >= 14 else "low")
