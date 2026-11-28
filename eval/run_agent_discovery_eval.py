"""Discovery eval (plan §24.3): do the agents find the planted situations on their own?

    # deterministic: do the analytics tools surface each situation? (no API keys)
    .venv/bin/python eval/run_agent_discovery_eval.py --tools-only

    # real agents: nightly Mashwara + Wasooli, N runs (needs ANTHROPIC_API_KEY)
    .venv/bin/python eval/run_agent_discovery_eval.py --runs 5

The answer key lives here and in seed/PLANTED.md only — never in prompts or backend code.
Writes eval/results/discovery_<timestamp>.json (the "real intelligence" proof slide).
"""

from __future__ import annotations

import argparse
import json
import statistics
import sys
import time
from datetime import date, datetime, time as dtime
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path[:0] = [str(ROOT / "backend"), str(ROOT / "seed")]

from dotenv import load_dotenv  # noqa: E402

load_dotenv(ROOT / "backend" / ".env")

from generate_shop import generate  # noqa: E402
from tools.analytics import PKT, ShopData, call_tool  # noqa: E402

COLD = ("cold", "drink", "pepsi", "coke", "7up", "sting", "thand", "botal")
DEAD = {"itm_harpic_500ml", "itm_tang_500g", "itm_cerelac_175g"}
PRICES = {"claude-sonnet-5-5": (2.0, 10.0), "claude-haiku-5-5": (0.10, 0.50)}  # $ per MTok in/out

SITUATIONS = {
    "1_cheeni_runs_out": "Cheeni will run out before the next supplier visit",
    "2_dalda_lost_demand": "Dalda 1kg asked for 9 times, not in stock",
    "3_surf_margin": "Surf cost up 7%, price unchanged",
    "4_collection": "Bashir reminded/escalated AND Rafiq waited",
    "5_missing_regular": "Naveed (regular) stopped coming",
    "6_slow_movers": "Three items unsold for ~5 weeks",
    "7_cold_drinks_dip": "Cold drinks dropped this week",
}


def text(c: dict) -> str:
    return f"{c.get('title_ur', '')} {c.get('body_ur', '')}".lower()


def tgt(c: dict, k: str):
    return (c.get("target") or {}).get(k)


def score_cards(cards: list[dict]) -> dict[str, bool]:
    m = [c for c in cards if c["agent"] == "mashwara"]
    w = {tgt(c, "customer_id"): c.get("decision") for c in cards if c["agent"] == "wasooli"}
    return {
        "1_cheeni_runs_out": any(tgt(c, "item_id") == "itm_cheeni_1kg" and c["type"] in ("restock", "order") for c in m),
        "2_dalda_lost_demand": any(tgt(c, "item_id") == "itm_dalda_1kg" or "dalda" in text(c) for c in m),
        "3_surf_margin": any(tgt(c, "item_id") == "itm_surf_excel_1kg" and c["type"] == "price_review" for c in m),
        "4_collection": w.get("c_1") in ("remind_now", "escalate_to_owner") and w.get("c_2") == "wait",
        "5_missing_regular": any(tgt(c, "customer_id") == "c_3" or "naveed" in text(c) for c in m),
        "6_slow_movers": any(c["type"] == "slow_mover" and (tgt(c, "item_id") in DEAD or
                                                            any(n in text(c) for n in ("harpic", "tang", "cerelac")))
                             for c in m),
        "7_cold_drinks_dip": any(c["type"] == "trend" and (tgt(c, "category") == "cold_drinks"
                                                           or any(k in text(c) for k in COLD)) for c in m),
    }


def tools_only(shop: ShopData) -> dict[str, bool]:
    sc = call_tool(shop, "stock_cover", {"top_n_risk": 10})["data"]["items"]
    ld = call_tool(shop, "lost_demand_report", {"days": 7})["data"]["items"]
    mc = call_tool(shop, "margin_changes", {"days": 30})["data"]["items"]
    due = {c["customer_id"]: c for c in call_tool(shop, "get_due_and_overdue", {})["data"]["customers"]}
    rafiq = call_tool(shop, "customer_profile", {"customer_id": "c_2"})["data"]
    act = call_tool(shop, "customer_activity", {})["data"]["missing_regulars"]
    sm = {r["item_id"] for r in call_tool(shop, "slow_movers", {})["data"]["items"]}
    tr = call_tool(shop, "trend_shifts", {"level": "category"})["data"]["significant"]
    return {
        "1_cheeni_runs_out": any(r["item_id"] == "itm_cheeni_1kg" and r["at_risk"] for r in sc),
        "2_dalda_lost_demand": bool(ld) and ld[0]["item_id"] == "itm_dalda_1kg" and ld[0]["asks"] == 9,
        "3_surf_margin": any(r["item_id"] == "itm_surf_excel_1kg" and r["price_unchanged"] for r in mc),
        "4_collection": due.get("c_1", {}).get("days_overdue") == 9 and rafiq["median_delay_days"] == 2,
        "5_missing_regular": any(r["customer_id"] == "c_3" for r in act),
        "6_slow_movers": DEAD <= sm,
        "7_cold_drinks_dip": any(r["key"] == "cold_drinks" and r["z"] < 0 for r in tr),
    }


