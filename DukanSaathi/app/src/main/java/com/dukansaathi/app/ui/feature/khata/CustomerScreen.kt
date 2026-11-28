package com.dukansaathi.app.ui.feature.khata

import android.app.DatePickerDialog
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.Avatar
import com.dukansaathi.app.core.designsystem.BtnKind
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsBadge
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsTabs
import com.dukansaathi.app.core.designsystem.DsTextField
import com.dukansaathi.app.core.designsystem.DsTopBar
import com.dukansaathi.app.core.designsystem.HeroCard
import com.dukansaathi.app.core.designsystem.IconBtn
import com.dukansaathi.app.core.designsystem.LeadIcon
import com.dukansaathi.app.core.designsystem.ListRow
import com.dukansaathi.app.core.designsystem.NavIcon
import com.dukansaathi.app.core.designsystem.SoftCard
import com.dukansaathi.app.core.designsystem.Tone
import com.dukansaathi.app.domain.model.PromiseStatus
import com.dukansaathi.app.domain.money.Money
import com.dukansaathi.app.ui.common.Fmt
import com.dukansaathi.app.ui.common.appFactory
import com.dukansaathi.app.ui.common.methodLabel
import com.dukansaathi.app.ui.navigation.Routes
import java.time.LocalDate

@Composable
fun CustomerScreen(nav: NavHostController) {
    val vm: CustomerViewModel = viewModel(factory = appFactory { app, _, h -> CustomerViewModel(app, h) })
    val s by vm.state.collectAsState()
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }
    val cu = s.customer
    fun pickPromise() {
        val d = LocalDate.ofEpochDay(s.today).plusDays(7)
        DatePickerDialog(ctx, { _, y, m, day -> vm.addPromise(LocalDate.of(y, m + 1, day).toEpochDay()) }, d.year, d.monthValue - 1, d.dayOfMonth).show()
    }
    Column(Modifier.fillMaxSize().background(DsColors.Bg)) {
        DsTopBar("", nav = NavIcon.Back, onNav = { nav.popBackStack() }, actions = {
            IconBtn(DsIcons.Pencil, stringResource(R.string.edit), { editing = true })
            IconBtn(DsIcons.Calendar, stringResource(R.string.add_promise), { pickPromise() })
        })
        if (cu == null) { if (!s.loading) Text(stringResource(R.string.no_results), modifier = Modifier.padding(16.dp)); return@Column }
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            item {
                HeroCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(cu.name, 48.dp, onHero = true)
                        Column(Modifier.weight(1f)) {
                            Text(cu.name, style = Ds.type.h2.copy(color = Color.White))
                            Text(listOf(cu.locality, Fmt.phoneMasked(cu.phone, s.hideNumbers)).filter(String::isNotBlank).joinToString(" · "), style = Ds.type.sm.copy(color = DsColors.OnHero2))
                        }
                        if (cu.phone.isNotBlank()) IconBtn(DsIcons.Phone, stringResource(R.string.call), {
                            ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${cu.phone}")))
                        }, tint = Color.White, bordered = true)
                    }
                    Text(stringResource(R.string.balance), style = Ds.type.label.copy(color = DsColors.OnHero2), modifier = Modifier.padding(top = 16.dp))
                    Text(Money.format(s.balance), style = Ds.type.huge.copy(color = if (s.balance > 0) DsColors.CritOnMaroon else Color.White))
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        s.days?.let { if (s.balance > 0) DsBadge(stringResource(R.string.days_old, it), Tone.Critical, DsIcons.Clock) }
                        s.promise?.let { p ->
                            when {
                                s.promiseBroken -> DsBadge(stringResource(R.string.promise_passed, Fmt.day(p.dueEpochDay)), Tone.Critical)
                                p.dueEpochDay == s.today -> DsBadge(stringResource(R.string.promise_today), Tone.Warning)
                                else -> DsBadge(stringResource(R.string.promise_on, Fmt.day(p.dueEpochDay)), Tone.Neutral)
                            }
                        }
                    }
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DsButton(stringResource(R.string.remind), { nav.navigate(Routes.whatsapp(cu.id)) }, Modifier.weight(1f), BtnKind.OnHeroPrimary, icon = DsIcons.Chat, enabled = s.balance > 0)
                        DsButton(stringResource(R.string.type_payment), { nav.navigate(Routes.entry("PAYMENT", cu.id)) }, Modifier.weight(1f), BtnKind.OnHeroOutline, icon = DsIcons.Cash)
                    }
                }
            }
            item {
                Box(Modifier.padding(top = 8.dp)) {
                    DsTabs(listOf(stringResource(R.string.tab_all_entries), stringResource(R.string.tab_payments), stringResource(R.string.tab_promises)), tab) { tab = it }
                }
            }
            when (tab) {
                0 -> {
                    if (s.timeline.isEmpty()) item { Text(stringResource(R.string.no_entries_yet), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.padding(16.dp)) }
                    var lastDay = Long.MIN_VALUE
                    s.timeline.forEachIndexed { i, e ->
                        val showDay = e.epochDay != lastDay
                        lastDay = e.epochDay
                        item(key = "t$i") { TimelineItem(e, showDay, s.today, highlight = i == 0 && s.highlightLatest) }
                    }
                }
                1 -> {
                    item {
                        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DsCard(Modifier.weight(1f), padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                                Text(stringResource(R.string.paid_3_months), style = Ds.type.label); Text(Money.format(s.paid90), style = Ds.type.h2, modifier = Modifier.padding(top = 4.dp))
                            }
                            DsCard(Modifier.weight(1f), padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                                Text(stringResource(R.string.usually), style = Ds.type.label)
                                Text(s.avgPayGap?.let { stringResource(R.string.after_days, it) } ?: "—", style = Ds.type.h2, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                    val gap = s.avgPayGap; val since = s.daysSinceLastPay
                    if (gap != null && since != null && since > gap) item {
                        SoftCard(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(DsIcons.Alert, null, tint = DsColors.WarnInk, modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.late_than_usual, since, since - gap), style = Ds.type.sm)
                            }
                        }
                    }
                    item { Text(stringResource(R.string.payment_history), style = Ds.type.label, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)) }
                    item {
                        DsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp)) {
                            if (s.payments.isEmpty()) Text(stringResource(R.string.no_payments), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.padding(vertical = 16.dp))
                            s.payments.forEachIndexed { i, p ->
                                ListRow(Money.format(p.amount), "${Fmt.dayYear(p.epochDay)} · ${methodLabel(p.method)}", lead = { LeadIcon(DsIcons.Cash, Tone.Brand) }, showDivider = i < s.payments.lastIndex)
                            }
                        }
                    }
                }
                else -> {
                    item { DsButton(stringResource(R.string.add_promise), { pickPromise() }, Modifier.padding(vertical = 12.dp), BtnKind.Tonal, icon = DsIcons.Calendar) }
                    items(s.promises, key = { it.id }) { p ->
                        val broken = p.status == PromiseStatus.OPEN && p.dueEpochDay < s.today
                        ListRow(Fmt.longDate(p.dueEpochDay, false), p.note ?: stringResource(R.string.created_on, Fmt.day(p.createdEpochDay)), lead = { LeadIcon(DsIcons.Calendar, if (broken) Tone.Critical else Tone.Neutral) },
                            trailing = { DsBadge(stringResource(when { broken -> R.string.broken; p.status == PromiseStatus.KEPT -> R.string.kept; else -> R.string.open }), if (broken) Tone.Critical else if (p.status == PromiseStatus.KEPT) Tone.Brand else Tone.Neutral) })
                    }
                }
            }
        }
    }
    if (editing && cu != null) EditCustomerDialog(cu.name, cu.locality, cu.phone, onDismiss = { editing = false }) { n, l, p ->
        vm.updateCustomer(n, l, p) {}; editing = false
    }
}

