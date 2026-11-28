"""Wasooli: the udhaar collection agent (plan §6.4).

Claude Haiku 5.5 (low effort; Sonnet 5.5 as fallback) decides per due/overdue customer: remind_now (with tone) / wait / escalate_to_owner,
and drafts the WhatsApp message. Guardrails are enforced in code, not only in the prompt:
  * at most one reminder per customer per `reminder_gap_hours` (default 48)
  * at most `max_reminders` (default 3) reminders per due date, then escalate to the owner
  * no message sent during quiet hours (the card carries `send_after`)
Each card is checked by Jaanch before it is kept. Impact = balance × recovery probability,
computed in code and stored as its own evidence entry.
"""

from __future__ import annotations

from datetime import datetime, time
from pathlib import Path
from typing import Any, Callable

from pydantic import ValidationError

from tools.analytics import EvidenceStore, ShopData, call_tool, claude_tool_defs
from tools.analytics.common import evidence_id, rs
from tools.analytics.registry import WASOOLI_TOOLS

from . import jaanch
from .cards import ActionCard, CardAction, Evidence, Target, evidence_slice, wa_link
from .runtime import MODEL_PRIMARY, AgentRun, ToolOutcome, run_agent

PROMPT = (Path(__file__).parent / "prompts" / "wasooli.md").read_text()
MAX_RETRIES = 2

DECIDE_TOOL = {
    "name": "decide",
    "description": "Record the decision for ONE customer. Returns the checker verdict and the final decision "
                   "after the shop's limits are applied.",
    "input_schema": {
        "type": "object", "additionalProperties": False,
        "required": ["customer_id", "decision", "tone", "title_ur", "body_ur", "evidence_ids"],
        "properties": {
            "customer_id": {"type": "string"},
            "decision": {"type": "string", "enum": ["remind_now", "wait", "escalate_to_owner"]},
            "tone": {"type": "string", "enum": ["soft", "firm", "thank_first", "none"]},
            "title_ur": {"type": "string"},
            "body_ur": {"type": "string"},
            "message_text": {"type": "string"},
            "evidence_ids": {"type": "array", "items": {"type": "string"}, "minItems": 1},
        },
    },
}
FINISH_TOOL = {"name": "finish", "description": "Call when every due customer has a decision.",
               "input_schema": {"type": "object", "additionalProperties": False, "properties": {}}}


def in_quiet_hours(now: datetime, quiet: dict) -> bool:
    start = time.fromisoformat(quiet.get("start", "21:00"))
    end = time.fromisoformat(quiet.get("end", "09:00"))
    t = now.timetz().replace(tzinfo=None)
    return (t >= start or t < end) if start > end else (start <= t < end)


