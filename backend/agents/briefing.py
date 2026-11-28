"""Briefing builder (plan §7.2): rank verified cards by impact × urgency → top 3 →
short Roman-Urdu script phrased only from card text → TTS → briefings/{date}.

The script adds only yesterday's sales total (from sales_summary) and connecting words.
It is re-checked with Jaanch Stage A so no new number can slip in.
"""

from __future__ import annotations

from datetime import date, timedelta
from typing import Callable

from tools.analytics import ShopData, call_tool

from .cards import ActionCard, URGENCY_WEIGHT
from .jaanch import evidence_numbers, extract_numbers, supported

ORDINALS = ["Pehla", "Doosra", "Teesra"]
COUNT_WORDS = {1: "ek", 2: "do", 3: "teen"}


def briefing_day(shop: ShopData) -> date:
    """The day the owner will hear it: a late-night run prepares tomorrow's briefing."""
    return shop.as_of.date() + timedelta(days=1) if shop.as_of.hour >= 18 else shop.as_of.date()


def rank(cards: list[ActionCard | dict]) -> list[dict]:
    rows = [c.model_dump() if isinstance(c, ActionCard) else c for c in cards]
    rows = [c for c in rows if c.get("status") == "verified" and c.get("decision") != "wait"]
    return sorted(rows, key=lambda c: float(c.get("impact_rs") or 0) * URGENCY_WEIGHT[c["urgency"]], reverse=True)


def build_briefing(shop: ShopData, cards: list[ActionCard | dict],
                   tts: Callable[[str], str | None] | None = None) -> dict:
    day = briefing_day(shop)
    top = rank(cards)[:3]
    sales = call_tool(shop, "sales_summary", {"range": "today", "compare": False})
    rev = sales["data"]["current"]["revenue_rs"] if "current" in sales.get("data", {}) else None
    which = "Aaj" if shop.last_day == day else "Kal"

    parts = ["Assalam o alaikum!"]
    if rev:
        parts.append(f"{which} ki sale {rev:,} rupay rahi.")
    if top:
        parts.append(f"Aaj ke {COUNT_WORDS[len(top)]} zaroori kaam.")
        for i, c in enumerate(top):  # titles only: keeps the spoken briefing near the plan's ~20 seconds
            parts.append(f"{ORDINALS[i]}: {c['title_ur'].rstrip('.')}.")
        parts.append("Tafseel cards mein hai.")
    else:
        parts.append("Aaj koi khaas kaam nahi. Dukaan achi chal rahi hai.")
    script = " ".join(parts)

    pool = evidence_numbers([sales] + [c["evidence"] for c in top] + [c["title_ur"] + " " + c["body_ur"] for c in top])
    bad = [n for n in extract_numbers(script) if not supported(n, pool)]
    if bad:  # should never happen; fall back to titles only
        script = " ".join(["Assalam o alaikum!"] + [f"{ORDINALS[i]}: {c['title_ur']}." for i, c in enumerate(top)])

    audio_url = None
    if tts is not None:
        try:
            audio_url = tts(script)
        except Exception:  # audio is a bonus; the cards still show
            audio_url = None
    return {"date": day.isoformat(), "cards": [c["id"] for c in top], "script_ur": script, "audio_url": audio_url,
            "sales_evidence_id": sales.get("evidence_id"), "created_at": shop.as_of.isoformat()}


_tts: Callable[[str], str | None] | None = None


def set_tts(fn: Callable[[str], str | None] | None) -> None:
    """app/main.py installs Esha's TtsService here: script -> audio URL (or None)."""
    global _tts
    _tts = fn


def default_tts() -> Callable[[str], str | None] | None:
    """The TTS installed by app/main.py, or None (dev server, tests: briefing without audio)."""
    return _tts

