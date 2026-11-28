"""Munshi's tools (plan.md §15.1).

Read tools look things up; propose_* tools build validated, not-yet-saved records;
ask_owner / finish_turn end the turn. Every number Munshi shows comes from here:
prices and totals from the catalog (price_cart), amounts from parse_amount or the
owner's own words, dates from resolve_date. The model never does arithmetic.
"""

from __future__ import annotations

import re
import uuid
from dataclasses import dataclass, field
from datetime import date, datetime, timedelta
from decimal import Decimal
from typing import Any, Literal
from zoneinfo import ZoneInfo

from pydantic import BaseModel, Field, model_validator

from app.ledger import customer_balance, effective_records, money, record_value, stock_by_item
from tools import dates, orthography
from tools.registry import Tool, ToolError, ToolSet, evidence
from tools.urdu_text import NumberParseError, name_score, parse_number_words

MATCH_FLOOR = 55.0  # similarity below this is noise, not a candidate
TOP_N = 5


# ======================================================================================
# Turn context
# ======================================================================================


@dataclass
class MunshiContext:
    shop_id: str
    shop: dict[str, Any]
    today: date
    now_ms: int
    items: dict[str, dict[str, Any]]
    customers: dict[str, dict[str, Any]]
    suppliers: dict[str, dict[str, Any]]
    records: list[dict[str, Any]]
    transcript: str = ""
    stt_confidence: float | None = None
    agent_run_id: str = ""
    match_scores: dict[str, float] = field(default_factory=dict)
    proposals: list[dict[str, Any]] = field(default_factory=list)
    terminal: dict[str, Any] | None = None
    facts: set[Decimal] = field(default_factory=set)  # every number a read tool returned this turn
    readback_retries: int = 0
    spelling_retries: int = 0
    followups_used: int = 0
    max_followups: int = 3

    @property
    def prices(self) -> dict[str, float]:
        return {i: float(d.get("sale_price") or 0) for i, d in self.items.items()}

    @property
    def spoken_allow(self) -> set[str]:
        """Latin-letter words allowed in spoken text: this shop's own item/brand/customer/supplier names."""
        if not hasattr(self, "_allow"):
            names = []
            for it in self.items.values():
                names += [it.get("name") or "", it.get("size_label") or "", *(it.get("aliases") or [])]
            for c in self.customers.values():
                names += [c.get("name") or "", c.get("nickname") or ""]
            for sp in self.suppliers.values():
                names += [sp.get("name") or "", sp.get("company") or ""]
            object.__setattr__(self, "_allow", orthography.shop_allowlist(*names))
        return self._allow  # type: ignore[attr-defined]

    @property
    def max_promise_days(self) -> int:
        return int((self.shop.get("config") or {}).get("max_promise_days", 120))

    def confidence_for(self, *ids: str | None) -> float:
        scores = [self.match_scores.get(i, 100.0) / 100 for i in ids if i]
        if self.stt_confidence is not None:
            scores.append(self.stt_confidence)
        return round(min(scores), 2) if scores else 1.0


def _cname(c: dict[str, Any]) -> str:
    return f"{c['name']} ({c['nickname']})" if c.get("nickname") else c["name"]


def _iname(i: dict[str, Any]) -> str:
    return f"{i['name']} {i['size_label']}".strip() if i.get("size_label") else i["name"]


def _rs(x: Decimal | float) -> str:
    d = money(x)
    return f"Rs {int(d)}" if d == d.to_integral_value() else f"Rs {d}"


def _qty(x: float) -> str:
    return str(int(x)) if float(x).is_integer() else str(x)


# ======================================================================================
# Read tools
# ======================================================================================


class QueryArgs(BaseModel):
    query: str = Field(min_length=1, description="Name as heard, in any script (Roman Urdu, Urdu, English).")


def _rank(query: str, docs: dict[str, dict[str, Any]], fields: tuple[str, ...]) -> list[tuple[float, dict[str, Any]]]:
    ranked = []
    for d in docs.values():
        if d.get("is_active") is False:
            continue
        names = [d.get(f) for f in fields if isinstance(d.get(f), str) and d.get(f)]
        names += [a for a in d.get("aliases") or [] if a]
        if d.get("nickname"):
            names.append(f"{d['name']} {d['nickname']}")
        score = max((name_score(query, n) for n in names), default=0.0)
        if score >= MATCH_FLOOR:
            ranked.append((score, d))
    ranked.sort(key=lambda t: -t[0])
    return ranked[:TOP_N]


async def find_customer(ctx: MunshiContext, a: QueryArgs) -> dict[str, Any]:
    out = []
    for score, c in _rank(a.query, ctx.customers, ("name", "nickname")):
        ctx.match_scores[c["id"]] = score
        bal = customer_balance(c["id"], ctx.records, ctx.prices)
        out.append(
            {
                "customer_id": c["id"],
                "name": c["name"],
                "nickname": c.get("nickname"),
                "notes": c.get("notes"),
                "phone_last4": (c.get("phone") or "")[-4:] or None,
                "balance_rs": float(bal.balance),
                "score": score,
            }
        )
    top = out[0]["score"] if out else 0
    close = [m for m in out if top - m["score"] <= 5]
    return evidence("find_customer", {"matches": out, "ambiguous": len(close) > 1})


class ItemQueryArgs(QueryArgs):
    size_hint: str | None = Field(
        default=None,
        description="Size words as said, e.g. 'bara', 'chhota', '1 kg', '500 gram'. "
        "Pass relative words ('bara'/'large', 'chhota'/'small') as 'large' or 'small'.",
    )


_SIZE_RE = re.compile(r"(\d+(?:\.\d+)?)\s*(kg|g|gm|gram|grams|l|ltr|litre|liter|ml)\b", re.I)
_SIZE_UNIT = {"kg": 1000, "g": 1, "gm": 1, "gram": 1, "grams": 1, "l": 1000, "ltr": 1000, "litre": 1000, "liter": 1000, "ml": 1}


