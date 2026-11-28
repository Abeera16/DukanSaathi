package com.dukansaathi.app.ui.feature.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.Banner
import com.dukansaathi.app.core.designsystem.BannerKind
import com.dukansaathi.app.core.designsystem.Bar
import com.dukansaathi.app.core.designsystem.Divider
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsBadge
import com.dukansaathi.app.core.designsystem.DsBottomNav
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsTopBar
import com.dukansaathi.app.core.designsystem.HeroCard
import com.dukansaathi.app.core.designsystem.IconBtn
import com.dukansaathi.app.core.designsystem.LeadIcon
import com.dukansaathi.app.core.designsystem.ListRow
import com.dukansaathi.app.core.designsystem.SectionHeader
import com.dukansaathi.app.core.designsystem.SkeletonLine
import com.dukansaathi.app.core.designsystem.SoftCard
import com.dukansaathi.app.core.designsystem.SourceTag
import com.dukansaathi.app.core.designsystem.StatusDot
import com.dukansaathi.app.core.designsystem.Tab
import com.dukansaathi.app.core.designsystem.Tone
import com.dukansaathi.app.domain.model.AppLanguage
import com.dukansaathi.app.domain.money.Money
import com.dukansaathi.app.ui.common.Fmt
import com.dukansaathi.app.ui.common.appFactory
import com.dukansaathi.app.ui.feature.onboarding.LanguageSwitcher
import com.dukansaathi.app.ui.navigation.Routes
import com.dukansaathi.app.ui.navigation.goTab

@Composable
fun DashboardScreen(nav: NavHostController) {
    val vm: DashboardViewModel = viewModel(factory = appFactory { app, _, _ -> DashboardViewModel(app) })
    val s by vm.state.collectAsState()
    val urdu = LanguageSwitcher.current() == AppLanguage.URDU
    Column(Modifier.fillMaxSize().background(DsColors.Bg)) {
        DsTopBar(stringResource(R.string.nav_dashboard), subtitle = Fmt.longDate(s.today, urdu), actions = {
            IconBtn(DsIcons.Refresh, stringResource(R.string.refresh), { vm.refreshInsights() })
        })
        if (!s.online) Banner(BannerKind.Offline, stringResource(R.string.offline_figures_phone), DsIcons.Wifioff)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            item { SectionHeader(stringResource(R.string.phone_figures), trailing = { SourceTag(stringResource(R.string.offline_too), DsIcons.Data) }, modifier = Modifier.padding(top = 0.dp)) }
            item { SalesHero(s, urdu) }
            item {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DsCard(Modifier.weight(1f), padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                        Text(stringResource(R.string.stock_health), style = Ds.type.label)
                        Text(stringResource(R.string.items_count, s.productCount), style = Ds.type.h2, modifier = Modifier.padding(top = 4.dp))
                        val n = s.productCount.coerceAtLeast(1).toFloat()
                        Bar(listOf(s.ok / n to DsColors.Primary, s.low / n to DsColors.Warn, s.out / n to DsColors.Crit), Modifier.padding(top = 8.dp))
                        Legend(DsColors.Primary, stringResource(R.string.ok_n, s.ok))
                        Legend(DsColors.Warn, stringResource(R.string.low_n, s.low))
                        Legend(DsColors.Crit, stringResource(R.string.out_n, s.out))
                    }
                    DsCard(Modifier.weight(1f).clickable { nav.goTab(Tab.Khata) }, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                        Text(stringResource(R.string.udhaar), style = Ds.type.label)
                        Text(Money.format(s.udhaar), style = Ds.type.h2, modifier = Modifier.padding(top = 4.dp))
                        val u = s.udhaar.coerceAtLeast(1).toFloat()
                        Bar(listOf(s.overdueAmount / u to DsColors.Crit, s.onTimeAmount / u to DsColors.LineStrong), Modifier.padding(top = 8.dp))
                        Legend(DsColors.Crit, stringResource(R.string.overdue_amount_n, Money.format(s.overdueAmount), s.overdueCount))
                        Legend(DsColors.Ink3, stringResource(R.string.on_time_amount, Money.format(s.onTimeAmount)))
                        Text(stringResource(R.string.collected_today, Money.format(s.collectedToday)), style = Ds.type.xs.copy(color = DsColors.Primary, fontWeight = FontWeight.Medium), modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            item {
                SectionHeader(stringResource(R.string.advice), link = stringResource(R.string.all_count, s.pendingAdvice), onLink = { nav.navigate(Routes.ADVISOR) })
                DsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp), onClick = { nav.navigate(Routes.ADVISOR) }) {
                    ListRow(stringResource(R.string.pending_advice, s.pendingAdvice), stringResource(R.string.advice_hint), lead = { LeadIcon(DsIcons.Bulb, Tone.Brand) }, showDivider = false,
                        trailing = { Icon(DsIcons.ChevronRight, null, tint = DsColors.Ink2) })
                }
            }
            item {
                SectionHeader(stringResource(R.string.server_insights), trailing = {
                    when {
                        s.refreshing -> SourceTag(stringResource(R.string.loading_insights), DsIcons.Sync)
                        !s.backendConfigured -> DsBadge(stringResource(R.string.server_not_set), Tone.Neutral, DsIcons.Cloudoff)
                        !s.online || s.refreshError != null -> DsBadge(stringResource(R.string.offline_at, if (s.insightsAt > 0) Fmt.time(s.insightsAt) else "—"), Tone.Neutral, DsIcons.Cloudoff)
                        else -> DsBadge(stringResource(R.string.online_at, if (s.insightsAt > 0) Fmt.time(s.insightsAt) else "—"), Tone.Brand, DsIcons.Cloudok)
                    }
                })
            }
            val stale = !s.online || s.refreshError != null || !s.backendConfigured
            if (stale) item {
                SoftCard(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(DsIcons.Refresh, null, tint = DsColors.Ink, modifier = Modifier.size(18.dp))
                        Text(stringResource(if (!s.backendConfigured) R.string.insights_need_server else R.string.insights_when_online), style = Ds.type.sm)
                    }
                }
            }
            if (s.refreshing && s.insights.isEmpty()) {
                repeat(2) { item { DsCard(Modifier.fillMaxWidth().padding(bottom = 8.dp)) { SkeletonLine(0.85f); Spacer(Modifier.height(8.dp)); SkeletonLine(0.6f); Spacer(Modifier.height(12.dp)); SkeletonLine(0.4f, 10.dp) } } }
            }
            s.insights.forEach { ins ->
                item {
                    DsCard(Modifier.fillMaxWidth().padding(bottom = 8.dp).alpha(if (stale) 0.55f else 1f), padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LeadIcon(DsIcons.Bulb)
                            Column {
                                Text(ins.text, style = Ds.type.sm)
                                if (ins.basis.isNotBlank()) Text(stringResource(R.string.basis, ins.basis), style = Ds.type.xs.copy(color = DsColors.Ink2), modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
            }
            item {
                SectionHeader(stringResource(R.string.top_this_week), trailing = { SourceTag(stringResource(R.string.phone), DsIcons.Data) })
                DsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp)) {
                    if (s.topItems.isEmpty()) Text(stringResource(R.string.no_sales_yet), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.padding(vertical = 14.dp))
                    s.topItems.forEachIndexed { i, t ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) { Text(t.name, style = Ds.type.h3, modifier = Modifier.weight(1f)); Text("${Money.qty(t.qty)} ${t.unit}", style = Ds.type.num) }
                        if (i < s.topItems.lastIndex) Divider()
                    }
                }
            }
        }
        DsBottomNav(Tab.Dashboard) { nav.goTab(it) }
    }
}

