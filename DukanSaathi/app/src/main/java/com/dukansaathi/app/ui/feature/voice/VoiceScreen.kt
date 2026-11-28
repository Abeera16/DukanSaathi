package com.dukansaathi.app.ui.feature.voice

import android.Manifest
import android.app.DatePickerDialog
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.Avatar
import com.dukansaathi.app.core.designsystem.BtnKind
import com.dukansaathi.app.core.designsystem.BtnSize
import com.dukansaathi.app.core.designsystem.Divider
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsBadge
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsTextField
import com.dukansaathi.app.core.designsystem.DsTopBar
import com.dukansaathi.app.core.designsystem.IconBtn
import com.dukansaathi.app.core.designsystem.LeadIcon
import com.dukansaathi.app.core.designsystem.MicButton
import com.dukansaathi.app.core.designsystem.NavIcon
import com.dukansaathi.app.core.designsystem.QtyStepper
import com.dukansaathi.app.core.designsystem.SoftCard
import com.dukansaathi.app.core.designsystem.Stepper
import com.dukansaathi.app.core.designsystem.StatusDot
import com.dukansaathi.app.core.designsystem.Tone
import com.dukansaathi.app.core.designsystem.UrduText
import com.dukansaathi.app.core.designsystem.Waveform
import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.domain.money.Money
import com.dukansaathi.app.domain.nlu.FollowUp
import com.dukansaathi.app.domain.nlu.Proposal
import com.dukansaathi.app.domain.nlu.TextNormalizer
import com.dukansaathi.app.ui.common.ConfirmModel
import com.dukansaathi.app.ui.common.ConfirmSheet
import com.dukansaathi.app.ui.common.CustomerPickerSheet
import com.dukansaathi.app.ui.common.Fmt
import com.dukansaathi.app.ui.common.ProductPickerSheet
import com.dukansaathi.app.ui.common.UndoController
import com.dukansaathi.app.ui.common.appFactory
import com.dukansaathi.app.ui.common.txnTypeLabel
import com.dukansaathi.app.ui.navigation.Routes
import java.time.LocalDate

private fun hasUrdu(t: String) = t.any { it in '؀'..'ۿ' }

@Composable
fun VoiceScreen(nav: NavHostController) {
    val vm: VoiceViewModel = viewModel(factory = appFactory { app, _, _ -> VoiceViewModel(app) })
    val s by vm.state.collectAsState()
    val ctx = LocalContext.current
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) vm.start() }
    fun startWithPermission(answering: Boolean = false) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.start(answering)
        else perm.launch(Manifest.permission.RECORD_AUDIO)
    }
    LaunchedEffect(Unit) {
        if (com.dukansaathi.app.ui.feature.settings.DemoBus.replayRequested) {
            com.dukansaathi.app.ui.feature.settings.DemoBus.replayRequested = false
            vm.replay(com.dukansaathi.app.ui.feature.settings.DemoBus.replayUri)
            com.dukansaathi.app.ui.feature.settings.DemoBus.replayUri = null
        } else if (s.phase == VoicePhase.Idle) startWithPermission()
    }
    var pickCustomer by remember { mutableStateOf(false) }
    var pickProduct by remember { mutableStateOf(false) }
    val savedMsg = stringResource(R.string.saved_entry)

    Column(Modifier.fillMaxSize().background(DsColors.Bg).imePadding()) {
        DsTopBar(
            title = stringResource(if (s.phase == VoicePhase.Proposal) R.string.understood_this else R.string.voice_entry),
            nav = NavIcon.Close, onNav = { vm.cancel(); nav.popBackStack() },
            actions = { IconBtn(DsIcons.Keyboard, stringResource(R.string.manual_entry), { vm.cancel(); nav.navigate(Routes.entry()) { popUpTo(Routes.VOICE) { inclusive = true } } }) },
        )
        when (s.phase) {
            VoicePhase.Idle, VoicePhase.Listening, VoicePhase.Processing -> ListeningBody(s, onPress = { startWithPermission(s.answering) }, onRelease = vm::stop)
            VoicePhase.FollowUp -> FollowUpBody(s, vm, onPress = { startWithPermission(true) }, onRelease = vm::stop, onPickCustomer = { pickCustomer = true })
            VoicePhase.Proposal -> ProposalBody(s, vm, onRetry = { vm.discard(); startWithPermission() }, onPickCustomer = { pickCustomer = true }, onPickProduct = { pickProduct = true })
            VoicePhase.Error -> ErrorBody(s, onRetry = { startWithPermission() }, onType = { nav.navigate(Routes.entry()) { popUpTo(Routes.VOICE) { inclusive = true } } })
        }
    }

    if (pickCustomer) CustomerPickerSheet(
        s.customers, s.customers.associate { it.id to s.balanceOf(it.id) },
        onPick = { vm.pickCustomer(it); pickCustomer = false }, onNew = { vm.newCustomer(it); pickCustomer = false }, onDismiss = { pickCustomer = false },
    )
    if (pickProduct) ProductPickerSheet(s.products, onPick = {
        val p = s.proposal
        if (p?.type == TxnType.STOCK_IN || p?.type == TxnType.LOST_DEMAND) vm.setProduct(it, it.name) else vm.addItem(it)
        pickProduct = false
    }, onDismiss = { pickProduct = false }, onNew = { name -> vm.setProduct(null, name); pickProduct = false })

    val p = s.proposal
    if (s.confirmOpen && p != null && p.type != null) {
        ConfirmSheet(confirmModel(p, s), s.saving,
            onYes = { vm.save { customerId, txnId ->
                UndoController.show(savedMsg, txnId)
                if (customerId != null) nav.navigate(Routes.customer(customerId)) { popUpTo(Routes.VOICE) { inclusive = true } }
                else nav.popBackStack()
            } },
            onNo = { vm.discard(); nav.popBackStack() },
            onEdit = { vm.closeConfirm() })
    }
}

