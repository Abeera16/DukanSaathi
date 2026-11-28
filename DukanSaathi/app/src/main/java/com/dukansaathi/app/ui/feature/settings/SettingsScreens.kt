package com.dukansaathi.app.ui.feature.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.dukansaathi.app.BuildConfig
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.BtnKind
import com.dukansaathi.app.core.designsystem.Divider
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsRadio
import com.dukansaathi.app.core.designsystem.DsSwitch
import com.dukansaathi.app.core.designsystem.DsTextField
import com.dukansaathi.app.core.designsystem.DsTopBar
import com.dukansaathi.app.core.designsystem.LeadIcon
import com.dukansaathi.app.core.designsystem.Monogram
import com.dukansaathi.app.core.designsystem.NavIcon
import com.dukansaathi.app.core.designsystem.SoftCard
import com.dukansaathi.app.core.designsystem.Tone
import com.dukansaathi.app.core.designsystem.UrduText
import com.dukansaathi.app.data.prefs.VoiceEngine
import com.dukansaathi.app.domain.model.AppLanguage
import com.dukansaathi.app.ui.common.Fmt
import com.dukansaathi.app.ui.common.TxnRow
import com.dukansaathi.app.ui.common.UndoController
import com.dukansaathi.app.ui.common.appFactory
import com.dukansaathi.app.ui.feature.onboarding.LanguageSwitcher
import com.dukansaathi.app.ui.navigation.Routes
import kotlinx.coroutines.launch

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title.uppercase(), style = Ds.type.overline, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    DsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp), content = content)
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, subtitle: String? = null, divider: Boolean = true, danger: Boolean = false, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, null, tint = if (danger) DsColors.CritInk else DsColors.Ink2)
            Column(Modifier.weight(1f)) {
                Text(title, style = Ds.type.body1.copy(color = if (danger) DsColors.CritInk else DsColors.Ink))
                if (subtitle != null) Text(subtitle, style = Ds.type.sm.copy(color = DsColors.Ink2))
            }
            if (trailing != null) trailing() else if (onClick != null) Icon(DsIcons.ChevronRight, null, tint = DsColors.Ink2, modifier = Modifier.size(20.dp))
        }
        if (divider) Divider()
    }
}

