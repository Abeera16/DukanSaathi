package com.dukansaathi.app.ui.feature.khata

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.data.db.CustomerEntity
import com.dukansaathi.app.domain.ledger.Ledger
import com.dukansaathi.app.domain.model.Customer
import com.dukansaathi.app.domain.model.Promise
import com.dukansaathi.app.domain.model.PromiseStatus
import com.dukansaathi.app.domain.model.Reminder
import com.dukansaathi.app.domain.model.Txn
import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.domain.validation.EntryValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class KhataFilter { ALL, OVERDUE, PROMISE_TODAY, THIS_WEEK }
enum class CustomerStatus { OVERDUE, TODAY, ATTENTION, NORMAL, CLEAR }

data class CustomerRow(
    val customer: Customer,
    val balance: Long,
    val promise: Promise?,
    val days: Int?,
    val rank: Int,
    val status: CustomerStatus,
)

data class KhataState(
    val loading: Boolean = true,
    val rows: List<CustomerRow> = emptyList(),
    val all: List<CustomerRow> = emptyList(),
    val query: String = "",
    val filter: KhataFilter = KhataFilter.ALL,
    val total: Long = 0,
    val overdueAmount: Long = 0,
    val overdueCount: Int = 0,
    val todayCount: Int = 0,
    val weekCount: Int = 0,
    val today: Long = 0,
    val customerCount: Int = 0,
)

fun statusOf(balance: Long, promise: Promise?, days: Int?, today: Long): CustomerStatus = when {
    balance <= 0 -> CustomerStatus.CLEAR
    promise != null && Ledger.isPromiseBroken(promise, today) -> CustomerStatus.OVERDUE
    promise == null && (days ?: 0) > 14 -> CustomerStatus.OVERDUE
    promise != null && promise.dueEpochDay == today -> CustomerStatus.TODAY
    promise == null && (days ?: 0) > 7 -> CustomerStatus.ATTENTION
    else -> CustomerStatus.NORMAL
}

class KhataViewModel(app: DukanSaathiApp) : ViewModel() {
    private val c = app.container
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(KhataFilter.ALL)

    val state: StateFlow<KhataState> = combine(c.snapshotRepository.snapshot, query, filter) { snap, q, f ->
        val today = snap.today
        val rows = snap.customers.map { cu ->
            val tx = snap.txns.filter { it.customerId == cu.id }
            val bal = Ledger.balance(tx)
            val promise = Ledger.activePromise(snap.promises.filter { it.customerId == cu.id })
            val days = Ledger.daysOutstanding(tx, today)
            CustomerRow(cu, bal, promise, days, Ledger.urgencyRank(bal, promise, days, today), statusOf(bal, promise, days, today))
        }.sortedWith(compareBy<CustomerRow> { it.rank }.thenByDescending { it.days ?: 0 }.thenByDescending { it.balance })
        val withBal = rows.filter { it.balance > 0 }
        val filtered = rows.filter { r ->
            (q.isBlank() || r.customer.name.contains(q, true) || r.customer.phone.contains(q) || r.customer.locality.contains(q, true)) &&
                when (f) {
                    KhataFilter.ALL -> q.isNotBlank() || r.balance > 0
                    KhataFilter.OVERDUE -> r.status == CustomerStatus.OVERDUE
                    KhataFilter.PROMISE_TODAY -> r.status == CustomerStatus.TODAY
                    KhataFilter.THIS_WEEK -> r.promise != null && r.promise.dueEpochDay in today..today + 6 && r.balance > 0
                }
        }
        val overdue = withBal.filter { it.status == CustomerStatus.OVERDUE }
        KhataState(
            loading = false, rows = filtered, all = rows, query = q, filter = f,
            total = withBal.sumOf { it.balance }, overdueAmount = overdue.sumOf { it.balance }, overdueCount = overdue.size,
            todayCount = withBal.count { it.status == CustomerStatus.TODAY },
            weekCount = withBal.count { it.promise != null && it.promise.dueEpochDay in today..today + 6 },
            today = today, customerCount = withBal.size,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), KhataState())

    fun setQuery(q: String) { query.value = q }
    fun setFilter(f: KhataFilter) { filter.value = f }
}

