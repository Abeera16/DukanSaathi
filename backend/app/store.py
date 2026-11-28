"""Storage for agent outputs: action cards, briefings, agent run traces, reminder log.

Single-writer rule (plan §11): the server never writes shop records (sales, udhaar...).
It writes only agent outputs, plus reminder_log entries when the owner executes a
collection card.

STORE=local     (default) JSON files under backend/.localdata/<shop_id>/, shop records read
                from the seed file (SEED_SHOP_PATH) — for dev, tests and offline demos.
STORE=firestore shops/{shopId}/actions, briefings/{date}, agent_runs/{runId}, reminder_log/{id}.
DatastoreStore  used by app/main.py (production): the same calls on top of Esha's app.datastore,
                so agents and Munshi share one store.
"""

from __future__ import annotations

import json
import os
import threading
import uuid
from datetime import datetime
from pathlib import Path
from typing import Any, Protocol

from tools.analytics import PKT, ShopData, load_from_firestore

BACKEND = Path(__file__).resolve().parents[1]
DEFAULT_SEED = BACKEND.parent / "seed" / "out" / "demo_shop.json"


class Store(Protocol):
    def load_shop(self, shop_id: str, as_of: datetime | None = None) -> ShopData: ...
    def list_shop_ids(self) -> list[str]: ...
    def save_cards(self, shop_id: str, cards: list[dict]) -> None: ...
    def list_actions(self, shop_id: str, status: str | None = None) -> list[dict]: ...
    def get_action(self, shop_id: str, card_id: str) -> dict | None: ...
    def update_action(self, shop_id: str, card_id: str, fields: dict) -> dict | None: ...
    def save_briefing(self, shop_id: str, day: str, briefing: dict) -> None: ...
    def get_briefing(self, shop_id: str, day: str) -> dict | None: ...
    def save_agent_run(self, shop_id: str, run: dict) -> None: ...
    def get_agent_run(self, shop_id: str, run_id: str) -> dict | None: ...
    def list_agent_runs(self, shop_id: str, limit: int = 10) -> list[dict]: ...
    def add_reminder(self, shop_id: str, entry: dict) -> None: ...


def _now() -> str:
    return datetime.now(PKT).isoformat()


