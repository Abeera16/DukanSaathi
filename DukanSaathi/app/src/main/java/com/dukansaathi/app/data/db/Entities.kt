package com.dukansaathi.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "shop")
data class ShopEntity(
    @PrimaryKey val id: Int = 1,
    val name: String,
    val area: String,
    val ownerName: String,
    val phone: String,
    val openMinutes: Int = 8 * 60,
    val closeMinutes: Int = 23 * 60,
    val uiLanguage: String = "en",
    val voiceLanguages: String = "ur",
    val onboardingDone: Boolean = false,
)

@Entity(tableName = "customers", indices = [Index("name")])
data class CustomerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val locality: String = "",
    val phone: String = "",
    /** Comma separated: Urdu-script name, nicknames — used by voice matching. */
    val aliases: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val archived: Boolean = false,
)

@Entity(tableName = "distributors")
data class DistributorEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String = "",
    val supplies: String = "",
    /** Comma separated ISO day numbers 1=Mon … 7=Sun. */
    val deliveryDays: String = "",
    val leadDays: Int = 1,
)

@Entity(
    tableName = "products",
    indices = [Index("name"), Index("distributorId")],
)
data class ProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val aliases: String = "",
    val category: String = "",
    val unit: String = "pc",
    val price: Long = 0,
    val costPrice: Long = 0,
    val quantity: Double = 0.0,
    val distributorId: Long? = null,
    val stocked: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "transactions",
    indices = [Index("customerId"), Index("productId"), Index("epochDay"), Index("synced")],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** TxnType name. */
    val type: String,
    val customerId: Long? = null,
    val productId: Long? = null,
    val productName: String? = null,
    val amount: Long = 0,
    val quantity: Double = 0.0,
    val method: String? = null,
    val source: String = "MANUAL",
    val note: String? = null,
    val createdAt: Long,
    val epochDay: Long,
    val synced: Boolean = false,
    val clientId: String,
)

@Entity(
    tableName = "transaction_items",
    foreignKeys = [ForeignKey(entity = TransactionEntity::class, parentColumns = ["id"], childColumns = ["transactionId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("transactionId"), Index("productId")],
)
data class TransactionItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transactionId: Long,
    val productId: Long?,
    val name: String,
    val quantity: Double,
    val unit: String,
    val unitPrice: Long,
)

@Entity(tableName = "promises", indices = [Index("customerId"), Index("dueEpochDay")])
data class PromiseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customerId: Long,
    val dueEpochDay: Long,
    val createdEpochDay: Long,
    val note: String? = null,
    /** PromiseStatus name. */
    val status: String = "OPEN",
)

@Entity(tableName = "reminders", indices = [Index("customerId")])
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customerId: Long,
    val epochDay: Long,
    val createdAt: Long,
    val channel: String = "WHATSAPP",
)

@Entity(tableName = "recommendations", indices = [Index(value = ["recKey", "createdEpochDay"], unique = true)])
data class RecommendationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recKey: String,
    /** RecType name. */
    val type: String,
    val priority: Int,
    val customerId: Long?,
    val productId: Long?,
    val productName: String,
    val suggestedQty: Double,
    val amount: Long,
    /** JSON of the domain Recommendation evidence (card lines, groups, trace). */
    val evidenceJson: String,
    val status: String = "PENDING",
    val declineReason: String? = null,
    val createdEpochDay: Long,
    val decidedAt: Long? = null,
    val source: String = "DEVICE",
)

@Entity(tableName = "insights")
data class InsightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val basis: String,
    val fetchedAt: Long,
)