data class TimelineEntry(val epochDay: Long, val sortKey: Long, val kind: Kind, val txn: Txn? = null, val promise: Promise? = null, val reminder: Reminder? = null, val balanceAfter: Long = 0) {
    enum class Kind { CREDIT, PAYMENT, PROMISE, REMINDER }
}

data class CustomerState(
    val loading: Boolean = true,
    val customer: Customer? = null,
    val balance: Long = 0,
    val days: Int? = null,
    val promise: Promise? = null,
    val promiseBroken: Boolean = false,
    val timeline: List<TimelineEntry> = emptyList(),
    val payments: List<Txn> = emptyList(),
    val promises: List<Promise> = emptyList(),
    val paid90: Long = 0,
    val avgPayGap: Int? = null,
    val daysSinceLastPay: Int? = null,
    val today: Long = 0,
    val hideNumbers: Boolean = true,
    val highlightLatest: Boolean = false,
)

class CustomerViewModel(app: DukanSaathiApp, handle: SavedStateHandle) : ViewModel() {
    private val c = app.container
    private val id: Long = handle.get<Long>("id") ?: -1L

    val state: StateFlow<CustomerState> = c.snapshotRepository.snapshot.map { snap ->
        val cu = snap.customers.firstOrNull { it.id == id } ?: return@map CustomerState(loading = false)
        val today = snap.today
        val tx = snap.txns.filter { it.customerId == id }.sortedBy { it.createdAt }
        val promises = snap.promises.filter { it.customerId == id }
        val reminders = snap.reminders.filter { it.customerId == id }
        var running = 0L
        val entries = ArrayList<TimelineEntry>()
        tx.filter { it.type == TxnType.CREDIT || it.type == TxnType.PAYMENT }.forEach { t ->
            running += if (t.type == TxnType.CREDIT) t.amount else -t.amount
            entries += TimelineEntry(t.epochDay, t.createdAt, if (t.type == TxnType.CREDIT) TimelineEntry.Kind.CREDIT else TimelineEntry.Kind.PAYMENT, txn = t, balanceAfter = running)
        }
        promises.forEach { p -> entries += TimelineEntry(minOf(p.dueEpochDay, today), p.dueEpochDay * 86_400_000L + 1, TimelineEntry.Kind.PROMISE, promise = p) }
        reminders.forEach { r -> entries += TimelineEntry(r.epochDay, r.epochDay * 86_400_000L + 2, TimelineEntry.Kind.REMINDER, reminder = r) }
        val payments = tx.filter { it.type == TxnType.PAYMENT }.sortedByDescending { it.createdAt }
        val gaps = payments.map { it.epochDay }.sorted().zipWithNext { a, b -> (b - a).toInt() }
        val promise = Ledger.activePromise(promises)
        CustomerState(
            loading = false, customer = cu, balance = Ledger.balance(tx), days = Ledger.daysOutstanding(tx, today),
            promise = promise, promiseBroken = promise?.let { Ledger.isPromiseBroken(it, today) } ?: false,
            timeline = entries.sortedWith(compareByDescending<TimelineEntry> { it.epochDay }.thenByDescending { it.sortKey }),
            payments = payments, promises = promises.sortedByDescending { it.dueEpochDay },
            paid90 = payments.filter { it.epochDay > today - 90 }.sumOf { it.amount },
            avgPayGap = if (gaps.isEmpty()) null else gaps.average().toInt(),
            daysSinceLastPay = payments.firstOrNull()?.let { (today - it.epochDay).toInt() },
            today = today, hideNumbers = c.prefs.hideNumbers,
            highlightLatest = tx.lastOrNull()?.let { System.currentTimeMillis() - it.createdAt < 60_000 } ?: false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CustomerState())

    fun addPromise(day: Long) = viewModelScope.launch { c.entryRepository.addPromise(id, day, null) }

    fun updateCustomer(name: String, locality: String, phone: String, onError: () -> Unit) = viewModelScope.launch {
        if (name.isBlank() || !EntryValidator.isValidPhone(phone)) { onError(); return@launch }
        val e = c.database.customerDao().get(id) ?: return@launch
        c.entryRepository.updateCustomer(e.copy(name = name.trim(), locality = locality.trim(), phone = phone.trim()))
    }

    @Suppress("unused")
    private fun unused(e: CustomerEntity, s: PromiseStatus) = Unit
}
