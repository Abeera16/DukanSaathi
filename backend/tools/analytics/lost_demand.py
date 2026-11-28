"""Lost demand ("nahi tha") report (plan §8).

Estimated lost sales = asks × typical units per sale of that item (median qty from
the shop's own sales lines, default 1) × selling price. Items not in the catalog are
reported as "new item to consider" with no invented price.
"""

from __future__ import annotations

import re
from datetime import timedelta

import numpy as np

from .common import r2, result, rs
from .data import ShopData


def _norm(text: str | None) -> str:
    return re.sub(r"\s+", " ", (text or "").strip().lower())


def typical_units_per_sale(shop: ShopData, item_id: str) -> float:
    q = shop.sales_lines.loc[shop.sales_lines["item_id"] == item_id, "qty"]
    return float(np.median(q)) if len(q) else 1.0


def lost_demand_report(shop: ShopData, days: int = 7) -> dict:
    args = {"days": days}
    start, end = shop.window(days)
    prev_start = start - timedelta(days=days)
    lost = shop.lost
    cur = lost[(lost["day"] >= start) & (lost["day"] <= end)]
    prev = lost[(lost["day"] >= prev_start) & (lost["day"] < start)]

    def key(row) -> str:
        iid = row["lost_item_id"]
        if isinstance(iid, str) and iid in shop.items.index:
            return iid
        resolved = shop.resolve_item(row["lost_item_text"], exact=True)
        return resolved or f"text:{_norm(row['lost_item_text'])}"

    def counts(df) -> dict[str, int]:
        out: dict[str, int] = {}
        for _, r in df.iterrows():
            k = key(r)
            out[k] = out.get(k, 0) + int(r["lost_count"])
        return out

    now_c, prev_c = counts(cur), counts(prev)
    rows = []
    for k, asks in now_c.items():
        if k.startswith("text:"):
            texts = cur.loc[cur["lost_item_text"].map(_norm) == k[5:], "lost_item_text"]
            rows.append({"item_id": None, "item_text": texts.iloc[0] if len(texts) else k[5:],
                         "in_catalog": False, "asks": asks, "asks_prev_period": prev_c.get(k, 0),
                         "est_lost_sales_rs": None, "est_lost_margin_rs": None,
                         "note": "new item to consider (not in catalog, no price)"})
            continue
        it = shop.items.loc[k]
        units = typical_units_per_sale(shop, k)
        price = float(it.get("sale_price") or 0)
        cost = it.get("last_cost")
        margin = price - float(cost) if cost is not None and cost == cost else None
        rows.append({
            "item_id": k, "item_text": it.get("name"), "in_catalog": True, "asks": asks,
            "asks_prev_period": prev_c.get(k, 0), "stock_now": r2(float(it.get("stock_qty") or 0)),
            "typical_units_per_sale": r2(units), "sale_price": rs(price),
            "est_lost_sales_rs": rs(asks * units * price),
            "est_lost_margin_rs": rs(asks * units * margin) if margin is not None else None,
        })
    rows.sort(key=lambda r: (r["est_lost_sales_rs"] is not None, r["est_lost_sales_rs"] or 0, r["asks"]),
              reverse=True)
    data = {"period": {"from": start, "to": end, "days": days}, "total_asks": int(sum(now_c.values())),
            "items": rows}
    conf = "ok" if shop.data_days >= days else "low"
    return result(shop, "lost_demand_report", args, data, conf)
