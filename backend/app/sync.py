"""Phone <-> server sync (plan.md §14.2-14.3, §18).

Rules:
- Records are immutable and keyed by the client UUID, so a push is idempotent:
  re-sending the same record is accepted and changes nothing.
- Items / customers / suppliers are last-write-wins on the client `updated_at`.
- References are checked (a record cannot point at an unknown customer or item).
- After records land, the derived `stock_qty` cache on affected items is recomputed.
"""

from __future__ import annotations

from datetime import datetime, timezone
from typing import Any
from zoneinfo import ZoneInfo

from pydantic import BaseModel, ValidationError

from .ledger import stock_by_item
from .models import ActionUpdate, Customer, Item, Record, Rejected, Supplier, SyncPushRequest, SyncPushResponse
from .datastore import Store
from .datastore.base import now_ms

ENTITY_MODELS: dict[str, type[BaseModel]] = {"items": Item, "customers": Customer, "suppliers": Supplier}


def iso_from_ms(ms: int) -> str:
    return datetime.fromtimestamp(ms / 1000, tz=timezone.utc).isoformat()


def parse_since(raw: str | None) -> int | None:
    """Accepts epoch-ms (the `cursor` we return) or an ISO-8601 timestamp."""
    if raw is None or raw == "":
        return None
    raw = raw.strip()
    if raw.isdigit():
        return int(raw)
    dt = datetime.fromisoformat(raw.replace("Z", "+00:00"))
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return int(dt.timestamp() * 1000)


def _err(e: ValidationError) -> str:
    first = e.errors()[0]
    loc = ".".join(str(p) for p in first.get("loc", []))
    return f"{loc}: {first['msg']}" if loc else first["msg"]


async def push(store: Store, shop_id: str, req: SyncPushRequest) -> SyncPushResponse:
    accepted: list[str] = []
    rejected: list[Rejected] = []

    # 1) entities (LWW)
    for coll, model in ENTITY_MODELS.items():
        for raw in getattr(req, coll):
            try:
                ent = model.model_validate(raw)
            except ValidationError as e:
                rejected.append(Rejected(id=str(raw.get("id")) if isinstance(raw, dict) else None, reason=_err(e)))
                continue
            doc = ent.dump()
            existing = await store.get(shop_id, coll, ent.id)
            if existing and existing.get("updated_at", 0) > doc["updated_at"]:
                accepted.append(ent.id)  # server copy is newer; client will receive it on pull
                continue
            if coll == "items" and existing:
                # stock_qty is derived on the server; never let a push overwrite it.
                doc["stock_qty"] = existing.get("stock_qty", doc["stock_qty"])
            await store.put(shop_id, coll, ent.id, doc)
            accepted.append(ent.id)

    # 2) records (immutable, idempotent)
    item_ids = {d["id"] for d in await store.list(shop_id, "items")}
    customer_ids = {d["id"] for d in await store.list(shop_id, "customers")}
    supplier_ids = {d["id"] for d in await store.list(shop_id, "suppliers")}
    known_records = {d["id"]: d for d in await store.list(shop_id, "records")}
    touched_items: set[str] = set()
    new_records = 0

    for raw in req.records:
        try:
            rec = Record.model_validate(raw)
        except ValidationError as e:
            rejected.append(Rejected(id=str(raw.get("id")) if isinstance(raw, dict) else None, reason=_err(e)))
            continue
        problem = _reference_problem(rec, item_ids, customer_ids, supplier_ids, known_records)
        if problem:
            rejected.append(Rejected(id=rec.id, reason=problem))
            continue
        doc = rec.dump()
        if await store.create_if_absent(shop_id, "records", rec.id, doc):
            new_records += 1
            known_records[rec.id] = doc
            touched_items |= _items_of(doc)
            if rec.type == "reversal" and rec.reverses_id in known_records:
                touched_items |= _items_of(known_records[rec.reverses_id])
        accepted.append(rec.id)

    # 3) derived stock cache
    if new_records and touched_items:
        stock = stock_by_item(known_records.values())
        for item_id in touched_items:
            item = await store.get(shop_id, "items", item_id)
            if item is None:
                continue
            qty = float(stock.get(item_id, 0))
            if item.get("stock_qty") != qty:
                item["stock_qty"] = qty
                item.pop("server_updated_at", None)
                await store.put(shop_id, "items", item_id, item)

    # 4) owner decisions on action cards (LWW on the client timestamp)
    for raw in req.action_updates:
        try:
            upd = ActionUpdate.model_validate(raw)
        except ValidationError as e:
            rejected.append(Rejected(id=str(raw.get("id")) if isinstance(raw, dict) else None, reason=_err(e)))
            continue
        card = await store.get(shop_id, "actions", upd.id)
        if card is None:
            rejected.append(Rejected(id=upd.id, reason="unknown action id"))
            continue
        if card.get("status_updated_at", 0) <= upd.updated_at:
            card.pop("server_updated_at", None)
            card.update(status=upd.status, status_updated_at=upd.updated_at)
            if upd.outcome is not None:
                card["outcome"] = upd.outcome
            await store.put(shop_id, "actions", upd.id, card)
        accepted.append(upd.id)

    return SyncPushResponse(accepted=accepted, rejected=rejected, server_time=iso_from_ms(now_ms()))