@Composable
private fun Legend(color: Color, text: String) {
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusDot(color); Text(text, style = Ds.type.xs)
    }
}

@Composable
private fun SalesHero(s: DashboardState, urdu: Boolean) {
    HeroCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.todays_sale), style = Ds.type.label.copy(color = DsColors.OnHero2))
                Text(Money.format(s.salesToday), style = Ds.type.big.copy(color = Color.White), modifier = Modifier.padding(top = 4.dp))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(stringResource(R.string.cash_amount, Money.format(s.cashToday)), style = Ds.type.xs.copy(color = DsColors.OnHero2))
                Text(stringResource(R.string.udhaar_amount, Money.format(s.creditToday)), style = Ds.type.xs.copy(color = DsColors.OnHero2))
                s.weekChange?.let { Text(stringResource(R.string.week_change_long, (if (it >= 0) "+" else "") + it), style = Ds.type.xs.copy(color = Color.White, fontWeight = FontWeight.SemiBold)) }
            }
        }
        // 7 day bars — real figures, value printed above every bar
        val max = (s.bars.maxOfOrNull { it.amount } ?: 0L).coerceAtLeast(1L).toFloat()
        Row(Modifier.fillMaxWidth().height(110.dp).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
            s.bars.forEach { b ->
                val isToday = b.epochDay == s.today
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    Text(Money.short(b.amount), style = Ds.type.xs.copy(color = DsColors.OnHero2, fontSize = Ds.type.xs.fontSize * 0.88f))
                    Box(Modifier.padding(top = 4.dp).fillMaxWidth().widthIn(max = 26.dp).height((62f * b.amount / max).coerceAtLeast(2f).dp)
                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)).background(if (isToday) DsColors.Gold else Color(0x47FFFFFF)))
                    Text(if (isToday) stringResource(R.string.today) else Fmt.weekdayShort(b.epochDay, urdu), style = Ds.type.xs.copy(color = DsColors.OnHero2, fontSize = Ds.type.xs.fontSize * 0.92f), maxLines = 1)
                }
            }
        }
        Text(stringResource(R.string.week_total, Money.format(s.weekTotal)), style = Ds.type.xs.copy(color = DsColors.OnHero2), modifier = Modifier.padding(top = 4.dp))
    }
}