def _size_value(label: str | None) -> float | None:
    m = _SIZE_RE.search(label or "")
    return float(m.group(1)) * _SIZE_UNIT[m.group(2).lower()] if m else None


async def find_item(ctx: MunshiContext, a: ItemQueryArgs) -> dict[str, Any]:
    ranked = _rank(a.query, ctx.items, ("name",))
    hint = (a.size_hint or "").strip().lower()
    if hint and ranked:
        top = ranked[0][0]
        family = [(s, d) for s, d in ranked if top - s <= 10]
        rest = [(s, d) for s, d in ranked if top - s > 10]
        sized = [(s, d, _size_value(d.get("size_label"))) for s, d in family]
        want = _size_value(hint)
        if want is not None:
            family = sorted(family, key=lambda t: abs((_size_value(t[1].get("size_label")) or 1e12) - want))
        elif hint in {"large", "bara", "bari", "big"} and any(v for *_, v in sized):
            family = [(s, d) for s, d, _ in sorted(sized, key=lambda t: -(t[2] or -1))]
        elif hint in {"small", "chhota", "choti", "chota"} and any(v for *_, v in sized):
            family = [(s, d) for s, d, _ in sorted(sized, key=lambda t: t[2] if t[2] is not None else 1e12)]
        ranked = family + rest
    stock = stock_by_item(ctx.records)
    out = []
    for score, it in ranked:
        ctx.match_scores[it["id"]] = score
        out.append(
            {
                "item_id": it["id"],
                "name": it["name"],
                "size_label": it.get("size_label"),
                "unit": it.get("unit"),
                "sale_price": it.get("sale_price"),
                "stock_qty": float(stock.get(it["id"], 0)),
                "score": score,
            }
        )
    top = out[0]["score"] if out else 0
    close = [m for m in out if top - m["score"] <= 5]
    return evidence("find_item", {"matches": out, "ambiguous": len(close) > 1 and not hint})


async def find_supplier(ctx: MunshiContext, a: QueryArgs) -> dict[str, Any]:
    out = []
    for score, s in _rank(a.query, ctx.suppliers, ("name", "company")):
        ctx.match_scores[s["id"]] = score
        out.append({"supplier_id": s["id"], "name": s["name"], "company": s.get("company"), "score": score})
    return evidence("find_supplier", {"matches": out})


class ItemIdArgs(BaseModel):
    item_id: str


def _day(ctx: MunshiContext, ms: int) -> date:
    return datetime.fromtimestamp(ms / 1000, tz=ZoneInfo(ctx.shop.get("timezone") or "Asia/Karachi")).date()


def _sales_rates(ctx: MunshiContext) -> tuple[dict[str, float], int]:
    """Average units sold per day per item over the shop's last (up to) 28 days of history."""
    recs = effective_records(ctx.records)
    if not recs:
        return {}, 0
    first_day = min(_day(ctx, r["created_at"]) for r in recs)
    data_days = max(1, min(28, (ctx.today - first_day).days + 1))
    window_start = ctx.today - timedelta(days=data_days)
    sold: dict[str, Decimal] = {}
    for r in recs:
        if r.get("type") in ("sale", "udhaar") and _day(ctx, r["created_at"]) > window_start:
            for ln in r.get("items") or []:
                sold[ln["item_id"]] = sold.get(ln["item_id"], Decimal(0)) + Decimal(str(ln["qty"]))
    return {k: float(v) / data_days for k, v in sold.items()}, data_days


def _cover(stock: float, rate: float) -> float | None:
    return round(stock / rate, 1) if rate > 0 else None


async def get_stock(ctx: MunshiContext, a: ItemIdArgs) -> dict[str, Any]:
    item = _item(ctx, a.item_id)
    stock = float(stock_by_item(ctx.records).get(a.item_id, 0))
    rates, data_days = _sales_rates(ctx)
    rate = rates.get(a.item_id, 0.0)
    return evidence(
        "get_stock",
        {
            "item": _iname(item),
            "stock_qty": stock,
            "avg_daily_units": round(rate, 2),
            "days_of_cover": _cover(stock, rate),
            "data_days": data_days,
        },
        "ok" if data_days >= 7 else "low",
    )


class CustomerIdArgs(BaseModel):
    customer_id: str


async def get_balance(ctx: MunshiContext, a: CustomerIdArgs) -> dict[str, Any]:
    c = _customer(ctx, a.customer_id)
    bal = customer_balance(a.customer_id, ctx.records, ctx.prices)
    oldest = bal.oldest_due
    return evidence(
        "get_balance",
        {
            "customer": _cname(c),
            "balance_rs": float(bal.balance),
            "oldest_due_date": oldest.isoformat() if oldest else None,
            "open_entries": len(bal.open_credits),
        },
    )


class CartLine(BaseModel):
    item_id: str
    qty: float = Field(gt=0)


class PriceCartArgs(BaseModel):
    lines: list[CartLine] = Field(min_length=1)
    override_total: float | None = Field(default=None, ge=0, description="Only if the owner said a total himself.")


def _price_lines(ctx: MunshiContext, lines: list[CartLine]) -> tuple[list[dict[str, Any]], Decimal]:
    priced, total = [], Decimal(0)
    for ln in lines:
        it = _item(ctx, ln.item_id)
        unit = Decimal(str(it.get("sale_price") or 0))
        line_total = money(unit * Decimal(str(ln.qty)))
        total += line_total
        priced.append({"item_id": it["id"], "name": _iname(it), "qty": ln.qty, "unit_price": float(unit), "line_total": float(line_total)})
    return priced, money(total)


async def price_cart(ctx: MunshiContext, a: PriceCartArgs) -> dict[str, Any]:
    priced, total = _price_lines(ctx, a.lines)
    data: dict[str, Any] = {"lines": priced, "catalog_total": float(total)}
    if a.override_total is not None:
        data["total"] = float(money(a.override_total))
        data["difference_from_catalog"] = float(money(a.override_total) - total)
    else:
        data["total"] = float(total)
    return evidence("price_cart", data)