@Composable
private fun TimelineItem(e: TimelineEntry, showDay: Boolean, today: Long, highlight: Boolean) {
    Column(Modifier.padding(start = 4.dp)) {
        if (showDay) Text((if (e.epochDay == today) stringResource(R.string.today) + " · " else "") + Fmt.day(e.epochDay).uppercase(), style = Ds.type.overline, modifier = Modifier.padding(top = 12.dp, start = 22.dp))
        Row(
            Modifier.fillMaxWidth().then(if (highlight) Modifier.clip(RoundedCornerShape(12.dp)).background(DsColors.PrimarySoft) else Modifier).padding(vertical = 8.dp, horizontal = if (highlight) 8.dp else 0.dp),
            verticalAlignment = Alignment.Top,
        ) {
            val dotColor = when (e.kind) {
                TimelineEntry.Kind.PAYMENT -> DsColors.Primary
                TimelineEntry.Kind.CREDIT -> DsColors.Crit
                else -> DsColors.Warn
            }
            Box(Modifier.padding(top = 6.dp).size(10.dp).clip(CircleShape).background(if (e.kind == TimelineEntry.Kind.PAYMENT) dotColor else DsColors.Surface)
                .then(Modifier.padding(0.dp)), contentAlignment = Alignment.Center) {
                if (e.kind != TimelineEntry.Kind.PAYMENT) Box(Modifier.size(10.dp).clip(CircleShape).background(dotColor.copy(alpha = 0.25f)))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                when (e.kind) {
                    TimelineEntry.Kind.CREDIT -> {
                        val t = e.txn!!
                        Row { Text(stringResource(R.string.type_credit) + (t.items.takeIf { it.isNotEmpty() }?.joinToString(", ", prefix = " · ") { it.name.substringBefore(" (").substringBefore(" 1") } ?: ""), style = Ds.type.h3, modifier = Modifier.weight(1f)); Text("+ ${Money.format(t.amount)}", style = Ds.type.num.copy(color = DsColors.CritInk)) }
                        Text(Fmt.time(t.createdAt) + " · " + stringResource(R.string.balance_short, Money.format(e.balanceAfter)), style = Ds.type.xs.copy(color = DsColors.Ink2))
                    }
                    TimelineEntry.Kind.PAYMENT -> {
                        val t = e.txn!!
                        Row { Text(stringResource(R.string.payment_received) + " · " + methodLabel(t.method), style = Ds.type.h3, modifier = Modifier.weight(1f)); Text("− ${Money.format(t.amount)}", style = Ds.type.num.copy(color = DsColors.Primary)) }
                        Text(Fmt.time(t.createdAt), style = Ds.type.xs.copy(color = DsColors.Ink2))
                    }
                    TimelineEntry.Kind.PROMISE -> {
                        val p = e.promise!!
                        val broken = p.status == PromiseStatus.OPEN && p.dueEpochDay < today
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.promise) + (p.note?.let { ": “$it”" } ?: " · " + Fmt.day(p.dueEpochDay)), style = Ds.type.h3, modifier = Modifier.weight(1f))
                            if (broken) DsBadge(stringResource(R.string.broken), Tone.Critical) else if (p.status == PromiseStatus.KEPT) DsBadge(stringResource(R.string.kept), Tone.Brand)
                        }
                    }
                    TimelineEntry.Kind.REMINDER -> {
                        Text(stringResource(R.string.reminded_whatsapp), style = Ds.type.h3)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditCustomerDialog(name: String, locality: String, phone: String, onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var n by remember { mutableStateOf(name) }
    var l by remember { mutableStateOf(locality) }
    var p by remember { mutableStateOf(phone) }
    val phoneOk = com.dukansaathi.app.domain.validation.EntryValidator.isValidPhone(p)
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = DsColors.Surface, shape = RoundedCornerShape(16.dp),
        title = { Text(stringResource(R.string.edit_customer), style = Ds.type.h2) },
        text = {
            Column {
                DsTextField(n, { n = it }, stringResource(R.string.name), error = if (n.isBlank()) stringResource(R.string.err_required) else null)
                Spacer(Modifier.height(8.dp))
                DsTextField(l, { l = it }, stringResource(R.string.locality))
                Spacer(Modifier.height(8.dp))
                DsTextField(p, { p = it }, stringResource(R.string.phone), keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone, error = if (!phoneOk) stringResource(R.string.err_phone) else null)
            }
        },
        confirmButton = { TextButton({ if (n.isNotBlank() && phoneOk) onSave(n, l, p) }) { Text(stringResource(R.string.save), color = DsColors.Primary) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel), color = DsColors.Primary) } },
    )
}
