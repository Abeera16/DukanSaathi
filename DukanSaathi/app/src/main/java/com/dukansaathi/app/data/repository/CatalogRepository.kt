package com.dukansaathi.app.data.repository

import androidx.room.withTransaction
import com.dukansaathi.app.core.time.AppClock
import com.dukansaathi.app.data.db.AppDatabase
import com.dukansaathi.app.data.db.ProductEntity
import com.dukansaathi.app.data.db.TransactionEntity
import com.dukansaathi.app.domain.model.TxnType
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** Products and manual stock adjustments. */
class CatalogRepository(private val db: AppDatabase, private val clock: AppClock, private val onChange: () -> Unit) {
    fun observeProduct(id: Long): Flow<ProductEntity?> = db.productDao().observe(id)
    suspend fun getProduct(id: Long): ProductEntity? = db.productDao().get(id)

    suspend fun addProduct(p: ProductEntity): Long = db.productDao().insert(p)

    /**
     * Sets quantity and prices from the Edit-stock screen. The quantity change is also written as a
     * STOCK_ADJUST transaction so the history and the backend stay consistent.
     */
    suspend fun saveEdit(id: Long, newQty: Double, price: Long, costPrice: Long) {
        db.withTransaction {
            val p = db.productDao().get(id) ?: return@withTransaction
            val delta = newQty - p.quantity
            db.productDao().update(p.copy(quantity = newQty, price = price, costPrice = costPrice, updatedAt = System.currentTimeMillis()))
            if (delta != 0.0) {
                db.transactionDao().insert(
                    TransactionEntity(
                        type = TxnType.STOCK_ADJUST.name, productId = id, productName = p.name, quantity = delta,
                        createdAt = clock.nowMillis(), epochDay = clock.todayEpochDay(), clientId = UUID.randomUUID().toString(),
                    )
                )
            }
        }
        onChange()
    }

    suspend fun restore(p: ProductEntity) {
        db.productDao().update(p)
        onChange()
    }
}
