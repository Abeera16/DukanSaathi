# <APP> — Agentic Kiryana Shop Assistant

**A team of AI agents that runs a kiryana shop's back office. The shopkeeper just talks.**

> *"Register likhne ka kaam humara, dukaan chalane ka faisla aap ka."*

The owner speaks in Urdu, Roman Urdu or English. A voice agent records sales, stock, udhaar and the items customers asked for that weren't on the shelf. At night, advisor agents study the shop's own data and prepare tomorrow's most valuable actions: what to restock, whom to collect from, what customers keep asking for, and what to order from tomorrow's distributor. A checker verifies every number before the owner sees it. The owner approves each action with one word: **"haan"**.

**Team:** Esha Shabbir · Uswa Khan · Abeera Amir (SEECS, NUST)
**Built for:** Capital Youth Expo Hackathon 2026 · GDG DevFest "Agents of Change" 2026
**App name:** TBD. Search-replace `<APP>` once decided.

---

## The agents

| Agent | Job | When | Owner |
|---|---|---|---|
| **Munshi** (voice) | Turns one spoken sentence into a confirmed shop record; asks a follow-up if something is missing | Owner presses the mic | Esha |
| **Mashwara** (advisor) | Investigates the shop's data and proposes the top actions for tomorrow, ranked by rupee impact | Nightly 23:30 | Uswa |
| **Khareedari** (ordering) | Prepares one complete order list for each distributor expected tomorrow | Nightly, after Mashwara | Uswa |
| **Wasooli** (collection) | Decides per customer: remind now, wait, or escalate; drafts a polite WhatsApp reminder | Morning 07:30 | Uswa |
| **Jaanch** (checker) | Code checks every number against the tool output, then a review checks the claim, action and tone; failed cards go back for fixing or are dropped | After every agent | Uswa |

**Design rule: agents decide, tools compute.** Every number comes from deterministic, unit-tested analytics tools over the shop's own data (forecasts, stock cover, lost demand, udhaar profiles…). Thresholds and patterns are learned per shop, not hard-coded. Nothing is sent or saved without the owner's "haan". WhatsApp messages open in the owner's own WhatsApp for him to send.

## Architecture

```
Android app (Kotlin + Compose, Room, offline-first)          [Abeera]
        │  HTTPS (X-Shop-Token)                ▲ cards, briefing, audio
        ▼                                      │
FastAPI backend on Cloud Run                                   [Esha + Uswa]
  /v1/munshi/turn ── Munshi (Claude)                           [Esha]
  /v1/sync/push|pull, /v1/tts                                  [Esha]
  /v1/jobs/nightly|morning ── Mashwara → Jaanch → Khareedari → Jaanch → briefing
                              Wasooli → Jaanch                 [Uswa]
  /v1/actions, /v1/briefing/today, /v1/insights/dashboard,
  /v1/agent_runs                                               [Uswa]
  tools/analytics/ ── 16 pure-Python tools (pandas/scipy)      [Uswa]
        │
Firestore (shop data, cards, traces) · Cloud Storage (audio) · Cloud Scheduler · Secret Manager
Claude API (all agents) · ElevenLabs (speech-to-text, Urdu text-to-speech)
```

## Repository layout

```
.
├─ README.md                 this file
├─ .env.example              copy to .env (never commit .env)
├─ docs/plan-updates-uswa.md changes to make in plan.md (models, schema, API)
├─ backend/                  FastAPI + agents + analytics          (Esha + Uswa)
│  ├─ app/                   routes (uswa_routes.py), storage, dev server, demo page (static/)
│  ├─ agents/                runtime, mashwara, jaanch, wasooli, khareedari, briefing, jobs, prompts/
│  ├─ tools/analytics/       16 analytics tools + registry
│  ├─ tests/                 pytest (analytics, agents with a scripted fake model, Firestore fake)
│  ├─ deploy/scheduler.sh    Cloud Scheduler jobs (23:30 / 07:30 PKT)
│  ├─ requirements.txt
│  └─ README_agents.md       details of the advisor/collection/ordering part
├─ seed/                     starter catalog, demo shop generator, planted situations, Firestore loader
├─ eval/                     discovery eval (agents) + utterances.jsonl (voice eval cases)
└─ android/                  Android app                           (Abeera, to be added)
```

## Quick start (backend, local)

Needs Python 3.12.

