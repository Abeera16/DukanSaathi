package com.dukansaathi.app.ui.feature.stock

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.BtnKind
import com.dukansaathi.app.core.designsystem.Divider
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsBadge
import com.dukansaathi.app.core.designsystem.DsBottomNav
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsChip
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsTextField
import com.dukansaathi.app.core.designsystem.DsTopBar
import com.dukansaathi.app.core.designsystem.EmptyState
import com.dukansaathi.app.core.designsystem.HeroCard
import com.dukansaathi.app.core.designsystem.HeroFigures
import com.dukansaathi.app.core.designsystem.IconBtn
import com.dukansaathi.app.core.designsystem.LeadIcon
import com.dukansaathi.app.core.designsystem.ListRow
import com.dukansaathi.app.core.designsystem.NavIcon
import com.dukansaathi.app.core.designsystem.SearchField
import com.dukansaathi.app.core.designsystem.SoftCard
import com.dukansaathi.app.core.designsystem.Stepper
import com.dukansaathi.app.core.designsystem.Tab
import com.dukansaathi.app.core.designsystem.Tone
import com.dukansaathi.app.domain.model.StockStatus
import com.dukansaathi.app.domain.money.Money
import com.dukansaathi.app.ui.common.Fmt
import com.dukansaathi.app.ui.common.appFactory
import com.dukansaathi.app.ui.navigation.Routes
import com.dukansaathi.app.ui.navigation.goTab
import kotlin.math.ceil

@Composable
fun StockScreen(nav: NavHostController) {
    val vm: StockViewModel = viewModel(factory = appFactory { app, _, _ -> StockViewModel(app) })
    val s by vm.state.collectAsState()
    var searching by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(DsColors.Bg)) {
        DsTopBar(stringResource(R.string.nav_stock), subtitle = if (s.filter == StockFilter.REQUESTED) stringResource(R.string.requested_unavailable) else stringResource(R.string.items_count, s.total),
            actions = { IconBtn(DsIcons.Search, stringResource(R.string.search_product), { searching = !searching }) })
        Box(Modifier.weight(1f)) {
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp)) {
                item {
                    HeroCard(Modifier.fillMaxWidth().padding(bottom = 12.dp), padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
                        HeroFigures(listOf(
                            stringResource(R.string.out_of_stock) to @Composable { Text("${s.outCount}", style = Ds.type.heroBig.copy(color = Color.White)) },
                            stringResource(R.string.low_stock) to @Composable { Text("${s.lowCount}", style = Ds.type.heroBig.copy(color = Color.White)) },
                            stringResource(R.string.requested) to @Composable { Text("${s.requested.size}", style = Ds.type.heroBig.copy(color = Color.White)) },
                        ))
                    }
                }
                if (searching) item { SearchField(s.query, vm::setQuery, stringResource(R.string.search_product), Modifier.padding(bottom = 12.dp)) }
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DsChip(stringResource(R.string.all), s.filter == StockFilter.ALL, { vm.setFilter(StockFilter.ALL) })
                        DsChip(stringResource(R.string.low_stock), s.filter == StockFilter.LOW, { vm.setFilter(StockFilter.LOW) }, count = s.lowCount + s.outCount)
                        DsChip(stringResource(R.string.requested), s.filter == StockFilter.REQUESTED, { vm.setFilter(StockFilter.REQUESTED) }, count = s.requested.size)
                    }
                }
                if (s.filter == StockFilter.REQUESTED) {
                    item {
                        SoftCard(Modifier.fillMaxWidth().padding(top = 12.dp)) { Text(stringResource(R.string.lost_sales_week, Money.format(s.lostValue)), style = Ds.type.sm) }
                    }
                    item {
                        if (s.requested.isEmpty()) EmptyState(DsIcons.Lost, stringResource(R.string.nothing_requested), stringResource(R.string.nothing_requested_body))
                        else DsCard(Modifier.fillMaxWidth().padding(top = 8.dp), padding = PaddingValues(horizontal = 14.dp)) {
                            s.requested.forEachIndexed { i, r ->
                                ListRow(r.name, "${if (r.stocked) stringResource(R.string.ran_out) else stringResource(R.string.never_stocked)} · ${Fmt.day(r.lastDay)}",
                                    lead = { LeadIcon(DsIcons.Lost, Tone.Warning) }, showDivider = i < s.requested.lastIndex,
                                    trailing = { DsBadge(stringResource(R.string.times_people_short, r.times, r.people), Tone.Warning) })
                            }
                        }
                    }
                    item {
                        val notInCatalog = s.requested.filter { it.productId == null }
                        if (notInCatalog.isNotEmpty()) DsButton(stringResource(R.string.add_to_order_list, notInCatalog.size), { vm.addToOrderList(notInCatalog) }, Modifier.fillMaxWidth().padding(top = 12.dp), BtnKind.Outline, icon = DsIcons.List)
                    }
                } else {
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(DsIcons.Sort, null, tint = DsColors.Ink2, modifier = Modifier.size(16.dp))
                            Text(" " + stringResource(R.string.running_out_first), style = Ds.type.label, modifier = Modifier.weight(1f))
                            Text(stringResource(R.string.stock_days), style = Ds.type.label)
                        }
                    }
                    item {
                        if (s.rows.isEmpty() && !s.loading) EmptyState(DsIcons.Box, stringResource(R.string.no_products), stringResource(R.string.no_products_body))
                        else DsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp)) {
                            s.rows.forEachIndexed { i, r -> ProductListRow(r, i < s.rows.lastIndex) { nav.navigate(Routes.editStock(r.product.id)) } }
                        }
                    }
                }
            }
            ExtendedFloatingActionButton(
                onClick = { nav.navigate(Routes.entry("STOCK_IN")) },
                containerColor = DsColors.PrimarySoft, contentColor = DsColors.Primary,
                icon = { Icon(DsIcons.Plus, null) }, text = { Text(stringResource(R.string.new_stock_arrived), style = Ds.type.h3) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
        DsBottomNav(Tab.Stock) { nav.goTab(it) }
    }
}

