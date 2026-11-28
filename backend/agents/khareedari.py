"""Khareedari: the ordering agent (plan §6.5, stretch #1).

Nightly, after Mashwara: for each distributor whose salesman is expected within the
shop's order lookahead (default: tomorrow; the visit pattern is learned from stock_in
history), Claude Haiku 5.5 (low effort; Sonnet 5.5 as fallback) turns `reorder_suggestions` into one order list and drafts
the WhatsApp message to the distributor.

Guardrails in code:
  * lines must come from the tool's suggestions for that distributor; quantities can only
    go down, in whole packs (the agent can trim, never inflate or invent)
  * order total and impact are computed in code and stored as their own evidence entry
  * every card is checked by Jaanch (Stage A numbers + Stage B by Claude Sonnet)
Plan change: the plan had Gemini here; the team switched to Claude only.
"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Callable

from pydantic import ValidationError

from tools.analytics import EvidenceStore, ShopData, call_tool, claude_tool_defs
from tools.analytics.common import evidence_id, rs
from tools.analytics.registry import KHAREEDARI_TOOLS
from tools.analytics.stock import days_to_next_visit

from . import jaanch
from .cards import ActionCard, CardAction, Evidence, Target, evidence_slice, wa_link
from .runtime import MODEL_PRIMARY, AgentRun, ToolOutcome, run_agent

PROMPT = (Path(__file__).parent / "prompts" / "khareedari.md").read_text()
MAX_RETRIES = 2

SUBMIT_ORDER_TOOL = {
    "name": "submit_order",
    "description": "Submit the order for ONE distributor. Returns the checker verdict.",
    "input_schema": {
        "type": "object", "additionalProperties": False,
        "required": ["supplier_id", "lines", "title_ur", "body_ur", "message_text", "evidence_ids"],
        "properties": {
            "supplier_id": {"type": "string"},
            "lines": {"type": "array", "minItems": 1, "items": {
                "type": "object", "additionalProperties": False, "required": ["item_id", "qty"],
                "properties": {"item_id": {"type": "string"}, "qty": {"type": "number"}}}},
            "title_ur": {"type": "string"},
            "body_ur": {"type": "string"},
            "message_text": {"type": "string"},
            "evidence_ids": {"type": "array", "minItems": 1, "items": {"type": "string"}},
        },
    },
}
SKIP_TOOL = {"name": "skip_supplier", "description": "Nothing needs ordering from this distributor tomorrow.",
             "input_schema": {"type": "object", "additionalProperties": False, "required": ["supplier_id", "reason"],
                              "properties": {"supplier_id": {"type": "string"}, "reason": {"type": "string"}}}}
FINISH_TOOL = {"name": "finish", "description": "Call when every distributor has an order or was skipped.",
               "input_schema": {"type": "object", "additionalProperties": False, "properties": {}}}


def suppliers_due(shop: ShopData, lookahead_days: int | None = None) -> list[str]:
    days = int(lookahead_days if lookahead_days is not None else shop.config("order_lookahead_days", 1))
    out = []
    for sid in shop.suppliers.index:
        t, _ = days_to_next_visit(shop, sid)
        if t is not None and t <= days:
            out.append(str(sid))
    return out


class Ordering:
    def __init__(self, shop: ShopData, store: EvidenceStore, due: list[str], use_stage_b: bool,
                 checker: Callable | None):
        self.shop, self.store, self.due = shop, store, due
        self.checker = checker or (lambda c, ev: jaanch.check(c, ev, use_stage_b=use_stage_b))
        self.suggest = {sid: call_tool(shop, "reorder_suggestions", {"supplier_id": sid}, store) for sid in due}
        self.cards: dict[str, ActionCard] = {}
        self.skipped: dict[str, str] = {}
        self.attempts: dict[str, int] = {}
        self.verdicts: list[dict] = []

    def _lines(self, sid: str, raw: list[dict]) -> list[dict]:
        sug = {l["item_id"]: l for l in self.suggest[sid]["data"].get("lines", [])}
        out, seen = [], set()
        for ln in raw:
            iid, qty = ln["item_id"], float(ln["qty"])
            s = sug.get(iid)
            if s is None:
                raise ValueError(f"{iid} is not in reorder_suggestions for {sid}; only suggested items can be ordered")
            if iid in seen:
                raise ValueError(f"{iid} appears twice")
            seen.add(iid)
            pack = float(s["pack_size"] or 1)
            if qty <= 0 or qty > s["qty"] + 1e-9 or abs(qty / pack - round(qty / pack)) > 1e-9:
                raise ValueError(f"{s['name']}: qty {qty:g} must be whole packs of {pack:g}, at most the suggested {s['qty']:g}")
            cost = s["unit_cost"]
            out.append({"item_id": iid, "name": s["name"], "qty": qty, "unit": self.shop.items.at[iid, "unit"],
                        "line_cost_rs": rs(qty * cost) if cost else None,
                        "impact_rs": rs((s["impact_rs"] or 0) * qty / s["qty"]) if s["qty"] else 0})
        return out

    def submit(self, inp: dict) -> ToolOutcome:
        sid = inp.get("supplier_id")
        if sid not in self.due:
            return ToolOutcome({"error": f"{sid} is not due tomorrow; order only for {self.due}"}, is_error=True)
        n = self.attempts[sid] = self.attempts.get(sid, 0) + 1
        if n > MAX_RETRIES + 1:
            return ToolOutcome({"status": "dropped", "note": "no retries left for this distributor; move on"})
        try:
            lines = self._lines(sid, inp["lines"])
            summary = {"evidence_id": evidence_id(self.shop, "order_summary", {"supplier_id": sid, "lines": lines}),
                       "tool": "order_summary", "args": {"supplier_id": sid}, "confidence": "ok",
                       "data": {"supplier_id": sid, "lines": lines, "n_items": len(lines),
                                "order_total_rs": rs(sum(l["line_cost_rs"] or 0 for l in lines)),
                                "impact_rs": rs(sum(l["impact_rs"] or 0 for l in lines)),
                                "next_visit": self.suggest[sid]["data"].get("next_visit")}}
            self.store.add(summary)
            target = Target(supplier_id=sid)
            ev_ids = list(dict.fromkeys(list(inp.get("evidence_ids") or []) + [self.suggest[sid]["evidence_id"],
                                                                              summary["evidence_id"]]))
            evidence = []
            for eid in ev_ids:
                res = self.store.get(eid)
                if res is None:
                    raise ValueError(f"evidence_id {eid} was not returned by any tool in this run")
                evidence.append(Evidence(evidence_id=eid, tool=res["tool"], summary=res["tool"],
                                         values=evidence_slice(res, target)))
            text = inp["message_text"].strip()
            payload = wa_link(self.shop.suppliers.at[sid, "phone"], text) | {
                "order_lines": [{k: l[k] for k in ("item_id", "name", "qty", "unit")} for l in lines],
                "order_total_rs": summary["data"]["order_total_rs"]}
            card = ActionCard(agent="khareedari", type="order", title_ur=inp["title_ur"].strip(),
                              body_ur=inp["body_ur"].strip(), impact_rs=summary["data"]["impact_rs"], urgency="today",
                              evidence=evidence, action=CardAction(kind="open_whatsapp", payload=payload), target=target)
            verdict = self.checker(card, self.store.items)
        except (ValueError, ValidationError, KeyError) as e:
            card, verdict = None, {"verdict": "fail", "reasons": [str(e)], "fix_hint": "Fix the order lines.",
                                   "stage": "schema"}
        self.verdicts.append({"supplier_id": sid, "title": inp.get("title_ur"), "attempt": n, **verdict})
        if verdict["verdict"] == "pass" and card is not None:
            card.jaanch = {k: verdict.get(k) for k in ("verdict", "reasons", "model", "stage")}
            card.status = "verified"
            self.cards[sid] = card
            out = {"status": "accepted", "order_total_rs": card.action.payload["order_total_rs"]}
        else:
            out = {"status": "failed", "reasons": verdict["reasons"], "fix_hint": verdict.get("fix_hint"),
                   "retries_left": MAX_RETRIES + 1 - n}
        out["distributors_remaining"] = self.remaining()
        return ToolOutcome(out, stop=not self.remaining())

    def skip(self, inp: dict) -> ToolOutcome:
        sid = inp.get("supplier_id")
        if sid not in self.due:
            return ToolOutcome({"error": f"{sid} is not due tomorrow"}, is_error=True)
        self.skipped[sid] = inp.get("reason", "")
        return ToolOutcome({"status": "skipped", "distributors_remaining": self.remaining()}, stop=not self.remaining())

    def remaining(self) -> list[str]:
        return [s for s in self.due if s not in self.cards and s not in self.skipped
                and self.attempts.get(s, 0) <= MAX_RETRIES]

    def finish(self, _inp: dict) -> ToolOutcome:
        return ToolOutcome({"done": True}, stop=True)


def run_khareedari(shop: ShopData, trigger: str = "manual", use_stage_b: bool = True, client: Any = None,
                   checker: Callable | None = None, lookahead_days: int | None = None
                   ) -> tuple[list[ActionCard], AgentRun]:
    due = suppliers_due(shop, lookahead_days)
    run = AgentRun(agent="khareedari", model=MODEL_PRIMARY, trigger=trigger)
    if not due:
        run.final_text = "no distributor expected tomorrow"
        run.extra = {"due": []}
        return [], run
    store = EvidenceStore()
    o = Ordering(shop, store, due, use_stage_b, checker)

    def make(name: str):
        def h(inp: dict) -> ToolOutcome:
            res = call_tool(shop, name, inp, store)
            return ToolOutcome(res, is_error="error" in res, evidence_id=res.get("evidence_id"))
        return h

    names = ", ".join(f"{sid} ({shop.supplier_label(sid)})" for sid in due)
    user = (f"Shop: {shop.profile.get('name', shop.shop_id)}. Distributors expected tomorrow: {names}. "
            f"Prepare one order per distributor, then call finish.")
    run = run_agent(agent="khareedari", system=PROMPT,
                    tools=claude_tool_defs(KHAREEDARI_TOOLS) + [SUBMIT_ORDER_TOOL, SKIP_TOOL, FINISH_TOOL],
                    user_input=user, handlers={n: make(n) for n in KHAREEDARI_TOOLS} | {
                        "submit_order": o.submit, "skip_supplier": o.skip, "finish": o.finish},
                    trigger=trigger, max_tool_calls=6 + 4 * len(due), client=client)
    cards = list(o.cards.values())
    for c in cards:
        c.run_id = run.run_id
    run.verdicts = o.verdicts
    run.extra = {"due": due, "ordered": list(o.cards), "skipped": o.skipped, "evidence": store.items}
    return cards, run
