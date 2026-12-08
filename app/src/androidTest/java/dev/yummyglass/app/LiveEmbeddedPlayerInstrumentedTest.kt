package dev.yummyglass.app

import android.content.Intent
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import android.widget.Spinner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray

@RunWith(AndroidJUnit4::class)
@RequiresExternalSetup
@ManualInstrumentedTest
class LiveEmbeddedPlayerInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun descendants(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()

    @Test fun providerPageLoadsAndVideoAdvances() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testLivePlayer") == "true")
        assumeTrue(BuildConfig.YUMMY_APPLICATION_TOKEN.isNotBlank())
        val anime = InstrumentationRegistry.getArguments().getString("testAnime") ?: "1486"
        val host = InstrumentationRegistry.getArguments().getString("testHost") ?: "kodikplayer.com"
        val episode = runBlocking { YummyApi(BuildConfig.YUMMY_APPLICATION_TOKEN).episodes(anime) }
            .first { ep -> ep.sources.any { it.embedUrl?.let { url -> java.net.URI(url).host == host } == true } }
        val choices = episode.sources.mapNotNull { source ->
            source.embedUrl?.let(::embeddedPlayerUrl)?.let { it to listOfNotNull(source.dubbing, source.provider).joinToString(" · ") }
        }.distinctBy { it.first }
        val source = choices.first { java.net.URI(it.first).host == host }
        val intent = Intent(instrumentation.targetContext, EmbeddedPlayerActivity::class.java)
            .putExtra("player_url", source.first)
            .putStringArrayListExtra("player_urls", ArrayList(choices.map { it.first }))
            .putStringArrayListExtra("player_labels", ArrayList(choices.map { it.second }))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent)
        try {
            val web = descendants(activity.window.decorView).filterIsInstance<WebView>().first()
            val deadline = SystemClock.uptimeMillis() + 30_000
            fun progress(): Int {
                var value = 0
                instrumentation.runOnMainSync { value = web.progress }
                return value
            }
            while (progress() < 100 && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(200)
            val status = descendants(activity.window.decorView).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue("Provider page did not load: $status", progress() == 100 && status.none { it.contains("недоступен") || it.contains("Не удалось") })
            fun evaluate(script: String): String {
                val latch = CountDownLatch(1)
                var answer = "null"
                instrumentation.runOnMainSync {
                    web.evaluateJavascript(script) { answer = it; latch.countDown() }
                }
                latch.await(3, TimeUnit.SECONDS)
                return answer
            }
            val buttonDeadline = SystemClock.uptimeMillis() + 10_000
            var bounds = "null"
            while (bounds == "null" && SystemClock.uptimeMillis() < buttonDeadline) {
                bounds = evaluate("(function(){var e=document.querySelector('[aria-label=Play]');if(!e)return null;var r=e.getBoundingClientRect();return [r.left+r.width/2,r.top+r.height/2,innerWidth,innerHeight]})()")
                if (bounds == "null") SystemClock.sleep(200)
            }
            val loc = IntArray(2)
            instrumentation.runOnMainSync { web.getLocationOnScreen(loc) }
            val now = SystemClock.uptimeMillis()
            val coordinates = runCatching { JSONArray(bounds) }.getOrNull()
            val x = loc[0] + (coordinates?.let { it.getDouble(0) / it.getDouble(2) } ?: 0.5).toFloat() * web.width
            val y = loc[1] + (coordinates?.let { it.getDouble(1) / it.getDouble(3) } ?: 0.5).toFloat() * web.height
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                val event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, x, y, 0).apply { setSource(InputDevice.SOURCE_TOUCHSCREEN) }
                instrumentation.uiAutomation.injectInputEvent(event, true)
                event.recycle()
            }
            val playbackDeadline = SystemClock.uptimeMillis() + 30_000
            while (SystemClock.uptimeMillis() < playbackDeadline) {
                if ((evaluate("(function(){var v=document.querySelector('video');return v ? v.currentTime : null})()").toDoubleOrNull() ?: 0.0) > 1.0) {
                    if (choices.size > 1) {
                        val spinner = descendants(activity.window.decorView).filterIsInstance<Spinner>().single()
                        val other = choices.indexOfFirst { it.first != source.first }
                        instrumentation.runOnMainSync { spinner.setSelection(other) }
                        val switchDeadline = SystemClock.uptimeMillis() + 10_000
                        var switched = false
                        while (SystemClock.uptimeMillis() < switchDeadline) {
                            instrumentation.runOnMainSync {
                                val replacement = descendants(activity.window.decorView).filterIsInstance<WebView>().singleOrNull()
                                val expected = choices[other].first
                                switched = replacement != null && replacement !== web &&
                                    (replacement.originalUrl == expected || replacement.url == expected)
                            }
                            if (switched) return
                            SystemClock.sleep(200)
                        }
                        fail("Source selection did not load the chosen player")
                    }
                    return
                }
                SystemClock.sleep(500)
            }
            val info = evaluate("JSON.stringify({videos:document.querySelectorAll('video').length,frames:document.querySelectorAll('iframe').length,text:document.body.innerText.slice(0,160),video:(function(){var v=document.querySelector('video');return v?{paused:v.paused,ready:v.readyState,network:v.networkState,error:v.error&&v.error.code}:null})(),buttons:Array.from(document.querySelectorAll('button,[role=button]')).slice(0,12).map(e=>({label:e.getAttribute('aria-label'),title:e.title,text:e.innerText.slice(0,30)}))})")
            fail("Provider page loaded, but video advancement was not observed: $info")
        } finally {
            activity.finish()
        }
    }
}
