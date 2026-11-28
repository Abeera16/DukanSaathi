"""MVP auth (plan.md §19): one random token per shop, created at setup.

Only the SHA-256 of the token is stored, so a database leak does not leak tokens.
"""

from __future__ import annotations

import hashlib
import hmac
import secrets
import uuid

from fastapi import Depends, Header, Request

from .errors import UNAUTHORIZED, ApiError
from .datastore import Store


def hash_token(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def new_token() -> str:
    return "ds_" + secrets.token_urlsafe(32)


def new_shop_id() -> str:
    return "shop_" + uuid.uuid4().hex[:16]


def get_store(request: Request) -> Store:
    return request.app.state.store


async def current_shop(
    x_shop_token: str | None = Header(default=None),
    store: Store = Depends(get_store),
) -> str:
    if not x_shop_token or len(x_shop_token) > 200:
        raise UNAUTHORIZED
    shop_id = await store.shop_for_token(hash_token(x_shop_token))
    if not shop_id:
        raise UNAUTHORIZED
    return shop_id


def check_signup_key(configured: str, provided: str | None) -> None:
    if configured and not (provided and hmac.compare_digest(configured, provided)):
        raise ApiError(403, "signup_forbidden", "Invalid X-Signup-Key", "Nayi dukaan banane ki ijazat nahi.")
