"""Munshi accuracy + latency eval (plan.md §24.1).

Runs every case in eval/utterances.jsonl through the real Munshi agent (text input,
real Claude API) against the fixture shop, answering one follow-up where the case
provides one. Reports intent / amount / date / customer accuracy, follow-up
appropriateness and median / p90 latency.

Costs real API tokens (Claude Haiku 5.5, ~44-60 turns). Run from the repo root:
    backend/.venv/Scripts/python eval/run_munshi_eval.py            (Windows)
    backend/.venv/bin/python eval/run_munshi_eval.py                (macOS/Linux)
Options: --only 1,2,3   --model claude-haiku-5-5
"""

from __future__ import annotations

import argparse
import asyncio
import json
import statistics
import sys
import time
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "backend"))

import anthropic  # noqa: E402
import httpx  # noqa: E402

from agents.munshi import MunshiService, TurnRequest  # noqa: E402
from app.config import Settings  # noqa: E402
from app.speech import SttChain, TtsService  # noqa: E402
from app.datastore.memory import MemoryStore  # noqa: E402
from tests.munshi.fixture_shop import CLIENT_TIME, load_into  # noqa: E402

MAIN_TYPES = ("udhaar", "payment_in", "sale", "stock_in", "lost_demand")


def _main_record(records: list[dict]) -> dict | None:
    for t in MAIN_TYPES:
        for r in records:
            if r["type"] == t:
                return r
    return None


def score(case: dict, first: dict, final: dict) -> dict:
    exp = case["expected"]
    records = [p["record"] for p in final.get("proposals", []) if p.get("kind") == "record"]
    customers = [p["customer"] for p in final.get("proposals", []) if p.get("kind") == "customer"]
    main = _main_record(records) or {}
    out: dict[str, bool | None] = {}
    out["followup_ok"] = (first["type"] == "question") == case["needs_followup"]
    out["intent"] = final["type"] == "proposal" and sorted({r["type"] for r in records}) == sorted(exp["intent"])
    if "amount" in exp:
        out["amount"] = main.get("amount") is not None and abs(float(main["amount"]) - exp["amount"]) < 0.01
    if "promise_date" in exp:
        out["date"] = main.get("promise_date") == exp["promise_date"]
    if "customer_id" in exp:
        out["customer"] = any(r.get("customer_id") == exp["customer_id"] for r in records)
    if exp.get("new_customer"):
        out["customer"] = bool(customers) and main.get("customer_id") == customers[0]["id"]
    if "supplier_id" in exp:
        out["supplier"] = main.get("supplier_id") == exp["supplier_id"]
    if "items" in exp:
        got = sorted((ln["item_id"], float(ln["qty"])) for ln in main.get("items") or [])
        out["items"] = got == sorted((i["item_id"], float(i["qty"])) for i in exp["items"])
    if "lost_count" in exp:
        out["lost_count"] = main.get("lost_count") == exp["lost_count"]
    if "lost_item_id" in exp:
        out["lost_item"] = main.get("lost_item_id") == exp["lost_item_id"]
    return out


async def run(args: argparse.Namespace) -> None:
    settings = Settings(environment="test", stt_providers="", tts_providers="")
    if args.model:
        settings.munshi_model = args.model
    if not settings.anthropic_api_key:
        sys.exit("Set ANTHROPIC_API_KEY (env or backend/.env) to run the eval.")
    cases = [json.loads(line) for line in (ROOT / "eval" / "munshi_utterances.jsonl").read_text(encoding="utf-8").splitlines() if line.strip()]
    if args.only:
        wanted = {int(x) for x in args.only.split(",")}
        cases = [c for c in cases if c["id"] in wanted]

    claude = anthropic.AsyncAnthropic(api_key=settings.anthropic_api_key)
    results, latencies = [], []
    async with httpx.AsyncClient() as http:
        for case in cases:
            store = MemoryStore()
            await load_into(store, "eval_shop")
            svc = MunshiService(settings, store, claude, SttChain(settings, http), TtsService(settings, http, store))
            t0 = time.perf_counter()
            first = await svc.turn("eval_shop", TurnRequest(text=case["input"], client_time=CLIENT_TIME, want_audio=False))
            latencies.append(first["latency_ms"])
            final = first
            if first["type"] == "question" and case.get("answer"):
                final = await svc.turn(
                    "eval_shop", TurnRequest(text=case["answer"], session_id=first["session_id"], client_time=CLIENT_TIME, want_audio=False)
                )
                latencies.append(final["latency_ms"])
            s = score(case, first, final)
            results.append(
                {
                    "id": case["id"],
                    "input": case["input"],
                    "scores": s,
                    "first": first.get("type"),
                    "final": final.get("type"),
                    "question": first.get("question_ur"),
                    "readback": final.get("readback_ur"),
                    "records": [p.get("record") or p.get("customer") for p in final.get("proposals", [])],
                    "wall_ms": int((time.perf_counter() - t0) * 1000),
                }
            )
            mark = "PASS" if all(v for v in s.values() if v is not None) else "FAIL"
            print(f"[{mark}] #{case['id']:>2} {case['input'][:55]:<55} {s}")

    metrics: dict[str, float] = {}
    for key in ("intent", "amount", "date", "customer", "supplier", "items", "followup_ok", "lost_count", "lost_item"):
        vals = [r["scores"][key] for r in results if key in r["scores"]]
        if vals:
            metrics[f"{key}_accuracy"] = round(sum(vals) / len(vals), 3)
            metrics[f"{key}_n"] = len(vals)
    metrics["all_fields_correct"] = round(sum(all(r["scores"].values()) for r in results) / max(1, len(results)), 3)
    if latencies:
        metrics["latency_median_ms"] = int(statistics.median(latencies))
        metrics["latency_p90_ms"] = int(sorted(latencies)[max(0, int(len(latencies) * 0.9) - 1)])
    print(json.dumps(metrics, indent=2))
    out_dir = ROOT / "eval" / "results"
    out_dir.mkdir(exist_ok=True)
    out = out_dir / f"munshi_{datetime.now().strftime('%Y%m%d_%H%M%S')}.json"
    out.write_text(
        json.dumps({"model": settings.munshi_model, "metrics": metrics, "cases": results}, ensure_ascii=False, indent=2), encoding="utf-8"
    )
    print(f"saved {out}")


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--only", default="")
    p.add_argument("--model", default="")
    asyncio.run(run(p.parse_args()))
