package com.dukansaathi.app.data.repository

import com.dukansaathi.app.core.time.AppClock
import com.dukansaathi.app.data.db.AppDatabase
import com.dukansaathi.app.data.db.DistributorEntity
import com.dukansaathi.app.data.db.ShopEntity
import com.dukansaathi.app.data.db.toDomain
import com.dukansaathi.app.domain.model.Customer
import com.dukansaathi.app.domain.model.Product
import com.dukansaathi.app.domain.model.Promise
import com.dukansaathi.app.domain.model.Reminder
import com.dukansaathi.app.domain.model.Txn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** Everything the screens derive their figures from, as one consistent, reactive snapshot. */
data class ShopSnapshot(
    val today: Long,
    val shop: ShopEntity?,
    val products: List<Product>,
    val customers: List<Customer>,
    val txns: List<Txn>,
    val promises: List<Promise>,
    val reminders: List<Reminder>,
    val distributors: List<DistributorEntity>,
)

class SnapshotRepository(private val db: AppDatabase, private val clock: AppClock) {
    private data class Part1(val today: Long, val shop: ShopEntity?, val products: List<Product>, val customers: List<Customer>)
    private data class Part2(val txns: List<Txn>, val promises: List<Promise>, val reminders: List<Reminder>, val distributors: List<DistributorEntity>)

    val snapshot: Flow<ShopSnapshot> = combine(
        combine(clock.todayFlow, db.shopDao().observe(), db.productDao().observeAll(), db.customerDao().observeAll()) { t, s, p, c ->
            Part1(t, s, p.map { it.toDomain() }, c.map { it.toDomain() })
        },
        combine(db.transactionDao().observeAll(), db.promiseDao().observeAll(), db.reminderDao().observeAll(), db.distributorDao().observeAll()) { tx, pr, rm, d ->
            Part2(tx.map { it.toDomain() }, pr.map { it.toDomain() }, rm.map { it.toDomain() }, d)
        },
    ) { a, b -> ShopSnapshot(a.today, a.shop, a.products, a.customers, b.txns, b.promises, b.reminders, b.distributors) }
}
