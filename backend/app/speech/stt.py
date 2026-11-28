"""Speech-to-text with a provider chain (all have free tiers, no subscription needed).

Order comes from STT_PROVIDERS. A provider with no API key is skipped; a provider
that errors or returns an empty transcript is skipped and the next one is tried.

  elevenlabs  Scribe (Urdu, Punjabi, Sindhi, Pashto ...; supports keyterms)
  groq        Whisper large-v3 on Groq's free tier (ur, pa, sd, ps; prompt biasing)
  gemini      Gemini Flash audio understanding via AI Studio's free tier (context prompt)
"""

from __future__ import annotations

import asyncio
import base64
import logging
import math
import time
from dataclasses import dataclass, field

import httpx

from ..config import Settings

log = logging.getLogger("dukansaathi.stt")

# Our language codes -> what each provider expects. None = auto-detect.
ISO639_1 = {"ur": "ur", "en": "en", "pa": "pa", "sd": "sd", "ps": "ps", "skr": None, "bal": None}


@dataclass
class SttResult:
    text: str
    provider: str
    language: str | None = None
    confidence: float | None = None  # 0..1, mean token probability where the provider exposes it
    latency_ms: int = 0


@dataclass
class SttFailure(Exception):
    errors: dict[str, str] = field(default_factory=dict)

    def __str__(self) -> str:
        return "; ".join(f"{k}: {v}" for k, v in self.errors.items()) or "no STT provider configured"


def _ext_for(mime: str) -> str:
    return {
        "audio/m4a": "m4a",
        "audio/mp4": "m4a",
        "audio/x-m4a": "m4a",
        "audio/aac": "aac",
        "audio/mpeg": "mp3",
        "audio/mp3": "mp3",
        "audio/wav": "wav",
        "audio/x-wav": "wav",
        "audio/ogg": "ogg",
        "audio/webm": "webm",
        "audio/flac": "flac",
        "audio/3gpp": "3gp",
        "audio/amr": "amr",
    }.get(mime.lower(), "m4a")


class SttProvider:
    name = "base"

    def __init__(self, settings: Settings, client: httpx.AsyncClient) -> None:
        self.s = settings
        self.http = client

    def available(self) -> bool:
        raise NotImplementedError

    async def transcribe(self, audio: bytes, mime: str, lang: str | None, keyterms: list[str]) -> SttResult:
        raise NotImplementedError


class ElevenLabsStt(SttProvider):
    name = "elevenlabs"

    def available(self) -> bool:
        return bool(self.s.elevenlabs_api_key)

    async def transcribe(self, audio: bytes, mime: str, lang: str | None, keyterms: list[str]) -> SttResult:
        data: dict[str, str | list[str]] = {"model_id": self.s.elevenlabs_stt_model, "tag_audio_events": "false"}
        code = ISO639_1.get(lang or "")
        if code:
            data["language_code"] = code
        if self.s.elevenlabs_stt_use_keyterms:
            terms = _clean_keyterms(keyterms, self.s.stt_max_keyterms, max_len=50, max_words=5)
            if terms:
                data["keyterms"] = terms  # repeated multipart field, one per term
        r = await self.http.post(
            "https://api.elevenlabs.io/v1/speech-to-text",
            headers={"xi-api-key": self.s.elevenlabs_api_key},
            data=data,
            files={"file": (f"audio.{_ext_for(mime)}", audio, mime)},
            timeout=self.s.stt_timeout_s,
        )
        r.raise_for_status()
        body = r.json()
        probs = [math.exp(w["logprob"]) for w in body.get("words", []) if w.get("type") == "word" and "logprob" in w]
        return SttResult(
            text=(body.get("text") or "").strip(),
            provider=self.name,
            language=body.get("language_code"),
            confidence=sum(probs) / len(probs) if probs else None,
        )


class GroqWhisperStt(SttProvider):
    name = "groq"

    def available(self) -> bool:
        return bool(self.s.groq_api_key)

    async def transcribe(self, audio: bytes, mime: str, lang: str | None, keyterms: list[str]) -> SttResult:
        data = {"model": self.s.groq_stt_model, "response_format": "verbose_json", "temperature": "0"}
        code = ISO639_1.get(lang or "")
        if code:
            # Without a hint Whisper often labels Urdu speech as Hindi and writes Devanagari.
            data["language"] = code
        if keyterms:
            # Whisper's prompt is a spelling/style hint (max 224 tokens), not an instruction.
            data["prompt"] = ", ".join(_clean_keyterms(keyterms, 40, max_len=40, max_words=4))
        r = await self.http.post(
            "https://api.groq.com/openai/v1/audio/transcriptions",
            headers={"Authorization": f"Bearer {self.s.groq_api_key}"},
            data=data,
            files={"file": (f"audio.{_ext_for(mime)}", audio, mime)},
            timeout=self.s.stt_timeout_s,
        )
        r.raise_for_status()
        body = r.json()
        segs = body.get("segments") or []
        probs = [math.exp(s["avg_logprob"]) for s in segs if s.get("avg_logprob") is not None]
        return SttResult(
            text=(body.get("text") or "").strip(),
            provider=self.name,
            language=body.get("language"),
            confidence=sum(probs) / len(probs) if probs else None,
        )


