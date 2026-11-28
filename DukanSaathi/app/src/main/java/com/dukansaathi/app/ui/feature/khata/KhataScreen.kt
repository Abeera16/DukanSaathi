package com.dukansaathi.app.ui.feature.khata

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.Avatar
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsBadge
import com.dukansaathi.app.core.designsystem.DsBottomNav
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsChip
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsTopBar
import com.dukansaathi.app.core.designsystem.EmptyState
import com.dukansaathi.app.core.designsystem.HeroCard
import com.dukansaathi.app.core.designsystem.HeroFigures
import com.dukansaathi.app.core.designsystem.ListRow
import com.dukansaathi.app.core.designsystem.SearchField
import com.dukansaathi.app.core.designsystem.Tab
import com.dukansaathi.app.core.designsystem.Tone
import com.dukansaathi.app.domain.money.Money
import com.dukansaathi.app.ui.common.Fmt
import com.dukansaathi.app.ui.common.appFactory
import com.dukansaathi.app.ui.navigation.Routes
import com.dukansaathi.app.ui.navigation.goTab

@Composable
fun KhataScreen(nav: NavHostController) {
    val vm: KhataViewModel = viewModel(factory = appFactory { app, _, _ -> KhataViewModel(app) })
    val s by vm.state.collectAsState()
    Column(Modifier.fillMaxSize().background(DsColors.Bg)) {
        DsTopBar(stringResource(R.string.nav_khata), subtitle = stringResource(R.string.customers_count, s.customerCount),
            actions = { com.dukansaathi.app.core.designsystem.IconBtn(DsIcons.Plus, stringResource(R.string.new_customer), { nav.navigate(Routes.entry("CREDIT")) }) })
        Box(Modifier.weight(1f)) {
            if (!s.loading && s.all.none { it.balance > 0 } && s.query.isBlank()) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    SearchField(s.query, vm::setQuery, stringResource(R.string.search_name_number))
                    EmptyState(DsIcons.Book, stringResource(R.string.khata_empty_title), stringResource(R.string.khata_empty_body)) {
                        DsButton(stringResource(R.string.speak_udhaar), { nav.navigate(Routes.VOICE) }, icon = DsIcons.Mic)
                    }
                }
            } else LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp)) {
                item {
                    HeroCard(Modifier.fillMaxWidth().padding(bottom = 12.dp), padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
                        HeroFigures(listOf(
                            stringResource(R.string.total_due) to @Composable { Text(Money.format(s.total), style = Ds.type.heroBig.copy(color = Color.White)) },
                            stringResource(R.string.overdue_people, s.overdueCount) to @Composable { Text(Money.format(s.overdueAmount), style = Ds.type.heroBig.copy(color = DsColors.CritOnMaroon)) },
                        ))
                    }
                }
                item { SearchField(s.query, vm::setQuery, stringResource(R.string.search_name_number)) }
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DsChip(stringResource(R.string.all), s.filter == KhataFilter.ALL, { vm.setFilter(KhataFilter.ALL) }, count = s.customerCount)
                        DsChip(stringResource(R.string.overdue), s.filter == KhataFilter.OVERDUE, { vm.setFilter(KhataFilter.OVERDUE) }, count = s.overdueCount)
                        DsChip(stringResource(R.string.promise_today), s.filter == KhataFilter.PROMISE_TODAY, { vm.setFilter(KhataFilter.PROMISE_TODAY) }, count = s.todayCount)
                        DsChip(stringResource(R.string.this_week), s.filter == KhataFilter.THIS_WEEK, { vm.setFilter(KhataFilter.THIS_WEEK) }, count = s.weekCount)
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(DsIcons.Sort, null, tint = DsColors.Ink2, modifier = Modifier.size(16.dp))
                        Text(" " + stringResource(R.string.urgent_first), style = Ds.type.label, modifier = Modifier.weight(1f))
                        Text(stringResource(R.string.amount), style = Ds.type.label)
                    }
                }
                item {
                    if (s.rows.isEmpty()) Text(stringResource(R.string.no_results), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.padding(vertical = 16.dp))
                    else DsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp)) {
                        s.rows.forEachIndexed { i, r -> CustomerListRow(r, s.today, i < s.rows.lastIndex) { nav.navigate(Routes.customer(r.customer.id)) } }
                    }
                }
            }
            ExtendedFloatingActionButton(
                onClick = { nav.navigate(Routes.entry("CREDIT")) },
                containerColor = DsColors.PrimarySoft, contentColor = DsColors.Primary,
                icon = { Icon(DsIcons.Plus, null) }, text = { Text(stringResource(R.string.type_credit), style = Ds.type.h3) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
        DsBottomNav(Tab.Khata) { nav.goTab(it) }
    }
}

@Composable
fun CustomerListRow(r: CustomerRow, today: Long, divider: Boolean, onClick: () -> Unit) {
    val promiseText = when {
        r.promise == null -> stringResource(R.string.no_promise)
        r.status == CustomerStatus.OVERDUE && r.promise.dueEpochDay < today -> stringResource(R.string.promise_passed, Fmt.day(r.promise.dueEpochDay))
        r.promise.dueEpochDay == today -> stringResource(R.string.promise_today)
        else -> stringResource(R.string.promise_on, Fmt.day(r.promise.dueEpochDay))
    }
    val age = r.days?.let { " · " + stringResource(R.string.days_n, it) } ?: ""
    ListRow(
        title = r.customer.name,
        lead = { Avatar(r.customer.name) },
        trailingTitle = Money.format(r.balance),
        trailingTitleColor = if (r.status == CustomerStatus.OVERDUE) DsColors.CritInk else DsColors.Ink,
        showDivider = divider,
        onClick = onClick,
        subtitleContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(DsIcons.Calendar, null, tint = DsColors.Ink2, modifier = Modifier.size(14.dp))
                Text(" $promiseText$age", style = Ds.type.sm.copy(color = DsColors.Ink2), maxLines = 1)
            }
        },
        trailing = {
            when (r.status) {
                CustomerStatus.OVERDUE -> DsBadge(stringResource(R.string.overdue), Tone.Critical)
                CustomerStatus.TODAY -> DsBadge(stringResource(R.string.today), Tone.Warning)
                CustomerStatus.ATTENTION -> DsBadge(stringResource(R.string.attention), Tone.Warning)
                else -> {}
            }
        },
    )
}
