from datetime import date

import pytest

from tools import dates

SAT = date(2026, 11, 28)


def test_weekday_next_occurrence():
    assert dates.resolve(SAT, weekday="friday").iso == "2026-12-04"
    assert dates.resolve(SAT, weekday="saturday").iso == "2026-12-05"  # same weekday -> next week
    assert dates.resolve(SAT, weekday="saturday", include_today=True).iso == "2026-11-28"
    assert dates.resolve(SAT, weekday="monday", weeks_ahead=1).iso == "2026-12-07"


def test_relative_and_day_of_month():
    assert dates.resolve(SAT, days_from_today=2).iso == "2026-11-30"  # parson
    assert dates.resolve(SAT, day_of_month=1).iso == "2026-12-01"  # "1 tareekh"
    assert dates.resolve(SAT, day_of_month=30).iso == "2026-11-30"
    assert dates.resolve(SAT, day_of_month=31).iso == "2026-12-31"  # Nov has no 31st
    assert dates.resolve(SAT, day_of_month=15, month=1).iso == "2027-01-15"
    assert dates.resolve(SAT, weeks_ahead=1).iso == "2026-12-05"
    r = dates.resolve(SAT, weekday="friday").as_dict()
    assert r["weekday_ur"] == "Jumma" and r["days_from_today"] == 6


def test_validate():
    with pytest.raises(dates.DateError):
        dates.validate("2026-11-27", SAT, 120)
    with pytest.raises(dates.DateError):
        dates.validate("2027-06-01", SAT, 120)
    assert dates.validate("2027-06-01", SAT, 120, confirmed_far=True).iso == "2027-06-01"
    with pytest.raises(dates.DateError):
        dates.resolve(SAT, weekday="friday", days_from_today=1)
