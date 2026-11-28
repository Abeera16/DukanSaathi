package com.dukansaathi.app.ui.feature.settings

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.data.db.ShopEntity
import com.dukansaathi.app.data.prefs.AppPreferences
import com.dukansaathi.app.data.prefs.VoiceEngine
import com.dukansaathi.app.data.repository.SyncOutcome
import com.dukansaathi.app.data.sync.SyncScheduler
import com.dukansaathi.app.domain.model.Txn
import com.dukansaathi.app.notifications.ReminderScheduler
import com.dukansaathi.app.ui.common.UndoController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SettingsState(
    val shop: ShopEntity? = null,
    val briefing: Boolean = true,
    val promises: Boolean = true,
    val lowStock: Boolean = false,
    val appLock: Boolean = false,
    val hideNumbers: Boolean = true,
    val keepRecordings: Boolean = false,
    val wifiAudio: Boolean = false,
    val voiceEngine: VoiceEngine = VoiceEngine.LIVE,
    val demoOffset: Int = 0,
    val today: Long = 0,
    val sync: AppPreferences.SyncStatus? = null,
    val pending: Int = 0,
    val total: Int = 0,
    val backendConfigured: Boolean = false,
    val online: Boolean = true,
    val syncing: Boolean = false,
    val failedTxns: List<Txn> = emptyList(),
    val customerNames: Map<Long, String> = emptyMap(),
)

class SettingsViewModel(private val app: DukanSaathiApp) : ViewModel() {
    private val c = app.container
    private val p = c.prefs

    val state: StateFlow<SettingsState> = combine(
        combine(c.shopRepository.shop, p.changes, c.clock.todayFlow) { shop, _, today -> Triple(shop, today, 0) },
        combine(p.syncStatusFlow, c.syncRepository.pendingCount, c.syncRepository.totalCount, c.network.online, SyncScheduler.isRunning(app)) { a, b, cnt, d, e -> listOf(a, b, cnt, d, e) },
        c.snapshotRepository.snapshot,
    ) { (shop, today, _), sync, snap ->
        @Suppress("UNCHECKED_CAST")
        SettingsState(
            shop = shop, briefing = p.briefingEnabled, promises = p.promiseRemindersEnabled, lowStock = p.lowStockAlerts,
            appLock = p.appLockEnabled, hideNumbers = p.hideNumbers, keepRecordings = p.keepRecordings, wifiAudio = p.audioWifiOnly,
            voiceEngine = p.voiceEngine, demoOffset = p.demoDayOffset, today = today,
            sync = sync[0] as AppPreferences.SyncStatus, pending = sync[1] as Int, total = sync[2] as Int, online = sync[3] as Boolean, syncing = sync[4] as Boolean,
            backendConfigured = c.syncRepository.isConfigured,
            failedTxns = emptyList(), customerNames = snap.customers.associate { it.id to it.name },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsState())

    fun setBriefing(v: Boolean) { p.briefingEnabled = v }
    fun setPromises(v: Boolean) { p.promiseRemindersEnabled = v }
    fun setLowStock(v: Boolean) { p.lowStockAlerts = v }
    fun setAppLock(v: Boolean) { p.appLockEnabled = v }
    fun setHideNumbers(v: Boolean) { p.hideNumbers = v }
    fun setKeepRecordings(v: Boolean) { p.keepRecordings = v }
    fun setWifiAudio(v: Boolean) { p.audioWifiOnly = v }
    fun setVoiceEngine(v: VoiceEngine) { p.voiceEngine = v }

    fun saveShop(name: String, area: String, owner: String, phone: String) = viewModelScope.launch {
        val s = c.shopRepository.getShop() ?: ShopEntity(name = name, area = area, ownerName = owner, phone = phone, onboardingDone = true)
        c.shopRepository.saveShop(s.copy(name = name.trim(), area = area.trim(), ownerName = owner.trim(), phone = phone.trim()))
        ReminderScheduler.schedule(app, s.openMinutes)
    }

    fun syncNow() = viewModelScope.launch {
        if (!c.syncRepository.isConfigured) return@launch
        SyncScheduler.syncNow(app)
        c.syncRepository.uploadPending().let { if (it is SyncOutcome.Success) UndoController.show(app.getString(com.dukansaathi.app.R.string.sync_done_n, it.uploaded)) }
    }

    // ---- demo controls
    fun runAgentsNow(done: (Int) -> Unit) = viewModelScope.launch { done(c.advisorRepository.runAgents()) }

    fun demoNextDay() = viewModelScope.launch {
        p.demoDayOffset = p.demoDayOffset + 1
        c.advisorRepository.runAgents()
        ReminderScheduler.runNow(app)
    }

    fun demoResetDate() = viewModelScope.launch { p.demoDayOffset = 0; c.advisorRepository.runAgents() }

    fun loadDemoData(done: () -> Unit) = viewModelScope.launch {
        p.demoDayOffset = 0
        c.demoSeeder.seed()
        c.advisorRepository.runAgents()
        done()
    }

    /** Exports khata + stock as CSV (opens in Excel / Sheets) and returns a share intent. */
    suspend fun exportCsv(context: Context): Intent = withContext(Dispatchers.IO) {
        val db = c.database
        val dir = File(context.filesDir, "recordings").apply { mkdirs() }
        val f = File(dir, "dukansaathi_export.csv")
        val customers = db.customerDao().getAll().associateBy { it.id }
        f.bufferedWriter().use { w ->
            w.write("date,type,customer,product,amount,quantity,method\n")
            db.transactionDao().getAll().sortedBy { it.txn.createdAt }.forEach { t ->
                val cu = t.txn.customerId?.let { customers[it]?.name } ?: ""
                val prod = t.txn.productName ?: t.items.joinToString(" + ") { "${it.name} x${it.quantity}" }
                w.write("${java.time.LocalDate.ofEpochDay(t.txn.epochDay)},${t.txn.type},\"$cu\",\"$prod\",${t.txn.amount},${t.txn.quantity},${t.txn.method ?: ""}\n")
            }
            w.write("\nproduct,quantity,price,cost\n")
            db.productDao().getAll().forEach { pr -> w.write("\"${pr.name}\",${pr.quantity},${pr.price},${pr.costPrice}\n") }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)
    }

    fun deleteAll(done: () -> Unit) = viewModelScope.launch {
        withContext(Dispatchers.IO) { c.database.clearAllTables() }
        p.demoDayOffset = 0
        File(app.filesDir, "recordings").deleteRecursively()
        done()
    }

    @Suppress("unused") private suspend fun shopOnce() = c.shopRepository.shop.first()
}