class ParseAmountArgs(BaseModel):
    text: str = Field(min_length=1, description="Only the spoken amount, e.g. 'saadhe chhe sau' or 'dhai hazaar'.")


async def parse_amount(ctx: MunshiContext, a: ParseAmountArgs) -> dict[str, Any]:
    try:
        value = parse_number_words(a.text)
    except NumberParseError as e:
        raise ToolError(f"could not read the amount ({e}); ask the owner to repeat it") from e
    return evidence("parse_amount", {"text": a.text, "value": float(value)})


class ResolveDateArgs(BaseModel):
    weekday: Literal["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"] | None = Field(
        default=None,
        description="Peer=monday, Mangal=tuesday, Budh=wednesday, Jumeraat=thursday, Jumma=friday, Hafta=saturday, Itwaar=sunday",
    )
    days_from_today: int | None = Field(default=None, ge=0, le=400, description="aaj=0, kal (future)=1, parson=2")
    day_of_month: int | None = Field(default=None, ge=1, le=31, description="'5 tareekh' = 5")
    month: int | None = Field(default=None, ge=1, le=12)
    weeks_ahead: int | None = Field(default=None, ge=0, le=52, description="'agle hafte' = 1")


async def resolve_date(ctx: MunshiContext, a: ResolveDateArgs) -> dict[str, Any]:
    try:
        r = dates.resolve(ctx.today, **a.model_dump())
    except dates.DateError as e:
        raise ToolError(str(e)) from e
    return evidence("resolve_date", r.as_dict())


class ValidateDateArgs(BaseModel):
    iso_date: str
    owner_confirmed_far_date: bool = False


async def validate_date(ctx: MunshiContext, a: ValidateDateArgs) -> dict[str, Any]:
    try:
        r = dates.validate(a.iso_date, ctx.today, ctx.max_promise_days, a.owner_confirmed_far_date)
    except dates.DateError as e:
        raise ToolError(str(e)) from e
    return evidence("validate_date", {"ok": True, **r.as_dict()})


class PhoneArgs(BaseModel):
    raw: str


_URDU_DIGITS = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩", "01234567890123456789")


def normalize_pk_mobile(raw: str) -> str:
    digits = re.sub(r"\D", "", (raw or "").translate(_URDU_DIGITS))
    if digits.startswith("0092"):
        digits = digits[4:]
    elif digits.startswith("92") and len(digits) == 12:
        digits = digits[2:]
    elif digits.startswith("0") and len(digits) == 11:
        digits = digits[1:]
    if len(digits) != 10 or not digits.startswith("3"):
        raise ToolError("not a Pakistani mobile number (expected 03XX-XXXXXXX); ask the owner to repeat it")
    return "+92" + digits


async def normalize_phone(ctx: MunshiContext, a: PhoneArgs) -> dict[str, Any]:
    return evidence("normalize_phone", {"e164": normalize_pk_mobile(a.raw)})


# ======================================================================================
# Proposal tools (nothing is saved; the phone commits on "haan")
# ======================================================================================


def _item(ctx: MunshiContext, item_id: str) -> dict[str, Any]:
    it = ctx.items.get(item_id)
    if not it:
        raise ToolError(f"unknown item_id {item_id}; look it up with find_item first")
    return it


def _customer(ctx: MunshiContext, customer_id: str) -> dict[str, Any]:
    c = ctx.customers.get(customer_id)
    if not c:
        raise ToolError(f"unknown customer_id {customer_id}; look it up with find_customer first")
    return c


def _supplier(ctx: MunshiContext, supplier_id: str) -> dict[str, Any]:
    s = ctx.suppliers.get(supplier_id)
    if not s:
        raise ToolError(f"unknown supplier_id {supplier_id}; look it up with find_supplier first")
    return s


def _new_record(ctx: MunshiContext, type_: str, **fields: Any) -> dict[str, Any]:
    rec = {
        "id": str(uuid.uuid4()),
        "type": type_,
        "source": "voice",
        "transcript": ctx.transcript or None,
        "agent_run_id": ctx.agent_run_id or None,
        "created_at": ctx.now_ms,
    }
    rec.update({k: v for k, v in fields.items() if v is not None})
    return rec


def _add(ctx: MunshiContext, kind: str, title: str, lines: list[str], confidence: float, **payload: Any) -> dict[str, Any]:
    p = {
        "proposal_id": "p_" + uuid.uuid4().hex[:10],
        "kind": kind,
        **payload,
        "display": {"title_ur": title, "lines_ur": lines},
        "confidence": confidence,
    }
    ctx.proposals.append(p)
    return p


def _promise(ctx: MunshiContext, iso: str | None, spec: ResolveDateArgs | None = None) -> dates.ResolvedDate | None:
    """A promise date from an ISO date, or from the spoken day itself (spec), resolved and checked here."""
    try:
        if spec is not None and any(v is not None for v in spec.model_dump().values()):
            iso = dates.resolve(ctx.today, **spec.model_dump()).iso
        if not iso:
            return None
        return dates.validate(iso, ctx.today, ctx.max_promise_days)
    except dates.DateError as e:
        raise ToolError(f"promise date: {e}") from e


def _amount(value: float | None, spoken: str | None, what: str) -> Decimal | None:
    """An amount the owner said: a number, or his own words ("saadhe chhe sau") parsed deterministically."""
    if value is not None:
        return money(value)
    if spoken:
        try:
            v = parse_number_words(spoken)
        except NumberParseError as e:
            raise ToolError(f"{what}: could not read '{spoken}' ({e}); ask the owner to repeat the amount") from e
        if v <= 0:
            raise ToolError(f"{what} must be more than zero")
        return money(v)
    return None


_SPOKEN = "The amount exactly as the owner said it, in words or digits (e.g. 'saadhe chhe sau'); converted by code."
_PROMISE = "The promise day as said, e.g. {'weekday': 'friday'} for 'Jumme ko', {'days_from_today': 2} for 'parson'."