@Composable
fun SettingsScreen(nav: NavHostController) {
    val vm: SettingsViewModel = viewModel(factory = appFactory { app, _, _ -> SettingsViewModel(app) })
    val s by vm.state.collectAsState()
    val ctx = LocalContext.current
    var langDialog by remember { mutableStateOf(false) }
    var editShop by remember { mutableStateOf(false) }
    val agentsMsg = stringResource(R.string.agents_ran)
    val demoMsg = stringResource(R.string.demo_loaded)
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { DemoBus.replayUri = uri; DemoBus.replayRequested = true; nav.navigate(Routes.VOICE) }
    }
    val lang = LanguageSwitcher.current()
    Column(Modifier.fillMaxSize().background(DsColors.Bg)) {
        DsTopBar(stringResource(R.string.settings), nav = NavIcon.Back, onNav = { nav.popBackStack() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            DsCard(Modifier.fillMaxWidth(), onClick = { editShop = true }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Monogram(48.dp)
                    Column(Modifier.weight(1f)) {
                        Text(s.shop?.name ?: "DukanSaathi", style = Ds.type.h3)
                        Text(listOfNotNull(s.shop?.ownerName?.ifBlank { null }, s.shop?.phone?.ifBlank { null }?.let { Fmt.phoneMasked(it, s.hideNumbers) }).joinToString(" · "), style = Ds.type.xs.copy(color = DsColors.Ink2))
                    }
                    Icon(DsIcons.Pencil, null, tint = DsColors.Ink2, modifier = Modifier.size(20.dp))
                }
            }
            Section(stringResource(R.string.language)) {
                SettingRow(DsIcons.Globe, stringResource(R.string.app_language), if (lang == AppLanguage.URDU) "اردو" else "English", onClick = { langDialog = true })
                SettingRow(DsIcons.Mic, stringResource(R.string.voice_recording_mode), stringResource(if (s.voiceEngine == VoiceEngine.RECORD) R.string.voice_mode_record else R.string.voice_mode_live), divider = false,
                    trailing = { DsSwitch(s.voiceEngine == VoiceEngine.RECORD) { vm.setVoiceEngine(if (it) VoiceEngine.RECORD else VoiceEngine.LIVE) } })
            }
            Section(stringResource(R.string.notifications)) {
                SettingRow(DsIcons.Bell, stringResource(R.string.morning_briefing), s.shop?.let { stringResource(R.string.daily_at, Fmt.clock((it.openMinutes - 60).coerceAtLeast(0))) }, trailing = { DsSwitch(s.briefing, vm::setBriefing) })
                SettingRow(DsIcons.Calendar, stringResource(R.string.promise_reminders), stringResource(R.string.promise_reminders_sub), trailing = { DsSwitch(s.promises, vm::setPromises) })
                SettingRow(DsIcons.Box, stringResource(R.string.low_stock_alert), divider = false, trailing = { DsSwitch(s.lowStock, vm::setLowStock) })
            }
            Section(stringResource(R.string.data)) {
                SettingRow(DsIcons.Sync, stringResource(R.string.data_sync), if (!s.backendConfigured) stringResource(R.string.server_not_set) else s.sync?.lastSuccessAt?.takeIf { it > 0 }?.let { stringResource(R.string.last_sync_at, Fmt.time(it)) } ?: stringResource(R.string.never_synced), onClick = { nav.navigate(Routes.SYNC) })
                SettingRow(DsIcons.Shield, stringResource(R.string.privacy_data), divider = false, onClick = { nav.navigate(Routes.PRIVACY) })
            }
            Section(stringResource(R.string.demo_controls)) {
                SettingRow(DsIcons.Bulb, stringResource(R.string.run_agents_now), stringResource(R.string.run_agents_sub), onClick = { vm.runAgentsNow { n -> UndoController.show(String.format(java.util.Locale.US, agentsMsg, n)) } })
                SettingRow(DsIcons.Calendar, stringResource(R.string.demo_date_plus), stringResource(R.string.demo_date_now, Fmt.longDate(s.today, lang == AppLanguage.URDU), s.demoOffset), onClick = { vm.demoNextDay() },
                    trailing = { if (s.demoOffset > 0) DsButton(stringResource(R.string.reset), { vm.demoResetDate() }, kind = BtnKind.Text) })
                SettingRow(DsIcons.Play, stringResource(R.string.replay_audio), stringResource(R.string.replay_audio_sub), onClick = { pickAudio.launch(arrayOf("audio/*")) },
                    trailing = { DsButton(stringResource(R.string.last_recording), { DemoBus.replayUri = null; DemoBus.replayRequested = true; nav.navigate(Routes.VOICE) }, kind = BtnKind.Text) })
                SettingRow(DsIcons.Store, stringResource(R.string.load_demo_shop), stringResource(R.string.load_demo_sub), divider = false, onClick = { vm.loadDemoData { UndoController.show(demoMsg) } })
            }
            Text("DukanSaathi ${BuildConfig.VERSION_NAME}", style = Ds.type.xs.copy(color = DsColors.Ink3), modifier = Modifier.padding(vertical = 20.dp))
        }
    }
    if (langDialog) AlertDialog(
        onDismissRequest = { langDialog = false }, containerColor = DsColors.Surface, shape = RoundedCornerShape(16.dp),
        title = { Text(stringResource(R.string.app_language), style = Ds.type.h2) },
        text = {
            Column {
                listOf(AppLanguage.URDU, AppLanguage.ENGLISH).forEach { l ->
                    Row(Modifier.fillMaxWidth().height(56.dp).clickable { langDialog = false; LanguageSwitcher.apply(l) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        DsRadio(l == lang)
                        if (l == AppLanguage.URDU) UrduText("اردو", style = Ds.type.urduLarge) else Text("English", style = Ds.type.body1)
                    }
                }
            }
        },
        confirmButton = { TextButton({ langDialog = false }) { Text(stringResource(R.string.ok), color = DsColors.Primary) } },
    )
    if (editShop) {
        var name by remember { mutableStateOf(s.shop?.name ?: "") }
        var area by remember { mutableStateOf(s.shop?.area ?: "") }
        var owner by remember { mutableStateOf(s.shop?.ownerName ?: "") }
        var phone by remember { mutableStateOf(s.shop?.phone ?: "") }
        val phoneOk = com.dukansaathi.app.domain.validation.EntryValidator.isValidPhone(phone)
        AlertDialog(
            onDismissRequest = { editShop = false }, containerColor = DsColors.Surface, shape = RoundedCornerShape(16.dp),
            title = { Text(stringResource(R.string.shop_profile), style = Ds.type.h2) },
            text = {
                Column {
                    DsTextField(name, { name = it }, stringResource(R.string.shop_name), error = if (name.isBlank()) stringResource(R.string.err_required) else null)
                    Spacer(Modifier.height(8.dp)); DsTextField(area, { area = it }, stringResource(R.string.shop_area))
                    Spacer(Modifier.height(8.dp)); DsTextField(owner, { owner = it }, stringResource(R.string.owner_name))
                    Spacer(Modifier.height(8.dp)); DsTextField(phone, { phone = it }, stringResource(R.string.phone), keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone, error = if (!phoneOk) stringResource(R.string.err_phone) else null)
                }
            },
            confirmButton = { TextButton({ if (name.isNotBlank() && phoneOk) { vm.saveShop(name, area, owner, phone); editShop = false } }) { Text(stringResource(R.string.save), color = DsColors.Primary) } },
            dismissButton = { TextButton({ editShop = false }) { Text(stringResource(R.string.cancel), color = DsColors.Primary) } },
        )
    }
}

