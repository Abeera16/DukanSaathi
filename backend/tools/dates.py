"""Date resolution for promise dates. The agent maps words ("Jumme ko", "parson",
"agle hafte", "5 tareekh") to a structured request; this code does the calendar math."""

from __future__ import annotations

import calendar
from dataclasses import dataclass
from datetime import date, timedelta

WEEKDAYS = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]
WEEKDAY_UR = ["Peer", "Mangal", "Budh", "Jumeraat", "Jumma", "Hafta", "Itwaar"]
WEEKDAY_UR_SCRIPT = ["پیر", "منگل", "بدھ", "جمعرات", "جمعہ", "ہفتہ", "اتوار"]
MONTH_EN = [calendar.month_name[i] for i in range(13)]


class DateError(ValueError):
    pass


@dataclass
class ResolvedDate:
    iso: str
    weekday_en: str
    weekday_ur: str
    weekday_ur_script: str
    days_from_today: int

    def as_dict(self) -> dict:
        d = date.fromisoformat(self.iso)
        return {
            "iso_date": self.iso,
            "weekday_en": self.weekday_en,
            "weekday_ur": self.weekday_ur,
            "weekday_ur_script": self.weekday_ur_script,
            "days_from_today": self.days_from_today,
            "spoken_roman": f"{self.weekday_ur} {d.day} {MONTH_EN[d.month]}",
        }


def describe(d: date, today: date) -> ResolvedDate:
    wd = d.weekday()
    return ResolvedDate(d.isoformat(), WEEKDAYS[wd], WEEKDAY_UR[wd], WEEKDAY_UR_SCRIPT[wd], (d - today).days)


def resolve(
    today: date,
    *,
    weekday: str | None = None,
    days_from_today: int | None = None,
    day_of_month: int | None = None,
    month: int | None = None,
    weeks_ahead: int | None = None,
    include_today: bool = False,
) -> ResolvedDate:
    """Exactly one anchor must be given:
    - weekday (+ optional weeks_ahead: 0 = the coming one, 1 = the one after)
    - days_from_today (kal=1, parson=2, ...)
    - day_of_month (+ optional month); without a month, the next occurrence of that day
    - weeks_ahead alone ("agle hafte" = 1): same weekday that many weeks ahead
    """
    anchors = [weekday is not None, days_from_today is not None, day_of_month is not None]
    if sum(anchors) > 1:
        raise DateError("give only one of weekday, days_from_today, day_of_month")
    if weekday is not None:
        wd = weekday.strip().lower()
        if wd not in WEEKDAYS:
            raise DateError(f"weekday must be one of {WEEKDAYS}")
        delta = (WEEKDAYS.index(wd) - today.weekday()) % 7
        if delta == 0 and not include_today:
            delta = 7
        delta += 7 * (weeks_ahead or 0)
        return describe(today + timedelta(days=delta), today)
    if days_from_today is not None:
        return describe(today + timedelta(days=days_from_today), today)
    if day_of_month is not None:
        if month is not None and not 1 <= month <= 12:
            raise DateError("month must be 1-12")
        year, m = today.year, month or today.month
        for _ in range(13):
            last = calendar.monthrange(year, m)[1]
            if day_of_month <= last:
                cand = date(year, m, day_of_month)
                if cand > today or (include_today and cand == today):
                    return describe(cand, today)
            if month is not None:
                year += 1  # explicit month already passed this year -> next year
            else:
                m = m % 12 + 1
                year += 1 if m == 1 else 0
        raise DateError("no such date in the next year")
    if weeks_ahead is not None:
        return describe(today + timedelta(weeks=weeks_ahead), today)
    raise DateError("nothing to resolve")


def validate(iso_date: str, today: date, max_days_ahead: int, confirmed_far: bool = False) -> ResolvedDate:
    try:
        d = date.fromisoformat(iso_date)
    except ValueError as e:
        raise DateError("use ISO format yyyy-mm-dd") from e
    if d < today:
        raise DateError("date is in the past")
    if (d - today).days > max_days_ahead and not confirmed_far:
        raise DateError(f"date is more than {max_days_ahead} days ahead; confirm with the owner first")
    return describe(d, today)
