"""Load the 6-week demo shop into the running app server through its real API.

It does what the phone does: POST /v1/shops (signup), then POST /v1/sync/push with the
catalog, customers, suppliers and all records. The server validates every record and
derives stock itself, exactly as for a real shop. Prints the shop token at the end.

    cd backend && ../.venv/bin/uvicorn app.main:app --port 8000      # terminal 1
    .venv/bin/python seed/push_to_app.py                              # terminal 2 (repo root)

Options: --url (default http://localhost:8000), --seed (default seed/out/demo_shop.json,
generated if missing), --end-date (for generating). SHOP_SIGNUP_KEY is read from backend/.env.

Two differences from the JSON file, both because of how the real API works:
- Opening stock: the generator starts every item with stock that no record explains, and the
  server derives stock from records only. One "opening stock" stock_in record (no supplier,
  one hour before the first record) adds it, so the server's stock equals the seed's.
- Past collection reminders (reminder_log) are written by the server when the owner sends a
  reminder, so there is no API to upload them. Wasooli starts with no reminder history.
"""

from __future__ import annotations

import argparse
import os
import sys
from collections import defaultdict
from datetime import date, datetime
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "backend"))
sys.path.insert(0, str(ROOT / "seed"))

from app.ledger import stock_by_item  # noqa: E402

BATCH = 1000  # the server accepts up to 2000 per collection per push


def ms(ts: Any) -> int:
    if isinstance(ts, (int, float)):
        return int(ts)
    return int(datetime.fromisoformat(str(ts)).timestamp() * 1000)


def opening_stock(shop: dict) -> tuple[dict | None, list[str]]:
    """One stock_in record that makes record-derived stock equal the seed's stock_qty."""
    derived = stock_by_item(shop["records"])
    first_cost: dict[str, float] = {}
    for r in sorted(shop["records"], key=lambda r: ms(r["created_at"])):
        if r["type"] == "stock_in":
            for ln in r.get("items") or []:
                first_cost.setdefault(ln["item_id"], ln.get("unit_cost", ln.get("unit_price")))
    lines, short = [], []
    for it in shop["items"]:
        need = float(it.get("stock_qty") or 0) - float(derived.get(it["id"], 0))
        if need > 1e-9:
            cost = first_cost.get(it["id"], it.get("last_cost"))
            lines.append({"item_id": it["id"], "qty": round(need, 3), **({"unit_cost": cost} if cost else {})})
        elif need < -1e-9:
            short.append(it["id"])
    if not lines:
        return None, short
    t0 = min(ms(r["created_at"]) for r in shop["records"]) - 3_600_000
    return {"id": "opening_stock", "type": "stock_in", "items": lines, "source": "tap",
            "transcript": "opening stock (demo shop)", "created_at": t0}, short


def build_payload(shop: dict) -> dict:
    t0 = min(ms(r["created_at"]) for r in shop["records"]) - 7_200_000
    items = [{**it, "updated_at": ms(it.get("updated_at") or t0)} for it in shop["items"]]
    customers = [{**c, "created_at": ms(c.get("created_at") or t0), "updated_at": ms(c.get("updated_at") or t0)}
                 for c in shop["customers"]]
    suppliers = [{**s, "created_at": ms(s.get("created_at") or t0), "updated_at": ms(s.get("updated_at")
                                                                                     or s.get("created_at") or t0)}
                 for s in shop["suppliers"]]
    opening, short = opening_stock(shop)
    records = ([opening] if opening else []) + [{**r, "created_at": ms(r["created_at"])} for r in shop["records"]]
    p = shop.get("profile") or {}
    return {"profile": {"name": p.get("name", "Demo Kiryana"), "city": p.get("city"), "owner_phone": p.get("owner_phone")},
            "items": items, "customers": customers, "suppliers": suppliers, "records": records,
            "stock_short": short}


def push(client: Any, payload: dict, signup_key: str = "", log=print) -> dict:
    """client: anything with .post(path, json=, headers=) returning a response (httpx.Client, TestClient)."""
    r = client.post("/v1/shops", json=payload["profile"], headers={"X-Signup-Key": signup_key} if signup_key else {})
    if r.status_code != 201:
        raise SystemExit(f"shop signup failed ({r.status_code}): {r.text[:300]}")
    shop_id, token = r.json()["shop_id"], r.json()["token"]
    h = {"X-Shop-Token": token}

    rejected: dict[str, list] = defaultdict(list)
    r = client.post("/v1/sync/push", headers=h, json={k: payload[k] for k in ("items", "customers", "suppliers")})
    r.raise_for_status()
    rejected["entities"] += r.json()["rejected"]
    recs = payload["records"]
    for i in range(0, len(recs), BATCH):
        r = client.post("/v1/sync/push", headers=h, json={"records": recs[i:i + BATCH]})
        r.raise_for_status()
        rejected["records"] += r.json()["rejected"]
        log(f"  records {min(i + BATCH, len(recs))}/{len(recs)}")
    return {"shop_id": shop_id, "token": token, "rejected": dict(rejected)}


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--url", default="http://localhost:8000")
    ap.add_argument("--seed", default=str(ROOT / "seed" / "out" / "demo_shop.json"))
    ap.add_argument("--end-date", default="2026-11-27")
    args = ap.parse_args()

    import json

    import httpx
    from dotenv import load_dotenv

    load_dotenv(ROOT / "backend" / ".env", override=False)
    seed = Path(args.seed)
    if not seed.exists():
        from generate_shop import generate

        seed.parent.mkdir(parents=True, exist_ok=True)
        seed.write_text(json.dumps(generate(date.fromisoformat(args.end_date)), ensure_ascii=False, indent=1))
        print(f"generated {seed}")
    payload = build_payload(json.loads(seed.read_text()))
    if payload["stock_short"]:
        print(f"warning: records already explain more stock than the seed has for {payload['stock_short']}")

    print(f"pushing {len(payload['items'])} items, {len(payload['customers'])} customers, "
          f"{len(payload['records'])} records to {args.url} …")
    with httpx.Client(base_url=args.url, timeout=120) as c:
        out = push(c, payload, os.getenv("SHOP_SIGNUP_KEY", ""))
    bad = sum(len(v) for v in out["rejected"].values())
    print(f"\nshop_id : {out['shop_id']}\ntoken   : {out['token']}\nrejected: {bad}")
    for kind, rows in out["rejected"].items():
        for row in rows[:5]:
            print(f"  {kind}: {row}")
    print(f"\nOpen the owner console (the token is saved in that browser):\n  {args.url}/ui/#token={out['token']}")
    print("The server keeps this shop only while it runs if STORE_BACKEND=memory: run this again after a restart.")


if __name__ == "__main__":
    main()
