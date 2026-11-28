"""Udhaar (credit) ledger, customer payment profiles, reminders and missing regulars (plan §8).

Ledger: payments are applied FIFO to the customer's oldest open udhaar entries.
An entry "closes" on the day its remaining amount reaches zero; delay = close − promise.

Recovery probability (used only to rank collection cards, never shown as a score):
Beta-smoothed on-time rate — prior centred on the shop-wide on-time rate with the
strength of PRIOR_STRENGTH pseudo-entries, updated with this customer's closed entries.
"""

from __future__ import annotations

from datetime import date, timedelta

import numpy as np
import pandas as pd

from .common import r2, result, rs
from .data import ShopData

PRIOR_STRENGTH = 4.0
EPS = 0.5  # rupees


def ledger(shop: ShopData) -> dict[str, dict]:
    if "ledger" in shop.cache:
        return shop.cache["ledger"]
    events = pd.concat([shop.udhaar.assign(kind="udhaar"), shop.payments.assign(kind="payment")])
    events = events.sort_values("ts")
    out: dict[str, dict] = {}
    for cid, g in events.groupby("customer_id"):
        entries: list[dict] = []
        open_q: list[dict] = []
        payments: list[dict] = []
        credit = 0.0
        for ev in g.itertuples(index=False):
            amt = float(ev.amount or 0)
            if ev.kind == "udhaar":
                promise = date.fromisoformat(ev.promise_date) if isinstance(ev.promise_date, str) else None
                e = {"record_id": ev.id, "date": ev.day, "amount": amt, "remaining": amt,
                     "promise_date": promise, "closed_on": None}
                if credit > 0:  # advance payment covers it
                    used = min(credit, amt)
                    e["remaining"] -= used
                    credit -= used
                    if e["remaining"] <= EPS:
                        e["remaining"], e["closed_on"] = 0.0, ev.day
                entries.append(e)
                if e["closed_on"] is None:
                    open_q.append(e)
            else:
                payments.append({"record_id": ev.id, "date": ev.day, "amount": amt})
                left = amt
                while left > EPS and open_q:
                    e = open_q[0]
                    used = min(left, e["remaining"])
                    e["remaining"] -= used
                    left -= used
                    if e["remaining"] <= EPS:
                        e["remaining"], e["closed_on"] = 0.0, ev.day
                        open_q.pop(0)
                credit += max(left, 0.0)
        for e in entries:
            if e["closed_on"] and e["promise_date"]:
                e["delay_days"] = (e["closed_on"] - e["promise_date"]).days
            else:
                e["delay_days"] = None
        balance = sum(e["remaining"] for e in entries) - credit
        visit_days = sorted(set(g["day"]))
        out[str(cid)] = {"entries": entries, "open": [e for e in entries if e["remaining"] > EPS],
                         "payments": payments, "balance": balance, "visit_days": visit_days}
    shop.cache["ledger"] = out
    return out


def _shop_on_time_rate(shop: ShopData) -> float:
    closed = [e for c in ledger(shop).values() for e in c["entries"] if e["delay_days"] is not None]
    if not closed:
        return 0.7  # weak neutral prior only used before any history exists
    return float(np.mean([e["delay_days"] <= 0 for e in closed]))


def _due_info(shop: ShopData, cid: str) -> dict | None:
    c = ledger(shop).get(cid)
    if not c or c["balance"] <= EPS or not c["open"]:
        return None
    dated = [e for e in c["open"] if e["promise_date"]]
    oldest = min((e["promise_date"] for e in dated), default=None)
    overdue_amt = sum(e["remaining"] for e in dated if e["promise_date"] < shop.today)
    return {"balance": c["balance"], "oldest_promise": oldest,
            "days_overdue": (shop.today - oldest).days if oldest else None, "overdue_amount": overdue_amt}


def _customer_row(shop: ShopData, cid: str) -> dict:
    row = shop.customers.loc[cid] if cid in shop.customers.index else {}
    return {"customer_id": cid, "name": shop.customer_label(cid),
            "phone": row.get("phone") if hasattr(row, "get") else None,
            "language": row.get("language") if hasattr(row, "get") else None}


