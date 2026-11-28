package com.dukansaathi.app.ui.common

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.LeadIcon
import com.dukansaathi.app.core.designsystem.ListRow
import com.dukansaathi.app.core.designsystem.Tone
import com.dukansaathi.app.domain.model.EntrySource
import com.dukansaathi.app.domain.model.Txn
import com.dukansaathi.app.domain.model.TxnType
import com.dukansaathi.app.domain.money.Money

/** One entry in "Haal hi ki entries" / sync queues. [synced]: null = don't show sync state. */
@Composable
fun TxnRow(t: Txn, customerName: String?, showDivider: Boolean = true, synced: Boolean? = null, failed: Boolean = false) {
    val (icon, tone) = when (t.type) {
        TxnType.SALE -> DsIcons.Receipt to Tone.Brand
        TxnType.CREDIT -> DsIcons.Credit to Tone.Critical
        TxnType.PAYMENT -> DsIcons.Cash to Tone.Brand
        TxnType.STOCK_IN, TxnType.STOCK_ADJUST -> DsIcons.Box to Tone.Neutral
        TxnType.LOST_DEMAND -> DsIcons.Lost to Tone.Warning
    }
    val what = when (t.type) {
        TxnType.SALE -> t.items.joinToString(", ") { "${it.name} × ${Money.qty(it.quantity)}" }.ifBlank { null }
        TxnType.CREDIT, TxnType.PAYMENT -> customerName
        else -> t.productName?.let { n -> if (t.type == TxnType.LOST_DEMAND) n else "$n ${if (t.quantity >= 0) "+" else ""}${Money.qty(t.quantity)}" }
    }
    val title = txnTypeLabel(t.type) + (what?.let { " · $it" } ?: "")
    val detail = when (t.type) {
        TxnType.CREDIT -> t.items.joinToString(", ") { "${it.name.substringBefore(' ')} ${Money.qty(it.quantity)}" }.ifBlank { null }
        TxnType.PAYMENT -> methodLabel(t.method)
        else -> if (t.source == EntrySource.VOICE) stringResource(R.string.by_voice) else null
    }
    val subtitle = Fmt.time(t.createdAt) + (detail?.let { " · $it" } ?: "")
    val amount = when (t.type) {
        TxnType.STOCK_IN, TxnType.STOCK_ADJUST -> "${Money.qty(t.quantity)}"
        TxnType.LOST_DEMAND -> "—"
        else -> Money.format(t.amount)
    }
    ListRow(
        title = title,
        lead = { LeadIcon(icon, tone) },
        trailingTitle = amount,
        showDivider = showDivider,
        subtitleContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(subtitle, style = Ds.type.sm.copy(color = DsColors.Ink2), maxLines = 1)
                when {
                    failed -> {}
                    synced == false -> {
                        Text(" · ", style = Ds.type.sm.copy(color = DsColors.Ink2))
                        Icon(DsIcons.Clock, null, tint = DsColors.WarnInk, modifier = Modifier.size(14.dp))
                        Text(" " + stringResource(R.string.sync_pending_short), style = Ds.type.sm.copy(color = DsColors.WarnInk))
                    }
                    synced == true -> {
                        Text(" · ", style = Ds.type.sm.copy(color = DsColors.Ink2))
                        Icon(DsIcons.Check, null, tint = DsColors.Primary, modifier = Modifier.size(14.dp))
                        Text(" " + stringResource(R.string.saved_safe), style = Ds.type.sm.copy(color = DsColors.Primary))
                    }
                }
            }
        },
        trailing = {
            when (t.type) {
                TxnType.CREDIT -> Text(stringResource(R.string.plus_khata), style = Ds.type.xs.copy(color = DsColors.CritInk))
                TxnType.PAYMENT -> Text(stringResource(R.string.minus_khata), style = Ds.type.xs.copy(color = DsColors.Primary))
                else -> { if (failed) com.dukansaathi.app.core.designsystem.DsBadge(stringResource(R.string.failed), Tone.Critical) }
            }
        },
    )
}