class SaleArgs(BaseModel):
    lines: list[CartLine] | None = None
    total: float | None = Field(default=None, gt=0, description="Only an amount the owner actually said.")
    total_spoken: str | None = Field(default=None, description=_SPOKEN)
    payment_mode: Literal["cash"] = "cash"

    @model_validator(mode="after")
    def _need_something(self) -> SaleArgs:
        if not self.lines and self.total is None and not self.total_spoken:
            raise ValueError("give lines or the total the owner said")
        return self


async def propose_sale(ctx: MunshiContext, a: SaleArgs) -> dict[str, Any]:
    items, lines_ur, cat_total = None, [], None
    if a.lines:
        priced, cat_total = _price_lines(ctx, a.lines)
        items = [{"item_id": p["item_id"], "qty": p["qty"], "unit_price": p["unit_price"]} for p in priced]
        lines_ur = [f"{_qty(p['qty'])} x {p['name']} = {_rs(p['line_total'])}" for p in priced]
    said = _amount(a.total, a.total_spoken, "total")
    amount = said if said is not None else cat_total
    lines_ur.append(f"Kul: {_rs(amount)}")
    rec = _new_record(ctx, "sale", items=items, amount=float(amount), payment_mode="cash")
    conf = ctx.confidence_for(*[ln.item_id for ln in a.lines or []])
    p = _add(ctx, "record", "Becha (cash)", lines_ur, conf, record=rec)
    return evidence("propose_sale", {"proposal_id": p["proposal_id"], "amount": float(amount)})


class StockLine(BaseModel):
    item_id: str
    qty: float = Field(gt=0)
    unit_cost: float | None = Field(default=None, ge=0)


class StockInArgs(BaseModel):
    supplier_id: str | None = None
    lines: list[StockLine] = Field(min_length=1)
    total_cost: float | None = Field(default=None, gt=0, description="Only if the owner said the bill total.")
    total_cost_spoken: str | None = Field(default=None, description=_SPOKEN)


async def propose_stock_in(ctx: MunshiContext, a: StockInArgs) -> dict[str, Any]:
    sup = _supplier(ctx, a.supplier_id) if a.supplier_id else None
    lines = [ln.model_copy() for ln in a.lines]
    bill = _amount(a.total_cost, a.total_cost_spoken, "bill total")
    if bill is not None and len(lines) == 1 and lines[0].unit_cost is None:
        lines[0].unit_cost = float(money(bill / Decimal(str(lines[0].qty))))
    items, lines_ur, computed = [], [], Decimal(0)
    all_costed = True
    for ln in lines:
        it = _item(ctx, ln.item_id)
        items.append({"item_id": it["id"], "qty": ln.qty, "unit_cost": ln.unit_cost})
        if ln.unit_cost is None:
            all_costed = False
            lines_ur.append(f"{_qty(ln.qty)} x {_iname(it)}")
        else:
            lt = money(Decimal(str(ln.unit_cost)) * Decimal(str(ln.qty)))
            computed += lt
            lines_ur.append(f"{_qty(ln.qty)} x {_iname(it)} @ {_rs(ln.unit_cost)} = {_rs(lt)}")
    amount = bill if bill is not None else (money(computed) if all_costed else None)
    if sup:
        lines_ur.insert(0, f"Supplier: {sup['name']}")
    if amount is not None:
        lines_ur.append(f"Kul: {_rs(amount)}")
    rec = _new_record(ctx, "stock_in", items=items, amount=float(amount) if amount is not None else None, supplier_id=a.supplier_id)
    conf = ctx.confidence_for(a.supplier_id, *[ln.item_id for ln in lines])
    p = _add(ctx, "record", "Maal aaya", lines_ur, conf, record=rec)
    return evidence("propose_stock_in", {"proposal_id": p["proposal_id"], "amount": float(amount) if amount is not None else None})


class NewCustomer(BaseModel):
    name: str = Field(min_length=1, max_length=120)
    phone: str | None = None
    nickname: str | None = None


def _make_customer(ctx: MunshiContext, nc: NewCustomer) -> dict[str, Any]:
    phone = normalize_pk_mobile(nc.phone) if nc.phone else None
    langs = ctx.shop.get("languages") or ["roman_ur"]
    return {
        "id": str(uuid.uuid4()),
        "name": nc.name.strip(),
        "nickname": (nc.nickname or "").strip() or None,
        "phone": phone,
        "language": langs[0],
        "notes": None,
        "created_at": ctx.now_ms,
        "updated_at": ctx.now_ms,
    }


class UdhaarArgs(BaseModel):
    customer_id: str | None = None
    new_customer: NewCustomer | None = None
    amount: float | None = Field(default=None, gt=0, description="An amount the owner said, as a number.")
    amount_spoken: str | None = Field(default=None, description=_SPOKEN)
    lines: list[CartLine] | None = None
    promise: ResolveDateArgs | None = Field(default=None, description=_PROMISE)
    promise_date: str | None = Field(default=None, description="Or an ISO date, if you already have one.")

    @model_validator(mode="after")
    def _check(self) -> UdhaarArgs:
        if bool(self.customer_id) == bool(self.new_customer):
            raise ValueError("give exactly one of customer_id or new_customer")
        if self.amount is None and not self.amount_spoken and not self.lines:
            raise ValueError("give amount, amount_spoken or lines")
        return self


