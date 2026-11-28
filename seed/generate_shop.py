"""Generate a realistic 6-week kiryana shop for demos, tests and the discovery eval.

Usage:
    python seed/generate_shop.py                       # ends yesterday (PKT), writes seed/out/demo_shop.json
    python seed/generate_shop.py --end-date 2026-11-28 --seed 7 --out seed/out/shop.json

What it simulates (all from first principles, nothing hand-written per day):
  * ~62 items with per-item daily demand, a day-of-week effect (Friday busiest),
    a month-start salary bump and an evening peak in the hourly pattern
  * sales limited by stock; 3 distributors visiting on fixed cycles who restock
    to cover their cycle, rounded to pack size
  * 25 customers with repayment personas taking udhaar and paying it back
  * a few historical reminders with outcomes

The planted situations the agents must discover are described ONLY in
seed/PLANTED.md. Their mechanics live here because something has to create
them, but nothing in backend/ or the prompts knows about them.
"""

from __future__ import annotations

import argparse
import json
import math
import uuid
from dataclasses import dataclass, field
from datetime import date, datetime, time, timedelta, timezone
from pathlib import Path

import numpy as np

PKT = timezone(timedelta(hours=5))
HERE = Path(__file__).resolve().parent
CATALOG = HERE / "catalog_pk_kiryana.json"

# ---------------------------------------------------------------- demand model
DOW_FACTOR = [0.95, 0.90, 0.95, 1.00, 1.20, 1.10, 1.05]  # Mon..Sun (Friday busiest)
MONTH_START_FACTOR = 1.25  # days 1-5 (salary week)
OPEN_HOUR, CLOSE_HOUR = 8, 23
HOUR_WEIGHTS = np.array([3, 4, 4, 3, 3, 3, 3, 3, 4, 5, 7, 9, 10, 9, 6], dtype=float)  # 08..22

CATEGORY_DEMAND = {  # mean units/day for a typical item in the category
    "staples": 2.5, "oil_ghee": 1.6, "dairy": 4.0, "fresh": 5.0, "tea": 1.8,
    "cold_drinks": 3.0, "snacks": 5.0, "household": 1.5, "personal_care": 2.0,
    "spices": 1.2, "beverages": 0.8, "baby": 0.5,
}
DEMAND_OVERRIDE = {
    "itm_cheeni_1kg": 7.0, "itm_anday_dozen": 4.5, "itm_double_roti": 6.0,
    "itm_matchbox": 6.0, "itm_sunsilk_sachet": 6.0, "itm_super_biscuit": 8.0,
    "itm_atta_10kg": 1.1, "itm_atta_5kg": 1.4, "itm_dalda_1kg": 1.8,
    "itm_surf_excel_1kg": 1.6, "itm_nescafe_sachet": 3.0, "itm_olpers_1l": 5.0,
    "itm_pepsi_1_5l": 3.5, "itm_coke_1_5l": 3.0,
}
MULTI_UNIT = {"itm_cheeni_1kg": [1, 1, 1, 2, 2, 5], "itm_anday_dozen": [1, 1, 1, 2],
              "itm_super_biscuit": [1, 2, 2, 3], "itm_sunsilk_sachet": [1, 2, 3],
              "itm_matchbox": [1, 1, 2], "itm_double_roti": [1, 1, 2]}

SUPPLIERS = [
    {"id": "sup_haji", "name": "Haji Rasheed", "company": "Rasheed Wholesale (Kiryana)", "phone": "+923005551201", "cycle": 4},
    {"id": "sup_imran", "name": "Imran", "company": "Nestle distributor", "phone": "+923215551202", "cycle": 7},
    {"id": "sup_shakeel", "name": "Shakeel", "company": "Unilever / PepsiCo distributor", "phone": "+923335551203", "cycle": 5},
]
CATEGORY_SUPPLIER = {
    "staples": "sup_haji", "oil_ghee": "sup_haji", "spices": "sup_haji", "fresh": "sup_haji",
    "dairy": "sup_imran", "beverages": "sup_imran", "baby": "sup_imran",
    "tea": "sup_shakeel", "cold_drinks": "sup_shakeel", "snacks": "sup_shakeel",
    "household": "sup_shakeel", "personal_care": "sup_shakeel",
}
SUPPLIER_OVERRIDE = {"itm_nestle_water_1_5l": "sup_imran", "itm_nestle_juice_200ml": "sup_imran",
                     "itm_maggi_noodles": "sup_imran", "itm_nescafe_sachet": "sup_imran"}

