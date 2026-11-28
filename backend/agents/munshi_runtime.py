"""Thin, hand-written tool-use loop shared by all agents (plan.md §7.4).

run_agent() drives one Claude model over a ToolSet until a terminal tool is called,
the model stops, or a guardrail trips (max steps / max lookups / timeout). Every
step is recorded in a trace that is saved to agent_runs/{run_id}.

Uswa's agents (Mashwara, Wasooli) use the same function with their own ToolSet;
a terminal tool there is submit_cards.
"""

from __future__ import annotations

import asyncio
import json
import time
import uuid
from dataclasses import dataclass, field
from typing import Any

import anthropic

from tools.registry import ToolError, ToolSet

# Models that accept the server-side refusal fallback (see claude-api skill guidance).
_FALLBACK_CAPABLE = ("claude-sonnet-5-5", "claude-opus-5-5", "claude-opus-5", "claude-fable-5")


class AgentError(Exception):
    pass


@dataclass
class RunResult:
    run_id: str
    model: str
    stop: str  # terminal | end_turn | max_steps | max_lookups | refusal | max_tokens
    messages: list[dict[str, Any]]
    pending_tool_results: list[dict[str, Any]]  # results owed for the final assistant message
    terminal_tool_use_id: str | None
    steps: list[dict[str, Any]] = field(default_factory=list)
    usage: dict[str, int] = field(default_factory=dict)
    latency_ms: int = 0


def _dump_block(block: Any) -> dict[str, Any]:
    return block.model_dump(mode="json", exclude_none=True) if hasattr(block, "model_dump") else dict(block)


def _short(obj: Any, limit: int = 1500) -> Any:
    text = json.dumps(obj, ensure_ascii=False, default=str)
    return obj if len(text) <= limit else text[:limit] + "...(truncated)"


async def _create(client: anthropic.AsyncAnthropic, model: str, **kw: Any) -> Any:
    if model.startswith(_FALLBACK_CAPABLE):
        return await client.beta.messages.create(model=model, betas=["server-side-fallback-2026-07-01"], fallbacks="default", **kw)
    return await client.messages.create(model=model, **kw)


