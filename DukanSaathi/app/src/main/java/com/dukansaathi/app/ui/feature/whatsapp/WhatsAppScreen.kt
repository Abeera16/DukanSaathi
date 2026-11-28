package com.dukansaathi.app.ui.feature.whatsapp

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.Avatar
import com.dukansaathi.app.core.designsystem.BtnSize
import com.dukansaathi.app.core.designsystem.Divider
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsChip
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsSwitch
import com.dukansaathi.app.core.designsystem.DsTextField
import com.dukansaathi.app.core.designsystem.DsTopBar
import com.dukansaathi.app.core.designsystem.NavIcon
import com.dukansaathi.app.core.designsystem.Nastaliq
import com.dukansaathi.app.core.designsystem.Segmented
import com.dukansaathi.app.domain.ledger.Ledger
import com.dukansaathi.app.domain.model.AppLanguage
import com.dukansaathi.app.domain.model.Customer
import com.dukansaathi.app.domain.money.Money
import com.dukansaathi.app.domain.validation.EntryValidator
import com.dukansaathi.app.domain.whatsapp.ReminderMessageBuilder
import com.dukansaathi.app.domain.whatsapp.Tone
import com.dukansaathi.app.ui.common.Fmt
import com.dukansaathi.app.ui.common.UndoController
import com.dukansaathi.app.ui.common.appFactory
import com.dukansaathi.app.ui.feature.onboarding.LanguageSwitcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WaState(
    val customer: Customer? = null,
    val balance: Long = 0,
    val days: Int? = null,
    val shopName: String = "DukanSaathi",
    val owner: String = "",
    val language: AppLanguage = AppLanguage.ENGLISH,
    val tone: Tone = Tone.POLITE,
    val includeAmount: Boolean = true,
    val message: String = "",
    val edited: Boolean = false,
    val awaitingReturn: Boolean = false,
    val askSent: Boolean = false,
    val hideNumbers: Boolean = true,
)

class WhatsAppViewModel(app: DukanSaathiApp, handle: SavedStateHandle) : ViewModel() {
    private val c = app.container
    private val id: Long = handle.get<Long>("customerId") ?: -1
    private val _state = MutableStateFlow(WaState(language = LanguageSwitcher.current(), hideNumbers = c.prefs.hideNumbers))
    val state: StateFlow<WaState> = _state

    init {
        viewModelScope.launch {
            c.snapshotRepository.snapshot.collect { snap ->
                val cu = snap.customers.firstOrNull { it.id == id }
                val tx = snap.txns.filter { it.customerId == id }
                _state.update { s ->
                    regenerate(s.copy(customer = cu, balance = Ledger.balance(tx), days = Ledger.daysOutstanding(tx, snap.today), shopName = snap.shop?.name ?: "DukanSaathi", owner = snap.shop?.ownerName ?: ""))
                }
            }
        }
    }

    private fun regenerate(s: WaState): WaState =
        if (s.edited || s.customer == null) s
        else s.copy(message = ReminderMessageBuilder.build(s.customer.name, s.balance, s.shopName, s.owner, s.language, s.tone, s.includeAmount))

    fun setLanguage(l: AppLanguage) = _state.update { regenerate(it.copy(language = l, edited = false)) }
    fun setTone(t: Tone) = _state.update { regenerate(it.copy(tone = t, edited = false)) }
    fun setInclude(b: Boolean) = _state.update { regenerate(it.copy(includeAmount = b, edited = false)) }
    fun editMessage(m: String) = _state.update { it.copy(message = m, edited = true) }

    fun opened() = _state.update { it.copy(awaitingReturn = true) }
    fun onResume() = _state.update { if (it.awaitingReturn) it.copy(awaitingReturn = false, askSent = true) else it }
    fun dismissAsk() = _state.update { it.copy(askSent = false) }

    fun confirmSent(msg: String) = viewModelScope.launch {
        c.reminderRepository.logWhatsAppReminder(id)
        _state.update { it.copy(askSent = false) }
        UndoController.show(msg)
    }
}

