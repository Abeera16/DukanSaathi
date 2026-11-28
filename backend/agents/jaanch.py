"""Jaanch: the checker agent (plan §6.3). No card reaches the owner unless it passes.

Stage A (deterministic code): extract every number from the card's owner-facing text
  (Western and Urdu digits, Roman-Urdu / Urdu number words such as "saadhe chhe sau",
  "dhai hazaar", "pandra sau") and confirm each one appears in the referenced evidence,
  within rounding tolerance. impact_rs must also come from the evidence.
Stage B (Claude Haiku 5.5 at low effort, structured output; Sonnet 5.5 at low effort only as a
  fallback if Haiku refuses or fails): does the conclusion follow from the evidence, is the
  action safe and proportionate, is the tone respectful?
  Note: to save credits the team runs generators and checker on the same model (Haiku), so the
  independent part of the check is Stage A (code) plus a separate, evidence-only review prompt.

Verdict: {verdict: pass|fail, reasons[], fix_hint, stage, model, tokens}
"""

from __future__ import annotations

import json
import math
import os
import re
from datetime import date
from typing import Any, Iterable, Literal

import anthropic
from pydantic import BaseModel

from .cards import ActionCard
from .runtime import (AGENT_EFFORT, FALLBACK_BETA, FALLBACK_EFFORT, MODEL_FALLBACK, MODEL_PRIMARY,
                      SERVER_FALLBACK_MODELS)

# ---------------------------------------------------------------- number extraction
URDU_DIGITS = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩", "01234567890123456789")
UNITS = {
    "ek": 1, "aik": 1, "do": 2, "teen": 3, "tin": 3, "char": 4, "chaar": 4, "panch": 5, "paanch": 5,
    "chhe": 6, "chhay": 6, "chay": 6, "che": 6, "saat": 7, "sat": 7, "aath": 8, "ath": 8, "nau": 9,
    "das": 10, "dus": 10, "gyarah": 11, "barah": 12, "baara": 12, "terah": 13, "chaudah": 14, "pandra": 15,
    "pandrah": 15, "solah": 16, "satrah": 17, "athara": 18, "unnees": 19, "bees": 20, "tees": 30,
    "chalees": 40, "pachas": 50, "pachaas": 50, "saath": 60, "sattar": 70, "assi": 80, "nabbe": 90,
    "ایک": 1, "دو": 2, "تین": 3, "چار": 4, "پانچ": 5, "چھ": 6, "سات": 7, "آٹھ": 8, "نو": 9, "دس": 10,
}
MULTIPLIERS = {"sau": 100, "hazaar": 1000, "hazar": 1000, "hajar": 1000, "lakh": 100000,
               "lac": 100000, "سو": 100, "ہزار": 1000, "لاکھ": 100000, "k": 1000}
MODIFIERS = {"saadhe": 0.5, "sadhe": 0.5, "sarhe": 0.5, "sawa": 0.25, "paune": -0.25, "پونے": -0.25,
             "سوا": 0.25, "ساڑھے": 0.5}
FIXED = {"dedh": 1.5, "dhai": 2.5, "dhaai": 2.5, "adha": 0.5, "aadha": 0.5, "ڈیڑھ": 1.5, "ڈھائی": 2.5}

_NUM = re.compile(r"\d+(?:,\d{3})*(?:\.\d+)?|\d+(?:\.\d+)?")
_TOKEN = re.compile(r"\d+(?:,\d{3})*(?:\.\d+)?|[^\W\d_]+", re.UNICODE)


