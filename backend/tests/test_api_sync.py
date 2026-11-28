from fastapi.testclient import TestClient

from app.main import create_app
from tests.fixture_shop import CUSTOMERS, ITEMS, T0, ms


def test_health(client):
    r = client.get("/v1/health")
    assert r.status_code == 200
    assert r.json()["status"] == "ok"


def test_auth_required(client, shop):
    assert client.get("/v1/sync/pull").status_code == 401
    r = client.get("/v1/sync/pull", headers={"X-Shop-Token": "ds_wrong"})
    assert r.status_code == 401
    assert r.json()["error"]["code"] == "unauthorized"
    assert client.get("/v1/sync/pull", headers=shop["headers"]).status_code == 200


def test_signup_key(settings, store):
    settings.shop_signup_key = "secret"
    with TestClient(create_app(settings=settings, store=store)) as c:
        assert c.post("/v1/shops", json={"name": "x"}).status_code == 403
        assert c.post("/v1/shops", json={"name": "x"}, headers={"X-Signup-Key": "secret"}).status_code == 201


def _seed(client, shop):
    r = client.post("/v1/sync/push", headers=shop["headers"], json={"items": ITEMS[:3], "customers": CUSTOMERS[:2]})
    assert r.status_code == 200 and not r.json()["rejected"], r.text


def test_push_records_idempotent_and_stock_derived(client, shop):
    _seed(client, shop)
    rec_in = {"id": "r1", "type": "stock_in", "items": [{"item_id": "i_cheeni", "qty": 10}], "createdAt": ms(-1)}
    # camelCase + itemsJson, exactly as a Room entity is serialised
    rec_sale = {
        "id": "r2",
        "type": "sale",
        "itemsJson": '[{"item_id": "i_cheeni", "qty": 3, "unit_price": 160}]',
        "paymentMode": "cash",
        "createdAt": ms(0),
    }
    for _ in range(2):  # the second push is a retry: accepted, nothing counted twice
        r = client.post("/v1/sync/push", headers=shop["headers"], json={"records": [rec_in, rec_sale]})
        assert r.json()["accepted"] == ["r1", "r2"]
    pull = client.get("/v1/sync/pull", headers=shop["headers"]).json()
    cheeni = next(i for i in pull["items"] if i["id"] == "i_cheeni")
    assert cheeni["stock_qty"] == 7


def test_push_rejects_bad_references_and_invalid(client, shop):
    _seed(client, shop)
    body = {
        "records": [
            {"id": "x1", "type": "udhaar", "customer_id": "nobody", "amount": 100, "created_at": ms(0)},
            {"id": "x2", "type": "payment_in", "customer_id": "c_aslam_doodh", "created_at": ms(0)},
            {"id": "x3", "type": "reversal", "reverses_id": "missing", "created_at": ms(0)},
        ]
    }
    r = client.post("/v1/sync/push", headers=shop["headers"], json=body).json()
    assert r["accepted"] == []
    assert {x["id"] for x in r["rejected"]} == {"x1", "x2", "x3"}


def test_lww_and_server_owned_stock(client, shop):
    _seed(client, shop)
    stale = {**ITEMS[0], "sale_price": 999, "updated_at": T0 - 1}
    client.post("/v1/sync/push", headers=shop["headers"], json={"items": [stale]})
    newer = {**ITEMS[0], "sale_price": 170, "stock_qty": 12345, "updated_at": T0 + 1}
    client.post("/v1/sync/push", headers=shop["headers"], json={"items": [newer]})
    items = client.get("/v1/sync/pull", headers=shop["headers"]).json()["items"]
    item = next(i for i in items if i["id"] == "i_cheeni")
    assert item["sale_price"] == 170
    assert item["stock_qty"] == 0  # derived on the server, never taken from the phone


def test_pull_cursor(client, shop):
    _seed(client, shop)
    cursor = client.get("/v1/sync/pull", headers=shop["headers"]).json()["cursor"]
    upd = {**CUSTOMERS[0], "notes": "naya", "updated_at": T0 + 5}
    client.post("/v1/sync/push", headers=shop["headers"], json={"customers": [upd]})
    second = client.get(f"/v1/sync/pull?since={cursor}", headers=shop["headers"]).json()
    assert "c_aslam_doodh" in [c["id"] for c in second["customers"]]
    assert all(i["server_updated_at"] >= cursor for i in second["items"])


def test_tts_without_providers_returns_null_audio(client, shop):
    r = client.post("/v1/tts", headers=shop["headers"], json={"text": "Theek hai?", "lang": "ur"})
    assert r.status_code == 200
    assert r.json()["audio_url"] is None
    assert client.get("/v1/audio/doesnotexist").status_code == 404


def test_munshi_without_llm_key_is_clean_503(client, shop):
    r = client.post("/v1/munshi/turn", headers=shop["headers"], json={"text": "Dalda nahi tha"})
    assert r.status_code == 503
    assert r.json()["error"]["code"] == "llm_unavailable"


def test_demo_shop_and_ledger_summary(settings, store):
    settings.demo_mode = True
    with TestClient(create_app(settings=settings, store=store)) as c:
        assert c.get("/demo").status_code == 200
        token = c.post("/v1/demo/shop").json()["token"]
        s = c.get("/v1/ledger/summary", headers={"X-Shop-Token": token}).json()
        bal = {x["id"]: x["balance"] for x in s["customers"]}
        assert bal["c_aslam_driver"] == 700 and bal["c_kamran"] == 560
        stock = {i["id"]: i["stock"] for i in s["items"]}
        assert stock["i_cheeni"] == 36 and stock["i_doodh"] == 18
        pulled = c.get("/v1/sync/pull", headers={"X-Shop-Token": token}).json()["items"]
        assert next(i for i in pulled if i["id"] == "i_cheeni")["stock_qty"] == 36


def test_demo_routes_hidden_when_disabled(client):
    assert client.get("/demo").status_code == 404
    assert client.post("/v1/demo/shop").status_code in (404, 405)
