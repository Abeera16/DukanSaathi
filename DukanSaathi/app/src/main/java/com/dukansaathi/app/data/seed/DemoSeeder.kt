package com.dukansaathi.app.data.seed

import androidx.room.withTransaction
import com.dukansaathi.app.core.time.AppClock
import com.dukansaathi.app.data.db.AppDatabase
import com.dukansaathi.app.data.db.CustomerEntity
import com.dukansaathi.app.data.db.DistributorEntity
import com.dukansaathi.app.data.db.ProductEntity
import com.dukansaathi.app.data.db.PromiseEntity
import com.dukansaathi.app.data.db.ReminderEntity
import com.dukansaathi.app.data.db.ShopEntity
import com.dukansaathi.app.data.db.TransactionEntity
import com.dukansaathi.app.data.db.TransactionItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.random.Random

/**
 * Loads the sample shop from the approved mockups (DukanSaathi, Samanabad) with three weeks of
 * realistic history, so every screen, agent and notification can be demonstrated offline.
 */
class DemoSeeder(private val db: AppDatabase, private val clock: AppClock) {

    suspend fun seed() {
        withContext(Dispatchers.IO) { db.clearAllTables() }
        db.withTransaction { insertAll() }
    }

    private suspend fun insertAll() {
        val today = clock.todayEpochDay()
        val dayMs = 86_400_000L
        val baseMs = clock.nowMillis() - (clock.nowMillis() % dayMs)
        fun at(daysAgo: Int, hour: Int, min: Int = 0) = baseMs - daysAgo * dayMs + (hour * 60L + min) * 60_000L - 5 * 3_600_000L

        db.shopDao().upsert(ShopEntity(name = "DukanSaathi", area = "Samanabad, Lahore", ownerName = "Rashid Mehmood", phone = "03004152852", openMinutes = 8 * 60, closeMinutes = 23 * 60, onboardingDone = true))

        val haji = db.distributorDao().insert(DistributorEntity(name = "Haji Traders", phone = "03004123456", supplies = "Dalda, Olpers, Tapal", deliveryDays = "1,3,6", leadDays = 1))
        val waseem = db.distributorDao().insert(DistributorEntity(name = "Waseem Distributors", phone = "03214567890", supplies = "Nestlé, Shan", deliveryDays = "2,5", leadDays = 2))

        data class P(val name: String, val aliases: String, val cat: String, val unit: String, val price: Long, val qty: Double, val dist: Long?, val perDay: Double)
        val ps = listOf(
            P("Olpers Milk 1L", "olpers,doodh,milk,اولپرز,دودھ", "Doodh", "pc", 370, 4.0, haji, 5.4),
            P("Dalda Cooking Oil 1L", "dalda,ghee,tail,ڈالڈا", "Ghee & tail", "bottle", 590, 7.0, haji, 3.7),
            P("Shan Biryani Masala", "shan,biryani masala,masala,شان", "Masala", "pc", 140, 0.0, waseem, 0.6),
            P("Chakki Atta 10 kg", "atta,aata,flour,آٹا", "Atta & chawal", "bori", 1150, 6.0, haji, 1.4),
            P("Cheeni (khuli)", "cheeni,sugar,چینی", "Atta & chawal", "kg", 160, 38.0, null, 6.0),
            P("Tapal Danedar 190g", "tapal,tapal danedar,chai,danedar,ٹپال,چائے", "Chai", "pack", 470, 18.0, haji, 2.0),
            P("Peek Freans Sooper", "sooper,biscuit,بسکٹ", "Biscuit", "pack", 55, 40.0, null, 4.0),
            P("Surf Excel 500g", "surf,surf excel", "Safai", "pack", 420, 12.0, null, 0.8),
            P("National Namak 800g", "namak,salt,نمک", "Masala", "pc", 70, 22.0, null, 1.0),
            P("Lux Soap", "lux,sabun,soap,صابن", "Safai", "pc", 145, 15.0, null, 0.9),
            P("Basmati Chawal", "chawal,rice,basmati,چاول", "Atta & chawal", "kg", 390, 14.0, null, 1.2),
            P("Daal Chana", "daal,chana,daal chana,دال", "Daal", "kg", 250, 9.0, null, 0.8),
        )
        val productIds = ps.map { p ->
            db.productDao().insert(ProductEntity(name = p.name, aliases = p.aliases, category = p.cat, unit = p.unit, price = p.price, costPrice = Math.round(p.price * 0.93), quantity = p.qty, distributorId = p.dist))
        }

        data class C(val name: String, val loc: String, val phone: String, val aliases: String)
        val cs = listOf(
            C("Imran Butt", "Rehmanpura", "03217123414", "عمران"),
            C("Bilal Ahmed", "Gali 4", "03014562727", "بلال"),
            C("Bilal Hussain", "Masjid wali gali", "03334561111", "بلال"),
            C("Aslam Sahib", "Main bazaar", "03004561212", "اسلم"),
            C("Nasreen Bibi", "Gali 7", "03124563131", "نسرین"),
            C("Tariq Mehmood", "Gali 2", "03224564141", "طارق"),
            C("Zubaida Khala", "Gali 4", "03034565151", "زبیدہ"),
            C("Shazia Parveen", "Gali 9", "03454566161", "شازیہ"),
            C("Kashif Qureshi", "Rehmanpura", "03114567171", "کاشف"),
        )
        val cid = cs.map { c -> db.customerDao().insert(CustomerEntity(name = c.name, locality = c.loc, phone = c.phone, aliases = c.aliases, createdAt = at(40, 10))) }

        suspend fun txn(type: String, daysAgo: Int, hour: Int, amount: Long, customer: Long? = null, items: List<Triple<Int, Double, Long>> = emptyList(),
                        productId: Long? = null, productName: String? = null, qty: Double = 0.0, method: String? = null, source: String = "DEMO") {
            val id = db.transactionDao().insert(TransactionEntity(type = type, customerId = customer, productId = productId, productName = productName, amount = amount, quantity = qty, method = method, source = source, createdAt = at(daysAgo, hour, Random.nextInt(0, 59)), epochDay = today - daysAgo, synced = daysAgo > 0, clientId = UUID.randomUUID().toString()))
            if (items.isNotEmpty()) db.transactionDao().insertItems(items.map { (pi, q, price) -> TransactionItemEntity(transactionId = id, productId = productIds[pi], name = ps[pi].name, quantity = q, unit = ps[pi].unit, unitPrice = price) })
        }

        // three weeks of cash sales, shaped like the dashboard (Friday peak)
        val rnd = Random(7)
        for (d in 20 downTo 0) {
            val weekday = java.time.LocalDate.ofEpochDay(today - d).dayOfWeek.value
            val boost = if (weekday == 5) 1.35 else 1.0
            ps.forEachIndexed { i, p ->
                var q = (p.perDay * boost * (0.75 + rnd.nextDouble() * 0.5))
                if (i == 1) q = listOf(3.0, 4.0, 3.0, 4.0, 3.0, 6.0, 3.0)[d % 7]
                q = kotlin.math.round(q)
                if (q > 0) txn("SALE", d, 9 + rnd.nextInt(11), Math.round(q * p.price), items = listOf(Triple(i, q, p.price)), method = "CASH")
            }
            // bulk "amount only" sales so totals look like a real shop
            if (d > 0) txn("SALE", d, 19, 6_500L + rnd.nextLong(0, 6_000), method = "CASH")
        }
        txn("SALE", 0, 12, 7_900, method = "CASH")

        // khata
        txn("CREDIT", 27, 11, 4_100, cid[0])
        txn("PAYMENT", 23, 18, 2_000, cid[0], method = "CASH")
        txn("CREDIT", 21, 10, 3_250, cid[0], items = listOf(Triple(10, 5.0, 390), Triple(4, 5.0, 160), Triple(11, 2.0, 250)).map { Triple(it.first, it.second, it.third) })
        txn("CREDIT", 14, 11, 1_850, cid[0], items = listOf(Triple(3, 1.0, 1150), Triple(1, 1.0, 590), Triple(6, 2.0, 55)))
        db.promiseDao().insert(PromiseEntity(customerId = cid[0], dueEpochDay = today - 8, createdEpochDay = today - 12, note = "Hafte tak de dunga"))
        db.reminderDao().insert(ReminderEntity(customerId = cid[0], epochDay = today - 6, createdAt = at(6, 20)))

        txn("CREDIT", 12, 9, 1_320, cid[1])
        txn("PAYMENT", 10, 19, 1_500, cid[1], method = "CASH")
        txn("CREDIT", 9, 10, 3_880, cid[1])
        txn("CREDIT", 3, 11, 1_150, cid[1], items = listOf(Triple(3, 1.0, 1150)))
        db.promiseDao().insert(PromiseEntity(customerId = cid[1], dueEpochDay = today - 3, createdEpochDay = today - 9))

        txn("CREDIT", 9, 12, 3_400, cid[3])
        txn("CREDIT", 6, 17, 2_300, cid[4])
        db.promiseDao().insert(PromiseEntity(customerId = cid[4], dueEpochDay = today, createdEpochDay = today - 6, note = "Hafte ko de dungi"))
        txn("CREDIT", 4, 13, 2_980, cid[5]); db.promiseDao().insert(PromiseEntity(customerId = cid[5], dueEpochDay = today + 7, createdEpochDay = today - 4))
        txn("CREDIT", 3, 16, 1_870, cid[6]); db.promiseDao().insert(PromiseEntity(customerId = cid[6], dueEpochDay = today + 4, createdEpochDay = today - 3))
        txn("CREDIT", 5, 15, 2_150, cid[7]); txn("PAYMENT", 0, 17, 1_000, cid[7], method = "CASH")
        db.promiseDao().insert(PromiseEntity(customerId = cid[7], dueEpochDay = today + 4, createdEpochDay = today - 2))
        txn("CREDIT", 1, 18, 650, cid[8])

        // stock received
        txn("STOCK_IN", 10, 10, 0, productId = productIds[1], productName = ps[1].name, qty = 24.0)
        txn("STOCK_IN", 0, 16, 0, productId = productIds[0], productName = ps[0].name, qty = 24.0)

        // lost demand
        listOf(6, 5, 3, 1, 0).forEach { d -> txn("LOST_DEMAND", d, 15, 0, productName = "Nestlé Everyday 220g", qty = 1.0) }
        listOf(3, 2, 1).forEach { d -> txn("LOST_DEMAND", d, 12, 0, productId = productIds[2], productName = ps[2].name, qty = 1.0) }
        txn("LOST_DEMAND", 3, 14, 0, productName = "Lipton Yellow Label 95g", qty = 2.0)
    }
}
