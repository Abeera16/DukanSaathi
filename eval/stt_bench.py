"""Hour-1 STT test (plan.md §17): run every configured STT provider on real shop recordings
and compare word error rate and latency, so the provider order is chosen from evidence.

Put recordings in eval/audio/ (m4a/wav/mp3/ogg, recorded on the phone at the counter: fan noise,
two speakers, mixed language) and one line per file in eval/audio/refs.jsonl:
    {"file": "aslam_650.m4a", "text": "Aslam ne saadhe chhe sau ka saman liya Jumme ko dega"}

WER is computed on a script-independent phonetic form of each word, so a reference written in
Roman Urdu can be compared with a transcript in Urdu script.

    backend/.venv/Scripts/python eval/stt_bench.py
Uses free-tier quota of each provider that has a key in backend/.env.
"""

from __future__ import annotations

import asyncio
import json
import mimetypes
import statistics
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "backend"))

import httpx  # noqa: E402

from app.config import Settings  # noqa: E402
from app.speech.stt import PROVIDERS  # noqa: E402
from tools.urdu_text import skeleton  # noqa: E402

AUDIO = ROOT / "eval" / "audio"
MIME = {".m4a": "audio/m4a", ".wav": "audio/wav", ".mp3": "audio/mpeg", ".ogg": "audio/ogg", ".webm": "audio/webm", ".aac": "audio/aac"}


def words(text: str) -> list[str]:
    return [w for w in (skeleton(t) for t in text.replace("،", " ").replace(",", " ").split()) if w]


def wer(ref: str, hyp: str) -> float:
    r, h = words(ref), words(hyp)
    if not r:
        return 0.0 if not h else 1.0
    d = list(range(len(h) + 1))
    for i in range(1, len(r) + 1):
        prev, d[0] = d[0], i
        for j in range(1, len(h) + 1):
            cur = min(d[j] + 1, d[j - 1] + 1, prev + (r[i - 1] != h[j - 1]))
            prev, d[j] = d[j], cur
    return d[len(h)] / len(r)


async def main() -> None:
    refs_file = AUDIO / "refs.jsonl"
    if not refs_file.exists():
        sys.exit(f"Add recordings and {refs_file} first (see the docstring).")
    refs = [json.loads(line) for line in refs_file.read_text(encoding="utf-8").splitlines() if line.strip()]
    settings = Settings()
    keyterms = [t for line in refs for t in line.get("keyterms", [])]
    async with httpx.AsyncClient() as http:
        providers = [cls(settings, http) for cls in PROVIDERS.values()]
        providers = [p for p in providers if p.available()]
        if not providers:
            sys.exit("No STT provider keys found in backend/.env")
        for p in providers:
            errs, lats = [], []
            for ref in refs:
                path = AUDIO / ref["file"]
                mime = MIME.get(path.suffix.lower()) or mimetypes.guess_type(path.name)[0] or "audio/m4a"
                t0 = asyncio.get_running_loop().time()
                try:
                    res = await p.transcribe(path.read_bytes(), mime, ref.get("lang", "ur"), keyterms)
                except Exception as e:  # report and keep benchmarking the rest
                    print(f"  {p.name:<10} {ref['file']:<28} ERROR {type(e).__name__}: {str(e)[:120]}")
                    errs.append(1.0)
                    continue
                lats.append((asyncio.get_running_loop().time() - t0) * 1000)
                e = wer(ref["text"], res.text)
                errs.append(e)
                print(f"  {p.name:<10} {ref['file']:<28} WER {e:5.2f}  {res.text[:80]}")
            lat = f"{statistics.median(lats):.0f} ms" if lats else "n/a"
            print(f"== {p.name}: mean WER {statistics.mean(errs):.2f} over {len(errs)} files, median latency {lat}\n")


if __name__ == "__main__":
    asyncio.run(main())
