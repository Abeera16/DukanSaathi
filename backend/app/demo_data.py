"""A small demo shop (catalog, customers, suppliers, a few weeks of records) relative to a
given date. Used by the tests/eval (fixed date) and by the demo console (today's date),
so the demo always has fresh history. This is sample data, not business logic.
"""

from __future__ import annotations

from datetime import date, datetime, time, timedelta, timezone
from typing import Any

PKT = timezone(timedelta(hours=5))


def build(today: date) -> dict[str, list[dict[str, Any]]]:
    def ms(day_offset: int, hour: int = 12) -> int:
        return int(datetime.combine(today + timedelta(days=day_offset), time(hour), PKT).timestamp() * 1000)

    def iso(day_offset: int) -> str:
        return (today + timedelta(days=day_offset)).isoformat()

    t0 = ms(-30)
    items = [
        {
            "id": "i_cheeni",
            "name": "Cheeni",
            "aliases": ["sugar", "چینی", "shakar"],
            "unit": "kg",
            "size_label": "1kg",
            "sale_price": 160,
            "last_cost": 148,
            "category": "grocery",
        },
        {
            "id": "i_surf_s",
            "name": "Surf Excel",
            "aliases": ["surf", "سرف"],
            "unit": "packet",
            "size_label": "500g",
            "sale_price": 320,
            "last_cost": 290,
            "category": "detergent",
        },
        {
            "id": "i_surf_l",
            "name": "Surf Excel",
            "aliases": ["surf", "سرف"],
            "unit": "packet",
            "size_label": "1kg",
            "sale_price": 600,
            "last_cost": 545,
            "category": "detergent",
        },
        {
            "id": "i_lipton_s",
            "name": "Lipton Yellow Label",
            "aliases": ["lipton", "chai", "لپٹن"],
            "unit": "packet",
            "size_label": "95g",
            "sale_price": 150,
            "last_cost": 135,
            "category": "tea",
        },
        {
            "id": "i_lipton_l",
            "name": "Lipton Yellow Label",
            "aliases": ["lipton", "chai", "لپٹن"],
            "unit": "packet",
            "size_label": "190g",
            "sale_price": 450,
            "last_cost": 410,
            "category": "tea",
        },
        {
            "id": "i_tapal",
            "name": "Tapal Danedar",
            "aliases": ["tapal", "ٹپال"],
            "unit": "packet",
            "size_label": "190g",
            "sale_price": 420,
            "last_cost": 385,
            "category": "tea",
        },
        {
            "id": "i_doodh",
            "name": "Olpers Doodh",
            "aliases": ["doodh", "milk", "olpers", "دودھ"],
            "unit": "litre",
            "size_label": "1L",
            "sale_price": 280,
            "last_cost": 260,
            "category": "dairy",
        },
        {
            "id": "i_anday",
            "name": "Anday",
            "aliases": ["eggs", "anda", "انڈے"],
            "unit": "dozen",
            "size_label": None,
            "sale_price": 360,
            "last_cost": 330,
            "category": "dairy",
        },
        {
            "id": "i_bread",
            "name": "Bread",
            "aliases": ["double roti", "ڈبل روٹی"],
            "unit": "piece",
            "size_label": None,
            "sale_price": 150,
            "last_cost": 130,
            "category": "bakery",
        },
        {
            "id": "i_coke",
            "name": "Coca Cola",
            "aliases": ["coke", "cold drink", "کوک"],
            "unit": "bottle",
            "size_label": "1.5L",
            "sale_price": 220,
            "last_cost": 195,
            "category": "drinks",
        },
    ]
    for it in items:
        it.update(stock_qty=0, is_active=True, updated_at=t0)

    customers = [
        {"id": "c_aslam_doodh", "name": "Aslam", "nickname": "doodh wala", "phone": "+923011112222"},
        {"id": "c_aslam_driver", "name": "Aslam", "nickname": "driver", "phone": "+923334445555"},
        {"id": "c_kamran", "name": "Kamran", "nickname": None, "phone": "+923216667777"},
        {"id": "c_bashir", "name": "Bashir", "nickname": "chacha", "phone": None},
        {"id": "c_nasreen", "name": "Nasreen", "nickname": "baji", "phone": "+923008889999"},
    ]
    for c in customers:
        c.update(language="roman_ur", notes=None, created_at=t0, updated_at=t0)

    suppliers = [
        {"id": "s_imran", "name": "Imran", "company": "Nestle", "phone": "+923001234567", "created_at": t0, "updated_at": t0},
        {"id": "s_ahmed", "name": "Ahmed", "company": "Unilever", "phone": None, "created_at": t0, "updated_at": t0},
    ]

    def rec(rid: str, type_: str, day: int, **kw: Any) -> dict[str, Any]:
        return {"id": rid, "type": type_, "source": "tap", "created_at": ms(day), **kw}

    records = [
        rec(
            "r_open1",
            "stock_in",
            -20,
            supplier_id="s_ahmed",
            items=[{"item_id": "i_cheeni", "qty": 50, "unit_cost": 148}, {"item_id": "i_surf_s", "qty": 10, "unit_cost": 290}],
        ),
        rec("r_open2", "stock_in", -20, supplier_id="s_imran", items=[{"item_id": "i_doodh", "qty": 24, "unit_cost": 260}]),
        rec("r_s1", "sale", -10, payment_mode="cash", items=[{"item_id": "i_cheeni", "qty": 5, "unit_price": 160}], amount=800),
        rec("r_s2", "sale", -5, payment_mode="cash", items=[{"item_id": "i_cheeni", "qty": 9, "unit_price": 160}]),
        rec("r_u1", "udhaar", -9, customer_id="c_aslam_driver", amount=1200, promise_date=iso(-3)),
        rec("r_p1", "payment_in", -3, customer_id="c_aslam_driver", amount=500),
        rec("r_u2", "udhaar", -2, customer_id="c_kamran", items=[{"item_id": "i_doodh", "qty": 2, "unit_price": 280}], promise_date=iso(3)),
        rec("r_s3", "sale", -1, payment_mode="cash", items=[{"item_id": "i_doodh", "qty": 4, "unit_price": 280}], amount=1120),
    ]
    return {"items": items, "customers": customers, "suppliers": suppliers, "records": records}


async def load_into(store: Any, shop_id: str, today: date, name: str = "Demo Kiryana") -> None:
    profile = await store.get_shop(shop_id) or {}
    await store.put_shop(
        shop_id,
        {
            "id": shop_id,
            "timezone": "Asia/Karachi",
            "languages": ["roman_ur", "ur"],
            "stt_language": "ur",
            "config": {"max_promise_days": 120},
            **profile,
            "name": profile.get("name") or name,
        },
    )
    data = build(today)
    for coll, docs in data.items():
        for d in docs:
            await store.put(shop_id, coll, d["id"], dict(d))
