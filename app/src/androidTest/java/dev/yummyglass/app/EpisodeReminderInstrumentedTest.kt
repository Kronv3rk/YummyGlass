package dev.yummyglass.app

import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EpisodeReminderInstrumentedTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = app.getSharedPreferences("reminder_fixture_" + System.nanoTime(), Context.MODE_PRIVATE)
    private val context = object : ContextWrapper(app) {
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    }
    private val notifications = app.getSystemService(NotificationManager::class.java)

    @ManualInstrumentedTest
    @RequiresExternalSetup
    @Test fun recentlyDueReminderIsDeliveredOnRestore() {
        assertTrue("Enable notifications on the test emulator before this test", EpisodeReminders.permitted(context))
        val id = "2147483601"
        val now = System.currentTimeMillis() / 1000
        val title = "Reminder restoration fixture"
        try {
            assertTrue(prefs.edit().putString(id, """{"title":"$title","at":${now - 60}}""").commit())
            EpisodeReminders.restore(context)
            assertNull(EpisodeReminders.get(context, id))
            fun delivered() = notifications.activeNotifications.any {
                it.tag == "episode" && it.id == id.toInt() && it.notification.extras.getCharSequence("android.title") == title
            }
            val deadline = SystemClock.uptimeMillis() + 3000
            while (!delivered() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(100)
            assertTrue("Due reminder was discarded without notification", delivered())
        } finally {
            notifications.cancel("episode", id.toInt())
            prefs.edit().clear().commit()
        }
    }

    @Test fun malformedStoredValueDoesNotAbortRestore() {
        val id = "2147483602"
        val expiredId = "2147483603"
        val now = System.currentTimeMillis() / 1000
        try {
            assertTrue(prefs.edit().putInt(id, 17)
                .putString(expiredId, """{"title":"Expired","at":${now - 172800}}""").commit())
            EpisodeReminders.restore(context)
            assertFalse(prefs.contains(id))
            assertFalse(prefs.contains(expiredId))
        } finally {
            prefs.edit().clear().commit()
        }
    }
}
