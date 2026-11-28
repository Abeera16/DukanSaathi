"""Demand forecasting (plan §8), learned entirely from the shop's own data.

forecast(item, day) = level(item) × dow_factor(weekday) × month_start_factor(if day 1-5)

* level: EWMA of de-seasonalised daily units; α picked from a grid by minimising
  one-step-ahead squared error on this item's own history.
* dow factors: pooled over all items of the shop (more stable than per item).
* month-start factor: applied only if days 1-5 are significantly busier than the
  rest of the month for this shop (Welch t-test), otherwise 1.0.
* σ: standard deviation of daily units over the last 28 days.
"""

from __future__ import annotations

from datetime import date, timedelta

import numpy as np
import pandas as pd
from scipy import stats

from .common import history_confidence, r2, result
from .data import ShopData

ALPHAS = np.array([0.05, 0.1, 0.15, 0.2, 0.3, 0.4, 0.5, 0.7])
MONTH_START_DAYS = 5
SIGNIFICANCE = 0.10


def daily_units(shop: ShopData) -> pd.DataFrame:
    """Matrix of units sold: rows = every day first_day..last_day, columns = item ids."""
    if "daily_units" in shop.cache:
        return shop.cache["daily_units"]
    idx = pd.date_range(shop.first_day, shop.last_day, freq="D").date
    lines = shop.sales_lines
    if lines.empty:
        mat = pd.DataFrame(0.0, index=idx, columns=list(shop.items.index))
    else:
        mat = lines.pivot_table(index="day", columns="item_id", values="qty", aggfunc="sum", fill_value=0.0)
        mat = mat.reindex(index=idx, columns=sorted(set(mat.columns) | set(shop.items.index)), fill_value=0.0)
    shop.cache["daily_units"] = mat
    return mat


def dow_factors(shop: ShopData) -> dict[int, float]:
    if "dow" in shop.cache:
        return shop.cache["dow"]
    mat = daily_units(shop)
    total = mat.sum(axis=1)
    factors = {d: 1.0 for d in range(7)}
    if shop.data_days >= 14 and total.mean() > 0:
        s = pd.Series(total.values, index=pd.to_datetime(list(total.index)))
        # remove month-start effect before estimating weekdays so they don't mix
        ms = month_start(shop)["factor"]
        adj = s / np.where(s.index.day <= MONTH_START_DAYS, ms, 1.0)
        by = adj.groupby(adj.index.day_of_week).mean()
        overall = adj.mean()
        factors = {int(d): float(by.get(d, overall) / overall) for d in range(7)}
    shop.cache["dow"] = factors
    return factors


def month_start(shop: ShopData) -> dict:
    """Detect a salary-week bump: days 1-5 vs the rest of the month."""
    if "month_start" in shop.cache:
        return shop.cache["month_start"]
    mat = daily_units(shop)
    total = pd.Series(mat.sum(axis=1).values, index=pd.to_datetime(list(mat.index)))
    first = total[total.index.day <= MONTH_START_DAYS]
    rest = total[total.index.day > MONTH_START_DAYS]
    out = {"factor": 1.0, "detected": False, "p_value": None, "ratio": None}
    if len(first) >= 3 and len(rest) >= 7 and rest.mean() > 0:
        # compare within weekday mix: divide by a simple weekday mean first
        wd_mean = total.groupby(total.index.day_of_week).transform("mean")
        rel = total / wd_mean.replace(0, np.nan)
        a, b = rel[rel.index.day <= MONTH_START_DAYS].dropna(), rel[rel.index.day > MONTH_START_DAYS].dropna()
        t = stats.ttest_ind(a, b, equal_var=False)
        ratio = float(first.mean() / rest.mean())
        out.update(ratio=ratio, p_value=float(t.pvalue))
        if t.pvalue < SIGNIFICANCE and ratio > 1:
            out.update(factor=ratio, detected=True)
    shop.cache["month_start"] = out
    return out


def season(shop: ShopData, d: date) -> float:
    ms = month_start(shop)["factor"] if d.day <= MONTH_START_DAYS else 1.0
    return dow_factors(shop)[d.weekday()] * ms


