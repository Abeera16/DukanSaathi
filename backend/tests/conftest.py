"""Tiny hand-checkable fixture shop for the analytics unit tests (plan §24.2).

21 days of data, 2026-11-01 .. 2026-11-21 (day i = Nov 1 + i). as_of = Nov 21, 23:00.

Items
  A  price 100, cost 80 -> 88 from day 14, stock 10. Sells 2 units every day (one sale of qty 2).
  B  price 50,  cost 40, stock 5. Sold 1 unit on days 0 and 2 only.
  C  price 30,  cost 20, stock 3. Never sold.
Supplier S visits on days 0, 7, 14 delivering 14 × A.
Customers
  X  udhaar 500 (day 1, promise day 5) paid day 7  -> delay 2
     udhaar 300 (day 8, promise day 10) paid day 10 -> delay 0
     udhaar 400 (day 15, promise day 19) unpaid   -> 1 day overdue on Nov 21
     one reminder on day 20
  Y  udhaar 1000 (day 1, promise day 3) paid 600 on day 3 and 400 on day 6 -> closes day 6, delay 3
Lost demand: 3 asks for A in the last week, 1 ask for "Pampers" (not in catalog).
"""

from __future__ import annotations

import sys
from datetime import date, datetime, time, timedelta
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from tools.analytics import PKT, ShopData  # noqa: E402

START = date(2026, 11, 1)
AS_OF = datetime(2026, 11, 21, 23, 0, tzinfo=PKT)


def d(i: int, hour: int = 12) -> str:
    return datetime.combine(START + timedelta(days=i), time(hour, 0), tzinfo=PKT).isoformat()


def make_shop() -> dict:
    recs: list[dict] = []
    n = 0

    def add(rtype: str, when: str, **kw) -> None:
        nonlocal n
        n += 1
        base = {"id": f"r{n}", "type": rtype, "items": None, "amount": None, "customer_id": None,
                "supplier_id": None, "promise_date": None, "lost_item_text": None, "lost_item_id": None,
                "lost_count": None, "source": "tap", "created_at": when}
        base.update(kw)
        recs.append(base)

    for i in range(21):
        add("sale", d(i, 18), items=[{"item_id": "A", "qty": 2, "unit_price": 100}], amount=200)
    for i in (0, 2):
        add("sale", d(i, 10), items=[{"item_id": "B", "qty": 1, "unit_price": 50}], amount=50)
    for i, cost in ((0, 80), (7, 80), (14, 88)):
        add("stock_in", d(i, 9), items=[{"item_id": "A", "qty": 14, "unit_price": cost}], amount=14 * cost,
            supplier_id="S")
    iso = lambda i: (START + timedelta(days=i)).isoformat()  # noqa: E731
    add("udhaar", d(1, 15), amount=500, customer_id="X", promise_date=iso(5))
    add("payment_in", d(7, 15), amount=500, customer_id="X")
    add("udhaar", d(8, 15), amount=300, customer_id="X", promise_date=iso(10))
    add("payment_in", d(10, 15), amount=300, customer_id="X")
    add("udhaar", d(15, 15), amount=400, customer_id="X", promise_date=iso(19))
    add("udhaar", d(1, 16), amount=1000, customer_id="Y", promise_date=iso(3))
    add("payment_in", d(3, 16), amount=600, customer_id="Y")
    add("payment_in", d(6, 16), amount=400, customer_id="Y")
    for i in (15, 17, 19):
        add("lost_demand", d(i, 19), lost_item_text="A", lost_item_id="A", lost_count=1)
    add("lost_demand", d(18, 19), lost_item_text="Pampers", lost_count=1)

    return {
        "shop_id": "test_shop",
        "profile": {"name": "Test", "config": {"service_level": 0.95, "max_reminders": 3}},
        "items": [
            {"id": "A", "name": "Item A", "aliases": ["a wala"], "sale_price": 100, "last_cost": 88, "stock_qty": 10,
             "category": "cat1", "pack_size": 14, "is_active": True},
            {"id": "B", "name": "Item B", "aliases": [], "sale_price": 50, "last_cost": 40, "stock_qty": 5,
             "category": "cat1", "pack_size": 10, "is_active": True},
            {"id": "C", "name": "Item C", "aliases": [], "sale_price": 30, "last_cost": 20, "stock_qty": 3,
             "category": "cat2", "pack_size": 10, "is_active": True},
        ],
        "customers": [{"id": "X", "name": "Xavier", "nickname": None, "phone": "+923000000001", "language": "roman_ur"},
                      {"id": "Y", "name": "Yasir", "nickname": None, "phone": "+923000000002", "language": "roman_ur"}],
        "suppliers": [{"id": "S", "name": "Sohail", "company": "S Traders", "phone": "+923000000009"}],
        "records": recs,
        "reminder_log": [{"id": "rm1", "customer_id": "X", "card_id": None, "tone": "soft",
                          "sent_at": d(20, 11), "outcome": "no_payment"}],
    }


@pytest.fixture
def shop() -> ShopData:
    return ShopData(make_shop(), as_of=AS_OF)


@pytest.fixture
def empty_shop() -> ShopData:
    return ShopData({"shop_id": "empty", "profile": {}, "items": [], "customers": [], "suppliers": [],
                     "records": []}, as_of=AS_OF)
