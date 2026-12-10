package dev.yummyglass.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class CatalogNavigationInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun nodes(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> =
        if (node == null) emptyList() else listOf(node) +
            (0 until node.childCount).flatMap { nodes(node.getChild(it)) }

    private fun visible() = nodes(instrumentation.uiAutomation.rootInActiveWindow).filter { it.isVisibleToUser }

    private fun await(label: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(150)
        }
        fail("$label; visible text: " + visible().mapNotNull { it.text?.toString() }.take(30))
    }

    private fun click(label: String) {
        await("Missing $label") { visible().any { !it.isEditable && it.text?.toString() == label } }
        var node = visible().firstOrNull { !it.isEditable && it.text?.toString() == label }
        while (node != null) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            node = node.parent
        }
        fail("Cannot click $label")
    }

    private fun enter(value: String) {
        await("Missing edit field") { visible().any { it.isEditable } }
        val node = visible().first { it.isEditable }
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
    }

    private fun hideKeyboard(activity: Activity) {
        instrumentation.runOnMainSync {
            (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
        }
    }

    @Test fun filteredSearchAndOpenCardSurviveActivityRecreation() {
        assumeTrue(BuildConfig.YUMMY_APPLICATION_TOKEN.isBlank())
        val original = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        var restored: MainActivity? = null
        val resumed = CountDownLatch(1)
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) {
                if (activity is MainActivity && activity !== original) { restored = activity; resumed.countDown() }
            }
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }
        try {
            click("Фильтры")
            await("Filter dialog not shown") { visible().any { it.text?.toString() == "Год выпуска" } }
            enter("2025")
            hideKeyboard(original)
            click("Применить")
            await("Filter not applied") { visible().any { it.text?.toString() == "Фильтры применены" } }
            enter("Лунная станция")
            hideKeyboard(original)
            click("Лунная станция")
            await("Card not opened") { visible().any { it.text?.toString() == "Серий: 12" } }
            instrumentation.runOnMainSync {
                original.application.registerActivityLifecycleCallbacks(callbacks)
                original.recreate()
            }
            assertTrue("Activity not recreated", resumed.await(12, TimeUnit.SECONDS))
            assertNotSame(original, restored)
            await("Card lost on recreation") { visible().any { it.text?.toString() == "Серий: 12" } }
            click("Назад")
            await("Filter lost") { visible().any { it.text?.toString() == "Фильтры применены" } }
            await("Search query lost") { visible().any { it.isEditable && it.text?.toString() == "Лунная станция" } }
            click("Фильтры")
            await("Year lost") { visible().any { it.isEditable && it.text?.toString() == "2025" } }
        } finally {
            instrumentation.runOnMainSync {
                original.application.unregisterActivityLifecycleCallbacks(callbacks)
                restored?.finish()
                if (!original.isDestroyed) original.finish()
            }
        }
    }
}
