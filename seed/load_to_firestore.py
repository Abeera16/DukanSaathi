"""Load a generated shop (seed/out/*.json) into Firestore using the plan §13.2 layout.

    GOOGLE_CLOUD_PROJECT=<project> .venv/bin/python seed/load_to_firestore.py seed/out/demo_shop.json
    (auth: `gcloud auth application-default login`; needs `pip install google-cloud-firestore`)

Writes shops/{shop_id} (profile) and its items/customers/suppliers/records/reminder_log
sub-collections. Document ids are the record ids, so re-running is idempotent.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path


COLLECTIONS = ("items", "customers", "suppliers", "records", "reminder_log")


def load(db, shop: dict, shop_id: str | None = None, log=print) -> str:
    """Write one shop into Firestore (or any client with the same API). Returns the shop id."""
    sid = shop_id or shop["shop_id"]
    ref = db.collection("shops").document(sid)
    ref.set({"profile": shop["profile"], **shop["profile"]})
    for name in COLLECTIONS:
        docs = shop.get(name) or []
        batch, n = db.batch(), 0
        for d in docs:
            batch.set(ref.collection(name).document(d["id"]), d)
            n += 1
            if n % 450 == 0:  # Firestore batch limit is 500 writes
                batch.commit()
                batch = db.batch()
        batch.commit()
        log(f"  {name}: {len(docs)} written")
    return sid


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("path", nargs="?", default=str(Path(__file__).parent / "out" / "demo_shop.json"))
    ap.add_argument("--shop-id", default=None)
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    shop = json.loads(Path(args.path).read_text())
    sid = args.shop_id or shop["shop_id"]
    print(f"shop {sid}: " + ", ".join(f"{k}={len(shop.get(k) or [])}" for k in COLLECTIONS))
    if args.dry_run:
        return

    from google.cloud import firestore

    load(firestore.Client(), shop, sid)


if __name__ == "__main__":
    main()
