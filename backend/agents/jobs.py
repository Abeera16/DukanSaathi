"""Orchestration of the scheduled agent runs (plan §7.1).

nightly (23:30, Cloud Scheduler or "Run now"): Mashwara → Jaanch → Khareedari → Jaanch → briefing
          (with_collection=True also runs Wasooli, for the demo's single "Run agents" tap)
morning (07:30): Wasooli → Jaanch → briefing refresh
"""

from __future__ import annotations

from datetime import datetime
from typing import Any

from app.store import Store, get_store
from tools.analytics import PKT

from .briefing import build_briefing, default_tts
from .cards import ActionCard
from .khareedari import run_khareedari
from .mashwara import run_mashwara
from .wasooli import run_wasooli


def _expire_old(store: Store, shop_id: str, agent: str) -> int:
    """Cards the owner never acted on are replaced by tonight's fresh ones."""
    n = 0
    for c in store.list_actions(shop_id, status="verified"):
        if c.get("agent") == agent:
            store.update_action(shop_id, c["id"], {"status": "expired"})
            n += 1
    return n


def _persist(store: Store, shop_id: str, cards: list[ActionCard], run: Any, agent: str) -> dict:
    expired = _expire_old(store, shop_id, agent) if not run.error or cards else 0
    store.save_cards(shop_id, [c.model_dump() for c in cards])
    store.save_agent_run(shop_id, run.to_dict())
    return {"agent": agent, "run_id": run.run_id, "cards": len(cards), "expired_old": expired,
            "error": run.error, "latency_ms": run.latency_ms, "tokens": run.tokens,
            "rejected": sum(1 for v in run.verdicts if v.get("verdict") == "fail")}


def _briefing(store: Store, shop_id: str, shop, tts, runs: list[dict]) -> dict | None:
    current = store.list_actions(shop_id, status="verified")
    if not current and any(r["error"] for r in runs):
        return None  # don't tell the owner "all is well" when the agents never actually ran
    b = build_briefing(shop, current, tts=tts)
    store.save_briefing(shop_id, b["date"], b)
    return b


def run_nightly(shop_id: str, as_of: datetime | None = None, with_collection: bool = False,
                use_stage_b: bool = True, store: Store | None = None, tts: Any = "default",
                client: Any = None) -> dict:
    store = store or get_store()
    tts = default_tts() if tts == "default" else tts
    shop = store.load_shop(shop_id, as_of=as_of)
    out: dict = {"shop_id": shop_id, "as_of": shop.as_of.isoformat(), "runs": []}
    cards, run = run_mashwara(shop, trigger="nightly", use_stage_b=use_stage_b, client=client)
    out["runs"].append(_persist(store, shop_id, cards, run, "mashwara"))
    kcards, krun = run_khareedari(shop, trigger="nightly", use_stage_b=use_stage_b, client=client)
    out["runs"].append(_persist(store, shop_id, kcards, krun, "khareedari"))
    if with_collection:
        wcards, wrun = run_wasooli(shop, trigger="nightly", use_stage_b=use_stage_b, client=client)
        out["runs"].append(_persist(store, shop_id, wcards, wrun, "wasooli"))
    out["briefing"] = _briefing(store, shop_id, shop, tts, out["runs"])
    return out


def run_morning(shop_id: str, as_of: datetime | None = None, use_stage_b: bool = True,
                store: Store | None = None, tts: Any = "default", client: Any = None) -> dict:
    store = store or get_store()
    tts = default_tts() if tts == "default" else tts
    shop = store.load_shop(shop_id, as_of=as_of)
    cards, run = run_wasooli(shop, trigger="morning", use_stage_b=use_stage_b, client=client)
    out = {"shop_id": shop_id, "as_of": shop.as_of.isoformat(),
           "runs": [_persist(store, shop_id, cards, run, "wasooli")]}
    out["briefing"] = _briefing(store, shop_id, shop, tts, out["runs"])
    return out


def now_pkt() -> datetime:
    return datetime.now(PKT)
