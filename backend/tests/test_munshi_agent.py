"""End-to-end Munshi turns against a scripted fake Claude client (no network)."""

from __future__ import annotations

import copy
import itertools
from types import SimpleNamespace

import anthropic
import httpx
import pytest
from anthropic.types import Message
from fastapi.testclient import TestClient

from agents.munshi import MunshiService
from app.config import Settings
from app.main import create_app
from app.speech import SttChain, TtsService
from app.datastore.memory import MemoryStore
from tests.fixture_shop import CLIENT_TIME, load_into

_ids = itertools.count()


def tool(name, **inp):
    return {"type": "tool_use", "id": f"toolu_{next(_ids)}", "name": name, "input": inp}


def msg(*blocks, stop="tool_use", model="claude-haiku-5-5"):
    return Message.model_validate(
        {
            "id": f"msg_{next(_ids)}",
            "type": "message",
            "role": "assistant",
            "model": model,
            "content": list(blocks),
            "stop_reason": stop,
            "stop_sequence": None,
            "usage": {"input_tokens": 10, "output_tokens": 5},
        }
    )


class FakeMessages:
    def __init__(self, script, name):
        self.script, self.calls, self.name = script, [], name

    async def create(self, **kw):
        self.calls.append(copy.deepcopy(kw))  # the runtime keeps appending to the same list
        step = self.script.pop(0)
        if isinstance(step, Exception):
            raise step
        return step


class FakeClaude:
    def __init__(self, script):
        self.messages = FakeMessages(script, "messages")
        self.beta = SimpleNamespace(messages=FakeMessages(script, "beta"))

    def with_options(self, **_):
        return self


@pytest.fixture
def harness():
    def make(script):
        settings = Settings(_env_file=None, environment="test", anthropic_api_key="x", stt_providers="", tts_providers="")
        store = MemoryStore()
        http = httpx.AsyncClient()
        fake = FakeClaude(script)
        munshi = MunshiService(settings, store, fake, SttChain(settings, http), TtsService(settings, http, store))
        app = create_app(settings=settings, store=store, munshi=munshi)
        return app, store, fake

    return make


def _client_with_shop(app, store):
    c = TestClient(app)
    c.__enter__()
    r = c.post("/v1/shops", json={"name": "Test Kiryana"})
    shop_id, token = r.json()["shop_id"], r.json()["token"]
    c.portal.call(load_into, store, shop_id)
    return c, {"X-Shop-Token": token}


