package com.dukansaathi.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.compose.rememberNavController
import com.dukansaathi.app.core.designsystem.DsColors
import com.dukansaathi.app.core.designsystem.DukanSaathiTheme
import com.dukansaathi.app.notifications.NotificationHelper
import com.dukansaathi.app.ui.common.GlobalSnackbar
import com.dukansaathi.app.ui.navigation.AppNavHost

class MainActivity : AppCompatActivity() {
    private var pendingRoute by mutableStateOf<String?>(null)

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val unlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode != RESULT_OK) finish()
    }

    /** Optional app lock (Settings → Privacy): asks for the phone's own PIN / pattern / fingerprint. */
    @Suppress("DEPRECATION")
    private fun requireUnlockIfEnabled() {
        val app = application as DukanSaathiApp
        if (!app.container.prefs.appLockEnabled) return
        val km = getSystemService(android.app.KeyguardManager::class.java)
        if (!km.isDeviceSecure) return
        km.createConfirmDeviceCredentialIntent(getString(R.string.app_name), getString(R.string.app_lock_sub))?.let { unlock.launch(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingRoute = intent?.getStringExtra(NotificationHelper.EXTRA_ROUTE)
        if (savedInstanceState == null) requireUnlockIfEnabled()
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent {
            val urdu = LocalConfiguration.current.locales[0].language == "ur"
            DukanSaathiTheme(urdu = urdu) {
                Box(Modifier.fillMaxSize().background(DsColors.Bg)) {
                    val nav = rememberNavController()
                    AppNavHost(nav, pendingRoute, onPendingConsumed = { pendingRoute = null })
                    GlobalSnackbar()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(NotificationHelper.EXTRA_ROUTE)?.let { pendingRoute = it }
    }
}
