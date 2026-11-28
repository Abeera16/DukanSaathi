"""Error envelope from plan.md §14: {"error": {"code", "message_ur", "message_en"}}."""

from __future__ import annotations

from fastapi import Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse


class ApiError(Exception):
    def __init__(self, status: int, code: str, message_en: str, message_ur: str) -> None:
        super().__init__(message_en)
        self.status = status
        self.code = code
        self.message_en = message_en
        self.message_ur = message_ur


def envelope(code: str, message_en: str, message_ur: str) -> dict:
    return {"error": {"code": code, "message_ur": message_ur, "message_en": message_en}}


async def api_error_handler(_: Request, exc: ApiError) -> JSONResponse:
    return JSONResponse(status_code=exc.status, content=envelope(exc.code, exc.message_en, exc.message_ur))


async def validation_error_handler(_: Request, exc: RequestValidationError) -> JSONResponse:
    first = exc.errors()[0] if exc.errors() else {}
    where = ".".join(str(p) for p in first.get("loc", []))
    return JSONResponse(
        status_code=422,
        content=envelope(
            "invalid_request",
            f"{where}: {first.get('msg', 'invalid request')}",
            "Request mein ghalti hai, dobara koshish karein.",
        ),
    )


UNAUTHORIZED = ApiError(401, "unauthorized", "Missing or invalid X-Shop-Token", "Dukaan ka token ghalat hai.")
