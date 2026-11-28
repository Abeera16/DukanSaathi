package com.dukansaathi.app.ui.feature.entry

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.Avatar
import com.dukansaathi.app.core.designsystem.BtnKind
import com.dukansaathi.app.core.designsystem.BtnSize
import com.dukansaathi.app.core.designsystem.Divider
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsChip
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsTextField
import com.dukansaathi.app.core.designsystem.IconBtn
import com.dukansaathi.app.core.designsystem.Segmented
import com.dukansaathi.app.core.designsystem.SoftCard
import com.dukansaathi.app.core.designsystem.Stepper
import com.dukansaathi.app.domain.model.PayMethod
import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.domain.money.Money
import com.dukansaathi.app.domain.validation.ErrorCode
import com.dukansaathi.app.domain.validation.Field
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

@Composable
fun errorText(errors: List<com.dukansaathi.app.domain.validation.FieldError>, field: Field): String? {
    val e = errors.firstOrNull { it.field == field } ?: return null
    return stringResource(
        when (e.code) {
            ErrorCode.REQUIRED -> R.string.err_required
            ErrorCode.MUST_BE_POSITIVE -> R.string.err_positive
            ErrorCode.TOO_LARGE -> R.string.err_too_large
            ErrorCode.INVALID_PHONE -> R.string.err_phone
            ErrorCode.DATE_IN_PAST -> R.string.err_past_date
            ErrorCode.NOT_A_NUMBER -> R.string.err_number
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualEntryScreen(nav: NavHostController) {
    val vm: EntryViewModel = viewModel(factory = appFactory { app, _, h -> EntryViewModel(app, h) })
    val s by vm.state.collectAsState()
    var pickCustomer by remember { mutableStateOf(false) }
    var pickProduct by remember { mutableStateOf(false) }
    val savedMsg = stringResource(R.string.saved_entry)
    val onSaved: (Long, Long?) -> Unit = { id, cid ->
        UndoController.show(savedMsg, id)
        nav.popBackStack()
        if (cid != null && (s.type == TxnType.CREDIT || s.type == TxnType.PAYMENT)) nav.navigate(Routes.customer(cid))
    }

    ModalBottomSheet(
        onDismissRequest = { nav.popBackStack() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DsColors.Surface,
    ) {
        Column(Modifier.fillMaxHeight(0.92f).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.new_entry), style = Ds.type.h2, modifier = Modifier.weight(1f))
                IconBtn(DsIcons.Close, stringResource(R.string.cd_close), { nav.popBackStack() })
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                TypeTiles(s.type) { vm.setType(it) }
                Spacer(Modifier.height(12.dp))
                when (s.type) {
                    TxnType.SALE -> SaleForm(s, vm) { pickProduct = true }
                    TxnType.CREDIT -> CreditForm(s, vm, { pickCustomer = true }, { pickProduct = true })
                    TxnType.PAYMENT -> PaymentForm(s, vm) { pickCustomer = true }
                    TxnType.STOCK_IN, TxnType.STOCK_ADJUST -> StockForm(s, vm) { pickProduct = true }
                    TxnType.LOST_DEMAND -> LostForm(s, vm, { pickProduct = true }, { pickCustomer = true })
                }
                Spacer(Modifier.height(16.dp))
            }
            Divider()
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DsButton(stringResource(R.string.cancel), { nav.popBackStack() }, Modifier.weight(1f), BtnKind.Outline)
                DsButton(
                    stringResource(if (s.type == TxnType.STOCK_IN || s.type == TxnType.LOST_DEMAND) R.string.save else R.string.next_confirm),
                    { vm.submit(onSaved) }, Modifier.weight(1.6f), enabled = !s.saving,
                )
            }
        }
    }

    if (pickCustomer) CustomerPickerSheet(
        s.snap?.customers ?: emptyList(), emptyMap(),
        onPick = { c -> vm.edit { it.copy(customer = c, newCustomerName = null) }; pickCustomer = false },
        onNew = { n -> vm.edit { it.copy(customer = null, newCustomerName = n) }; pickCustomer = false },
        onDismiss = { pickCustomer = false },
    )
    if (pickProduct) ProductPickerSheet(
        s.snap?.products ?: emptyList(),
        onPick = { p -> if (s.type == TxnType.SALE || s.type == TxnType.CREDIT) vm.addItem(p) else vm.pickProduct(p, p.name); pickProduct = false },
        onDismiss = { pickProduct = false },
        onNew = if (s.type == TxnType.STOCK_IN || s.type == TxnType.LOST_DEMAND) { n -> vm.pickProduct(null, n); pickProduct = false } else null,
    )
    if (s.confirmOpen) {
        val before = s.balance()
        val after = when (s.type) { TxnType.CREDIT -> before + s.amount; TxnType.PAYMENT -> before - s.amount; else -> before }
        ConfirmSheet(
            ConfirmModel(
                type = s.type,
                customer = s.customer?.name ?: s.newCustomerName,
                goods = s.items.joinToString(", ") { "${it.name} × ${Money.qty(it.quantity)}" }.ifBlank { null },
                amount = Money.format(s.amount),
                khata = if (s.type == TxnType.CREDIT || s.type == TxnType.PAYMENT) "${Money.format(before)} → ${Money.format(after)}" else null,
                stock = s.items.joinToString(" · ") { "${it.name.substringBefore(' ')} −${Money.qty(it.quantity)}" }.ifBlank { null },
                promise = s.promiseDay?.let { Fmt.day(it) },
            ),
            s.saving, onYes = { vm.save(onSaved) }, onNo = { nav.popBackStack() }, onEdit = { vm.closeConfirm() },
        )
    }
}

