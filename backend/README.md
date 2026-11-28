# DukanSaathi backend (Esha): Munshi voice agent, sync, speech, deployment

FastAPI service that hosts **Munshi** (the voice agent), phone/server **sync**, the
**speech** layer (STT + TTS with free providers) and the shared **agent runtime** used by
the other agents.

## Run locally

```bash
cd backend
python -m venv .venv            # or: uv venv --python 3.12 .venv
.venv/Scripts/activate          # Windows  (macOS/Linux: source .venv/bin/activate)
pip install -r requirements-dev.txt
cp .env.example .env            # then fill in ANTHROPIC_API_KEY (+ any speech keys you have)
uvicorn app.main:app --reload --port 8000
pytest -q                       # 65 tests, no network or API keys needed
```

Open http://localhost:8000/docs for the interactive API.

## Endpoints (plan.md §14, with additions marked ➕)

| Method | Path | Purpose |
|---|---|---|
| GET | `/v1/health` | Liveness, versions, which STT providers / TTS languages are configured |
| POST | `/v1/shops` ➕ | Create a shop → `{shop_id, token}` (token shown once; only its SHA-256 is stored). Optional `X-Signup-Key` |
| GET / PATCH | `/v1/shop` ➕ | Shop profile; PATCH changes owner settings such as `wake_word` (default `dost`) at any time |
| POST | `/v1/munshi/turn` | One voice turn: JSON (`text` or `audio_b64`) **or** multipart (`audio` file + form fields) |
| POST | `/v1/sync/push` | Phone → server (idempotent records, LWW entities, action status updates) |
| GET | `/v1/sync/pull?since=` | Server → phone. `since` = the `cursor` from the last pull (epoch ms) or ISO time |
| POST | `/v1/tts` | Text → `audio_url` (cached by content hash) |
| GET | `/v1/audio/{key}` ➕ | Cached audio bytes (public, immutable) |
| GET | `/v1/agent_runs/{id}` | Trace for the "Kyun?" screen (works for every agent that uses `runtime.py`) |
| GET | `/v1/ledger/summary` ➕ | Khata balances (FIFO, oldest due) and derived stock per item |
| GET | `/demo` ➕ | Voice test console: hold-to-talk, follow-ups, Haan saves, live khata/stock (only when `DEMO_MODE=true`) |
| POST | `/v1/demo/shop` ➕ | Creates a seeded sample shop (two Aslams, 10 items, history) for the console (only when `DEMO_MODE=true`) |

Every call except health, shops and audio needs `X-Shop-Token`. Errors always look like
`{"error": {"code", "message_ur", "message_en"}}`.

### Hands-free mode (wake word)
Send `mode: "listen"` with each utterance the phone's voice-activity detector cuts out. The server checks the
first words for the shop's wake word (cross-script and spelling tolerant: "dost", "Dost,", "دوست", "دost") using the one
STT call (the same transcript is used for the command). No wake word → `{"type": "ignored"}` and nothing else runs
(no Claude, no TTS). Wake word alone → `{"type": "wake"}` with "Ji, boliye". Wake word + sentence → the
command goes to Munshi. For a few seconds after Munshi speaks, the phone sends `awake: true` so the owner can
answer a question or say "haan" without the wake word. A short "haan / ji theek hai / nahi / rehne do" right after a
read-back returns `{"type": "confirm" | "cancel", "proposals": [...]}` with no model call; the phone commits on
confirm. Turns for one shop are processed one at a time on the server.

Questions ("dost aaj kya kya stock mein khatam hai?", "aaj kitna becha?", "kis kis ka udhaar baqi hai?") return
`{"type": "answer", "answer_ur", "answer_ur_script", "audio_url"}`. The tools `stock_status`, `sales_summary` and
`udhaar_summary` compute the facts; `answer_owner` refuses any spoken number that no tool returned this turn.

### Contract additions (please mirror in plan.md §14)
- `munshi/turn` request: `mode` (`push` | `listen`), `awake` (bool). Response `type` can now also be
  `ignored`, `wake`, `answer`, `confirm`, `cancel`.
