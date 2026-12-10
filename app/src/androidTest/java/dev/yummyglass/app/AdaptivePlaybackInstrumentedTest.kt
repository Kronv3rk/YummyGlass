package dev.yummyglass.app

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@UnstableApi
@RequiresExternalSetup
@RunWith(AndroidJUnit4::class)
class AdaptivePlaybackInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun waitFor(description: String, timeoutMs: Long = 60_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        fun visible(node: AccessibilityNodeInfo): List<String> =
            listOfNotNull(node.text?.toString()?.takeIf { it.isNotBlank() }) +
                (0 until node.childCount).flatMap { node.getChild(it)?.let(::visible).orEmpty() }
        val shown = instrumentation.uiAutomation.rootInActiveWindow?.let(::visible).orEmpty().take(30)
        fail("Timed out waiting for $description; visible: $shown")
    }

    private fun findText(predicate: (String) -> Boolean): AccessibilityNodeInfo? {
        fun search(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.text?.toString()?.let(predicate) == true) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let { search(it)?.let { found -> return found } }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::search)
    }

    private fun clickText(predicate: (String) -> Boolean) {
        waitFor("track menu item", 10_000) { findText(predicate) != null }
        val bounds = Rect()
        checkNotNull(findText(predicate)).getBoundsInScreen(bounds)
        check(!bounds.isEmpty)
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, bounds.exactCenterX(), bounds.exactCenterY(), 0)
        val up = MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, bounds.exactCenterX(), bounds.exactCenterY(), 0)
        try {
            instrumentation.sendPointerSync(down)
            instrumentation.sendPointerSync(up)
        } finally {
            down.recycle()
            up.recycle()
        }
        instrumentation.waitForIdleSync()
    }

    private fun exercise(asset: PlaybackAsset, checkTrackMenu: Boolean) {
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val rendered = AtomicBoolean(false)
        val subtitleShown = AtomicBoolean(false)
        val error = AtomicReference<PlaybackException?>()
        lateinit var player: ExoPlayer
        try {
            instrumentation.runOnMainSync {
                val view = PlayerView(activity)
                view.useController = false
                activity.setContentView(view)
                player = ExoPlayer.Builder(activity)
                    .setMediaSourceFactory(DefaultMediaSourceFactory(activity)
                        .setDataSourceFactory(OfflineMedia.cachedFactory(activity, false)))
                    .build()
                view.player = player
                player.volume = 0f
                player.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() { rendered.set(true) }
                    override fun onPlayerError(failure: PlaybackException) { error.set(failure) }
                    override fun onCues(cueGroup: CueGroup) {
                        if (cueGroup.cues.any { !it.text.isNullOrBlank() }) subtitleShown.set(true)
                    }
                })
                player.setMediaItem(OfflineMedia.item(asset))
                player.prepare()
                player.play()
            }
            waitFor("first frame for ${asset.kind}") { error.get() != null || rendered.get() }
            error.get()?.let { throw AssertionError("Playback failed for ${asset.kind}", it) }
            assertTrue("No video frame rendered", rendered.get())
            waitFor("playback to advance") {
                var position = 0L
                instrumentation.runOnMainSync { position = player.currentPosition }
                position >= 1_000 || error.get() != null
            }
            error.get()?.let { throw AssertionError("Playback stopped for ${asset.kind}", it) }
            if (checkTrackMenu) {
                var audio = false
                var subtitles = false
                instrumentation.runOnMainSync {
                    audio = player.currentTracks.groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
                    subtitles = player.currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
                }
                assertTrue("No supported audio track", audio)
                assertTrue("No supported subtitle track", subtitles)

                instrumentation.runOnMainSync { PlayerTrackMenu.show(activity, player) }
                waitFor("track menu") { findText { it == "Дорожки" } != null }
                clickText { it == "Субтитры" }
                clickText { it == "Выключить" }
                waitFor("subtitles to be disabled", 10_000) {
                    var disabled = false
                    instrumentation.runOnMainSync { disabled = C.TRACK_TYPE_TEXT in player.trackSelectionParameters.disabledTrackTypes }
                    disabled
                }

                instrumentation.runOnMainSync { PlayerTrackMenu.show(activity, player) }
                waitFor("track menu") { findText { it == "Дорожки" } != null }
                clickText { it == "Субтитры" }
                clickText { it.contains("WebVTT", ignoreCase = true) }
                waitFor("subtitle selection", 10_000) {
                    var selected = false
                    instrumentation.runOnMainSync {
                        selected = C.TRACK_TYPE_TEXT !in player.trackSelectionParameters.disabledTrackTypes &&
                            player.trackSelectionParameters.overrides.values.any { it.type == C.TRACK_TYPE_TEXT }
                    }
                    selected
                }
                subtitleShown.set(false)
                instrumentation.runOnMainSync { player.seekTo(0) }
                waitFor("subtitle cue", 30_000) { subtitleShown.get() || error.get() != null }
                error.get()?.let { throw AssertionError("Playback failed while rendering subtitles", it) }

                instrumentation.runOnMainSync { PlayerTrackMenu.show(activity, player) }
                waitFor("track menu") { findText { it == "Дорожки" } != null }
                clickText { it == "Звук" }
                clickText { it.contains("English", ignoreCase = true) || it == "en" }
                waitFor("audio selection", 10_000) {
                    var selected = false
                    instrumentation.runOnMainSync {
                        selected = player.trackSelectionParameters.overrides.values.any { it.type == C.TRACK_TYPE_AUDIO }
                    }
                    selected
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                try { player.release() } catch (_: UninitializedPropertyAccessException) { }
                activity.finish()
            }
        }
    }

    @Test fun hlsRendersAndTrackMenuChangesSelection() = exercise(
        PlaybackAsset("hls-test", "HLS", "test",
            "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_ts/master.m3u8",
            StreamKind.HLS, false), true)

    @Test fun dashRenders() = exercise(
        PlaybackAsset("dash-test", "DASH", "test",
            "https://storage.googleapis.com/wvmedia/clear/h264/tears/tears.mpd",
            StreamKind.DASH, false), false)
}
