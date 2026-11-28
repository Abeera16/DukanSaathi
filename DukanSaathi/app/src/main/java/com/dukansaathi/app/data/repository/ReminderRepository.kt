package com.dukansaathi.app.data.repository

import com.dukansaathi.app.core.time.AppClock
import com.dukansaathi.app.data.db.AppDatabase
import com.dukansaathi.app.data.db.ReminderEntity

class ReminderRepository(private val db: AppDatabase, private val clock: AppClock) {
    /** Logged only after the shopkeeper confirms the WhatsApp message was actually sent. */
    suspend fun logWhatsAppReminder(customerId: Long) {
        db.reminderDao().insert(ReminderEntity(customerId = customerId, epochDay = clock.todayEpochDay(), createdAt = clock.nowMillis()))
    }
}
