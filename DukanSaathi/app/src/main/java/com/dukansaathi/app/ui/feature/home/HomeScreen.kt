package com.dukansaathi.app.ui.feature.home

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.Banner
import com.dukansaathi.app.core.designsystem.BannerKind
import com.dukansaathi.app.core.designsystem.Divider
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsBottomNav
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsTopBar
import com.dukansaathi.app.core.designsystem.HeroCard
import com.dukansaathi.app.core.designsystem.HeroFigures
import com.dukansaathi.app.core.designsystem.HeroPill
import com.dukansaathi.app.core.designsystem.IconBtn
import com.dukansaathi.app.core.designsystem.MicButton
import com.dukansaathi.app.core.designsystem.SectionHeader
import com.dukansaathi.app.core.designsystem.SoftCard
import com.dukansaathi.app.core.designsystem.Tab
import com.dukansaathi.app.core.designsystem.UrduText
import com.dukansaathi.app.domain.money.Money
import com.dukansaathi.app.ui.common.ActionCard
import com.dukansaathi.app.ui.common.DeclineReasonSheet
import com.dukansaathi.app.ui.common.Fmt
import com.dukansaathi.app.ui.common.RecCard
import com.dukansaathi.app.ui.common.TxnRow
import com.dukansaathi.app.ui.common.appFactory
import com.dukansaathi.app.ui.common.recTitle
import com.dukansaathi.app.ui.feature.onboarding.LanguageSwitcher
import com.dukansaathi.app.ui.navigation.Routes
import com.dukansaathi.app.ui.navigation.goTab
import com.dukansaathi.app.domain.model.AppLanguage

@Composable
fun HomeScreen(nav: NavHostController) {
    val vm: HomeViewModel = viewModel(factory = appFactory { app, _, _ -> HomeViewModel(app) })
    val s by vm.state.collectAsState()
    val urdu = LanguageSwitcher.current() == AppLanguage.URDU
    val list = rememberLazyListState()
    val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 2 } }
    var declining by remember { mutableStateOf<RecCard?>(null) }

    Column(Modifier.fillMaxSize().background(DsColors.Bg)) {
        DsTopBar(
            title = s.shopName,
            subtitle = Fmt.longDate(s.today, urdu) + if (s.area.isNotBlank()) " · ${s.area}" else "",
            actions = {
                IconBtn(DsIcons.Bell, stringResource(R.string.morning_briefing), { nav.navigate(Routes.briefing()) }, dot = s.recs.isNotEmpty())
                IconBtn(DsIcons.Gear, stringResource(R.string.settings), { nav.navigate(Routes.SETTINGS) })
            },
        )
        SyncBanners(s, onDetails = { nav.navigate(Routes.SYNC) })
        Box(Modifier.weight(1f)) {
            LazyColumn(state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp)) {
                item { HomeHero(s) }
                item { VoiceCard(onMic = { nav.navigate(Routes.VOICE) }, onManual = { nav.navigate(Routes.entry()) }) }
                if (s.firstDay) {
                    item { FirstDayGuide() }
                } else {
                    item { SectionHeader(stringResource(R.string.todays_advice), link = if (s.recs.isNotEmpty()) stringResource(R.string.all_count, s.recs.size) else null, onLink = { nav.navigate(Routes.ADVISOR) }) }
                    if (s.recs.isEmpty()) item {
                        SoftCard(Modifier.fillMaxWidth()) { Text(stringResource(R.string.no_advice_today), style = Ds.type.sm.copy(color = DsColors.Ink2)) }
                    }
                    items(s.recs.take(3), key = { it.stored.id }) { card ->
                        ActionCard(
                            card,
                            onYes = { vm.accept(card) { cid -> nav.navigate(Routes.whatsapp(cid)) } },
                            onNo = { declining = card },
                            onWhy = { nav.navigate(Routes.kyun(card.stored.id)) },
                            showEvidence = card == s.recs.first(),
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    item { SectionHeader(stringResource(R.string.recent_entries), link = stringResource(R.string.see_all), onLink = { nav.goTab(Tab.Dashboard) }) }
                    item {
                        DsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp)) {
                            s.recent.forEachIndexed { i, a -> TxnRow(a.txn, a.customerName, showDivider = i < s.recent.lastIndex, synced = null) }
                        }
                    }
                }
            }
            if (scrolled) {
                Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                    MicButton(size = 76.dp, onPress = {}, onRelease = {}, onTap = { nav.navigate(Routes.VOICE) }, contentDescription = stringResource(R.string.mic_hint))
                }
            }
        }
        DsBottomNav(Tab.Home) { nav.goTab(it) }
    }
    declining?.let { card ->
        DeclineReasonSheet(recTitle(card), onDismiss = { declining = null }, onSend = { reason -> vm.decline(card.stored.id, reason); declining = null })
    }
}

