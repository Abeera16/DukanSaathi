"""Framework-agnostic tool registry (plan.md §15): one definition serves Claude, Gemini or ADK.

A tool = name + description + pydantic argument model + async function. The JSON Schema
sent to the model is generated from the argument model (with $refs inlined), and every
call's input is validated against the same model before the function runs.
"""

from __future__ import annotations

import copy
import uuid
from dataclasses import dataclass
from typing import Any, Awaitable, Callable, Literal

from pydantic import BaseModel, ValidationError

ToolKind = Literal["read", "propose", "terminal"]


class ToolError(Exception):
    """Raised by a tool to send an is_error result back to the model."""


def evidence(tool: str, data: Any, confidence: str = "ok") -> dict[str, Any]:
    return {"evidence_id": f"ev_{tool}_{uuid.uuid4().hex[:8]}", "data": data, "confidence": confidence}


def _inline_refs(schema: dict[str, Any]) -> dict[str, Any]:
    defs = schema.pop("$defs", {})

    def walk(node: Any) -> Any:
        if isinstance(node, dict):
            if "$ref" in node:
                target = node["$ref"].split("/")[-1]
                return walk(copy.deepcopy(defs[target]))
            return {k: walk(v) for k, v in node.items() if k != "title"}
        if isinstance(node, list):
            return [walk(v) for v in node]
        return node

    return walk(schema)


@dataclass
class Tool:
    name: str
    description: str
    args: type[BaseModel]
    fn: Callable[[Any, BaseModel], Awaitable[dict[str, Any]]]
    kind: ToolKind = "read"

    def schema(self) -> dict[str, Any]:
        s = _inline_refs(self.args.model_json_schema())
        s.setdefault("properties", {})
        s["type"] = "object"
        return {"name": self.name, "description": self.description, "input_schema": s}

    async def call(self, ctx: Any, raw: dict[str, Any]) -> dict[str, Any]:
        try:
            parsed = self.args.model_validate(raw or {})
        except ValidationError as e:
            msgs = "; ".join(f"{'.'.join(map(str, er['loc']))}: {er['msg']}" for er in e.errors())
            raise ToolError(f"invalid arguments: {msgs}") from e
        return await self.fn(ctx, parsed)


class ToolSet:
    def __init__(self, tools: list[Tool]) -> None:
        self.tools = {t.name: t for t in tools}

    def schemas(self) -> list[dict[str, Any]]:
        return [t.schema() for t in self.tools.values()]

    def get(self, name: str) -> Tool | None:
        return self.tools.get(name)
