package dev.yummyglass.app

import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EmbeddedFullscreenInstrumentedTest {
    @Test fun fullscreenHidesControlsAndRestoresThemExactlyOnce() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        try {
            instrumentation.runOnMainSync {
                val root = FrameLayout(activity)
                val page = FrameLayout(activity)
                root.addView(page)
                activity.setContentView(root)
                val full = EmbeddedFullscreen(activity.window, root, page)
                val video = View(activity)
                var closed = 0
                var rejected = 0
                full.show(video) { closed++; full.close() }
                assertTrue(full.active)
                assertEquals(View.GONE, page.visibility)
                assertSame(root, video.parent)
                val second = View(activity)
                full.show(second) { rejected++ }
                assertEquals(1, rejected)
                assertNull(second.parent)
                assertTrue(full.close())
                assertFalse(full.active)
                assertEquals(1, closed)
                assertEquals(View.VISIBLE, page.visibility)
                assertNull(video.parent)
                assertFalse(full.close())
                assertEquals(1, closed)
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun staleChromeCallbacksDoNotCloseCurrentFullscreen() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            instrumentation.runOnMainSync {
                val root = FrameLayout(activity)
                val page = FrameLayout(activity)
                root.addView(page)
                activity.setContentView(root)
                val full = EmbeddedFullscreen(activity.window, root, page)
                var generation = 1
                val old = EmbeddedPlayerChrome(full) { generation == 1 }
                val current = EmbeddedPlayerChrome(full) { generation == 2 }
                var closed = 0
                val callback = android.webkit.WebChromeClient.CustomViewCallback { closed++ }
                old.onShowCustomView(View(activity), callback)
                assertTrue(full.close())
                assertEquals(1, closed)
                generation = 2
                val newVideo = View(activity)
                current.onShowCustomView(newVideo, callback)
                old.onHideCustomView()
                assertTrue(full.active)
                assertSame(root, newVideo.parent)
                old.onShowCustomView(View(activity), callback)
                assertEquals(1, closed)
                assertTrue(full.close(notify = false))
                assertEquals(1, closed)
                assertEquals(View.VISIBLE, page.visibility)
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

}