async def propose_udhaar(ctx: MunshiContext, a: UdhaarArgs) -> dict[str, Any]:
    if a.new_customer:
        cust = _make_customer(ctx, a.new_customer)
        _add(ctx, "customer", "Naya customer", [cust["name"]] + ([cust["phone"]] if cust["phone"] else []), 1.0, customer=cust)
    else:
        cust = _customer(ctx, a.customer_id or "")
    items, lines_ur = None, []
    if a.lines:
        priced, cat_total = _price_lines(ctx, a.lines)
        items = [{"item_id": p["item_id"], "qty": p["qty"], "unit_price": p["unit_price"]} for p in priced]
        lines_ur = [f"{_qty(p['qty'])} x {p['name']}" for p in priced]
    said = _amount(a.amount, a.amount_spoken, "amount")
    amount = said if said is not None else cat_total
    when = _promise(ctx, a.promise_date, a.promise)
    rec = _new_record(ctx, "udhaar", customer_id=cust["id"], items=items, amount=float(amount), promise_date=when.iso if when else None)
    display = [_cname(cust), _rs(amount), *lines_ur]
    display.append(when.as_dict()["spoken_roman"] if when else "Wapsi ki tareekh: nahi batayi")
    conf = ctx.confidence_for(a.customer_id, *[ln.item_id for ln in a.lines or []])
    p = _add(ctx, "record", "Udhaar", display, conf, record=rec)
    return evidence(
        "propose_udhaar",
        {"proposal_id": p["proposal_id"], "customer_id": cust["id"], "amount": float(amount), "promise_date": rec.get("promise_date")},
    )


class PaymentArgs(BaseModel):
    customer_id: str
    amount: float | None = Field(default=None, gt=0)
    amount_spoken: str | None = Field(default=None, description=_SPOKEN)

    @model_validator(mode="after")
    def _check(self) -> PaymentArgs:
        if self.amount is None and not self.amount_spoken:
            raise ValueError("give amount or amount_spoken")
        return self


async def propose_payment(ctx: MunshiContext, a: PaymentArgs) -> dict[str, Any]:
    c = _customer(ctx, a.customer_id)
    paid = _amount(a.amount, a.amount_spoken, "amount")
    bal = customer_balance(a.customer_id, ctx.records, ctx.prices).balance
    after = money(bal - paid)
    rec = _new_record(ctx, "payment_in", customer_id=c["id"], amount=float(paid))
    lines = [_cname(c), f"Wapas diye: {_rs(paid)}", f"Baqi: {_rs(after)}" if after >= 0 else f"Advance: {_rs(-after)}"]
    p = _add(ctx, "record", "Udhaar wapsi", lines, ctx.confidence_for(a.customer_id), record=rec)
    return evidence("propose_payment", {"proposal_id": p["proposal_id"], "balance_before": float(bal), "balance_after": float(after)})


class LostDemandArgs(BaseModel):
    item_id: str | None = Field(default=None, description="Only if the item is in the catalog.")
    item_text: str = Field(min_length=1, description="What the customer asked for, as said.")
    count: int = Field(default=1, ge=1, le=100, description="How many customers asked.")


async def propose_lost_demand(ctx: MunshiContext, a: LostDemandArgs) -> dict[str, Any]:
    name = _iname(_item(ctx, a.item_id)) if a.item_id else a.item_text
    rec = _new_record(ctx, "lost_demand", lost_item_id=a.item_id, lost_item_text=a.item_text, lost_count=a.count)
    lines = [name, f"{a.count} customer ne maanga"]
    p = _add(ctx, "record", "Nahi tha", lines, ctx.confidence_for(a.item_id), record=rec)
    return evidence("propose_lost_demand", {"proposal_id": p["proposal_id"]})


async def propose_new_customer(ctx: MunshiContext, a: NewCustomer) -> dict[str, Any]:
    cust = _make_customer(ctx, a)
    p = _add(ctx, "customer", "Naya customer", [cust["name"]] + ([cust["phone"]] if cust["phone"] else []), 1.0, customer=cust)
    return evidence("propose_new_customer", {"proposal_id": p["proposal_id"], "customer_id": cust["id"]})


# ======================================================================================
# Terminal tools
# ======================================================================================


class Option(BaseModel):
    label: str
    customer_id: str | None = None
    item_id: str | None = None
    supplier_id: str | None = None


class AskArgs(BaseModel):
    question_roman: str = Field(min_length=1, max_length=200, description="One short question in Roman Urdu.")
    question_urdu: str = Field(min_length=1, max_length=200, description="The same question in Urdu script, for speech.")
    options: list[Option] | None = Field(default=None, max_length=6)


def spoken_text(ctx: MunshiContext, text: str, field_name: str) -> str:
    """Apply the spoken spelling contract (tools/orthography.py). Known Roman-Urdu words are rewritten
    into Urdu script by code; any other non-English Latin word sends the agent back once to fix it."""
    fixed, bad = orthography.enforce(text, ctx.spoken_allow)
    if bad and ctx.spelling_retries == 0:
        ctx.spelling_retries += 1
        raise ToolError(
            f"{field_name}: the voice can only pronounce Urdu from Urdu script. Rewrite these words in Urdu script "
            f"(keep English words and brand names in English letters): {sorted(set(bad))}. Call the same tool again."
        )
    return fixed


async def ask_owner(ctx: MunshiContext, a: AskArgs) -> dict[str, Any]:
    if ctx.followups_used >= ctx.max_followups:
        raise ToolError("question limit reached: propose with the information you have instead (leave unknown optional fields empty)")
    spoken = spoken_text(ctx, a.question_urdu, "question_urdu")
    ctx.terminal = {"type": "question", **a.model_dump(), "question_urdu": spoken}
    return {"status": "question shown to owner; wait for the answer"}


class FinishArgs(BaseModel):
    readback_roman: str = Field(
        min_length=1, max_length=240, description="Short Roman Urdu read-back ending with 'Theek hai?'. Amounts as digits."
    )
    readback_urdu: str = Field(min_length=1, max_length=240, description="Same read-back in Urdu script for speech. Amounts as digits.")


_NUM_IN_TEXT = re.compile(r"\d+(?:[.,]\d+)*")


def _proposal_numbers(ctx: MunshiContext) -> set[Decimal]:
    """Numbers the read-back may use: what the proposals show and what the tools returned this turn
    (e.g. the balance before a payment), with phone numbers accepted as +92XXXXXXXXXX or 03XXXXXXXXX."""
    nums: set[Decimal] = set(ctx.facts)
    for p in ctx.proposals:
        for line in p["display"]["lines_ur"]:
            for m in _NUM_IN_TEXT.findall(line):
                raw = m.replace(",", "")
                nums.add(Decimal(raw))
                if raw.startswith("92") and len(raw) == 12:
                    nums.add(Decimal(raw[2:]))
    return nums


