"""Load the 6-week demo shop into the running app server through its real API.

It does what the phone does: POST /v1/shops (signup), then POST /v1/sync/push with the
catalog, customers, suppliers and all records. The server validates every record and
derives stock itself, exactly as for a real shop. Prints the shop token at the end.

    cd backend && ../.venv/bin/uvicorn app.main:app --port 8000      # terminal 1
    .venv/bin/python seed/push_to_app.py                              # terminal 2 (repo root)

Fast way (seconds), straight into Firestore with the backend/.env Firebase settings:

    .venv/bin/python seed/push_to_app.py --direct

Options: --url (default http://localhost:8000), --seed (default seed/out/demo_shop.json,
generated if missing), --end-date (for generating), --token (continue an interrupted API load),
--direct (skip the API: batched Firestore writes of the same documents). SHOP_SIGNUP_KEY is read
from backend/.env.

Two differences from the JSON file, both because of how the real API works:
- Opening stock: the generator starts every item with stock that no record explains, and the
  server derives stock from records only. One "opening stock" stock_in record (no supplier,
  one hour before the first record) adds it, so the server's stock equals the seed's.
- Past collection reminders (reminder_log) are written by the server when the owner sends a
  reminder, so there is no API to upload them. Wasooli starts with no reminder history.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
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


def push(client: Any, payload: dict, signup_key: str = "", log=print, token: str | None = None) -> dict:
    """client: anything with .post(path, json=, headers=) returning a response (httpx.Client, TestClient).

    token: continue an earlier, interrupted load into that shop instead of creating a new one.
    Pushing the same records again is safe: the server keeps the first copy of each record id.
    """
    if token:
        r = client.get("/v1/shop", headers={"X-Shop-Token": token})
        if r.status_code != 200:
            raise SystemExit(f"that token is not valid on this server ({r.status_code}): {r.text[:200]}")
        shop_id = r.json().get("id")
        log(f"continuing shop {shop_id}")
    else:
        r = client.post("/v1/shops", json=payload["profile"],
                        headers={"X-Signup-Key": signup_key} if signup_key else {})
        if r.status_code != 201:
            raise SystemExit(f"shop signup failed ({r.status_code}): {r.text[:300]}")
        shop_id, token = r.json()["shop_id"], r.json()["token"]
        log(f"created shop {shop_id}\n  token: {token}\n  (if this stops early, rerun with --token <token> to continue)")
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


def direct_docs(payload: dict, wake_word: str = "dost") -> tuple[str, str, dict[str, Any], dict[str, list[dict]], str]:
    """The documents the API would store for this shop, built locally: (shop_id, token, profile, colls, token_hash).

    Same validation (Esha's models) and same derived stock (app.ledger) as POST /v1/sync/push.
    """
    from app.auth import hash_token, new_shop_id, new_token
    from app.datastore.base import now_ms
    from app.models import Customer, Item, Record, ShopCreateRequest, Supplier

    shop_id, token = new_shop_id(), new_token()
    body = ShopCreateRequest.model_validate(payload["profile"])
    profile = {**body.dump(), "id": shop_id, "stt_language": "ur", "wake_word": body.wake_word or wake_word,
               "config": {"max_promise_days": 120}, "created_at": now_ms()}
    records = [Record.model_validate(r).dump() for r in payload["records"]]
    stock = stock_by_item(records)
    items = [{**Item.model_validate(i).dump(), "stock_qty": float(stock.get(i["id"], 0))} for i in payload["items"]]
    colls = {"items": items,
             "customers": [Customer.model_validate(c).dump() for c in payload["customers"]],
             "suppliers": [Supplier.model_validate(s).dump() for s in payload["suppliers"]],
             "records": records}
    return shop_id, token, profile, colls, hash_token(token)


def push_direct(payload: dict, log=print) -> dict:
    """Fast load: write the documents straight to Firestore in batches of 500 (seconds, not minutes).

    Uses the Firebase settings in backend/.env. Writes exactly what the API would have stored, so the
    server (local or Render) reads the shop like any other.
    """
    from google.cloud import firestore
    from google.oauth2 import service_account

    from app.config import Settings

    s = Settings()
    creds, project = None, s.firestore_project_id or None
    if s.firebase_credentials_json:
        info = json.loads(s.firebase_credentials_json)
        creds, project = service_account.Credentials.from_service_account_info(info), project or info.get("project_id")
    elif s.firebase_credentials_file:
        creds = service_account.Credentials.from_service_account_file(s.firebase_credentials_file)
        project = project or creds.project_id
    db = firestore.Client(project=project, credentials=creds)

    shop_id, token, profile, colls, token_hash = direct_docs(payload, s.default_wake_word)
    shop_ref = db.collection("shops").document(shop_id)
    clock = int(time.time() * 1000)
    ops = [(shop_ref, profile), (db.collection("shop_tokens").document(token_hash), {"shop_id": shop_id})]
    for coll, docs in colls.items():
        for d in docs:
            clock += 1  # strictly increasing, like the server's own stamps
            ops.append((shop_ref.collection(coll).document(d["id"]), {**d, "server_updated_at": clock}))
    for i in range(0, len(ops), 500):  # Firestore allows 500 writes per batch
        batch = db.batch()
        for ref, doc in ops[i:i + 500]:
            batch.set(ref, doc)
        batch.commit()
        log(f"  written {min(i + 500, len(ops))}/{len(ops)}")
    return {"shop_id": shop_id, "token": token, "rejected": {}}


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--url", default="http://localhost:8000")
    ap.add_argument("--seed", default=str(ROOT / "seed" / "out" / "demo_shop.json"))
    ap.add_argument("--end-date", default="2026-11-27")
    ap.add_argument("--token", help="continue loading into an existing shop (after an interrupted run)")
    ap.add_argument("--direct", action="store_true",
                    help="fast: write straight to Firestore (backend/.env settings) instead of through the API")
    args = ap.parse_args()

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

    if args.direct:
        print(f"writing {len(payload['items'])} items, {len(payload['customers'])} customers, "
              f"{len(payload['records'])} records straight to Firestore …")
        out = push_direct(payload)
    else:
        print(f"pushing {len(payload['items'])} items, {len(payload['customers'])} customers, "
              f"{len(payload['records'])} records to {args.url} …")
        # Firestore writes are sequential on the server: one batch can take a few minutes. No read timeout.
        with httpx.Client(base_url=args.url, timeout=httpx.Timeout(30.0, read=None)) as c:
            out = push(c, payload, os.getenv("SHOP_SIGNUP_KEY", ""), token=args.token)
    bad = sum(len(v) for v in out["rejected"].values())
    print(f"\nshop_id : {out['shop_id']}\ntoken   : {out['token']}\nrejected: {bad}")
    for kind, rows in out["rejected"].items():
        for row in rows[:5]:
            print(f"  {kind}: {row}")
    print(f"\nOpen the owner console (the token is saved in that browser):\n  {args.url}/ui/#token={out['token']}")
    if args.direct:
        print("The shop is in Firestore: any server using it (local with STORE_BACKEND=firestore, or Render) shows it.")
    else:
        print("If the server uses STORE_BACKEND=memory, the shop is gone after a restart: run this again.")


if __name__ == "__main__":
    main()
