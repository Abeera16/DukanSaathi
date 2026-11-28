package com.dukansaathi.app.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.BtnKind
import com.dukansaathi.app.core.designsystem.BtnSize
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsBadge
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.KeyValue
import com.dukansaathi.app.core.designsystem.SoftCard
import com.dukansaathi.app.core.designsystem.Tone
import com.dukansaathi.app.core.designsystem.UrduText
import com.dukansaathi.app.domain.model.TxnType

data class ConfirmModel(
    val type: TxnType,
    val customer: String?,
    val goods: String?,
    val amount: String?,
    val khata: String?,
    val stock: String?,
    val promise: String?,
)

/** "Kya yeh sahi hai?" — nothing is saved until the shopkeeper taps Haan. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfirmSheet(m: ConfirmModel, saving: Boolean, onYes: () -> Unit, onNo: () -> Unit, onEdit: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onEdit, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = DsColors.Surface) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(R.string.confirm_title), style = Ds.type.h1)
            UrduText("کیا یہ درست ہے؟", modifier = Modifier.fillMaxWidth(), align = TextAlign.End)
            SoftCard(Modifier.fillMaxWidth().padding(top = 8.dp), padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.kind), style = Ds.type.sm.copy(color = DsColors.Ink2))
                    DsBadge(txnTypeLabel(m.type), when (m.type) { TxnType.CREDIT -> Tone.Critical; TxnType.LOST_DEMAND -> Tone.Warning; else -> Tone.Brand })
                }
                val rows = listOfNotNull(
                    m.customer?.let { stringResource(R.string.customer) to it },
                    m.goods?.let { stringResource(R.string.goods) to it },
                    m.amount?.let { stringResource(R.string.amount) to it },
                    m.khata?.let { stringResource(R.string.khata) to it },
                    m.stock?.let { stringResource(R.string.stock) to it },
                    m.promise?.let { stringResource(R.string.promise) to it },
                )
                rows.forEachIndexed { i, (k, v) -> KeyValue(k, v, divider = i < rows.lastIndex, bold = k == stringResource(R.string.amount)) }
            }
            DsButton(stringResource(R.string.yes_save), onYes, Modifier.fillMaxWidth().padding(top = 16.dp), size = BtnSize.Large, icon = DsIcons.Check, enabled = !saving)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DsButton(stringResource(R.string.no), onNo, Modifier.weight(1f), BtnKind.Outline, icon = DsIcons.Close)
                DsButton(stringResource(R.string.edit), onEdit, Modifier.weight(1f), BtnKind.Outline, icon = DsIcons.Pencil)
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.undo_hint), style = Ds.type.xs.copy(color = DsColors.Ink2), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
    }
}
