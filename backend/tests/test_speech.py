import httpx
import pytest

from app.config import Settings
from app.speech.stt import SttChain, SttFailure, SttProvider, SttResult
from app.speech.tts import TtsService, cache_key
from app.datastore.memory import MemoryStore


def _settings(**kw):
    return Settings(_env_file=None, environment="test", **kw)


class Failing(SttProvider):
    name = "failing"

    def available(self):
        return True

    async def transcribe(self, *a):
        raise httpx.ConnectError("down")


class Working(SttProvider):
    name = "working"

    def available(self):
        return True

    async def transcribe(self, *a):
        return SttResult("aslam ne 650 ka saman liya", self.name)


async def test_stt_chain_falls_back():
    s = _settings()
    async with httpx.AsyncClient() as http:
        res = await SttChain(s, http, providers=[Failing(s, http), Working(s, http)]).transcribe(b"x", "audio/m4a", "ur", [])
        assert res.provider == "working"
        with pytest.raises(SttFailure) as e:
            await SttChain(s, http, providers=[Failing(s, http)]).transcribe(b"x", "audio/m4a", "ur", [])
        assert "failing" in str(e.value)


async def test_elevenlabs_error_then_groq_parsing():
    seen = {}

    def handler(request: httpx.Request) -> httpx.Response:
        seen[request.url.host] = request
        if request.url.host == "api.elevenlabs.io":
            return httpx.Response(500, text="boom")
        return httpx.Response(200, json={"text": " Aslam ne 650 diye ", "language": "urdu", "segments": [{"avg_logprob": -0.1}]})

    s = _settings(elevenlabs_api_key="el", groq_api_key="gq", stt_providers="elevenlabs,groq")
    async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as http:
        res = await SttChain(s, http).transcribe(b"abc", "audio/m4a", "ur", ["Aslam", "Dalda", "bad<term>"])
    assert res.provider == "groq" and res.text == "Aslam ne 650 diye"
    assert 0.8 < res.confidence < 1
    body = seen["api.groq.com"].content
    assert b'name="language"' in body and b"Aslam, Dalda" in body and b"bad<term>" not in body
    assert b"keyterms" in seen["api.elevenlabs.io"].content


async def test_tts_cache_and_fallback():
    calls = []

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append(request.url.host)
        if request.url.host == "api.upliftai.org":
            return httpx.Response(429, text="quota")
        return httpx.Response(200, content=b"ID3audio", headers={"content-type": "audio/mpeg"})

    s = _settings(uplift_api_key="u", uplift_voices='{"ur": "v1"}', elevenlabs_api_key="e", elevenlabs_voices='{"ur": "voice"}')
    store = MemoryStore()
    async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as http:
        tts = TtsService(s, http, store)
        r1 = await tts.speak("ٹھیک ہے؟", "ur")
        r2 = await tts.speak("  ٹھیک   ہے؟ ", "ur")
        r3 = await tts.speak("hello", "sd")  # no Sindhi voice configured
    assert r1.provider == "elevenlabs" and not r1.cached
    assert r2.cached and r2.key == r1.key == cache_key("ur", "ٹھیک ہے؟")
    assert calls == ["api.upliftai.org", "api.elevenlabs.io"]
    assert r3.key is None
    assert (await store.get_blob(r1.key))[0] == b"ID3audio"


class Named(SttProvider):
    def __init__(self, s, http, name, text=None, delay=0.0, fail=False):
        super().__init__(s, http)
        self.name, self.text, self.delay, self.fail = name, text, delay, fail

    def available(self):
        return True

    async def transcribe(self, *a):
        import asyncio

        await asyncio.sleep(self.delay)
        if self.fail:
            raise httpx.ConnectError("down")
        return SttResult(self.text, self.name, confidence=0.9)


async def test_ensemble_returns_all_in_configured_order():
    s = _settings()
    async with httpx.AsyncClient() as http:
        chain = SttChain(s, http, providers=[Named(s, http, "eleven", "jo mere ko", 0.0), Named(s, http, "gem", "jumme ko", 0.05)])
        res = await chain.transcribe_many(b"x", "audio/wav", "ur", [], ensemble=["gem", "eleven"], grace_s=2)
    assert [r.provider for r in res] == ["gem", "eleven"]


async def test_ensemble_does_not_wait_for_slow_provider():
    s = _settings()
    async with httpx.AsyncClient() as http:
        chain = SttChain(s, http, providers=[Named(s, http, "fast", "a", 0.0), Named(s, http, "slow", "b", 5.0)])
        res = await chain.transcribe_many(b"x", "audio/wav", "ur", [], ensemble=["slow", "fast"], grace_s=0.1)
    assert [r.provider for r in res] == ["fast"]


async def test_ensemble_falls_back_to_chain():
    s = _settings()
    async with httpx.AsyncClient() as http:
        chain = SttChain(
            s, http, providers=[Named(s, http, "a", fail=True), Named(s, http, "b", fail=True), Named(s, http, "groq", "backup")]
        )
        res = await chain.transcribe_many(b"x", "audio/wav", "ur", [], ensemble=["a", "b"], grace_s=1)
        assert [r.provider for r in res] == ["groq"]
        with pytest.raises(SttFailure):
            await SttChain(s, http, providers=[Named(s, http, "a", fail=True)]).transcribe_many(
                b"x", "audio/wav", "ur", [], ensemble=["a"], grace_s=1
            )


def test_describe_heard():
    from agents.munshi import describe_heard

    same = [SttResult("Aslam ne 650 diye", "gem"), SttResult("aslam ne 650 diye", "eleven")]
    assert describe_heard(same) == '"Aslam ne 650 diye"'
    diff = [SttResult("اسلم جمعے کو دے گا", "gem"), SttResult("اسلم جو میرے کو دے گا", "eleven")]
    out = describe_heard(diff)
    assert 'A (gem): "اسلم جمعے کو دے گا"' in out and 'B (eleven): "اسلم جو میرے کو دے گا"' in out
