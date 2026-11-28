"""Data access layer for the analytics tools.

A shop's records are loaded once per agent run into pandas DataFrames (a shop is a
few thousand rows, so this is cheap and avoids Firestore query limits, see plan §27).

`ShopData` takes the shop as a plain dict in the Firestore layout of plan §13.2:
    {shop_id, profile, items[], customers[], suppliers[], records[], reminder_log[], actions[]}
Loaders: `from_json` (seed output / local dev) and `load_from_firestore`.

Time handling: everything is Pakistan time (UTC+5). `as_of` is the moment the
analysis runs (or the demo date). Only records created at or before `as_of` are visible.
`last_day` is the last calendar day with sales data up to `as_of`; daily series and
"this week" windows end there, so a morning run and a late-night run agree.
"""

from __future__ import annotations

import json
from datetime import date, datetime, timedelta, timezone
from pathlib import Path
from typing import Any

import pandas as pd

PKT = timezone(timedelta(hours=5))

RECORD_COLUMNS = [
    "id", "type", "items", "amount", "payment_mode", "customer_id", "supplier_id",
    "promise_date", "lost_item_text", "lost_item_id", "lost_count", "source", "created_at",
]


def _to_pkt(series: pd.Series) -> pd.Series:
    """Timestamps arrive as ISO strings (seed data) or epoch milliseconds (the app's sync, plan §13)."""
    if len(series) and series.map(lambda v: isinstance(v, (int, float)) and not isinstance(v, bool)).all():
        return pd.to_datetime(series.astype("int64"), unit="ms", utc=True).dt.tz_convert(PKT)
    return pd.to_datetime(
        series.map(lambda v: pd.Timestamp(int(v), unit="ms", tz="UTC").isoformat()
                   if isinstance(v, (int, float)) and not isinstance(v, bool) else v),
        utc=True, format="ISO8601").dt.tz_convert(PKT)


def _effective(records: list[dict]) -> list[dict]:
    """Drop reversal records and the records they cancel (same rule as app/ledger.effective_records)."""
    reversed_ids = {r.get("reverses_id") for r in records if r.get("type") == "reversal"}
    return [r for r in records if r.get("type") != "reversal" and r.get("id") not in reversed_ids]