@Composable
fun PrivacyScreen(nav: NavHostController) {
    val vm: SettingsViewModel = viewModel(factory = appFactory { app, _, _ -> SettingsViewModel(app) })
    val s by vm.state.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(DsColors.Bg)) {
        DsTopBar(stringResource(R.string.privacy_data), nav = NavIcon.Back, onNav = { nav.popBackStack() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            SoftCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) { Text(stringResource(R.string.privacy_intro), style = Ds.type.sm) }
            Section(stringResource(R.string.security)) {
                SettingRow(DsIcons.Lock, stringResource(R.string.app_lock), stringResource(R.string.app_lock_sub), trailing = { DsSwitch(s.appLock, vm::setAppLock) })
                SettingRow(DsIcons.Eye, stringResource(R.string.hide_numbers), Fmt.phoneMasked("03217123414", true), divider = false, trailing = { DsSwitch(s.hideNumbers, vm::setHideNumbers) })
            }
            Section(stringResource(R.string.voice)) {
                SettingRow(DsIcons.Mic, stringResource(R.string.keep_recordings), stringResource(R.string.keep_recordings_sub), trailing = { DsSwitch(s.keepRecordings, vm::setKeepRecordings) })
                SettingRow(DsIcons.Cloudok, stringResource(R.string.audio_wifi_only), divider = false, trailing = { DsSwitch(s.wifiAudio, vm::setWifiAudio) })
            }
            Section(stringResource(R.string.your_data)) {
                SettingRow(DsIcons.Download, stringResource(R.string.download_data), stringResource(R.string.download_data_sub), onClick = {
                    scope.launch { runCatching { ctx.startActivity(vm.exportCsv(ctx)) } }
                })
                SettingRow(DsIcons.Trash, stringResource(R.string.delete_all), stringResource(R.string.cannot_undo), divider = false, danger = true, onClick = { confirmDelete = true })
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false }, containerColor = DsColors.Surface, shape = RoundedCornerShape(16.dp),
        title = { Text(stringResource(R.string.delete_all_q), style = Ds.type.h2) },
        text = { Text(stringResource(R.string.delete_all_body), style = Ds.type.sm.copy(color = DsColors.Ink2)) },
        confirmButton = { TextButton({ confirmDelete = false; vm.deleteAll { nav.navigate(Routes.WELCOME) { popUpTo(0) } } }) { Text(stringResource(R.string.delete), color = DsColors.CritInk) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel), color = DsColors.Primary) } },
    )
}

