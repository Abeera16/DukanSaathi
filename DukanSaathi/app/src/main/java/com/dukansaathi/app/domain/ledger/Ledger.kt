package com.dukansaathi.app.domain.ledger

import com.dukansaathi.app.domain.model.Promise
import com.dukansaathi.app.domain.model.PromiseStatus
import com.dukansaathi.app.domain.model.StockStatus
import com.dukansaathi.app.domain.model.Txn
import com.dukansaathi.app.domain.model.TxnType

/** Khata and stock arithmetic. All functions are pure so they can be unit-tested. */
object Ledger {

    /** Outstanding udhaar = credit given − payments received. */
    fun balance(txns: List<Txn>): Long =
        txns.sumOf {
            when (it.type) {
                TxnType.CREDIT -> it.amount
                TxnType.PAYMENT -> -it.amount
                else -> 0L
            }
        }

    /**
     * Epoch day of the oldest credit that is still (partly) unpaid, applying
     * payments first-in-first-out. Null when the customer owes nothing.
     */
    fun oldestUnpaidDay(txns: List<Txn>): Long? {
        val credits = txns.filter { it.type == TxnType.CREDIT }.sortedBy { it.createdAt.takeIf { c -> c > 0 } ?: it.epochDay }
        var paid = txns.filter { it.type == TxnType.PAYMENT }.sumOf { it.amount }
        for (c in credits) {
            if (paid >= c.amount) paid -= c.amount
            else return c.epochDay
        }
        return null
    }

    fun daysOutstanding(txns: List<Txn>, today: Long): Int? = oldestUnpaidDay(txns)?.let { (today - it).toInt() }

    fun lastPayment(txns: List<Txn>): Txn? = txns.filter { it.type == TxnType.PAYMENT }.maxByOrNull { it.createdAt.takeIf { c -> c > 0 } ?: it.epochDay }

    /** The promise that currently matters for a customer: newest open one. */
    fun activePromise(promises: List<Promise>): Promise? =
        promises.filter { it.status == PromiseStatus.OPEN }.maxByOrNull { it.createdEpochDay }

    fun isPromiseBroken(p: Promise, today: Long): Boolean = p.status == PromiseStatus.OPEN && p.dueEpochDay < today

    /** Urgency used to sort the Khata: lower = more urgent. */
    fun urgencyRank(balance: Long, promise: Promise?, daysOutstanding: Int?, today: Long): Int = when {
        balance <= 0 -> 9
        promise != null && isPromiseBroken(promise, today) -> 0
        (daysOutstanding ?: 0) > 7 && promise == null -> 1
        promise != null && promise.dueEpochDay == today -> 2
        else -> 3
    }

    /** Quantity sold per day of a product (sale + credit line items) over the window. */
    fun dailySales(productId: Long, txns: List<Txn>, today: Long, days: Int = 7): List<Pair<Long, Double>> {
        val start = today - days + 1
        val sold = HashMap<Long, Double>()
        txns.filter { (it.type == TxnType.SALE || it.type == TxnType.CREDIT) && it.epochDay in start..today }
            .forEach { t -> t.items.filter { it.productId == productId }.forEach { sold[t.epochDay] = (sold[t.epochDay] ?: 0.0) + it.quantity } }
        return (start..today).map { it to (sold[it] ?: 0.0) }
    }

    fun averageDailySales(productId: Long, txns: List<Txn>, today: Long, days: Int = 7): Double =
        dailySales(productId, txns, today, days).sumOf { it.second } / days

    /** Days of cover; null when the product has not sold in the window. */
    fun daysOfCover(quantity: Double, avgDaily: Double): Double? = if (avgDaily <= 0.0) null else quantity / avgDaily

    fun stockStatus(quantity: Double, cover: Double?): StockStatus = when {
        quantity <= 0.0 -> StockStatus.OUT
        cover == null -> StockStatus.OK
        cover <= 2.0 -> StockStatus.CRITICAL
        cover <= 6.0 -> StockStatus.LOW
        else -> StockStatus.OK
    }

    /** Today's sales: cash sales + credit sales (as shown on Home and Dashboard). */
    fun salesOnDay(txns: List<Txn>, day: Long): Long =
        txns.filter { it.epochDay == day && (it.type == TxnType.SALE || it.type == TxnType.CREDIT) }.sumOf { it.amount }

    fun collectedOnDay(txns: List<Txn>, day: Long): Long =
        txns.filter { it.epochDay == day && it.type == TxnType.PAYMENT }.sumOf { it.amount }

    /** Percentage change vs. the same weekday last week; null when there is no baseline. */
    fun weekOnWeekChange(txns: List<Txn>, today: Long): Int? {
        val base = salesOnDay(txns, today - 7)
        if (base <= 0) return null
        return Math.round((salesOnDay(txns, today) - base) * 100.0 / base).toInt()
    }
}