def _reminders(shop: ShopData, cid: str) -> pd.DataFrame:
    rl = shop.reminders
    return rl[rl["customer_id"] == cid] if not rl.empty else rl


# ---------------------------------------------------------------- tools
def udhaar_overview(shop: ShopData) -> dict:
    args: dict = {}
    led = ledger(shop)
    overdue, due_today, due_tomorrow = [], [], []
    total = 0.0
    n_bal = 0
    for cid in led:
        info = _due_info(shop, cid)
        if not info:
            continue
        total += info["balance"]
        n_bal += 1
        base = _customer_row(shop, cid) | {"balance_rs": rs(info["balance"]),
                                           "promise_date": info["oldest_promise"],
                                           "days_overdue": info["days_overdue"]}
        if info["oldest_promise"] is None:
            continue
        if info["oldest_promise"] < shop.today:
            overdue.append(base)
        elif info["oldest_promise"] == shop.today:
            due_today.append(base)
        elif info["oldest_promise"] == shop.today + timedelta(days=1):
            due_tomorrow.append(base)
    overdue.sort(key=lambda r: r["balance_rs"], reverse=True)
    wk_start = shop.today - timedelta(days=6)
    pay = shop.payments
    recovered = float(pay.loc[pay["day"] >= wk_start, "amount"].sum())
    new = float(shop.udhaar.loc[shop.udhaar["day"] >= wk_start, "amount"].sum())
    data = {"total_outstanding_rs": rs(total), "customers_with_balance": n_bal,
            "overdue": overdue, "overdue_total_rs": rs(sum(r["balance_rs"] for r in overdue)),
            "due_today": due_today, "due_tomorrow": due_tomorrow,
            "recovered_this_week_rs": rs(recovered), "new_udhaar_this_week_rs": rs(new)}
    return result(shop, "udhaar_overview", args, data, "ok")


def get_due_and_overdue(shop: ShopData) -> dict:
    """Customers with a balance whose oldest promise date is today/tomorrow or already past."""
    args: dict = {}
    rows = []
    for cid in ledger(shop):
        info = _due_info(shop, cid)
        if not info or info["oldest_promise"] is None:
            continue
        if info["oldest_promise"] > shop.today + timedelta(days=1):
            continue
        rem = _reminders(shop, cid)
        since_due = rem[rem["ts"].dt.date >= info["oldest_promise"]] if not rem.empty else rem
        last_rem = rem["ts"].max() if not rem.empty else None
        pays = ledger(shop)[cid]["payments"]
        rows.append(_customer_row(shop, cid) | {
            "balance_rs": rs(info["balance"]), "overdue_amount_rs": rs(info["overdue_amount"]),
            "promise_date": info["oldest_promise"], "days_overdue": info["days_overdue"],
            "reminders_since_due": int(len(since_due)),
            "last_reminder_at": last_rem,
            "hours_since_last_reminder": r2((pd.Timestamp(shop.as_of) - last_rem).total_seconds() / 3600, 1)
            if last_rem is not None else None,
            "last_payment_date": pays[-1]["date"] if pays else None,
        })
    rows.sort(key=lambda r: (r["days_overdue"] or 0, r["balance_rs"]), reverse=True)
    return result(shop, "get_due_and_overdue", args, {"as_of_date": shop.today, "customers": rows}, "ok")


def customer_history(shop: ShopData, customer_id: str) -> dict:
    args = {"customer_id": customer_id}
    cid = shop.resolve_customer(customer_id)
    if cid is None:
        return result(shop, "customer_history", args, {"error": f"customer not found: {customer_id}"}, "low")
    c = ledger(shop).get(cid, {"entries": [], "payments": [], "balance": 0.0})
    timeline = [{"date": e["date"], "kind": "udhaar", "amount_rs": rs(e["amount"]),
                 "promise_date": e["promise_date"], "closed_on": e["closed_on"], "delay_days": e["delay_days"]}
                for e in c["entries"]]
    timeline += [{"date": p["date"], "kind": "payment", "amount_rs": rs(p["amount"])} for p in c["payments"]]
    timeline.sort(key=lambda r: r["date"])
    data = _customer_row(shop, cid) | {"balance_rs": rs(c["balance"]), "timeline": timeline[-25:],
                                       "n_events": len(timeline)}
    return result(shop, "customer_history", args, data, "ok" if len(c["entries"]) >= 3 else "low")


