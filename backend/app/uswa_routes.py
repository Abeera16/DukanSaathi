"""Uswa's API routes (plan §14), mounted by app/main.py.

Shop identity comes from two dependencies that app/main.py overrides:
  shop_id_dep  -> the shop for this request: Esha's X-Shop-Token check (app.auth.current_shop).
                  The fallback below (X-Shop-Id / DEMO_SHOP_ID) is only for unit tests that
                  mount this router on its own.
  job_caller   -> who is calling /v1/jobs/*: a shop id (the owner's "Run agents now"),
                  or None for Cloud Scheduler, whose OIDC token is verified when
                  JOBS_OIDC_AUDIENCE is set (audience + optional JOBS_INVOKER_EMAIL).

Errors use the plan's envelope {"error": {code, message_ur, message_en}} (app.errors.ApiError).
"""

from __future__ import annotations

import os
from datetime import datetime
from typing import Literal

from fastapi import APIRouter, Depends, Query, Request
from pydantic import BaseModel

from agents.jobs import run_morning, run_nightly
from tools.analytics import PKT, call_tool

from .errors import ApiError
from .store import get_store

router = APIRouter(prefix="/v1")


def _err(status: int, code: str, en: str, ur: str) -> ApiError:
    return ApiError(status, code, en, ur)


def shop_id_dep(request: Request) -> str:
    sid = getattr(request.state, "shop_id", None) or request.headers.get("X-Shop-Id") or os.getenv("DEMO_SHOP_ID")
    if not sid:
        raise _err(401, "no_shop", "missing shop identity", "Dukaan ki pehchan nahi mili")
    return sid


def _parse_as_of(as_of: str | None) -> datetime | None:
    if not as_of:
        return None
    dt = datetime.fromisoformat(as_of)
    return dt if dt.tzinfo else dt.replace(tzinfo=PKT)


def verify_scheduler_token(request: Request, required: bool = False) -> None:
    """Check Cloud Scheduler's OIDC token. Without JOBS_OIDC_AUDIENCE: allowed in dev, refused if required."""
    aud = os.getenv("JOBS_OIDC_AUDIENCE")
    if not aud:
        if required:
            raise _err(401, "unauthenticated", "agent jobs need JOBS_OIDC_AUDIENCE or a shop token", "Ijazat nahi")
        return  # local dev
    auth = request.headers.get("Authorization", "")
    if not auth.startswith("Bearer "):
        raise _err(401, "unauthenticated", "missing OIDC token", "Ijazat nahi")
    from google.auth.transport import requests as greq
    from google.oauth2 import id_token

    try:
        claims = id_token.verify_oauth2_token(auth[7:], greq.Request(), audience=aud)
    except ValueError as e:
        raise _err(401, "bad_token", str(e), "Ijazat nahi") from e
    invoker = os.getenv("JOBS_INVOKER_EMAIL")
    if invoker and claims.get("email") != invoker:
        raise _err(403, "forbidden", "unexpected invoker", "Ijazat nahi")


def job_caller(request: Request) -> str | None:
    """Dev: X-Shop-Id = the owner's "Run agents now" for that shop; otherwise the scheduler."""
    sid = getattr(request.state, "shop_id", None) or request.headers.get("X-Shop-Id")
    if sid:
        return sid
    verify_scheduler_token(request)
    return None


# ---------------------------------------------------------------- jobs
class JobBody(BaseModel):
    shop_ids: list[str] | None = None   # Scheduler: omit for all shops
    as_of: str | None = None            # demo date control, ISO datetime
    with_collection: bool = False       # nightly: also run Wasooli (demo "Run agents now")
    stage_b: bool = True


def _job_shops(caller: str | None, body: JobBody) -> list[str]:
    if caller:
        return [caller]  # an owner can only run agents for their own shop
    return body.shop_ids or get_store().list_shop_ids()


@router.post("/jobs/nightly")
def jobs_nightly(body: JobBody | None = None, caller: str | None = Depends(job_caller)):
    body = body or JobBody()
    results = []
    for sid in _job_shops(caller, body):
        try:
            results.append(run_nightly(sid, as_of=_parse_as_of(body.as_of), with_collection=body.with_collection,
                                       use_stage_b=body.stage_b))
        except Exception as e:  # one shop must not stop the others
            results.append({"shop_id": sid, "error": f"{type(e).__name__}: {e}"})
    return {"results": results}


