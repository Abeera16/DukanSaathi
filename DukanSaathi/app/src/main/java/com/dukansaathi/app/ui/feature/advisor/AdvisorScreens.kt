package com.dukansaathi.app.ui.feature.advisor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.BtnKind
import com.dukansaathi.app.core.designsystem.BtnSize
import com.dukansaathi.app.core.designsystem.Divider
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsTabs
import com.dukansaathi.app.core.designsystem.DsTopBar
import com.dukansaathi.app.core.designsystem.EmptyState
import com.dukansaathi.app.core.designsystem.IconBtn
import com.dukansaathi.app.core.designsystem.KeyValue
import com.dukansaathi.app.core.designsystem.LeadIcon
import com.dukansaathi.app.core.designsystem.NavIcon
import com.dukansaathi.app.core.designsystem.SoftCard
import com.dukansaathi.app.core.designsystem.SourceTag
import com.dukansaathi.app.core.designsystem.Tone
import com.dukansaathi.app.domain.model.RecStatus
import com.dukansaathi.app.domain.model.RecType
import com.dukansaathi.app.domain.money.Money
import com.dukansaathi.app.ui.common.ActionCard
import com.dukansaathi.app.ui.common.DeclineReasonSheet
import com.dukansaathi.app.ui.common.Fmt
import com.dukansaathi.app.ui.common.RecCard
import com.dukansaathi.app.ui.common.appFactory
import com.dukansaathi.app.ui.common.recTitle
import com.dukansaathi.app.ui.navigation.Routes

@Composable
fun AdvisorScreen(nav: NavHostController) {
    val vm: AdvisorViewModel = viewModel(factory = appFactory { app, _, _ -> AdvisorViewModel(app) })
    val s by vm.state.collectAsState()
    val ctx = LocalContext.current
    val app = ctx.applicationContext as DukanSaathiApp
    var declining by remember { mutableStateOf<RecCard?>(null) }
    val shopEntity by app.container.shopRepository.shop.collectAsState(initial = null)
    val tabs = listOf(null, RecType.RESTOCK, RecType.COLLECTION, RecType.LOST_DEMAND)
    Column(Modifier.fillMaxSize().background(DsColors.Bg)) {
        DsTopBar(stringResource(R.string.advice), subtitle = stringResource(R.string.advice_sub, s.pending.size), nav = NavIcon.Back, onNav = { nav.popBackStack() },
            actions = { IconBtn(DsIcons.Refresh, stringResource(R.string.run_agents_now), { vm.runNow() }) })
        DsTabs(
            listOf(stringResource(R.string.all_n, s.pending.size), stringResource(R.string.rec_type_restock), stringResource(R.string.rec_type_collect), stringResource(R.string.demand)),
            tabs.indexOf(s.filter),
        ) { vm.setFilter(tabs[it]) }
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            if (s.pending.isEmpty() && !s.loading) item { EmptyState(DsIcons.Bulb, stringResource(R.string.no_advice_title), stringResource(R.string.no_advice_today)) }
            items(s.pending, key = { it.stored.id }) { card ->
                ActionCard(card, onYes = { vm.accept(card) { cid -> nav.navigate(Routes.whatsapp(cid)) } }, onNo = { declining = card },
                    onWhy = { nav.navigate(Routes.kyun(card.stored.id)) }, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (s.decided.isNotEmpty()) item { Text(stringResource(R.string.todays_decisions), style = Ds.type.label, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)) }
            items(s.decided, key = { "d" + it.stored.id }) { card ->
                val accepted = card.stored.status == RecStatus.ACCEPTED
                DsCard(Modifier.fillMaxWidth().padding(bottom = 8.dp), padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LeadIcon(if (accepted) DsIcons.Check else DsIcons.Close, if (accepted) Tone.Brand else Tone.Neutral)
                        Column(Modifier.weight(1f)) {
                            Text(recTitle(card), style = Ds.type.h3)
                            Text(listOfNotNull(card.stored.decidedAt?.let { Fmt.time(it) }, card.stored.declineReason?.let { "“$it”" },
                                if (accepted && card.stored.type == RecType.RESTOCK) card.distributor?.let { stringResource(R.string.send_to, it) } else null).joinToString(" · "),
                                style = Ds.type.xs.copy(color = DsColors.Ink2))
                        }
                    }
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (accepted && card.stored.type == RecType.RESTOCK) DsButton(stringResource(R.string.send_to_distributor), {
                            runCatching { ctx.startActivity(vm.orderIntent(card, shopEntity?.name ?: "DukanSaathi")) }
                        }, kind = BtnKind.Tonal, size = BtnSize.Small, icon = DsIcons.Chat)
                        DsButton(stringResource(R.string.undo), { vm.undo(card.stored.id) }, kind = BtnKind.Text, size = BtnSize.Small)
                    }
                }
            }
        }
    }
    declining?.let { card -> DeclineReasonSheet(recTitle(card), { declining = null }) { reason -> vm.decline(card.stored.id, reason); declining = null } }
}

