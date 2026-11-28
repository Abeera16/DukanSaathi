"""Action card schema shared by all agents (plan §13.3) + helpers that build cards safely.

Agents never write phone numbers, impact numbers they didn't get from a tool, or raw
evidence. Code attaches: evidence entries (tool name + the relevant slice of the tool
output), WhatsApp deep links (phone from the shop's own records) and timestamps.

Contract additions vs plan §13.3 (documented in plan.md):
  * `target`   {item_id?, customer_id?, supplier_id?}  what the card is about (dedupe, eval)
  * `decision` Wasooli only: remind_now | wait | escalate_to_owner
  * `run_id`   agent run that produced it (for the "Kyun?" trace)
"""

from __future__ import annotations

import uuid
from datetime import datetime
from typing import Any, Literal
from urllib.parse import quote

from pydantic import BaseModel, Field

from tools.analytics import PKT

CardType = Literal["restock", "lost_demand", "collect", "order", "price_review", "slow_mover", "trend",
                   "missing_regular"]
Urgency = Literal["today", "this_week", "later"]
URGENCY_WEIGHT = {"today": 1.0, "this_week": 0.6, "later": 0.3}


class Evidence(BaseModel):
    evidence_id: str
    tool: str
    summary: str
    values: dict[str, Any] = Field(default_factory=dict)


class CardAction(BaseModel):
    kind: Literal["open_whatsapp", "update_price", "create_order", "none"] = "none"
    payload: dict[str, Any] = Field(default_factory=dict)


class Target(BaseModel):
    item_id: str | None = None
    customer_id: str | None = None
    supplier_id: str | None = None
    category: str | None = None


class ActionCard(BaseModel):
    id: str = Field(default_factory=lambda: f"card_{uuid.uuid4().hex[:10]}")
    agent: Literal["mashwara", "wasooli", "khareedari"]
    type: CardType
    title_ur: str
    body_ur: str
    impact_rs: float | None = None
    urgency: Urgency
    evidence: list[Evidence] = Field(min_length=1)
    action: CardAction = Field(default_factory=CardAction)
    target: Target = Field(default_factory=Target)
    decision: str | None = None
    jaanch: dict[str, Any] | None = None
    status: Literal["proposed", "verified", "shown", "approved", "dismissed", "executed", "rejected", "expired"] = "proposed"
    run_id: str | None = None
    created_at: str = Field(default_factory=lambda: datetime.now(PKT).isoformat())
    updated_at: str | None = None

    def rank_score(self) -> float:
        return float(self.impact_rs or 0) * URGENCY_WEIGHT[self.urgency]

    def checkable_text(self) -> str:
        """All owner/customer-facing text Jaanch must verify."""
        parts = [self.title_ur, self.body_ur]
        text = self.action.payload.get("text")
        if isinstance(text, str):
            parts.append(text)
        return "\n".join(parts)


def wa_link(phone: str | None, text: str) -> dict:
    """wa.me deep link from the owner's own WhatsApp (plan §12). Phone must be E.164 +92…"""
    digits = "".join(ch for ch in (phone or "") if ch.isdigit())
    return {"phone": phone, "text": text, "url": f"https://wa.me/{digits}?text={quote(text)}" if digits else None}


TARGET_KEYS = ("item_id", "customer_id", "supplier_id", "category")

# Rupee impact per card type (plan §8 "Expected rupee impact of a card"), always taken by code
# from this field of the cited tool output, never chosen by the model.
#   restock      lost_sales_rs        sales lost if it runs out before the next delivery (same basis as
#                                     lost demand; plan §8 says lost margin - changed so stock-outs rank
#                                     alongside lost demand; see docs/plan-updates-uswa.md)
#   lost_demand  est_lost_sales_rs    estimated lost sales this week
#   price_review weekly_margin_loss_rs
#   trend        revenue_change_rs    |this week - baseline| in rupees
#   missing_regular avg_weekly_spend_rs
#   order        impact_rs            from reorder_suggestions
#   slow_mover   (none)               money tied up is not money lost; shown in the text, not ranked
IMPACT_FIELD = {"restock": "lost_sales_rs", "lost_demand": "est_lost_sales_rs",
                "price_review": "weekly_margin_loss_rs", "trend": "revenue_change_rs",
                "missing_regular": "avg_weekly_spend_rs", "order": "impact_rs", "slow_mover": None}


def impact_from_evidence(card_type: str, evidence: list["Evidence"]) -> float | None:
    field = IMPACT_FIELD.get(card_type)
    if not field:
        return None
    for e in evidence:
        v = e.values.get(field)
        if isinstance(v, (int, float)):
            return abs(float(v))
    return None


def evidence_slice(tool_result: dict, target: Target) -> dict:
    """The part of a tool output that is about the card's target (for the "Kyun?" view)."""
    data = tool_result.get("data") or {}
    want = {k: getattr(target, k) for k in TARGET_KEYS if getattr(target, k)}

    def find(x: Any) -> dict | None:
        if isinstance(x, dict):
            if want and all(x.get(k) == v for k, v in want.items() if k in x) and any(k in x for k in want):
                return x
            for v in x.values():
                hit = find(v)
                if hit:
                    return hit
        elif isinstance(x, list):
            for v in x:
                hit = find(v)
                if hit:
                    return hit
        return None

    hit = find(data) if want else None
    if hit is None:  # fall back to top-level scalars
        hit = {k: v for k, v in data.items() if not isinstance(v, (dict, list))} if isinstance(data, dict) else {}
    return {k: v for k, v in hit.items() if not isinstance(v, (dict, list))}
