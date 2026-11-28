"""DukanSaathi backend (FastAPI). Routes owned by Esha: health, shops, munshi, sync, tts, audio.
Advisor agent routes (Uswa): app/uswa_routes.py, mounted below. Owner console (DEMO_MODE): /ui.

Run locally:  uvicorn app.main:app --reload   (from backend/)
"""

from __future__ import annotations

import sys
from pathlib import Path

from dotenv import load_dotenv

# The advisor agents and the Anthropic SDK read os.environ (some at import time), so backend/.env is
# loaded before they are imported. Real environment variables (Render, Cloud Run) win. Never under
# pytest: tests build their own Settings and must not pick up real API keys.
if "pytest" not in sys.modules:
    load_dotenv(Path(__file__).resolve().parents[1] / ".env", override=False)

import asyncio
import base64
import json
import logging
import platform
from contextlib import asynccontextmanager
from datetime import datetime, timezone
from typing import Any
from zoneinfo import ZoneInfo

import anthropic
import httpx
from fastapi import Depends, FastAPI, Header, Query, Request
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse, RedirectResponse, Response
from fastapi.staticfiles import StaticFiles
from pydantic import ValidationError
from starlette.concurrency import run_in_threadpool

from agents import briefing as briefing_mod
from agents.munshi import MunshiService, TurnError, TurnRequest

from . import demo_data
from . import store as advisor_store
from . import uswa_routes
from . import sync as sync_mod
from .auth import check_signup_key, current_shop, get_store, hash_token, new_shop_id, new_token
from .config import Settings, get_settings
from .errors import ApiError, api_error_handler, envelope, validation_error_handler
from .ledger import customer_balance, stock_by_item
from .models import ShopCreateRequest, ShopCreateResponse, ShopUpdateRequest, SyncPushRequest, SyncPushResponse, TtsRequest, TtsResponse
from .speech import SttChain, TtsService
from .datastore import Store, build_store
from .datastore.base import now_ms

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
log = logging.getLogger("dukansaathi")

MAX_AUDIO_BYTES = 10 * 1024 * 1024


