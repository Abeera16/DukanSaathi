package com.dukansaathi.app.data.prefs

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

enum class VoiceEngine { LIVE, RECORD }

/** Small key/value settings (SharedPreferences) exposed as Flows. */
class AppPreferences(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("dukansaathi_prefs", Context.MODE_PRIVATE)

    private fun <T> observe(read: () -> T): Flow<T> = callbackFlow {
        trySend(read())
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(read()) }
        sp.registerOnSharedPreferenceChangeListener(l)
        awaitClose { sp.unregisterOnSharedPreferenceChangeListener(l) }
    }.distinctUntilChanged()

    // ---- demo
    var demoDayOffset: Int
        get() = sp.getInt(K_DEMO_OFFSET, 0)
        set(v) = sp.edit().putInt(K_DEMO_OFFSET, v).apply()
    val demoDayOffsetFlow: Flow<Int> = observe { demoDayOffset }

    var lastAgentRunDay: Long
        get() = sp.getLong(K_LAST_AGENT_DAY, -1)
        set(v) = sp.edit().putLong(K_LAST_AGENT_DAY, v).apply()

    var lastRecordingPath: String?
        get() = sp.getString(K_LAST_RECORDING, null)
        set(v) = sp.edit().putString(K_LAST_RECORDING, v).apply()

    // ---- voice
    var voiceEngine: VoiceEngine
        get() = runCatching { VoiceEngine.valueOf(sp.getString(K_VOICE_ENGINE, VoiceEngine.LIVE.name)!!) }.getOrDefault(VoiceEngine.LIVE)
        set(v) = sp.edit().putString(K_VOICE_ENGINE, v.name).apply()
    val voiceEngineFlow: Flow<VoiceEngine> = observe { voiceEngine }

    // ---- notifications
    var briefingEnabled: Boolean
        get() = sp.getBoolean(K_BRIEFING, true)
        set(v) = sp.edit().putBoolean(K_BRIEFING, v).apply()
    var promiseRemindersEnabled: Boolean
        get() = sp.getBoolean(K_PROMISE, true)
        set(v) = sp.edit().putBoolean(K_PROMISE, v).apply()
    var lowStockAlerts: Boolean
        get() = sp.getBoolean(K_LOW_STOCK, false)
        set(v) = sp.edit().putBoolean(K_LOW_STOCK, v).apply()

    // ---- privacy
    var appLockEnabled: Boolean
        get() = sp.getBoolean(K_LOCK, false)
        set(v) = sp.edit().putBoolean(K_LOCK, v).apply()
    var hideNumbers: Boolean
        get() = sp.getBoolean(K_HIDE_NUMBERS, true)
        set(v) = sp.edit().putBoolean(K_HIDE_NUMBERS, v).apply()
    var keepRecordings: Boolean
        get() = sp.getBoolean(K_KEEP_REC, false)
        set(v) = sp.edit().putBoolean(K_KEEP_REC, v).apply()
    var audioWifiOnly: Boolean
        get() = sp.getBoolean(K_WIFI_AUDIO, false)
        set(v) = sp.edit().putBoolean(K_WIFI_AUDIO, v).apply()

    // ---- sync status
    var lastSyncSuccessAt: Long
        get() = sp.getLong(K_SYNC_OK, 0)
        set(v) = sp.edit().putLong(K_SYNC_OK, v).apply()
    var lastSyncError: String?
        get() = sp.getString(K_SYNC_ERR, null)
        set(v) = sp.edit().putString(K_SYNC_ERR, v).apply()
    var syncAttempts: Int
        get() = sp.getInt(K_SYNC_ATTEMPTS, 0)
        set(v) = sp.edit().putInt(K_SYNC_ATTEMPTS, v).apply()
    var insightsFetchedAt: Long
        get() = sp.getLong(K_INSIGHTS_AT, 0)
        set(v) = sp.edit().putLong(K_INSIGHTS_AT, v).apply()

    data class SyncStatus(val lastSuccessAt: Long, val lastError: String?, val attempts: Int)
    val syncStatusFlow: Flow<SyncStatus> = observe { SyncStatus(lastSyncSuccessAt, lastSyncError, syncAttempts) }

    /** Generic change ticker for settings screens. */
    val changes: Flow<Long> = observe { System.nanoTime() }

    companion object {
        private const val K_DEMO_OFFSET = "demo_day_offset"
        private const val K_LAST_AGENT_DAY = "last_agent_day"
        private const val K_LAST_RECORDING = "last_recording"
        private const val K_VOICE_ENGINE = "voice_engine"
        private const val K_BRIEFING = "notif_briefing"
        private const val K_PROMISE = "notif_promise"
        private const val K_LOW_STOCK = "notif_low_stock"
        private const val K_LOCK = "app_lock"
        private const val K_HIDE_NUMBERS = "hide_numbers"
        private const val K_KEEP_REC = "keep_recordings"
        private const val K_WIFI_AUDIO = "audio_wifi_only"
        private const val K_SYNC_OK = "sync_ok_at"
        private const val K_SYNC_ERR = "sync_error"
        private const val K_SYNC_ATTEMPTS = "sync_attempts"
        private const val K_INSIGHTS_AT = "insights_at"
    }
}
