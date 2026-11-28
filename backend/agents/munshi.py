"""Munshi: one voice turn end to end (plan.md §6.1, §14.1, §17).

audio -> STT chain -> Munshi agent (Claude Haiku, Sonnet fallback) -> question or proposals
-> read-back TTS (cached) -> response. Multi-turn follow-ups are kept in a short-lived
session: the owner's answer is returned to Claude as the result of its ask_owner call.
"""

from __future__ import annotations

import asyncio
import base64
import binascii
import copy
import json
import logging
import time
import uuid
from collections import defaultdict
from datetime import date, datetime
from pathlib import Path
from typing import Any, Literal
from zoneinfo import ZoneInfo

import anthropic
from pydantic import BaseModel, Field

from app import sync as sync_mod
from app.config import Settings
from app.models import SyncPushRequest
from app.speech import SttChain, SttFailure, SttResult, TtsService
from app.datastore import Store
from app.datastore.base import now_ms
from tools import dates
from tools.munshi_tools import MunshiContext, deterministic_readback, munshi_toolset
from tools.urdu_text import find_wake_word, skeleton, yes_or_no

from .munshi_runtime import AgentError, RunResult, run_agent

log = logging.getLogger("dukansaathi.munshi")

SYSTEM_PROMPT = (Path(__file__).parent / "prompts" / "munshi.md").read_text(encoding="utf-8")
TOOLSET = munshi_toolset()
NUDGE = "End this turn now: call ask_owner with one question, answer_owner for a question about the shop, or the propose_* tools followed by finish_turn."

# Words owners use for days and entries; given to the recogniser as spelling hints (e.g. "Jumme ko"
# was heard as "jo mere ko" without them).
SPOKEN_HINTS = [
    "Jumma",
    "Jumme",
    "Jumeraat",
    "Peer",
    "Mangal",
    "Budh",
    "Hafta",
    "Itwaar",
    "parson",
    "tareekh",
    "udhaar",
    "haan",
    "nahi tha",
    "saadhe",
    "sawa",
    "paune",
    "dhai",
    "dedh",
    "hazaar",
]

LANG_NAMES = {
    "ur": "Urdu",
    "roman_ur": "Urdu",
    "en": "Urdu",
    "pa": "Punjabi (Shahmukhi script)",
    "skr": "Saraiki",
    "sd": "Sindhi",
    "ps": "Pashto",
    "bal": "Balochi",
}
TTS_LANG = {"roman_ur": "ur", "en": "ur"}  # spoken replies are in Perso-Arabic script languages


class TurnRequest(BaseModel):
    session_id: str | None = None
    text: str | None = Field(default=None, max_length=1000)
    audio_b64: str | None = None
    audio_mime: str = "audio/m4a"
    client_time: str | None = None
    lang: str | None = Field(default=None, description="STT language hint override, e.g. ur, pa, sd")
    want_audio: bool = True
    unsynced_records: list[dict[str, Any]] = Field(default_factory=list)
    unsynced: SyncPushRequest | None = None
    # push: the owner pressed a button, process whatever was said.
    # listen: hands-free; only act if the wake word was said, unless the phone says it is still awake
    # (a few seconds after Munshi spoke, e.g. while answering Munshi's question).
    mode: Literal["push", "listen"] = "push"
    awake: bool = False


class TurnError(Exception):
    def __init__(self, code: str, en: str, ur: str, status: int = 400) -> None:
        super().__init__(en)
        self.code, self.en, self.ur, self.status = code, en, ur, status


def _today(shop: dict[str, Any], client_time: str | None) -> date:
    tz = ZoneInfo(shop.get("timezone") or "Asia/Karachi")
    if client_time:
        try:
            dt = datetime.fromisoformat(client_time.replace("Z", "+00:00"))
            return (dt.astimezone(tz) if dt.tzinfo else dt).date()
        except ValueError:
            pass
    return datetime.now(tz).date()


def _quote(text: str) -> str:
    return f'"{text}"'


def describe_heard(results: list[Any]) -> str:
    """One transcript -> quoted text. Several that differ -> all of them, labelled, so Claude can
    reconcile names, numbers and days that one recognizer misheard (an ensemble, not a vote)."""
    distinct: list[Any] = []
    seen: set[str] = set()
    for r in results:
        key = skeleton(r.text)
        if key not in seen:
            seen.add(key)
            distinct.append(r)
    if len(distinct) == 1:
        return _quote(distinct[0].text)
    lines = "\n".join(f'  {chr(65 + i)} ({r.provider}): "{r.text}"' for i, r in enumerate(distinct))
    return (
        "(speech recognition; the recognizers below heard the same audio differently. Names, amounts and days may be "
        "misheard by one of them: use the reading that makes sense, and ask the owner only if they disagree on something "
        f"that matters and you cannot tell which is right)\n{lines}"
    )


