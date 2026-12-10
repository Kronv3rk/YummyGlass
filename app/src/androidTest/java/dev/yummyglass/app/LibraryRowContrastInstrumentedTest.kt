package dev.yummyglass.app

import android.content.Intent
import android.graphics.Color as PixelColor
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class LibraryRowContrastInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun darkRowHasLightTextEvenWithInheritedBlack() = checkRow(true)
    @Test fun lightRowHasDarkTextEvenWithInheritedWhite() = checkRow(false)

    private fun checkRow(dark: Boolean) {
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val bounds = AtomicReference<Rect>()
        try {
            instrumentation.runOnMainSync {
                activity.setContent {
                    val scheme = if (dark) darkColorScheme() else lightColorScheme()
                    MaterialTheme(colorScheme = scheme) {
                        CompositionLocalProvider(LocalContentColor provides if (dark) Color.Black else Color.White) {
                            Column(Modifier.fillMaxSize().background(if (dark) Color(0xFF171B30) else Color(0xFFF0F3FA)).safeDrawingPadding()) {
                                Box(Modifier.fillMaxWidth().onGloballyPositioned { bounds.set(it.boundsInWindow()) }) {
                                    LibraryRow(Anime("1", "Readable title"), "Readable subtitle", dark) {}
                                }
                            }
                        }
                    }
                }
            }
            val deadline = SystemClock.uptimeMillis() + 5000
            while (bounds.get() == null && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(100)
            val rect = checkNotNull(bounds.get())
            instrumentation.waitForIdleSync()
            SystemClock.sleep(400)
            val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            try {
                var highContrastPixels = 0
                for (y in (rect.top + rect.height * .15f).toInt() until (rect.bottom - rect.height * .15f).toInt()) {
                    for (x in (rect.left + rect.width * .32f).toInt() until (rect.right - rect.width * .06f).toInt()) {
                        val pixel = bitmap.getPixel(x, y)
                        val luminance = PixelColor.luminance(pixel)
                        if (if (dark) luminance > .65f else luminance < .20f) highContrastPixels++
                    }
                }
                assertTrue("Unreadable ${if (dark) "dark" else "light"} card: $highContrastPixels contrasting text pixels", highContrastPixels > 50)
            } finally { bitmap.recycle() }
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }
}
