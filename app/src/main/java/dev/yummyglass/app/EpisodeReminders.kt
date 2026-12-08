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
import androidx.core.content.edit
import kotlinx.serialization.json.*

internal data class EpisodeReminder(val id: String, val title: String, val epochSeconds: Long)

internal object EpisodeReminders {
    private const val ACTION = "dev.yummyglass.app.EPISODE_REMINDER"
    private const val CHANNEL = "episode_reminders"
    private fun prefs(context: Context) = context.getSharedPreferences("episode_reminders", Context.MODE_PRIVATE)
    private fun alarm(context: Context) = context.getSystemService(AlarmManager::class.java)
    private fun notificationManager(context: Context) = context.getSystemService(NotificationManager::class.java)
    private fun idNumber(id: String): Int = id.toInt().also { require(it > 0) }

    fun permitted(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
            && notificationManager(context).areNotificationsEnabled()
            && notificationManager(context).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    private fun pending(context: Context, id: String): PendingIntent = PendingIntent.getBroadcast(
        context, idNumber(id), Intent(context, EpisodeReminderReceiver::class.java).setAction(ACTION).putExtra("id", id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun get(context: Context, id: String): EpisodeReminder? = runCatching {
        idNumber(id)
        val raw = prefs(context).getString(id, null) ?: return null
        val obj = Json.parseToJsonElement(raw).jsonObject
        EpisodeReminder(id, obj.getValue("title").jsonPrimitive.content, obj.getValue("at").jsonPrimitive.long)
    }.getOrNull()

    fun all(context: Context): List<EpisodeReminder> =
        prefs(context).all.keys.mapNotNull { get(context, it) }.sortedBy { it.epochSeconds }

    @android.annotation.SuppressLint("UseKtx") // Confirm persistence before registering the alarm.
    fun schedule(context: Context, item: EpisodeReminder) {
        require(reminderEligible(item.epochSeconds, System.currentTimeMillis() / 1000))
        require(permitted(context))
        idNumber(item.id)
        val preferences = prefs(context)
        val previous = preferences.getString(item.id, null)
        val raw = buildJsonObject { put("title", item.title.take(200)); put("at", item.epochSeconds) }.toString()
        check(preferences.edit().putString(item.id, raw).commit())
        try {
            alarm(context).set(AlarmManager.RTC_WAKEUP, item.epochSeconds * 1000, pending(context, item.id))
        } catch (e: Exception) {
            if (!preferences.edit().putString(item.id, previous).commit()) {
                e.addSuppressed(IllegalStateException("Could not restore previous reminder"))
            }
            throw e
        }
    }

    @android.annotation.SuppressLint("UseKtx") // Confirm removal before reporting success.
    fun cancel(context: Context, id: String) {
        alarm(context).cancel(pending(context, id))
        check(prefs(context).edit().remove(id).commit())
    }

    fun restore(context: Context) {
        val now = System.currentTimeMillis() / 1000
        for (id in prefs(context).all.keys) {
            val entry = get(context, id)
            when {
                entry == null || !permitted(context) -> prefs(context).edit { remove(id) }
                reminderEligible(entry.epochSeconds, now) -> runCatching { schedule(context, entry) }
                entry.epochSeconds in (now - 24 * 3600)..now -> runCatching { deliver(context, id) }
                else -> prefs(context).edit { remove(id) }
            }
        }
    }

    fun deliver(context: Context, id: String) {
        val entry = get(context, id) ?: return
        val now = System.currentTimeMillis() / 1000
        if (now < entry.epochSeconds) return
        if (entry.epochSeconds >= now - 24 * 3600 && permitted(context)) {
            val manager = notificationManager(context)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Напоминания о сериях", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val note = Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(entry.title)
                .setContentText("По расписанию ожидается новая серия")
                .setContentIntent(open).setAutoCancel(true).build()
            manager.notify("episode", idNumber(id), note)
        }
        prefs(context).edit { remove(id) }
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
