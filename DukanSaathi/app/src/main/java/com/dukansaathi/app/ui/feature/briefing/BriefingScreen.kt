package com.dukansaathi.app.ui.feature.briefing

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsTopBar
import com.dukansaathi.app.core.designsystem.EmptyState
import com.dukansaathi.app.core.designsystem.IconBtn
import com.dukansaathi.app.core.designsystem.NavIcon
import com.dukansaathi.app.core.designsystem.SoftCard
import com.dukansaathi.app.core.designsystem.UrduText
import com.dukansaathi.app.domain.agents.AdvisorEngine
import com.dukansaathi.app.domain.ledger.Ledger
import com.dukansaathi.app.domain.model.RecStatus
import com.dukansaathi.app.domain.model.RecType
import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.domain.money.Money
import com.dukansaathi.app.ui.common.RecCard
import com.dukansaathi.app.ui.common.appFactory
import com.dukansaathi.app.ui.common.recSubtitle
import com.dukansaathi.app.ui.common.recTitle
import com.dukansaathi.app.ui.common.toRecCard
import com.dukansaathi.app.ui.common.Fmt
import com.dukansaathi.app.ui.feature.onboarding.LanguageSwitcher
import com.dukansaathi.app.ui.navigation.Routes
import com.dukansaathi.app.domain.model.AppLanguage
import com.dukansaathi.app.voice.BriefingSpeaker
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class BriefingState(
    val loading: Boolean = true,
    val owner: String = "",
    val today: Long = 0,
    val items: List<RecCard> = emptyList(),
    val yesterdaySale: Long = 0,
    val yesterdayCredit: Long = 0,
    val yesterdayCollected: Long = 0,
    val urduLines: List<String> = emptyList(),
)

class BriefingViewModel(app: DukanSaathiApp, handle: SavedStateHandle) : ViewModel() {
    private val c = app.container
    val autoplay: Boolean = handle.get<Boolean>("autoplay") ?: false
    val speaker = BriefingSpeaker(app)

