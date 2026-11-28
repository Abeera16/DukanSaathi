package com.dukansaathi.app.ui.feature.entry

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.data.repository.EntryRequest
import com.dukansaathi.app.data.repository.ShopSnapshot
import com.dukansaathi.app.domain.ledger.Ledger
import com.dukansaathi.app.domain.model.Customer
import com.dukansaathi.app.domain.model.LineItem
import com.dukansaathi.app.domain.model.PayMethod
import com.dukansaathi.app.domain.model.Product
import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.domain.validation.EntryDraft
import com.dukansaathi.app.domain.validation.EntryValidator
import com.dukansaathi.app.domain.validation.FieldError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class StockMode { NEW_STOCK, DAMAGED, RECOUNT }
enum class LostReason { NEVER_STOCKED, OUT_OF_STOCK, OTHER_BRAND }

data class EntryState(
    val type: TxnType = TxnType.SALE,
    val amountText: String = "",
    val items: List<LineItem> = emptyList(),
    val method: PayMethod = PayMethod.CASH,
    val customer: Customer? = null,
    val newCustomerName: String? = null,
    val promiseDay: Long? = null,
    val product: Product? = null,
    val productName: String = "",
    val quantity: Double = 1.0,
    val stockMode: StockMode = StockMode.NEW_STOCK,
    val distributorId: Long? = null,
    val lostReason: LostReason = LostReason.NEVER_STOCKED,
    val errors: List<FieldError> = emptyList(),
    val confirmOpen: Boolean = false,
    val saving: Boolean = false,
    val snap: ShopSnapshot? = null,
) {
    val itemsTotal: Long get() = items.sumOf { it.total }
    val amount: Long get() = EntryValidator.parseAmount(amountText) ?: itemsTotal
    fun balance(): Long = customer?.let { c -> snap?.let { s -> Ledger.balance(s.txns.filter { it.customerId == c.id }) } } ?: 0
    fun lostCountThisWeek(): Int = snap?.let { s -> s.txns.count { it.type == TxnType.LOST_DEMAND && it.productName.equals(productName.trim(), true) && it.epochDay > s.today - 7 } } ?: 0
}

class EntryViewModel(private val app: DukanSaathiApp, handle: SavedStateHandle) : ViewModel() {
    private val c = app.container
    private val _state = MutableStateFlow(EntryState())
    val state: StateFlow<EntryState> = _state

    init {
        val type = handle.get<String>("type")?.takeIf { it.isNotBlank() }?.let { runCatching { TxnType.valueOf(it) }.getOrNull() }
        val customerId = handle.get<Long>("customerId")?.takeIf { it > 0 }
        val productId = handle.get<Long>("productId")?.takeIf { it > 0 }
        if (type != null) _state.update { it.copy(type = type) }
        viewModelScope.launch {
            c.snapshotRepository.snapshot.collect { snap ->
                _state.update { s ->
                    val product = s.product ?: productId?.let { id -> snap.products.firstOrNull { it.id == id } }
                    s.copy(
                        snap = snap,
                        customer = s.customer ?: customerId?.let { id -> snap.customers.firstOrNull { it.id == id } },
                        product = product,
                        productName = if (s.productName.isBlank() && product != null) product.name else s.productName,
                        distributorId = s.distributorId ?: product?.distributorId,
                    )
                }
            }
        }
    }

    fun edit(f: (EntryState) -> EntryState) = _state.update { f(it).copy(errors = emptyList()) }
    fun setType(t: TxnType) = edit { it.copy(type = t, quantity = if (t == TxnType.STOCK_IN) 12.0 else 1.0) }
    fun addItem(p: Product) = edit { s ->
        val existing = s.items.indexOfFirst { it.productId == p.id }
        val items = if (existing >= 0) s.items.mapIndexed { i, li -> if (i == existing) li.copy(quantity = li.quantity + 1) else li }
        else s.items + LineItem(p.id, p.name, 1.0, p.unit, p.price)
        s.copy(items = items, amountText = "")
    }
    fun removeItem(i: Int) = edit { s -> s.copy(items = s.items.filterIndexed { idx, _ -> idx != i }) }
    fun pickProduct(p: Product?, name: String) = edit { it.copy(product = p, productName = p?.name ?: name.trim(), distributorId = p?.distributorId ?: it.distributorId) }

    /** Validates, then opens the confirm sheet (sale/udhaar/payment) or saves directly (stock, lost demand). */
    fun submit(onSaved: (Long, Long?) -> Unit) {
        val s = _state.value
        val draft = EntryDraft(
            type = if (s.type == TxnType.STOCK_IN && s.stockMode == StockMode.RECOUNT) TxnType.STOCK_ADJUST else s.type,
            amountText = if (s.amountText.isBlank() && s.items.isNotEmpty()) s.itemsTotal.toString() else s.amountText,
            customerId = s.customer?.id, newCustomerName = s.newCustomerName,
            productName = s.productName, quantityText = s.quantity.toString(), promiseEpochDay = s.promiseDay,
        )
        val errs = EntryValidator.validate(draft, s.snap?.today ?: 0)
        if (errs.isNotEmpty()) { _state.update { it.copy(errors = errs) }; return }
        if (s.type == TxnType.STOCK_IN || s.type == TxnType.LOST_DEMAND) save(onSaved) else _state.update { it.copy(confirmOpen = true) }
    }

    fun closeConfirm() = _state.update { it.copy(confirmOpen = false) }

    fun save(onSaved: (Long, Long?) -> Unit) {
        val s = _state.value
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val req = when (s.type) {
                TxnType.STOCK_IN -> {
                    val current = s.product?.quantity ?: 0.0
                    when (s.stockMode) {
                        StockMode.NEW_STOCK -> EntryRequest(TxnType.STOCK_IN, productId = s.product?.id, productName = s.productName, quantity = s.quantity, distributorId = s.distributorId)
                        StockMode.DAMAGED -> EntryRequest(TxnType.STOCK_ADJUST, productId = s.product?.id, productName = s.productName, quantity = -s.quantity, note = "damaged/return")
                        StockMode.RECOUNT -> EntryRequest(TxnType.STOCK_ADJUST, productId = s.product?.id, productName = s.productName, quantity = s.quantity - current, note = "recount")
                    }
                }
                TxnType.LOST_DEMAND -> EntryRequest(TxnType.LOST_DEMAND, customerId = s.customer?.id, productId = s.product?.id, productName = s.productName, quantity = s.quantity, note = s.lostReason.name)
                else -> EntryRequest(
                    type = s.type, amount = s.amount, customerId = s.customer?.id, newCustomerName = s.newCustomerName, items = s.items,
                    method = if (s.type == TxnType.CREDIT) null else s.method, promiseEpochDay = s.promiseDay,
                )
            }
            val id = c.entryRepository.record(req)
            _state.update { it.copy(saving = false, confirmOpen = false) }
            onSaved(id, s.customer?.id)
        }
    }
}
