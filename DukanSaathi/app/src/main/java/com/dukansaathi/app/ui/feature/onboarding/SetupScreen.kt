package com.dukansaathi.app.ui.feature.onboarding

import android.app.TimePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.BtnKind
import com.dukansaathi.app.core.designsystem.Divider
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsCard
import com.dukansaathi.app.core.designsystem.DsCheckbox
import com.dukansaathi.app.core.designsystem.DsChip
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.DsRadio
import com.dukansaathi.app.core.designsystem.DsTextField
import com.dukansaathi.app.core.designsystem.IconBtn
import com.dukansaathi.app.core.designsystem.ProgressSteps
import com.dukansaathi.app.core.designsystem.SearchField
import com.dukansaathi.app.core.designsystem.UrduText
import com.dukansaathi.app.domain.model.AppLanguage
import com.dukansaathi.app.ui.common.Fmt
import com.dukansaathi.app.ui.common.appFactory

@Composable
fun SetupScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val vm: SetupViewModel = viewModel(factory = appFactory { app, _, _ -> SetupViewModel(app) })
    val s by vm.state.collectAsState()
    BackHandler { if (!vm.back()) onBack() }
    Column(Modifier.fillMaxSize().background(DsColors.Bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (s.step > 1) IconBtn(DsIcons.Back, stringResource(R.string.cd_back), { vm.back() }) else Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.setup_step, s.step, 4), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.weight(1f).padding(start = 8.dp))
            DsButton(stringResource(R.string.later), { vm.skip(onDone) }, kind = BtnKind.Text)
        }
        Column(Modifier.padding(horizontal = 16.dp)) { ProgressSteps(4, s.step) }
        Column(Modifier.weight(1f).padding(horizontal = 16.dp).padding(top = 16.dp)) {
            when (s.step) {
                1 -> StepShop(s, vm)
                2 -> StepLanguage(s, vm)
                3 -> StepCatalog(s, vm)
                else -> StepDistributor(s, vm)
            }
        }
        Divider()
        Row(Modifier.fillMaxWidth().background(DsColors.Surface).padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.step > 1) DsButton(stringResource(R.string.back), { vm.back() }, Modifier.weight(1f), BtnKind.Outline)
            DsButton(
                when (s.step) { 3 -> stringResource(R.string.next_with_count, s.checkedCount); 4 -> stringResource(R.string.finish); else -> stringResource(R.string.next) },
                { vm.next(onDone) }, Modifier.weight(1.6f), enabled = !s.saving,
            )
        }
    }
}