def _ms(t0: float) -> int:
    return int((time.perf_counter() - t0) * 1000)


def _stt_info(results: list[Any]) -> dict[str, Any]:
    confs = [r.confidence for r in results if r.confidence is not None]
    return {
        "provider": results[0].provider,
        "language": results[0].language,
        "confidence": min(confs) if confs else None,
        "latency_ms": max(r.latency_ms for r in results),
        "transcripts": [{"provider": r.provider, "text": r.text, "confidence": r.confidence, "latency_ms": r.latency_ms} for r in results],
    }


class MunshiService:
    def __init__(self, settings: Settings, store: Store, client: anthropic.AsyncAnthropic | None, stt: SttChain, tts: TtsService):
        self.s = settings
        self.store = store
        self.client = client
        self.stt = stt
        self.tts = tts
        self._locks: defaultdict[str, asyncio.Lock] = defaultdict(asyncio.Lock)

    # ------------------------------------------------------------------ context
    async def _load(self, shop_id: str) -> tuple[dict, dict, dict, list]:
        items, customers, suppliers, records = await asyncio.gather(
            self.store.list(shop_id, "items"),
            self.store.list(shop_id, "customers"),
            self.store.list(shop_id, "suppliers"),
            self.store.list(shop_id, "records"),
        )
        return ({d["id"]: d for d in items}, {d["id"]: d for d in customers}, {d["id"]: d for d in suppliers}, records)

    @staticmethod
    def keyterms(items: dict, customers: dict, suppliers: dict) -> list[str]:
        terms: list[str] = []
        for c in customers.values():
            terms += [c["name"]] + ([c["nickname"]] if c.get("nickname") else [])
        for s in suppliers.values():
            terms += [s["name"]] + ([s["company"]] if s.get("company") else [])
        for i in items.values():
            if i.get("is_active", True):
                terms += [i["name"], *(i.get("aliases") or [])]
        return terms

    # ------------------------------------------------------------------ turn
    async def turn(self, shop_id: str, req: TurnRequest) -> dict[str, Any]:
        if self.client is None:
            raise TurnError("llm_unavailable", "ANTHROPIC_API_KEY is not configured", "AI abhi dastiyab nahi, tap se likh lein.", 503)
        if not req.text and not req.audio_b64:
            raise TurnError("empty_turn", "send text or audio_b64", "Kuch suna nahi, dobara bolein.")
        t0 = time.perf_counter()
        shop = await self.store.get_shop(shop_id) or {}
        wake_word = shop.get("wake_word") or self.s.default_wake_word

        sync_result = None
        if req.unsynced or req.unsynced_records:
            body = req.unsynced or SyncPushRequest()
            body.records = [*body.records, *req.unsynced_records]
            sync_result = await sync_mod.push(self.store, shop_id, body)

        items, customers, suppliers, records = await self._load(shop_id)
        keyterms = [wake_word, *SPOKEN_HINTS, *self.keyterms(items, customers, suppliers)]
        audio = self._decode_audio(req) if req.audio_b64 else None
        lang = req.lang or shop.get("stt_language") or "ur"

        # 1) Speech -> text with ONE call to the best provider (others only if it fails), for latency.
        results: list[SttResult] = []
        if audio is not None:
            results = await self._stt(
                audio,
                req.audio_mime,
                lang,
                keyterms,
                ensemble=self.s.provider_list(self.s.stt_ensemble),
                grace_s=self.s.stt_ensemble_grace_s,
            )
        heard_text = results[0].text if results else (req.text or "")

        # 2) Hands-free: act only when the wake word was said, so background talk never reaches Claude.
        if req.mode == "listen" and not req.awake:
            found, rest = find_wake_word(heard_text, wake_word)
            if not found:
                return {
                    "type": "ignored",
                    "transcript": heard_text,
                    "stt": _stt_info(results) if results else None,
                    "wake_word": wake_word,
                    "latency_ms": _ms(t0),
                }
            if not skeleton(rest):
                return await self._wake_reply(shop, heard_text, results[0] if results else None, wake_word, req.want_audio, t0)

        if results:
            for r in results:  # the wake word is an address, not part of the command
                r.text = find_wake_word(r.text, wake_word)[1] or r.text
            transcript, heard, stt_info = results[0].text, describe_heard(results), _stt_info(results)
        else:
            transcript = find_wake_word(heard_text, wake_word)[1] or heard_text
            heard, stt_info = _quote(transcript), None

        # 3) One turn at a time per shop: overlapping requests queue here instead of racing on the session.
        async with self._locks[shop_id]:
            session = await self._session(shop_id, req.session_id)
            if session.get("last_type") == "proposal":
                verdict = yes_or_no(transcript)
                if verdict:
                    return await self._confirm_or_cancel(
                        shop, shop_id, session, verdict, transcript, stt_info, wake_word, req.want_audio, t0
                    )
            ctx = MunshiContext(
                shop_id=shop_id,
                shop=shop,
                today=_today(shop, req.client_time),
                now_ms=now_ms(),
                items=items,
                customers=customers,
                suppliers=suppliers,
                records=records,
                # The saved record keeps the whole exchange, e.g. "Aslam ne 650 ... | Driver".
                transcript=" | ".join([*session.get("transcripts", []), transcript]),
                stt_confidence=stt_info["confidence"] if stt_info else None,
                followups_used=session.get("followups_used", 0),
                max_followups=self.s.munshi_max_followups,
            )
            base_messages = self._messages(session, ctx, heard)

            result, model_used, errors = None, None, []
            for model, effort, thinking in (
                (self.s.munshi_model, self.s.munshi_effort, {"type": self.s.munshi_thinking}),
                (self.s.munshi_fallback_model, "low", None),  # fallback model keeps its default (adaptive) thinking
            ):
                if not model:
                    continue
                ctx.proposals, ctx.terminal, ctx.match_scores, ctx.agent_run_id, ctx.facts = [], None, {}, "", set()
                msgs = copy.deepcopy(base_messages)
                try:
                    result = await run_agent(
                        self.client,
                        model=model,
                        system=SYSTEM_PROMPT,
                        tools=TOOLSET,
                        messages=msgs,
                        ctx=ctx,
                        max_steps=self.s.munshi_max_tool_calls + 3,
                        max_lookups=self.s.munshi_max_tool_calls,
                        max_tokens=self.s.munshi_max_tokens,
                        effort=effort,
                        thinking=thinking,
                        timeout_s=self.s.llm_timeout_s,
                        nudge=NUDGE,
                    )
                except (AgentError, anthropic.APIError) as e:
                    errors.append(f"{model}: {type(e).__name__}: {e}")
                    log.warning("munshi %s failed: %s", model, e)
                    continue
                model_used = model
                if result.stop == "terminal":
                    break
                errors.append(f"{model}: stopped with {result.stop}")

            response = await self._respond(shop_id, session, ctx, result, transcript, req.want_audio)
        response["stt"] = stt_info
        response["wake_word"] = wake_word
        if sync_result is not None:
            response["sync"] = sync_result.model_dump()
        await self._trace(shop_id, ctx, result, model_used, errors, stt_info, response, t0)
        response["latency_ms"] = _ms(t0)
        return response

    async def _confirm_or_cancel(self, shop, shop_id, session, verdict, transcript, stt_info, wake_word, want_audio, t0) -> dict[str, Any]:
        """Spoken "haan" / "nahi" right after a read-back: the phone commits (or drops) the proposals
        it is already showing. Decided by a small word list, never by the model, so it is instant."""
        await self.store.delete(shop_id, "sessions", session["id"])
        if verdict == "yes":
            roman, script, kind = "Save ho gaya.", "محفوظ ہو گیا۔", "confirm"
        else:
            roman, script, kind = "Theek hai, nahi likha.", "ٹھیک ہے، نہیں لکھا۔", "cancel"
        audio_url = None
        if want_audio:
            lang = (shop.get("languages") or ["roman_ur"])[0]
            res = await self.tts.speak(script, TTS_LANG.get(lang, lang))
            audio_url = f"/v1/audio/{res.key}" if res.key else None
        return {
            "type": kind,
            "session_id": None,
            "transcript": transcript,
            "proposals": json.loads(session.get("proposals_json") or "[]") if kind == "confirm" else [],
            "reply_ur": roman,
            "reply_ur_script": script,
            "audio_url": audio_url,
            "stt": stt_info,
            "wake_word": wake_word,
            "latency_ms": _ms(t0),
        }

    @staticmethod
    def _decode_audio(req: TurnRequest) -> bytes:
        try:
            audio = base64.b64decode(req.audio_b64 or "", validate=True)
        except (binascii.Error, ValueError) as e:
            raise TurnError("bad_audio", "audio_b64 is not valid base64", "Awaaz theek nahi mili, dobara bolein.") from e
        if not audio:
            raise TurnError("bad_audio", "empty audio", "Awaaz theek nahi mili, dobara bolein.")
        return audio

    async def _stt(
        self, audio: bytes, mime: str, lang: str, keyterms: list[str], ensemble: list[str], grace_s: float = 0.0
    ) -> list[SttResult]:
        try:
            return await self.stt.transcribe_many(audio, mime, lang, keyterms, ensemble=ensemble, grace_s=grace_s)
        except SttFailure as e:
            raise TurnError(
                "stt_failed", f"speech recognition failed: {e}", "Awaaz samajh nahi aayi, dobara bolein ya tap se likhein.", 502
            ) from e

    async def _wake_reply(
        self, shop: dict, heard: str, gate: SttResult | None, wake_word: str, want_audio: bool, t0: float
    ) -> dict[str, Any]:
        """Owner said only the wake word: acknowledge, and the phone stays awake for the next sentence."""
        roman, script = "Ji, boliye.", "جی، بولیں۔"
        audio_url = None
        if want_audio:
            lang = (shop.get("languages") or ["roman_ur"])[0]
            res = await self.tts.speak(script, TTS_LANG.get(lang, lang))
            audio_url = f"/v1/audio/{res.key}" if res.key else None
        return {
            "type": "wake",
            "transcript": heard,
            "reply_ur": roman,
            "reply_ur_script": script,
            "audio_url": audio_url,
            "stt": _stt_info([gate]) if gate else None,
            "wake_word": wake_word,
            "latency_ms": _ms(t0),
        }

    # ------------------------------------------------------------------ sessions & messages
    async def _session(self, shop_id: str, session_id: str | None) -> dict[str, Any]:
        if session_id:
            s = await self.store.get(shop_id, "sessions", session_id)
            if s and s.get("expires_at", 0) > now_ms():
                s["messages"] = json.loads(s.get("messages_json") or "[]")
                s["pending_tool_results"] = json.loads(s.get("pending_json") or "[]")
                return s
        return {
            "id": "s_" + uuid.uuid4().hex[:16],
            "followups_used": 0,
            "transcripts": [],
            "messages": [],
            "pending_tool_results": [],
            "terminal_tool_use_id": None,
        }

    def _context_block(self, ctx: MunshiContext) -> str:
        wd = ctx.today.weekday()
        reply_lang = (ctx.shop.get("languages") or ["roman_ur"])[0]
        return (
            f"Today is {ctx.today.isoformat()} ({dates.WEEKDAYS[wd].title()}, {dates.WEEKDAY_UR[wd]}). "
            f"Shop: {ctx.shop.get('name', 'kiryana')}. Catalog items: {len(ctx.items)}, customers: {len(ctx.customers)}, "
            f"suppliers: {len(ctx.suppliers)}. Write question_urdu/readback_urdu in {LANG_NAMES.get(reply_lang, 'Urdu')}."
        )

    @staticmethod
    def directory(ctx: MunshiContext) -> str:
        """Every customer, item and supplier with its id, so most turns need no lookup round trip.
        Sorted and free of volatile fields (stock, balances) so it stays byte-identical and cacheable."""
        cust = "; ".join(
            f"{c['id']}={c['name']}" + (f" ({c['nickname']})" if c.get("nickname") else "")
            for c in sorted(ctx.customers.values(), key=lambda c: c["id"])
        )
        items = "; ".join(
            f"{i['id']}={i['name']}"
            + (f" {i['size_label']}" if i.get("size_label") else "")
            + f" Rs{i.get('sale_price')}"
            + (f" [{', '.join(i['aliases'])}]" if i.get("aliases") else "")
            for i in sorted(ctx.items.values(), key=lambda i: i["id"])
            if i.get("is_active", True)
        )
        sups = "; ".join(
            f"{s['id']}={s['name']}" + (f" ({s['company']})" if s.get("company") else "")
            for s in sorted(ctx.suppliers.values(), key=lambda s: s["id"])
        )
        return f"Shop directory (id=name).\nCustomers: {cust or 'none yet'}\nItems: {items or 'none yet'}\nSuppliers: {sups or 'none yet'}"

    def _messages(self, session: dict[str, Any], ctx: MunshiContext, heard: str) -> list[dict[str, Any]]:
        said = f"Owner said: {heard}"
        if session["messages"] and session.get("terminal_tool_use_id"):
            reply = {"type": "tool_result", "tool_use_id": session["terminal_tool_use_id"], "content": f"Owner replied: {heard}"}
            return [*session["messages"], {"role": "user", "content": [*session["pending_tool_results"], reply]}]
        return [
            {
                "role": "user",
                "content": [
                    {"type": "text", "text": self.directory(ctx), "cache_control": {"type": "ephemeral"}},
                    {"type": "text", "text": f"{self._context_block(ctx)}\n\n{said}"},
                ],
            }
        ]

    async def _save_session(self, shop_id: str, session: dict[str, Any], result: RunResult | None, ctx: MunshiContext, asked: bool) -> None:
        if result is None or result.stop != "terminal":
            await self.store.delete(shop_id, "sessions", session["id"])
            return
        doc = {
            "id": session["id"],
            "followups_used": ctx.followups_used + (1 if asked else 0),
            "transcripts": ctx.transcript.split(" | "),
            "messages_json": json.dumps(result.messages, ensure_ascii=False),
            "pending_json": json.dumps(result.pending_tool_results, ensure_ascii=False),
            "terminal_tool_use_id": result.terminal_tool_use_id,
            "last_type": (ctx.terminal or {}).get("type"),
            # Kept so a spoken "haan" / "nahi" can confirm or cancel without another model call.
            "proposals_json": json.dumps(ctx.proposals, ensure_ascii=False),
            "expires_at": now_ms() + self.s.session_ttl_s * 1000,
        }
        await self.store.put(shop_id, "sessions", session["id"], doc)

    # ------------------------------------------------------------------ response
    async def _speak(self, text: str | None, ctx: MunshiContext, want: bool) -> str | None:
        if not want or not text:
            return None
        lang = (ctx.shop.get("languages") or ["roman_ur"])[0]
        res = await self.tts.speak(text, TTS_LANG.get(lang, lang))
        return f"/v1/audio/{res.key}" if res.key else None

    async def _respond(
        self, shop_id: str, session: dict[str, Any], ctx: MunshiContext, result: RunResult | None, transcript: str, want_audio: bool
    ) -> dict[str, Any]:
        term = ctx.terminal if result is not None and result.stop == "terminal" else None
        run_id = ctx.agent_run_id or None
        if term and term["type"] == "question":
            await self._save_session(shop_id, session, result, ctx, asked=True)
            return {
                "session_id": session["id"],
                "type": "question",
                "transcript": transcript,
                "question_ur": term["question_roman"],
                "question_ur_script": term["question_urdu"],
                "options": term.get("options") or [],
                "audio_url": await self._speak(term["question_urdu"], ctx, want_audio),
                "agent_run_id": run_id,
            }
        if term and term["type"] == "proposal":
            await self._save_session(shop_id, session, result, ctx, asked=False)
            return {
                "session_id": session["id"],
                "type": "proposal",
                "transcript": transcript,
                "proposals": ctx.proposals,
                "readback_ur": term["readback_ur"],
                "readback_ur_script": term.get("readback_ur_script"),
                "audio_url": await self._speak(term.get("readback_ur_script"), ctx, want_audio),
                "agent_run_id": run_id,
            }
        if term and term["type"] == "answer":
            await self._save_session(shop_id, session, result, ctx, asked=False)
            return {
                "session_id": session["id"],
                "type": "answer",
                "transcript": transcript,
                "answer_ur": term["answer_ur"],
                "answer_ur_script": term["answer_ur_script"],
                "audio_url": await self._speak(term["answer_ur_script"], ctx, want_audio),
                "agent_run_id": run_id,
            }
        # Graceful fallback (plan.md §16): a pre-filled card for manual editing.
        await self._save_session(shop_id, session, None, ctx, asked=False)
        return {
            "session_id": None,
            "type": "manual",
            "transcript": transcript,
            "proposals": ctx.proposals,
            "readback_ur": deterministic_readback(ctx) if ctx.proposals else None,
            "message_ur": "Abhi jawab nahi mil raha, tap se likh lein.",
            "audio_url": None,
            "agent_run_id": run_id,
        }

    async def _trace(self, shop_id, ctx, result, model_used, errors, stt_info, response, t0) -> None:
        run_id = ctx.agent_run_id or ("run_" + uuid.uuid4().hex[:12])
        doc = {
            "id": run_id,
            "agent": "munshi",
            "trigger": "voice_turn",
            "model": model_used,
            "session_id": response.get("session_id"),
            "transcript": ctx.transcript,
            "stt": stt_info,
            "outcome": response["type"],
            "steps_json": json.dumps(result.steps if result else [], ensure_ascii=False, default=str),
            "tokens": result.usage if result else {},
            "errors": errors,
            "latency_ms": int((time.perf_counter() - t0) * 1000),
            "created_at": now_ms(),
        }
        try:
            await self.store.put(shop_id, "agent_runs", run_id, doc)
        except Exception:  # tracing must never break a turn
            log.exception("failed to save trace")