@Composable
fun SyncBanners(s: HomeState, onDetails: () -> Unit) {
    if (!s.online) Banner(BannerKind.Offline, stringResource(R.string.offline_saving), DsIcons.Wifioff)
    if (s.pendingSync > 0 && s.backendConfigured) {
        if (s.sync?.lastError != null && s.online) Banner(BannerKind.Error, stringResource(R.string.sync_failed_short), DsIcons.Alert, stringResource(R.string.details), onDetails)
        else Banner(BannerKind.Pending, stringResource(R.string.pending_sync_count, s.pendingSync), DsIcons.Clock, stringResource(R.string.details), onDetails)
    }
}

@Composable
private fun HomeHero(s: HomeState) {
    HeroCard(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        HeroFigures(listOf(
            stringResource(R.string.todays_sale) to @Composable {
                Text(Money.format(s.salesToday), style = Ds.type.heroBig.copy(color = androidx.compose.ui.graphics.Color.White))
                Text(stringResource(R.string.entries_count, s.entriesToday), style = Ds.type.xs.copy(color = DsColors.OnHero2), modifier = Modifier.padding(top = 4.dp))
            },
            stringResource(R.string.udhaar_due) to @Composable {
                Text(Money.format(s.udhaarTotal), style = Ds.type.heroBig.copy(color = androidx.compose.ui.graphics.Color.White))
                Text(stringResource(R.string.customers_count, s.customersWithBalance), style = Ds.type.xs.copy(color = DsColors.OnHero2), modifier = Modifier.padding(top = 4.dp))
            },
        ))
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.firstDay) HeroPill(stringResource(R.string.first_day_pill))
            s.weekChange?.let { HeroPill(stringResource(R.string.week_change, (if (it >= 0) "+" else "") + it)) }
            if (s.overdue > 0) HeroPill(stringResource(R.string.overdue_count, s.overdue), critical = true)
        }
    }
}

@Composable
private fun VoiceCard(onMic: () -> Unit, onManual: () -> Unit) {
    DsCard(Modifier.fillMaxWidth().padding(top = 8.dp), padding = PaddingValues(0.dp)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            MicButton(onPress = {}, onRelease = {}, onTap = onMic, contentDescription = stringResource(R.string.mic_hint))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.press_and_speak), style = Ds.type.h2)
                UrduText("دبا کر بولیں", style = Ds.type.urduText.copy(fontSize = Ds.type.sm.fontSize * 1.08f))
                Text(stringResource(R.string.voice_example), style = Ds.type.sm.copy(color = DsColors.Ink2))
            }
        }
        Divider()
        Row(Modifier.fillMaxWidth().clickable(onClick = onManual).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(DsIcons.Keyboard, null, tint = DsColors.Primary, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.manual_entry), style = Ds.type.h3.copy(color = DsColors.Primary), modifier = Modifier.padding(start = 8.dp).weight(1f))
            Text(stringResource(R.string.five_types), style = Ds.type.xs.copy(color = DsColors.Ink2))
        }
    }
}

@Composable
private fun FirstDayGuide() {
    SoftCard(Modifier.fillMaxWidth().padding(top = 16.dp), padding = PaddingValues(18.dp)) {
        Text(stringResource(R.string.first_entry_how), style = Ds.type.h3)
        Spacer(Modifier.height(12.dp))
        listOf(R.string.first_step_1, R.string.first_step_2, R.string.first_step_3).forEachIndexed { i, r ->
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(28.dp).background(DsColors.Surface, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = Ds.type.sm)
                }
                Text(stringResource(r), style = Ds.type.sm)
            }
        }
    }
    SectionHeader(stringResource(R.string.advice))
    Text(stringResource(R.string.advice_after_days), style = Ds.type.sm.copy(color = DsColors.Ink2))
}