```bash
python3.12 -m venv .venv
.venv/bin/pip install -r backend/requirements.txt
cp .env.example .env                  # then paste your ANTHROPIC_API_KEY into .env
.venv/bin/python seed/generate_shop.py --end-date 2026-11-27
cd backend && ../.venv/bin/uvicorn app.dev_main:app --port 8080
```

- Demo console: http://localhost:8080/ui/ (dashboard, "Run night agents", cards with Haan/Nahi/Kyun?, agent traces)
- API explorer: http://localhost:8080/docs

**Run the tests** (free, no API key needed):
```bash
cd backend && ../.venv/bin/python -m pytest -q
```

**Discovery eval** (do the agents find the 7 planted situations?):
```bash
.venv/bin/python eval/run_agent_discovery_eval.py --tools-only   # free, analytics only
.venv/bin/python eval/run_agent_discovery_eval.py --runs 5       # real agents, uses API credits
```

## Configuration (`.env`)

| Variable | Purpose |
|---|---|
| `ANTHROPIC_API_KEY` | Claude API key (the only key the agents need) |
| `CLAUDE_PRIMARY_MODEL` / `AGENT_EFFORT` | Model and effort for every agent and the checker (default `claude-haiku-5-5`, `low`) |
| `CLAUDE_FALLBACK_MODEL` / `FALLBACK_EFFORT` | Used only if the primary model refuses or fails (default `claude-sonnet-5-5`, `low`) |
| `STORE` | `local` (JSON files, demo) or `firestore` |
| `SEED_SHOP_PATH`, `DEMO_SHOP_ID` | Demo shop used by the local store |
| `JOBS_OIDC_AUDIENCE`, `JOBS_INVOKER_EMAIL` | Cloud Scheduler authentication on Cloud Run |

## External APIs and libraries (disclosure)

| Name | Used for |
|---|---|
| **Anthropic Claude API** (`anthropic`; models `claude-haiku-5-5`, fallback `claude-sonnet-5-5`) | All agents: Munshi, Mashwara, Khareedari, Wasooli, Jaanch review |
| **ElevenLabs** (Scribe speech-to-text, Urdu text-to-speech) | Voice input and spoken read-back / briefing (Esha) |
| **Google Cloud**: Cloud Run, Firestore, Cloud Scheduler, Cloud Storage, Secret Manager | Hosting, database, scheduled agent runs, audio files, API keys |
| **WhatsApp `wa.me` deep links** | Owner-sent reminders and distributor orders (no API, no cost) |
| FastAPI, Uvicorn, Pydantic | Backend API |
| pandas, NumPy, SciPy | Analytics tools (forecasting, statistics) |
| google-cloud-firestore, google-auth | Firestore access, Scheduler token check |
| python-dotenv, httpx, pytest | Config, HTTP, tests |
| Android: Kotlin, Jetpack Compose, Room, WorkManager, Retrofit/OkHttp | Mobile app (Abeera) |

*Every external API and library used anywhere in the project must be listed here (CYE rule). Esha and Abeera: add yours.*

## Google Cloud usage

| Service | What we use it for | Owner |
|---|---|---|
| Cloud Run | Hosts the FastAPI backend and all agents | Esha |
| Firestore | Shop data, action cards, agent traces | Esha (setup), Uswa (agent outputs) |
| Cloud Scheduler | Nightly (23:30) and morning (07:30) agent runs | Uswa |
| Cloud Storage | Text-to-speech and briefing audio | Esha |
| Secret Manager | API keys | Esha |

## Results so far

- **Analytics tools:** surface all **7/7** planted situations in the demo shop, checked on 7 random seeds.
- **Real agents (earlier Sonnet setup, 5 runs):** found **5.6 of 7** planted situations on average; cheeni, Dalda, Surf margin, slow movers and collection decisions 5/5; cold-drinks dip 3/5; missing regular 0/5. 81% of drafts passed the checker first time; the rest were fixed or dropped before reaching the owner. About $0.30 per night.
- **Current setup (Haiku, low effort):** to be re-measured before the slides.

## Team sections

- **Advisor agents, analytics, scheduling, seed data and evals (Uswa):** see [`backend/README_agents.md`](backend/README_agents.md)
- **Munshi voice agent, backend, cloud (Esha):** *to be added*
- **Android app (Abeera):** *to be added*
