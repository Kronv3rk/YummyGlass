package dev.yummyglass.app

import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@ManualInstrumentedTest
@RequiresExternalSetup
class EpisodeReminderRebootInstrumentedTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = app.getSharedPreferences("episode_reminders", Context.MODE_PRIVATE)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val dueId = "2147483611"
    private val futureId = "2147483612"
    private val cancelledId = "2147483613"
    private val title = "Reminder reboot fixture"

    private fun phase(name: String) {
        assumeTrue(InstrumentationRegistry.getArguments().getString("reminderRebootPhase") == name)
    }

    @Test fun prepareBeforeReboot() {
        phase("before")
        assertTrue(EpisodeReminders.permitted(app))
        assertTrue("Existing reminders must not be disturbed", prefs.all.isEmpty())
        val now = System.currentTimeMillis() / 1000
        EpisodeReminders.schedule(app, EpisodeReminder(futureId, title, now + 3600))
        EpisodeReminders.schedule(app, EpisodeReminder(cancelledId, title, now + 3600))
        EpisodeReminders.cancel(app, cancelledId)
        // Simulate a deadline missed while the device was unavailable.
        assertTrue(prefs.edit().putString(dueId, """{"title":"$title","at":${now - 60}}""").commit())
        assertNotNull(EpisodeReminders.get(app, futureId))
        assertNull(EpisodeReminders.get(app, cancelledId))
    }

    @Test fun verifyAfterReboot() {
        phase("after")
        assertTrue(EpisodeReminders.permitted(app))
        try {
            fun delivered() = notifications.activeNotifications.any {
                it.tag == "episode" && it.id == dueId.toInt() && it.notification.extras.getCharSequence("android.title") == title
            }
            val deadline = SystemClock.uptimeMillis() + 30_000
            while (!delivered() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(200)
            assertTrue("BOOT_COMPLETED did not deliver the due reminder", delivered())
            assertNull(EpisodeReminders.get(app, dueId))
            assertNotNull(EpisodeReminders.get(app, futureId))
            assertNull(EpisodeReminders.get(app, cancelledId))
            assertFalse(notifications.activeNotifications.any { it.tag == "episode" && it.id == cancelledId.toInt() })
        } finally { cleanup() }
    }

    @Test fun cleanupFixture() {
        phase("cleanup")
        cleanup()
    }

    private fun cleanup() {
        for (id in listOf(dueId, futureId, cancelledId)) {
            EpisodeReminders.cancel(app, id)
            notifications.cancel("episode", id.toInt())
        }
        assertTrue(prefs.edit().commit())
    }
}
