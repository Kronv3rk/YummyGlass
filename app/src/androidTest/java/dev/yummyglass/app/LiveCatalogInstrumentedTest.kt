package dev.yummyglass.app

import android.content.Intent
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@RequiresExternalSetup
class LiveCatalogInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ui get() = instrumentation.uiAutomation

    @Test fun liveLongSeriesUsesNumericEpisodeOrder() {
        assumeTrue("A public application token is required", BuildConfig.YUMMY_APPLICATION_TOKEN.isNotBlank())
        val episodes = runBlocking { YummyApi(BuildConfig.YUMMY_APPLICATION_TOKEN).episodes("111") }
        assertEquals((1..13).map(Int::toString), episodes.take(13).map { it.number })
    }

    private fun findText(text: String): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.text?.toString() == text) return node
            for (i in 0 until node.childCount) {
                val match = node.getChild(i)?.let(::search)
                if (match != null) return match
            }
            return null
        }
        return ui.rootInActiveWindow?.let(::search)
    }

    private fun waitFor(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 30_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(200)
        }
        fun visible(node: AccessibilityNodeInfo): List<String> =
            listOfNotNull(node.text?.toString()?.takeIf { it.isNotBlank() }) +
                (0 until node.childCount).flatMap { node.getChild(it)?.let(::visible).orEmpty() }
        val shown = ui.rootInActiveWindow?.let(::visible).orEmpty().take(30)
        fail("Timed out waiting for $description; visible: $shown")
    }

    private fun click(node: AccessibilityNodeInfo) {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            current = current.parent
        }
        fail("Node is not clickable: ${node.text}")
    }

    private fun editText(): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.className == "android.widget.EditText") return node
            for (i in 0 until node.childCount) {
                val match = node.getChild(i)?.let(::search)
                if (match != null) return match
            }
            return null
        }
        return ui.rootInActiveWindow?.let(::search)
    }

    private fun enter(value: String) {
        val field = checkNotNull(editText())
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
    }

    @Test fun liveSearchDetailAndYearFilter() {
        assumeTrue("A public application token is required", BuildConfig.YUMMY_APPLICATION_TOKEN.isNotBlank())
        val api = YummyApi(BuildConfig.YUMMY_APPLICATION_TOKEN)
        val catalogTitle = runBlocking { api.recentVideos().first().anime.title }
        val searchTitle = runBlocking { api.catalog("Naruto").value.items.first().title }
        val filteredTitle = runBlocking { api.catalog("", filter = DiscoveryFilter(year = 2020)).value.items.first().title }
        val intent = Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent)
        try {
            waitFor("catalog search field") { editText() != null }
            enter("Naruto")
            instrumentation.runOnMainSync {
                (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
            }
            waitFor("live search result: $searchTitle") { findText(searchTitle) != null }
            click(checkNotNull(findText(searchTitle)))
            waitFor("detail screen") { findText("Назад") != null && findText(searchTitle) != null }
            click(checkNotNull(findText("Назад")))
            waitFor("catalog search field") { editText() != null }
            enter("")
            instrumentation.runOnMainSync {
                (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
            }
            waitFor("catalog result") { findText(catalogTitle) != null }
            waitFor("filter button") { findText("Фильтры") != null }
            click(checkNotNull(findText("Фильтры")))
            waitFor("year field") { findText("Год выпуска") != null && editText() != null }
            enter("2020")
            click(checkNotNull(findText("Применить")))
            waitFor("filtered live result") { findText(filteredTitle) != null }
        } finally {
            activity.finish()
        }
    }
}
