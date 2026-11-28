package com.dukansaathi.app.ui.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.data.db.DistributorEntity
import com.dukansaathi.app.data.db.ShopEntity
import com.dukansaathi.app.data.repository.StarterItem
import com.dukansaathi.app.domain.validation.EntryValidator
import com.dukansaathi.app.notifications.ReminderScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CatalogRow(val item: StarterItem, val checked: Boolean, val priceText: String)
data class DistributorDraft(val name: String = "", val phone: String = "", val supplies: String = "", val days: Set<Int> = emptySet())

data class SetupState(
    val step: Int = 1,
    val shopName: String = "",
    val area: String = "",
    val ownerName: String = "",
    val openMinutes: Int = 8 * 60,
    val closeMinutes: Int = 23 * 60,
    val voiceUrdu: Boolean = true,
    val voicePunjabi: Boolean = true,
    val voiceEnglish: Boolean = false,
    val catalog: List<CatalogRow> = emptyList(),
    val query: String = "",
    val category: String? = null,
    val distributors: List<DistributorDraft> = listOf(DistributorDraft()),
    val errors: Set<String> = emptySet(),
    val saving: Boolean = false,
) {
    val checkedCount get() = catalog.count { it.checked }
    val categories get() = catalog.map { it.item.category }.distinct()
}

class SetupViewModel(private val app: DukanSaathiApp) : ViewModel() {
    private val c = app.container
    private val _state = MutableStateFlow(SetupState())
    val state: StateFlow<SetupState> = _state

    init {
        viewModelScope.launch {
            val items = runCatching { c.shopRepository.loadStarterCatalog() }.getOrDefault(emptyList())
            _state.update { s -> s.copy(catalog = items.map { CatalogRow(it, true, it.price.toString()) }) }
            c.shopRepository.getShop()?.let { shop ->
                _state.update { it.copy(shopName = shop.name, area = shop.area, ownerName = shop.ownerName, openMinutes = shop.openMinutes, closeMinutes = shop.closeMinutes) }
            }
        }
    }

    fun update(f: (SetupState) -> SetupState) = _state.update { f(it).copy(errors = emptySet()) }

    fun toggleItem(name: String) = update { s -> s.copy(catalog = s.catalog.map { if (it.item.name == name) it.copy(checked = !it.checked) else it }) }
    fun setPrice(name: String, text: String) = update { s -> s.copy(catalog = s.catalog.map { if (it.item.name == name) it.copy(priceText = text.filter { ch -> ch.isDigit() }) else it }) }
    fun updateDistributor(i: Int, d: DistributorDraft) = update { s -> s.copy(distributors = s.distributors.mapIndexed { idx, x -> if (idx == i) d else x }) }
    fun addDistributor() = update { s -> s.copy(distributors = s.distributors + DistributorDraft()) }

    /** Validates the current step; returns true when the user may continue. */
    fun next(onDone: () -> Unit) {
        val s = _state.value
        val errs = HashSet<String>()
        when (s.step) {
            1 -> {
                if (s.shopName.isBlank()) errs += "shopName"
                if (s.closeMinutes <= s.openMinutes) errs += "hours"
            }
            3 -> s.catalog.filter { it.checked }.forEach { if (EntryValidator.validatePrice(it.priceText) != null) errs += "price:${it.item.name}" }
            4 -> s.distributors.forEachIndexed { i, d -> if (d.phone.isNotBlank() && !EntryValidator.isValidPhone(d.phone)) errs += "phone:$i" }
        }
        if (errs.isNotEmpty()) { _state.update { it.copy(errors = errs) }; return }
        if (s.step < 4) _state.update { it.copy(step = it.step + 1) } else finish(onDone)
    }

    fun back(): Boolean {
        if (_state.value.step == 1) return false
        _state.update { it.copy(step = it.step - 1) }
        return true
    }

    /** "Baad mein" — skip the remaining steps with sensible defaults. */
    fun skip(onDone: () -> Unit) {
        if (_state.value.shopName.isBlank()) _state.update { it.copy(shopName = "DukanSaathi") }
        finish(onDone)
    }

    private fun finish(onDone: () -> Unit) {
        val s = _state.value
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val voice = buildList { if (s.voiceUrdu) add("ur"); if (s.voicePunjabi) add("pa"); if (s.voiceEnglish) add("en") }.joinToString(",")
            c.shopRepository.saveShop(
                ShopEntity(name = s.shopName.trim(), area = s.area.trim(), ownerName = s.ownerName.trim(), phone = "", openMinutes = s.openMinutes,
                    closeMinutes = s.closeMinutes, uiLanguage = LanguageSwitcher.current().tag, voiceLanguages = voice, onboardingDone = true)
            )
            c.shopRepository.importCatalog(s.catalog.filter { it.checked }.map { it.item.copy(price = it.priceText.toLongOrNull() ?: it.item.price) })
            s.distributors.filter { it.name.isNotBlank() }.forEach {
                c.shopRepository.addDistributor(DistributorEntity(name = it.name.trim(), phone = it.phone.trim(), supplies = it.supplies.trim(), deliveryDays = it.days.sorted().joinToString(",")))
            }
            ReminderScheduler.schedule(app, s.openMinutes)
            c.advisorRepository.runAgents()
            onDone()
        }
    }
}
