package com.dukansaathi.app.ui.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.R
import com.dukansaathi.app.core.designsystem.BtnKind
import com.dukansaathi.app.core.designsystem.BtnSize
import com.dukansaathi.app.core.designsystem.Divider
import com.dukansaathi.app.core.designsystem.Ds
import com.dukansaathi.app.core.designsystem.DsButton
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DsIcons
import com.dukansaathi.app.core.designsystem.Monogram
import com.dukansaathi.app.core.designsystem.Segmented
import com.dukansaathi.app.core.designsystem.UrduText
import com.dukansaathi.app.domain.model.AppLanguage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Branded splash (after the system splash): maroon, "Ds" monogram, wordmark and gold Urdu name. */
@Composable
fun SplashRoute(onReady: (onboarded: Boolean) -> Unit) {
    val app = LocalContext.current.applicationContext as DukanSaathiApp
    val online by app.container.network.online.collectAsState(initial = true)
    LaunchedEffect(Unit) {
        val shop = app.container.shopRepository.shop.first()
        delay(900)
        onReady(shop?.onboardingDone == true)
    }
    Column(Modifier.fillMaxSize().background(DsColors.Primary).statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Monogram(96.dp, background = Color.White, letters = DsColors.Primary)
        Spacer(Modifier.height(24.dp))
        Text("DukanSaathi", style = Ds.type.h1.copy(fontFamily = com.dukansaathi.app.core.designsystem.Fraunces, fontSize = Ds.type.big.fontSize, color = Color.White))
        UrduText("دکان ساتھی", style = Ds.type.urduLarge.copy(fontSize = Ds.type.urduLarge.fontSize * 1.05f), color = DsColors.Gold, align = TextAlign.Center)
        if (!online) {
            Row(Modifier.padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(DsIcons.Cloudoff, null, tint = DsColors.OnHero2, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.splash_offline), style = Ds.type.sm.copy(color = DsColors.OnHero2))
            }
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.width(96.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x2EFFFFFF))) {
            Box(Modifier.width(40.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(DsColors.Gold))
        }
        Text(if (!online) stringResource(R.string.splash_opening_khata) else "", style = Ds.type.xs.copy(color = DsColors.OnHero2), modifier = Modifier.padding(top = 10.dp, bottom = 40.dp))
    }
}

@Composable
fun WelcomeScreen(onStart: () -> Unit, onDemo: () -> Unit) {
    val app = LocalContext.current.applicationContext as DukanSaathiApp
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val lang = LanguageSwitcher.current()
    val restoreMsg = stringResource(R.string.restore_needs_server)
    Box(Modifier.fillMaxSize().background(DsColors.Bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(40.dp))
            Monogram(64.dp)
            Text(stringResource(R.string.welcome_title), style = Ds.type.h1.copy(fontSize = Ds.type.h1.fontSize * 1.18f), modifier = Modifier.padding(top = 24.dp))
            Text(stringResource(R.string.welcome_body), style = Ds.type.body1.copy(color = DsColors.Ink2), modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(16.dp))
            listOf(
                Triple(DsIcons.Mic, R.string.welcome_p1_title, R.string.welcome_p1_body),
                Triple(DsIcons.Book, R.string.welcome_p2_title, R.string.welcome_p2_body),
                Triple(DsIcons.Cloudoff, R.string.welcome_p3_title, R.string.welcome_p3_body),
            ).forEach { (icon, t, b) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(icon, null, tint = DsColors.Ink2)
                    Column { Text(stringResource(t), style = Ds.type.h3); Text(stringResource(b), style = Ds.type.sm.copy(color = DsColors.Ink2)) }
                }
                Divider()
            }
            Spacer(Modifier.height(32.dp))
            Text(stringResource(R.string.language), style = Ds.type.label)
            Spacer(Modifier.height(8.dp))
            Segmented(
                options = listOf(AppLanguage.URDU to "اردو", AppLanguage.ENGLISH to "English"),
                selected = lang, onSelect = { LanguageSwitcher.apply(it) }, urduLabels = setOf(AppLanguage.URDU),
            )
            DsButton(stringResource(R.string.start), onStart, Modifier.fillMaxWidth().padding(top = 16.dp), size = BtnSize.Large)
            DsButton(stringResource(R.string.restore_old_data), { scope.launch { snack.showSnackbar(restoreMsg) } }, Modifier.fillMaxWidth().padding(top = 4.dp), kind = BtnKind.Text)
            DsButton(stringResource(R.string.load_demo_shop), {
                scope.launch { app.container.demoSeeder.seed(); app.container.advisorRepository.runAgents(); onDemo() }
            }, Modifier.fillMaxWidth().padding(bottom = 16.dp), kind = BtnKind.Text, size = BtnSize.Small)
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}