def deterministic_readback_script(ctx: MunshiContext) -> str:
    """Urdu-script read-back built only from the proposals (used if the agent's read-back was wrong twice)."""
    parts = []
    for p in ctx.proposals:
        if p["kind"] == "customer":
            parts.append(f"نیا گاہک {p['customer']['name']}")
            continue
        r = p["record"]
        cust = ctx.customers.get(r.get("customer_id") or "") or next(
            (q["customer"] for q in ctx.proposals if q["kind"] == "customer" and q["customer"]["id"] == r.get("customer_id")), None
        )
        who = _cname(cust) if cust else ""
        amt = f"{_rs(r['amount'])}" if r.get("amount") is not None else ""
        t = r["type"]
        if t == "udhaar":
            line = f"{who} کو {amt} ادھار"
            if r.get("promise_date"):
                d = dates.describe(date.fromisoformat(r["promise_date"]), ctx.today)
                line += f"، {d.weekday_ur_script} {date.fromisoformat(r['promise_date']).day} {dates.MONTH_EN[date.fromisoformat(r['promise_date']).month]}"
        elif t == "payment_in":
            line = f"{who} نے {amt} واپس دیے"
        elif t == "sale":
            line = f"{amt} کی نقد فروخت"
        elif t == "stock_in":
            sup = ctx.suppliers.get(r.get("supplier_id") or "")
            line = "مال آیا" + (f"، {sup['name']}" if sup else "") + (f"، {amt}" if amt else "")
        else:
            item = ctx.items.get(r.get("lost_item_id") or "")
            line = f"{_iname(item) if item else r.get('lost_item_text')} نہیں تھا"
        parts.append(line)
    return "۔ ".join(parts) + "۔ ٹھیک ہے؟"


def deterministic_readback(ctx: MunshiContext) -> str:
    parts = []
    for p in ctx.proposals:
        if p["kind"] == "customer" and len(ctx.proposals) > 1:
            continue
        parts.append(f"{p['display']['title_ur']}: " + ", ".join(p["display"]["lines_ur"]))
    return ". ".join(parts) + ". Theek hai?"


_WEEKDAY_WORDS = {i: {dates.WEEKDAY_UR[i].lower(), dates.WEEKDAYS[i], dates.WEEKDAY_UR_SCRIPT[i]} for i in range(7)}
_WEEKDAY_WORDS[4] |= {"jumme", "jummay", "jumah", "jumay", "جمعے"}
_WEEKDAY_WORDS[5] |= {"haftay", "hafte", "ہفتے"}


def _weekdays_in(text: str) -> set[int]:
    words = {w.strip(" ,.!?;:'\"،۔؟").lower() for w in text.split()}
    return {i for i, names in _WEEKDAY_WORDS.items() if words & names}


def readback_numbers_ok(ctx: MunshiContext, text: str) -> bool:
    """Every number and every weekday in the read-back must be in what the code actually proposed."""
    allowed = _proposal_numbers(ctx)
    for m in _NUM_IN_TEXT.findall(text.translate(_URDU_DIGITS)):
        if Decimal(m.replace(",", "")) not in allowed:
            return False
    promised = {
        date.fromisoformat(p["record"]["promise_date"]).weekday() for p in ctx.proposals if (p.get("record") or {}).get("promise_date")
    }
    # "hafte" also means "week" ("agle hafte"), so Saturday is only enforced when a date was proposed.
    mentioned = _weekdays_in(text) - ({5} if not promised else set())
    return mentioned <= promised


def _dedupe_proposals(ctx: MunshiContext) -> None:
    seen, kept = set(), []
    for p in ctx.proposals:
        body = p.get("record") or p.get("customer") or {}
        key = (
            p["kind"],
            *(
                str(body.get(k))
                for k in ("type", "name", "customer_id", "supplier_id", "amount", "promise_date", "items", "lost_item_text")
            ),
        )
        if key not in seen:
            seen.add(key)
            kept.append(p)
    ctx.proposals[:] = kept


async def finish_turn(ctx: MunshiContext, a: FinishArgs) -> dict[str, Any]:
    if not ctx.proposals:
        raise ToolError("nothing proposed yet: call a propose_* tool first, or ask_owner")
    _dedupe_proposals(ctx)
    if readback_numbers_ok(ctx, a.readback_roman) and readback_numbers_ok(ctx, a.readback_urdu):
        spoken = spoken_text(ctx, a.readback_urdu, "readback_urdu")
        ctx.terminal = {"type": "proposal", "readback_ur": a.readback_roman, "readback_ur_script": spoken}
        return {"status": "shown to owner for confirmation"}
    if ctx.readback_retries == 0:
        ctx.readback_retries += 1
        facts = "; ".join(f"{p['display']['title_ur']}: " + ", ".join(p["display"]["lines_ur"]) for p in ctx.proposals)
        raise ToolError(
            f"read-back numbers do not match what was computed ({facts}). Call ONLY finish_turn again with these numbers; do not propose again."
        )
    # Still wrong: a number that is not in the proposals is never spoken to the owner.
    ctx.terminal = {
        "type": "proposal",
        "readback_ur": deterministic_readback(ctx),
        "readback_ur_script": deterministic_readback_script(ctx),
        "readback_replaced": True,
    }
    return {"status": "shown to owner for confirmation"}


# ======================================================================================
# "Ask your shop" tools: read-only summaries computed from records (no thresholds)
# ======================================================================================


class NoArgs(BaseModel):
    pass


