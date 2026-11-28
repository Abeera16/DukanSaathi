"""Firestore store. Works on the free Firebase Spark plan (no billing account needed).

Layout (plan.md §13.2):
  shops/{shop_id}                      profile
  shops/{shop_id}/{collection}/{id}    shop data
  shop_tokens/{sha256(token)}          {shop_id}
  tts_cache/{key}                      {data: bytes, content_type}
"""

from __future__ import annotations

import json
from typing import Any

from google.api_core import exceptions as gexc
from google.cloud import firestore
from google.oauth2 import service_account

from .base import Store, now_ms

# Firestore's hard document limit is 1 MiB; leave room for field names/metadata.
MAX_BLOB_BYTES = 900_000


class FirestoreStore(Store):
    def __init__(self, credentials_json: str = "", credentials_file: str = "", project_id: str = "") -> None:
        creds = None
        if credentials_json:
            info = json.loads(credentials_json)
            creds = service_account.Credentials.from_service_account_info(info)
            project_id = project_id or info.get("project_id", "")
        elif credentials_file:
            creds = service_account.Credentials.from_service_account_file(credentials_file)
            project_id = project_id or creds.project_id
        # With no explicit credentials, Application Default Credentials are used (Cloud Run).
        self._db = firestore.AsyncClient(project=project_id or None, credentials=creds)

    def _shop(self, shop_id: str) -> firestore.AsyncDocumentReference:
        return self._db.collection("shops").document(shop_id)

    def _doc(self, shop_id: str, coll: str, doc_id: str) -> firestore.AsyncDocumentReference:
        self._check_coll(coll)
        return self._shop(shop_id).collection(coll).document(doc_id)

    async def get_shop(self, shop_id: str) -> dict[str, Any] | None:
        snap = await self._shop(shop_id).get()
        return snap.to_dict() if snap.exists else None

    async def put_shop(self, shop_id: str, profile: dict[str, Any]) -> None:
        await self._shop(shop_id).set(profile)

    async def put_token(self, token_hash: str, shop_id: str) -> None:
        await self._db.collection("shop_tokens").document(token_hash).set({"shop_id": shop_id})

    async def shop_for_token(self, token_hash: str) -> str | None:
        snap = await self._db.collection("shop_tokens").document(token_hash).get()
        return snap.to_dict().get("shop_id") if snap.exists else None

    async def list_shop_ids(self) -> list[str]:
        return [snap.id async for snap in self._db.collection("shops").select([]).stream()]

    async def get(self, shop_id: str, coll: str, doc_id: str) -> dict[str, Any] | None:
        snap = await self._doc(shop_id, coll, doc_id).get()
        return snap.to_dict() if snap.exists else None

    async def put(self, shop_id: str, coll: str, doc_id: str, doc: dict[str, Any]) -> dict[str, Any]:
        stored = {**doc, "server_updated_at": now_ms()}
        await self._doc(shop_id, coll, doc_id).set(stored)
        return stored

    async def create_if_absent(self, shop_id: str, coll: str, doc_id: str, doc: dict[str, Any]) -> bool:
        try:
            await self._doc(shop_id, coll, doc_id).create({**doc, "server_updated_at": now_ms()})
            return True
        except (gexc.AlreadyExists, gexc.Conflict):
            return False

    async def list(self, shop_id: str, coll: str, since_ms: int | None = None) -> list[dict[str, Any]]:
        self._check_coll(coll)
        query = self._shop(shop_id).collection(coll)
        if since_ms is not None:
            query = query.where(filter=firestore.FieldFilter("server_updated_at", ">=", since_ms))
        query = query.order_by("server_updated_at")
        return [snap.to_dict() async for snap in query.stream()]

    async def delete(self, shop_id: str, coll: str, doc_id: str) -> None:
        await self._doc(shop_id, coll, doc_id).delete()

    async def get_blob(self, key: str) -> tuple[bytes, str] | None:
        snap = await self._db.collection("tts_cache").document(key).get()
        if not snap.exists:
            return None
        d = snap.to_dict()
        return bytes(d["data"]), d.get("content_type", "audio/mpeg")

    async def put_blob(self, key: str, data: bytes, content_type: str) -> None:
        if len(data) > MAX_BLOB_BYTES:
            return  # too large to cache in a single document; serve uncached
        await self._db.collection("tts_cache").document(key).set({"data": data, "content_type": content_type, "created_at": now_ms()})
