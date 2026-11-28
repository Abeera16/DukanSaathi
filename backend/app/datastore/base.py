"""Storage interface. Shop data is partitioned per shop: shops/{shop_id}/{collection}/{doc_id}.

Every write stamps `server_updated_at` (epoch ms, server clock) so `/v1/sync/pull?since=`
never depends on phone clocks.
"""

from __future__ import annotations

import time
from abc import ABC, abstractmethod
from typing import Any

SHOP_COLLECTIONS = (
    "items",
    "customers",
    "suppliers",
    "records",
    "actions",
    "briefings",
    "reminder_log",
    "agent_runs",
    "sessions",
)


def now_ms() -> int:
    return int(time.time() * 1000)


class Store(ABC):
    # --- shops & auth -------------------------------------------------------------
    @abstractmethod
    async def get_shop(self, shop_id: str) -> dict[str, Any] | None: ...

    @abstractmethod
    async def put_shop(self, shop_id: str, profile: dict[str, Any]) -> None: ...

    @abstractmethod
    async def put_token(self, token_hash: str, shop_id: str) -> None: ...

    @abstractmethod
    async def shop_for_token(self, token_hash: str) -> str | None: ...

    async def list_shop_ids(self) -> list[str]:
        """Every shop id (the nightly/morning agent jobs run for all shops)."""
        raise NotImplementedError

    # --- per-shop documents ---------------------------------------------------------
    @abstractmethod
    async def get(self, shop_id: str, coll: str, doc_id: str) -> dict[str, Any] | None: ...

    @abstractmethod
    async def put(self, shop_id: str, coll: str, doc_id: str, doc: dict[str, Any]) -> dict[str, Any]:
        """Upsert. Returns the stored document (with server_updated_at)."""

    # list(since_ms) is inclusive (>=). Pull cursors may return the boundary doc twice;
    # clients upsert by id so repeats are harmless, and nothing written in the same ms is lost.

    @abstractmethod
    async def create_if_absent(self, shop_id: str, coll: str, doc_id: str, doc: dict[str, Any]) -> bool:
        """Insert only if missing. Returns True if created, False if it already existed."""

    @abstractmethod
    async def list(self, shop_id: str, coll: str, since_ms: int | None = None) -> list[dict[str, Any]]: ...

    @abstractmethod
    async def delete(self, shop_id: str, coll: str, doc_id: str) -> None: ...

    # --- global binary cache (TTS audio) -----------------------------------------
    @abstractmethod
    async def get_blob(self, key: str) -> tuple[bytes, str] | None: ...

    @abstractmethod
    async def put_blob(self, key: str, data: bytes, content_type: str) -> None: ...

    @staticmethod
    def _check_coll(coll: str) -> None:
        if coll not in SHOP_COLLECTIONS:
            raise ValueError(f"unknown collection {coll!r}")