async def stock_status(ctx: MunshiContext, a: NoArgs) -> dict[str, Any]:
    stock = stock_by_item(ctx.records)
    rates, data_days = _sales_rates(ctx)
    rows = []
    for it in ctx.items.values():
        if it.get("is_active") is False:
            continue
        qty = float(stock.get(it["id"], 0))
        rate = rates.get(it["id"], 0.0)
        rows.append(
            {
                "item": _iname(it),
                "item_id": it["id"],
                "stock_qty": qty,
                "avg_daily_units": round(rate, 2),
                "days_of_cover": _cover(qty, rate),
            }
        )
    out_of_stock = [r for r in rows if r["stock_qty"] <= 0]
    # Ranked by how soon each selling item runs out; the agent decides what is worth mentioning.
    running_low = sorted((r for r in rows if r["stock_qty"] > 0 and r["days_of_cover"] is not None), key=lambda r: r["days_of_cover"])[:5]
    week_ago = ctx.today - timedelta(days=7)
    asked: dict[str, int] = {}
    for r in effective_records(ctx.records):
        if r.get("type") == "lost_demand" and _day(ctx, r["created_at"]) > week_ago:
            lid = r.get("lost_item_id")
            name = _iname(ctx.items[lid]) if lid in ctx.items else (r.get("lost_item_text") or "?")
            asked[name] = asked.get(name, 0) + int(r.get("lost_count") or 1)
    asked_list = [{"item": k, "times_asked_7d": v} for k, v in sorted(asked.items(), key=lambda kv: -kv[1])]
    return evidence(
        "stock_status",
        {"out_of_stock": out_of_stock, "running_low_first": running_low, "asked_but_not_available_7d": asked_list, "data_days": data_days},
        "ok" if data_days >= 7 else "low",
    )


class PeriodArgs(BaseModel):
    period: Literal["today", "yesterday", "this_week", "last_7_days", "this_month"] = "today"


def _period_range(today: date, period: str) -> tuple[date, date]:
    if period == "today":
        return today, today
    if period == "yesterday":
        y = today - timedelta(days=1)
        return y, y
    if period == "this_week":
        return today - timedelta(days=today.weekday()), today
    if period == "last_7_days":
        return today - timedelta(days=6), today
    return today.replace(day=1), today


async def sales_summary(ctx: MunshiContext, a: PeriodArgs) -> dict[str, Any]:
    start, end = _period_range(ctx.today, a.period)
    cash = credit = received = Decimal(0)
    n_sales = 0
    units: dict[str, Decimal] = {}
    for r in effective_records(ctx.records):
        if not start <= _day(ctx, r["created_at"]) <= end:
            continue
        t = r.get("type")
        if t == "sale" and r.get("payment_mode") != "udhaar":
            cash += record_value(r, ctx.prices)
            n_sales += 1
        elif t in ("udhaar", "sale"):
            credit += record_value(r, ctx.prices)
        elif t == "payment_in":
            received += money(r.get("amount") or 0)
        if t in ("sale", "udhaar"):
            for ln in r.get("items") or []:
                units[ln["item_id"]] = units.get(ln["item_id"], Decimal(0)) + Decimal(str(ln["qty"]))
    top = sorted(units.items(), key=lambda kv: -kv[1])[:5]
    return evidence(
        "sales_summary",
        {
            "period": a.period,
            "from": start.isoformat(),
            "to": end.isoformat(),
            "cash_sales_rs": float(cash),
            "cash_sales_count": n_sales,
            "udhaar_given_rs": float(credit),
            "udhaar_received_rs": float(received),
            "total_sales_rs": float(cash + credit),
            "top_items_by_units": [{"item": _iname(ctx.items[k]) if k in ctx.items else k, "units": float(v)} for k, v in top],
        },
    )


async def udhaar_summary(ctx: MunshiContext, a: NoArgs) -> dict[str, Any]:
    rows, total = [], Decimal(0)
    for c in ctx.customers.values():
        bal = customer_balance(c["id"], ctx.records, ctx.prices)
        if bal.balance <= 0:
            continue
        total += bal.balance
        due = bal.oldest_due
        rows.append(
            {
                "customer": _cname(c),
                "customer_id": c["id"],
                "balance_rs": float(bal.balance),
                "oldest_due_date": due.isoformat() if due else None,
                "oldest_due_spoken": dates.describe(due, ctx.today).as_dict()["spoken_roman"] if due else None,
                "days_overdue": (ctx.today - due).days if due and due < ctx.today else 0,
            }
        )
    rows.sort(key=lambda r: (-r["days_overdue"], -r["balance_rs"]))
    return evidence(
        "udhaar_summary",
        {
            "total_outstanding_rs": float(total),
            "customers_with_balance": len(rows),
            "overdue": [r for r in rows if r["days_overdue"] > 0],
            "due_today": [r for r in rows if r["oldest_due_date"] == ctx.today.isoformat()],
            "all": rows,
        },
    )


class AnswerArgs(BaseModel):
    answer_roman: str = Field(min_length=1, max_length=400, description="Short spoken answer in Roman Urdu, most important first.")
    answer_urdu: str = Field(min_length=1, max_length=400, description="The same answer in Urdu script, for speech.")


def _is_fact(ctx: MunshiContext, token: str) -> bool:
    try:
        return Decimal(token.replace(",", "")) in ctx.facts
    except ArithmeticError:
        return False


async def answer_owner(ctx: MunshiContext, a: AnswerArgs) -> dict[str, Any]:
    found = [m for t in (a.answer_roman, a.answer_urdu) for m in _NUM_IN_TEXT.findall(t.translate(_URDU_DIGITS))]
    bad = sorted({m for m in found if not _is_fact(ctx, m)})
    if bad:
        raise ToolError(
            f"these numbers are not in any tool result of this turn: {bad}. Use only numbers exactly as the tools "
            "returned them (look them up first if needed), then call answer_owner again."
        )
    spoken = spoken_text(ctx, a.answer_urdu, "answer_urdu")
    ctx.terminal = {"type": "answer", "answer_ur": a.answer_roman, "answer_ur_script": spoken}
    return {"status": "answer spoken to owner"}


