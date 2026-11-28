"""Mashwara: the nightly advisor agent (plan §6.2).

Claude Haiku 5.5 (low effort; Sonnet 5.5 as fallback) investigates the shop with read-only analytics tools and submits up to
5 candidate cards. Each submitted card is checked by Jaanch immediately; failures go back
to Mashwara with a fix_hint (max 2 retries per card), then are dropped and logged.
"""

from __future__ import annotations

from datetime import timedelta
from pathlib import Path
from typing import Any, Callable

from pydantic import ValidationError

from tools.analytics import EvidenceStore, ShopData, call_tool, claude_tool_defs
from tools.analytics.registry import MASHWARA_TOOLS

from . import jaanch
from .cards import ActionCard, CardAction, Evidence, Target, evidence_slice, impact_from_evidence, wa_link
from .runtime import MODEL_PRIMARY, AgentRun, ToolOutcome, run_agent

PROMPT = (Path(__file__).parent / "prompts" / "mashwara.md").read_text()
MAX_CANDIDATES = 6
MAX_RETRIES = 2
WEEKDAYS_UR = ["Peer", "Mangal", "Budh", "Jumeraat", "Jumma", "Hafta", "Itwaar"]

SUBMIT_CARDS_TOOL = {
    "name": "submit_cards",
    "description": "Submit candidate action cards for the owner. Each card is checked immediately; "
                   "the result lists which passed and which failed with a fix_hint.",
    "input_schema": {
        "type": "object",
        "additionalProperties": False,
        "required": ["cards"],
        "properties": {"cards": {"type": "array", "maxItems": MAX_CANDIDATES, "items": {
            "type": "object",
            "additionalProperties": False,
            "required": ["type", "title_ur", "body_ur", "urgency", "evidence", "target", "action"],
            "properties": {
                "type": {"type": "string", "enum": ["restock", "lost_demand", "order", "price_review", "slow_mover",
                                                    "trend", "missing_regular"]},
                "title_ur": {"type": "string"},
                "body_ur": {"type": "string"},
                "impact_rs": {"type": ["number", "null"], "description": "optional; set by code from the evidence"},
                "urgency": {"type": "string", "enum": ["today", "this_week", "later"]},
                "evidence": {"type": "array", "minItems": 1, "items": {
                    "type": "object", "additionalProperties": False, "required": ["evidence_id", "summary"],
                    "properties": {"evidence_id": {"type": "string"}, "summary": {"type": "string"}}}},
                "target": {"type": "object", "additionalProperties": False, "properties": {
                    "item_id": {"type": "string"}, "supplier_id": {"type": "string"},
                    "customer_id": {"type": "string"}, "category": {"type": "string"}}},
                "action": {"type": "object", "additionalProperties": False, "required": ["kind"], "properties": {
                    "kind": {"type": "string", "enum": ["open_whatsapp", "update_price", "none"]},
                    "message_text": {"type": "string"}, "new_price": {"type": "number"}}},
            }}}},
    },
}


