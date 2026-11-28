package com.dukansaathi.app.data.repository

import android.content.Context
import com.dukansaathi.app.data.db.AppDatabase
import com.dukansaathi.app.data.db.DistributorEntity
import com.dukansaathi.app.data.db.ProductEntity
import com.dukansaathi.app.data.db.ShopEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class StarterItem(val name: String, val category: String, val unit: String, val price: Long, val aliases: String = "", val qty: Double = 0.0)

/** Shop profile, distributors and the starter catalog. */
class ShopRepository(private val context: Context, private val db: AppDatabase) {
    val shop: Flow<ShopEntity?> = db.shopDao().observe()
    val distributors: Flow<List<DistributorEntity>> = db.distributorDao().observeAll()

    suspend fun getShop(): ShopEntity? = db.shopDao().get()
    suspend fun saveShop(shop: ShopEntity) = db.shopDao().upsert(shop)

    suspend fun addDistributor(d: DistributorEntity): Long = db.distributorDao().insert(d)
    suspend fun updateDistributor(d: DistributorEntity) = db.distributorDao().update(d)
    suspend fun deleteDistributor(d: DistributorEntity) = db.distributorDao().delete(d)

    suspend fun loadStarterCatalog(): List<StarterItem> = withContext(Dispatchers.IO) {
        val text = context.assets.open("starter_catalog.json").bufferedReader().use { it.readText() }
        Json { ignoreUnknownKeys = true }.decodeFromString(ListSerializer(StarterItem.serializer()), text)
    }

    /** Saves only the items the shopkeeper kept ticked, with any corrected prices. */
    suspend fun importCatalog(items: List<StarterItem>) {
        if (db.productDao().count() > 0) return
        db.productDao().insertAll(items.map {
            ProductEntity(name = it.name, aliases = it.aliases, category = it.category, unit = it.unit, price = it.price, costPrice = Math.round(it.price * 0.92), quantity = it.qty)
        })
    }
}
