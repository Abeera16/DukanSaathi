package com.dukansaathi.app.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.Avatar
import com.dukansaathi.app.core.designsystem.BtnKind
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.LeadIcon
import com.dukansaathi.app.core.designsystem.ListRow
import com.dukansaathi.app.core.designsystem.SearchField
import com.dukansaathi.app.domain.model.Customer
import com.dukansaathi.app.domain.model.Product
import com.dukansaathi.app.domain.money.Money

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerPickerSheet(customers: List<Customer>, balances: Map<Long, Long>, onPick: (Customer) -> Unit, onNew: (String) -> Unit, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = DsColors.Surface) {
        Column(Modifier.fillMaxHeight(0.85f).padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.choose_customer), style = Ds.type.h2, modifier = Modifier.padding(bottom = 12.dp))
            SearchField(q, { q = it }, stringResource(R.string.search_customer))
            val list = customers.filter { q.isBlank() || it.name.contains(q, true) || it.locality.contains(q, true) || it.phone.contains(q) }
            LazyColumn(Modifier.weight(1f)) {
                items(list, key = { it.id }) { c ->
                    ListRow(c.name, subtitle = listOf(c.locality, stringResource(R.string.balance_short, Money.format(balances[c.id] ?: 0))).filter { it.isNotBlank() }.joinToString(" · "),
                        lead = { Avatar(c.name) }, onClick = { onPick(c) })
                }
            }
            if (q.isNotBlank()) DsButton(stringResource(R.string.new_customer_named, q), { onNew(q) }, Modifier.fillMaxWidth().padding(vertical = 12.dp), BtnKind.Outline, icon = DsIcons.Plus)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductPickerSheet(products: List<Product>, onPick: (Product) -> Unit, onDismiss: () -> Unit, onNew: ((String) -> Unit)? = null) {
    var q by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = DsColors.Surface) {
        Column(Modifier.fillMaxHeight(0.85f).padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.choose_product), style = Ds.type.h2, modifier = Modifier.padding(bottom = 12.dp))
            SearchField(q, { q = it }, stringResource(R.string.search_product))
            val list = products.filter { q.isBlank() || it.name.contains(q, true) || it.aliases.any { a -> a.contains(q, true) } }
            LazyColumn(Modifier.weight(1f)) {
                items(list, key = { it.id }) { p ->
                    ListRow(p.name, subtitle = "${Money.format(p.price)} · ${stringResource(R.string.in_stock_short, Money.qty(p.quantity))}",
                        lead = { LeadIcon(DsIcons.Box) }, onClick = { onPick(p) })
                }
            }
            if (q.isNotBlank() && onNew != null) DsButton(stringResource(R.string.use_name, q), { onNew(q) }, Modifier.fillMaxWidth().padding(vertical = 12.dp), BtnKind.Outline, icon = DsIcons.Plus)
        }
    }
}
