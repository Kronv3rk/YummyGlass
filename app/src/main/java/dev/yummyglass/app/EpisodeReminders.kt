package dev.yummyglass.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.serialization.json.*

internal data class EpisodeReminder(val id: String, val title: String, val epochSeconds: Long)

internal object EpisodeReminders {
    private const val ACTION = "dev.yummyglass.app.EPISODE_REMINDER"
    private const val CHANNEL = "episode_reminders"
    private fun prefs(context: Context) = context.getSharedPreferences("episode_reminders", Context.MODE_PRIVATE)
    private fun alarm(context: Context) = context.getSystemService(AlarmManager::class.java)
    private fun notificationManager(context: Context) = context.getSystemService(NotificationManager::class.java)
    private fun idNumber(id: String): Int = id.toInt().also { require(it > 0) }

    fun permitted(context: Context): Boolean {
        val manager = notificationManager(context)
        return (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
            && manager.areNotificationsEnabled()
            && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun pending(context: Context, id: String): PendingIntent = PendingIntent.getBroadcast(
        context, idNumber(id), Intent(context, EpisodeReminderReceiver::class.java).setAction(ACTION).putExtra("id", id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun get(context: Context, id: String): EpisodeReminder? = prefs(context).getString(id, null)?.let { raw ->
        runCatching {
            val obj = Json.parseToJsonElement(raw).jsonObject
            EpisodeReminder(id, obj.getValue("title").jsonPrimitive.content, obj.getValue("at").jsonPrimitive.long)
        }.getOrNull()
    }

    fun all(context: Context): List<EpisodeReminder> =
        prefs(context).all.keys.mapNotNull { get(context, it) }.sortedBy { it.epochSeconds }

    fun schedule(context: Context, item: EpisodeReminder) {
        require(reminderEligible(item.epochSeconds, System.currentTimeMillis() / 1000))
        require(permitted(context))
        idNumber(item.id)
        notificationManager(context).createNotificationChannel(
            NotificationChannel(CHANNEL, "Напоминания о сериях", NotificationManager.IMPORTANCE_DEFAULT))
        val raw = buildJsonObject { put("title", item.title.take(200)); put("at", item.epochSeconds) }.toString()
        val previous = prefs(context).getString(item.id, null)
        check(prefs(context).edit().putString(item.id, raw).commit())
        try {
            alarm(context).set(AlarmManager.RTC_WAKEUP, item.epochSeconds * 1000, pending(context, item.id))
        } catch (e: Exception) {
            prefs(context).edit().putString(item.id, previous).commit()
            throw e
        }
    }

    fun cancel(context: Context, id: String) {
        check(prefs(context).edit().remove(id).commit())
        alarm(context).cancel(pending(context, id))
    }

    fun restore(context: Context) {
        val now = System.currentTimeMillis() / 1000
        for (id in prefs(context).all.keys) {
            val entry = get(context, id)
            if (entry == null || !reminderEligible(entry.epochSeconds, now)) {
                prefs(context).edit().remove(id).apply()
            } else runCatching {
                alarm(context).set(AlarmManager.RTC_WAKEUP, entry.epochSeconds * 1000, pending(context, id))
            }
        }
    }

    fun deliver(context: Context, id: String) {
        val entry = get(context, id) ?: return
        val now = System.currentTimeMillis() / 1000
        if (now < entry.epochSeconds) return
        try {
            if (now - entry.epochSeconds <= 24 * 3600 && permitted(context)) {
                val manager = notificationManager(context)
                manager.createNotificationChannel(NotificationChannel(CHANNEL, "Напоминания о сериях", NotificationManager.IMPORTANCE_DEFAULT))
                val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                val note = Notification.Builder(context, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(entry.title)
                    .setContentText("По расписанию ожидается новая серия")
                    .setContentIntent(open).setAutoCancel(true).build()
                if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                    manager.notify("episode", idNumber(id), note)
                }
            }
        } catch (_: SecurityException) {
            // Permission may have been revoked since scheduling.
        } finally {
            prefs(context).edit().remove(id).apply()
        }
    }
}

class EpisodeReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> EpisodeReminders.restore(context)
            "dev.yummyglass.app.EPISODE_REMINDER" -> intent.getStringExtra("id")?.let { id ->
                if (id.toIntOrNull()?.let { it > 0 } == true) EpisodeReminders.deliver(context, id)
            }
        }
    }
}
