"""Thin hand-written tool-use loop with tracing (plan §7.4).

NOTE (team): plan §22 assigns runtime.py to Esha. This is Uswa's minimal version so the
advisor agents could be built first; keep the `run_agent` signature or adapt the three
call sites in mashwara.py / wasooli.py when Esha's version lands.

run_agent(system, tools, user_input, handlers, ...) -> AgentRun
  * tools: Claude tool definitions (name/description/input_schema)
  * handlers: name -> fn(input: dict) -> ToolOutcome(content, is_error, stop)
    A handler returning stop=True ends the run (e.g. submit_cards once everything is resolved).
  * every tool call is traced (input, evidence_id, latency) into AgentRun.steps;
    the whole run is persisted to agent_runs/{run_id} by the caller.

Model policy (team decision, to save credits):
  * every agent runs on Claude Haiku 5.5 at effort "low" (CLAUDE_PRIMARY_MODEL / AGENT_EFFORT)
  * Claude Sonnet 5.5, also at effort "low", is used ONLY as a fallback: if Haiku refuses, is
    overloaded/rate-limited, or the connection fails, the same conversation continues on Sonnet
    (CLAUDE_FALLBACK_MODEL). AgentRun.fallback_used records it.
Model notes (Claude API, Nov 2026):
  * both models run adaptive thinking by default; depth is set with output_config.effort.
    Forced tool_choice ("any"/"tool") is rejected on these models, so prompts name the tool
    to call and tool_choice stays "auto".
  * Sonnet 5.5 requests also opt into the server-side refusal fallback (beta
    server-side-fallback-2026-07-01, fallbacks="default"). Haiku 5.5 has none (hence our own).
  * The assistant's full response.content (incl. thinking blocks) is appended back unchanged;
    on a switch to Sonnet the API drops Haiku's thinking blocks it can't read, unbilled.
"""

from __future__ import annotations

import json
import os
import time
import uuid
from dataclasses import dataclass, field
from datetime import datetime, timezone
from typing import Any, Callable

import anthropic

MODEL_SONNET = os.getenv("CLAUDE_SONNET_MODEL", "claude-sonnet-5-5")
MODEL_HAIKU = os.getenv("CLAUDE_HAIKU_MODEL", "claude-haiku-5-5")
MODEL_PRIMARY = os.getenv("CLAUDE_PRIMARY_MODEL", MODEL_HAIKU)
MODEL_FALLBACK = os.getenv("CLAUDE_FALLBACK_MODEL", MODEL_SONNET)
AGENT_EFFORT = os.getenv("AGENT_EFFORT", "low")
FALLBACK_EFFORT = os.getenv("FALLBACK_EFFORT", "low")
FALLBACK_BETA = "server-side-fallback-2026-07-01"
SERVER_FALLBACK_MODELS = {"claude-sonnet-5-5", "claude-opus-5-5", "claude-fable-5-2", "claude-fable-5-1", "claude-opus-5"}


@dataclass
class ToolOutcome:
    content: Any
    is_error: bool = False
    stop: bool = False
    evidence_id: str | None = None


@dataclass
class AgentRun:
    agent: str
    model: str
    trigger: str
    run_id: str = field(default_factory=lambda: f"run_{uuid.uuid4().hex[:12]}")
    started_at: str = field(default_factory=lambda: datetime.now(timezone.utc).isoformat())
    steps: list[dict] = field(default_factory=list)
    tokens: dict = field(default_factory=lambda: {"input": 0, "output": 0, "cache_read": 0})
    latency_ms: int = 0
    stop_reason: str | None = None
    final_text: str | None = None
    error: str | None = None
    fallback_used: str | None = None
    verdicts: list[dict] = field(default_factory=list)
    extra: dict = field(default_factory=dict)

    def to_dict(self) -> dict:
        return {k: v for k, v in self.__dict__.items()}


def _client() -> anthropic.Anthropic:
    return anthropic.Anthropic(timeout=120.0, max_retries=2)


def _json(x: Any) -> str:
    return x if isinstance(x, str) else json.dumps(x, ensure_ascii=False, default=str)


