package com.dukansaathi.app.ui.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.data.prefs.AppPreferences
import com.dukansaathi.app.domain.ledger.Ledger
import com.dukansaathi.app.domain.model.RecStatus
import com.dukansaathi.app.domain.model.RecType
import com.dukansaathi.app.domain.model.Txn
import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.ui.common.RecCard
import com.dukansaathi.app.ui.common.toRecCard
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ActivityItem(val txn: Txn, val customerName: String?)

data class HomeState(
    val loading: Boolean = true,
    val shopName: String = "DukanSaathi",
    val area: String = "",
    val today: Long = 0,
    val salesToday: Long = 0,
    val entriesToday: Int = 0,
    val weekChange: Int? = null,
    val udhaarTotal: Long = 0,
    val customersWithBalance: Int = 0,
    val overdue: Int = 0,
    val recs: List<RecCard> = emptyList(),
    val recent: List<ActivityItem> = emptyList(),
    val firstDay: Boolean = false,
    val online: Boolean = true,
    val pendingSync: Int = 0,
    val sync: AppPreferences.SyncStatus? = null,
    val backendConfigured: Boolean = false,
)

class HomeViewModel(private val app: DukanSaathiApp) : ViewModel() {
    private val c = app.container

    val state: StateFlow<HomeState> = combine(
        c.snapshotRepository.snapshot, c.advisorRepository.today, c.network.online, c.syncRepository.pendingCount, c.prefs.syncStatusFlow,
    ) { snap, recs, online, pending, sync ->
        val today = snap.today
        val todays = snap.txns.filter { it.epochDay == today && (it.type == TxnType.SALE || it.type == TxnType.CREDIT) }
        val balances = snap.customers.map { cu ->
            val tx = snap.txns.filter { it.customerId == cu.id }
            val bal = Ledger.balance(tx)
            val promise = Ledger.activePromise(snap.promises.filter { it.customerId == cu.id })
            Triple(cu, bal, Ledger.urgencyRank(bal, promise, Ledger.daysOutstanding(tx, today), today))
        }
        val names = snap.customers.associate { it.id to it.name }
        HomeState(
            loading = false,
            shopName = snap.shop?.name ?: "DukanSaathi",
            area = snap.shop?.area?.substringBefore(',') ?: "",
            today = today,
            salesToday = todays.sumOf { it.amount },
            entriesToday = snap.txns.count { it.epochDay == today },
            weekChange = Ledger.weekOnWeekChange(snap.txns, today),
            udhaarTotal = balances.sumOf { it.second.coerceAtLeast(0) },
            customersWithBalance = balances.count { it.second > 0 },
            overdue = balances.count { it.second > 0 && it.third <= 1 },
            recs = recs.filter { it.status == RecStatus.PENDING }.map { toRecCard(it, snap) },
            recent = snap.txns.sortedByDescending { it.createdAt }.take(8).map { ActivityItem(it, it.customerId?.let(names::get)) },
            firstDay = snap.txns.isEmpty(),
            online = online,
            pendingSync = pending,
            sync = sync,
            backendConfigured = c.syncRepository.isConfigured,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun accept(card: RecCard, onCollect: (Long) -> Unit) = viewModelScope.launch {
        val r = card.stored.rec
        c.advisorRepository.accept(card.stored.id)
        when (r.type) {
            RecType.COLLECTION -> r.customerId?.let(onCollect)
            RecType.LOST_DEMAND -> if (r.productId == null) c.database.productDao().insert(
                com.dukansaathi.app.data.db.ProductEntity(name = r.productName, quantity = 0.0, stocked = true)
            )
            RecType.RESTOCK -> Unit
        }
        Unit
    }

    fun decline(id: Long, reason: String?) = viewModelScope.launch { c.advisorRepository.decline(id, reason) }
}
