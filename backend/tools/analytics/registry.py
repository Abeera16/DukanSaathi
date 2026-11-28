"""Tool registry: one place that maps tool names to functions + JSON Schemas.

The same definitions serve Claude tool use today and any later framework (e.g. an ADK port) (plan §7.4, §15). `EvidenceStore` keeps every tool output of a run by
evidence_id so Jaanch can check card numbers against the exact data.
"""

from __future__ import annotations

from typing import Any, Callable

from .data import ShopData
from .forecast import item_velocity
from .lost_demand import lost_demand_report
from .sales import margin_changes, peak_hours, sales_summary, slow_movers, trend_shifts
from .stock import reorder_suggestions, stock_cover, supplier_profile
from .udhaar import (customer_activity, customer_history, customer_profile, get_due_and_overdue,
                     reminder_log, udhaar_overview)

_S = {"type": "string"}
_I = {"type": "integer"}


def _obj(props: dict | None = None, required: list[str] | None = None) -> dict:
    return {"type": "object", "properties": props or {}, "required": required or [], "additionalProperties": False}


TOOLS: dict[str, dict[str, Any]] = {
    "sales_summary": {
        "fn": sales_summary,
        "description": "Revenue, transactions, average basket, cash vs udhaar and top items for a period, "
                       "with change vs the previous period of the same length.",
        "schema": _obj({"range": {"type": "string", "enum": ["today", "yesterday", "week", "month"]},
                        "compare": {"type": "boolean"}}, ["range"]),
    },
    "item_velocity": {
        "fn": item_velocity,
        "description": "Demand forecast per day (EWMA × learned day-of-week and month-start factors), σ, "
                       "recent units. Pass item_id (id or name) for one item, or omit for the top sellers.",
        "schema": _obj({"item_id": _S, "top_n": _I}),
    },
    "stock_cover": {
        "fn": stock_cover,
        "description": "Stock, days of cover, next expected supplier visit, probability of running out "
                       "before that visit, expected lost sales and lost margin (impact_rs). Sorted by risk.",
        "schema": _obj({"top_n_risk": _I, "item_id": _S}),
    },
    "lost_demand_report": {
        "fn": lost_demand_report,
        "description": "Items customers asked for that were not available ('nahi tha'): asks, previous period "
                       "asks, estimated lost sales in rupees. Unknown items are flagged as new items to consider.",
        "schema": _obj({"days": _I}),
    },
    "slow_movers": {
        "fn": slow_movers,
        "description": "Items not sold for more than 3× their own usual gap between sales, with rupees tied up in stock.",
        "schema": _obj(),
    },
    "margin_changes": {
        "fn": margin_changes,
        "description": "Items whose distributor cost went up while the selling price stayed the same, "
                       "with weekly margin lost.",
        "schema": _obj({"days": _I}),
    },
    "trend_shifts": {
        "fn": trend_shifts,
        "description": "This week vs the trailing 4-week average per category or item; only statistically "
                       "significant shifts (z-score with Benjamini–Hochberg correction).",
        "schema": _obj({"level": {"type": "string", "enum": ["item", "category"]}}),
    },
    "udhaar_overview": {
        "fn": udhaar_overview,
        "description": "Total udhaar outstanding, overdue customers, due today/tomorrow, recovered this week.",
        "schema": _obj(),
    },
    "get_due_and_overdue": {
        "fn": get_due_and_overdue,
        "description": "Customers whose udhaar is due today/tomorrow or overdue: balance, days overdue, "
                       "reminders already sent and hours since the last one.",
        "schema": _obj(),
    },
    "customer_history": {
        "fn": customer_history,
        "description": "Udhaar and payment timeline of one customer with per-entry delay in days.",
        "schema": _obj({"customer_id": _S}, ["customer_id"]),
    },
    "customer_profile": {
        "fn": customer_profile,
        "description": "Payment behaviour of one customer: on-time rate, median delay, recent delays, "
                       "recovery probability (for ranking only), reminders and responses, last visit.",
        "schema": _obj({"customer_id": _S}, ["customer_id"]),
    },
    "reminder_log": {
        "fn": reminder_log,
        "description": "Past reminders sent to one customer with tone and outcome, and hours since the last one.",
        "schema": _obj({"customer_id": _S}, ["customer_id"]),
    },
    "peak_hours": {
        "fn": peak_hours,
        "description": "Hourly share of sales over 4 weeks, peak hours and the typical opening time.",
        "schema": _obj(),
    },
    "customer_activity": {
        "fn": customer_activity,
        "description": "Regular customers who have been absent for more than twice their usual visit gap.",
        "schema": _obj(),
    },
    "supplier_profile": {
        "fn": supplier_profile,
        "description": "One distributor: visit cycle, last and next expected visit, items supplied, phone.",
        "schema": _obj({"supplier_id": _S}, ["supplier_id"]),
    },
    "reorder_suggestions": {
        "fn": reorder_suggestions,
        "description": "Pack-rounded order quantities for one distributor's next visit with reasons and impact.",
        "schema": _obj({"supplier_id": _S}, ["supplier_id"]),
    },
}

MASHWARA_TOOLS = ["sales_summary", "item_velocity", "stock_cover", "lost_demand_report", "slow_movers",
                  "margin_changes", "trend_shifts", "udhaar_overview", "peak_hours", "customer_activity",
                  "supplier_profile", "reorder_suggestions"]
WASOOLI_TOOLS = ["get_due_and_overdue", "customer_history", "reminder_log", "customer_profile"]
KHAREEDARI_TOOLS = ["reorder_suggestions", "lost_demand_report", "supplier_profile"]


class EvidenceStore:
    """All tool outputs of one agent run, by evidence_id."""

    def __init__(self) -> None:
        self.items: dict[str, dict] = {}

    def add(self, res: dict) -> dict:
        self.items[res["evidence_id"]] = res
        return res

    def get(self, eid: str) -> dict | None:
        return self.items.get(eid)


def call_tool(shop: ShopData, name: str, args: dict | None, store: EvidenceStore | None = None) -> dict:
    spec = TOOLS.get(name)
    if spec is None:
        return {"error": f"unknown tool {name}"}
    args = {k: v for k, v in (args or {}).items() if v is not None}
    allowed = set(spec["schema"]["properties"])
    bad = set(args) - allowed
    if bad:
        return {"error": f"unknown arguments for {name}: {sorted(bad)}"}
    try:
        res = spec["fn"](shop, **args)
    except Exception as e:  # tools must never crash an agent run
        return {"error": f"{name} failed: {type(e).__name__}: {e}"}
    if store is not None:
        store.add(res)
    return res


def claude_tool_defs(names: list[str]) -> list[dict]:
    return [{"name": n, "description": TOOLS[n]["description"], "input_schema": TOOLS[n]["schema"]} for n in names]


ToolFn = Callable[..., dict]