class LocalStore:
    def __init__(self, root: Path | None = None, seed_path: Path | None = None):
        def resolve(p: str | Path) -> Path:  # relative paths in .env are relative to the project root
            p = Path(p)
            return p if p.is_absolute() else BACKEND.parent / p

        self.root = resolve(root or os.getenv("LOCAL_STORE_DIR", BACKEND / ".localdata"))
        self.seed_path = resolve(seed_path or os.getenv("SEED_SHOP_PATH", DEFAULT_SEED))
        self._lock = threading.Lock()

    # ---- files
    def _path(self, shop_id: str, name: str) -> Path:
        p = self.root / shop_id / f"{name}.json"
        p.parent.mkdir(parents=True, exist_ok=True)
        return p

    def _read(self, shop_id: str, name: str, default: Any) -> Any:
        p = self._path(shop_id, name)
        return json.loads(p.read_text()) if p.exists() else default

    def _write(self, shop_id: str, name: str, data: Any) -> None:
        p = self._path(shop_id, name)
        tmp = p.with_suffix(".tmp")
        tmp.write_text(json.dumps(data, ensure_ascii=False, indent=1, default=str))
        tmp.replace(p)

    # ---- shop records (read-only here)
    def load_shop(self, shop_id: str, as_of: datetime | None = None) -> ShopData:
        raw = json.loads(self.seed_path.read_text())
        raw["shop_id"] = shop_id
        raw["reminder_log"] = (raw.get("reminder_log") or []) + self._read(shop_id, "reminder_log", [])
        return ShopData(raw, as_of=as_of)

    def list_shop_ids(self) -> list[str]:
        return [os.getenv("DEMO_SHOP_ID", "demo_shop")]

    # ---- actions
    def save_cards(self, shop_id: str, cards: list[dict]) -> None:
        with self._lock:
            cur = self._read(shop_id, "actions", {})
            for c in cards:
                cur[c["id"]] = c
            self._write(shop_id, "actions", cur)

    def list_actions(self, shop_id: str, status: str | None = None) -> list[dict]:
        cards = list(self._read(shop_id, "actions", {}).values())
        if status:
            cards = [c for c in cards if c.get("status") == status]
        return sorted(cards, key=lambda c: c.get("created_at", ""), reverse=True)

    def get_action(self, shop_id: str, card_id: str) -> dict | None:
        return self._read(shop_id, "actions", {}).get(card_id)

    def update_action(self, shop_id: str, card_id: str, fields: dict) -> dict | None:
        with self._lock:
            cur = self._read(shop_id, "actions", {})
            if card_id not in cur:
                return None
            cur[card_id] = {**cur[card_id], **fields, "updated_at": _now()}
            self._write(shop_id, "actions", cur)
            return cur[card_id]

    # ---- briefings, runs, reminders
    def save_briefing(self, shop_id: str, day: str, briefing: dict) -> None:
        with self._lock:
            cur = self._read(shop_id, "briefings", {})
            cur[day] = briefing
            self._write(shop_id, "briefings", cur)

    def get_briefing(self, shop_id: str, day: str) -> dict | None:
        return self._read(shop_id, "briefings", {}).get(day)

    def save_agent_run(self, shop_id: str, run: dict) -> None:
        p = self.root / shop_id / "agent_runs" / f"{run['run_id']}.json"
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(json.dumps(run, ensure_ascii=False, indent=1, default=str))

    def get_agent_run(self, shop_id: str, run_id: str) -> dict | None:
        p = self.root / shop_id / "agent_runs" / f"{run_id}.json"
        return json.loads(p.read_text()) if p.exists() else None

    def list_agent_runs(self, shop_id: str, limit: int = 10) -> list[dict]:
        files = sorted((self.root / shop_id / "agent_runs").glob("*.json"), key=lambda f: f.stat().st_mtime,
                       reverse=True)
        return [json.loads(f.read_text()) for f in files[:limit]]

    def add_reminder(self, shop_id: str, entry: dict) -> None:
        with self._lock:
            cur = self._read(shop_id, "reminder_log", [])
            cur.append({"id": f"rm_{uuid.uuid4().hex[:10]}", **entry})
            self._write(shop_id, "reminder_log", cur)


class FirestoreStore:
    def __init__(self, client: Any = None):
        from google.cloud import firestore

        self.db = client or firestore.Client()

    def _shop(self, shop_id: str):
        return self.db.collection("shops").document(shop_id)

    def load_shop(self, shop_id: str, as_of: datetime | None = None) -> ShopData:
        return load_from_firestore(shop_id, as_of=as_of, client=self.db)

    def list_shop_ids(self) -> list[str]:
        return [d.id for d in self.db.collection("shops").stream()]

    def save_cards(self, shop_id: str, cards: list[dict]) -> None:
        batch = self.db.batch()
        for c in cards:
            batch.set(self._shop(shop_id).collection("actions").document(c["id"]), c)
        batch.commit()

    def list_actions(self, shop_id: str, status: str | None = None) -> list[dict]:
        q = self._shop(shop_id).collection("actions")
        if status:
            q = q.where("status", "==", status)
        return sorted((d.to_dict() for d in q.stream()), key=lambda c: c.get("created_at", ""), reverse=True)

    def get_action(self, shop_id: str, card_id: str) -> dict | None:
        d = self._shop(shop_id).collection("actions").document(card_id).get()
        return d.to_dict() if d.exists else None

    def update_action(self, shop_id: str, card_id: str, fields: dict) -> dict | None:
        ref = self._shop(shop_id).collection("actions").document(card_id)
        if not ref.get().exists:
            return None
        ref.update({**fields, "updated_at": _now()})
        return ref.get().to_dict()

    def save_briefing(self, shop_id: str, day: str, briefing: dict) -> None:
        self._shop(shop_id).collection("briefings").document(day).set(briefing)

    def get_briefing(self, shop_id: str, day: str) -> dict | None:
        d = self._shop(shop_id).collection("briefings").document(day).get()
        return d.to_dict() if d.exists else None

    def save_agent_run(self, shop_id: str, run: dict) -> None:
        self._shop(shop_id).collection("agent_runs").document(run["run_id"]).set(
            json.loads(json.dumps(run, default=str)))

    def get_agent_run(self, shop_id: str, run_id: str) -> dict | None:
        d = self._shop(shop_id).collection("agent_runs").document(run_id).get()
        return d.to_dict() if d.exists else None

    def list_agent_runs(self, shop_id: str, limit: int = 10) -> list[dict]:
        from google.cloud import firestore

        q = (self._shop(shop_id).collection("agent_runs")
             .order_by("started_at", direction=firestore.Query.DESCENDING).limit(limit))
        return [d.to_dict() for d in q.stream()]

    def add_reminder(self, shop_id: str, entry: dict) -> None:
        rid = f"rm_{uuid.uuid4().hex[:10]}"
        self._shop(shop_id).collection("reminder_log").document(rid).set({"id": rid, **entry})


