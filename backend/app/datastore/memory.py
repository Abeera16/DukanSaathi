"""In-process store for tests, local dev and the eval harness. Not persistent."""

from __future__ import annotations

import asyncio
import copy
from collections import defaultdict
from typing import Any

from .base import Store, now_ms


class MemoryStore(Store):
    def __init__(self) -> None:
        self._shops: dict[str, dict[str, Any]] = {}
        self._tokens: dict[str, str] = {}
        self._docs: dict[tuple[str, str], dict[str, dict[str, Any]]] = defaultdict(dict)
        self._blobs: dict[str, tuple[bytes, str]] = {}
        self._lock = asyncio.Lock()
        self._clock = 0

    def _stamp(self) -> int:
        # Strictly increasing so `since` filtering is exact even within one millisecond.
        self._clock = max(self._clock + 1, now_ms())
        return self._clock

    async def get_shop(self, shop_id: str) -> dict[str, Any] | None:
        shop = self._shops.get(shop_id)
        return copy.deepcopy(shop) if shop else None

    async def put_shop(self, shop_id: str, profile: dict[str, Any]) -> None:
        async with self._lock:
            self._shops[shop_id] = copy.deepcopy(profile)

    async def put_token(self, token_hash: str, shop_id: str) -> None:
        async with self._lock:
            self._tokens[token_hash] = shop_id

    async def shop_for_token(self, token_hash: str) -> str | None:
        return self._tokens.get(token_hash)

    async def list_shop_ids(self) -> list[str]:
        return sorted(self._shops)

    async def get(self, shop_id: str, coll: str, doc_id: str) -> dict[str, Any] | None:
        self._check_coll(coll)
        doc = self._docs[(shop_id, coll)].get(doc_id)
        return copy.deepcopy(doc) if doc else None

    async def put(self, shop_id: str, coll: str, doc_id: str, doc: dict[str, Any]) -> dict[str, Any]:
        self._check_coll(coll)
        async with self._lock:
            stored = {**copy.deepcopy(doc), "server_updated_at": self._stamp()}
            self._docs[(shop_id, coll)][doc_id] = stored
            return copy.deepcopy(stored)

    async def create_if_absent(self, shop_id: str, coll: str, doc_id: str, doc: dict[str, Any]) -> bool:
        self._check_coll(coll)
        async with self._lock:
            bucket = self._docs[(shop_id, coll)]
            if doc_id in bucket:
                return False
            bucket[doc_id] = {**copy.deepcopy(doc), "server_updated_at": self._stamp()}
            return True

    async def list(self, shop_id: str, coll: str, since_ms: int | None = None) -> list[dict[str, Any]]:
        self._check_coll(coll)
        docs = self._docs[(shop_id, coll)].values()
        out = [copy.deepcopy(d) for d in docs if since_ms is None or d["server_updated_at"] >= since_ms]
        out.sort(key=lambda d: d["server_updated_at"])
        return out

    async def delete(self, shop_id: str, coll: str, doc_id: str) -> None:
        self._check_coll(coll)
        async with self._lock:
            self._docs[(shop_id, coll)].pop(doc_id, None)

    async def get_blob(self, key: str) -> tuple[bytes, str] | None:
        return self._blobs.get(key)

    async def put_blob(self, key: str, data: bytes, content_type: str) -> None:
        async with self._lock:
            self._blobs[key] = (data, content_type)