@Composable
fun KyunScreen(nav: NavHostController) {
    val vm: KyunViewModel = viewModel(factory = appFactory { app, _, h -> KyunViewModel(app, h) })
    val card by vm.state.collectAsState()
    var traceOpen by remember { mutableStateOf(false) }
    val c = card
    Column(Modifier.fillMaxSize().background(DsColors.Bg)) {
        DsTopBar(stringResource(R.string.why), subtitle = c?.let { "${it.stored.rec.productName} · ${stringResource(when (it.stored.type) { RecType.RESTOCK -> R.string.rec_type_restock; RecType.COLLECTION -> R.string.rec_type_collect; RecType.LOST_DEMAND -> R.string.rec_type_lost })}" },
            nav = NavIcon.Back, onNav = { nav.popBackStack() })
        if (c == null) return@Column
        val r = c.stored.rec
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            SoftCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                Text(r.reason, style = Ds.type.h3)
                if (r.type == RecType.RESTOCK && r.cardLines.size >= 2) Text("${r.cardLines[0].value} · ${r.cardLines[1].label} ${r.cardLines[1].value}", style = Ds.type.sm, modifier = Modifier.padding(top = 6.dp))
                if (r.type == RecType.COLLECTION) Text(c.lastPaymentText?.let { stringResource(R.string.last_payment_was, it) } ?: "", style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.padding(top = 4.dp))
            }
            r.groups.forEach { g ->
                Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(g.title, style = Ds.type.h3, modifier = Modifier.weight(1f))
                    SourceTag(stringResource(R.string.records_n, g.records.size), when (g.source) { "sale" -> DsIcons.Receipt; "stock" -> DsIcons.Box; "khata" -> DsIcons.Book; else -> DsIcons.Lost })
                }
                DsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                    g.records.forEachIndexed { i, rec -> KeyValue(rec.label, rec.value, valueColor = if (rec.critical) DsColors.CritInk else DsColors.Ink, divider = i < g.records.lastIndex) }
                }
            }
            if (r.trace.isNotEmpty()) DsCard(Modifier.fillMaxWidth().padding(top = 16.dp), padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp), onClick = { traceOpen = !traceOpen }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(DsIcons.Data, null, tint = DsColors.Ink2, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.technical_detail), style = Ds.type.sm, modifier = Modifier.weight(1f).padding(start = 6.dp))
                    Icon(if (traceOpen) DsIcons.ChevronUp else DsIcons.ChevronDown, null, tint = DsColors.Ink2)
                }
                AnimatedVisibility(traceOpen) {
                    Text(r.trace.joinToString("\n"), style = Ds.type.mono, modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(DsColors.Surface2).padding(12.dp))
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        if (c.stored.status == RecStatus.PENDING) {
            Divider()
            Row(Modifier.fillMaxWidth().background(DsColors.Surface).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DsButton(stringResource(R.string.no), { vm.decline(); nav.popBackStack() }, Modifier.weight(1f), BtnKind.Outline)
                DsButton(
                    when (r.type) {
                        RecType.RESTOCK -> stringResource(R.string.yes_order_n, Money.qty(r.suggestedQty))
                        RecType.COLLECTION -> stringResource(R.string.yes_remind)
                        RecType.LOST_DEMAND -> stringResource(R.string.yes)
                    },
                    { vm.accept { cid -> nav.navigate(Routes.whatsapp(cid)) }; if (r.type != RecType.COLLECTION) nav.popBackStack() },
                    Modifier.weight(1.6f), icon = if (r.type == RecType.COLLECTION) DsIcons.Chat else DsIcons.Check,
                )
            }
        }
    }
}
