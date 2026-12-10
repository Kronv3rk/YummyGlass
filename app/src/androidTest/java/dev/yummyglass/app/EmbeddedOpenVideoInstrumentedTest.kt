package dev.yummyglass.app

import android.annotation.SuppressLint
import android.content.Intent
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@ManualInstrumentedTest
@RequiresExternalSetup
class EmbeddedOpenVideoInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @SuppressLint("SetJavaScriptEnabled")
    @Test fun openVideoAdvancesAndEntersFullscreen() {
        val sample = checkNotNull(PlaybackCatalog.find("bbb-480p-30s"))
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        lateinit var web: WebView
        lateinit var fullscreen: EmbeddedFullscreen
        lateinit var page: FrameLayout
        try {
            instrumentation.runOnMainSync {
                val root = FrameLayout(activity)
                page = FrameLayout(activity)
                root.addView(page)
                fullscreen = EmbeddedFullscreen(activity.window, root, page)
                web = WebView(activity).apply {
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.mediaPlaybackRequiresUserGesture = true
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    webChromeClient = EmbeddedPlayerChrome(fullscreen)
                }
                page.addView(web, FrameLayout.LayoutParams(-1, -1))
                activity.setContentView(root)
                web.loadDataWithBaseURL(null, """
                    <!doctype html><meta name="viewport" content="width=device-width, initial-scale=1">
                    <video id="v" src="${sample.url}" controls playsinline muted style="width:100%;height:220px"></video>
                    <button id="play" style="width:90%;height:64px" onclick="document.getElementById('v').play()">Play</button>
                    <button id="full" style="width:90%;height:64px" onclick="document.getElementById('v').requestFullscreen()">Fullscreen</button>
                """.trimIndent(), "text/html", "UTF-8", null)
            }
            fun evaluate(script: String): String {
                val latch = CountDownLatch(1)
                var result = "null"
                instrumentation.runOnMainSync { web.evaluateJavascript(script) { result = it; latch.countDown() } }
                assertTrue("JavaScript callback timed out", latch.await(4, TimeUnit.SECONDS))
                return result
            }
            fun await(label: String, condition: () -> Boolean) {
                val deadline = SystemClock.uptimeMillis() + 25_000
                while (SystemClock.uptimeMillis() < deadline) {
                    if (condition()) return
                    SystemClock.sleep(250)
                }
                fail(label)
            }
            fun tap(id: String) {
                val rect = JSONArray(evaluate("(function(){var r=document.getElementById('$id').getBoundingClientRect();return [r.left+r.width/2,r.top+r.height/2,innerWidth,innerHeight]})()"))
                var x = 0f
                var y = 0f
                instrumentation.runOnMainSync {
                    val location = IntArray(2)
                    web.getLocationOnScreen(location)
                    x = location[0] + (rect.getDouble(0) / rect.getDouble(2) * web.width).toFloat()
                    y = location[1] + (rect.getDouble(1) / rect.getDouble(3) * web.height).toFloat()
                }
                val time = SystemClock.uptimeMillis()
                listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                    val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, x, y, 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { instrumentation.uiAutomation.injectInputEvent(event, true) } finally { event.recycle() }
                }
            }
            await("Fixture page did not load") { evaluate("Boolean(document.getElementById('play'))") == "true" }
            tap("play")
            await("Open video did not advance") {
                (evaluate("document.getElementById('v').currentTime").toDoubleOrNull() ?: 0.0) > 1.0
            }
            tap("full")
            await("Fullscreen callback not received") {
                var active = false
                instrumentation.runOnMainSync { active = fullscreen.active }
                active
            }
            instrumentation.runOnMainSync {
                assertEquals(View.GONE, page.visibility)
                assertTrue(fullscreen.close())
                assertEquals(View.VISIBLE, page.visibility)
                assertFalse(fullscreen.active)
            }
        } finally {
            instrumentation.runOnMainSync {
                fullscreen.close()
                web.stopLoading()
                (web.parent as? android.view.ViewGroup)?.removeView(web)
                web.destroy()
                activity.finish()
            }
        }
    }
}
