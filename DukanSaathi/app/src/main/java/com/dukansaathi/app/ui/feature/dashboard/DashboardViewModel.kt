package com.dukansaathi.app.ui.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.data.db.InsightEntity
import com.dukansaathi.app.data.repository.RefreshResult
import com.dukansaathi.app.domain.ledger.Ledger
import com.dukansaathi.app.domain.model.PayMethod
import com.dukansaathi.app.domain.model.RecStatus
import com.dukansaathi.app.domain.model.StockStatus
import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.ui.feature.khata.CustomerStatus
import com.dukansaathi.app.ui.feature.khata.statusOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DayBar(val epochDay: Long, val amount: Long)
data class TopItem(val name: String, val qty: Double, val unit: String)

data class DashboardState(
    val loading: Boolean = true,
    val today: Long = 0,
    val salesToday: Long = 0,
    val cashToday: Long = 0,
    val creditToday: Long = 0,
    val entriesToday: Int = 0,
    val weekChange: Int? = null,
    val bars: List<DayBar> = emptyList(),
    val weekTotal: Long = 0,
    val productCount: Int = 0,
    val ok: Int = 0,
    val low: Int = 0,
    val out: Int = 0,
    val udhaar: Long = 0,
    val overdueAmount: Long = 0,
    val overdueCount: Int = 0,
    val onTimeAmount: Long = 0,
    val collectedToday: Long = 0,
    val topItems: List<TopItem> = emptyList(),
    val pendingAdvice: Int = 0,
    val insights: List<InsightEntity> = emptyList(),
    val insightsAt: Long = 0,
    val online: Boolean = true,
    val refreshing: Boolean = false,
    val backendConfigured: Boolean = false,
    val refreshError: String? = null,
)

class DashboardViewModel(app: DukanSaathiApp) : ViewModel() {
    private val c = app.container
    private val refresh = MutableStateFlow<Pair<Boolean, String?>>(false to null)

    val state: StateFlow<DashboardState> = combine(
        c.snapshotRepository.snapshot, c.insightRepository.insights, c.network.online, c.advisorRepository.today, refresh,
    ) { snap, insights, online, recs, rf ->
        val t = snap.today
        val sales = snap.txns.filter { it.epochDay == t && (it.type == TxnType.SALE || it.type == TxnType.CREDIT) }
        val bars = (t - 6..t).map { d -> DayBar(d, Ledger.salesOnDay(snap.txns, d)) }
        val statuses = snap.products.filter { it.stocked }.map { p -> Ledger.stockStatus(p.quantity, Ledger.daysOfCover(p.quantity, Ledger.averageDailySales(p.id, snap.txns, t))) }
        val custs = snap.customers.map { cu ->
            val tx = snap.txns.filter { it.customerId == cu.id }
            val bal = Ledger.balance(tx)
            bal to statusOf(bal, Ledger.activePromise(snap.promises.filter { it.customerId == cu.id }), Ledger.daysOutstanding(tx, t), t)
        }.filter { it.first > 0 }
        val overdue = custs.filter { it.second == CustomerStatus.OVERDUE }
        val soldWeek = HashMap<Long, Double>()
        snap.txns.filter { it.epochDay > t - 7 && (it.type == TxnType.SALE || it.type == TxnType.CREDIT) }
            .forEach { tx -> tx.items.forEach { li -> li.productId?.let { soldWeek[it] = (soldWeek[it] ?: 0.0) + li.quantity } } }
        DashboardState(
            loading = false, today = t,
            salesToday = sales.sumOf { it.amount },
            cashToday = sales.filter { it.type == TxnType.SALE && (it.method == null || it.method == PayMethod.CASH) }.sumOf { it.amount },
            creditToday = sales.filter { it.type == TxnType.CREDIT }.sumOf { it.amount },
            entriesToday = snap.txns.count { it.epochDay == t },
            weekChange = Ledger.weekOnWeekChange(snap.txns, t),
            bars = bars, weekTotal = bars.sumOf { it.amount },
            productCount = statuses.size, ok = statuses.count { it == StockStatus.OK }, low = statuses.count { it == StockStatus.LOW || it == StockStatus.CRITICAL },
            out = statuses.count { it == StockStatus.OUT },
            udhaar = custs.sumOf { it.first }, overdueAmount = overdue.sumOf { it.first }, overdueCount = overdue.size,
            onTimeAmount = custs.sumOf { it.first } - overdue.sumOf { it.first },
            collectedToday = Ledger.collectedOnDay(snap.txns, t),
            topItems = soldWeek.entries.sortedByDescending { it.value }.take(3).mapNotNull { (id, q) -> snap.products.firstOrNull { it.id == id }?.let { TopItem(it.name, q, it.unit) } },
            pendingAdvice = recs.count { it.status == RecStatus.PENDING },
            insights = insights, insightsAt = c.prefs.insightsFetchedAt, online = online,
            refreshing = rf.first, backendConfigured = c.syncRepository.isConfigured, refreshError = rf.second,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState())

    init { refreshInsights() }

    fun refreshInsights() = viewModelScope.launch {
        refresh.value = true to null
        val r = c.insightRepository.refresh()
        refresh.value = false to (r as? RefreshResult.Failed)?.message
    }
}