class Submission:
    """State of the submit/check/retry cycle for one Mashwara run."""

    def __init__(self, shop: ShopData, store: EvidenceStore, run_ref: dict, use_stage_b: bool,
                 checker: Callable[[ActionCard, dict], dict] | None = None):
        self.shop, self.store, self.run_ref = shop, store, run_ref
        self.use_stage_b = use_stage_b
        self.checker = checker or (lambda c, ev: jaanch.check(c, ev, use_stage_b=self.use_stage_b))
        self.accepted: list[ActionCard] = []
        self.dropped: list[dict] = []
        self.attempts: dict[str, int] = {}
        self.pending: set[str] = set()
        self.verdicts: list[dict] = []

    @staticmethod
    def slot(c: dict) -> str:
        t = c.get("target") or {}
        key = t.get("item_id") or t.get("supplier_id") or t.get("customer_id") or t.get("category") or c.get("title_ur")
        return f"{c.get('type')}:{key}"

    def build(self, raw: dict) -> ActionCard:
        """Turn the agent's card into a full ActionCard. Raises ValueError with a fixable reason."""
        target = Target(**(raw.get("target") or {}))
        for key, frame in (("item_id", self.shop.items), ("supplier_id", self.shop.suppliers),
                           ("customer_id", self.shop.customers)):
            val = getattr(target, key)
            if val and val not in frame.index:
                raise ValueError(f"target.{key} '{val}' does not exist; use ids exactly as tools returned them")
        if target.category and target.category not in set(self.shop.items["category"].dropna()):
            raise ValueError(f"target.category '{target.category}' does not exist; use the category key from trend_shifts")
        evidence = []
        for e in raw.get("evidence") or []:
            res = self.store.get(e["evidence_id"])
            if res is None:
                raise ValueError(f"evidence_id {e['evidence_id']} was not returned by any tool in this run")
            evidence.append(Evidence(evidence_id=e["evidence_id"], tool=res["tool"], summary=e["summary"],
                                     values=evidence_slice(res, target)))
        act = raw.get("action") or {"kind": "none"}
        kind = act.get("kind", "none")
        if kind == "open_whatsapp":
            sid = target.supplier_id
            if not sid:
                raise ValueError("open_whatsapp needs target.supplier_id (the distributor to message)")
            text = act.get("message_text") or raw["body_ur"]
            action = CardAction(kind="open_whatsapp", payload=wa_link(self.shop.suppliers.at[sid, "phone"], text))
        elif kind == "update_price":
            if not target.item_id or act.get("new_price") is None:
                raise ValueError("update_price needs target.item_id and action.new_price")
            pool = jaanch.evidence_numbers([self.store.get(e.evidence_id) for e in evidence])
            if not jaanch.supported(float(act["new_price"]), pool):
                raise ValueError("new_price must come from a tool field (e.g. price_to_keep_old_margin)")
            action = CardAction(kind="update_price", payload={"item_id": target.item_id,
                                                              "new_price": float(act["new_price"])})
        else:
            action = CardAction()
        return ActionCard(agent="mashwara", type=raw["type"], title_ur=raw["title_ur"].strip(),
                          body_ur=raw["body_ur"].strip(), impact_rs=impact_from_evidence(raw["type"], evidence),
                          urgency=raw["urgency"],
                          evidence=evidence, action=action, target=target, run_id=self.run_ref.get("run_id"))

    def handle(self, inp: dict) -> ToolOutcome:
        cards = inp.get("cards") or []
        results, failed = [], []
        for idx, raw in enumerate(cards):
            slot = self.slot(raw)
            if any(self.slot(c.model_dump()) == slot for c in self.accepted):
                results.append({"index": idx, "status": "duplicate", "note": "already accepted"})
                continue
            if len(self.accepted) >= MAX_CANDIDATES:
                results.append({"index": idx, "status": "ignored", "note": f"already have {MAX_CANDIDATES} cards"})
                continue
            n = self.attempts[slot] = self.attempts.get(slot, 0) + 1
            if n > MAX_RETRIES + 1:
                results.append({"index": idx, "status": "dropped", "note": "no retries left"})
                continue
            try:
                card = self.build(raw)
                verdict = self.checker(card, self.store.items)
            except (ValueError, ValidationError, KeyError) as e:
                card, verdict = None, {"verdict": "fail", "reasons": [str(e)], "stage": "schema",
                                       "fix_hint": "Fix the card fields as described."}
            self.verdicts.append({"slot": slot, "attempt": n, "title": raw.get("title_ur"), **verdict})
            if verdict["verdict"] == "pass" and card is not None:
                card.jaanch = {k: verdict.get(k) for k in ("verdict", "reasons", "model", "stage")}
                card.status = "verified"
                self.accepted.append(card)
                self.pending.discard(slot)
                results.append({"index": idx, "status": "passed", "card_id": card.id})
            else:
                retries_left = MAX_RETRIES + 1 - n
                if retries_left > 0:
                    self.pending.add(slot)
                else:
                    self.pending.discard(slot)
                    self.dropped.append({"slot": slot, "title": raw.get("title_ur"), "reasons": verdict["reasons"]})
                failed.append(slot)
                results.append({"index": idx, "status": "failed", "reasons": verdict["reasons"],
                                "fix_hint": verdict.get("fix_hint"), "retries_left": retries_left})
        done = not self.pending
        msg = ("All cards resolved. You are done; do not call any more tools." if done else
               "Fix the failed cards using the fix_hint and resubmit only those.")
        return ToolOutcome({"results": results, "accepted_total": len(self.accepted), "done": done,
                            "message": msg}, stop=done)


def run_mashwara(shop: ShopData, trigger: str = "manual", use_stage_b: bool = True,
                 client: Any = None, checker: Callable | None = None) -> tuple[list[ActionCard], AgentRun]:
    store = EvidenceStore()
    run_ref: dict = {}
    sub = Submission(shop, store, run_ref, use_stage_b, checker)

    def make(name: str):
        def h(inp: dict) -> ToolOutcome:
            res = call_tool(shop, name, inp, store)
            return ToolOutcome(res, is_error="error" in res, evidence_id=res.get("evidence_id"))
        return h

    handlers = {n: make(n) for n in MASHWARA_TOOLS} | {"submit_cards": sub.handle}
    tomorrow = shop.last_day + timedelta(days=1)
    user = (f"Shop: {shop.profile.get('name', shop.shop_id)} ({shop.profile.get('city', '')}). "
            f"Data covers {shop.data_days} days, last full day {shop.last_day.isoformat()} "
            f"({WEEKDAYS_UR[shop.last_day.weekday()]}). Prepare the actions for tomorrow, "
            f"{tomorrow.isoformat()} ({WEEKDAYS_UR[tomorrow.weekday()]}). Investigate, then call submit_cards.")

    run = run_agent(agent="mashwara", system=PROMPT,
                    tools=claude_tool_defs(MASHWARA_TOOLS) + [SUBMIT_CARDS_TOOL], user_input=user,
                    handlers=handlers, trigger=trigger, max_tool_calls=15, client=client)
    for c in sub.accepted:
        c.run_id = run.run_id
    run.verdicts = sub.verdicts
    run.extra = {"accepted": [c.id for c in sub.accepted], "dropped": sub.dropped,
                 "evidence": store.items}
    return sub.accepted, run
