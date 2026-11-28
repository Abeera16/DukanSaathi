from datetime import date
from decimal import Decimal

from app.ledger import customer_balance, record_value, stock_by_item
from tests.fixture_shop import RECORDS, ms


def test_stock_is_derived_from_records():
    s = stock_by_item(RECORDS)
    assert s["i_cheeni"] == Decimal(36)
    assert s["i_doodh"] == Decimal(18)  # 24 in, 2 on udhaar, 4 sold


def test_balance_fifo_and_due():
    b = customer_balance("c_aslam_driver", RECORDS)
    assert b.balance == Decimal("700.00")
    assert b.oldest_due == date(2026, 11, 25)
    k = customer_balance("c_kamran", RECORDS)
    assert k.balance == Decimal("560.00")


def test_reversal_cancels_record():
    recs = RECORDS + [{"id": "rev1", "type": "reversal", "reverses_id": "r_s2", "created_at": ms(0)}]
    assert stock_by_item(recs)["i_cheeni"] == Decimal(45)


def test_advance_payment_applies_to_later_credit():
    recs = [
        {"id": "p", "type": "payment_in", "customer_id": "c", "amount": 300, "created_at": ms(-3)},
        {"id": "u", "type": "udhaar", "customer_id": "c", "amount": 500, "created_at": ms(-2), "promise_date": "2026-12-01"},
    ]
    b = customer_balance("c", recs)
    assert b.balance == Decimal("200.00")
    assert b.open_credits[0].remaining == Decimal("200.00")


def test_record_value_uses_lines_when_no_amount():
    assert record_value({"items": [{"item_id": "x", "qty": 2, "unit_price": 280}]}) == Decimal("560.00")