def create_app(settings: Settings | None = None, store: Store | None = None, munshi: MunshiService | None = None) -> FastAPI:
    settings = settings or get_settings()

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        http = httpx.AsyncClient(timeout=30.0)
        app.state.settings = settings
        app.state.store = store or build_store(settings)
        app.state.http = http
        app.state.tts = TtsService(settings, http, app.state.store)
        app.state.stt = SttChain(settings, http)
        claude = anthropic.AsyncAnthropic(api_key=settings.anthropic_api_key, max_retries=1) if settings.anthropic_api_key else None
        app.state.munshi = munshi or MunshiService(settings, app.state.store, claude, app.state.stt, app.state.tts)
        # Advisor agents (Uswa): sync code in worker threads, sharing this store and TTS via the event loop.
        loop = asyncio.get_running_loop()
        advisor_store.set_store(advisor_store.DatastoreStore(app.state.store, loop))

        def briefing_tts(script: str) -> str | None:
            res = asyncio.run_coroutine_threadsafe(app.state.tts.speak(script, "ur"), loop).result(120)
            return f"{settings.public_base_url.rstrip('/')}/v1/audio/{res.key}" if res.key else None

        briefing_mod.set_tts(briefing_tts)
        log.info("store=%s stt=%s tts=%s", settings.store_backend, app.state.stt.configured(), app.state.tts.languages())
        yield
        advisor_store.set_store(None)
        briefing_mod.set_tts(None)
        await http.aclose()

    app = FastAPI(title="DukanSaathi API", version=settings.app_version, lifespan=lifespan)
    app.add_exception_handler(ApiError, api_error_handler)
    app.add_exception_handler(RequestValidationError, validation_error_handler)
    if settings.cors_origins:
        app.add_middleware(CORSMiddleware, allow_origins=settings.cors_origins, allow_methods=["*"], allow_headers=["*"])

    def absolute(request: Request, path: str | None) -> str | None:
        if not path:
            return None
        base = settings.public_base_url.rstrip("/") or str(request.base_url).rstrip("/")
        return base + path

    # ---------------------------------------------------------------- health
    @app.get("/v1/health")
    async def health(request: Request) -> dict[str, Any]:
        st = request.app.state
        return {
            "status": "ok",
            "app": settings.app_name,
            "version": settings.app_version,
            "python": platform.python_version(),
            "anthropic_sdk": anthropic.__version__,
            "store": settings.store_backend,
            "llm": {
                "configured": bool(settings.anthropic_api_key),
                "model": settings.munshi_model,
                "fallback": settings.munshi_fallback_model,
            },
            "stt_providers": st.stt.configured(),
            "stt_ensemble": [p for p in settings.provider_list(settings.stt_ensemble) if p in st.stt.configured()],
            "tts_languages": st.tts.languages(),
            "server_time": datetime.now(timezone.utc).isoformat(),
        }

    # ---------------------------------------------------------------- shops
    async def _create_shop(body: ShopCreateRequest, store: Store) -> ShopCreateResponse:
        shop_id, token = new_shop_id(), new_token()
        spoken = next((lang for lang in body.languages if lang not in ("roman_ur", "en")), "ur")
        profile = {
            **body.dump(),
            "id": shop_id,
            "stt_language": spoken,
            "wake_word": body.wake_word or settings.default_wake_word,
            "config": {"max_promise_days": 120},
            "created_at": now_ms(),
        }
        await store.put_shop(shop_id, profile)
        await store.put_token(hash_token(token), shop_id)
        return ShopCreateResponse(shop_id=shop_id, token=token)

    @app.post("/v1/shops", response_model=ShopCreateResponse, status_code=201)
    async def create_shop(body: ShopCreateRequest, x_signup_key: str | None = Header(default=None), store: Store = Depends(get_store)):
        check_signup_key(settings.shop_signup_key, x_signup_key)
        return await _create_shop(body, store)

    @app.get("/v1/shop")
    async def get_shop(shop_id: str = Depends(current_shop), store: Store = Depends(get_store)):
        return await store.get_shop(shop_id)

    @app.patch("/v1/shop")
    async def update_shop(body: ShopUpdateRequest, shop_id: str = Depends(current_shop), store: Store = Depends(get_store)):
        """Owner settings, e.g. change the wake word at any time."""
        profile = await store.get_shop(shop_id) or {}
        changes = {k: v for k, v in body.dump().items() if v is not None}
        if "languages" in changes:
            changes["stt_language"] = next((lang for lang in changes["languages"] if lang not in ("roman_ur", "en")), "ur")
        profile.update(changes)
        await store.put_shop(shop_id, profile)
        return profile

    @app.get("/v1/ledger/summary")
    async def ledger_summary(shop_id: str = Depends(current_shop), store: Store = Depends(get_store)):
        """Derived khata balances and stock, computed from records (same math Munshi uses)."""
        shop, items, customers, records = await asyncio.gather(
            store.get_shop(shop_id), store.list(shop_id, "items"), store.list(shop_id, "customers"), store.list(shop_id, "records")
        )
        prices = {i["id"]: float(i.get("sale_price") or 0) for i in items}
        stock = stock_by_item(records)
        out_customers = []
        for c in customers:
            bal = customer_balance(c["id"], records, prices)
            due = bal.oldest_due
            out_customers.append(
                {
                    "id": c["id"],
                    "name": c["name"],
                    "nickname": c.get("nickname"),
                    "balance": float(bal.balance),
                    "oldest_due": due.isoformat() if due else None,
                }
            )
        out_customers.sort(key=lambda c: -c["balance"])
        return {
            "shop_name": (shop or {}).get("name"),
            "customers": out_customers,
            "items": [
                {
                    "id": i["id"],
                    "name": i["name"],
                    "size_label": i.get("size_label"),
                    "sale_price": i.get("sale_price"),
                    "stock": float(stock.get(i["id"], 0)),
                }
                for i in sorted(items, key=lambda i: i["name"])
            ],
            "record_count": len(records),
        }

    # ---------------------------------------------------------------- demo console (DEMO_MODE=true only)
    if settings.demo_mode:
        # Owner console for the advisor agents (Uswa): cards, briefing, dashboard, agent runs.
        # A static page; every API call it makes needs the shop's X-Shop-Token.
        app.mount("/ui", StaticFiles(directory=Path(__file__).parent / "static", html=True), name="ui")

        @app.get("/", include_in_schema=False)
        async def root():
            return RedirectResponse("/ui/")

        @app.get("/demo", include_in_schema=False)
        async def demo_page():
            return FileResponse(Path(__file__).parent / "static" / "demo.html", media_type="text/html")

        @app.post("/v1/demo/shop", response_model=ShopCreateResponse, status_code=201)
        async def demo_shop(x_signup_key: str | None = Header(default=None), store: Store = Depends(get_store)):
            check_signup_key(settings.shop_signup_key, x_signup_key)
            created = await _create_shop(ShopCreateRequest(name="Demo Kiryana", city="Islamabad"), store)
            today = datetime.now(ZoneInfo("Asia/Karachi")).date()
            await demo_data.load_into(store, created.shop_id, today)
            await sync_mod.recompute_stock(store, created.shop_id)
            return created

    # ---------------------------------------------------------------- munshi
    @app.post("/v1/munshi/turn")
    async def munshi_turn(request: Request, shop_id: str = Depends(current_shop)):
        ctype = request.headers.get("content-type", "")
        try:
            if ctype.startswith(("multipart/form-data", "application/x-www-form-urlencoded")):
                form = await request.form()
                data: dict[str, Any] = {k: v for k, v in form.items() if isinstance(v, str)}
                upload = form.get("audio")
                if upload is not None and not isinstance(upload, str):
                    raw = await upload.read()
                    if len(raw) > MAX_AUDIO_BYTES:
                        raise ApiError(413, "audio_too_large", "audio over 10 MB", "Awaaz bohat lambi hai.")
                    data["audio_b64"] = base64.b64encode(raw).decode()
                    data.setdefault("audio_mime", upload.content_type or "audio/m4a")
                for key in ("unsynced_records", "unsynced"):
                    if isinstance(data.get(key), str):
                        data[key] = json.loads(data[key])
                if "want_audio" in data:
                    data["want_audio"] = data["want_audio"].lower() not in ("0", "false", "no")
            else:
                data = await request.json()
            req = TurnRequest.model_validate(data)
        except (ValidationError, json.JSONDecodeError, ValueError) as e:
            raise ApiError(422, "invalid_request", f"invalid turn request: {e}", "Request mein ghalti hai.") from e
        if req.audio_b64 and len(req.audio_b64) > MAX_AUDIO_BYTES * 4 // 3 + 4:
            raise ApiError(413, "audio_too_large", "audio over 10 MB", "Awaaz bohat lambi hai.")
        try:
            out = await request.app.state.munshi.turn(shop_id, req)
        except TurnError as e:
            raise ApiError(e.status, e.code, e.en, e.ur) from e
        out["audio_url"] = absolute(request, out.get("audio_url"))
        return out

    # ---------------------------------------------------------------- sync
    @app.post("/v1/sync/push", response_model=SyncPushResponse)
    async def sync_push(body: SyncPushRequest, shop_id: str = Depends(current_shop), store: Store = Depends(get_store)):
        return await sync_mod.push(store, shop_id, body)

    @app.get("/v1/sync/pull")
    async def sync_pull(since: str | None = Query(default=None), shop_id: str = Depends(current_shop), store: Store = Depends(get_store)):
        try:
            since_ms = sync_mod.parse_since(since)
        except ValueError as e:
            raise ApiError(422, "invalid_since", "since must be epoch-ms or ISO-8601", "Tareekh ghalat hai.") from e
        return await sync_mod.pull(store, shop_id, since_ms)

    # ---------------------------------------------------------------- tts + audio
    @app.post("/v1/tts", response_model=TtsResponse)
    async def tts(body: TtsRequest, request: Request, shop_id: str = Depends(current_shop)):
        res = await request.app.state.tts.speak(body.text, body.lang)
        return TtsResponse(
            audio_url=absolute(request, f"/v1/audio/{res.key}" if res.key else None),
            provider=res.provider,
            cached=res.cached,
            lang=body.lang,
            text=body.text,
        )

    @app.get("/v1/audio/{key}")
    async def audio(key: str, store: Store = Depends(get_store)):
        if not key.isalnum() or len(key) > 64:
            raise ApiError(404, "not_found", "no such audio", "Awaaz nahi mili.")
        blob = await store.get_blob(key)
        if blob is None:
            raise ApiError(404, "not_found", "no such audio", "Awaaz nahi mili.")
        data, ctype = blob
        return Response(content=data, media_type=ctype, headers={"Cache-Control": "public, max-age=31536000, immutable"})

    # ---------------------------------------------------------------- advisor agents (Uswa)
    # /v1/jobs/nightly|morning, /v1/actions, /v1/briefing/today, /v1/agent_runs (list + one run,
    # Munshi traces included: Kyun? screen), /v1/insights/dashboard. Same shop token as above.
    async def job_caller(
        request: Request, x_shop_token: str | None = Header(default=None), store: Store = Depends(get_store)
    ) -> str | None:
        if x_shop_token:  # owner's "Run agents now": only their own shop
            return await current_shop(x_shop_token, store)
        # Cloud Scheduler: OIDC token; required in production
        await run_in_threadpool(uswa_routes.verify_scheduler_token, request, settings.environment == "prod")
        return None

    app.include_router(uswa_routes.router)
    app.dependency_overrides[uswa_routes.shop_id_dep] = current_shop
    app.dependency_overrides[uswa_routes.job_caller] = job_caller

    @app.exception_handler(Exception)
    async def unhandled(_: Request, exc: Exception) -> JSONResponse:
        log.exception("unhandled error: %s", exc)
        return JSONResponse(
            status_code=500, content=envelope("internal", "internal server error", "Kuch ghalat ho gaya, dobara koshish karein.")
        )

    return app


app = create_app()