class Collection:
    def __init__(self, shop: ShopData, store: EvidenceStore, use_stage_b: bool, checker: Callable | None):
        self.shop, self.store = shop, store
        self.checker = checker or (lambda c, ev: jaanch.check(
            # "wait" sends nothing to anyone: the code number check is enough, skip the second model (cost)
            c, ev, use_stage_b=use_stage_b and c.decision != "wait"))
        due = call_tool(shop, "get_due_and_overdue", {}, store)
        self.due = {c["customer_id"]: c for c in due["data"]["customers"]}
        self.cards: dict[str, ActionCard] = {}
        self.decisions: dict[str, dict] = {}
        self.attempts: dict[str, int] = {}
        self.verdicts: list[dict] = []
        self.gap_h = float(shop.config("reminder_gap_hours", 48))
        self.max_rem = int(shop.config("max_reminders", 3))
        self.quiet = shop.config("quiet_hours", {"start": "21:00", "end": "09:00"})

    def impact_evidence(self, cid: str) -> dict:
        prof = call_tool(self.shop, "customer_profile", {"customer_id": cid}, self.store)
        bal = self.due[cid]["balance_rs"]
        p = prof["data"].get("recovery_prob") or 0.0
        res = {"evidence_id": evidence_id(self.shop, "collection_impact", {"customer_id": cid}),
               "tool": "collection_impact", "args": {"customer_id": cid}, "confidence": prof["confidence"],
               "data": {"customer_id": cid, "balance_rs": bal, "recovery_prob": p, "impact_rs": rs(bal * p),
                        "formula": "balance_rs × recovery_prob (ranking only)"}}
        self.store.add(res)
        return res

    def decide(self, inp: dict) -> ToolOutcome:
        cid = inp.get("customer_id")
        if cid not in self.due:
            return ToolOutcome({"error": f"{cid} is not in get_due_and_overdue; decide only for those customers"},
                               is_error=True)
        n = self.attempts[cid] = self.attempts.get(cid, 0) + 1
        if n > MAX_RETRIES + 1:
            return ToolOutcome({"status": "dropped", "note": "no retries left for this customer; move on"})
        info = self.due[cid]
        decision, overridden = inp["decision"], None
        hrs = info.get("hours_since_last_reminder")
        if decision == "remind_now" and info["reminders_since_due"] >= self.max_rem:
            decision, overridden = "escalate_to_owner", f"{self.max_rem} reminders already sent for this due date"
        elif decision == "remind_now" and hrs is not None and hrs < self.gap_h:
            decision, overridden = "wait", f"last reminder only {hrs} hours ago (limit {int(self.gap_h)}h)"

        imp = self.impact_evidence(cid)
        ev_ids = list(dict.fromkeys(list(inp.get("evidence_ids") or []) + [imp["evidence_id"]]))
        try:
            target = Target(customer_id=cid)
            evidence = []
            for eid in ev_ids:
                res = self.store.get(eid)
                if res is None:
                    raise ValueError(f"evidence_id {eid} was not returned by any tool in this run")
                evidence.append(Evidence(evidence_id=eid, tool=res["tool"], summary=res["tool"],
                                         values=evidence_slice(res, target)))
            if decision == "remind_now":
                text = (inp.get("message_text") or "").strip()
                if not text:
                    raise ValueError("remind_now needs message_text")
                payload = wa_link(info.get("phone"), text) | {"tone": inp["tone"]}
                if in_quiet_hours(self.shop.as_of, self.quiet):
                    payload["send_after"] = self.quiet.get("end", "09:00")
                action = CardAction(kind="open_whatsapp", payload=payload)
            else:
                action = CardAction()
            overdue = (info.get("days_overdue") or 0) >= 0
            urgency = "later" if decision == "wait" else ("today" if overdue else "this_week")
            card = ActionCard(agent="wasooli", type="collect", title_ur=inp["title_ur"].strip(),
                              body_ur=inp["body_ur"].strip(), impact_rs=0 if decision == "wait" else imp["data"]["impact_rs"],
                              urgency=urgency, evidence=evidence, action=action, target=target, decision=decision)
            verdict = self.checker(card, self.store.items)
        except (ValueError, ValidationError, KeyError) as e:
            card, verdict = None, {"verdict": "fail", "reasons": [str(e)], "fix_hint": "Fix the fields.", "stage": "schema"}
        self.verdicts.append({"customer_id": cid, "attempt": n, "decision": decision, **verdict})
        if verdict["verdict"] == "pass" and card is not None:
            card.jaanch = {k: verdict.get(k) for k in ("verdict", "reasons", "model", "stage")}
            card.status = "verified"
            self.cards[cid] = card
            self.decisions[cid] = {"decision": decision, "requested": inp["decision"], "overridden_because": overridden,
                                   "tone": inp["tone"], "card_id": card.id}
            out = {"status": "accepted", "final_decision": decision, "overridden_because": overridden}
        else:
            out = {"status": "failed", "reasons": verdict["reasons"], "fix_hint": verdict.get("fix_hint"),
                   "retries_left": MAX_RETRIES + 1 - n}
        remaining = [c for c in self.due if c not in self.cards and self.attempts.get(c, 0) <= MAX_RETRIES]
        out["customers_remaining"] = remaining
        return ToolOutcome(out)

    def finish(self, _inp: dict) -> ToolOutcome:
        return ToolOutcome({"done": True}, stop=True)


def run_wasooli(shop: ShopData, trigger: str = "manual", use_stage_b: bool = True, client: Any = None,
                checker: Callable | None = None) -> tuple[list[ActionCard], AgentRun]:
    store = EvidenceStore()
    col = Collection(shop, store, use_stage_b, checker)
    run = AgentRun(agent="wasooli", model=MODEL_PRIMARY, trigger=trigger)
    if not col.due:
        run.final_text = "no customers due or overdue"
        return [], run

    def make(name: str):
        def h(inp: dict) -> ToolOutcome:
            res = call_tool(shop, name, inp, store)
            return ToolOutcome(res, is_error="error" in res, evidence_id=res.get("evidence_id"))
        return h

    handlers = {n: make(n) for n in WASOOLI_TOOLS} | {"decide": col.decide, "finish": col.finish}
    user = (f"Today is {shop.today.isoformat()}. Shop: {shop.profile.get('name', shop.shop_id)}. "
            f"{len(col.due)} customers have udhaar due or overdue. Decide for each, then call finish.")
    run = run_agent(agent="wasooli", system=PROMPT,
                    tools=claude_tool_defs(WASOOLI_TOOLS) + [DECIDE_TOOL, FINISH_TOOL], user_input=user,
                    handlers=handlers, trigger=trigger, max_tool_calls=12 + 3 * len(col.due),
                    client=client)
    cards = list(col.cards.values())
    for c in cards:
        c.run_id = run.run_id
    run.verdicts = col.verdicts
    run.extra = {"decisions": col.decisions, "undecided": [c for c in col.due if c not in col.cards],
                 "evidence": store.items}
    return cards, run
