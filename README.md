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
FastAPI backend, one Docker service (Render; Cloud Run-ready)  [Esha + Uswa]
  /v1/munshi/turn ── Munshi (Claude)                           [Esha]
  /v1/sync/push|pull, /v1/tts                                  [Esha]
  /v1/jobs/nightly|morning ── Mashwara → Jaanch → Khareedari → Jaanch → briefing
                              Wasooli → Jaanch                 [Uswa]
  /v1/actions, /v1/briefing/today, /v1/insights/dashboard,
  /v1/agent_runs                                               [Uswa]
  tools/analytics/ ── 16 pure-Python tools (pandas/scipy)      [Uswa]
        │
Firestore (shop data, cards, traces, audio cache)
Claude API (all agents) · speech: ElevenLabs, Groq, Gemini, Uplift
```

## Repository layout

```
.
├─ README.md                 this file
├─ docs/plan-updates-uswa.md changes to make in plan.md (models, schema, API)
├─ backend/                  FastAPI + agents + analytics          (Esha + Uswa)
│  ├─ app/                   main.py (the server), routes, auth, sync, speech, storage, owner console (static/)
│  ├─ agents/                runtime, mashwara, jaanch, wasooli, khareedari, briefing, jobs, prompts/
│  ├─ tools/analytics/       16 analytics tools + registry
│  ├─ tests/                 pytest: analytics, agents (fake model), Munshi, sync, API (157 tests, no keys)
│  ├─ deploy/scheduler.sh    Cloud Scheduler jobs (23:30 / 07:30 PKT)
│  ├─ .env.example           copy to backend/.env (never commit .env)
│  ├─ requirements.txt
│  └─ README_agents.md       details of the advisor/collection/ordering part
├─ seed/                     catalog, demo shop generator, planted situations, push_to_app.py (load via the API)
├─ eval/                     discovery eval (agents) + utterances.jsonl (voice eval cases)
└─ android/                  Android app                           (Abeera, to be added)
```

## Quick start (backend, local)

Needs Python 3.12. One server (`backend/app/main.py`), one config file (`backend/.env`).

```bash
python3.12 -m venv .venv
.venv/bin/pip install -r backend/requirements-dev.txt
cp backend/.env.example backend/.env      # fill in ANTHROPIC_API_KEY (+ speech keys); DEMO_MODE=true for the consoles
cd backend && ../.venv/bin/uvicorn app.main:app --port 8000
```

In a second terminal (repo root), load the 6-week demo shop through the real API:
```bash
.venv/bin/python seed/push_to_app.py      # prints the shop token and the owner-console link
```

- Owner console (advisor agents): the `http://localhost:8000/ui/#token=...` link printed above
- Munshi voice console: http://localhost:8000/demo
- API explorer: http://localhost:8000/docs

**Run the tests** (free, no API key needed):
```bash
cd backend && ../.venv/bin/python -m pytest -q
```

**Discovery eval** (do the agents find the 7 planted situations?):
```bash
.venv/bin/python eval/run_agent_discovery_eval.py --tools-only   # free, analytics only
.venv/bin/python eval/run_agent_discovery_eval.py --runs 5       # real agents, uses API credits
```

## Configuration (`backend/.env`)

All settings are listed with comments in [`backend/.env.example`](backend/.env.example). The main ones:

