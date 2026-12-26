package com.example.planer

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.runBlocking

/** Планировщик точных будильников для напоминаний. */
object AlarmScheduler {

    private fun pendingIntent(context: Context, id: Long, title: String): PendingIntent {
        val intent = Intent(context, NotificationReceiver::class.java)
            .putExtra(NotificationReceiver.EXTRA_ID, id)
            .putExtra(NotificationReceiver.EXTRA_TITLE, title)
        return PendingIntent.getBroadcast(
            context,
            id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(context: Context, id: Long, title: String, time: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = pendingIntent(context, id, title)
        if (am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pi)
        } else {
            // Нет разрешения на точные будильники — сработает с точностью до ~10 минут
            am.setWindow(AlarmManager.RTC_WAKEUP, time, 10 * 60 * 1000L, pi)
        }
    }

    fun cancel(context: Context, id: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pendingIntent(context, id, ""))
    }
}

/** Срабатывает в заданное время и показывает уведомление. */
class NotificationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, 0)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: return

        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID, "Напоминания", NotificationManager.IMPORTANCE_HIGH
        )
        manager.createNotificationChannel(channel)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return

        val openApp = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Напоминание")
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .build()

        manager.notify(id.toInt(), notification)
    }

    companion object {
        const val CHANNEL_ID = "reminders"
        const val EXTRA_ID = "extra_id"
        const val EXTRA_TITLE = "extra_title"
    }
}

/** После перезагрузки телефона все будильники стираются — ставим их заново. */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val reminders = runBlocking {
            AppDatabase.get(context).reminderDao().future(System.currentTimeMillis())
        }
        reminders.forEach { AlarmScheduler.schedule(context, it.id, it.title, it.time) }
    }
}