@Composable
private fun Header(title: Int, body: Int) {
    Text(stringResource(title), style = Ds.type.h1)
    Text(stringResource(body), style = Ds.type.sm.copy(color = DsColors.Ink2), modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun StepShop(s: SetupState, vm: SetupViewModel) {
    val ctx = LocalContext.current
    fun pick(current: Int, set: (Int) -> Unit) {
        TimePickerDialog(ctx, { _, h, m -> set(h * 60 + m) }, current / 60, current % 60, false).show()
    }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Header(R.string.setup_shop_title, R.string.setup_shop_body)
        Spacer(Modifier.height(16.dp))
        DsTextField(s.shopName, { v -> vm.update { it.copy(shopName = v) } }, stringResource(R.string.shop_name), error = if ("shopName" in s.errors) stringResource(R.string.err_required) else null)
        Spacer(Modifier.height(8.dp))
        DsTextField(s.area, { v -> vm.update { it.copy(area = v) } }, stringResource(R.string.shop_area), trailingIcon = DsIcons.Pin)
        Spacer(Modifier.height(8.dp))
        DsTextField(s.ownerName, { v -> vm.update { it.copy(ownerName = v) } }, stringResource(R.string.owner_name))
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DsTextField(Fmt.clock(s.openMinutes), {}, stringResource(R.string.open_time), Modifier.weight(1f), trailingIcon = DsIcons.Clock,
                onClick = { pick(s.openMinutes) { v -> vm.update { it.copy(openMinutes = v) } } })
            DsTextField(Fmt.clock(s.closeMinutes), {}, stringResource(R.string.close_time), Modifier.weight(1f), trailingIcon = DsIcons.Clock,
                onClick = { pick(s.closeMinutes) { v -> vm.update { it.copy(closeMinutes = v) } } },
                error = if ("hours" in s.errors) stringResource(R.string.err_hours) else null)
        }
        Text(stringResource(R.string.setup_briefing_hint), style = Ds.type.xs.copy(color = DsColors.Ink2), modifier = Modifier.padding(start = 14.dp, top = 4.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepLanguage(s: SetupState, vm: SetupViewModel) {
    val current = LanguageSwitcher.current()
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Header(R.string.setup_lang_title, R.string.setup_lang_body)
        Spacer(Modifier.height(16.dp))
        listOf(AppLanguage.URDU, AppLanguage.ENGLISH).forEach { lang ->
            val sel = lang == current
            DsCard(Modifier.fillMaxWidth().padding(bottom = 8.dp), selected = sel, onClick = { LanguageSwitcher.apply(lang) }) {
                Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    DsRadio(sel)
                    Column {
                        if (lang == AppLanguage.URDU) UrduText("اردو", style = Ds.type.urduLarge) else Text("English", style = Ds.type.h2)
                        Text(stringResource(if (lang == AppLanguage.URDU) R.string.lang_urdu_hint else R.string.lang_english_hint), style = Ds.type.sm.copy(color = DsColors.Ink2))
                    }
                }
            }
        }
        Text(stringResource(R.string.setup_voice_q), style = Ds.type.label, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DsChip("Urdu", s.voiceUrdu, { vm.update { it.copy(voiceUrdu = !it.voiceUrdu) } })
            DsChip("Punjabi mix", s.voicePunjabi, { vm.update { it.copy(voicePunjabi = !it.voicePunjabi) } })
            DsChip("English", s.voiceEnglish, { vm.update { it.copy(voiceEnglish = !it.voiceEnglish) } })
        }
        Text(stringResource(R.string.change_later_settings), style = Ds.type.xs.copy(color = DsColors.Ink2), modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun StepCatalog(s: SetupState, vm: SetupViewModel) {
    val rows = s.catalog.filter { (s.category == null || it.item.category == s.category) && (s.query.isBlank() || it.item.name.contains(s.query, true) || it.item.aliases.contains(s.query, true)) }
    Column {
        Header(R.string.setup_catalog_title, R.string.setup_catalog_body)
        Spacer(Modifier.height(12.dp))
        SearchField(s.query, { q -> vm.update { it.copy(query = q) } }, stringResource(R.string.search_product))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DsChip(stringResource(R.string.all), s.category == null, { vm.update { it.copy(category = null) } }, count = s.catalog.size)
            s.categories.forEach { cat -> DsChip(cat, s.category == cat, { vm.update { it.copy(category = cat) } }) }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(rows, key = { it.item.name }) { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DsCheckbox(row.checked) { vm.toggleItem(row.item.name) }
                    Text(row.item.name, style = Ds.type.h3, modifier = Modifier.weight(1f).clickable { vm.toggleItem(row.item.name) })
                    val err = "price:${row.item.name}" in s.errors
                    Row(
                        Modifier.width(100.dp).heightIn(min = 40.dp)
                            .background(DsColors.Surface, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Rs ", style = Ds.type.sm.copy(color = DsColors.Ink2))
                        BasicTextField(row.priceText, { vm.setPrice(row.item.name, it) }, singleLine = true,
                            textStyle = Ds.type.num.copy(color = if (err) DsColors.CritInk else DsColors.Ink),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                }
                Divider()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepDistributor(s: SetupState, vm: SetupViewModel) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Header(R.string.setup_dist_title, R.string.setup_dist_body)
        s.distributors.forEachIndexed { i, d ->
            Spacer(Modifier.height(16.dp))
            DsTextField(d.name, { vm.updateDistributor(i, d.copy(name = it)) }, stringResource(R.string.distributor_name))
            Spacer(Modifier.height(8.dp))
            DsTextField(d.phone, { vm.updateDistributor(i, d.copy(phone = it)) }, stringResource(R.string.phone_whatsapp), prefix = "+92",
                keyboardType = KeyboardType.Phone, error = if ("phone:$i" in s.errors) stringResource(R.string.err_phone) else null)
            Spacer(Modifier.height(8.dp))
            DsTextField(d.supplies, { vm.updateDistributor(i, d.copy(supplies = it)) }, stringResource(R.string.distributor_supplies))
            Text(stringResource(R.string.delivery_days), style = Ds.type.label, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..7).forEach { day ->
                    DsChip(Fmt.weekdayByIso(day, LanguageSwitcher.current() == AppLanguage.URDU), day in d.days, {
                        vm.updateDistributor(i, d.copy(days = if (day in d.days) d.days - day else d.days + day))
                    })
                }
            }
        }
        DsButton(stringResource(R.string.add_distributor), { vm.addDistributor() }, Modifier.padding(top = 12.dp), BtnKind.Text, icon = DsIcons.Plus)
        Spacer(Modifier.height(24.dp))
    }
}
