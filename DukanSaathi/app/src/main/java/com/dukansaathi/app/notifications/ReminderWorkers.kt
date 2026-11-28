package com.dukansaathi.app.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dukansaathi.app.DukanSaathiApp
import com.dukansaathi.app.R
import com.dukansaathi.app.data.db.toDomain
import com.dukansaathi.app.domain.ledger.Ledger
import com.dukansaathi.app.domain.money.Money
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/** Each morning: one notification per customer whose payment promise falls today. */
class PromiseReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as DukanSaathiApp).container
        if (!c.prefs.promiseRemindersEnabled) return Result.success()
        val db = c.database
        val today = c.clock.todayEpochDay()
        val txns = db.transactionDao().getAll().map { it.toDomain() }
        for (p in db.promiseDao().dueOn(today)) {
            val cust = db.customerDao().get(p.customerId) ?: continue
            val balance = Ledger.balance(txns.filter { it.customerId == cust.id })
            if (balance <= 0) continue
            NotificationHelper.showPromise(
                applicationContext, cust.id,
                applicationContext.getString(R.string.notif_promise_title, cust.name),
                applicationContext.getString(R.string.notif_promise_body, Money.format(balance)),
            )
        }
        return Result.success()
    }
}

/** At opening time minus one hour: run the agents and announce the morning briefing. */
class MorningBriefingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as DukanSaathiApp).container
        val count = c.advisorRepository.runAgents()
        if (c.prefs.briefingEnabled && count > 0) {
            NotificationHelper.showBriefing(
                applicationContext,
                applicationContext.getString(R.string.notif_briefing_title),
                applicationContext.getString(R.string.notif_briefing_body, minOf(3, count)),
            )
        }
        return Result.success()
    }
}

object ReminderScheduler {
    private const val PROMISES = "promise-reminders"
    private const val BRIEFING = "morning-briefing"

    private fun delayUntil(time: LocalTime): Long {
        val now = LocalDateTime.now()
        var next = now.with(time)
        if (!next.isAfter(now)) next = next.plusDays(1)
        return Duration.between(now, next).toMillis()
    }

    /** Promise reminders at 9:00; briefing one hour before the shop opens. Re-run when shop hours change. */
    fun schedule(context: Context, openMinutes: Int) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork(
            PROMISES, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<PromiseReminderWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(delayUntil(LocalTime.of(9, 0)), TimeUnit.MILLISECONDS).build(),
        )
        val briefingAt = (openMinutes - 60).coerceIn(0, 23 * 60 + 59)
        wm.enqueueUniquePeriodicWork(
            BRIEFING, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<MorningBriefingWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(delayUntil(LocalTime.of(briefingAt / 60, briefingAt % 60)), TimeUnit.MILLISECONDS).build(),
        )
    }

    /** Demo helper: fire both jobs immediately (used after "Demo Date +1 Day"). */
    fun runNow(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniqueWork("promise-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<PromiseReminderWorker>().build())
        wm.enqueueUniqueWork("briefing-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<MorningBriefingWorker>().build())
    }
}
