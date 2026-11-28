# plan.md updates from Uswa's part

The plan says: *"If you change a contract (API, schema, tool), update this file in the same PR."*
`plan.md` isn't in this folder, so these are the edits to make there, section by section.
Changes marked **[team]** affect Esha or Abeera; please mention them in the team chat.

## Model and provider changes [team]

| Section | Plan says | Now |
|---|---|---|
| §6.2 Mashwara | Claude Sonnet 5.5 | **Claude Haiku 5.5, effort low**; Sonnet 5.5 (low) only as fallback |
| §6.3 Jaanch | Gemini Flash, "a different model family" | Stage A code check unchanged; **Stage B = Claude Haiku 5.5 (low)**, Sonnet 5.5 (low) fallback |
| §6.4 Wasooli | Claude Haiku 5.5 | Haiku 5.5, **effort low**; Sonnet (low) fallback |
| §6.5 Khareedari | Gemini Flash (stretch) | **Built.** Claude Haiku 5.5 (low); Sonnet (low) fallback |
| §12 Tech stack | Gemini API row | Remove. Claude API covers all agents |
| §20 Google Cloud usage | Gemini API (Jaanch, Khareedari) | The agents no longer use Gemini. Esha's speech-to-text chain does (fallback STT), so Google AI is still used for voice. Google usage = Firestore, Gemini API (STT), plus Cloud Run / Scheduler / Storage / Secret Manager if deployed there (`render.yaml` deploys to Render instead). **Esha: confirm for DevFest** |
| §26 Jury Q&A, "Isn't the AI going to make up numbers?" | "A second model (Gemini) … verifies every card" | "Code checks every number against the tool output, and a separate review checks every card; rejected cards never reach the owner" |
| §28 Open decisions | Gemini model ID (Uswa) | Closed: no Gemini. Fallback is set in `.env` (`CLAUDE_FALLBACK_MODEL`) |

**Why:** credits. Haiku costs $0.10 / $0.50 per million tokens against Sonnet's $2 / $10. The measured cost with Sonnet was about $0.30 per night; the new cost hasn't been measured yet.

**The fallback:** if Haiku refuses, is overloaded or rate-limited, or the connection fails, the same conversation continues on Sonnet (low). `agent_runs/{id}.fallback_used` records it.

## §7 How the agents work together

- §7.1 / §7.2 nightly flow: Mashwara → Jaanch → **Khareedari → Jaanch** → briefing (now real, not a stretch placeholder).
- §7.4 runtime: `backend/agents/runtime.py` was written by Uswa (the plan gives it to Esha). Keep the `run_agent(...)` signature or adapt the three call sites in `mashwara.py`, `wasooli.py` and `khareedari.py`. **[team: Esha]**

## §8 Expected rupee impact of a card

Impact is now **set by code** from one fixed tool field per card type, never chosen by the model:

| Card type | Field | Change from plan |
|---|---|---|
| restock | `lost_sales_rs` (sales lost if it runs out before the next delivery) | Plan said lost **margin**. Changed so urgent stock-outs rank alongside lost demand instead of below small price cards |
| lost_demand | `est_lost_sales_rs` | same |
| price_review | `weekly_margin_loss_rs` | same |
| trend | `abs(revenue_change_rs)` | new (plan didn't define it) |
| missing_regular | `avg_weekly_spend_rs` | new |
| order | `impact_rs` from `reorder_suggestions` | new |
| slow_mover | none | Money tied up isn't money lost, so slow movers don't outrank urgent cards |
| collect | balance × recovery probability | same |

## §13.3 Action card schema [team: Abeera]

New fields:
- `target`: `{item_id?, customer_id?, supplier_id?, category?}`, what the card is about
- `decision`: Wasooli only, one of `remind_now`, `wait`, `escalate_to_owner`. **Wait cards** have `action.kind = "none"`; show them on the customer page, not in "Aaj ke kaam"
- `run_id`: the agent run behind the card (for the "Kyun?" trace)
- `action.payload.send_after`: set when a reminder was drafted during quiet hours
- `action.payload.order_lines` and `order_total_rs`: order cards
- `status` adds `rejected` and `expired` (unacted cards replaced by the next run)
- `type` adds `missing_regular`
- `agent` adds `khareedari`

## §14 API contract [team: Abeera, Esha]

- New `GET /v1/agent_runs?limit=` lists recent runs (for the "Agent runs" / "Kyun?" screens).
- `POST /v1/actions/{id}/status` body: `{status, outcome?, edited_text?}`. `executed` on a collection reminder also writes `reminder_log`.
- `POST /v1/jobs/nightly|morning` body: `{shop_ids?, as_of?, with_collection?, stage_b?}`. `as_of` is the demo-date control.
- `GET /v1/insights/dashboard` also accepts `as_of` and returns `shop {name, city}`.
- The advisor routes are mounted in `app/main.py` and use the same `X-Shop-Token` as the rest of the API (`app.auth.current_shop`). There is no separate dev server any more; the owner console is served at `/ui` when `DEMO_MODE=true`.
- `POST /v1/jobs/*`: with a shop token, it runs that shop only (the owner's "Run agents now"); without one, it is Cloud Scheduler and needs a valid OIDC token. With `ENVIRONMENT=prod` and no `JOBS_OIDC_AUDIENCE` set, scheduler calls are refused.
- One `GET /v1/agent_runs/{id}` now serves both advisor runs and Munshi traces (`steps_json` / `extra_json` decoded). The duplicate route in `main.py` was removed. **[team: Esha]**
- §13.3 Item: new optional `pack_size` (units per carton, orders round to it) and `name_ur`. **[team: Abeera]**
- `seed/push_to_app.py` loads the 6-week demo shop through `/v1/shops` + `/v1/sync/push`. It adds one opening-stock `stock_in` record, because the server derives stock from records.
- Errors from the advisor routes now use the §14 envelope `{"error": {code, message_ur, message_en}}`.
- Esha's store got one additive method, `list_shop_ids()` (memory + Firestore), so the nightly job can run for every shop. **[team: Esha]**
- The analytics now read app-synced records as sent: `created_at` in epoch ms, `amount` missing when item lines are given (summed from the lines, falling back to catalog price), `reversal` records cancel what they reverse (same rule as `app/ledger.py`).

## §16 Prompts and guardrails

- Mashwara is told to look at every area once (stock, lost demand, prices, slow stock, trends, customers) before choosing, and may submit up to 6 cards. This says where to look; there are still no business rules in the prompts.
- Wasooli's "wait" cards get only the code number check (nothing is sent), which saves the review call.
- The briefing script uses card titles only (about 20 seconds aloud); the details are in the cards.

## §24 Testing, evaluation and seed data

- §24.1: `eval/utterances.jsonl` is written: 43 cases (11 sales, 4 stock-in, 12 udhaar, 6 payments, 5 lost demand, 5 ambiguous), 12 expecting a follow-up, reference time Saturday 28 Nov 2026 15:00 PKT, ids from the demo shop. **[team: Esha writes `run_munshi_eval.py`]**
- §24.3: the generator now also makes Shakeel's next visit **tomorrow** (so the demo has an order card) and trims cheeni deliveries so "runs out before the next visit" holds on every seed (checked on 7 seeds).
- Discovery eval, last measured with Sonnet (old models, old data): **5.6/7 found on average over 5 runs**, about $0.30 per night, 81% of drafts passed the checker first time. **Re-run it with the Haiku setup before putting numbers on the slides.**
