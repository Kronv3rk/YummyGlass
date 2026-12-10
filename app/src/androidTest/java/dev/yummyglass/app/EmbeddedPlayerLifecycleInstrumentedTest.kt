package dev.yummyglass.app

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.Spinner
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class EmbeddedPlayerLifecycleInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val first = "https://player.aksor.tv/fixture/1"
    private val second = "https://alloha.yani.tv/fixture/2"

    private fun <T> main(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    private fun views(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    private fun web(activity: EmbeddedPlayerActivity): WebView? =
        main { views(activity.window.decorView).filterIsInstance<WebView>().singleOrNull() }

    private fun await(label: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 30_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(200)
        }
        fail(label)
    }

    private fun js(web: WebView, script: String): String {
        val latch = CountDownLatch(1)
        var result = "null"
        main { web.evaluateJavascript(script) { result = it; latch.countDown() } }
        assertTrue("No JavaScript callback", latch.await(4, TimeUnit.SECONDS))
        return result
    }

    private fun tap(web: WebView, id: String) {
        val rect = JSONArray(js(web, "(function(){var r=document.getElementById('$id').getBoundingClientRect();return [r.left+r.width/2,r.top+r.height/2,innerWidth,innerHeight]})()"))
        val point = main {
            val location = IntArray(2)
            web.getLocationOnScreen(location)
            Pair(location[0] + (rect.getDouble(0) / rect.getDouble(2) * web.width).toFloat(),
                location[1] + (rect.getDouble(1) / rect.getDouble(3) * web.height).toFloat())
        }
        val time = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, point.first, point.second, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
        }
    }

    private fun withFixture(html: String, block: (EmbeddedPlayerActivity) -> Unit) {
        main {
            check(BuildConfig.DEBUG)
            check(EmbeddedPlayerActivity.testPageLoader == null)
            EmbeddedPlayerActivity.testPageLoader = { page -> page.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null) }
        }
        var activity: EmbeddedPlayerActivity? = null
        try {
            activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, EmbeddedPlayerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("player_url", first)
                .putStringArrayListExtra("player_urls", arrayListOf(first, second))
                .putStringArrayListExtra("player_labels", arrayListOf("Студия A", "Студия B"))) as EmbeddedPlayerActivity
            block(activity)
        } finally {
            main {
                activity?.finish()
                EmbeddedPlayerActivity.testPageLoader = null
            }
            instrumentation.waitForIdleSync()
        }
    }

    @ManualInstrumentedTest
    @RequiresExternalSetup
    @Test fun rotationRetainsSelectedSourceAndPlayback() {
        val sample = checkNotNull(PlaybackCatalog.find("bbb-480p-30s"))
        withFixture("""
            <!doctype html><meta name="viewport" content="width=device-width, initial-scale=1">
            <video id="v" src="${sample.url}" playsinline muted controls style="width:100%;height:100px"></video>
            <button id="play" style="width:90%;height:48px" onclick="document.getElementById('v').play()">Play</button>
        """.trimIndent()) { activity ->
            main { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            await("Portrait not applied") { main { activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT } }
            val original = checkNotNull(web(activity))
            main { views(activity.window.decorView).filterIsInstance<Spinner>().single().setSelection(1) }
            await("Changing source did not create a fresh WebView") { web(activity)?.let { it !== original } == true }
            val selected = checkNotNull(web(activity))
            await("Fixture not loaded") { js(selected, "Boolean(document.getElementById('play'))") == "true" }
            tap(selected, "play")
            fun time() = js(selected, "document.getElementById('v').currentTime").toDoubleOrNull() ?: 0.0
            await("Video did not play") { time() > 1.0 }
            val before = time()
            main { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            await("Landscape not applied") { main { activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE } }
            assertSame("WebView recreated", selected, web(activity))
            assertEquals(1, main { views(activity.window.decorView).filterIsInstance<Spinner>().single().selectedItemPosition })
            await("Playback did not continue after rotation") { time() > before + 0.5 }
            main { activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            await("Portrait not restored") { main { activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT } }
            assertSame(selected, web(activity))
            assertTrue(time() >= before)
        }
    }

    @Test fun rendererTerminationShowsRetryAndCreatesNewWebView() {
        org.junit.Assume.assumeTrue(Build.VERSION.SDK_INT >= 29)
        withFixture("<!doctype html><p id='fixture'>Renderer fixture</p>") { activity ->
            val firstWeb = checkNotNull(web(activity))
            await("Fixture not loaded") { js(firstWeb, "Boolean(document.getElementById('fixture'))") == "true" }
            val renderer = main { firstWeb.webViewRenderProcess }
            org.junit.Assume.assumeNotNull(renderer)
            assertTrue(main { checkNotNull(renderer).terminate() })
            await("Renderer termination did not remove the WebView") { web(activity) == null }
            await("Retry message missing") { main {
                views(activity.window.decorView).filterIsInstance<TextView>().any { it.text.toString().contains("Работа плеера прервана") }
            } }
            main { views(activity.window.decorView).filterIsInstance<Button>().single { it.text.toString() == "Повторить" }.performClick() }
            await("Retry did not create a WebView") { web(activity) != null }
            val replacement = checkNotNull(web(activity))
            assertNotSame(firstWeb, replacement)
            await("Retry page did not load") { js(replacement, "Boolean(document.getElementById('fixture'))") == "true" }
        }
    }

    @Test fun externalLinksKeepUserInEmbeddedPlayer() {
        withFixture("""
            <!doctype html><meta name="viewport" content="width=device-width, initial-scale=1">
            <p id="fixture">Fixture</p>
            <a id="external" href="https://example.invalid/" style="display:block;padding:20px">External link</a>
            <a id="custom" href="intent://fixture/#Intent;scheme=fixture;end" style="display:block;padding:20px">External app</a>
        """.trimIndent()) { activity ->
            val selected = checkNotNull(web(activity))
            await("Fixture not loaded") { js(selected, "Boolean(document.getElementById('fixture'))") == "true" }
            assertFalse(main {
                views(activity.window.decorView).filterIsInstance<Button>().any { it.text.toString().contains("браузер", true) }
            })
            for (id in listOf("external", "custom")) {
                tap(selected, id)
                SystemClock.sleep(700)
                assertSame(selected, web(activity))
                assertEquals("true", js(selected, "Boolean(document.getElementById('fixture'))"))
                assertEquals(instrumentation.targetContext.packageName,
                    instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString())
            }
        }
    }

}
