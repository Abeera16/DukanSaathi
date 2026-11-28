"""The demo shop pinned to Saturday 2026-11-28 (PKT) so test and eval expectations are stable."""

from __future__ import annotations

from datetime import date, datetime, timedelta, timezone

from app import demo_data

TODAY = date(2026, 11, 28)
CLIENT_TIME = "2026-11-28T15:00:00+05:00"
PKT = timezone(timedelta(hours=5))

_DATA = demo_data.build(TODAY)
ITEMS, CUSTOMERS, SUPPLIERS, RECORDS = _DATA["items"], _DATA["customers"], _DATA["suppliers"], _DATA["records"]


def ms(day_offset: int, hour: int = 12) -> int:
    return int((datetime(2026, 11, 28, hour, tzinfo=PKT) + timedelta(days=day_offset)).timestamp() * 1000)


T0 = ms(-30)


async def load_into(store, shop_id: str, name: str = "Test Kiryana") -> None:
    await demo_data.load_into(store, shop_id, TODAY, name)