    val state: StateFlow<BriefingState> = combine(c.snapshotRepository.snapshot, c.advisorRepository.today) { snap, recs ->
        val pending = recs.filter { it.status == RecStatus.PENDING }
        val topKeys = AdvisorEngine.briefing(pending.map { it.rec }).map { it.key }
        val top = topKeys.mapNotNull { k -> pending.firstOrNull { it.rec.key == k } }.map { toRecCard(it, snap) }
        val y = snap.today - 1
        val owner = snap.shop?.ownerName?.substringBefore(' ') ?: ""
        val lines = buildList {
            add("صبح بخیر $owner بھائی۔ آج ${top.size} کام ضروری ہیں۔")
            val ord = listOf("پہلا", "دوسرا", "تیسرا")
            top.forEachIndexed { i, card ->
                val r = card.stored.rec
                add(ord[i] + ": " + when (r.type) {
                    RecType.RESTOCK -> "${r.productName} کے ${Money.qty(r.suggestedQty)} منگوائیں، اسٹاک جلد ختم ہو جائے گا۔"
                    RecType.COLLECTION -> "${r.productName} سے ${Money.group(r.amount)} روپے وصول کریں۔"
                    RecType.LOST_DEMAND -> "${r.productName} رکھنا شروع کریں، گاہک بار بار مانگ رہے ہیں۔"
                })
            }
            add("کل کی سیل ${Money.group(Ledger.salesOnDay(snap.txns, y))} روپے تھی۔")
        }
        BriefingState(
            loading = false, owner = owner, today = snap.today, items = top,
            yesterdaySale = Ledger.salesOnDay(snap.txns, y),
            yesterdayCredit = snap.txns.filter { it.epochDay == y && it.type == TxnType.CREDIT }.sumOf { it.amount },
            yesterdayCollected = Ledger.collectedOnDay(snap.txns, y), urduLines = lines,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BriefingState())

    override fun onCleared() { speaker.shutdown(); super.onCleared() }
}

@Composable
fun BriefingScreen(nav: NavHostController) {
    val vm: BriefingViewModel = viewModel(factory = appFactory { app, _, h -> BriefingViewModel(app, h) })
    val s by vm.state.collectAsState()
    val tts by vm.speaker.state.collectAsState()
    val urdu = LanguageSwitcher.current() == AppLanguage.URDU
    LaunchedEffect(tts.ready, s.loading) { if (vm.autoplay && tts.ready && !s.loading && !tts.speaking && tts.index < 0 && tts.progress == 0f) vm.speaker.speak(s.urduLines) }
    DisposableEffect(Unit) { onDispose { vm.speaker.pause() } }
    Column(Modifier.fillMaxSize().background(DsColors.Bg)) {
        DsTopBar(stringResource(R.string.morning_briefing), subtitle = Fmt.longDate(s.today, urdu), nav = NavIcon.Close, onNav = { nav.popBackStack() },
            actions = { IconBtn(DsIcons.Vol, stringResource(R.string.listen_urdu), { vm.speaker.speak(s.urduLines) }) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (!tts.speaking) UrduText("صبح بخیر ${s.owner} بھائی", Modifier.fillMaxWidth(), style = Ds.type.urduLarge)
            // player
            DsCard(Modifier.fillMaxWidth().padding(top = 4.dp), padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.size(56.dp).clip(CircleShape).background(DsColors.Primary).clickable {
                        if (tts.speaking) vm.speaker.pause() else vm.speaker.speak(s.urduLines, from = tts.index.coerceAtLeast(0))
                    }, contentAlignment = Alignment.Center) {
                        Icon(if (tts.speaking) DsIcons.Pause else DsIcons.Play, stringResource(if (tts.speaking) R.string.pause else R.string.play), tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(if (tts.urduAvailable) R.string.listen_urdu else R.string.listen_no_urdu_voice), style = Ds.type.h3)
                        LinearProgressIndicator(progress = { tts.progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), color = DsColors.Primary, trackColor = DsColors.Surface3)
                        Text(stringResource(R.string.lines_progress, (tts.index + 1).coerceAtLeast(0), s.urduLines.size), style = Ds.type.xs.copy(color = DsColors.Ink2), modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            if (tts.speaking) {
                DsCard(Modifier.fillMaxWidth().padding(top = 8.dp), padding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                    UrduText(stringResource(R.string.now_reading_ur), Modifier.fillMaxWidth(), style = Ds.type.urduText.copy(fontSize = Ds.type.xs.fontSize), color = DsColors.Ink2)
                    s.urduLines.forEachIndexed { i, line ->
                        val on = i == tts.index
                        UrduText(line, Modifier.fillMaxWidth().then(if (on) Modifier.clip(RoundedCornerShape(8.dp)).background(DsColors.PrimarySoft).padding(horizontal = 8.dp) else Modifier),
                            color = if (on) DsColors.Primary else DsColors.Ink3)
                    }
                }
            }
            Text(stringResource(R.string.todays_3_tasks), style = Ds.type.h3, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
            if (s.items.isEmpty() && !s.loading) EmptyState(DsIcons.Bulb, stringResource(R.string.no_advice_title), stringResource(R.string.no_advice_today))
            s.items.forEachIndexed { i, card ->
                val playingThis = tts.speaking && tts.index == i + 1
                DsCard(Modifier.fillMaxWidth().padding(top = 8.dp), selected = playingThis, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(DsColors.PrimarySoft), contentAlignment = Alignment.Center) { Text("${i + 1}", style = Ds.type.sm.copy(color = DsColors.Primary, fontWeight = FontWeight.SemiBold)) }
                        Column(Modifier.weight(1f)) {
                            Text(recTitle(card), style = Ds.type.h3)
                            Text(card.stored.rec.reason.ifBlank { recSubtitle(card) }, style = Ds.type.sm.copy(color = DsColors.Ink2))
                            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(DsIcons.Shield, null, tint = DsColors.Primary, modifier = Modifier.size(16.dp))
                                Text(" " + stringResource(R.string.verified_records), style = Ds.type.xs.copy(color = DsColors.Ink2), modifier = Modifier.weight(1f))
                                Text(stringResource(R.string.view) + " ›", style = Ds.type.sm.copy(color = DsColors.Primary, fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.clickable { nav.navigate(Routes.kyun(card.stored.id)) })
                            }
                        }
                    }
                }
            }
            Text(stringResource(R.string.yesterday), style = Ds.type.label, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            SoftCard(Modifier.fillMaxWidth()) {
                Row { Text(stringResource(R.string.sale), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.weight(1f)); Text(Money.format(s.yesterdaySale), style = Ds.type.sm.copy(fontWeight = FontWeight.SemiBold)) }
                Row { Text(stringResource(R.string.credit_given_collected), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.weight(1f)); Text("${Money.format(s.yesterdayCredit)} / ${Money.format(s.yesterdayCollected)}", style = Ds.type.sm.copy(fontWeight = FontWeight.SemiBold)) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