@Composable
private fun confirmModel(p: Proposal, s: VoiceState): ConfirmModel {
    val type = p.type ?: TxnType.SALE
    val before = s.balanceOf(p.customer?.id)
    val after = when (type) { TxnType.CREDIT -> before + p.amount; TxnType.PAYMENT -> before - p.amount; else -> before }
    val customerName = p.customer?.let { listOf(it.name, it.locality).filter(String::isNotBlank).joinToString(" · ") } ?: p.newCustomerName?.let { "$it (${stringResource(R.string.new_word)})" }
    return ConfirmModel(
        type = type,
        customer = customerName,
        goods = when (type) {
            TxnType.STOCK_IN, TxnType.LOST_DEMAND -> p.productName?.let { "$it × ${Money.qty(p.quantity)}" }
            else -> p.items.joinToString(", ") { "${it.name.substringBefore(" (")} ${Money.qty(it.quantity)} ${it.unit}" }.ifBlank { null }
        },
        amount = if (type == TxnType.STOCK_IN || type == TxnType.LOST_DEMAND) null else Money.format(p.amount),
        khata = if (type == TxnType.CREDIT || type == TxnType.PAYMENT) "${Money.format(before)} → ${Money.format(after)}" else null,
        stock = when (type) {
            TxnType.SALE, TxnType.CREDIT -> p.items.joinToString(" · ") { "${it.name.substringBefore(' ')} −${Money.qty(it.quantity)}" }.ifBlank { null }
            TxnType.STOCK_IN -> "${p.productName} +${Money.qty(p.quantity)}"
            else -> null
        },
        promise = s.promiseDay?.let { Fmt.day(it) },
    )
}

@Composable
private fun TranscriptLines(text: String) {
    if (hasUrdu(text)) {
        UrduText(text, Modifier.fillMaxWidth(), style = Ds.type.urduLarge, align = TextAlign.Start)
        val roman = TextNormalizer.normalize(text).replaceFirstChar { it.uppercase() }
        Text(roman, style = Ds.type.sm.copy(color = DsColors.Ink2))
    } else Text(text, style = Ds.type.body1)
}

@Composable
private fun ListeningBody(s: VoiceState, onPress: () -> Unit, onRelease: () -> Unit) {
    val listening = s.phase == VoicePhase.Listening
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (listening) StatusDot(DsColors.Crit)
            Text(stringResource(when (s.phase) { VoicePhase.Listening -> R.string.listening; VoicePhase.Processing -> R.string.processing; else -> R.string.hold_to_speak }), style = Ds.type.h3, modifier = Modifier.weight(1f))
            if (listening) Text(String.format(java.util.Locale.US, "%d:%02d", s.seconds / 60, s.seconds % 60), style = Ds.type.sm.copy(color = DsColors.Ink2))
        }
        if (s.phase == VoicePhase.Processing) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = DsColors.Primary, trackColor = DsColors.Surface3)
        DsCard(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 120.dp)) {
            Text(stringResource(R.string.you_said), style = Ds.type.label)
            Spacer(Modifier.height(4.dp))
            if (s.partial.isBlank()) Text(stringResource(R.string.voice_example), style = Ds.type.body1.copy(color = DsColors.Ink3)) else TranscriptLines(s.partial)
        }
        Spacer(Modifier.weight(1f))
        Waveform(s.levels, active = listening)
        Column(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 22.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            MicButton(size = 88.dp, recording = listening, onPress = onPress, onRelease = onRelease, contentDescription = stringResource(R.string.mic_hint))
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.release_to_stop), style = Ds.type.sm.copy(color = DsColors.Ink2), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun FollowUpBody(s: VoiceState, vm: VoiceViewModel, onPress: () -> Unit, onRelease: () -> Unit, onPickCustomer: () -> Unit) {
    val p = s.proposal ?: return
    var typed by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            // user bubble
            Column(Modifier.padding(start = 36.dp, top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)).background(DsColors.Surface).padding(horizontal = 14.dp, vertical = 10.dp)) {
                TranscriptLines(p.transcript)
            }
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LeadIcon(DsIcons.Help, Tone.Brand, size = 28.dp)
                Text(stringResource(R.string.one_question), style = Ds.type.label)
            }
            val question = when (val f = p.followUp) {
                is FollowUp.ChooseCustomer -> stringResource(R.string.q_which_customer, f.spokenName.replaceFirstChar { it.uppercase() })
                is FollowUp.AskCustomer -> stringResource(R.string.q_customer)
                FollowUp.AskAmount -> stringResource(R.string.q_amount)
                FollowUp.AskType -> stringResource(R.string.q_type)
                FollowUp.AskProduct -> stringResource(R.string.q_product)
                null -> ""
            }
            Column(Modifier.padding(end = 36.dp, top = 8.dp).clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)).background(DsColors.PrimarySoft).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(question, style = Ds.type.h3.copy(color = DsColors.Primary))
                if (p.followUp is FollowUp.ChooseCustomer) UrduText(stringResource(R.string.q_which_customer_ur), color = DsColors.Primary)
            }
            Spacer(Modifier.height(12.dp))
            when (val f = p.followUp) {
                is FollowUp.ChooseCustomer -> {
                    f.candidates.forEach { cu ->
                        DsCard(Modifier.fillMaxWidth().padding(bottom = 8.dp), padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp), onClick = { vm.pickCustomer(cu) }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Avatar(cu.name)
                                Column(Modifier.weight(1f)) {
                                    Text(cu.name, style = Ds.type.h3)
                                    Text(listOf(cu.locality, stringResource(R.string.balance_short, Money.format(s.balanceOf(cu.id)))).filter(String::isNotBlank).joinToString(" · "), style = Ds.type.xs.copy(color = DsColors.Ink2))
                                }
                                Icon(DsIcons.ChevronRight, null, tint = DsColors.Ink2, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                    DsButton(stringResource(R.string.new_customer), { vm.newCustomer(f.spokenName.replaceFirstChar { it.uppercase() }) }, Modifier.fillMaxWidth(), BtnKind.Outline, icon = DsIcons.Plus)
                }
                is FollowUp.AskCustomer -> DsButton(stringResource(R.string.choose_customer), onPickCustomer, Modifier.fillMaxWidth(), BtnKind.Outline, icon = DsIcons.User)
                FollowUp.AskType -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(TxnType.SALE, TxnType.CREDIT, TxnType.PAYMENT).forEach { t -> DsButton(txnTypeLabel(t), { vm.setType(t) }, Modifier.weight(1f), BtnKind.Outline, BtnSize.Small) }
                }
                else -> {
                    DsTextField(typed, { typed = it }, stringResource(R.string.type_answer), keyboardType = if (p.followUp == FollowUp.AskAmount) androidx.compose.ui.text.input.KeyboardType.Number else androidx.compose.ui.text.input.KeyboardType.Text,
                        imeAction = androidx.compose.ui.text.input.ImeAction.Done, onIme = { if (typed.isNotBlank()) vm.answerText(typed) })
                    DsButton(stringResource(R.string.next), { if (typed.isNotBlank()) vm.answerText(typed) }, Modifier.fillMaxWidth().padding(top = 8.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Divider()
        Row(Modifier.fillMaxWidth().background(DsColors.Surface).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MicButton(size = 56.dp, recording = s.phase == VoicePhase.Listening, onPress = onPress, onRelease = onRelease, contentDescription = stringResource(R.string.mic_hint))
            Text(stringResource(R.string.answer_by_voice), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ProposalBody(s: VoiceState, vm: VoiceViewModel, onRetry: () -> Unit, onPickCustomer: () -> Unit, onPickProduct: () -> Unit) {
    val p = s.proposal ?: return
    val type = p.type ?: TxnType.SALE
    val ctx = LocalContext.current
    var typeMenu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text("“${p.transcript}”", style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.padding(top = 4.dp))
            DsCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    DsBadge(txnTypeLabel(type), if (type == TxnType.CREDIT) Tone.Critical else if (type == TxnType.LOST_DEMAND) Tone.Warning else Tone.Brand,
                        when (type) { TxnType.CREDIT -> DsIcons.Credit; TxnType.PAYMENT -> DsIcons.Cash; TxnType.STOCK_IN -> DsIcons.Box; TxnType.LOST_DEMAND -> DsIcons.Lost; else -> DsIcons.Receipt })
                    Spacer(Modifier.weight(1f))
                    Box {
                        DsButton(stringResource(R.string.change), { typeMenu = true }, kind = BtnKind.Text, size = BtnSize.Small, icon = DsIcons.Pencil)
                        DropdownMenu(typeMenu, { typeMenu = false }) {
                            listOf(TxnType.SALE, TxnType.CREDIT, TxnType.PAYMENT, TxnType.STOCK_IN, TxnType.LOST_DEMAND).forEach { t ->
                                DropdownMenuItem(text = { Text(txnTypeLabel(t)) }, onClick = { vm.setType(t); typeMenu = false })
                            }
                        }
                    }
                }
                if (type == TxnType.CREDIT || type == TxnType.PAYMENT || p.customer != null) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp).clickable(onClick = onPickCustomer), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(p.customer?.name ?: p.newCustomerName ?: "?")
                        Column(Modifier.weight(1f)) {
                            Text(p.customer?.name ?: p.newCustomerName ?: stringResource(R.string.choose_customer), style = Ds.type.h3)
                            Text(p.customer?.let { listOf(it.locality, Fmt.phoneMasked(it.phone, true)).filter(String::isNotBlank).joinToString(" · ") } ?: stringResource(R.string.new_customer), style = Ds.type.xs.copy(color = DsColors.Ink2))
                        }
                        Icon(DsIcons.ChevronRight, null, tint = DsColors.Ink2, modifier = Modifier.size(20.dp))
                    }
                }
                Divider(Modifier.padding(vertical = 12.dp))
                if (type == TxnType.STOCK_IN || type == TxnType.LOST_DEMAND) {
                    Row(Modifier.fillMaxWidth().clickable(onClick = onPickProduct).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(p.productName ?: stringResource(R.string.choose_product), style = Ds.type.h3, modifier = Modifier.weight(1f))
                        Icon(DsIcons.ChevronDown, null, tint = DsColors.Ink2)
                    }
                    Spacer(Modifier.height(8.dp))
                    Stepper(Money.qty(p.quantity), { vm.setQuantity(p.quantity - 1) }, { vm.setQuantity(p.quantity + 1) })
                } else {
                    p.items.forEachIndexed { i, li ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(li.name, style = Ds.type.h3)
                                Text("${Money.format(li.unitPrice)} / ${li.unit}", style = Ds.type.xs.copy(color = DsColors.Ink2))
                            }
                            QtyStepper(Money.qty(li.quantity), { if (li.quantity <= 1.0) vm.removeItem(i) else vm.changeQty(i, -1.0) }, { vm.changeQty(i, 1.0) })
                            Text(Money.format(li.total), style = Ds.type.num, modifier = Modifier.width(72.dp), textAlign = TextAlign.End)
                        }
                        Divider()
                    }
                    DsButton(stringResource(R.string.add_item), onPickProduct, kind = BtnKind.Text, size = BtnSize.Small, icon = DsIcons.Plus)
                    Divider(Modifier.padding(top = 6.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.total), style = Ds.type.h3, modifier = Modifier.weight(1f))
                        if (p.items.isEmpty()) {
                            DsTextField(if (p.amount > 0) p.amount.toString() else "", { vm.setAmount(it) }, stringResource(R.string.amount_rs), Modifier.width(150.dp), keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                        } else Text(Money.format(p.amount), style = Ds.type.big.copy(fontSize = Ds.type.h1.fontSize))
                    }
                }
            }
            if (type == TxnType.CREDIT || type == TxnType.PAYMENT) {
                val before = s.balanceOf(p.customer?.id)
                val after = if (type == TxnType.CREDIT) before + p.amount else before - p.amount
                SoftCard(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.khata_now), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.weight(1f))
                        Text("${Money.format(before)} → ${Money.format(after)}", style = Ds.type.sm)
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(stringResource(R.string.payback_promise), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.weight(1f))
                        Text(s.promiseDay?.let { Fmt.day(it) } ?: stringResource(R.string.add_date), style = Ds.type.sm.copy(color = DsColors.Primary),
                            modifier = Modifier.clickable {
                                val d = LocalDate.now().plusDays(7)
                                DatePickerDialog(ctx, { _, y, m, day -> vm.setPromise(LocalDate.of(y, m + 1, day).toEpochDay()) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
                            })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Divider()
        Row(Modifier.fillMaxWidth().background(DsColors.Surface).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DsButton(stringResource(R.string.again), onRetry, Modifier.weight(1f), BtnKind.Outline, icon = DsIcons.Mic)
            DsButton(stringResource(R.string.next_confirm), { vm.openConfirm() }, Modifier.weight(1.6f), enabled = p.followUp == null)
        }
    }
}

@Composable
private fun ErrorBody(s: VoiceState, onRetry: () -> Unit, onType: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        DsCard(Modifier.fillMaxWidth().padding(top = 8.dp), borderColor = DsColors.CritSoft) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LeadIcon(DsIcons.Alert, Tone.Critical)
                Column {
                    Text(stringResource(if (s.error == VoiceError.NoRecognizer) R.string.err_no_recognizer_title else R.string.err_voice_title), style = Ds.type.h3)
                    Text(stringResource(if (s.error == VoiceError.NoRecognizer) R.string.err_no_recognizer_body else R.string.err_voice_body), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.padding(top = 4.dp))
                }
            }
            if (s.partial.isNotBlank()) Text("… ${s.partial} …", style = Ds.type.sm.copy(color = DsColors.Ink3), modifier = Modifier.padding(top = 12.dp))
        }
        if (s.weakSignal) SoftCard(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(DsIcons.Cloudoff, null, tint = DsColors.Ink)
                Text(stringResource(R.string.weak_signal_saved), style = Ds.type.sm)
            }
        }
        Spacer(Modifier.weight(1f))
        Waveform(emptyList(), active = false)
        Column(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 20.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DsButton(stringResource(R.string.speak_again), onRetry, Modifier.fillMaxWidth(), size = BtnSize.Large, icon = DsIcons.Mic)
            DsButton(stringResource(R.string.type_entry), onType, Modifier.fillMaxWidth(), BtnKind.Outline, icon = DsIcons.Keyboard)
        }
    }
}

@Suppress("unused")
private val circle = CircleShape
