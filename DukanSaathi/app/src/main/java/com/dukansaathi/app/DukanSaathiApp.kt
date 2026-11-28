package com.dukansaathi.app

import android.app.Application
import com.dukansaathi.app.data.sync.SyncScheduler
import com.dukansaathi.app.di.AppContainer
import com.dukansaathi.app.notifications.NotificationHelper
import com.dukansaathi.app.notifications.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DukanSaathiApp : Application() {
    lateinit var container: AppContainer
        private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.createChannels(this)
        SyncScheduler.schedulePeriodic(this)
        appScope.launch {
            val shop = container.shopRepository.getShop()
            ReminderScheduler.schedule(this@DukanSaathiApp, shop?.openMinutes ?: (8 * 60))
            // Make sure today's recommendations exist when the app is opened.
            if (shop?.onboardingDone == true && container.prefs.lastAgentRunDay != container.clock.todayEpochDay()) {
                container.advisorRepository.runAgents()
            }
        }
    }
}