def extract_numbers(text: str) -> list[float]:
    """Numbers as the owner would read them. Word numbers count only when they form an
    amount (with sau/hazaar/lakh or saadhe/sawa/dedh...), so "do" (give) isn't a number."""
    toks = _TOKEN.findall((text or "").translate(URDU_DIGITS).lower())
    n = len(toks)

    def unit(i: int) -> tuple[float, int, bool] | None:
        """(value, next index, standalone-ok) for one number unit, with an optional modifier."""
        mod, j = 0.0, i
        if toks[i] in MODIFIERS and i + 1 < n:
            mod, j = MODIFIERS[toks[i]], i + 1
        t = toks[j]
        if t in FIXED:
            return FIXED[t], j + 1, True
        if t[0].isdigit():
            return float(t.replace(",", "")) + mod, j + 1, True
        if t in UNITS:
            return UNITS[t] + mod, j + 1, mod != 0
        return None

    out: list[float] = []
    i = 0
    while i < n:
        u = unit(i)
        if u is None:
            i += 1
            continue
        v, j, standalone = u
        if j < n and toks[j] in MULTIPLIERS:
            last = MULTIPLIERS[toks[j]]
            total, j = v * last, j + 1
            while j < n:  # "do hazaar paanch sau" -> 2500
                u2 = unit(j)
                if not u2 or u2[1] >= n or toks[u2[1]] not in MULTIPLIERS or MULTIPLIERS[toks[u2[1]]] >= last:
                    break
                last = MULTIPLIERS[toks[u2[1]]]
                total += u2[0] * last
                j = u2[1] + 1
            out.append(total)
            i = j
        elif standalone:
            out.append(v)
            i = j
        else:
            i += 1
    return out


def evidence_numbers(obj: Any) -> set[float]:
    """Every number inside tool outputs, incl. numbers inside strings and ISO date parts."""
    found: set[float] = set()

    def walk(x: Any) -> None:
        if isinstance(x, bool) or x is None:
            return
        if isinstance(x, (int, float)):
            if not (isinstance(x, float) and (math.isnan(x) or math.isinf(x))):
                found.add(float(x))
                found.add(float(abs(x)))
        elif isinstance(x, str):
            try:
                d = date.fromisoformat(x[:10])
                found.update({float(d.day), float(d.month), float(d.year)})
            except ValueError:
                pass
            found.update(extract_numbers(x))
        elif isinstance(x, dict):
            for v in x.values():
                walk(v)
        elif isinstance(x, (list, tuple)):
            for v in x:
                walk(v)

    walk(obj)
    return found


def supported(n: float, pool: Iterable[float]) -> bool:
    for b in pool:
        if abs(n - b) <= max(0.51, 0.02 * abs(b)):
            return True
        for nd in (-1, -2, -3):  # "5,300" for 5,310; "2,000" for 2,040
            if abs(b) >= 10 ** (-nd) and n == round(b, nd):
                return True
    return False


def stage_a(card: ActionCard, evidence: dict[str, dict]) -> dict:
    reasons: list[str] = []
    missing = [e.evidence_id for e in card.evidence if e.evidence_id not in evidence]
    if missing:
        reasons.append(f"unknown evidence ids: {missing}")
    pool = evidence_numbers([evidence[e.evidence_id] for e in card.evidence if e.evidence_id in evidence])
    bad = [n for n in extract_numbers(card.checkable_text()) if not supported(n, pool)]
    if bad:
        reasons.append(f"numbers not found in evidence: {sorted(set(bad))}")
    if card.impact_rs is not None and card.impact_rs != 0 and not supported(card.impact_rs, pool):
        reasons.append(f"impact_rs {card.impact_rs} not in evidence")
    for e in card.evidence:
        vbad = [v for v in evidence_numbers(e.values) if not supported(v, pool)]
        if vbad:
            reasons.append(f"evidence values for {e.evidence_id} differ from tool output: {vbad[:5]}")
    hint = None
    if reasons:
        hint = ("Use only numbers that appear in the cited tool results (rounding is fine). "
                "Cite the evidence_id of every tool whose numbers you use; take impact_rs from a tool field.")
    return {"verdict": "fail" if reasons else "pass", "reasons": reasons, "fix_hint": hint, "stage": "A"}


# ---------------------------------------------------------------- Stage B (Claude review, Haiku with Sonnet fallback)
class Verdict(BaseModel):
    verdict: Literal["pass", "fail"]
    reasons: list[str]
    fix_hint: str


STAGE_B_PROMPT = """You check action cards an AI advisor wrote for the owner of a small Pakistani kiryana (grocery) shop.
The card text is Roman Urdu. The evidence is JSON produced by tested analytics tools over the shop's own records.

Fail the card if ANY of these is true:
1. A claim in the card is not supported by the evidence, or misreads it (wrong item/customer, wrong direction, wrong period).
2. The suggested action does not follow from the evidence, or is disproportionate (e.g. a huge order for a small risk).
3. The tone is disrespectful, threatening or shaming, mentions other customers, or (for customer messages) would embarrass the customer.
4. The action is unsafe for the business (e.g. tells the owner to stop selling to someone, to raise prices sharply without evidence).

Rounded numbers are fine. Do not fail for style preferences.
impact_rs is set by the app from a fixed field of the evidence for each card type (e.g. lost sales for restock and
lost-demand cards, weekly margin lost for price cards); do not judge which field was used.
A "wait" or "escalate_to_owner" decision sends nothing; judge only whether the reason given is supported. If it fails, give a short concrete fix_hint the advisor can act on.

CARD:
{card}

EVIDENCE:
{evidence}
"""