CUSTOMER_NAMES = [
    # (name, nickname, persona)
    ("Bashir", "Bashir sahib", "planted_defaulter"),
    ("Rafiq", "Rafiq bhai", "planted_late2"),
    ("Naveed", "masjid wale", "planted_missing_regular"),
    ("Aslam", "doodh wala", "on_time"),
    ("Aslam", "driver", "on_time"),
    ("Kamran", None, "on_time"),
    ("Shabana", "Shabana baji", "on_time"),
    ("Tariq", None, "on_time"),
    ("Zubair", None, "on_time"),
    ("Nadia", None, "on_time"),
    ("Imtiaz", "chowkidar", "on_time"),
    ("Saima", None, "on_time"),
    ("Haroon", None, "late2"),
    ("Farooq", "Farooq sahib", "late2"),
    ("Javed", None, "partial"),
    ("Rukhsana", "Rukhsana aunty", "partial"),
    ("Akram", "darzi", "partial"),
    ("Sajid", None, "partial"),
    ("Majid", "rickshaw wala", "slow"),
    ("Pervaiz", None, "slow"),
    ("Khalid", None, "slow"),
    ("Asif", None, "on_time"),
    ("Yasmin", None, "on_time"),
    ("Waqas", None, "late2"),
    ("Hina", None, "on_time"),
]

# Planted-situation mechanics (see PLANTED.md for the narrative)
P_LOW_STOCK_ITEM = "itm_cheeni_1kg"
P_UNAVAILABLE_ITEM = "itm_dalda_1kg"
P_COST_UP_ITEM, P_COST_UP = "itm_surf_excel_1kg", 1.07
P_DEAD_ITEMS = ["itm_harpic_500ml", "itm_tang_500g", "itm_cerelac_175g"]
P_DIP_CATEGORY, P_DIP = "cold_drinks", 0.5


def _uuid(rng: np.random.Generator) -> str:
    return str(uuid.UUID(bytes=rng.bytes(16), version=4))


@dataclass
class Sim:
    rng: np.random.Generator
    days: list[date]
    items: dict[str, dict]
    records: list[dict] = field(default_factory=list)
    reminder_log: list[dict] = field(default_factory=list)

    def ts(self, d: date, hour: int | None = None) -> datetime:
        if hour is None:
            hour = OPEN_HOUR + int(self.rng.choice(len(HOUR_WEIGHTS), p=HOUR_WEIGHTS / HOUR_WEIGHTS.sum()))
        minute = int(self.rng.integers(0, 60))
        second = int(self.rng.integers(0, 60))
        return datetime.combine(d, time(hour, minute, second), tzinfo=PKT)

    def record(self, rtype: str, when: datetime, **kw) -> dict:
        rec = {
            "id": _uuid(self.rng), "type": rtype, "items": None, "amount": None,
            "payment_mode": None, "customer_id": None, "supplier_id": None,
            "promise_date": None, "lost_item_text": None, "lost_item_id": None,
            "lost_count": None, "transcript": None,
            "source": "voice" if self.rng.random() < 0.7 else "tap",
            "agent_run_id": None, "created_at": when.isoformat(),
        }
        rec.update(kw)
        self.records.append(rec)
        return rec


