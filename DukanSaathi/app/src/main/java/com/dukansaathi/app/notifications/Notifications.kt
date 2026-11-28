package com.dukansaathi.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dukansaathi.app.MainActivity
import com.dukansaathi.app.R

object NotificationHelper {
    const val CH_PROMISE = "promises"
    const val CH_BRIEFING = "briefing"
    const val CH_SYNC = "sync"
    const val EXTRA_ROUTE = "route"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(listOf(
            NotificationChannel(CH_PROMISE, context.getString(R.string.channel_promises), NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_BRIEFING, context.getString(R.string.channel_briefing), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_SYNC, context.getString(R.string.channel_sync), NotificationManager.IMPORTANCE_LOW),
        ))
    }

    fun canPost(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED ||
            android.os.Build.VERSION.SDK_INT < 33

    private fun routeIntent(context: Context, route: String, requestCode: Int): PendingIntent {
        val i = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ROUTE, route)
        }
        return PendingIntent.getActivity(context, requestCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** "Aaj Nasreen Bibi ka wada hai" with Yaad Dilao / Payment likhein actions. */
    fun showPromise(context: Context, customerId: Long, title: String, body: String) {
        if (!canPost(context)) return
        val id = (1000 + customerId).toInt()
        val n = NotificationCompat.Builder(context, CH_PROMISE)
            .setSmallIcon(R.drawable.ic_stat_ds)
            .setColor(0xFF6B1E2E.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(routeIntent(context, "customer/$customerId", id))
            .addAction(0, context.getString(R.string.action_remind), routeIntent(context, "whatsapp/$customerId", id + 1))
            .addAction(0, context.getString(R.string.action_record_payment), routeIntent(context, "entry?type=PAYMENT&customerId=$customerId", id + 2))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id, n)
    }

    fun showBriefing(context: Context, title: String, body: String) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CH_BRIEFING)
            .setSmallIcon(R.drawable.ic_stat_ds)
            .setColor(0xFF6B1E2E.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(routeIntent(context, "briefing", 2))
            .addAction(0, context.getString(R.string.action_listen), routeIntent(context, "briefing?autoplay=true", 3))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(2, n)
    }

    fun showSyncDone(context: Context, title: String, body: String) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CH_SYNC)
            .setSmallIcon(R.drawable.ic_stat_ds)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(routeIntent(context, "sync", 4))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(4, n)
    }
}