async def recompute_stock(store: Store, shop_id: str) -> int:
    """Recompute the derived stock_qty cache for every item. Returns how many items changed."""
    stock = stock_by_item(await store.list(shop_id, "records"))
    changed = 0
    for item in await store.list(shop_id, "items"):
        qty = float(stock.get(item["id"], 0))
        if item.get("stock_qty") != qty:
            item["stock_qty"] = qty
            item.pop("server_updated_at", None)
            await store.put(shop_id, "items", item["id"], item)
            changed += 1
    return changed


def _items_of(doc: dict[str, Any]) -> set[str]:
    return {line["item_id"] for line in doc.get("items") or []}


def _reference_problem(
    rec: Record,
    item_ids: set[str],
    customer_ids: set[str],
    supplier_ids: set[str],
    known_records: dict[str, dict[str, Any]],
) -> str | None:
    for line in rec.items or []:
        if line.item_id not in item_ids:
            return f"unknown item_id {line.item_id}"
    if rec.customer_id and rec.customer_id not in customer_ids:
        return f"unknown customer_id {rec.customer_id}"
    if rec.supplier_id and rec.supplier_id not in supplier_ids:
        return f"unknown supplier_id {rec.supplier_id}"
    if rec.lost_item_id and rec.lost_item_id not in item_ids:
        return f"unknown lost_item_id {rec.lost_item_id}"
    if rec.type == "reversal":
        target = known_records.get(rec.reverses_id or "")
        if target is None:
            return f"unknown reverses_id {rec.reverses_id}"
        if target.get("type") == "reversal":
            return "cannot reverse a reversal"
    if rec.promise_date:
        try:
            datetime.fromisoformat(rec.promise_date)
        except ValueError:
            return "promise_date must be ISO yyyy-mm-dd"
    return None


async def pull(store: Store, shop_id: str, since_ms: int | None) -> dict[str, Any]:
    started = now_ms()
    shop = await store.get_shop(shop_id) or {}
    out: dict[str, Any] = {}
    cursor = since_ms or 0
    for coll in ("actions", "items", "customers", "suppliers"):
        docs = await store.list(shop_id, coll, since_ms)
        if coll == "actions":
            docs = [d for d in docs if d.get("status") != "proposed"]  # only Jaanch-verified cards
        out[coll] = docs
        for d in docs:
            cursor = max(cursor, int(d.get("server_updated_at", 0)))
    today = datetime.now(ZoneInfo(shop.get("timezone", "Asia/Karachi"))).date().isoformat()
    out["briefing"] = await store.get(shop_id, "briefings", today)
    out["server_time"] = iso_from_ms(started)
    out["cursor"] = cursor or started
    return out