/** Opens WhatsApp (or WhatsApp Business) with the message prefilled. Falls back to the share sheet. */
fun openWhatsApp(context: Context, phone: String?, message: String): Boolean {
    val link = ReminderMessageBuilder.waLink(phone?.let { EntryValidator.toInternational(it) }, message)
    for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(pkg)); return true
        } catch (_: ActivityNotFoundException) { }
    }
    return try {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message), null)); true
    } catch (_: ActivityNotFoundException) { false }
}

@Composable
fun WhatsAppScreen(nav: NavHostController) {
    val vm: WhatsAppViewModel = viewModel(factory = appFactory { app, _, h -> WhatsAppViewModel(app, h) })
    val s by vm.state.collectAsState()
    val ctx = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }
    val loggedMsg = stringResource(R.string.reminder_logged)
    val cu = s.customer
    Column(Modifier.fillMaxSize().background(DsColors.Bg).imePadding()) {
        DsTopBar(stringResource(R.string.remind), subtitle = stringResource(R.string.whatsapp_message), nav = NavIcon.Back, onNav = { nav.popBackStack() })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (cu != null) DsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Avatar(cu.name)
                    Column {
                        Text(cu.name, style = Ds.type.h3)
                        Text(listOfNotNull(Fmt.phoneMasked(cu.phone, s.hideNumbers).ifBlank { null }, Money.format(s.balance), s.days?.let { stringResource(R.string.days_n, it) }).joinToString(" · "), style = Ds.type.xs.copy(color = DsColors.Ink2))
                    }
                }
            }
            Segmented(listOf(AppLanguage.URDU to "اردو", AppLanguage.ENGLISH to "English"), s.language, vm::setLanguage, Modifier.padding(top = 12.dp), urduLabels = setOf(AppLanguage.URDU))
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DsChip(stringResource(R.string.tone_polite), s.tone == Tone.POLITE, { vm.setTone(Tone.POLITE) })
                DsChip(stringResource(R.string.tone_direct), s.tone == Tone.DIRECT, { vm.setTone(Tone.DIRECT) })
                DsChip(stringResource(R.string.tone_amount), s.tone == Tone.AMOUNT_ONLY, { vm.setTone(Tone.AMOUNT_ONLY) })
            }
            val urduMsg = s.language == AppLanguage.URDU
            DsTextField(
                s.message, vm::editMessage, stringResource(R.string.message_editable), Modifier.padding(top = 12.dp), singleLine = false, minLines = 4,
                imeAction = androidx.compose.ui.text.input.ImeAction.Default,
            )
            if (urduMsg) Text(s.message, style = Ds.type.urduText.copy(fontFamily = Nastaliq, textDirection = TextDirection.Rtl), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.include_amount), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.weight(1f))
                DsSwitch(s.includeAmount, vm::setInclude)
            }
        }
        Divider()
        Column(Modifier.fillMaxWidth().background(DsColors.Surface).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            DsButton(stringResource(R.string.open_whatsapp), {
                if (openWhatsApp(ctx, cu?.phone, s.message)) vm.opened()
            }, Modifier.fillMaxWidth(), size = BtnSize.Large, icon = DsIcons.ExternalLink, enabled = s.message.isNotBlank())
            Text(stringResource(R.string.whatsapp_hint), style = Ds.type.xs.copy(color = DsColors.Ink2), modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
    if (s.askSent) AlertDialog(
        onDismissRequest = vm::dismissAsk, containerColor = DsColors.Surface, shape = RoundedCornerShape(16.dp),
        title = { Text(stringResource(R.string.was_sent_title), style = Ds.type.h2) },
        text = { Text(stringResource(R.string.was_sent_body, cu?.name ?: ""), style = Ds.type.sm.copy(color = DsColors.Ink2)) },
        confirmButton = { TextButton({ vm.confirmSent(loggedMsg); nav.popBackStack() }) { Text(stringResource(R.string.yes_sent), color = DsColors.Primary) } },
        dismissButton = { TextButton(vm::dismissAsk) { Text(stringResource(R.string.not_sent), color = DsColors.Primary) } },
    )
}