def generate(end_date: date, weeks: int = 6, seed: int = 42, shop_id: str = "demo_shop") -> dict:
    rng = np.random.default_rng(seed)
    catalog = json.loads(CATALOG.read_text())["items"]
    n_days = weeks * 7
    days = [end_date - timedelta(days=n_days - 1 - i) for i in range(n_days)]
    last_week_start = n_days - 7

    items: dict[str, dict] = {}
    for it in catalog:
        lam = DEMAND_OVERRIDE.get(it["id"], CATEGORY_DEMAND[it["category"]] * float(rng.lognormal(0, 0.35)))
        sup = SUPPLIER_OVERRIDE.get(it["id"], CATEGORY_SUPPLIER[it["category"]])
        items[it["id"]] = {**it, "lam": lam, "supplier": sup, "stock": 0.0, "cost_now": float(it["cost"])}
    sup_by_id = {s["id"]: s for s in SUPPLIERS}

    sim = Sim(rng=rng, days=days, items=items)

    # Supplier visit days. Haji's last visit is the day before end_date so the next one is 3 days after
    # (cheeni runs out first). Shakeel's next visit is the day after end_date, so tomorrow's order
    # (Khareedari) has a distributor to prepare for. The random draw is kept so the rest of the shop
    # stays identical across generator versions.
    visit_days: dict[str, set[int]] = {}
    fixed_anchor = {"sup_haji": n_days - 2, "sup_shakeel": n_days - 5}
    for s in SUPPLIERS:
        drawn = int(rng.integers(0, s["cycle"]))
        anchor = fixed_anchor.get(s["id"], drawn)
        visit_days[s["id"]] = {i for i in range(n_days) if (i - anchor) % s["cycle"] == 0}

    # Opening stock: enough for a cycle and a half
    for it in items.values():
        cyc = sup_by_id[it["supplier"]]["cycle"]
        it["stock"] = float(math.ceil(it["lam"] * cyc * 1.6 / it["pack_size"]) * it["pack_size"])
    for pid in P_DEAD_ITEMS:
        items[pid]["stock"] = float(items[pid]["pack_size"] // 2 + 4)

    dalda_out_from = n_days - 15  # Dalda delivery stops ~2 weeks before the end

    def demand_mult(i: int, d: date, item: dict) -> float:
        m = DOW_FACTOR[d.weekday()] * (MONTH_START_FACTOR if d.day <= 5 else 1.0)
        if item["category"] == P_DIP_CATEGORY and i >= last_week_start:
            m *= P_DIP
        return m

    customers, personas = _make_customers(rng)
    next_visit = {c["id"]: int(rng.integers(0, 5)) for c in customers}
    visit_gap = {c["id"]: (2.5 if personas[c["id"]] == "planted_missing_regular" else float(rng.uniform(3, 9)))
                 for c in customers}
    udhaar_entries: list[dict] = []  # for payment simulation

    for i, d in enumerate(days):
        # ---- distributor visits (morning)
        for s in SUPPLIERS:
            if i not in visit_days[s["id"]]:
                continue
            lines = []
            for it in items.values():
                if it["supplier"] != s["id"] or it["id"] in P_DEAD_ITEMS:
                    continue
                if it["id"] == P_UNAVAILABLE_ITEM and i >= dalda_out_from:
                    continue
                if it["id"] == P_COST_UP_ITEM and i >= n_days - 10:
                    it["cost_now"] = round(it["cost"] * P_COST_UP)
                horizon = s["cycle"] + 2
                target = it["lam"] * horizon + 1.3 * math.sqrt(it["lam"] * horizon)
                need = target - it["stock"]
                qty = float(math.ceil(need / it["pack_size"]) * it["pack_size"]) if need > 0 else 0.0
                if qty <= 0:
                    continue
                it["stock"] += qty
                lines.append({"item_id": it["id"], "qty": qty, "unit_price": float(it["cost_now"])})
            if lines:
                total = round(sum(l["qty"] * l["unit_price"] for l in lines), 2)
                sim.record("stock_in", sim.ts(d, hour=int(rng.integers(9, 12))), items=lines,
                           amount=total, supplier_id=s["id"])

        # ---- customer demand -> basket lines
        unit_lines: list[tuple[str, float]] = []
        for it in items.values():
            if it["id"] in P_DEAD_ITEMS:
                want = 1 if i in (1, 3, 5) else 0
            else:
                want = int(rng.poisson(it["lam"] * demand_mult(i, d, it)))
            sizes = MULTI_UNIT.get(it["id"], [1, 1, 1, 1, 2])
            remaining = want
            while remaining > 0:
                q = min(remaining, int(rng.choice(sizes)))
                remaining -= q
                if it["stock"] >= q:
                    it["stock"] -= q
                    unit_lines.append((it["id"], float(q)))
                elif it["id"] != P_UNAVAILABLE_ITEM and rng.random() < 0.25:
                    sim.record("lost_demand", sim.ts(d), lost_item_text=it["name"], lost_item_id=it["id"], lost_count=1)
        rng.shuffle(unit_lines)
        baskets: list[list[dict]] = []
        j = 0
        while j < len(unit_lines):
            k = int(rng.choice([1, 1, 2, 2, 3, 4]))
            chunk = unit_lines[j:j + k]
            j += k
            merged: dict[str, float] = {}
            for iid, q in chunk:
                merged[iid] = merged.get(iid, 0) + q
            baskets.append([{"item_id": iid, "qty": q, "unit_price": float(items[iid]["sale_price"])}
                            for iid, q in merged.items()])

        # ---- udhaar visits take some of today's baskets
        for c in customers:
            cid, persona = c["id"], personas[c["id"]]
            if persona.startswith("planted_") and persona != "planted_missing_regular":
                continue  # scripted below
            if persona == "planted_missing_regular" and i > n_days - 11:
                continue  # stopped coming
            if i < next_visit[cid] or not baskets:
                continue
            next_visit[cid] = i + max(1, int(round(rng.normal(visit_gap[cid], visit_gap[cid] * 0.25))))
            basket = baskets.pop()
            promise = d + timedelta(days=int(rng.integers(3, 9)))
            rec = sim.record("udhaar", sim.ts(d), items=basket, amount=_total(basket), payment_mode="udhaar",
                             customer_id=cid, promise_date=promise.isoformat())
            udhaar_entries.append(rec)

        for basket in baskets:
            sim.record("sale", sim.ts(d), items=basket, amount=_total(basket), payment_mode="cash")

    _plant_short_stock(sim, items[P_LOW_STOCK_ITEM])

    # ---- planted lost demand for Dalda (9 asks in the last 7 days, a few the week before)
    dalda_days = sorted(rng.choice(np.arange(n_days - 7, n_days), size=9, replace=True))
    for i in dalda_days:
        text = str(rng.choice(["Dalda 1kg", "Dalda ghee", "dalda", "Dalda ka packet"]))
        sim.record("lost_demand", sim.ts(days[i]), lost_item_text=text, lost_item_id=P_UNAVAILABLE_ITEM, lost_count=1)
    for i in rng.choice(np.arange(n_days - 14, n_days - 7), size=3, replace=False):
        sim.record("lost_demand", sim.ts(days[i]), lost_item_text="Dalda", lost_item_id=P_UNAVAILABLE_ITEM, lost_count=1)
    # a couple of asks for items the shop doesn't carry (noise, "new item to consider")
    for i, text in [(n_days - 5, "Pampers"), (n_days - 2, "Pampers"), (n_days - 9, "Shezan juice")]:
        sim.record("lost_demand", sim.ts(days[i]), lost_item_text=text, lost_count=1)

    # ---- scripted planted customers
    cid = {persona: c_id for c_id, persona in personas.items()}
    _plant_bashir(sim, cid["planted_defaulter"], items, days, udhaar_entries)
    _plant_rafiq(sim, cid["planted_late2"], items, days, udhaar_entries)

    # ---- payments for all udhaar entries according to persona
    for rec in udhaar_entries:
        _pay(sim, rec, personas[rec["customer_id"]], end_date)

    sim.records.sort(key=lambda r: r["created_at"])
    now_iso = datetime.combine(end_date, time(22, 0), tzinfo=PKT).isoformat()
    out_items = []
    for it in items.values():
        out_items.append({
            "id": it["id"], "name": it["name"], "name_ur": it["name_ur"], "aliases": it["aliases"],
            "unit": it["unit"], "size_label": it["size_label"], "sale_price": float(it["sale_price"]),
            "last_cost": float(it["cost_now"]), "stock_qty": float(it["stock"]), "category": it["category"],
            "pack_size": it["pack_size"], "is_active": True, "updated_at": now_iso,
        })
    return {
        "shop_id": shop_id,
        "generated": {"end_date": end_date.isoformat(), "weeks": weeks, "seed": seed},
        "profile": {
            "name": "Madina General Store", "city": "Islamabad (H-12)", "owner_phone": "+923001234567",
            "config": {"service_level": 0.95, "max_reminders": 3, "reminder_gap_hours": 48,
                       "quiet_hours": {"start": "21:00", "end": "09:00"}},
        },
        "items": out_items,
        "customers": customers,
        "suppliers": [{k: v for k, v in s.items() if k != "cycle"} | {"created_at": now_iso} for s in SUPPLIERS],
        "records": sim.records,
        "reminder_log": sim.reminder_log,
        "actions": [],
    }


def _plant_short_stock(sim: Sim, item: dict, days_left: float = 1.8) -> None:
    """The owner bought short on the recent visits, leaving ~1.8 days of stock at the end.

    Trims the most recent deliveries of the item after the simulation. Sales after those
    deliveries never needed the trimmed units (the final stock stays >= target >= 0), so
    the records remain consistent with the stock.
    """
    target = float(round(days_left * item["lam"]))
    excess = item["stock"] - target
    for rec in reversed([r for r in sim.records if r["type"] == "stock_in"]):
        if excess <= 0:
            break
        for line in list(rec["items"]):
            if line["item_id"] != item["id"]:
                continue
            cut = min(excess, line["qty"])
            line["qty"] -= cut
            excess -= cut
            if line["qty"] <= 0:
                rec["items"].remove(line)
        rec["amount"] = _total(rec["items"])
    sim.records[:] = [r for r in sim.records if r["type"] != "stock_in" or r["items"]]
    item["stock"] = target + max(excess, 0.0)


def _total(lines: list[dict]) -> float:
    return round(sum(l["qty"] * l["unit_price"] for l in lines), 2)


def _make_customers(rng: np.random.Generator) -> tuple[list[dict], dict[str, str]]:
    customers, personas = [], {}
    for n, (name, nick, persona) in enumerate(CUSTOMER_NAMES):
        cid = f"c_{n + 1}"
        phone = "+923" + "".join(str(int(x)) for x in rng.integers(0, 10, size=9))
        customers.append({"id": cid, "name": name, "nickname": nick, "phone": phone,
                          "language": "ur" if rng.random() < 0.15 else "roman_ur", "notes": None})
        personas[cid] = persona
    return customers, personas


def _lines(items: dict, spec: list[tuple[str, float]]) -> list[dict]:
    return [{"item_id": iid, "qty": q, "unit_price": float(items[iid]["sale_price"])} for iid, q in spec]


def _plant_bashir(sim: Sim, cid: str, items: dict, days: list[date], entries: list[dict]) -> None:
    """Reasonable payer historically (1-3 days late); now a large balance 9 days overdue."""
    n = len(days)
    for i in range(2, n - 16, 6):
        basket = _lines(items, [("itm_atta_5kg", 1), ("itm_cheeni_1kg", 2), ("itm_tapal_danedar_95g", 1)])
        rec = sim.record("udhaar", sim.ts(days[i]), items=basket, amount=_total(basket), payment_mode="udhaar",
                         customer_id=cid, promise_date=(days[i] + timedelta(days=5)).isoformat())
        entries.append(rec)
    end = days[-1]
    promise = end - timedelta(days=9)
    big1 = _lines(items, [("itm_atta_10kg", 2), ("itm_dalda_oil_1l", 1), ("itm_cheeni_1kg", 3)])
    big2 = _lines(items, [("itm_chawal_sela_1kg", 2), ("itm_daal_masoor_1kg", 2), ("itm_tapal_danedar_190g", 1),
                          ("itm_surf_excel_1kg", 1)])
    for i, basket in [(n - 16, big1), (n - 14, big2)]:
        sim.record("udhaar", sim.ts(days[i]), items=basket, amount=_total(basket), payment_mode="udhaar",
                   customer_id=cid, promise_date=promise.isoformat())
    sim.reminder_log.append({"id": _uuid(sim.rng), "customer_id": cid, "card_id": None, "tone": "soft",
                             "sent_at": sim.ts(end - timedelta(days=5), hour=11).isoformat(), "outcome": "no_payment"})


def _plant_rafiq(sim: Sim, cid: str, items: dict, days: list[date], entries: list[dict]) -> None:
    """Always pays exactly ~2 days after the promise date. Currently 1 day past his promise."""
    n = len(days)
    for i in range(1, n - 6, 5):
        basket = _lines(items, [("itm_olpers_1l", 2), ("itm_double_roti", 1), ("itm_anday_dozen", 1)])
        rec = sim.record("udhaar", sim.ts(days[i]), items=basket, amount=_total(basket), payment_mode="udhaar",
                         customer_id=cid, promise_date=(days[i] + timedelta(days=4)).isoformat())
        entries.append(rec)  # paid by persona rule "late2_exact"
    basket = _lines(items, [("itm_atta_10kg", 1), ("itm_olpers_1l", 2), ("itm_cheeni_1kg", 2)])
    sim.record("udhaar", sim.ts(days[n - 5]), items=basket, amount=_total(basket), payment_mode="udhaar",
               customer_id=cid, promise_date=(days[-1] - timedelta(days=1)).isoformat())


def _pay(sim: Sim, rec: dict, persona: str, end_date: date) -> None:
    rng = sim.rng
    promise = date.fromisoformat(rec["promise_date"])
    amt = rec["amount"]
    plan: list[tuple[int, float]]  # (delay days vs promise, fraction)
    if persona in ("on_time", "planted_missing_regular"):
        plan = [(int(rng.choice([-1, 0, 0, 0])), 1.0)]
    elif persona == "planted_late2":
        plan = [(2, 1.0)]
    elif persona == "late2":
        plan = [(int(rng.choice([1, 2, 2, 3])), 1.0)]
    elif persona == "partial":
        plan = [(0, 0.5), (int(rng.integers(3, 7)), 0.5)]
    elif persona == "slow":
        plan = [(int(rng.integers(3, 11)), 1.0)]
    elif persona == "planted_defaulter":
        plan = [(int(rng.integers(1, 4)), 1.0)]
    else:
        plan = [(0, 1.0)]
    paid_total = 0.0
    for k, (delay, frac) in enumerate(plan):
        pay_day = promise + timedelta(days=delay)
        if pay_day > end_date:
            break
        amount = round(amt * frac) if k < len(plan) - 1 else round(amt - paid_total, 2)
        paid_total += amount
        sim.record("payment_in", sim.ts(pay_day), amount=float(amount), customer_id=rec["customer_id"],
                   payment_mode="cash")
    # historical reminder for clearly late payers
    last_delay = plan[-1][0]
    if last_delay >= 3 and rng.random() < 0.6:
        sent = promise + timedelta(days=2)
        if sent <= end_date:
            outcome = "paid_within_48h" if last_delay <= 4 else "no_payment"
            sim.reminder_log.append({"id": _uuid(rng), "customer_id": rec["customer_id"], "card_id": None,
                                     "tone": "soft", "sent_at": sim.ts(sent, hour=11).isoformat(),
                                     "outcome": outcome})


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--end-date", default=None, help="last day with data (YYYY-MM-DD); default yesterday PKT")
    ap.add_argument("--weeks", type=int, default=6)
    ap.add_argument("--seed", type=int, default=42)
    ap.add_argument("--shop-id", default="demo_shop")
    ap.add_argument("--out", default=str(HERE / "out" / "demo_shop.json"))
    args = ap.parse_args()
    end = date.fromisoformat(args.end_date) if args.end_date else (datetime.now(PKT).date() - timedelta(days=1))
    shop = generate(end, weeks=args.weeks, seed=args.seed, shop_id=args.shop_id)
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(shop, ensure_ascii=False, indent=1))
    counts: dict[str, int] = {}
    for r in shop["records"]:
        counts[r["type"]] = counts.get(r["type"], 0) + 1
    print(f"wrote {out} | end {end} | items {len(shop['items'])} | customers {len(shop['customers'])} | records {counts}")


if __name__ == "__main__":
    main()
