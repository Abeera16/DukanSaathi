"""Runtime configuration, read from environment variables (never from code).

Every provider is optional: a provider without its key is simply skipped by the
STT/TTS chains, so the service still boots with only ANTHROPIC_API_KEY set.
"""

from __future__ import annotations

import json
from functools import lru_cache
from pathlib import Path
from typing import Annotated, Literal

from pydantic import Field, field_validator
from pydantic_settings import BaseSettings, NoDecode, SettingsConfigDict


class Settings(BaseSettings):
    # backend/.env is found whether you run from backend/ or from the repo root.
    model_config = SettingsConfigDict(
        env_file=(str(Path(__file__).resolve().parents[1] / ".env"), ".env"), env_file_encoding="utf-8", extra="ignore"
    )

    # --- service -------------------------------------------------------------
    app_name: str = "DukanSaathi"
    app_version: str = "0.1.0"
    environment: Literal["dev", "prod", "test"] = "dev"
    # Absolute base URL used to build audio links (e.g. https://dukansaathi.onrender.com).
    # When empty the request's own base URL is used.
    public_base_url: str = ""
    # If set, POST /v1/shops requires header X-Signup-Key with this value.
    shop_signup_key: str = ""
    cors_origins: Annotated[list[str], NoDecode] = Field(default_factory=list)
    # Serves the /demo voice console and POST /v1/demo/shop (seeded sample shop). Off in production
    # unless you want the console live for judges; POST /v1/demo/shop still honours SHOP_SIGNUP_KEY.
    demo_mode: bool = False

    # --- storage -------------------------------------------------------------
    store_backend: Literal["memory", "firestore"] = "memory"
    # Firestore: either a path to a service-account JSON file, or the JSON itself
    # (handy on Render/Railway where you paste secrets as env vars).
    firebase_credentials_file: str = ""
    firebase_credentials_json: str = ""
    firestore_project_id: str = ""

    # --- Claude (Munshi) -------------------------------------------------------
    anthropic_api_key: str = ""
    munshi_model: str = "claude-haiku-5-5"
    munshi_fallback_model: str = "claude-sonnet-5-5"
    munshi_effort: Literal["low", "medium", "high"] = "low"
    # Thinking off on the fast model: a counter turn is a short tool-calling job, and thinking adds seconds.
    munshi_thinking: Literal["disabled", "adaptive"] = "disabled"
    munshi_max_tool_calls: int = 6
    munshi_max_followups: int = 3
    munshi_max_tokens: int = 4096
    llm_timeout_s: float = 30.0
    session_ttl_s: int = 900

    # --- Speech-to-text --------------------------------------------------------
    # Comma-separated, tried in order. Providers without keys are skipped.
    # Measured on shop sentences: ElevenLabs Scribe 14% WER at ~0.65 s; Groq Whisper 23% at ~0.45 s;
    # Gemini slowest (~3.7 s) and rate-limited on the free tier. One call per utterance, fallbacks on failure only.
    stt_providers: str = "elevenlabs,groq,gemini"
    # Ensemble: these run in parallel and Munshi sees every transcript (empty = plain chain mode).
    # The first listed is shown to the owner as "what I heard".
    stt_ensemble: str = ""
    stt_ensemble_grace_s: float = 4.0
    default_wake_word: str = "dost"
    elevenlabs_api_key: str = ""
    elevenlabs_stt_model: str = "scribe_v2"
    elevenlabs_stt_use_keyterms: bool = True
    groq_api_key: str = ""
    groq_stt_model: str = "whisper-large-v3"
    gemini_api_key: str = ""
    # No default on purpose: copy the current audio-capable Flash model ID from AI Studio.
    gemini_stt_model: str = ""
    stt_timeout_s: float = 20.0
    stt_max_keyterms: int = 100

    # --- Text-to-speech --------------------------------------------------------
    tts_providers: str = "uplift,elevenlabs"
    tts_timeout_s: float = 20.0
    # JSON map: language code -> voice id. e.g. {"ur": "v_8eelc901", "sd": "..."}
    uplift_api_key: str = ""
    uplift_voices: Annotated[dict[str, str], NoDecode] = Field(default_factory=dict)
    uplift_output_format: str = "MP3_22050_128"
    elevenlabs_tts_model: str = "eleven_v3"
    elevenlabs_voices: Annotated[dict[str, str], NoDecode] = Field(default_factory=dict)
    elevenlabs_output_format: str = "mp3_22050_32"
    tts_max_chars: int = 600

    @field_validator("uplift_voices", "elevenlabs_voices", mode="before")
    @classmethod
    def _parse_json_map(cls, v: object) -> object:
        if isinstance(v, str):
            v = v.strip()
            return json.loads(v) if v else {}
        return v

    @field_validator("cors_origins", mode="before")
    @classmethod
    def _parse_list(cls, v: object) -> object:
        if isinstance(v, str):
            return [s.strip() for s in v.split(",") if s.strip()]
        return v

    def provider_list(self, raw: str) -> list[str]:
        return [p.strip().lower() for p in raw.split(",") if p.strip()]


@lru_cache
def get_settings() -> Settings:
    return Settings()