def harvest_numbers(ctx: MunshiContext, obj: Any) -> None:
    """Remember every number a tool returned (plus natural roundings, list lengths and date parts)
    so a spoken answer can be checked: no number reaches the owner unless a tool produced it."""
    if isinstance(obj, bool) or obj is None:
        return
    if isinstance(obj, (int, float, Decimal)):
        d = Decimal(str(obj))
        ctx.facts.update({d, d.quantize(Decimal("1")), d.quantize(Decimal("0.1")), Decimal(int(d))})
        if d != d.to_integral_value():
            ctx.facts.add(Decimal(int(d)) + 1)
    elif isinstance(obj, str):
        # numbers inside text count too: sizes ("190g", "1.5L"), spoken dates ("Jumma 4 December"), ISO dates
        for tok in re.findall(r"\d+(?:\.\d+)?", obj):
            d = Decimal(tok)
            ctx.facts.update({d, Decimal(int(d))})
    elif isinstance(obj, dict):
        for v in obj.values():
            harvest_numbers(ctx, v)
    elif isinstance(obj, (list, tuple)):
        ctx.facts.add(Decimal(len(obj)))
        for v in obj:
            harvest_numbers(ctx, v)


def _harvesting(tool: Tool) -> Tool:
    async def fn(ctx: MunshiContext, a: BaseModel) -> dict[str, Any]:
        out = await tool.fn(ctx, a)
        harvest_numbers(ctx, out.get("data"))
        return out

    return Tool(tool.name, tool.description, tool.args, fn, tool.kind)


# ======================================================================================

READ_TOOLS = [
    Tool(
        "find_customer",
        "Fuzzy-find customers by spoken name (any script). Returns matches with score, nickname, notes, balance. If several match, ask the owner which one.",
        QueryArgs,
        find_customer,
    ),
    Tool(
        "find_item", "Fuzzy-find catalog items by spoken name/alias (any script). Returns price, size and stock.", ItemQueryArgs, find_item
    ),
    Tool("find_supplier", "Fuzzy-find suppliers/distributors by name or company.", QueryArgs, find_supplier),
    Tool("get_stock", "Current stock of an item and days of cover from the shop's recent sales.", ItemIdArgs, get_stock),
    Tool("get_balance", "Udhaar balance of a customer and the oldest unpaid due date.", CustomerIdArgs, get_balance),
    Tool("price_cart", "Price item lines from the catalog. The ONLY source of totals.", PriceCartArgs, price_cart),
    Tool(
        "parse_amount",
        "Convert a spoken amount (Urdu/Roman Urdu/English number words or digits) to a number. Use for every amount said in words.",
        ParseAmountArgs,
        parse_amount,
    ),
    Tool(
        "resolve_date",
        "Turn a spoken day into an ISO date. Give exactly one of weekday, days_from_today, day_of_month (+month), or weeks_ahead.",
        ResolveDateArgs,
        resolve_date,
    ),
    Tool("validate_date", "Check an ISO promise date is not in the past and not too far ahead.", ValidateDateArgs, validate_date),
    Tool("normalize_phone", "Normalize a Pakistani mobile number to +92 format.", PhoneArgs, normalize_phone),
    Tool(
        "stock_status",
        "Whole-shop stock picture: items out of stock, selling items ranked by how soon they run out (days of cover), "
        "and items customers asked for this week that were not available. Use for any question about stock.",
        NoArgs,
        stock_status,
    ),
    Tool(
        "sales_summary",
        "Sales for a period: cash sales, udhaar given, udhaar received, total, top items by units.",
        PeriodArgs,
        sales_summary,
    ),
    Tool(
        "udhaar_summary",
        "All outstanding udhaar: total, who owes how much, who is overdue (most overdue first), who is due today.",
        NoArgs,
        udhaar_summary,
    ),
]
PROPOSE_TOOLS = [
    Tool("propose_sale", "Propose a cash sale: item lines and/or the total the owner said.", SaleArgs, propose_sale, "propose"),
    Tool(
        "propose_stock_in",
        "Propose stock received from a supplier, with quantities and costs if said.",
        StockInArgs,
        propose_stock_in,
        "propose",
    ),
    Tool(
        "propose_udhaar",
        "Propose credit (udhaar) given to a customer: amount or items, and the promise date if said.",
        UdhaarArgs,
        propose_udhaar,
        "propose",
    ),
    Tool("propose_payment", "Propose an udhaar repayment received from a customer.", PaymentArgs, propose_payment, "propose"),
    Tool(
        "propose_lost_demand",
        "Record that customers asked for something that was not available ('nahi tha').",
        LostDemandArgs,
        propose_lost_demand,
        "propose",
    ),
    Tool(
        "propose_new_customer",
        "Propose adding a new customer (name, optional phone/nickname).",
        NewCustomer,
        propose_new_customer,
        "propose",
    ),
]
TERMINAL_TOOLS = [
    Tool("ask_owner", "Ask the owner ONE short follow-up question. Ends your turn.", AskArgs, ask_owner, "terminal"),
    Tool("finish_turn", "After all propose_* calls: give the short read-back. Ends your turn.", FinishArgs, finish_turn, "terminal"),
    Tool(
        "answer_owner",
        "Answer a question about the shop (stock, sales, udhaar, a customer). Every number must come from a tool result "
        "of this turn. Ends your turn.",
        AnswerArgs,
        answer_owner,
        "terminal",
    ),
]


# Not offered to the agent at the counter: the propose tools already parse spoken amounts, resolve days and
# normalise phone numbers, so calling these separately would only add a model round trip.
_INTERNAL = {"parse_amount", "resolve_date", "validate_date", "normalize_phone", "price_cart"}


def munshi_toolset(lean: bool = True) -> ToolSet:
    reads = [t for t in READ_TOOLS if not (lean and t.name in _INTERNAL)]
    return ToolSet([_harvesting(t) for t in reads] + [_harvesting(t) for t in PROPOSE_TOOLS] + TERMINAL_TOOLS)