- `munshi/turn` response: `readback_ur_script` / `question_ur_script` (Urdu script, what TTS speaks),
  `type: "manual"` (pre-filled card when the AI can't finish: show tap-entry), `stt` (provider, confidence),
  `latency_ms`, and `sync` when `unsynced_records` / `unsynced` were sent.
- Proposals carry `kind: "record" | "customer"`. A new customer comes as a `customer` proposal
  followed by the record that references its id: commit both on "haan".
- Records may carry `reverses_id` (for `type: "reversal"`).
- `sync/pull` also returns `customers`, `suppliers` and a `cursor`. Store the cursor and send it as `since`.
- JSON is snake_case, but camelCase (Room) is accepted, including `itemsJson` as a string.
- Server-side `stock_qty` is derived from records and is never overwritten by a push.

## How Munshi stays correct ("agents decide, tools compute")
- Claude (Haiku 5.5, Sonnet 5.5 fallback) only **chooses tools and words**. Totals come from `price_cart`,
  spoken amounts from `parse_amount` (deterministic parser for *saadhe chhe sau*, *paune teen hazaar*,
  *dedh lakh*, Urdu digits …), dates from `resolve_date`, phone numbers from `normalize_phone`.
- Ids are never guessed: every id must come from a `find_*` result, otherwise the tool returns an error.
- Name matching works across scripts and spellings (Aslam / aslum / اسلم) using a phonetic skeleton + fuzzy score.
- The read-back is checked: if it contains any number that is not in the proposals, it is replaced by a
  deterministic read-back built from the proposal data.
- Guardrails in code: max lookups per turn, max 3 follow-up questions per session, timeouts, model fallback,
  and a `manual` card when nothing else works. Every turn is traced to `agent_runs/`.
- Follow-up answers go back to Claude as the result of its `ask_owner` tool call, so a two-turn
  conversation ("Kaun se Aslam?" → "Driver") is one coherent tool-use exchange.

## Speech: one fast call each way, free providers (see docs/speech-providers.md)
- **STT: ElevenLabs Scribe, one call per utterance** (`STT_PROVIDERS=elevenlabs,groq,gemini`; the others are
  used only if it fails, e.g. quota). Measured on shop sentences: Scribe 14% word error at ~0.65 s, Groq Whisper
  23% at ~0.45 s, Gemini ~3.7 s and rate-limited on the free tier. The same transcript is used for the wake-word
  check and the command. Shop names, item names and day words ("Jumme", "parson") are sent as keyterms.
  `STT_ENSEMBLE` can run several providers in parallel for accuracy, but it is off by default because it adds latency.
- **TTS: Uplift AI first** (0.4–1.8 s, Pakistani voice) → ElevenLabs. Cached by sha256(lang + text).
- **Spoken convention:** the spoken text keeps Urdu in Urdu script, English words and brand names in English letters
  (Surf Excel, Coca Cola, Olpers: verified by round-trip that the voice pronounces them as English), and numbers
  are converted to English words just before TTS ("650" → "six hundred fifty", lakh/crore for large amounts)
  by `app/speech/spoken.py`. Display text keeps digits.
- **Strict spoken spelling contract (`tools/orthography.py`, enforced in code):** Urdu words in Urdu script,
  English words / brands / the shop's own names in English letters, numbers as digits (read in English), phone
  numbers read digit by digit ("zero three zero zero, one two three…"). Known Roman-Urdu words are rewritten into
  Urdu script by code; any other non-English word in Latin letters sends the model back once to fix it.
- **No thinking on the counter model:** Claude Haiku 5.5 runs with thinking disabled and effort low
  (`MUNSHI_THINKING`); the Sonnet fallback keeps its default.
- **One model call per entry:** the shop directory (ids of customers, items, suppliers) is in the cached context,
  spoken amounts and days go straight into the propose tools (`amount_spoken`, `promise`) where code converts them,
  and Claude calls propose + finish_turn in the same step. The read-back is checked against what code computed
  (numbers and weekdays); a mismatch gets one correction round, never a wrong number spoken.
- **Measured end to end (server, real audio):** ignored chatter ~1.3 s · "haan" confirm ~1.3 s · payment ~2.9 s ·
  new customer + phone ~3.5 s · udhaar with a day ~5 s · stock question ~4.4 s.

## Deploy (free)
**Render** (recommended): push the repo → Render dashboard → *New → Blueprint* → pick the repo
(`render.yaml` at the root) → fill the secret env vars → deploy. Free instances sleep after ~15 min
idle, and the first request takes ~50 s, so open `/v1/health` a minute before any demo.

**Firestore (free Spark plan, no card):** Firebase console → create project → Firestore Database
(production mode) → Project settings → Service accounts → *Generate new private key*. Paste the JSON
(one line) into `FIREBASE_CREDENTIALS_JSON` and set `STORE_BACKEND=firestore`. Never commit that file.

The same Docker image runs on Railway, Koyeb, Hugging Face Spaces (Docker SDK) or Cloud Run
(set `PORT`; Cloud Run can use Application Default Credentials instead of the JSON).

## Munshi eval
`eval/utterances.jsonl` has 44 labelled cases (sales, stock-in, udhaar, payments, lost demand, Urdu
number words, Urdu script, code-switching, two Aslams, missing fields, far dates).
`python eval/run_munshi_eval.py` reports intent / amount / date / customer accuracy, follow-up
appropriateness and median/p90 latency. **It calls the real Claude API (costs a few cents).**

## Layout
```
app/        main.py (routes) · config · models (contracts) · auth · sync · ledger (derived stock/udhaar)
            store/ (memory, firestore) · speech/ (stt.py, tts.py)
agents/     runtime.py (shared tool-use loop + tracing) · munshi.py · prompts/munshi.md
tools/      munshi_tools.py · urdu_text.py (names, numbers) · dates.py · registry.py
tests/      65 tests incl. a scripted fake-Claude end-to-end Munshi conversation
```