def run_agent(
    *,
    agent: str,
    system: str,
    tools: list[dict],
    user_input: str,
    handlers: dict[str, Callable[[dict], ToolOutcome]],
    trigger: str = "manual",
    max_tool_calls: int = 15,
    model: str | None = None,
    effort: str | None = None,
    fallback_model: str | None = None,
    fallback_effort: str | None = None,
    max_tokens: int = 16000,
    timeout_s: float = 240.0,
    client: anthropic.Anthropic | None = None,
) -> AgentRun:
    client = client or _client()
    model = model or MODEL_PRIMARY
    effort = effort or AGENT_EFFORT
    fallback_model = fallback_model or MODEL_FALLBACK
    fallback_effort = fallback_effort or FALLBACK_EFFORT
    run = AgentRun(agent=agent, model=model, trigger=trigger)
    messages: list[dict] = [{"role": "user", "content": user_input}]
    t0 = time.monotonic()
    calls = 0

    def switch_to_fallback(reason: str) -> bool:
        """Continue the same conversation on the fallback model. False if already on it."""
        nonlocal model, effort
        if run.fallback_used or model == fallback_model:
            return False
        run.fallback_used = f"{fallback_model} ({reason})"
        model, effort = fallback_model, fallback_effort
        run.model = f"{run.model} -> {fallback_model}"
        return True

    while True:
        if time.monotonic() - t0 > timeout_s:
            run.error = "timeout"
            break
        req = dict(model=model, max_tokens=max_tokens, system=system, tools=tools, messages=messages,
                   output_config={"effort": effort})
        try:
            if model in SERVER_FALLBACK_MODELS:
                resp = client.beta.messages.create(betas=[FALLBACK_BETA], fallbacks="default", **req)
            else:
                resp = client.messages.create(**req)
        except anthropic.RateLimitError as e:
            if switch_to_fallback("rate limited"):
                continue
            run.error = f"rate_limited: {e.message}"
            break
        except anthropic.APIStatusError as e:
            if e.status_code >= 500 and switch_to_fallback(f"api error {e.status_code}"):
                continue
            run.error = f"api_error {e.status_code}: {e.message}"
            break
        except anthropic.APIConnectionError as e:
            if switch_to_fallback("connection error"):
                continue
            run.error = f"connection_error: {e}"
            break
        except TypeError as e:  # SDK raises this when no credentials are configured
            if "authentication" not in str(e).lower():
                raise
            run.error = "missing_api_key: set ANTHROPIC_API_KEY in .env and restart the server"
            break

        u = resp.usage
        run.tokens["input"] += u.input_tokens or 0
        run.tokens["output"] += u.output_tokens or 0
        run.tokens["cache_read"] += getattr(u, "cache_read_input_tokens", 0) or 0
        run.stop_reason = resp.stop_reason
        texts = [b.text for b in resp.content if b.type == "text" and b.text]
        if texts:
            run.final_text = "\n".join(texts)

        if resp.stop_reason == "refusal":
            details = getattr(resp, "stop_details", None)
            if switch_to_fallback(f"refusal: {getattr(details, 'category', None)}"):
                continue
            run.error = f"refusal: {getattr(details, 'category', None)}"
            break
        if resp.stop_reason == "pause_turn":
            messages.append({"role": "assistant", "content": resp.content})
            continue

        tool_uses = [b for b in resp.content if b.type == "tool_use"]
        if not tool_uses:
            break  # end_turn / max_tokens without a terminal tool call
        messages.append({"role": "assistant", "content": resp.content})

        results, stop = [], False
        for tu in tool_uses:
            calls += 1
            ts = time.monotonic()
            if calls > max_tool_calls and tu.name not in ("submit_cards", "finish"):
                out = ToolOutcome({"error": f"tool budget of {max_tool_calls} calls used up; submit now"}, is_error=True)
            elif tu.name not in handlers:
                out = ToolOutcome({"error": f"unknown tool {tu.name}"}, is_error=True)
            else:
                try:
                    out = handlers[tu.name](dict(tu.input or {}))
                except Exception as e:  # a crashing tool must not kill the run
                    out = ToolOutcome({"error": f"{type(e).__name__}: {e}"}, is_error=True)
            content = out.content
            if isinstance(content, dict) and "error" in content and not out.is_error:
                out.is_error = True
            run.steps.append({"i": len(run.steps) + 1, "tool": tu.name, "input": tu.input,
                              "evidence_id": out.evidence_id, "is_error": out.is_error,
                              "summary": _json(content)[:400], "ms": int((time.monotonic() - ts) * 1000)})
            results.append({"type": "tool_result", "tool_use_id": tu.id, "content": _json(content),
                            **({"is_error": True} if out.is_error else {})})
            stop = stop or out.stop
        messages.append({"role": "user", "content": results})
        if stop:
            break

    run.latency_ms = int((time.monotonic() - t0) * 1000)
    return run
