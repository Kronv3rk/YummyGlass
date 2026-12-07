package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class EpisodeContinuationTest {
    private fun asset(id: String, allowed: Boolean = true) =
        PlaybackAsset(id, id, "720p", "https://cdn.example/$id.mp4", StreamKind.PROGRESSIVE, allowed)
    private fun ep(n: String, id: Long, dubbing: String = "Studio") =
        Episode(n, n.toDoubleOrNull(), listOf(VideoSource(id, dubbing, "Provider", null)))
    private val episodes = listOf(ep("1", 1), ep("2", 2), ep("3", 3))
    private val approved = mapOf(1L to asset("a"), 2L to asset("b"), 3L to asset("c"))

    @Test fun nextEpisodeKeepsSourceAndQuality() {
        assertEquals("b", nextEpisodeAsset(episodes, "1", SeasonChoice("Provider","Studio","720p"), approved)?.id)
        assertNull(nextEpisodeAsset(episodes, "3", SeasonChoice("Provider","Studio","720p"), approved))
    }
    @Test fun missingImmediateEpisodeDoesNotSkipAhead() {
        assertNull(nextEpisodeAsset(episodes, "1", SeasonChoice("Provider","Studio","720p"), approved - 2L))
    }
    @Test fun noSilentSwitchOfDubbing() {
        assertNull(nextEpisodeAsset(listOf(ep("1",1),ep("2",2,"Other")), "1",
            SeasonChoice("Provider","Studio","720p"), approved))
    }
    @Test fun downloadRequiresOptInCompletionAndPermission() {
        val next = asset("b")
        assertTrue(shouldAutoDownload(true, true, next, null, 512L*1024*1024))
        assertFalse(shouldAutoDownload(false, true, next, null, Long.MAX_VALUE))
        assertFalse(shouldAutoDownload(true, false, next, null, Long.MAX_VALUE))
        assertFalse(shouldAutoDownload(true, true, asset("b",false), null, Long.MAX_VALUE))
        assertFalse(shouldAutoDownload(true, true, next, QueueStage.COMPLETED, Long.MAX_VALUE))
        assertFalse(shouldAutoDownload(true, true, next, null, 0L))
    }
    @Test fun offlineContinuationNeverFallsBackToNetwork() {
        assertTrue(canContinueOffline(asset("b"), QueueStage.COMPLETED))
        assertFalse(canContinueOffline(asset("b"), QueueStage.QUEUED))
        assertFalse(canContinueOffline(asset("b", false), QueueStage.COMPLETED))
    }
    @Test fun qualityChoicesAreDistinctSupportedAndDescending() {
        assertEquals(listOf(1080,720,480), availableQualityHeights(listOf(480,1080,720,720,-1,0)))
    }
}