def customer_profile(shop: ShopData, customer_id: str) -> dict:
    args = {"customer_id": customer_id}
    cid = shop.resolve_customer(customer_id)
    if cid is None:
        return result(shop, "customer_profile", args, {"error": f"customer not found: {customer_id}"}, "low")
    c = ledger(shop).get(cid, {"entries": [], "payments": [], "balance": 0.0, "visit_days": []})
    closed = [e for e in c["entries"] if e["delay_days"] is not None]
    delays = [e["delay_days"] for e in closed]
    on_time = sum(d <= 0 for d in delays)
    p0 = _shop_on_time_rate(shop)
    recovery = (on_time + PRIOR_STRENGTH * p0) / (len(closed) + PRIOR_STRENGTH)
    rem = _reminders(shop, cid)
    responded = int((rem["outcome"] == "paid_within_48h").sum()) if not rem.empty else 0
    info = _due_info(shop, cid)
    data = _customer_row(shop, cid) | {
        "udhaar_entries": len(c["entries"]), "closed_entries": len(closed),
        "on_time_rate": r2(on_time / len(closed)) if closed else None,
        "median_delay_days": r2(float(np.median(delays))) if delays else None,
        "delays_last_5": delays[-5:],
        "avg_udhaar_rs": rs(float(np.mean([e["amount"] for e in c["entries"]]))) if c["entries"] else None,
        "balance_rs": rs(c["balance"]), "days_overdue": info["days_overdue"] if info else None,
        "recovery_prob": r2(recovery, 3),
        "reminders_sent": int(len(rem)), "reminders_paid_within_48h": responded,
        "last_visit": c["visit_days"][-1] if c["visit_days"] else None,
    }
    return result(shop, "customer_profile", args, data, "ok" if len(closed) >= 3 else "low")


def reminder_log(shop: ShopData, customer_id: str) -> dict:
    args = {"customer_id": customer_id}
    cid = shop.resolve_customer(customer_id)
    if cid is None:
        return result(shop, "reminder_log", args, {"error": f"customer not found: {customer_id}"}, "low")
    rem = _reminders(shop, cid)
    rows = [{"sent_at": r.ts, "tone": r.tone, "outcome": r.outcome} for r in rem.itertuples()] if not rem.empty else []
    last = rem["ts"].max() if not rem.empty else None
    data = {"customer_id": cid, "reminders": rows, "count": len(rows),
            "hours_since_last": r2((pd.Timestamp(shop.as_of) - last).total_seconds() / 3600, 1) if last is not None else None}
    return result(shop, "reminder_log", args, data, "ok")


def customer_activity(shop: ShopData) -> dict:
    """Regular customers absent for more than 2× their own median visit gap."""
    args: dict = {}
    rows = []
    for cid, c in ledger(shop).items():
        days = c["visit_days"]
        if len(days) < 4:
            continue
        gaps = [(b - a).days for a, b in zip(days, days[1:])]
        gap = float(np.median(gaps))
        absent = (shop.today - days[-1]).days
        if absent > 2 * max(gap, 1):
            weeks = max((days[-1] - days[0]).days / 7, 1)
            spend = sum(e["amount"] for e in c["entries"]) / weeks
            rows.append(_customer_row(shop, cid) | {"usual_gap_days": r2(gap), "days_absent": absent,
                                                    "last_visit": days[-1], "avg_weekly_spend_rs": rs(spend),
                                                    "balance_rs": rs(c["balance"])})
    rows.sort(key=lambda r: r["avg_weekly_spend_rs"] or 0, reverse=True)
    return result(shop, "customer_activity", args, {"missing_regulars": rows}, "ok" if shop.data_days >= 21 else "low")