@Composable
private fun TypeTiles(selected: TxnType, onSelect: (TxnType) -> Unit) {
    val tiles = listOf(
        TxnType.SALE to DsIcons.Receipt, TxnType.CREDIT to DsIcons.Credit, TxnType.PAYMENT to DsIcons.Cash,
        TxnType.STOCK_IN to DsIcons.Box, TxnType.LOST_DEMAND to DsIcons.Lost,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        tiles.forEach { (t, icon) ->
            val on = t == selected || (t == TxnType.STOCK_IN && selected == TxnType.STOCK_ADJUST)
            Column(
                Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (on) DsColors.PrimarySoft else DsColors.Surface)
                    .then(if (on) Modifier else Modifier.border(1.dp, DsColors.LineStrong, RoundedCornerShape(12.dp)))
                    .clickable { onSelect(t) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Icon(icon, null, tint = if (on) DsColors.Primary else DsColors.Ink, modifier = Modifier.size(20.dp))
                Text(txnTypeLabel(t), style = Ds.type.xs.copy(fontWeight = FontWeight.Medium, color = if (on) DsColors.Primary else DsColors.Ink), maxLines = 1)
            }
        }
    }
}

@Composable
private fun MethodChips(s: EntryState, vm: EntryViewModel) {
    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(PayMethod.CASH to stringResource(R.string.method_cash), PayMethod.JAZZCASH to "JazzCash", PayMethod.EASYPAISA to "Easypaisa").forEach { (m, l) ->
            DsChip(l, s.method == m, { vm.edit { it.copy(method = m) } }, icon = if (m == PayMethod.CASH) DsIcons.Cash else null)
        }
    }
}

@Composable
private fun ItemsList(s: EntryState, vm: EntryViewModel, onAdd: () -> Unit) {
    DsTextField(
        value = s.items.joinToString(", ") { "${it.name} × ${Money.qty(it.quantity)}" }, onValueChange = {},
        label = stringResource(R.string.goods_optional), trailingIcon = DsIcons.Plus, onClick = onAdd,
        placeholder = stringResource(R.string.add_item), singleLine = false,
    )
    if (s.items.isNotEmpty()) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        s.items.forEachIndexed { i, li -> DsChip("${li.name.substringBefore(' ')} ×${Money.qty(li.quantity)}", true, { vm.removeItem(i) }, icon = DsIcons.Close) }
    }
}

@Composable
private fun SaleForm(s: EntryState, vm: EntryViewModel, onAdd: () -> Unit) {
    DsTextField(if (s.amountText.isBlank() && s.items.isNotEmpty()) s.itemsTotal.toString() else s.amountText, { v -> vm.edit { it.copy(amountText = v.filter(Char::isDigit)) } },
        stringResource(R.string.amount_rs), large = true, keyboardType = KeyboardType.Number,
        error = errorText(s.errors, Field.AMOUNT), helper = stringResource(R.string.amount_only_ok))
    Spacer(Modifier.height(8.dp))
    ItemsList(s, vm, onAdd)
    MethodChips(s, vm)
}

