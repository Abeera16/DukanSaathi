package com.dukansaathi.app.ui.feature.stock

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.data.db.ProductEntity
import com.dukansaathi.app.domain.ledger.Ledger
import com.dukansaathi.app.domain.model.Product
import com.dukansaathi.app.domain.model.StockStatus
import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.domain.validation.EntryValidator
import com.dukansaathi.app.ui.common.UndoController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class StockFilter { ALL, LOW, REQUESTED }

data class ProductRow(val product: Product, val cover: Double?, val status: StockStatus, val requested: Int, val sold7: Double)
data class RequestedRow(val name: String, val times: Int, val people: Int, val lastDay: Long, val reason: String?, val stocked: Boolean, val productId: Long?)

data class StockState(
    val loading: Boolean = true,
    val rows: List<ProductRow> = emptyList(),
    val requested: List<RequestedRow> = emptyList(),
    val filter: StockFilter = StockFilter.ALL,
    val query: String = "",
    val outCount: Int = 0,
    val lowCount: Int = 0,
    val total: Int = 0,
    val lostValue: Long = 0,
    val today: Long = 0,
    val highlightId: Long? = null,
)

class StockViewModel(app: DukanSaathiApp) : ViewModel() {
    private val c = app.container
    private val filter = MutableStateFlow(StockFilter.ALL)
    private val query = MutableStateFlow("")
    val highlight = MutableStateFlow<Long?>(null)

    val state: StateFlow<StockState> = combine(c.snapshotRepository.snapshot, filter, query, highlight) { snap, f, q, hl ->
        val today = snap.today
        val lost = snap.txns.filter { it.type == TxnType.LOST_DEMAND && it.epochDay > today - 7 && !it.productName.isNullOrBlank() }
        val rows = snap.products.filter { it.stocked }.map { p ->
            val avg = Ledger.averageDailySales(p.id, snap.txns, today)
            val cover = Ledger.daysOfCover(p.quantity, avg)
            val req = lost.filter { it.productId == p.id || it.productName.equals(p.name, true) }.sumOf { maxOf(1.0, it.quantity) }.toInt()
            ProductRow(p, cover, Ledger.stockStatus(p.quantity, cover), req, avg * 7)
        }.sortedWith(compareBy<ProductRow> { it.status.ordinal }.thenBy { it.cover ?: Double.MAX_VALUE }.thenBy { it.product.name })
        val requested = lost.groupBy { it.productName!!.trim().lowercase() }.map { (_, list) ->
            val name = list.first().productName!!.trim()
            val p = snap.products.firstOrNull { it.name.equals(name, true) }
            RequestedRow(name, list.sumOf { maxOf(1.0, it.quantity) }.toInt(), list.mapNotNull { it.customerId }.distinct().size.coerceAtLeast(list.size),
                list.maxOf { it.epochDay }, list.last().note, p?.stocked == true && p.quantity > 0, p?.id)
        }.sortedByDescending { it.times }
        val shown = rows.filter { q.isBlank() || it.product.name.contains(q, true) || it.product.aliases.any { a -> a.contains(q, true) } }
            .filter { when (f) { StockFilter.ALL, StockFilter.REQUESTED -> true; StockFilter.LOW -> it.status != StockStatus.OK } }
        StockState(
            loading = false, rows = shown, requested = requested, filter = f, query = q,
            outCount = rows.count { it.status == StockStatus.OUT }, lowCount = rows.count { it.status == StockStatus.CRITICAL || it.status == StockStatus.LOW },
            total = rows.size, lostValue = requested.sumOf { r -> r.times * (snap.products.firstOrNull { it.name.equals(r.name, true) }?.price ?: 330L) },
            today = today, highlightId = hl,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StockState())

    fun setFilter(f: StockFilter) { filter.value = f }
    fun setQuery(q: String) { query.value = q }

    /** Adds requested items to the catalog (qty 0) so they appear on the order list. */
    fun addToOrderList(rows: List<RequestedRow>) = viewModelScope.launch {
        rows.filter { it.productId == null }.forEach { c.catalogRepository.addProduct(ProductEntity(name = it.name, quantity = 0.0)) }
    }
}

data class EditStockState(
    val loading: Boolean = true,
    val product: ProductEntity? = null,
    val qty: Double = 0.0,
    val priceText: String = "",
    val costText: String = "",
    val cover: Double? = null,
    val distributor: String? = null,
    val priceError: Boolean = false,
    val costError: Boolean = false,
    val showDiscard: Boolean = false,
) {
    val dirty: Boolean get() = product != null && (qty != product.quantity || priceText != product.price.toString() || costText != product.costPrice.toString())
}

class EditStockViewModel(app: DukanSaathiApp, handle: SavedStateHandle) : ViewModel() {
    private val c = app.container
    private val id: Long = handle.get<Long>("id") ?: -1
    private val _state = MutableStateFlow(EditStockState())
    val state: StateFlow<EditStockState> = _state

    init {
        viewModelScope.launch {
            val snap = c.snapshotRepository.snapshot.first()
            val p = c.catalogRepository.getProduct(id)
            val avg = Ledger.averageDailySales(id, snap.txns, snap.today)
            _state.value = EditStockState(
                loading = false, product = p, qty = p?.quantity ?: 0.0, priceText = p?.price?.toString() ?: "", costText = p?.costPrice?.toString() ?: "",
                cover = p?.let { Ledger.daysOfCover(it.quantity, avg) }, distributor = p?.distributorId?.let { d -> snap.distributors.firstOrNull { it.id == d }?.name },
            )
        }
    }

    fun setQty(q: Double) = _state.update { it.copy(qty = q.coerceAtLeast(0.0)) }
    fun setPrice(t: String) = _state.update { it.copy(priceText = t.filter(Char::isDigit), priceError = false) }
    fun setCost(t: String) = _state.update { it.copy(costText = t.filter(Char::isDigit), costError = false) }
    fun askDiscard(show: Boolean) = _state.update { it.copy(showDiscard = show) }

    fun save(message: String, onDone: () -> Unit) {
        val s = _state.value
        val p = s.product ?: return
        val pe = EntryValidator.validatePrice(s.priceText); val ce = EntryValidator.validatePrice(s.costText)
        if (pe != null || ce != null) { _state.update { it.copy(priceError = pe != null, costError = ce != null) }; return }
        viewModelScope.launch {
            c.catalogRepository.saveEdit(p.id, s.qty, s.priceText.toLong(), s.costText.toLong())
            UndoController.show(message)
            onDone()
        }
    }
}