class GeminiStt(SttProvider):
    name = "gemini"

    def available(self) -> bool:
        return bool(self.s.gemini_api_key and self.s.gemini_stt_model)

    async def transcribe(self, audio: bytes, mime: str, lang: str | None, keyterms: list[str]) -> SttResult:
        names = ", ".join(_clean_keyterms(keyterms, self.s.stt_max_keyterms, max_len=50, max_words=5))
        prompt = (
            "Transcribe this audio verbatim. The speaker is a shopkeeper in Pakistan and may mix "
            "Urdu, English, Punjabi, Saraiki or other Pakistani languages in one sentence. "
            "Write Urdu/Punjabi/Saraiki words in Urdu (Perso-Arabic) script and English words in "
            "Latin script, exactly as spoken. Write numbers the way they were said. "
            "Do not translate, summarise or add anything. Output only the transcript."
        )
        if names:
            prompt += f"\nNames and products used in this shop (for spelling only): {names}"
        body = {
            "contents": [
                {
                    "parts": [
                        {"text": prompt},
                        {"inline_data": {"mime_type": mime, "data": base64.b64encode(audio).decode()}},
                    ]
                }
            ],
            "generationConfig": {"temperature": 0},
        }
        r = await self.http.post(
            f"https://generativelanguage.googleapis.com/v1beta/models/{self.s.gemini_stt_model}:generateContent",
            headers={"x-goog-api-key": self.s.gemini_api_key},
            json=body,
            timeout=self.s.stt_timeout_s,
        )
        r.raise_for_status()
        cands = r.json().get("candidates") or []
        parts = (cands[0].get("content") or {}).get("parts", []) if cands else []
        text = " ".join(p.get("text", "") for p in parts).strip()
        return SttResult(text=text, provider=self.name, language=lang)


PROVIDERS: dict[str, type[SttProvider]] = {
    "elevenlabs": ElevenLabsStt,
    "groq": GroqWhisperStt,
    "gemini": GeminiStt,
}


def _clean_keyterms(terms: list[str], limit: int, max_len: int, max_words: int) -> list[str]:
    banned = set("<>{}[]\\")
    out: list[str] = []
    seen: set[str] = set()
    for t in terms:
        t = " ".join((t or "").split())
        if not t or len(t) > max_len or len(t.split()) > max_words or any(c in banned for c in t):
            continue
        key = t.casefold()
        if key in seen:
            continue
        seen.add(key)
        out.append(t)
        if len(out) >= limit:
            break
    return out


class SttChain:
    def __init__(self, settings: Settings, client: httpx.AsyncClient, providers: list[SttProvider] | None = None):
        if providers is None:
            providers = [PROVIDERS[n](settings, client) for n in settings.provider_list(settings.stt_providers) if n in PROVIDERS]
        self.providers = providers

    def configured(self) -> list[str]:
        return [p.name for p in self.providers if p.available()]

    @staticmethod
    async def _try(p: SttProvider, audio: bytes, mime: str, lang: str | None, keyterms: list[str]) -> tuple[SttResult | None, str]:
        t0 = time.perf_counter()
        try:
            res = await p.transcribe(audio, mime, lang, keyterms)
        except httpx.HTTPStatusError as e:
            err = f"HTTP {e.response.status_code}: {e.response.text[:200]}"
        except (httpx.HTTPError, ValueError, KeyError) as e:
            err = f"{type(e).__name__}: {e}"
        else:
            if res.text:
                res.latency_ms = int((time.perf_counter() - t0) * 1000)
                return res, ""
            err = "empty transcript"
        log.warning("stt %s failed: %s", p.name, err)
        return None, err

    async def transcribe(self, audio: bytes, mime: str, lang: str | None, keyterms: list[str]) -> SttResult:
        """Chain mode: first provider that succeeds wins."""
        return (await self.transcribe_many(audio, mime, lang, keyterms, ensemble=[], grace_s=0))[0]

    async def transcribe_many(
        self, audio: bytes, mime: str, lang: str | None, keyterms: list[str], ensemble: list[str], grace_s: float
    ) -> list[SttResult]:
        """Ensemble mode: run the `ensemble` providers in parallel. Once the first one returns,
        the others get `grace_s` more seconds, so one slow provider never stalls the counter.
        Results come back in `ensemble` order. If every ensemble provider fails, the remaining
        providers are tried one by one (chain mode)."""
        errors: dict[str, str] = {}
        members = sorted((p for p in self.providers if p.name in ensemble and p.available()), key=lambda p: ensemble.index(p.name))
        results: dict[str, SttResult] = {}
        if members:
            loop = asyncio.get_running_loop()
            tasks = {asyncio.create_task(self._try(p, audio, mime, lang, keyterms)): p for p in members}
            pending: set[asyncio.Task] = set(tasks)
            deadline: float | None = None
            while pending:
                timeout = None if deadline is None else max(0.0, deadline - loop.time())
                done, pending = await asyncio.wait(pending, timeout=timeout, return_when=asyncio.FIRST_COMPLETED)
                if not done:
                    break
                for task in done:
                    res, err = task.result()
                    if res:
                        results[tasks[task].name] = res
                    else:
                        errors[tasks[task].name] = err
                if results and deadline is None:
                    deadline = loop.time() + grace_s
            for task in pending:
                task.cancel()
                errors[tasks[task].name] = f"skipped: still running {grace_s:.0f}s after the first transcript"
            if results:
                return [results[p.name] for p in members if p.name in results]
        tried = {p.name for p in members}
        for p in self.providers:
            if p.name in tried or not p.available():
                continue
            res, err = await self._try(p, audio, mime, lang, keyterms)
            if res:
                return [res]
            errors[p.name] = err
        raise SttFailure(errors)
