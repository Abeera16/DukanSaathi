package com.dukansaathi.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ShopEntity::class, CustomerEntity::class, DistributorEntity::class, ProductEntity::class,
        TransactionEntity::class, TransactionItemEntity::class, PromiseEntity::class, ReminderEntity::class,
        RecommendationEntity::class, InsightEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun shopDao(): ShopDao
    abstract fun customerDao(): CustomerDao
    abstract fun distributorDao(): DistributorDao
    abstract fun productDao(): ProductDao
    abstract fun transactionDao(): TransactionDao
    abstract fun promiseDao(): PromiseDao
    abstract fun reminderDao(): ReminderDao
    abstract fun recommendationDao(): RecommendationDao
    abstract fun insightDao(): InsightDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "dukansaathi.db").build()
    }
}
