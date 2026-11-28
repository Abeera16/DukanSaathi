from __future__ import annotations

from ..config import Settings
from .base import Store
from .memory import MemoryStore


def build_store(settings: Settings) -> Store:
    if settings.store_backend == "firestore":
        from .firestore import FirestoreStore

        return FirestoreStore(
            credentials_json=settings.firebase_credentials_json,
            credentials_file=settings.firebase_credentials_file,
            project_id=settings.firestore_project_id,
        )
    return MemoryStore()


__all__ = ["Store", "MemoryStore", "build_store"]
