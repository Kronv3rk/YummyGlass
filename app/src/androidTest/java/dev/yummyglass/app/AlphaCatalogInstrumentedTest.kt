package dev.yummyglass.app

import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@RequiresExternalSetup
@ManualInstrumentedTest
class AlphaCatalogInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ui = instrumentation.uiAutomation

    private fun shell(command: String) {
        ui.executeShellCommand(command).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes() }
    }

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (predicate(node)) return node
            for (i in 0 until node.childCount) {
                val found = node.getChild(i)?.let(::search)
                if (found != null) return found
            }
            return null
        }
        return ui.rootInActiveWindow?.let(::search)
    }

    private fun waitFor(description: String, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 30_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (predicate()) return
            SystemClock.sleep(200)
        }
        fun visible(node: AccessibilityNodeInfo): List<String> =
            listOfNotNull(node.text?.toString()?.takeIf { it.isNotBlank() }) +
                (0 until node.childCount).flatMap { node.getChild(it)?.let(::visible).orEmpty() }
        fail("Timed out waiting for $description; visible: ${ui.rootInActiveWindow?.let(::visible).orEmpty().take(30)}")
    }

    @Test fun optimizedAlphaLoadsLiveSearchAndDetail() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testAlphaApk") == "true")
        assumeTrue(BuildConfig.YUMMY_APPLICATION_TOKEN.isNotBlank())
        val title = runBlocking { YummyApi(BuildConfig.YUMMY_APPLICATION_TOKEN).catalog("Naruto").value.items.first().title }
        try {
            shell("am start -n dev.yummyglass.app.alpha/dev.yummyglass.app.MainActivity")
            waitFor("alpha catalog search") { find { it.className == "android.widget.EditText" } != null }
            val search = checkNotNull(find { it.className == "android.widget.EditText" })
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "Naruto") }
            assertTrue(search.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
            waitFor("alpha search result") { find { it.text?.toString() == title } != null }
            var result = find { it.text?.toString() == title }
            while (result != null && !result.isClickable) result = result.parent
            assertTrue("Search result should be clickable", result?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
            waitFor("alpha detail") { find { it.text?.toString() == "Назад" } != null && find { it.text?.toString() == title } != null }
        } finally {
            shell("am force-stop dev.yummyglass.app.alpha")
        }
    }
}