def test_two_turn_udhaar_with_followup(harness):
    ask = tool(
        "ask_owner",
        question_roman="Kaun se Aslam? Doodh wale ya driver?",
        question_urdu="کون سے اسلم؟ دودھ والے یا ڈرائیور؟",
        options=[{"label": "Doodh wale", "customer_id": "c_aslam_doodh"}, {"label": "Driver", "customer_id": "c_aslam_driver"}],
    )
    script = [
        msg(
            tool("find_customer", query="Aslam"),
            tool("get_balance", customer_id="c_aslam_driver"),
            tool("get_balance", customer_id="c_aslam_doodh"),
        ),
        msg(ask),
        msg(
            tool("propose_udhaar", customer_id="c_aslam_driver", amount_spoken="saadhe chhe sau", promise={"weekday": "friday"}),
            tool(
                "finish_turn",
                readback_roman="Aslam driver, 650 rupay, Jumma 4 December. Theek hai?",
                readback_urdu="اسلم ڈرائیور، 650 روپے، جمعہ 4 دسمبر۔ ٹھیک ہے؟",
            ),
        ),
    ]
    app, store, fake = harness(script)
    c, h = _client_with_shop(app, store)

    r1 = c.post(
        "/v1/munshi/turn", headers=h, json={"text": "Aslam ne saadhe chhe sau ka saman liya, Jumme ko dega", "client_time": CLIENT_TIME}
    )
    assert r1.status_code == 200, r1.text
    b1 = r1.json()
    assert b1["type"] == "question" and b1["question_ur"].startswith("Kaun se Aslam")
    assert len(b1["options"]) == 2 and b1["session_id"]

    # The three lookups ran and their results went back to the model in ONE user message.
    second_call = fake.messages.calls[1]["messages"]
    assert [b["type"] for b in second_call[-1]["content"]] == ["tool_result"] * 3
    assert "700" in second_call[-1]["content"][1]["content"]
    first = " ".join(b["text"] for b in second_call[0]["content"])
    assert "Today is 2026-11-28" in first and "c_aslam_driver=Aslam (driver)" in first  # directory in context

    r2 = c.post("/v1/munshi/turn", headers=h, json={"text": "Driver", "session_id": b1["session_id"], "client_time": CLIENT_TIME})
    b2 = r2.json()
    assert b2["type"] == "proposal", b2
    rec = b2["proposals"][0]["record"]
    assert rec["customer_id"] == "c_aslam_driver" and rec["amount"] == 650 and rec["promise_date"] == "2026-12-04"
    assert rec["source"] == "voice" and rec["agent_run_id"].startswith("run_")
    assert rec["transcript"] == "Aslam ne saadhe chhe sau ka saman liya, Jumme ko dega | Driver"
    assert b2["readback_ur"].startswith("Aslam driver, 650")
    # The owner's answer was returned as the result of the ask_owner tool call.
    last_user = fake.messages.calls[2]["messages"][-1]["content"]
    assert last_user[-1] == {"type": "tool_result", "tool_use_id": ask["id"], "content": 'Owner replied: "Driver"'}

    run = c.get(f"/v1/agent_runs/{rec['agent_run_id']}", headers=h).json()
    assert run["agent"] == "munshi" and run["outcome"] == "proposal"
    assert run["steps"][0]["tool_calls"][0]["name"] == "propose_udhaar"
    c.__exit__(None, None, None)


def test_fallback_model_used_when_primary_fails(harness):
    req = httpx.Request("POST", "https://api.anthropic.com/v1/messages")
    script = [
        anthropic.APIConnectionError(request=req),
        msg(
            tool("propose_lost_demand", item_text="Dalda 1kg", count=1),
            tool("finish_turn", readback_roman="Dalda nahi tha, likh liya. Theek hai?", readback_urdu="ڈالڈا نہیں تھا۔ ٹھیک ہے؟"),
            model="claude-sonnet-5-5",
        ),
    ]
    app, store, fake = harness(script)
    c, h = _client_with_shop(app, store)
    b = c.post("/v1/munshi/turn", headers=h, json={"text": "Dalda nahi tha"}).json()
    assert b["type"] == "proposal"
    assert b["proposals"][0]["record"]["type"] == "lost_demand"
    # Sonnet 5.5 goes through the beta endpoint with server-side refusal fallback enabled.
    beta_call = fake.beta.messages.calls[0]
    assert beta_call["model"] == "claude-sonnet-5-5" and beta_call["fallbacks"] == "default"
    c.__exit__(None, None, None)


def test_manual_fallback_when_both_models_fail(harness):
    req = httpx.Request("POST", "https://api.anthropic.com/v1/messages")
    app, store, _ = harness([anthropic.APIConnectionError(request=req), anthropic.APIConnectionError(request=req)])
    c, h = _client_with_shop(app, store)
    b = c.post("/v1/munshi/turn", headers=h, json={"text": "Kamran ne 500 diye"}).json()
    assert b["type"] == "manual" and b["message_ur"]
    c.__exit__(None, None, None)


def test_nudge_when_model_answers_in_text(harness):
    script = [
        msg({"type": "text", "text": "Theek hai"}, stop="end_turn"),
        msg(tool("ask_owner", question_roman="Kitne paise?", question_urdu="کتنے پیسے؟")),
    ]
    app, store, fake = harness(script)
    c, h = _client_with_shop(app, store)
    b = c.post("/v1/munshi/turn", headers=h, json={"text": "Kamran ne diye"}).json()
    assert b["type"] == "question"
    assert fake.messages.calls[1]["messages"][-1]["role"] == "user"
    c.__exit__(None, None, None)
