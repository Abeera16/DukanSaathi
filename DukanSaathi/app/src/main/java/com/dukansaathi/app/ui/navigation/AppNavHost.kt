package com.dukansaathi.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.dukansaathi.app.core.designsystem.Tab
import com.dukansaathi.app.ui.feature.advisor.AdvisorScreen
import com.dukansaathi.app.ui.feature.advisor.KyunScreen
import com.dukansaathi.app.ui.feature.briefing.BriefingScreen
import com.dukansaathi.app.ui.feature.dashboard.DashboardScreen
import com.dukansaathi.app.ui.feature.entry.ManualEntryScreen
import com.dukansaathi.app.ui.feature.home.HomeScreen
import com.dukansaathi.app.ui.feature.khata.CustomerScreen
import com.dukansaathi.app.ui.feature.khata.KhataScreen
import com.dukansaathi.app.ui.feature.onboarding.SetupScreen
import com.dukansaathi.app.ui.feature.onboarding.SplashRoute
import com.dukansaathi.app.ui.feature.onboarding.WelcomeScreen
import com.dukansaathi.app.ui.feature.settings.PrivacyScreen
import com.dukansaathi.app.ui.feature.settings.SettingsScreen
import com.dukansaathi.app.ui.feature.settings.SyncScreen
import com.dukansaathi.app.ui.feature.stock.EditStockScreen
import com.dukansaathi.app.ui.feature.stock.StockScreen
import com.dukansaathi.app.ui.feature.voice.VoiceScreen
import com.dukansaathi.app.ui.feature.whatsapp.WhatsAppScreen

object Routes {
    const val SPLASH = "splash"
    const val WELCOME = "welcome"
    const val SETUP = "setup"
    const val HOME = "home"
    const val KHATA = "khata"
    const val STOCK = "stock"
    const val DASHBOARD = "dashboard"
    const val VOICE = "voice"
    const val ENTRY = "entry?type={type}&customerId={customerId}&productId={productId}"
    const val CUSTOMER = "customer/{id}"
    const val EDIT_STOCK = "stock/edit/{id}"
    const val ADVISOR = "advisor"
    const val KYUN = "kyun/{id}"
    const val WHATSAPP = "whatsapp/{customerId}"
    const val BRIEFING = "briefing?autoplay={autoplay}"
    const val SETTINGS = "settings"
    const val PRIVACY = "privacy"
    const val SYNC = "sync"

    fun entry(type: String? = null, customerId: Long? = null, productId: Long? = null) =
        "entry?type=${type ?: ""}&customerId=${customerId ?: -1}&productId=${productId ?: -1}"
    fun customer(id: Long) = "customer/$id"
    fun editStock(id: Long) = "stock/edit/$id"
    fun kyun(id: Long) = "kyun/$id"
    fun whatsapp(customerId: Long) = "whatsapp/$customerId"
    fun briefing(autoplay: Boolean = false) = "briefing?autoplay=$autoplay"
}

/** Navigates between bottom-nav tabs without stacking them. */
fun NavHostController.goTab(tab: Tab) {
    navigate(tab.route) {
        popUpTo(Routes.HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
fun AppNavHost(nav: NavHostController, pendingRoute: String?, onPendingConsumed: () -> Unit) {
    NavHost(nav, startDestination = Routes.SPLASH) {
        composable(Routes.SPLASH) {
            SplashRoute(onReady = { onboarded ->
                nav.navigate(if (onboarded) Routes.HOME else Routes.WELCOME) { popUpTo(Routes.SPLASH) { inclusive = true } }
            })
        }
        composable(Routes.WELCOME) { WelcomeScreen(onStart = { nav.navigate(Routes.SETUP) }, onDemo = { nav.navigate(Routes.HOME) { popUpTo(0) } }) }
        composable(Routes.SETUP) { SetupScreen(onBack = { nav.popBackStack() }, onDone = { nav.navigate(Routes.HOME) { popUpTo(0) } }) }
        composable(Routes.HOME) { HomeScreen(nav) }
        composable(Routes.KHATA) { KhataScreen(nav) }
        composable(Routes.STOCK) { StockScreen(nav) }
        composable(Routes.DASHBOARD) { DashboardScreen(nav) }
        composable(Routes.VOICE) { VoiceScreen(nav) }
        composable(
            Routes.ENTRY,
            arguments = listOf(
                navArgument("type") { type = NavType.StringType; defaultValue = "" },
                navArgument("customerId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("productId") { type = NavType.LongType; defaultValue = -1L },
            ),
        ) { ManualEntryScreen(nav) }
        composable(Routes.CUSTOMER, arguments = listOf(navArgument("id") { type = NavType.LongType })) { CustomerScreen(nav) }
        composable(Routes.EDIT_STOCK, arguments = listOf(navArgument("id") { type = NavType.LongType })) { EditStockScreen(nav) }
        composable(Routes.ADVISOR) { AdvisorScreen(nav) }
        composable(Routes.KYUN, arguments = listOf(navArgument("id") { type = NavType.LongType })) { KyunScreen(nav) }
        composable(Routes.WHATSAPP, arguments = listOf(navArgument("customerId") { type = NavType.LongType })) { WhatsAppScreen(nav) }
        composable(Routes.BRIEFING, arguments = listOf(navArgument("autoplay") { type = NavType.BoolType; defaultValue = false })) { BriefingScreen(nav) }
        composable(Routes.SETTINGS) { SettingsScreen(nav) }
        composable(Routes.PRIVACY) { PrivacyScreen(nav) }
        composable(Routes.SYNC) { SyncScreen(nav) }
    }
    // Deep links from notifications (e.g. "whatsapp/12", "entry?type=PAYMENT&customerId=12").
    LaunchedEffect(pendingRoute) {
        val r = pendingRoute ?: return@LaunchedEffect
        val current = nav.currentDestination?.route
        if (current != null && current != Routes.SPLASH && current != Routes.WELCOME) {
            runCatching { nav.navigate(r) }
            onPendingConsumed()
        }
    }
}
