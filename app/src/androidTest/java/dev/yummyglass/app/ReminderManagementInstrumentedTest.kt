package dev.yummyglass.app

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReminderManagementInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun nodes(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> =
        if (node == null) emptyList() else listOf(node) +
            (0 until node.childCount).flatMap { nodes(node.getChild(it)) }
    private fun visible() = nodes(instrumentation.uiAutomation.rootInActiveWindow).filter { it.isVisibleToUser }
    private fun await(label: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 12000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(150)
        }
        fail(label)
    }
    private fun click(label: String) {
        await("Cannot click $label") {
            var node = visible().firstOrNull { it.text?.toString() == label && it.isEnabled }
            while (node != null) {
                if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return@await true
                node = node.parent
            }
            false
        }
    }
    @Test fun reminderAbsentFromScheduleCanBeCancelledWithoutNetwork() {
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences("episode_reminders", Context.MODE_PRIVATE)
        val id = "2147483599"
        val title = "Reminder management fixture"
        assertTrue("Reminder test requires an isolated empty reminder store", prefs.all.isEmpty())
        val now = System.currentTimeMillis() / 1000
        var activity: MainActivity? = null
        try {
            assertTrue(prefs.edit().putString(id, """{"title":"$title","at":${now + 7200}}""").commit())
            activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
            val screen = activity
            instrumentation.runOnMainSync {
                screen.setContent {
                    MaterialTheme {
                        Column {
                            ScheduleScreen(null, LibraryState(), false, onOpen = {}, onBack = {})
                        }
                    }
                }
            }
            click("Напоминания")
            await("Saved reminder not visible") { visible().any { it.text?.toString() == title } }
            // Cancel the fixture only; refuse to select an ambiguous button.
            assertEquals(1, visible().count { it.text?.toString() == "Отменить" })
            click("Отменить")
            await("Cancelled reminder still stored") { EpisodeReminders.get(context, id) == null }
            await("Empty list not displayed") { visible().any { it.text?.toString() == "Нет установленных напоминаний." } }
            click("Закрыть")
            click("Напоминания")
            await("Reminder reappeared") { visible().any { it.text?.toString() == "Нет установленных напоминаний." } }
        } finally {
            instrumentation.runOnMainSync { activity?.finish() }
            prefs.edit().remove(id).commit()
        }
    }
}
