package com.dukansaathi.app.domain

import com.dukansaathi.app.domain.ledger.Ledger
import com.dukansaathi.app.domain.model.StockStatus
import com.dukansaathi.app.domain.model.Txn
import com.dukansaathi.app.domain.model.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LedgerTest {
    private fun t(id: Long, type: TxnType, amount: Long, day: Long) = Txn(id, type, amount, day, customerId = 1)

    @Test fun balanceIsCreditMinusPayments() {
        val txns = listOf(t(1, TxnType.CREDIT, 5000, 10), t(2, TxnType.CREDIT, 2200, 12), t(3, TxnType.PAYMENT, 1000, 13))
        assertEquals(6200L, Ledger.balance(txns))
    }

    @Test fun salesDoNotAffectBalance() {
        assertEquals(0L, Ledger.balance(listOf(t(1, TxnType.SALE, 900, 10))))
    }

    @Test fun oldestUnpaidAppliesPaymentsFifo() {
        val txns = listOf(t(1, TxnType.CREDIT, 1000, 5), t(2, TxnType.CREDIT, 2000, 8), t(3, TxnType.PAYMENT, 1000, 9))
        assertEquals(8L, Ledger.oldestUnpaidDay(txns))
        assertEquals(7, Ledger.daysOutstanding(txns, 15))
    }

    @Test fun fullyPaidHasNoOldestDay() {
        val txns = listOf(t(1, TxnType.CREDIT, 1000, 5), t(2, TxnType.PAYMENT, 1000, 6))
        assertNull(Ledger.oldestUnpaidDay(txns))
    }

    @Test fun daysOfCover() {
        assertEquals(4.0, Ledger.daysOfCover(20.0, 5.0)!!, 0.001)
        assertNull(Ledger.daysOfCover(20.0, 0.0))
    }

    @Test fun stockStatusThresholds() {
        assertEquals(StockStatus.OUT, Ledger.stockStatus(0.0, null))
        assertEquals(StockStatus.CRITICAL, Ledger.stockStatus(5.0, 1.5))
        assertEquals(StockStatus.LOW, Ledger.stockStatus(5.0, 4.0))
        assertEquals(StockStatus.OK, Ledger.stockStatus(50.0, 10.0))
    }

    @Test fun salesOnDayIncludesCreditSales() {
        val txns = listOf(t(1, TxnType.SALE, 500, 20), t(2, TxnType.CREDIT, 300, 20), t(3, TxnType.PAYMENT, 100, 20), t(4, TxnType.SALE, 900, 19))
        assertEquals(800L, Ledger.salesOnDay(txns, 20))
    }
}