| Variable | Purpose |
|---|---|
| `ANTHROPIC_API_KEY` | Claude API key, used by Munshi and all advisor agents |
| `STORE_BACKEND` | `memory` (local, not persistent) or `firestore` (+ `FIREBASE_CREDENTIALS_*`, `FIRESTORE_PROJECT_ID`) |
| `ENVIRONMENT`, `DEMO_MODE`, `SHOP_SIGNUP_KEY` | `prod` locks things down; `DEMO_MODE=true` serves `/demo` and `/ui`; signup key protects `POST /v1/shops` |
| `MUNSHI_MODEL` / `MUNSHI_FALLBACK_MODEL` / `MUNSHI_EFFORT` | Munshi (voice) model |
| `CLAUDE_PRIMARY_MODEL` / `AGENT_EFFORT` | Advisor agents and the checker (default `claude-haiku-5-5`, `low`) |
| `CLAUDE_FALLBACK_MODEL` / `FALLBACK_EFFORT` | Used only if the primary refuses or fails (default `claude-sonnet-5-5`, `low`) |
| `STT_PROVIDERS`, `TTS_PROVIDERS` + provider keys | Speech-to-text and text-to-speech chains (ElevenLabs, Groq, Gemini, Uplift) |
| `JOBS_OIDC_AUDIENCE`, `JOBS_INVOKER_EMAIL` | Cloud Scheduler authentication for `/v1/jobs/*` (required when `ENVIRONMENT=prod`) |

## Deployment (Render, free)

The backend is one Docker service (`backend/Dockerfile`), described in [`render.yaml`](render.yaml).
Shop data lives in Firestore (Firebase Spark plan, free), so it survives restarts.

1. **Firebase key.** Firebase console → project → ⚙️ Project settings → Service accounts → *Generate new private key*.
   Keep the file outside the repo. Copy it as one line:
   ```bash
   python3 -c "import json,sys; print(json.dumps(json.load(open(sys.argv[1]))))" ~/Downloads/<key>.json | pbcopy
   ```
2. **Render.** render.com → sign in with GitHub → *New → Blueprint* → this repo, branch `main`.
   Fill in the secret values it asks for: `FIREBASE_CREDENTIALS_JSON` (paste), `ANTHROPIC_API_KEY`, `SHOP_SIGNUP_KEY`
   and the speech keys (`ELEVENLABS_API_KEY`, `GROQ_API_KEY`, `GEMINI_API_KEY`, `UPLIFT_API_KEY`, `UPLIFT_VOICES`,
   `ELEVENLABS_VOICES`). Leave `PUBLIC_BASE_URL` empty and deploy (5–10 min).
3. **Base URL.** Copy the service URL (e.g. `https://dukansaathi-api.onrender.com`), set it as `PUBLIC_BASE_URL`
   in *Environment* (it builds the audio links) and save; Render redeploys.
4. **Check.** `https://<url>/v1/health` shows `"status": "ok"` and `"store": "firestore"`.
5. **Demo shop (optional).** `.venv/bin/python seed/push_to_app.py --url https://<url>` loads the 6-week demo shop
   through the real API and prints the owner-console link. It writes about 3,600 documents (free limit: 20,000 a day).

Good to know:
- Free instances sleep after ~15 min idle; the first request then takes ~50 s. Open `/v1/health` before a demo.
- `render.yaml` has `autoDeploy: false`: after a push, click *Manual Deploy* in Render.
- Firestore's free plan allows 50,000 reads a day. The server keeps a copy of each shop in memory and reads only
  changed documents, so dashboards and agent runs stay cheap; a restart reads each shop once in full.
- Nightly (23:30) and morning (07:30) runs need a scheduler. Render's free plan has none; until one is set up
  (Cloud Scheduler, `backend/deploy/scheduler.sh`), the owner runs the agents from the app ("Run agents now").

## Using the API from the app (Abeera)

- **Base URL:** the Render URL. All endpoints are listed at `https://<url>/docs`.
- **New shop:** `POST /v1/shops` with header `X-Signup-Key: <SHOP_SIGNUP_KEY>` returns `{shop_id, token}`.
  Store the token on the phone; send it as `X-Shop-Token` on every other call.
- **Shop profile:** `GET /v1/shop`, `PATCH /v1/shop` (name, city, wake word, languages); `GET /v1/ledger/summary` (stock and udhaar balances).
- **Data:** `POST /v1/sync/push` (items, customers, suppliers, records, action updates) and `GET /v1/sync/pull?since=`.
  Timestamps are epoch milliseconds; stock is computed by the server.
