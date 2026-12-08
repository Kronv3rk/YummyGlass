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

    @Test fun reminderListContainsOnlyValidEntriesInDateOrder() {
        val now = System.currentTimeMillis() / 1000
        try {
            assertTrue(prefs.edit()
                .putString("2147483604", """{"title":"Later","at":${now + 7200}}""")
                .putString("2147483605", """{"title":"Earlier","at":${now + 3600}}""")
                .putInt("2147483606", 17)
                .putString("invalid", """{"title":"Invalid ID","at":${now + 1800}}""")
                .commit())
            assertEquals(listOf("2147483605", "2147483604"),
                EpisodeReminders.all(context).map { it.id })
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @ManualInstrumentedTest
    @RequiresExternalSetup
    @Test fun failedReschedulePreservesPreviousReminder() {
        assertTrue(EpisodeReminders.permitted(context))
        val id = "2147483607"
        val now = System.currentTimeMillis() / 1000
        val previous = EpisodeReminder(id, "Previous", now + 3600)
        val failingContext = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.ALARM_SERVICE) throw IllegalStateException("Test alarm failure")
                return super.getSystemService(name)
            }
        }
        try {
            assertTrue(prefs.edit().putString(id,
                """{"title":"Previous","at":${previous.epochSeconds}}""").commit())
            assertThrows(IllegalStateException::class.java) {
                EpisodeReminders.schedule(failingContext, EpisodeReminder(id, "Replacement", now + 7200))
            }
            assertEquals(previous, EpisodeReminders.get(context, id))
        } finally {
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