@Composable
fun SyncScreen(nav: NavHostController) {
    val vm: SettingsViewModel = viewModel(factory = appFactory { app, _, _ -> SettingsViewModel(app) })
    val s by vm.state.collectAsState()
    val app = LocalContext.current.applicationContext as DukanSaathiApp
    val pending by app.container.syncRepository.pendingTxns.collectAsState(initial = emptyList())
    Column(Modifier.fillMaxSize().background(DsColors.Bg)) {
        DsTopBar(stringResource(R.string.data_sync), nav = NavIcon.Back, onNav = { nav.popBackStack() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            val err = s.sync?.lastError
            when {
                !s.backendConfigured -> SoftCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { LeadIcon(DsIcons.Data); Column { Text(stringResource(R.string.server_not_set), style = Ds.type.h3); Text(stringResource(R.string.server_not_set_body), style = Ds.type.sm.copy(color = DsColors.Ink2)) } }
                }
                err != null && pending.isNotEmpty() -> DsCard(Modifier.fillMaxWidth(), borderColor = DsColors.CritSoft) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LeadIcon(DsIcons.Alert, Tone.Critical)
                        Column { Text(stringResource(R.string.sync_failed), style = Ds.type.h3); Text(stringResource(R.string.sync_failed_body), style = Ds.type.sm.copy(color = DsColors.Ink2)) }
                    }
                    DsButton(stringResource(R.string.try_again), { vm.syncNow() }, Modifier.fillMaxWidth().padding(top = 16.dp), icon = DsIcons.Refresh, enabled = !s.syncing && s.online)
                    Text(stringResource(R.string.auto_retry, s.sync?.attempts ?: 0), style = Ds.type.xs.copy(color = DsColors.Ink2), modifier = Modifier.padding(top = 8.dp))
                }
                pending.isEmpty() -> DsCard(Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { LeadIcon(DsIcons.Cloudok, Tone.Brand); Text(stringResource(R.string.all_synced), style = Ds.type.h3) }
                }
                else -> DsCard(Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        LeadIcon(DsIcons.Clock, Tone.Warning)
                        Text(stringResource(R.string.pending_sync_count, pending.size), style = Ds.type.h3, modifier = Modifier.weight(1f))
                    }
                    DsButton(stringResource(R.string.sync_now), { vm.syncNow() }, Modifier.fillMaxWidth().padding(top = 12.dp), icon = DsIcons.Sync, enabled = !s.syncing && s.online)
                }
            }
            if (pending.isNotEmpty()) {
                Text(stringResource(R.string.pending_entries, pending.size), style = Ds.type.label, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                DsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp)) {
                    pending.forEachIndexed { i, t -> TxnRow(t, t.customerId?.let { s.customerNames[it] }, showDivider = i < pending.lastIndex, synced = if (err != null) null else false, failed = err != null) }
                }
            }
            SoftCard(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                Row { Text(stringResource(R.string.last_success), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.weight(1f)); Text(s.sync?.lastSuccessAt?.takeIf { it > 0 }?.let { Fmt.time(it) } ?: "—", style = Ds.type.sm) }
                Row(Modifier.padding(top = 4.dp)) { Text(stringResource(R.string.entries_on_phone), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.weight(1f)); Text("${s.total}", style = Ds.type.sm) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
