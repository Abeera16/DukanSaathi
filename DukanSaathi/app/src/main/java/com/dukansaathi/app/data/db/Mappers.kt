package com.dukansaathi.app.data.db

import com.dukansaathi.app.domain.model.Customer
import com.dukansaathi.app.domain.model.EntrySource
import com.dukansaathi.app.domain.model.LineItem
import com.dukansaathi.app.domain.model.PayMethod
import com.dukansaathi.app.domain.model.Product
import com.dukansaathi.app.domain.model.Promise
import com.dukansaathi.app.domain.model.PromiseStatus
import com.dukansaathi.app.domain.model.Reminder
import com.dukansaathi.app.domain.model.Txn
import com.dukansaathi.app.domain.model.TxnType

private fun csv(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }

fun CustomerEntity.toDomain() = Customer(id, name, locality, phone, csv(aliases))
fun ProductEntity.toDomain() = Product(id, name, csv(aliases), unit, price, costPrice, quantity, category, distributorId, stocked)
fun PromiseEntity.toDomain() = Promise(id, customerId, dueEpochDay, createdEpochDay, note, PromiseStatus.valueOf(status))
fun ReminderEntity.toDomain() = Reminder(id, customerId, epochDay, channel)

fun TransactionWithItems.toDomain() = Txn(
    id = txn.id,
    type = TxnType.valueOf(txn.type),
    amount = txn.amount,
    epochDay = txn.epochDay,
    createdAt = txn.createdAt,
    customerId = txn.customerId,
    productId = txn.productId,
    productName = txn.productName,
    quantity = txn.quantity,
    items = items.map { LineItem(it.productId, it.name, it.quantity, it.unit, it.unitPrice) },
    method = txn.method?.let { PayMethod.valueOf(it) },
    source = runCatching { EntrySource.valueOf(txn.source) }.getOrDefault(EntrySource.MANUAL),
    note = txn.note,
)