class ShopData:
    def __init__(self, shop: dict[str, Any], as_of: datetime | None = None):
        self.raw = shop
        self.shop_id: str = shop.get("shop_id", "shop")
        self.profile: dict = shop.get("profile") or {}
        self.as_of: datetime = (as_of or datetime.now(PKT)).astimezone(PKT)
        self.cache: dict[str, Any] = {}  # per-run memo for expensive derived values

        self.items = pd.DataFrame(shop.get("items") or [])
        if self.items.empty:
            self.items = pd.DataFrame(columns=["id", "name", "sale_price", "last_cost", "stock_qty", "category"])
        self.items = self.items.set_index("id", drop=False)
        for col, default in [("last_cost", None), ("stock_qty", 0.0), ("category", None), ("is_active", True),
                             ("aliases", None), ("pack_size", None), ("name_ur", None)]:
            if col not in self.items.columns:
                self.items[col] = default

        self.customers = pd.DataFrame(shop.get("customers") or [])
        if self.customers.empty:
            self.customers = pd.DataFrame(columns=["id", "name", "nickname", "phone", "language"])
        self.customers = self.customers.set_index("id", drop=False)

        self.suppliers = pd.DataFrame(shop.get("suppliers") or [])
        if self.suppliers.empty:
            self.suppliers = pd.DataFrame(columns=["id", "name", "company", "phone"])
        self.suppliers = self.suppliers.set_index("id", drop=False)

        rec = pd.DataFrame(_effective(shop.get("records") or []))
        if rec.empty:
            rec = pd.DataFrame(columns=RECORD_COLUMNS)
        for c in RECORD_COLUMNS:
            if c not in rec.columns:
                rec[c] = None
        rec["ts"] = _to_pkt(rec["created_at"]) if len(rec) else pd.Series([], dtype="datetime64[ns, UTC]")
        rec = rec[rec["ts"] <= pd.Timestamp(self.as_of)].copy()
        rec["day"] = rec["ts"].dt.date
        rec["amount"] = pd.to_numeric(rec["amount"], errors="coerce")
        # The app's sync sends item lines without `amount`: the value is the sum of the lines, a missing
        # unit price taken from the catalog (same rule as app/ledger.record_value).
        missing = rec["amount"].isna() & rec["type"].isin(["sale", "udhaar", "stock_in"])
        if missing.any():
            rec.loc[missing, "amount"] = [self._lines_value(i, t) for i, t in
                                          zip(rec.loc[missing, "items"], rec.loc[missing, "type"])]
        self.records = rec.sort_values("ts").reset_index(drop=True)

        rl = pd.DataFrame(shop.get("reminder_log") or [])
        if rl.empty:
            rl = pd.DataFrame(columns=["id", "customer_id", "card_id", "tone", "sent_at", "outcome"])
            rl["ts"] = pd.Series([], dtype="datetime64[ns, UTC]")
        else:
            rl["ts"] = _to_pkt(rl["sent_at"])
            rl = rl[rl["ts"] <= pd.Timestamp(self.as_of)]
        self.reminders = rl.sort_values("ts").reset_index(drop=True)

        self._build_views()

    # ------------------------------------------------------------------ loaders
    @classmethod
    def from_json(cls, path: str | Path, as_of: datetime | None = None) -> "ShopData":
        return cls(json.loads(Path(path).read_text()), as_of=as_of)

    # ------------------------------------------------------------------ views
    def _build_views(self) -> None:
        r = self.records
        # revenue-bearing records: cash sales and udhaar (goods on credit are still sales)
        self.sales_records = r[r["type"].isin(["sale", "udhaar"])].copy()
        self.sales_lines = self._explode(self.sales_records, price_col="unit_price")
        self.stock_in_lines = self._explode(r[r["type"] == "stock_in"], price_col="unit_cost")
        self.lost = r[r["type"] == "lost_demand"].copy()
        self.lost["lost_count"] = pd.to_numeric(self.lost["lost_count"], errors="coerce").fillna(1).astype(int)
        self.udhaar = r[r["type"] == "udhaar"].copy()
        self.payments = r[r["type"] == "payment_in"].copy()

        sale_days = self.sales_records["day"]
        if len(sale_days):
            self.first_day: date = min(sale_days)
            self.last_day: date = max(sale_days)
        else:
            self.first_day = self.last_day = self.as_of.date()
        self.data_days: int = (self.last_day - self.first_day).days + 1 if len(sale_days) else 0

    def _catalog_price(self, item_id: Any, price_col: str) -> float | None:
        if item_id not in self.items.index:
            return None
        v = self.items.at[item_id, "sale_price" if price_col == "unit_price" else "last_cost"]
        return float(v) if v is not None and not pd.isna(v) else None

    @staticmethod
    def _lines(lines: Any) -> list:
        if isinstance(lines, str):
            lines = json.loads(lines) if lines.strip() else None
        return lines if isinstance(lines, list) else []  # amount-only sale ("500 ki sale"): no item lines

    def _line_price(self, ln: dict, price_col: str) -> float | None:
        price = ln.get(price_col)
        if price is None:
            price = ln.get("unit_price", ln.get("unit_cost"))
        return float(price) if price is not None else self._catalog_price(ln.get("item_id"), price_col)

    def _lines_value(self, lines: Any, rtype: str) -> float | None:
        col = "unit_cost" if rtype == "stock_in" else "unit_price"
        vals = [float(ln.get("qty") or 0) * p for ln in self._lines(lines)
                if (p := self._line_price(ln, col)) is not None]
        return sum(vals) if vals else None

    def _explode(self, df: pd.DataFrame, price_col: str) -> pd.DataFrame:
        rows = []
        for rec in df.itertuples(index=False):
            for ln in self._lines(rec.items):
                qty = float(ln.get("qty") or 0)
                price = self._line_price(ln, price_col)
                rows.append({
                    "record_id": rec.id, "type": rec.type, "ts": rec.ts, "day": rec.day,
                    "hour": rec.ts.hour, "item_id": ln.get("item_id"), "qty": qty, price_col: price,
                    "value": qty * price if price is not None else None,
                    "customer_id": rec.customer_id, "supplier_id": rec.supplier_id,
                })
        cols = ["record_id", "type", "ts", "day", "hour", "item_id", "qty", price_col, "value",
                "customer_id", "supplier_id"]
        return pd.DataFrame(rows, columns=cols)

    # ------------------------------------------------------------------ helpers
    @property
    def today(self) -> date:
        return self.as_of.date()

    def config(self, key: str, default: Any = None) -> Any:
        return (self.profile.get("config") or {}).get(key, default)

    def item_name(self, item_id: str | None) -> str | None:
        if item_id is None or item_id not in self.items.index:
            return None
        return str(self.items.at[item_id, "name"])

    def customer_label(self, customer_id: str) -> str:
        if customer_id not in self.customers.index:
            return customer_id
        row = self.customers.loc[customer_id]
        nick = row.get("nickname")
        return f"{row['name']} ({nick})" if isinstance(nick, str) and nick else str(row["name"])

    def supplier_label(self, supplier_id: str | None) -> str | None:
        if supplier_id is None or supplier_id not in self.suppliers.index:
            return None
        row = self.suppliers.loc[supplier_id]
        comp = row.get("company")
        return f"{row['name']} ({comp})" if isinstance(comp, str) and comp else str(row["name"])

    def resolve_item(self, query: str | None, exact: bool = False) -> str | None:
        """Accept an item id, or a name/alias as an agent might pass it ("cheeni").

        exact=True only accepts a full name/alias match (used for free-text lost demand,
        where "Shezan juice" must not silently become our "juice").
        """
        if not query:
            return None
        if query in self.items.index:
            return query
        q = query.strip().lower()
        best = None
        for iid, row in self.items.iterrows():
            aliases = row.get("aliases")
            aliases = aliases if isinstance(aliases, list) else []
            names = [str(row.get("name") or "").lower()] + [str(a).lower() for a in aliases]
            if q in names:
                return iid
            if not exact and best is None and any(q in n for n in names):
                best = iid
        return best

    def resolve_customer(self, query: str | None) -> str | None:
        if not query:
            return None
        if query in self.customers.index:
            return query
        q = query.strip().lower()
        hits = [cid for cid, row in self.customers.iterrows()
                if q in str(row["name"]).lower() or q in str(row.get("nickname") or "").lower()]
        return hits[0] if len(hits) == 1 else None

    def window(self, days: int, end: date | None = None) -> tuple[date, date]:
        end = end or self.last_day
        return end - timedelta(days=days - 1), end


def load_from_firestore(shop_id: str, as_of: datetime | None = None, client: Any = None) -> ShopData:
    """Read shops/{shop_id} and its sub-collections (plan §13.2) into a ShopData."""
    from google.cloud import firestore  # lazy: not needed for local dev/tests

    db = client or firestore.Client()
    shop_ref = db.collection("shops").document(shop_id)
    profile_doc = shop_ref.get()
    profile = profile_doc.to_dict() if profile_doc.exists else {}
    profile = profile.get("profile", profile)

    def coll(name: str) -> list[dict]:
        return [d.to_dict() | {"id": d.id} for d in shop_ref.collection(name).stream()]

    shop = {
        "shop_id": shop_id, "profile": profile, "items": coll("items"), "customers": coll("customers"),
        "suppliers": coll("suppliers"), "records": coll("records"), "reminder_log": coll("reminder_log"),
    }
    return ShopData(shop, as_of=as_of)
