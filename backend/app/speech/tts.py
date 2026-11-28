"""Text-to-speech with a provider chain and a content-addressed cache.

Free tiers are small (Uplift ~10 min/month, ElevenLabs ~10 min/month), so every
synthesis is cached by sha256(lang + normalised text) and served from
GET /v1/audio/{key}. Repeated phrases ("Theek hai?", "Save ho gaya") cost nothing.

If no provider can speak the language, the API returns audio_url=null and the
phone falls back to Android's on-device TextToSpeech (plan.md §17).
"""

from __future__ import annotations

import hashlib
import logging
import unicodedata
from dataclasses import dataclass, field

import httpx

from ..config import Settings
from ..datastore import Store
from .spoken import speakable

log = logging.getLogger("dukansaathi.tts")


def normalise(text: str) -> str:
    return " ".join(unicodedata.normalize("NFC", text).split())


def cache_key(lang: str, text: str) -> str:
    return hashlib.sha256(f"{lang}\x1f{normalise(text)}".encode("utf-8")).hexdigest()[:40]


@dataclass
class TtsResult:
    key: str | None
    provider: str | None
    cached: bool
    errors: dict[str, str] = field(default_factory=dict)


class TtsProvider:
    name = "base"

    def __init__(self, settings: Settings, client: httpx.AsyncClient) -> None:
        self.s = settings
        self.http = client

    def voice_for(self, lang: str) -> str | None:
        raise NotImplementedError

    async def synthesize(self, text: str, lang: str) -> tuple[bytes, str]:
        raise NotImplementedError


class UpliftTts(TtsProvider):
    """Uplift AI Orator - Pakistani voices (Urdu, Sindhi, Balochi)."""

    name = "uplift"

    def voice_for(self, lang: str) -> str | None:
        return self.s.uplift_voices.get(lang) if self.s.uplift_api_key else None

    async def synthesize(self, text: str, lang: str) -> tuple[bytes, str]:
        r = await self.http.post(
            "https://api.upliftai.org/v1/synthesis/text-to-speech",
            headers={"Authorization": f"Bearer {self.s.uplift_api_key}"},
            json={"voiceId": self.voice_for(lang), "text": text, "outputFormat": self.s.uplift_output_format},
            timeout=self.s.tts_timeout_s,
        )
        r.raise_for_status()
        return r.content, r.headers.get("content-type", "audio/mpeg").split(";")[0]


class ElevenLabsTts(TtsProvider):
    name = "elevenlabs"

    def voice_for(self, lang: str) -> str | None:
        return self.s.elevenlabs_voices.get(lang) if self.s.elevenlabs_api_key else None

    async def synthesize(self, text: str, lang: str) -> tuple[bytes, str]:
        body: dict[str, object] = {"text": text, "model_id": self.s.elevenlabs_tts_model}
        if len(lang) == 2:
            body["language_code"] = lang  # ignored by models that don't support it
        r = await self.http.post(
            f"https://api.elevenlabs.io/v1/text-to-speech/{self.voice_for(lang)}",
            params={"output_format": self.s.elevenlabs_output_format},
            headers={"xi-api-key": self.s.elevenlabs_api_key},
            json=body,
            timeout=self.s.tts_timeout_s,
        )
        r.raise_for_status()
        return r.content, "audio/mpeg"


PROVIDERS: dict[str, type[TtsProvider]] = {"uplift": UpliftTts, "elevenlabs": ElevenLabsTts}


class TtsService:
    def __init__(
        self,
        settings: Settings,
        client: httpx.AsyncClient,
        store: Store,
        providers: list[TtsProvider] | None = None,
    ) -> None:
        self.s = settings
        self.store = store
        if providers is None:
            providers = [PROVIDERS[n](settings, client) for n in settings.provider_list(settings.tts_providers) if n in PROVIDERS]
        self.providers = providers

    def languages(self) -> dict[str, list[str]]:
        out: dict[str, list[str]] = {}
        for p in self.providers:
            voices = getattr(self.s, f"{p.name}_voices", {}) or {}
            for lang in voices:
                if p.voice_for(lang):
                    out.setdefault(lang, []).append(p.name)
        return out

    async def speak(self, text: str, lang: str) -> TtsResult:
        text = normalise(speakable(text))[: self.s.tts_max_chars]
        if not text:
            return TtsResult(None, None, False)
        key = cache_key(lang, text)
        if await self.store.get_blob(key):
            return TtsResult(key, "cache", True)
        errors: dict[str, str] = {}
        for p in self.providers:
            if not p.voice_for(lang):
                continue
            try:
                audio, ctype = await p.synthesize(text, lang)
            except httpx.HTTPStatusError as e:
                errors[p.name] = f"HTTP {e.response.status_code}: {e.response.text[:200]}"
                log.warning("tts %s failed: %s", p.name, errors[p.name])
                continue
            except httpx.HTTPError as e:
                errors[p.name] = f"{type(e).__name__}: {e}"
                log.warning("tts %s failed: %s", p.name, errors[p.name])
                continue
            if not audio:
                errors[p.name] = "empty audio"
                continue
            await self.store.put_blob(key, audio, ctype)
            if await self.store.get_blob(key) is None:
                # Too large for the cache backend: still nothing to serve by key.
                errors[p.name] = "audio too large to cache"
                continue
            return TtsResult(key, p.name, False)
        return TtsResult(None, None, False, errors)
