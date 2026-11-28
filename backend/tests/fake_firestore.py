"""A small in-memory stand-in for google.cloud.firestore.Client, covering exactly the calls
our code makes (collection/document/get/set/update/stream/where/order_by/limit/batch).
Lets us test FirestoreStore, load_from_firestore and seed/load_to_firestore without a
Google Cloud project. It does not test the real network/auth path.
"""

from __future__ import annotations

import copy
from typing import Any


class Snapshot:
    def __init__(self, doc_id: str, data: dict | None):
        self.id = doc_id
        self._data = data
        self.exists = data is not None

    def to_dict(self) -> dict | None:
        return copy.deepcopy(self._data) if self._data is not None else None


class DocumentRef:
    def __init__(self, store: dict, path: tuple):
        self._store, self._path, self.id = store, path, path[-1]

    def get(self) -> Snapshot:
        return Snapshot(self.id, self._store.get(self._path))

    def set(self, data: dict) -> None:
        self._store[self._path] = copy.deepcopy(data)

    def update(self, fields: dict) -> None:
        if self._path not in self._store:
            raise KeyError(f"no document {self._path}")
        self._store[self._path].update(copy.deepcopy(fields))

    def collection(self, name: str) -> "CollectionRef":
        return CollectionRef(self._store, self._path + (name,))


class Query:
    def __init__(self, coll: "CollectionRef", filters=(), order=None, limit_n=None):
        self._coll, self._filters, self._order, self._limit = coll, list(filters), order, limit_n

    def where(self, field: str, op: str, value: Any) -> "Query":
        assert op == "==", "fake supports == only"
        return Query(self._coll, self._filters + [(field, value)], self._order, self._limit)

    def order_by(self, field: str, direction: Any = "ASCENDING") -> "Query":
        return Query(self._coll, self._filters, (field, str(direction).upper().endswith("DESCENDING")), self._limit)

    def limit(self, n: int) -> "Query":
        return Query(self._coll, self._filters, self._order, n)

    def stream(self):
        snaps = [s for s in self._coll._all() if all(s.to_dict().get(f) == v for f, v in self._filters)]
        if self._order:
            field, desc = self._order
            snaps.sort(key=lambda s: s.to_dict().get(field) or "", reverse=desc)
        return iter(snaps[: self._limit] if self._limit else snaps)


class CollectionRef(Query):
    def __init__(self, store: dict, path: tuple):
        self._store, self._path = store, path
        super().__init__(self)

    def document(self, doc_id: str) -> DocumentRef:
        return DocumentRef(self._store, self._path + (doc_id,))

    def _all(self) -> list[Snapshot]:
        n = len(self._path)
        return [Snapshot(p[-1], d) for p, d in self._store.items() if len(p) == n + 1 and p[:n] == self._path]


class Batch:
    def __init__(self):
        self._ops: list[tuple[DocumentRef, dict]] = []
        self.commits = 0

    def set(self, ref: DocumentRef, data: dict) -> None:
        self._ops.append((ref, data))

    def commit(self) -> None:
        assert len(self._ops) <= 500, "Firestore batches are limited to 500 writes"
        for ref, data in self._ops:
            ref.set(data)
        self._ops.clear()
        self.commits += 1


class FakeFirestore:
    def __init__(self):
        self.data: dict[tuple, dict] = {}

    def collection(self, name: str) -> CollectionRef:
        return CollectionRef(self.data, (name,))

    def batch(self) -> Batch:
        return Batch()
