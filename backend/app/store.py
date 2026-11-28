"""Storage for agent outputs: action cards, briefings, agent run traces, reminder log.

Single-writer rule (plan §11): the server never writes shop records (sales, udhaar...).
It writes only agent outputs, plus reminder_log entries when the owner executes a
collection card.

STORE=local     (default) JSON files under backend/.localdata/<shop_id>/, shop records read
                from the seed file (SEED_SHOP_PATH) — for dev, tests and offline demos.
STORE=firestore shops/{shopId}/actions, briefings/{date}, agent_runs/{runId}, reminder_log/{id}.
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


_store: Store | None = None


def get_store() -> Store:
    global _store
    if _store is None:
        _store = FirestoreStore() if os.getenv("STORE", "local") == "firestore" else LocalStore()
    return _store
