package com.dukansaathi.app.domain.model

/** Pure domain models — no Android types, fully unit-testable. */

enum class TxnType { SALE, CREDIT, PAYMENT, STOCK_IN, STOCK_ADJUST, LOST_DEMAND }

enum class PayMethod { CASH, JAZZCASH, EASYPAISA }

enum class EntrySource { VOICE, MANUAL, DEMO, AGENT }

enum class StockStatus { OUT, CRITICAL, LOW, OK }

enum class PromiseStatus { OPEN, KEPT, BROKEN }

enum class RecType { RESTOCK, COLLECTION, LOST_DEMAND }

enum class RecStatus { PENDING, ACCEPTED, DECLINED }

enum class AppLanguage(val tag: String) { URDU("ur"), ENGLISH("en") }

data class Product(
    val id: Long,
    val name: String,
    val aliases: List<String> = emptyList(),
    val unit: String = "pc",
    val price: Long = 0,
    val costPrice: Long = 0,
    val quantity: Double = 0.0,
    val category: String = "",
    val distributorId: Long? = null,
    val stocked: Boolean = true,
)

data class Customer(
    val id: Long,
    val name: String,
    val locality: String = "",
    val phone: String = "",
    val aliases: List<String> = emptyList(),
)

data class LineItem(
    val productId: Long?,
    val name: String,
    val quantity: Double,
    val unit: String,
    val unitPrice: Long,
) {
    val total: Long get() = Math.round(quantity * unitPrice)
}

data class Txn(
    val id: Long,
    val type: TxnType,
    val amount: Long,
    val epochDay: Long,
    val createdAt: Long = 0,
    val customerId: Long? = null,
    val productId: Long? = null,
    val productName: String? = null,
    val quantity: Double = 0.0,
    val items: List<LineItem> = emptyList(),
    val method: PayMethod? = null,
    val source: EntrySource = EntrySource.MANUAL,
    val note: String? = null,
)

data class Promise(
    val id: Long,
    val customerId: Long,
    val dueEpochDay: Long,
    val createdEpochDay: Long,
    val note: String? = null,
    val status: PromiseStatus = PromiseStatus.OPEN,
)

data class Reminder(val id: Long, val customerId: Long, val epochDay: Long, val channel: String = "WHATSAPP")

/** One line of evidence shown on an action card (max 3) and on the Kyun? screen. */
data class EvidenceLine(val label: String, val value: String, val critical: Boolean = false)

/** A concrete record backing a recommendation — shown on the Kyun? screen. */
data class EvidenceRecord(val epochDay: Long, val label: String, val value: String, val critical: Boolean = false)

data class EvidenceGroup(val title: String, val source: String, val records: List<EvidenceRecord>)

data class Recommendation(
    val type: RecType,
    val key: String,
    val priority: Int,
    val customerId: Long? = null,
    val productId: Long? = null,
    val productName: String,
    val suggestedQty: Double = 0.0,
    val amount: Long = 0,
    /** Plain-language headline for the Kyun? screen. */
    val reason: String,
    val cardLines: List<EvidenceLine>,
    val groups: List<EvidenceGroup>,
    /** Secondary, technical trace — collapsed by default in the UI. */
    val trace: List<String>,
)
