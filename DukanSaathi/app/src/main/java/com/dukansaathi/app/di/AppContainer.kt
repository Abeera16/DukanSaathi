package com.dukansaathi.app.di

import android.content.Context
import com.dukansaathi.app.BuildConfig
import com.dukansaathi.app.core.time.AppClock
import com.dukansaathi.app.data.db.AppDatabase
import com.dukansaathi.app.data.prefs.AppPreferences
import com.dukansaathi.app.data.remote.ApiConfig
import com.dukansaathi.app.data.remote.NetworkModule
import com.dukansaathi.app.data.repository.AdvisorRepository
import com.dukansaathi.app.data.repository.CatalogRepository
import com.dukansaathi.app.data.repository.EntryRepository
import com.dukansaathi.app.data.repository.InsightRepository
import com.dukansaathi.app.data.repository.ReminderRepository
import com.dukansaathi.app.data.repository.ShopRepository
import com.dukansaathi.app.data.repository.SnapshotRepository
import com.dukansaathi.app.data.repository.SyncRepository
import com.dukansaathi.app.data.seed.DemoSeeder
import com.dukansaathi.app.data.sync.SyncScheduler

/** Manual dependency container (small app, no DI framework needed). */
class AppContainer(private val context: Context) {
    val prefs = AppPreferences(context)
    val clock = AppClock(prefs)
    val database: AppDatabase by lazy { AppDatabase.build(context) }
    val apiConfig: ApiConfig = ApiConfig.fromBuildConfig()
    private val api by lazy { NetworkModule.createApi(apiConfig, BuildConfig.DEBUG) }

    private val requestSync: () -> Unit = { SyncScheduler.syncNow(context) }

    val snapshotRepository by lazy { SnapshotRepository(database, clock) }
    val shopRepository by lazy { ShopRepository(context, database) }
    val catalogRepository by lazy { CatalogRepository(database, clock, requestSync) }
    val entryRepository by lazy { EntryRepository(database, clock, requestSync) }
    val reminderRepository by lazy { ReminderRepository(database, clock) }
    val advisorRepository by lazy { AdvisorRepository(database, clock, prefs, api) }
    val insightRepository by lazy { InsightRepository(database, prefs, api) }
    val syncRepository by lazy { SyncRepository(database, prefs, api) }
    val demoSeeder by lazy { DemoSeeder(database, clock) }
    val remoteApi get() = api
    val network by lazy { com.dukansaathi.app.core.NetworkMonitor(context) }
}
