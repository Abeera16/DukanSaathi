# Advisor agents, analytics and seed data (Uswa)

This is Uswa's section of the project README; paste it in when the main `README.md` exists.

## What's here

| Path | What it is |
|---|---|
| `backend/tools/analytics/` | 16 deterministic analytics tools (plan §8, §15.2). Pure pandas/scipy over the shop's own records; each returns `{evidence_id, tool, args, data, confidence}` |
| `backend/agents/mashwara.py` | Nightly advisor: investigates with tools, submits ≤6 cards |
| `backend/agents/jaanch.py` | Checker: Stage A code number check (Urdu digits and number words), Stage B review by Claude |
| `backend/agents/khareedari.py` | Ordering agent: one order list per distributor expected tomorrow, quantities only from `reorder_suggestions` (can trim, never inflate), WhatsApp to the distributor |
| `backend/agents/wasooli.py` | Collection agent: remind / wait / escalate per customer, with limits enforced in code |
| `backend/agents/briefing.py` | Top 3 cards by impact × urgency, then a Roman-Urdu script, then TTS (Esha's `app/tts.py`, if present) |
| `backend/agents/jobs.py` | Nightly and morning orchestration |
| `backend/agents/runtime.py` | Minimal tool-use loop with tracing (**Esha owns this file per plan §22**; swap in hers) |
| `backend/app/uswa_routes.py` | `/v1/jobs/nightly`, `/v1/jobs/morning`, `/v1/actions`, `/v1/actions/{id}/status`, `/v1/briefing/today`, `/v1/insights/dashboard`, `/v1/agent_runs`, `/v1/agent_runs/{id}` |
| `backend/app/store.py` | Local JSON store (dev and demo) or Firestore (`STORE=firestore`) |
| `backend/deploy/scheduler.sh` | Cloud Scheduler jobs (23:30 and 07:30 PKT) with an OIDC token |
| `seed/` | Starter catalog (62 items), 6-week shop generator, `PLANTED.md` answer key, Firestore loader |
| `eval/run_agent_discovery_eval.py` | Do the agents find the 7 planted situations? |
| `eval/utterances.jsonl` | 43 labelled voice/text cases for Munshi's eval (§24.1, shared with Esha) |
| `backend/tests/fake_firestore.py` | In-memory Firestore stand-in used to test the Firestore code without a GCP project |
| `docs/plan-updates-uswa.md` | Every change to make in `plan.md` (models, card schema, API, impact rules) |

## Models (to save credits)

Every agent (Mashwara, Wasooli, Khareedari) and the Jaanch Stage B check run on **Claude Haiku 5.5 at low effort**.
**Claude Sonnet 5.5 at low effort is used only as a fallback**: if Haiku refuses, is overloaded or rate-limited, or the
connection fails, the same conversation continues on Sonnet (`agent_runs.fallback_used` records it). Change this in `backend/.env`
with `CLAUDE_PRIMARY_MODEL`, `CLAUDE_FALLBACK_MODEL`, `AGENT_EFFORT` and `FALLBACK_EFFORT`.

Trade-off: the checker now runs on the same model as the agents, so the independent part of the check is Stage A (code
verifies every number) plus a separate, evidence-only review prompt. The pitch line should be "code and a second review
check every card", not "a different model checks it".

## Run it

Everything runs on the one app server (`app/main.py`), configured by `backend/.env`.

```bash
python3.12 -m venv .venv && .venv/bin/pip install -r backend/requirements-dev.txt
cp backend/.env.example backend/.env       # fill in ANTHROPIC_API_KEY, and DEMO_MODE=true for /ui
cd backend && ../.venv/bin/python -m pytest -q
../.venv/bin/uvicorn app.main:app --port 8000
```

In a second terminal, from the repo root, load the 6-week demo shop through the real API (signup + sync):

```bash
.venv/bin/python seed/push_to_app.py
```

It prints the shop token and a link, `http://localhost:8000/ui/#token=...`. "Run night agents" calls Claude (uses credits).
With `STORE_BACKEND=memory` the shop lives only while the server runs, so run `push_to_app.py` again after a restart.

Discovery eval: `.venv/bin/python eval/run_agent_discovery_eval.py --tools-only` (free), `--runs 5` (uses credits).

## Status (28 Nov)

- **Built:** 16 analytics tools; Mashwara, Jaanch, Wasooli and Khareedari; briefing; all §14 routes; seed data and planted situations; discovery eval; voice-eval cases; demo page.
- **Measured with real Claude** (earlier Sonnet setup): 5.6/7 planted situations found on average over 5 runs, about $0.30 per night. **Not yet re-measured with the Haiku/low-effort setup.**
- **Deploy:** Render + Firestore, steps in the root [README](../README.md#deployment-render-free). The Firestore path is tested against a fake and Esha's store; the first real run is the deploy. Shop data is cached in memory and refreshed with only changed documents (free-plan read quota).
- **Not set up yet:** Cloud Scheduler for the 23:30 / 07:30 runs (`deploy/scheduler.sh`); until then the owner runs the agents from the app.
- **Tests:** 158 pass (Uswa's and Esha's), run offline with no API key. Run `../.venv/bin/python -m pytest -q` in `backend/`.

## Demo console (web page)

A web page for testing and recording the demo before the Android app is ready (the real app is Abeera's).
The app server serves it at `/ui` when `DEMO_MODE=true`. It uses the shop's `X-Shop-Token`, like the phone.
Open it with the link `seed/push_to_app.py` prints, or click the key button and paste a token.

- **Aaj ke kaam**: morning briefing (with "Suno" read-aloud) and action cards with Haan / Badlo / Nahi / Kyun?
- **Udhaar**: Wasooli's remind / wait / escalate decisions and the due/overdue table
- **Dukaan ka haal**: dashboard (sales, udhaar, stock at risk, lost demand, slow movers, margin squeeze, top sellers, peak hours). Each panel's "Kyun?" shows the raw tool output
- **Agent runs**: every tool call each agent made and the checker's verdicts, including rejected drafts
- **Header**: demo date picker, "Run night agents" (Mashwara + Wasooli) and "Run morning", plus a Stage B (second-model check) toggle

## For Esha (integration)

- Done: `app/main.py` mounts the router, swaps in `X-Shop-Token` auth, and runs the agents on Esha's store through `app.store.DatastoreStore` (briefing audio via her `TtsService`). The console is served at `/ui` (DEMO_MODE only). `backend/.env` is loaded into the environment at startup for the agents (never under pytest).
- Briefing audio: `main.py` installs a hook (`briefing.set_tts`) that calls `TtsService.speak(script, "ur")`. Without TTS keys, `audio_url` is null.
- `Item` gained two optional fields, `pack_size` and `name_ur` (orders round to whole packs). **Abeera:** add them to the Room entity.
- `runtime.run_agent(...)` is called from `mashwara.py` and `wasooli.py`. Keep that signature or adapt those two call sites.

## For Abeera (app)

- Cards follow plan §13.3, plus `target`, `decision` and `run_id`. **Haan** on a card opens `action.payload.url` (a wa.me link) or applies `update_price`. Then the app POSTs `/v1/actions/{id}/status` with `executed`, which also logs the reminder for Wasooli.
- `action.payload.send_after` appears when a reminder was drafted during quiet hours.
- Wasooli's **wait** decisions are cards with `decision: "wait"` and `action.kind: "none"`. Show them on the customer page, not in "Aaj ke kaam".
- For the **Kyun?** screen, use `card.evidence[]` for the numbers and `GET /v1/agent_runs/{run_id}` for the steps and the full tool outputs.
- For the demo date control, pass `as_of` in the job body and on `/v1/insights/dashboard`.

## Plan changes to agree with the team

- **One provider and one model: Claude Haiku 5.5 (low effort) everywhere, Sonnet 5.5 (low effort) only as fallback.** Replaces Sonnet for Mashwara and Gemini for Jaanch/Khareedari (plan §6.2, §6.3, §6.5, §12, §20), to save credits.
- **DevFest Google requirement (§20):** Google usage now is Firestore and the Gemini API (Esha's fallback speech-to-text); Cloud Scheduler and Cloud Run are ready but not set up. The advisor agents use Claude only. Check this satisfies the GDG rules.

## Contract additions (update plan §13.3 / §14)

- Card fields `target {item_id?, customer_id?, supplier_id?}`, `decision`, `run_id`. Statuses `rejected` and `expired` (unacted cards replaced by the next run).
- New card type `missing_regular`.
- `POST /v1/actions/{id}/status` body: `{status, outcome?, edited_text?}`.
- Job body: `{shop_ids?, as_of?, with_collection?, stage_b?}`.

## External APIs and libraries (CYE disclosure)

Claude API (`anthropic`; models `claude-haiku-5-5`, fallback `claude-sonnet-5-5`), Google Cloud Firestore (Cloud Scheduler optional), FastAPI, Pydantic, pandas, NumPy, SciPy, httpx, python-dotenv, pytest. The full project list is in the root README.
