package com.dukansaathi.app.ui.feature.advisor

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.data.db.ProductEntity
import com.dukansaathi.app.domain.model.RecStatus
import com.dukansaathi.app.domain.model.RecType
import com.dukansaathi.app.domain.money.Money
import com.dukansaathi.app.domain.validation.EntryValidator
import com.dukansaathi.app.domain.whatsapp.ReminderMessageBuilder
import com.dukansaathi.app.ui.common.RecCard
import com.dukansaathi.app.ui.common.toRecCard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AdvisorState(val loading: Boolean = true, val pending: List<RecCard> = emptyList(), val decided: List<RecCard> = emptyList(), val filter: RecType? = null, val running: Boolean = false)

class AdvisorViewModel(private val app: DukanSaathiApp) : ViewModel() {
    private val c = app.container
    private val filter = MutableStateFlow<RecType?>(null)
    private val running = MutableStateFlow(false)

    val state: StateFlow<AdvisorState> = combine(c.snapshotRepository.snapshot, c.advisorRepository.today, filter, running) { snap, recs, f, r ->
        val cards = recs.map { toRecCard(it, snap) }
        AdvisorState(
            loading = false,
            pending = cards.filter { it.stored.status == RecStatus.PENDING && (f == null || it.stored.type == f) },
            decided = cards.filter { it.stored.status != RecStatus.PENDING }.sortedByDescending { it.stored.decidedAt ?: 0 },
            filter = f, running = r,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AdvisorState())

    fun setFilter(t: RecType?) { filter.value = t }
    fun runNow() = viewModelScope.launch { running.value = true; c.advisorRepository.runAgents(); running.value = false }

    fun accept(card: RecCard, onCollect: (Long) -> Unit) = viewModelScope.launch {
        val r = card.stored.rec
        c.advisorRepository.accept(card.stored.id)
        when (r.type) {
            RecType.COLLECTION -> r.customerId?.let(onCollect)
            RecType.LOST_DEMAND -> { if (r.productId == null) c.catalogRepository.addProduct(ProductEntity(name = r.productName, quantity = 0.0)) }
            RecType.RESTOCK -> Unit
        }
    }
    fun decline(id: Long, reason: String?) = viewModelScope.launch { c.advisorRepository.decline(id, reason) }
    fun undo(id: Long) = viewModelScope.launch { c.advisorRepository.reopen(id) }

    /** Opens WhatsApp to the distributor with a prefilled order for an accepted restock. */
    fun orderIntent(card: RecCard, shopName: String): Intent {
        val r = card.stored.rec
        val msg = "Assalam-o-Alaikum, $shopName ke liye order: ${r.productName} × ${Money.qty(r.suggestedQty)} ${card.unit}. Shukriya."
        val link = ReminderMessageBuilder.waLink(card.distributorPhone?.let { EntryValidator.toInternational(it) }, msg)
        return Intent(Intent.ACTION_VIEW, Uri.parse(link))
    }
}

class KyunViewModel(app: DukanSaathiApp, handle: SavedStateHandle) : ViewModel() {
    private val c = app.container
    private val id: Long = handle.get<Long>("id") ?: -1
    val state: StateFlow<RecCard?> = combine(c.snapshotRepository.snapshot, c.advisorRepository.observe(id)) { snap, rec -> rec?.let { toRecCard(it, snap) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun accept(onCollect: (Long) -> Unit) = viewModelScope.launch {
        val card = state.value ?: return@launch
        c.advisorRepository.accept(card.stored.id)
        card.stored.rec.customerId?.takeIf { card.stored.type == RecType.COLLECTION }?.let(onCollect)
    }
    fun decline() = viewModelScope.launch { state.value?.let { c.advisorRepository.decline(it.stored.id, null) } }
}
