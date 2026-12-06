package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class PlaybackPolicyTest {
    @Test fun iframeIsNotDirectVideoOrDownload() {
        val source = VideoSource(42, "Studio", "Provider", "https://player.example/42")
        assertNull(playableAsset(source))
    }

    @Test fun directLookingIframeIsStillNotADownload() {
        assertNull(playableAsset(VideoSource(43, null, null, "https://player.example/video.mp4")))
    }

    @Test fun approvedProgressiveSourceAllowsOffline() {
        val asset = PlaybackAsset("sample", "Sample", "480p", "https://cdn.example/video.mp4", StreamKind.PROGRESSIVE, true)
        assertTrue(asset.canDownload)
    }

    @Test fun onlineOnlySourceDoesNotAllowDownload() {
        val asset = PlaybackAsset("sample", "Sample", "480p", "https://cdn.example/video.mp4", StreamKind.PROGRESSIVE, false)
        assertFalse(asset.canDownload)
    }

    @Test fun adaptiveSourceRequiresTrackSelectionBeforeDownload() {
        val asset = PlaybackAsset("sample", "Sample", "Auto", "https://cdn.example/master.m3u8", StreamKind.HLS, true)
        assertFalse(asset.canDownload)
    }

    @Test fun nearEndPositionRestartsNextPlayback() {
        assertEquals(0L, resumePosition(29_000, 30_000))
        assertEquals(8_000L, resumePosition(8_000, 30_000))
    }

    @Test fun invalidPositionIsClamped() {
        assertEquals(0L, resumePosition(-1, 30_000))
        assertEquals(0L, resumePosition(31_000, 30_000))
    }
}