@Composable
private fun CustomerField(s: EntryState, onPick: () -> Unit) {
    DsTextField(s.customer?.name ?: s.newCustomerName ?: "", {}, stringResource(R.string.customer), trailingIcon = DsIcons.Search, onClick = onPick,
        placeholder = stringResource(R.string.search_customer), error = errorText(s.errors, Field.CUSTOMER),
        helper = s.customer?.let { stringResource(R.string.balance_short, Money.format(s.balance())) })
}

@Composable
private fun PromiseField(s: EntryState, vm: EntryViewModel, modifier: Modifier = Modifier, label: Int = R.string.promise) {
    val ctx = LocalContext.current
    DsTextField(s.promiseDay?.let { Fmt.longDate(it, false) } ?: "", {}, stringResource(label), modifier, placeholder = stringResource(R.string.date),
        trailingIcon = DsIcons.Calendar, error = errorText(s.errors, Field.DATE), onClick = {
            val d = LocalDate.now().plusDays(7)
            DatePickerDialog(ctx, { _, y, m, day -> vm.edit { it.copy(promiseDay = LocalDate.of(y, m + 1, day).toEpochDay()) } }, d.year, d.monthValue - 1, d.dayOfMonth).show()
        })
}

@Composable
private fun CreditForm(s: EntryState, vm: EntryViewModel, onPickCustomer: () -> Unit, onAdd: () -> Unit) {
    CustomerField(s, onPickCustomer)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DsTextField(if (s.amountText.isBlank() && s.items.isNotEmpty()) s.itemsTotal.toString() else s.amountText, { v -> vm.edit { it.copy(amountText = v.filter(Char::isDigit)) } },
            stringResource(R.string.amount_rs), Modifier.weight(1f), placeholder = "0", keyboardType = KeyboardType.Number, error = errorText(s.errors, Field.AMOUNT))
        PromiseField(s, vm, Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    ItemsList(s, vm, onAdd)
}

@Composable
private fun PaymentForm(s: EntryState, vm: EntryViewModel, onPickCustomer: () -> Unit) {
    val c = s.customer
    if (c == null) CustomerField(s, onPickCustomer)
    else DsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Avatar(c.name)
            Column(Modifier.weight(1f)) {
                Text(c.name, style = Ds.type.h3)
                Text(stringResource(R.string.balance_short, Money.format(s.balance())), style = Ds.type.xs.copy(color = DsColors.CritInk))
            }
            DsButton(stringResource(R.string.change), onPickCustomer, kind = BtnKind.Text, size = BtnSize.Small)
        }
    }
    Spacer(Modifier.height(8.dp))
    DsTextField(s.amountText, { v -> vm.edit { it.copy(amountText = v.filter(Char::isDigit)) } }, stringResource(R.string.amount_received), large = true,
        keyboardType = KeyboardType.Number, error = errorText(s.errors, Field.AMOUNT))
    val bal = s.balance()
    if (bal > 0) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DsChip(stringResource(R.string.full_amount, Money.format(bal)), s.amountText == bal.toString(), { vm.edit { it.copy(amountText = bal.toString()) } })
        listOf(5000L, 3000L, 1000L).filter { it < bal }.take(2).forEach { a ->
            DsChip(Money.format(a), s.amountText == a.toString(), { vm.edit { it.copy(amountText = a.toString()) } })
        }
    }
    Text(stringResource(R.string.how_received), style = Ds.type.label, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    Segmented(listOf(PayMethod.CASH to stringResource(R.string.method_cash), PayMethod.JAZZCASH to "JazzCash", PayMethod.EASYPAISA to "Easypaisa"), s.method, { m -> vm.edit { it.copy(method = m) } })
    SoftCard(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Row { Text(stringResource(R.string.khata_now), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.weight(1f)); Text("${Money.format(bal)} → ${Money.format(bal - s.amount)}", style = Ds.type.sm) }
    }
    Spacer(Modifier.height(8.dp))
    PromiseField(s, vm, label = R.string.next_promise_optional)
}