def _ewma_fit(y: np.ndarray) -> tuple[float, float]:
    """Return (final level, best alpha) by one-step-ahead MSE over the history."""
    if len(y) == 0:
        return 0.0, float(ALPHAS[0])
    init = float(np.mean(y[: min(7, len(y))]))
    best = (np.inf, float(ALPHAS[0]), init)
    for a in ALPHAS:
        level, err = init, 0.0
        for v in y:
            err += (v - level) ** 2
            level = a * v + (1 - a) * level
        if err < best[0]:
            best = (err, float(a), level)
    return float(best[2]), best[1]


def item_model(shop: ShopData, item_id: str) -> dict:
    key = f"model:{item_id}"
    if key in shop.cache:
        return shop.cache[key]
    mat = daily_units(shop)
    y = mat[item_id].to_numpy(dtype=float) if item_id in mat.columns else np.zeros(0)
    days = list(mat.index)
    seas = np.array([season(shop, d) for d in days]) if days else np.zeros(0)
    deseason = np.divide(y, seas, out=np.zeros_like(y), where=seas > 0)
    level, alpha = _ewma_fit(deseason)
    last28 = y[-28:] if len(y) else y
    sigma = float(np.std(last28, ddof=1)) if len(last28) > 1 else 0.0
    sold_days = int((y > 0).sum())
    model = {"level": max(level, 0.0), "alpha": alpha, "sigma": sigma, "data_days": len(y),
             "days_with_sales": sold_days, "units_last_7d": float(y[-7:].sum()) if len(y) else 0.0,
             "units_last_28d": float(last28.sum()) if len(y) else 0.0}
    shop.cache[key] = model
    return model


def forecast_days(shop: ShopData, item_id: str, start: date, n: int) -> list[float]:
    lvl = item_model(shop, item_id)["level"]
    return [lvl * season(shop, start + timedelta(days=k)) for k in range(n)]


def forecast_daily(shop: ShopData, item_id: str, horizon: int = 7) -> float:
    """Mean forecast units/day over the next `horizon` days after last_day."""
    f = forecast_days(shop, item_id, shop.last_day + timedelta(days=1), horizon)
    return float(np.mean(f)) if f else 0.0


# ---------------------------------------------------------------- the tool
def item_velocity(shop: ShopData, item_id: str | None = None, top_n: int = 10) -> dict:
    """Forecast units/day, σ and learned seasonality for one item, or the top sellers."""
    args = {"item_id": item_id, "top_n": top_n}
    dow = dow_factors(shop)
    ms = month_start(shop)
    names = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"]
    seasonality = {"dow_factors": {names[d]: r2(f) for d, f in dow.items()},
                   "month_start_factor": r2(ms["factor"]), "month_start_detected": ms["detected"]}

    def row(iid: str) -> dict:
        m = item_model(shop, iid)
        nxt = forecast_days(shop, iid, shop.last_day + timedelta(days=1), 7)
        return {
            "item_id": iid, "name": shop.item_name(iid),
            "forecast_per_day": r2(float(np.mean(nxt))),
            "forecast_next_7_days": [r2(v, 1) for v in nxt],
            "sigma_per_day": r2(m["sigma"]), "alpha": m["alpha"],
            "units_last_7d": r2(m["units_last_7d"]), "avg_units_per_week_prev_4w": r2(
                (m["units_last_28d"]) / 4),
            "days_with_sales": m["days_with_sales"], "data_days": m["data_days"],
        }

    if item_id:
        iid = shop.resolve_item(item_id)
        if iid is None:
            return result(shop, "item_velocity", args, {"error": f"item not found: {item_id}"}, "low")
        data = {"item": row(iid), "seasonality": seasonality}
    else:
        rows = [row(i) for i in shop.items.index]
        rows.sort(key=lambda r: r["forecast_per_day"] or 0, reverse=True)
        data = {"top_items": rows[:top_n], "seasonality": seasonality}
    return result(shop, "item_velocity", args, data, history_confidence(shop))