class DatastoreStore:
    """The production store: Uswa's sync interface over Esha's async app.datastore (memory or Firestore).

    app/main.py installs it at startup, so the advisor agents read the same shops, items and records
    that the phone syncs and Munshi writes, and their cards and traces land in the same place.
    The routes and agent jobs are sync code running in FastAPI's thread pool; each call is
    scheduled on the app's event loop (where the async Firestore client lives) and awaited here.
    """

    MAX_EXTRA_CHARS = 600_000  # Firestore documents are limited to 1 MiB

    SHOP_COLLS = ("items", "customers", "suppliers", "records", "reminder_log")

    def __init__(self, datastore: Any, loop: Any, timeout_s: float = 60.0):
        self.ds, self.loop, self.timeout_s = datastore, loop, timeout_s
        # Per-shop copy of the shop collections. Every write stamps server_updated_at, so after the
        # first full read only documents changed since the last read are fetched (Firestore's free
        # plan allows 50k reads/day; a full read of the demo shop is ~3,500). These collections are
        # never deleted from (mistakes are fixed with reversal records), so merging by id is exact.
        self._cache: dict[str, dict[str, Any]] = {}
        self._locks: dict[str, threading.Lock] = {}
        self._locks_guard = threading.Lock()

    def _run(self, coro):
        import asyncio

        try:
            running = asyncio.get_running_loop()
        except RuntimeError:
            running = None
        if running is self.loop:
            coro.close()
            raise RuntimeError("DatastoreStore is sync: call it from a worker thread, not from the event loop")
        return asyncio.run_coroutine_threadsafe(coro, self.loop).result(self.timeout_s)

    # ---- shop records (read-only here; the phone and Munshi write them)
    def load_shop(self, shop_id: str, as_of: datetime | None = None) -> ShopData:
        with self._locks_guard:
            lock = self._locks.setdefault(shop_id, threading.Lock())
        with lock:
            cached = self._cache.get(shop_id) or {"docs": {c: {} for c in self.SHOP_COLLS},
                                                  "since": dict.fromkeys(self.SHOP_COLLS)}

            async def refresh() -> dict:
                profile = await self.ds.get_shop(shop_id) or {}
                for c in self.SHOP_COLLS:
                    for d in await self.ds.list(shop_id, c, since_ms=cached["since"][c]):  # since=None: all
                        cached["docs"][c][d["id"]] = d
                        ts = d.get("server_updated_at")
                        if ts is not None and (cached["since"][c] is None or ts > cached["since"][c]):
                            cached["since"][c] = ts
                return profile

            profile = self._run(refresh())
            self._cache[shop_id] = cached
            raw = {"shop_id": shop_id, "profile": profile.get("profile", profile),
                   **{c: list(cached["docs"][c].values()) for c in self.SHOP_COLLS}}
        return ShopData(json.loads(json.dumps(raw)), as_of=as_of)  # a private copy for this run

    def list_shop_ids(self) -> list[str]:
        return self._run(self.ds.list_shop_ids())

    # ---- actions
    def save_cards(self, shop_id: str, cards: list[dict]) -> None:
        async def put_all() -> None:
            for c in cards:
                await self.ds.put(shop_id, "actions", c["id"], json.loads(json.dumps(c, default=str)))

        self._run(put_all())

    def list_actions(self, shop_id: str, status: str | None = None) -> list[dict]:
        cards = self._run(self.ds.list(shop_id, "actions"))
        if status:
            cards = [c for c in cards if c.get("status") == status]
        return sorted(cards, key=lambda c: c.get("created_at", ""), reverse=True)

    def get_action(self, shop_id: str, card_id: str) -> dict | None:
        return self._run(self.ds.get(shop_id, "actions", card_id))

    def update_action(self, shop_id: str, card_id: str, fields: dict) -> dict | None:
        cur = self.get_action(shop_id, card_id)
        if cur is None:
            return None
        cur.pop("server_updated_at", None)
        return self._run(self.ds.put(shop_id, "actions", card_id, {**cur, **fields, "updated_at": _now()}))

    # ---- briefings, runs, reminders
    def save_briefing(self, shop_id: str, day: str, briefing: dict) -> None:
        self._run(self.ds.put(shop_id, "briefings", day, json.loads(json.dumps(briefing, default=str))))

    def get_briefing(self, shop_id: str, day: str) -> dict | None:
        return self._run(self.ds.get(shop_id, "briefings", day))

    def save_agent_run(self, shop_id: str, run: dict) -> None:
        # Same shape as Munshi's traces: nested data as JSON strings (Firestore rejects nested arrays).
        doc = json.loads(json.dumps({k: v for k, v in run.items() if k not in ("steps", "extra")}, default=str))
        doc["id"] = run["run_id"]
        doc["steps_json"] = json.dumps(run.get("steps", []), ensure_ascii=False, default=str)
        extra = json.dumps(run.get("extra", {}), ensure_ascii=False, default=str)
        if len(extra) > self.MAX_EXTRA_CHARS:
            extra, doc["extra_truncated"] = "{}", True
        doc["extra_json"] = extra
        self._run(self.ds.put(shop_id, "agent_runs", run["run_id"], doc))

    @staticmethod
    def _decode_run(doc: dict) -> dict:
        if "steps_json" in doc:
            doc["steps"] = json.loads(doc.pop("steps_json"))
        if "extra_json" in doc:
            doc["extra"] = json.loads(doc.pop("extra_json"))
        return doc

    def get_agent_run(self, shop_id: str, run_id: str) -> dict | None:
        doc = self._run(self.ds.get(shop_id, "agent_runs", run_id))
        return self._decode_run(doc) if doc else None

    def list_agent_runs(self, shop_id: str, limit: int = 10) -> list[dict]:
        # Advisor runs carry started_at (ISO); Munshi traces carry created_at (epoch ms). Newest first.
        runs = self._run(self.ds.list(shop_id, "agent_runs"))
        runs.sort(key=lambda r: r.get("server_updated_at", 0), reverse=True)
        return [self._decode_run(r) for r in runs[:limit]]

    def add_reminder(self, shop_id: str, entry: dict) -> None:
        rid = f"rm_{uuid.uuid4().hex[:10]}"
        self._run(self.ds.put(shop_id, "reminder_log", rid, {"id": rid, **entry}))


_store: Store | None = None


def set_store(store: Store | None) -> None:
    """app/main.py calls this at startup with a DatastoreStore; None resets to the env default."""
    global _store
    _store = store


def get_store() -> Store:
    global _store
    if _store is None:
        _store = FirestoreStore() if os.getenv("STORE", "local") == "firestore" else LocalStore()
    return _store