async def run_agent(
    client: anthropic.AsyncAnthropic,
    *,
    model: str,
    system: str,
    tools: ToolSet,
    messages: list[dict[str, Any]],
    ctx: Any,
    max_steps: int = 8,
    max_lookups: int = 6,
    max_tokens: int = 4096,
    effort: str | None = None,
    thinking: dict[str, Any] | None = None,
    timeout_s: float = 30.0,
    nudge: str | None = None,
) -> RunResult:
    """`ctx.terminal` is set by terminal tools. `messages` is mutated (appended to)."""
    run_id = "run_" + uuid.uuid4().hex[:12]
    if hasattr(ctx, "agent_run_id") and not ctx.agent_run_id:
        ctx.agent_run_id = run_id
    schemas = tools.schemas()
    schemas[-1] = {**schemas[-1], "cache_control": {"type": "ephemeral"}}  # cache tools + system prefix
    system_blocks = [{"type": "text", "text": system, "cache_control": {"type": "ephemeral"}}]
    usage = {"input_tokens": 0, "output_tokens": 0, "cache_read_input_tokens": 0, "cache_creation_input_tokens": 0}
    steps: list[dict[str, Any]] = []
    lookups = 0
    nudged = False
    t_start = time.perf_counter()
    deadline = t_start + timeout_s

    for _ in range(max_steps):
        remaining = deadline - time.perf_counter()
        if remaining <= 0:
            raise AgentError("agent timed out")
        kw: dict[str, Any] = {"max_tokens": max_tokens, "system": system_blocks, "tools": schemas, "messages": messages}
        if effort:
            kw["output_config"] = {"effort": effort}
        if thinking:
            kw["thinking"] = thinking
        t0 = time.perf_counter()
        try:
            resp = await asyncio.wait_for(_create(client.with_options(timeout=remaining), model, **kw), timeout=remaining)
        except asyncio.TimeoutError as e:
            raise AgentError("model call timed out") from e
        for k in usage:
            usage[k] += int(getattr(resp.usage, k, 0) or 0)
        content = [_dump_block(b) for b in resp.content]
        messages.append({"role": "assistant", "content": content})
        step: dict[str, Any] = {
            "model": getattr(resp, "model", model),
            "stop_reason": resp.stop_reason,
            "latency_ms": int((time.perf_counter() - t0) * 1000),
            "text": " ".join(b.get("text", "") for b in content if b.get("type") == "text")[:500] or None,
            "tool_calls": [],
        }
        steps.append(step)

        if resp.stop_reason in ("refusal", "max_tokens"):
            return RunResult(run_id, model, resp.stop_reason, messages, [], None, steps, usage, _ms(t_start))

        tool_uses = [b for b in content if b.get("type") == "tool_use"]
        if not tool_uses:
            if nudge and not nudged and getattr(ctx, "terminal", None) is None:
                nudged = True
                messages.append({"role": "user", "content": nudge})
                continue
            return RunResult(run_id, model, "end_turn", messages, [], None, steps, usage, _ms(t_start))

        # Execute read/propose tools first (reads concurrently), terminal tools last.
        ordered = sorted(tool_uses, key=lambda b: {"read": 0, "propose": 1, "terminal": 2}.get(_kind(tools, b), 3))
        results: dict[str, dict[str, Any]] = {}
        reads = [b for b in ordered if _kind(tools, b) == "read"]
        lookups += len(reads)
        over = lookups > max_lookups
        read_out = await asyncio.gather(*(_exec(tools, ctx, b, blocked=over) for b in reads))
        for b, r in zip(reads, read_out, strict=True):
            results[b["id"]] = r
        terminal_id = None
        for b in ordered:
            if b["id"] in results:
                continue
            failed = [results[x["id"]] for x in tool_uses if x["id"] in results and results[x["id"]].get("is_error")]
            if _kind(tools, b) == "terminal" and failed:
                results[b["id"]] = {
                    "type": "tool_result",
                    "tool_use_id": b["id"],
                    "content": "not done: another tool call in this step failed; fix that first, then end the turn again",
                    "is_error": True,
                }
                continue
            r = await _exec(tools, ctx, b)
            results[b["id"]] = r
            if _kind(tools, b) == "terminal" and not r.get("is_error") and getattr(ctx, "terminal", None) is not None:
                terminal_id = b["id"]
        for b in tool_uses:
            r = results[b["id"]]
            step["tool_calls"].append(
                {"name": b["name"], "input": _short(b.get("input")), "output": _short(r["content"]), "is_error": r.get("is_error", False)}
            )

        if terminal_id is not None:
            # The terminal tool's result is supplied next turn (e.g. the owner's answer).
            owed = [results[b["id"]] for b in tool_uses if b["id"] != terminal_id]
            return RunResult(run_id, model, "terminal", messages, owed, terminal_id, steps, usage, _ms(t_start))

        messages.append({"role": "user", "content": [results[b["id"]] for b in tool_uses]})
        if over and lookups > max_lookups + 2:
            return RunResult(run_id, model, "max_lookups", messages, [], None, steps, usage, _ms(t_start))

    return RunResult(run_id, model, "max_steps", messages, [], None, steps, usage, _ms(t_start))


def _ms(t0: float) -> int:
    return int((time.perf_counter() - t0) * 1000)


def _kind(tools: ToolSet, block: dict[str, Any]) -> str:
    t = tools.get(block["name"])
    return t.kind if t else "unknown"


async def _exec(tools: ToolSet, ctx: Any, block: dict[str, Any], blocked: bool = False) -> dict[str, Any]:
    tid = block["id"]
    tool = tools.get(block["name"])
    if tool is None:
        return {"type": "tool_result", "tool_use_id": tid, "content": f"unknown tool {block['name']}", "is_error": True}
    if blocked:
        return {
            "type": "tool_result",
            "tool_use_id": tid,
            "content": "lookup limit reached: propose with what you already know, or ask_owner",
            "is_error": True,
        }
    try:
        out = await tool.call(ctx, block.get("input") or {})
    except ToolError as e:
        return {"type": "tool_result", "tool_use_id": tid, "content": str(e), "is_error": True}
    return {"type": "tool_result", "tool_use_id": tid, "content": json.dumps(out, ensure_ascii=False, default=str)}
