package dev.yummyglass.app

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EmbeddedUnavailablePageInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val source = VideoSource(1, "Studio", "Kodik", "https://kodikplayer.com/fixture")

    private fun <T> main(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    private fun views(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    private fun await(label: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(150)
        }
        fail(label)
    }

    private fun status(activity: EmbeddedPlayerActivity): List<String> = main {
        views(activity.window.decorView).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }
    }

    private fun withFixture(html: () -> String, block: (EmbeddedPlayerActivity) -> Unit) {
        main {
            check(EmbeddedPlayerActivity.testPageLoader == null)
            EmbeddedPlayerActivity.testPageLoader = { page -> page.loadDataWithBaseURL(null, html(), "text/html", "UTF-8", null) }
        }
        var activity: EmbeddedPlayerActivity? = null
        try {
            val intent = checkNotNull(EmbeddedPlayerActivity.createIntent(instrumentation.targetContext,
                checkNotNull(source.embedUrl), listOf(source), "1", emptySet()))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            activity = instrumentation.startActivitySync(intent) as EmbeddedPlayerActivity
            block(activity)
        } finally {
            main { activity?.finish(); EmbeddedPlayerActivity.testPageLoader = null }
            instrumentation.waitForIdleSync()
        }
    }

    @Test fun missingProviderPageShowsErrorAndRetryRecovers() {
        var html = "<!doctype html><p>Извините, но данной страницы не существует</p>"
        withFixture({ html }) { activity ->
            await("Missing provider page was treated as ready") {
                status(activity).any { it.contains("Плеер источника недоступен") }
            }
            val first = main { views(activity.window.decorView).filterIsInstance<WebView>().single() }
            main {
                html = "<!doctype html><p>Valid player fixture</p>"
                views(activity.window.decorView).filterIsInstance<Button>().single { it.text.toString() == "Повторить" }.performClick()
            }
            await("Retry did not clear the error") {
                val loaded = main { views(activity.window.decorView).filterIsInstance<WebView>().singleOrNull()?.let { it !== first && it.progress == 100 } == true }
                loaded && status(activity).none { it.contains("недоступен") || it.contains("Загрузка плеера") }
            }
        }
    }

    @Test fun ordinaryPageMentioningMissingPageIsNotRejected() {
        withFixture({ "<!doctype html><p>Описание</p><p>Извините, но данной страницы не существует</p><p>Инструкция</p>" }) { activity ->
            await("Ordinary page was not loaded") {
                val loaded = main { views(activity.window.decorView).filterIsInstance<WebView>().singleOrNull()?.progress == 100 }
                loaded && status(activity).none { it.contains("недоступен") || it.contains("Загрузка плеера") }
            }
        }
    }
}
