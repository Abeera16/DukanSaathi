package com.dukansaathi.app.data.repository

import androidx.room.withTransaction
import com.dukansaathi.app.core.time.AppClock
import com.dukansaathi.app.data.db.AppDatabase
import com.dukansaathi.app.data.db.CustomerEntity
import com.dukansaathi.app.data.db.ProductEntity
import com.dukansaathi.app.data.db.PromiseEntity
import com.dukansaathi.app.data.db.TransactionEntity
import com.dukansaathi.app.data.db.TransactionItemEntity
import com.dukansaathi.app.data.db.toDomain
import com.dukansaathi.app.domain.ledger.Ledger
import com.dukansaathi.app.domain.model.EntrySource
import com.dukansaathi.app.domain.model.LineItem
import com.dukansaathi.app.domain.model.PayMethod
import com.dukansaathi.app.domain.model.PromiseStatus
import com.dukansaathi.app.domain.model.TxnType
import java.util.UUID

/** A confirmed entry, from voice or the manual form. */
data class EntryRequest(
    val type: TxnType,
    val amount: Long = 0,
    val customerId: Long? = null,
    val newCustomerName: String? = null,
    val items: List<LineItem> = emptyList(),
    val productId: Long? = null,
    val productName: String? = null,
    val quantity: Double = 0.0,
    val method: PayMethod? = null,
    val source: EntrySource = EntrySource.MANUAL,
    val promiseEpochDay: Long? = null,
    val distributorId: Long? = null,
    val note: String? = null,
)

/**
 * Writes transactions and their side effects (stock movement, promises) atomically,
 * and supports the 10-second "Wapas" undo.
 */
class EntryRepository(
    private val db: AppDatabase,
    private val clock: AppClock,
    private val onChange: () -> Unit,
) {
    suspend fun record(req: EntryRequest): Long {
        val id = db.withTransaction {
            val now = clock.nowMillis()
            val today = clock.todayEpochDay()
            val customerId = req.customerId ?: req.newCustomerName?.takeIf { it.isNotBlank() }?.let {
                db.customerDao().insert(CustomerEntity(name = it.trim(), createdAt = now))
            }
            var productId = req.productId
            if ((req.type == TxnType.STOCK_IN || req.type == TxnType.STOCK_ADJUST) && productId == null && !req.productName.isNullOrBlank()) {
                productId = db.productDao().findByName(req.productName.trim())?.id
                    ?: db.productDao().insert(ProductEntity(name = req.productName.trim(), distributorId = req.distributorId, quantity = 0.0))
            }
            if (req.type == TxnType.LOST_DEMAND && productId == null && !req.productName.isNullOrBlank()) {
                productId = db.productDao().findByName(req.productName.trim())?.id
            }
            val amount = if (req.items.isNotEmpty() && req.amount <= 0) req.items.sumOf { it.total } else req.amount
            val txnId = db.transactionDao().insert(
                TransactionEntity(
                    type = req.type.name, customerId = customerId, productId = productId, productName = req.productName?.trim(),
                    amount = amount, quantity = req.quantity, method = req.method?.name, source = req.source.name,
                    note = req.note, createdAt = now, epochDay = today, clientId = UUID.randomUUID().toString(),
                )
            )
            if (req.items.isNotEmpty()) {
                db.transactionDao().insertItems(req.items.map {
                    TransactionItemEntity(transactionId = txnId, productId = it.productId, name = it.name, quantity = it.quantity, unit = it.unit, unitPrice = it.unitPrice)
                })
            }
            // stock effects
            when (req.type) {
                TxnType.SALE, TxnType.CREDIT -> req.items.forEach { li -> li.productId?.let { db.productDao().adjustQuantity(it, -li.quantity, now) } }
                TxnType.STOCK_IN -> productId?.let { db.productDao().adjustQuantity(it, req.quantity, now) }
                TxnType.STOCK_ADJUST -> productId?.let { db.productDao().adjustQuantity(it, req.quantity, now) }
                else -> Unit
            }
            // promises
            if (customerId != null && req.promiseEpochDay != null) {
                db.promiseDao().closeOpen(customerId, PromiseStatus.KEPT.name)
                db.promiseDao().insert(PromiseEntity(customerId = customerId, dueEpochDay = req.promiseEpochDay, createdEpochDay = today))
            }
            if (req.type == TxnType.PAYMENT && customerId != null && req.promiseEpochDay == null) {
                val txns = db.transactionDao().getAll().map { it.toDomain() }.filter { it.customerId == customerId }
                if (Ledger.balance(txns) <= 0) db.promiseDao().closeOpen(customerId, PromiseStatus.KEPT.name)
            }
            txnId
        }
        onChange()
        return id
    }

    /** Reverses an entry and its stock effect ("Wapas"). */
    suspend fun undo(txnId: Long) {
        db.withTransaction {
            val t = db.transactionDao().get(txnId) ?: return@withTransaction
            val now = clock.nowMillis()
            when (TxnType.valueOf(t.txn.type)) {
                TxnType.SALE, TxnType.CREDIT -> t.items.forEach { li -> li.productId?.let { db.productDao().adjustQuantity(it, li.quantity, now) } }
                TxnType.STOCK_IN, TxnType.STOCK_ADJUST -> t.txn.productId?.let { db.productDao().adjustQuantity(it, -t.txn.quantity, now) }
                else -> Unit
            }
            db.transactionDao().delete(txnId)
        }
        onChange()
    }

    suspend fun addPromise(customerId: Long, dueEpochDay: Long, note: String?) {
        db.promiseDao().closeOpen(customerId, PromiseStatus.KEPT.name)
        db.promiseDao().insert(PromiseEntity(customerId = customerId, dueEpochDay = dueEpochDay, createdEpochDay = clock.todayEpochDay(), note = note))
        onChange()
    }

    suspend fun addCustomer(name: String, locality: String, phone: String): Long =
        db.customerDao().insert(CustomerEntity(name = name.trim(), locality = locality.trim(), phone = phone.trim(), createdAt = clock.nowMillis()))

    suspend fun updateCustomer(c: CustomerEntity) = db.customerDao().update(c)
}