- **Voice:** `POST /v1/munshi/turn`; audio links come from `/v1/tts` and `/v1/audio/{key}`.
- **Advisor agents:** `GET /v1/actions`, `POST /v1/actions/{id}/status`, `GET /v1/briefing/today`,
  `GET /v1/insights/dashboard`, `GET /v1/agent_runs` and `/v1/agent_runs/{id}` (the "Kyun?" screen),
  `POST /v1/jobs/nightly` with the shop token ("Run agents now", uses Claude credits).
- **Errors:** always `{"error": {"code", "message_ur", "message_en"}}`; 401 means a missing or wrong token.
- Field-level changes for the Room entities (`pack_size`, card `target`/`decision`/`run_id`...) are in
  [`docs/plan-updates-uswa.md`](docs/plan-updates-uswa.md).

## External APIs and libraries (disclosure)

| Name | Used for |
|---|---|
| **Anthropic Claude API** (`anthropic`; models `claude-haiku-5-5`, fallback `claude-sonnet-5-5`) | All agents: Munshi, Mashwara, Khareedari, Wasooli, Jaanch review |
| **ElevenLabs** (Scribe speech-to-text, text-to-speech) | Voice input, spoken read-back and the morning briefing (Esha) |
| **Groq** (Whisper large-v3) and **Google Gemini API** (Flash, audio input) | Fallback speech-to-text providers, free tiers (Esha) |
| **Uplift AI** | Urdu text-to-speech with Pakistani voices, free tier (Esha) |
| **Firebase / Google Cloud Firestore** (Spark plan) | Database: shop data, action cards, agent traces, audio cache |
| **Render** (free web service, Docker) | Hosting the backend |
| **WhatsApp `wa.me` deep links** | Owner-sent reminders and distributor orders (no API, no cost) |
| FastAPI, Uvicorn, Pydantic, pydantic-settings, python-multipart | Backend API, config, audio uploads |
| RapidFuzz | Fuzzy matching of spoken item and customer names (Munshi) |
| pandas, NumPy, SciPy | Analytics tools (forecasting, statistics) |
| google-cloud-firestore, google-auth | Firestore access, Scheduler token check |
| python-dotenv, httpx, pytest | Config, HTTP, tests |
| Android: Kotlin, Jetpack Compose, Room, WorkManager, Retrofit/OkHttp | Mobile app (Abeera) |

*Every external API and library used anywhere in the project must be listed here (CYE rule). Esha and Abeera: add yours.*

## Google Cloud usage

| Service | What we use it for | Status | Owner |
|---|---|---|---|
| Firestore (Firebase) | Shop data, action cards, agent traces, TTS audio cache | In use | Esha (setup), Uswa (agent outputs) |
| Gemini API | Fallback speech-to-text for Munshi | In use | Esha |
| Cloud Scheduler | Nightly (23:30) and morning (07:30) agent runs (`backend/deploy/scheduler.sh`) | Ready, not set up | Uswa |
| Cloud Run | Hosting (the same Docker image runs there) | Optional; Render is used now | Esha |

## Results so far

- **Analytics tools:** surface all **7/7** planted situations in the demo shop, checked on 7 random seeds.
- **Real agents (earlier Sonnet setup, 5 runs):** found **5.6 of 7** planted situations on average; cheeni, Dalda, Surf margin, slow movers and collection decisions 5/5; cold-drinks dip 3/5; missing regular 0/5. 81% of drafts passed the checker first time; the rest were fixed or dropped before reaching the owner. About $0.30 per night.
- **Current setup (Haiku, low effort):** to be re-measured before the slides.
- **Tests:** 158 pass (analytics, agents with a scripted fake model, Munshi, sync, API, demo shop through the real API), offline with no API key.

## Team sections

- **Advisor agents, analytics, scheduling, seed data and evals (Uswa):** see [`backend/README_agents.md`](backend/README_agents.md)
- **Munshi voice agent, sync, speech, deployment (Esha):** see [`backend/README.md`](backend/README.md)
- **Android app (Abeera):** *to be added*
