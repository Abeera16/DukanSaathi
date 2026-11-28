"""Shared helpers: the standard tool result envelope, evidence ids and JSON-safe numbers.

Every analytics tool returns {evidence_id, tool, args, data, confidence} (plan §15).
`evidence_id` is deterministic for (shop, as_of, tool, args) so traces and cards are
reproducible and Jaanch can look the exact output back up.
"""

from __future__ import annotations

import hashlib
import json
import math
from datetime import date, datetime
from typing import Any

import numpy as np
import pandas as pd

from .data import ShopData

# Minimum-data rule (plan §8): below this many days of sales history, forecasting tools
# report confidence "low" and agents must say "abhi seekh raha hoon" or skip.
MIN_DAYS_OK = 14


def clean(x: Any) -> Any:
    """Convert numpy/pandas/dates to plain JSON types; drop NaN/inf to None."""
    if isinstance(x, dict):
        return {str(k): clean(v) for k, v in x.items()}
    if isinstance(x, (list, tuple, set)):
        return [clean(v) for v in x]
    if isinstance(x, (np.integer,)):
        return int(x)
    if isinstance(x, (np.floating, float)):
        f = float(x)
        return None if (math.isnan(f) or math.isinf(f)) else f
    if isinstance(x, (np.bool_,)):
        return bool(x)
    if isinstance(x, (pd.Timestamp, datetime)):
        return x.isoformat()
    if isinstance(x, date):
        return x.isoformat()
    if x is pd.NaT:
        return None
    return x


def rs(x: float | None) -> int | None:
    """Rupee amounts are shown as whole rupees."""
    if x is None or (isinstance(x, float) and (math.isnan(x) or math.isinf(x))):
        return None
    return int(round(float(x)))


def r2(x: float | None, nd: int = 2) -> float | None:
    if x is None or (isinstance(x, float) and (math.isnan(x) or math.isinf(x))):
        return None
    return round(float(x), nd)


def evidence_id(shop: ShopData, tool: str, args: dict) -> str:
    key = json.dumps([shop.shop_id, shop.as_of.isoformat(), tool, args], sort_keys=True, default=str)
    return f"ev_{tool}_{hashlib.sha1(key.encode()).hexdigest()[:6]}"


def result(shop: ShopData, tool: str, args: dict, data: Any, confidence: str) -> dict:
    return {
        "evidence_id": evidence_id(shop, tool, args),
        "tool": tool,
        "args": clean(args),
        "as_of": shop.as_of.isoformat(),
        "confidence": confidence,
        "data": clean(data),
    }


def history_confidence(shop: ShopData, min_days: int = MIN_DAYS_OK) -> str:
    return "ok" if shop.data_days >= min_days else "low"