@router.post("/jobs/morning")
def jobs_morning(body: JobBody | None = None, caller: str | None = Depends(job_caller)):
    body = body or JobBody()
    results = []
    for sid in _job_shops(caller, body):
        try:
            results.append(run_morning(sid, as_of=_parse_as_of(body.as_of), use_stage_b=body.stage_b))
        except Exception as e:
            results.append({"shop_id": sid, "error": f"{type(e).__name__}: {e}"})
    return {"results": results}


# ---------------------------------------------------------------- cards & briefing
@router.get("/actions")
def list_actions(status: str | None = Query("verified"), shop_id: str = Depends(shop_id_dep)):
    return {"actions": get_store().list_actions(shop_id, status=status)}


class StatusBody(BaseModel):
    status: Literal["shown", "approved", "dismissed", "executed"]
    outcome: str | None = None          # e.g. "paid_within_48h", free text
    edited_text: str | None = None      # owner changed the drafted message ("Badlo")


@router.post("/actions/{card_id}/status")
def set_action_status(card_id: str, body: StatusBody, shop_id: str = Depends(shop_id_dep)):
    store = get_store()
    card = store.get_action(shop_id, card_id)
    if card is None:
        raise _err(404, "not_found", "card not found", "Card nahi mila")
    fields: dict = {"status": body.status}
    if body.outcome:
        fields["outcome"] = body.outcome
    if body.edited_text:
        fields["action"] = {**card.get("action", {}),
                            "payload": {**card.get("action", {}).get("payload", {}), "text": body.edited_text}}
    updated = store.update_action(shop_id, card_id, fields)
    # The owner sent a collection reminder: log it so Wasooli respects limits and learns outcomes.
    if body.status == "executed" and card.get("agent") == "wasooli" and card.get("decision") == "remind_now":
        store.add_reminder(shop_id, {"customer_id": card["target"]["customer_id"], "card_id": card_id,
                                     "tone": card.get("action", {}).get("payload", {}).get("tone"),
                                     "sent_at": datetime.now(PKT).isoformat(), "outcome": body.outcome or "pending"})
    return {"action": updated}


@router.get("/briefing/today")
def briefing_today(date: str | None = None, shop_id: str = Depends(shop_id_dep)):
    store = get_store()
    day = date or datetime.now(PKT).date().isoformat()
    b = store.get_briefing(shop_id, day)
    if b is None:
        raise _err(404, "no_briefing", f"no briefing for {day}", "Aaj ki report abhi tayyar nahi")
    cards = [store.get_action(shop_id, cid) for cid in b.get("cards", [])]
    return {**b, "cards": [c for c in cards if c]}


@router.get("/agent_runs")
def list_agent_runs(limit: int = 6, shop_id: str = Depends(shop_id_dep)):
    runs = get_store().list_agent_runs(shop_id, limit=limit)
    return {"runs": [{k: v for k, v in r.items() if k != "extra"} for r in runs]}  # evidence is large; omit


@router.get("/agent_runs/{run_id}")
def agent_run(run_id: str, shop_id: str = Depends(shop_id_dep)):
    run = get_store().get_agent_run(shop_id, run_id)
    if run is None:
        raise _err(404, "not_found", "run not found", "Record nahi mila")
    return run


# ---------------------------------------------------------------- dashboard
@router.get("/insights/dashboard")
def dashboard(range: Literal["today", "week", "month"] = "week", as_of: str | None = None,  # noqa: A002
              shop_id: str = Depends(shop_id_dep)):
    shop = get_store().load_shop(shop_id, as_of=_parse_as_of(as_of))
    sections = {
        "sales": call_tool(shop, "sales_summary", {"range": range}),
        "today": call_tool(shop, "sales_summary", {"range": "today"}),
        "top_sellers": call_tool(shop, "item_velocity", {"top_n": 5}),
        "lost_demand": call_tool(shop, "lost_demand_report", {"days": 7}),
        "slow_movers": call_tool(shop, "slow_movers", {}),
        "udhaar": call_tool(shop, "udhaar_overview", {}),
        "stock_risk": call_tool(shop, "stock_cover", {"top_n_risk": 5}),
        "peak_hours": call_tool(shop, "peak_hours", {}),
        "margin_changes": call_tool(shop, "margin_changes", {"days": 30}),
    }
    return {"as_of": shop.as_of.isoformat(), "last_day": shop.last_day.isoformat(),
            "shop": {"name": shop.profile.get("name"), "city": shop.profile.get("city")}, "sections": sections}
