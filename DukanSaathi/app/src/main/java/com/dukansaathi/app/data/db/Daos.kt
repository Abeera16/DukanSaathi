package com.dukansaathi.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class TransactionWithItems(
    @androidx.room.Embedded val txn: TransactionEntity,
    @androidx.room.Relation(parentColumn = "id", entityColumn = "transactionId")
    val items: List<TransactionItemEntity>,
)

@Dao
interface ShopDao {
    @Query("SELECT * FROM shop WHERE id = 1")
    fun observe(): Flow<ShopEntity?>

    @Query("SELECT * FROM shop WHERE id = 1")
    suspend fun get(): ShopEntity?

    @Upsert
    suspend fun upsert(shop: ShopEntity)
}

@Dao
interface CustomerDao {
    @Query("SELECT * FROM customers WHERE archived = 0 ORDER BY name")
    fun observeAll(): Flow<List<CustomerEntity>>

    @Query("SELECT * FROM customers WHERE archived = 0 ORDER BY name")
    suspend fun getAll(): List<CustomerEntity>

    @Query("SELECT * FROM customers WHERE id = :id")
    fun observe(id: Long): Flow<CustomerEntity?>

    @Query("SELECT * FROM customers WHERE id = :id")
    suspend fun get(id: Long): CustomerEntity?

    @Insert
    suspend fun insert(c: CustomerEntity): Long

    @Update
    suspend fun update(c: CustomerEntity)
}

@Dao
interface DistributorDao {
    @Query("SELECT * FROM distributors ORDER BY name")
    fun observeAll(): Flow<List<DistributorEntity>>

    @Query("SELECT * FROM distributors ORDER BY name")
    suspend fun getAll(): List<DistributorEntity>

    @Insert
    suspend fun insert(d: DistributorEntity): Long

    @Update
    suspend fun update(d: DistributorEntity)

    @Delete
    suspend fun delete(d: DistributorEntity)
}

@Dao
interface ProductDao {
    @Query("SELECT * FROM products ORDER BY name")
    fun observeAll(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products ORDER BY name")
    suspend fun getAll(): List<ProductEntity>

    @Query("SELECT * FROM products WHERE id = :id")
    fun observe(id: Long): Flow<ProductEntity?>

    @Query("SELECT * FROM products WHERE id = :id")
    suspend fun get(id: Long): ProductEntity?

    @Query("SELECT * FROM products WHERE lower(name) = lower(:name) LIMIT 1")
    suspend fun findByName(name: String): ProductEntity?

    @Insert
    suspend fun insert(p: ProductEntity): Long

    @Insert
    suspend fun insertAll(p: List<ProductEntity>)

    @Update
    suspend fun update(p: ProductEntity)

    @Query("UPDATE products SET quantity = quantity + :delta, updatedAt = :now WHERE id = :id")
    suspend fun adjustQuantity(id: Long, delta: Double, now: Long)

    @Query("SELECT COUNT(*) FROM products")
    suspend fun count(): Int
}

@Dao
interface TransactionDao {
    @Transaction
    @Query("SELECT * FROM transactions ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TransactionWithItems>>

    @Transaction
    @Query("SELECT * FROM transactions WHERE epochDay >= :fromDay ORDER BY createdAt DESC")
    fun observeSince(fromDay: Long): Flow<List<TransactionWithItems>>

    @Transaction
    @Query("SELECT * FROM transactions WHERE epochDay >= :fromDay")
    suspend fun getSince(fromDay: Long): List<TransactionWithItems>

    @Transaction
    @Query("SELECT * FROM transactions")
    suspend fun getAll(): List<TransactionWithItems>

    @Transaction
    @Query("SELECT * FROM transactions WHERE customerId = :customerId ORDER BY createdAt DESC")
    fun observeForCustomer(customerId: Long): Flow<List<TransactionWithItems>>

    @Transaction
    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun get(id: Long): TransactionWithItems?

    @Transaction
    @Query("SELECT * FROM transactions WHERE synced = 0 ORDER BY createdAt LIMIT :limit")
    suspend fun unsynced(limit: Int): List<TransactionWithItems>

    @Query("SELECT COUNT(*) FROM transactions WHERE synced = 0")
    fun observeUnsyncedCount(): Flow<Int>

    @Transaction
    @Query("SELECT * FROM transactions WHERE synced = 0 ORDER BY createdAt DESC LIMIT 50")
    fun observeUnsynced(): Flow<List<TransactionWithItems>>

    @Query("SELECT COUNT(*) FROM transactions")
    fun observeCount(): Flow<Int>

    @Query("UPDATE transactions SET synced = 1 WHERE clientId IN (:clientIds)")
    suspend fun markSynced(clientIds: List<String>)

    @Insert
    suspend fun insert(t: TransactionEntity): Long

    @Insert
    suspend fun insertItems(items: List<TransactionItemEntity>)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface PromiseDao {
    @Query("SELECT * FROM promises ORDER BY dueEpochDay")
    fun observeAll(): Flow<List<PromiseEntity>>

    @Query("SELECT * FROM promises")
    suspend fun getAll(): List<PromiseEntity>

    @Query("SELECT * FROM promises WHERE status = 'OPEN' AND dueEpochDay = :day")
    suspend fun dueOn(day: Long): List<PromiseEntity>

    @Insert
    suspend fun insert(p: PromiseEntity): Long

    @Query("UPDATE promises SET status = :status WHERE customerId = :customerId AND status = 'OPEN'")
    suspend fun closeOpen(customerId: Long, status: String)
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders")
    suspend fun getAll(): List<ReminderEntity>

    @Insert
    suspend fun insert(r: ReminderEntity): Long
}

@Dao
interface RecommendationDao {
    @Query("SELECT * FROM recommendations WHERE createdEpochDay = :day ORDER BY priority, amount DESC")
    fun observeForDay(day: Long): Flow<List<RecommendationEntity>>

    @Query("SELECT * FROM recommendations WHERE id = :id")
    fun observe(id: Long): Flow<RecommendationEntity?>

    @Query("SELECT * FROM recommendations WHERE id = :id")
    suspend fun get(id: Long): RecommendationEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(list: List<RecommendationEntity>): List<Long>

    @Query("DELETE FROM recommendations WHERE createdEpochDay = :day AND status = 'PENDING'")
    suspend fun clearPending(day: Long)

    @Query("UPDATE recommendations SET status = :status, declineReason = :reason, decidedAt = :at WHERE id = :id")
    suspend fun decide(id: Long, status: String, reason: String?, at: Long?)
}

@Dao
interface InsightDao {
    @Query("SELECT * FROM insights ORDER BY id")
    fun observeAll(): Flow<List<InsightEntity>>

    @Query("DELETE FROM insights")
    suspend fun clear()

    @Insert
    suspend fun insertAll(list: List<InsightEntity>)
}
