from __future__ import annotations

import pytest
from fastapi.testclient import TestClient

from app.config import Settings
from app.main import create_app
from app.datastore.memory import MemoryStore


@pytest.fixture
def settings() -> Settings:
    return Settings(_env_file=None, environment="test", anthropic_api_key="", stt_providers="", tts_providers="")


@pytest.fixture
def store() -> MemoryStore:
    return MemoryStore()


@pytest.fixture
def client(settings, store):
    app = create_app(settings=settings, store=store)
    with TestClient(app) as c:
        yield c


@pytest.fixture
def shop(client):
    r = client.post("/v1/shops", json={"name": "Test Kiryana", "city": "Islamabad"})
    assert r.status_code == 201, r.text
    body = r.json()
    return {"id": body["shop_id"], "headers": {"X-Shop-Token": body["token"]}}