def _has_claude_credentials() -> bool:
    return bool(os.getenv("ANTHROPIC_API_KEY") or os.getenv("ANTHROPIC_AUTH_TOKEN"))


def _ask(client: Any, model: str, effort: str, prompt: str) -> dict:
    """One Stage B call. Returns a verdict dict, or {"retry": reason} when the model failed."""
    req = dict(model=model, max_tokens=4000, messages=[{"role": "user", "content": prompt}],
               output_format=Verdict, output_config={"effort": effort})
    try:
        if model in SERVER_FALLBACK_MODELS:
            resp = client.beta.messages.parse(betas=[FALLBACK_BETA], fallbacks="default", **req)
        else:
            resp = client.messages.parse(**req)
    except (anthropic.RateLimitError, anthropic.APIConnectionError) as e:
        return {"retry": f"{type(e).__name__}"}
    except anthropic.APIStatusError as e:
        if e.status_code >= 500:
            return {"retry": f"api error {e.status_code}"}
        return {"error": f"{type(e).__name__}: {e.message}"}
    except ValueError as e:  # unparsable output
        return {"retry": f"bad output: {e}"}
    tokens = {"input": resp.usage.input_tokens or 0, "output": resp.usage.output_tokens or 0}
    if resp.stop_reason == "refusal" or resp.parsed_output is None:
        return {"retry": f"no verdict ({resp.stop_reason})", "tokens": tokens}
    return {**resp.parsed_output.model_dump(), "tokens": tokens}


def stage_b(card: ActionCard, evidence: dict[str, dict], client: Any = None) -> dict:
    if client is None and not _has_claude_credentials():
        return {"verdict": "pass", "reasons": ["stage B skipped: no ANTHROPIC_API_KEY configured"],
                "fix_hint": None, "stage": "B", "model": None, "skipped": True}
    client = client or anthropic.Anthropic(timeout=60.0, max_retries=2)
    ev = {e.evidence_id: evidence.get(e.evidence_id, {}).get("data") for e in card.evidence}
    card_view = card.model_dump(include={"type", "title_ur", "body_ur", "impact_rs", "urgency", "action", "decision"})
    prompt = STAGE_B_PROMPT.format(card=json.dumps(card_view, ensure_ascii=False, default=str),
                                   evidence=json.dumps(ev, ensure_ascii=False, default=str)[:30000])
    model, out = MODEL_PRIMARY, _ask(client, MODEL_PRIMARY, AGENT_EFFORT, prompt)
    fallback = None
    if "retry" in out and MODEL_FALLBACK != MODEL_PRIMARY:
        fallback = out["retry"]
        model, out = MODEL_FALLBACK, _ask(client, MODEL_FALLBACK, FALLBACK_EFFORT, prompt)
    if "verdict" not in out:
        # a checker outage must never silently pass cards
        reason = out.get("error") or out.get("retry")
        return {"verdict": "fail", "reasons": [f"stage B error: {reason}"], "fix_hint": None, "stage": "B",
                "model": model, "tokens": out.get("tokens"), "infra_error": True}
    return {**out, "stage": "B", "model": model, **({"fallback_from": fallback} if fallback else {})}


def check(card: ActionCard, evidence: dict[str, dict], use_stage_b: bool = True, client: Any = None) -> dict:
    a = stage_a(card, evidence)
    if a["verdict"] == "fail" or not use_stage_b:
        return a | {"model": None}
    b = stage_b(card, evidence, client=client)
    if b["verdict"] == "fail":
        return b
    return {"verdict": "pass", "reasons": b.get("reasons", []), "fix_hint": None, "stage": "A+B",
            "model": b.get("model"), "tokens": b.get("tokens"),
            **({"stage_b_skipped": True} if b.get("skipped") else {}),
            **({"fallback_from": b["fallback_from"]} if b.get("fallback_from") else {})}
