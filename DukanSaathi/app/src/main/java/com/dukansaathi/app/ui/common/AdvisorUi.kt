package com.dukansaathi.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.BtnKind
import com.dukansaathi.app.core.designsystem.BtnSize
import com.dukansaathi.app.core.designsystem.Divider
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsBadge
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsRadio
import com.dukansaathi.app.core.designsystem.Tone
import com.dukansaathi.app.data.repository.ShopSnapshot
import com.dukansaathi.app.data.repository.StoredRecommendation
import com.dukansaathi.app.domain.model.EvidenceLine
import com.dukansaathi.app.domain.model.RecType
import com.dukansaathi.app.domain.money.Money

/** UI-ready recommendation with the context it needs (distributor, last payment). */
data class RecCard(val stored: StoredRecommendation, val distributor: String?, val distributorPhone: String?, val unit: String, val lastPaymentText: String?)

fun toRecCard(s: StoredRecommendation, snap: ShopSnapshot): RecCard {
    val product = s.rec.productId?.let { id -> snap.products.firstOrNull { it.id == id } }
    val dist = product?.distributorId?.let { id -> snap.distributors.firstOrNull { it.id == id } }
    val lastPay = s.rec.customerId?.let { cid ->
        snap.txns.filter { it.customerId == cid && it.type == com.dukansaathi.app.domain.model.TxnType.PAYMENT }.maxByOrNull { it.createdAt }
    }
    return RecCard(s, dist?.name, dist?.phone, product?.unit ?: "", lastPay?.let { "${Fmt.day(it.epochDay)} · ${Money.format(it.amount)}" })
}

@Composable
fun recTitle(c: RecCard): String {
    val r = c.stored.rec
    return when (r.type) {
        RecType.RESTOCK -> stringResource(R.string.rec_restock_title, r.productName, Money.qty(r.suggestedQty), c.unit)
        RecType.COLLECTION -> stringResource(R.string.rec_collect_title, r.productName)
        RecType.LOST_DEMAND -> stringResource(R.string.rec_lost_title, r.productName)
    }
}

@Composable
fun recSubtitle(c: RecCard): String {
    val r = c.stored.rec
    return when (r.type) {
        RecType.RESTOCK -> stringResource(R.string.rec_restock_sub, c.distributor ?: stringResource(R.string.distributor_none), Money.format(r.amount))
        RecType.COLLECTION -> c.lastPaymentText?.let { stringResource(R.string.rec_collect_sub, it) } ?: stringResource(R.string.rec_collect_sub_none)
        RecType.LOST_DEMAND -> stringResource(R.string.rec_lost_sub)
    }
}

@Composable
fun RecTypeBadge(type: RecType) = when (type) {
    RecType.RESTOCK -> DsBadge(stringResource(R.string.rec_type_restock), Tone.Warning, DsIcons.Box)
    RecType.COLLECTION -> DsBadge(stringResource(R.string.rec_type_collect), Tone.Critical, DsIcons.Cash)
    RecType.LOST_DEMAND -> DsBadge(stringResource(R.string.rec_type_lost), Tone.Neutral, DsIcons.Lost)
}

@Composable
fun EvidenceBox(lines: List<EvidenceLine>) {
    if (lines.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp).clip(RoundedCornerShape(10.dp)).background(DsColors.Bg).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        lines.forEach { l ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(l.label, style = Ds.type.sm.copy(color = DsColors.Ink2))
                Text(l.value, style = Ds.type.sm.copy(fontWeight = FontWeight.SemiBold, color = if (l.critical) DsColors.CritInk else DsColors.Ink))
            }
        }
    }
}

/** Action card: type badge → title → source → evidence → Haan / Nahi / Kyun?. */
@Composable
fun ActionCard(card: RecCard, onYes: () -> Unit, onNo: () -> Unit, onWhy: () -> Unit, showEvidence: Boolean = true, modifier: Modifier = Modifier) {
    val r = card.stored.rec
    DsCard(modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RecTypeBadge(r.type)
            Spacer(Modifier.weight(1f))
            if (r.priority <= 2) DsBadge(stringResource(R.string.priority_urgent), Tone.Neutral) else Text(stringResource(R.string.priority_suggestion), style = Ds.type.xs.copy(color = DsColors.Ink2))
        }
        Spacer(Modifier.height(8.dp))
        Text(recTitle(card), style = Ds.type.h3)
        Text(recSubtitle(card), style = Ds.type.sm.copy(color = DsColors.Ink2))
        if (showEvidence) EvidenceBox(r.cardLines) else Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            DsButton(stringResource(R.string.yes), onYes, Modifier.weight(1f), BtnKind.Primary, BtnSize.Small, if (r.type == RecType.COLLECTION) DsIcons.Chat else DsIcons.Check)
            DsButton(stringResource(R.string.no), onNo, Modifier.weight(1f), BtnKind.Outline, BtnSize.Small)
            DsButton(stringResource(R.string.why), onWhy, Modifier.weight(1f), BtnKind.Text, BtnSize.Small, DsIcons.Help)
        }
    }
}

/** "Kyun nahi?" — optional one-tap reason after Nahi. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeclineReasonSheet(subtitle: String, onDismiss: () -> Unit, onSend: (String?) -> Unit) {
    val reasons = listOf(
        stringResource(R.string.decline_already_ordered), stringResource(R.string.decline_no_supply),
        stringResource(R.string.decline_doesnt_sell), stringResource(R.string.decline_later), stringResource(R.string.decline_other),
    )
    var picked by remember { mutableIntStateOf(0) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = DsColors.Surface) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.decline_title), style = Ds.type.h2)
            Text(subtitle, style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(8.dp))
            reasons.forEachIndexed { i, r ->
                Row(Modifier.fillMaxWidth().height(52.dp).clickable { picked = i }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    DsRadio(picked == i); Text(r, style = Ds.type.body1)
                }
                Divider()
            }
            Row(Modifier.padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DsButton(stringResource(R.string.skip), { onSend(null) }, Modifier.weight(1f), BtnKind.Outline)
                DsButton(stringResource(R.string.send), { onSend(reasons[picked]) }, Modifier.weight(1.6f))
            }
        }
    }
}