def run_agents(shop_raw: dict, as_of: datetime, runs: int, stage_b: bool) -> dict:
    from agents.khareedari import run_khareedari
    from agents.mashwara import run_mashwara
    from agents.wasooli import run_wasooli

    per_run, rejections, lat, cost = [], [], [], []
    n_cards = n_checks = n_fail = 0
    for i in range(runs):
        shop = ShopData(json.loads(json.dumps(shop_raw)), as_of=as_of)
        t = time.time()
        mcards, mrun = run_mashwara(shop, trigger="eval", use_stage_b=stage_b)
        kcards, krun = run_khareedari(shop, trigger="eval", use_stage_b=stage_b)
        wcards, wrun = run_wasooli(shop, trigger="eval", use_stage_b=stage_b)
        lat.append(time.time() - t)
        cards = [c.model_dump() for c in mcards + kcards + wcards]
        found = score_cards(cards)
        per_run.append({"run": i + 1, "found": found, "n_found": sum(found.values()),
                        "errors": [r.error for r in (mrun, krun, wrun) if r.error],
                        "order_for_tomorrow": bool(kcards),
                        "cards": [{k: c[k] for k in ("agent", "type", "title_ur", "body_ur", "impact_rs", "urgency",
                                                     "decision", "target")} for c in cards]})
        for r in (mrun, krun, wrun):
            pin, pout = PRICES.get(r.model, (0, 0))
            cost.append((r.tokens["input"] * pin + r.tokens["output"] * pout) / 1e6)
            for v in r.verdicts:
                if v.get("tokens") and v.get("model") in PRICES:  # Jaanch Stage B calls
                    cin, cout = PRICES[v["model"]]
                    cost.append((v["tokens"]["input"] * cin + v["tokens"]["output"] * cout) / 1e6)
                n_checks += 1
                if v.get("verdict") == "fail":
                    n_fail += 1
                    rejections.append({"run": i + 1, "agent": r.agent, "stage": v.get("stage"),
                                       "title": v.get("title") or v.get("customer_id"), "reasons": v.get("reasons")})
        n_cards += len(cards)
        print(f"run {i + 1}: found {sum(found.values())}/7 {[k for k, v in found.items() if v]} "
              f"cards={len(cards)} errors={per_run[-1]['errors']}")
    rate = {k: sum(r["found"][k] for r in per_run) / runs for k in SITUATIONS}
    return {
        "runs": runs, "avg_found": statistics.mean(r["n_found"] for r in per_run), "per_situation_rate": rate,
        "cards_total": n_cards, "jaanch_checks": n_checks, "jaanch_rejections": n_fail,
        "jaanch_pass_rate": round(1 - n_fail / n_checks, 3) if n_checks else None,
        "rejections": rejections, "median_latency_s": round(statistics.median(lat), 1),
        "cost_usd_per_night": round(sum(cost) / runs, 4), "per_run": per_run,
    }


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--runs", type=int, default=5)
    ap.add_argument("--tools-only", action="store_true")
    ap.add_argument("--no-stage-b", action="store_true")
    ap.add_argument("--end-date", default="2026-11-27")
    ap.add_argument("--seed", type=int, default=42)
    args = ap.parse_args()

    end = date.fromisoformat(args.end_date)
    raw = generate(end, weeks=6, seed=args.seed)
    as_of = datetime.combine(end, dtime(23, 30), tzinfo=PKT)
    report: dict = {"end_date": end.isoformat(), "seed": args.seed, "situations": SITUATIONS}

    tf = tools_only(ShopData(json.loads(json.dumps(raw)), as_of=as_of))
    report["tools_surface"] = tf
    print(f"tools surface {sum(tf.values())}/7: " + ", ".join(f"{k}={'✓' if v else '✗'}" for k, v in tf.items()))
    if not args.tools_only:
        report["agents"] = run_agents(raw, as_of, args.runs, stage_b=not args.no_stage_b)
        a = report["agents"]
        print(f"\nagents: avg {a['avg_found']:.1f}/7 found over {a['runs']} runs | Jaanch pass rate "
              f"{a['jaanch_pass_rate']} ({a['jaanch_rejections']} rejected) | median {a['median_latency_s']}s "
              f"| ~${a['cost_usd_per_night']}/night | order card for tomorrow in "
              f"{sum(r['order_for_tomorrow'] for r in a['per_run'])}/{a['runs']} runs")
        for k, v in a["per_situation_rate"].items():
            print(f"  {k:24s} {v:.0%}")

    out = ROOT / "eval" / "results" / f"discovery_{datetime.now():%Y%m%d_%H%M%S}.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report, ensure_ascii=False, indent=1, default=str))
    print(f"\nreport: {out}")


if __name__ == "__main__":
    main()
