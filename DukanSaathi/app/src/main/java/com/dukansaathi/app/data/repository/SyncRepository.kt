package com.dukansaathi.app.data.repository

import com.dukansaathi.app.data.db.AppDatabase
import com.dukansaathi.app.data.prefs.AppPreferences
import com.dukansaathi.app.data.remote.DukanApi
import com.dukansaathi.app.data.remote.LineItemDto
import com.dukansaathi.app.data.remote.TransactionBatchDto
import com.dukansaathi.app.data.remote.TransactionDto
import com.dukansaathi.app.data.db.toDomain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

sealed class SyncOutcome {
    data class Success(val uploaded: Int) : SyncOutcome()
    data object NothingToSync : SyncOutcome()
    data object NotConfigured : SyncOutcome()
    data class Failure(val message: String, val retryable: Boolean) : SyncOutcome()
}

/** Offline-first upload of entries. Local data is always the source of truth for the shop. */
class SyncRepository(private val db: AppDatabase, private val prefs: AppPreferences, private val api: DukanApi?) {
    val pendingCount: Flow<Int> = db.transactionDao().observeUnsyncedCount()
    val totalCount: Flow<Int> = db.transactionDao().observeCount()
    val pendingTxns: Flow<List<com.dukansaathi.app.domain.model.Txn>> =
        db.transactionDao().observeUnsynced().map { list -> list.map { it.toDomain() } }
    val isConfigured: Boolean get() = api != null

    suspend fun uploadPending(batchSize: Int = 100): SyncOutcome {
        val a = api ?: return SyncOutcome.NotConfigured
        var uploaded = 0
        try {
            while (true) {
                val batch = db.transactionDao().unsynced(batchSize)
                if (batch.isEmpty()) break
                val customers = db.customerDao().getAll().associateBy { it.id }
                val shopId = db.shopDao().get()?.phone ?: "local"
                val dto = TransactionBatchDto(shopId, batch.map { t ->
                    TransactionDto(
                        client_id = t.txn.clientId, type = t.txn.type, customer_id = t.txn.customerId,
                        customer_name = t.txn.customerId?.let { customers[it]?.name }, product_id = t.txn.productId,
                        product_name = t.txn.productName, amount = t.txn.amount, quantity = t.txn.quantity, method = t.txn.method,
                        source = t.txn.source, created_at = t.txn.createdAt, epoch_day = t.txn.epochDay,
                        items = t.items.map { LineItemDto(it.productId, it.name, it.quantity, it.unit, it.unitPrice) },
                    )
                })
                val result = a.uploadTransactions(dto)
                // Rejected entries are marked synced too so one bad record never blocks the queue; reasons are logged.
                val done = result.accepted + result.rejected.map { it.client_id }
                if (done.isEmpty()) break
                db.transactionDao().markSynced(done)
                uploaded += result.accepted.size
                if (batch.size < batchSize) break
            }
            prefs.lastSyncSuccessAt = System.currentTimeMillis()
            prefs.lastSyncError = null
            prefs.syncAttempts = 0
            return if (uploaded == 0) SyncOutcome.NothingToSync else SyncOutcome.Success(uploaded)
        } catch (e: retrofit2.HttpException) {
            val retryable = e.code() >= 500 || e.code() == 429 || e.code() == 408
            prefs.lastSyncError = "HTTP ${e.code()}"
            prefs.syncAttempts = prefs.syncAttempts + 1
            return SyncOutcome.Failure("HTTP ${e.code()}", retryable)
        } catch (e: java.io.IOException) {
            prefs.lastSyncError = e.message ?: "Network"
            prefs.syncAttempts = prefs.syncAttempts + 1
            return SyncOutcome.Failure(e.message ?: "Network", true)
        }
    }
}
