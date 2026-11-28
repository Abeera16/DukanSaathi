"""Deterministic derived state over a shop's records: stock per item and udhaar balances.

Pure functions, no I/O. Records are the single source of truth (plan.md §13.1:
"Stock is derived (the sum of records)"). A `reversal` record cancels the record
named in `reverses_id`.
"""

from __future__ import annotations

from collections import defaultdict
from dataclasses import dataclass, field
from datetime import date, datetime, timezone
from decimal import ROUND_HALF_UP, Decimal
from typing import Any, Iterable

STOCK_SIGN = {"stock_in": Decimal(1), "sale": Decimal(-1), "udhaar": Decimal(-1)}


def money(x: Decimal | float | int) -> Decimal:
    return Decimal(str(x)).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)


def effective_records(records: Iterable[dict[str, Any]]) -> list[dict[str, Any]]:
    """Drop reversal records and the records they reverse."""
    records = list(records)
    reversed_ids = {r["reverses_id"] for r in records if r.get("type") == "reversal" and r.get("reverses_id")}
    return [r for r in records if r.get("type") != "reversal" and r.get("id") not in reversed_ids]


def record_value(record: dict[str, Any], prices: dict[str, float] | None = None) -> Decimal:
    """Rupee value of a record: explicit amount wins, else sum of line qty x unit price."""
    if record.get("amount") is not None:
        return money(record["amount"])
    total = Decimal(0)
    for line in record.get("items") or []:
        price = line.get("unit_price")
        if price is None and prices is not None:
            price = prices.get(line["item_id"])
        if price is None:
            continue
        total += Decimal(str(line["qty"])) * Decimal(str(price))
    return money(total)


def stock_by_item(records: Iterable[dict[str, Any]]) -> dict[str, Decimal]:
    stock: dict[str, Decimal] = defaultdict(Decimal)
    for r in effective_records(records):
        sign = STOCK_SIGN.get(r.get("type", ""))
        if sign is None:
            continue
        for line in r.get("items") or []:
            stock[line["item_id"]] += sign * Decimal(str(line["qty"]))
    return dict(stock)


def _is_credit(r: dict[str, Any]) -> bool:
    return r.get("type") == "udhaar" or (r.get("type") == "sale" and r.get("payment_mode") == "udhaar" and r.get("customer_id"))


def _record_day(r: dict[str, Any]) -> date:
    return datetime.fromtimestamp(r["created_at"] / 1000, tz=timezone.utc).date()


@dataclass
class OpenCredit:
    record_id: str
    remaining: Decimal
    due: date | None
    created: date


@dataclass
class Balance:
    customer_id: str
    balance: Decimal = Decimal(0)
    total_credit: Decimal = Decimal(0)
    total_paid: Decimal = Decimal(0)
    open_credits: list[OpenCredit] = field(default_factory=list)

    @property
    def oldest_due(self) -> date | None:
        dues = [c.due or c.created for c in self.open_credits]
        return min(dues) if dues else None


def customer_balance(customer_id: str, records: Iterable[dict[str, Any]], prices: dict[str, float] | None = None) -> Balance:
    """Balance with payments allocated FIFO to the oldest credit first."""
    mine = sorted(
        (r for r in effective_records(records) if r.get("customer_id") == customer_id),
        key=lambda r: r["created_at"],
    )
    bal = Balance(customer_id=customer_id)
    queue: list[OpenCredit] = []
    unapplied = Decimal(0)
    for r in mine:
        if _is_credit(r):
            v = record_value(r, prices)
            bal.total_credit += v
            due = date.fromisoformat(r["promise_date"]) if r.get("promise_date") else None
            credit = OpenCredit(r["id"], v, due, _record_day(r))
            # An advance payment made before this credit is applied to it now.
            take = min(unapplied, credit.remaining)
            credit.remaining -= take
            unapplied -= take
            if credit.remaining > 0:
                queue.append(credit)
        elif r.get("type") == "payment_in":
            paid = money(r.get("amount") or 0)
            bal.total_paid += paid
            remaining = paid
            while remaining > 0 and queue:
                head = queue[0]
                take = min(remaining, head.remaining)
                head.remaining -= take
                remaining -= take
                if head.remaining == 0:
                    queue.pop(0)
            unapplied += remaining
    bal.balance = bal.total_credit - bal.total_paid
    bal.open_credits = queue
    return bal
