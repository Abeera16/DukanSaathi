package com.dukansaathi.app.core.time

import com.dukansaathi.app.data.prefs.AppPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId

/**
 * Single source of "today". The demo control "Demo Date +1 Day" shifts it forward so
 * promises, overdue days and agents can be shown without waiting for real days.
 */
class AppClock(private val prefs: AppPreferences, private val zone: ZoneId = ZoneId.systemDefault()) {
    fun realToday(): LocalDate = LocalDate.now(zone)
    fun today(): LocalDate = realToday().plusDays(prefs.demoDayOffset.toLong())
    fun todayEpochDay(): Long = today().toEpochDay()
    val todayFlow: Flow<Long> = prefs.demoDayOffsetFlow.map { realToday().plusDays(it.toLong()).toEpochDay() }

    /** Timestamp for a new record: real time-of-day placed on the (possibly shifted) demo date. */
    fun nowMillis(): Long = System.currentTimeMillis() + prefs.demoDayOffset * 86_400_000L
}