@Composable
private fun StockForm(s: EntryState, vm: EntryViewModel, onPick: () -> Unit) {
    DsTextField(s.productName, {}, stringResource(R.string.product), trailingIcon = DsIcons.ChevronDown, onClick = onPick, error = errorText(s.errors, Field.PRODUCT))
    s.product?.let { Text(stringResource(R.string.current_stock_price, Money.qty(it.quantity), Money.format(it.price), it.unit), style = Ds.type.xs.copy(color = DsColors.Ink2), modifier = Modifier.padding(start = 14.dp, top = 6.dp)) }
    Text(stringResource(R.string.what_happened), style = Ds.type.label, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    Segmented(listOf(StockMode.NEW_STOCK to stringResource(R.string.stock_new), StockMode.DAMAGED to stringResource(R.string.stock_damaged), StockMode.RECOUNT to stringResource(R.string.stock_recount)), s.stockMode, { m -> vm.edit { it.copy(stockMode = m) } })
    Text(stringResource(if (s.stockMode == StockMode.RECOUNT) R.string.counted_qty else R.string.how_many), style = Ds.type.label, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    Stepper(Money.qty(s.quantity), { vm.edit { it.copy(quantity = (it.quantity - 1).coerceAtLeast(0.0)) } }, { vm.edit { it.copy(quantity = it.quantity + 1) } })
    errorText(s.errors, Field.QUANTITY)?.let { Text(it, style = Ds.type.xs.copy(color = DsColors.CritInk), modifier = Modifier.padding(start = 14.dp, top = 4.dp)) }
    if (s.stockMode == StockMode.NEW_STOCK) {
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(6.0, 12.0, 24.0).forEach { q -> DsChip(if (q == 24.0) stringResource(R.string.one_crate) else "+${Money.qty(q)}", s.quantity == q, { vm.edit { it.copy(quantity = q) } }) }
        }
        val dists = s.snap?.distributors ?: emptyList()
        if (dists.isNotEmpty()) {
            Text(stringResource(R.string.distributor), style = Ds.type.label, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dists.take(3).forEach { d -> DsChip(d.name, s.distributorId == d.id, { vm.edit { it.copy(distributorId = d.id) } }) }
            }
        }
    }
    val current = s.product?.quantity ?: 0.0
    val newQty = when (s.stockMode) { StockMode.NEW_STOCK -> current + s.quantity; StockMode.DAMAGED -> current - s.quantity; StockMode.RECOUNT -> s.quantity }
    SoftCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row { Text(stringResource(R.string.new_stock), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.weight(1f)); Text("${Money.qty(current)} → ${Money.qty(newQty)}", style = Ds.type.sm.copy(fontWeight = FontWeight.SemiBold)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LostForm(s: EntryState, vm: EntryViewModel, onPick: () -> Unit, onPickCustomer: () -> Unit) {
    Text(stringResource(R.string.lost_hint), style = Ds.type.sm.copy(color = DsColors.Ink2))
    Spacer(Modifier.height(8.dp))
    DsTextField(s.productName, { v -> vm.edit { it.copy(productName = v, product = null) } }, stringResource(R.string.what_asked), trailingIcon = DsIcons.Search, onTrailing = onPick,
        error = errorText(s.errors, Field.PRODUCT), helper = s.lostCountThisWeek().takeIf { it > 0 }?.let { stringResource(R.string.asked_before_week, it) })
    Text(stringResource(R.string.times_people), style = Ds.type.label, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    Stepper(Money.qty(s.quantity), { vm.edit { it.copy(quantity = (it.quantity - 1).coerceAtLeast(1.0)) } }, { vm.edit { it.copy(quantity = it.quantity + 1) } })
    Text(stringResource(R.string.reason), style = Ds.type.label, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(LostReason.NEVER_STOCKED to R.string.lost_never, LostReason.OUT_OF_STOCK to R.string.lost_out, LostReason.OTHER_BRAND to R.string.lost_brand).forEach { (r, l) ->
            DsChip(stringResource(l), s.lostReason == r, { vm.edit { it.copy(lostReason = r) } })
        }
    }
    Spacer(Modifier.height(8.dp))
    DsTextField(s.customer?.name ?: "", {}, stringResource(R.string.customer_optional), placeholder = stringResource(R.string.name), onClick = onPickCustomer)
}
