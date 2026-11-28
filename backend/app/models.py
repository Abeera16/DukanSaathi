"""Shared data contracts (plan.md §13–14).

JSON on the wire is snake_case, but camelCase is accepted too so the Android
Room entities can be sent as-is (e.g. `customerId`, `itemsJson`).
"""

from __future__ import annotations

import json
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator
from pydantic.alias_generators import to_camel

RecordType = Literal["sale", "stock_in", "udhaar", "payment_in", "lost_demand", "expense", "reversal"]
RecordSource = Literal["voice", "tap", "bill_scan"]
Language = Literal["roman_ur", "ur", "en", "pa", "skr", "sd", "ps", "bal"]


class Wire(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True, extra="ignore")

    def dump(self) -> dict[str, Any]:
        return self.model_dump(mode="json", by_alias=False)


class Item(Wire):
    id: str = Field(min_length=1, max_length=64)
    name: str = Field(min_length=1, max_length=120)
    aliases: list[str] = Field(default_factory=list)
    unit: str = "piece"
    size_label: str | None = None
    sale_price: float = Field(ge=0)
    last_cost: float | None = Field(default=None, ge=0)
    stock_qty: float = 0
    category: str | None = None
    is_active: bool = True
    name_ur: str | None = None  # Urdu-script name (catalog), for cards and briefings
    pack_size: int | None = Field(default=None, ge=1, description="units per carton/pack; orders round to it")
    updated_at: int = Field(ge=0, description="client epoch ms")


class Customer(Wire):
    id: str = Field(min_length=1, max_length=64)
    name: str = Field(min_length=1, max_length=120)
    nickname: str | None = None
    phone: str | None = None
    language: Language = "roman_ur"
    notes: str | None = None
    created_at: int = Field(ge=0)
    updated_at: int = Field(ge=0)


class Supplier(Wire):
    id: str = Field(min_length=1, max_length=64)
    name: str = Field(min_length=1, max_length=120)
    company: str | None = None
    phone: str | None = None
    created_at: int = Field(ge=0)
    updated_at: int = Field(ge=0)


class RecordLine(Wire):
    item_id: str
    qty: float = Field(gt=0)
    unit_price: float | None = Field(default=None, ge=0)
    unit_cost: float | None = Field(default=None, ge=0)


class Record(Wire):
    id: str = Field(min_length=1, max_length=64)
    type: RecordType
    items: list[RecordLine] | None = None
    amount: float | None = Field(default=None, ge=0)
    payment_mode: Literal["cash", "udhaar"] | None = None
    customer_id: str | None = None
    supplier_id: str | None = None
    promise_date: str | None = None
    lost_item_text: str | None = None
    lost_item_id: str | None = None
    lost_count: int | None = Field(default=None, ge=1)
    transcript: str | None = None
    source: RecordSource = "tap"
    agent_run_id: str | None = None
    reverses_id: str | None = None
    created_at: int = Field(ge=0)

    @model_validator(mode="before")
    @classmethod
    def _items_json(cls, data: Any) -> Any:
        # Room stores line items as a JSON string column (itemsJson).
        if isinstance(data, dict):
            raw = data.get("itemsJson", data.get("items_json"))
            if isinstance(raw, str) and "items" not in data:
                data = {**data, "items": json.loads(raw) if raw.strip() else None}
        return data

    @model_validator(mode="after")
    def _required_fields(self) -> Record:
        t = self.type
        if t == "sale" and not (self.items or self.amount):
            raise ValueError("sale needs items or amount")
        if t == "stock_in" and not self.items:
            raise ValueError("stock_in needs items")
        if t == "udhaar":
            if not self.customer_id:
                raise ValueError("udhaar needs customer_id")
            if not (self.items or self.amount):
                raise ValueError("udhaar needs items or amount")
        if t == "payment_in" and (not self.customer_id or not self.amount):
            raise ValueError("payment_in needs customer_id and a positive amount")
        if t == "lost_demand" and not (self.lost_item_text or self.lost_item_id):
            raise ValueError("lost_demand needs lost_item_text or lost_item_id")
        if t == "expense" and not self.amount:
            raise ValueError("expense needs amount")
        if t == "reversal" and not self.reverses_id:
            raise ValueError("reversal needs reverses_id")
        return self


class ActionUpdate(Wire):
    id: str
    status: Literal["shown", "approved", "edited", "dismissed", "executed"]
    outcome: str | None = None
    updated_at: int = Field(ge=0)


class SyncPushRequest(Wire):
    items: list[dict[str, Any]] = Field(default_factory=list)
    customers: list[dict[str, Any]] = Field(default_factory=list)
    suppliers: list[dict[str, Any]] = Field(default_factory=list)
    records: list[dict[str, Any]] = Field(default_factory=list)
    action_updates: list[dict[str, Any]] = Field(default_factory=list)

    @field_validator("items", "customers", "suppliers", "records", "action_updates")
    @classmethod
    def _limit(cls, v: list[Any]) -> list[Any]:
        if len(v) > 2000:
            raise ValueError("batch too large (max 2000 per collection)")
        return v


class Rejected(BaseModel):
    id: str | None
    reason: str


class SyncPushResponse(BaseModel):
    accepted: list[str]
    rejected: list[Rejected]
    server_time: str


class ShopCreateRequest(Wire):
    name: str = Field(min_length=1, max_length=120)
    city: str | None = None
    owner_phone: str | None = None
    timezone: str = "Asia/Karachi"
    languages: list[Language] = Field(default_factory=lambda: ["roman_ur", "ur"])
    wake_word: str | None = None

    @field_validator("wake_word")
    @classmethod
    def _wake(cls, v: str | None) -> str | None:
        return _check_wake_word(v)


def _check_wake_word(v: str | None) -> str | None:
    if v is None:
        return v
    v = " ".join(v.split())
    words = v.split()
    if not 1 <= len(words) <= 3 or not 2 <= len(v) <= 30:
        raise ValueError("wake word must be 1-3 words, 2-30 characters")
    if any(ch.isdigit() for ch in v):
        raise ValueError("wake word cannot contain digits")
    return v


class ShopUpdateRequest(Wire):
    name: str | None = Field(default=None, min_length=1, max_length=120)
    city: str | None = None
    wake_word: str | None = Field(default=None, description="What the owner says to wake Munshi, e.g. 'dost' or 'munshi ji'")
    languages: list[Language] | None = None

    @field_validator("wake_word")
    @classmethod
    def _wake(cls, v: str | None) -> str | None:
        return _check_wake_word(v)


class ShopCreateResponse(BaseModel):
    shop_id: str
    token: str


class TtsRequest(Wire):
    text: str = Field(min_length=1)
    lang: str = "ur"


class TtsResponse(BaseModel):
    audio_url: str | None
    provider: str | None
    cached: bool
    lang: str
    text: str
