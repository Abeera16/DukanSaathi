"""Local dev server for Uswa's routes + the demo console (Esha's app/main.py is the real entry point).

    cd backend && ../.venv/bin/uvicorn app.dev_main:app --reload --port 8080
    open http://localhost:8080/ui/          # demo console
    open http://localhost:8080/docs         # raw API
"""

from pathlib import Path

from dotenv import load_dotenv
from fastapi import FastAPI
from fastapi.responses import RedirectResponse
from fastapi.staticfiles import StaticFiles

load_dotenv(Path(__file__).resolve().parents[2] / ".env")

from app.uswa_routes import router  # noqa: E402

app = FastAPI(title="dukaan-agents (Uswa dev)")
app.include_router(router)
app.mount("/ui", StaticFiles(directory=Path(__file__).parent / "static", html=True), name="ui")


@app.get("/", include_in_schema=False)
def root():
    return RedirectResponse("/ui/")


@app.get("/v1/health")
def health():
    return {"ok": True, "service": "uswa-dev"}