@Composable
private fun ProductListRow(r: ProductRow, divider: Boolean, onClick: () -> Unit) {
    val p = r.product
    val coverText = when {
        r.status == StockStatus.OUT -> stringResource(R.string.out_of_stock)
        r.cover == null -> null
        r.cover < 1.0 -> stringResource(R.string.ends_today)
        else -> stringResource(R.string.days_n, ceil(r.cover).toInt())
    }
    ListRow(
        title = p.name,
        lead = { LeadIcon(DsIcons.Box) },
        trailingTitle = "${Money.qty(p.quantity)} ${p.unit}",
        showDivider = divider,
        onClick = onClick,
        subtitleContent = {
            Row {
                Text(Money.format(p.price), style = Ds.type.sm.copy(color = DsColors.Ink2))
                if (r.requested > 0) Text(" · " + stringResource(R.string.asked_n, r.requested), style = Ds.type.sm.copy(color = DsColors.WarnInk))
            }
        },
        trailing = {
            if (coverText != null) DsBadge(coverText, when (r.status) { StockStatus.OUT, StockStatus.CRITICAL -> Tone.Critical; StockStatus.LOW -> Tone.Warning; StockStatus.OK -> Tone.Neutral })
        },
    )
}

@Composable
fun EditStockScreen(nav: NavHostController) {
    val vm: EditStockViewModel = viewModel(factory = appFactory { app, _, h -> EditStockViewModel(app, h) })
    val s by vm.state.collectAsState()
    val savedMsg = stringResource(R.string.stock_saved)
    fun close() { if (s.dirty) vm.askDiscard(true) else nav.popBackStack() }
    BackHandler { close() }
    val p = s.product
    Column(Modifier.fillMaxSize().background(DsColors.Bg).imePadding()) {
        DsTopBar(stringResource(R.string.edit_stock), nav = NavIcon.Close, onNav = { close() })
        if (p == null) { if (!s.loading) Text(stringResource(R.string.no_results), Modifier.padding(16.dp)); return@Column }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            DsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LeadIcon(DsIcons.Box)
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = Ds.type.h3)
                        Text(listOfNotNull(p.category.ifBlank { null }, s.distributor).joinToString(" · "), style = Ds.type.xs.copy(color = DsColors.Ink2))
                    }
                    s.cover?.let { DsBadge(stringResource(R.string.days_n, ceil(it).toInt()), if (it <= 2) Tone.Critical else if (it <= 6) Tone.Warning else Tone.Neutral) }
                }
            }
            Text(stringResource(R.string.current_stock), style = Ds.type.label, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            Stepper(Money.qty(s.qty), { vm.setQty(s.qty - 1) }, { vm.setQty(s.qty + 1) })
            val delta = s.qty - p.quantity
            Text(stringResource(R.string.was_qty, Money.qty(p.quantity)) + if (delta != 0.0) " · " + (if (delta > 0) "+" else "") + Money.qty(delta) else "",
                style = Ds.type.xs.copy(color = if (delta > 0) DsColors.Primary else DsColors.Ink2), modifier = Modifier.padding(start = 14.dp, top = 4.dp))
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DsTextField(s.priceText, vm::setPrice, stringResource(R.string.sell_price), Modifier.weight(1f), prefix = "Rs", keyboardType = KeyboardType.Number,
                    error = if (s.priceError) stringResource(R.string.err_number) else null)
                DsTextField(s.costText, vm::setCost, stringResource(R.string.cost_price), Modifier.weight(1f), prefix = "Rs", keyboardType = KeyboardType.Number,
                    error = if (s.costError) stringResource(R.string.err_number) else null)
            }
            val price = s.priceText.toLongOrNull(); val cost = s.costText.toLongOrNull()
            if (price != null && cost != null) Text(
                (if (price != p.price) stringResource(R.string.price_change, Money.format(p.price), Money.format(price)) + " · " else "") + stringResource(R.string.margin_per, Money.format(price - cost), p.unit),
                style = Ds.type.xs.copy(color = if (price < cost) DsColors.CritInk else DsColors.WarnInk), modifier = Modifier.padding(start = 14.dp, top = 6.dp))
            Spacer(Modifier.height(24.dp))
        }
        Divider()
        Row(Modifier.fillMaxWidth().background(DsColors.Surface).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DsButton(stringResource(R.string.cancel), { close() }, Modifier.weight(1f), BtnKind.Outline)
            DsButton(stringResource(R.string.save), { vm.save(savedMsg) { nav.popBackStack() } }, Modifier.weight(1.6f), icon = DsIcons.Check)
        }
    }
    if (s.showDiscard) AlertDialog(
        onDismissRequest = { vm.askDiscard(false) }, containerColor = DsColors.Surface, shape = RoundedCornerShape(16.dp),
        title = { Text(stringResource(R.string.unsaved_title), style = Ds.type.h2) },
        text = { Text(stringResource(R.string.unsaved_body), style = Ds.type.sm.copy(color = DsColors.Ink2)) },
        confirmButton = { TextButton({ vm.askDiscard(false); nav.popBackStack() }) { Text(stringResource(R.string.discard), color = DsColors.Primary) } },
        dismissButton = { TextButton({ vm.askDiscard(false) }) { Text(stringResource(R.string.go_back), color = DsColors.Primary) } },
    )
}
