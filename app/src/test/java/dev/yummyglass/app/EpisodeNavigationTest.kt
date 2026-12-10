package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class EpisodeNavigationTest {
    private val episodes = listOf(
        Episode("1", 900.0, listOf(VideoSource(10, "A", "Aksor", "https://player.aksor.tv/video/1"))),
        Episode("2", 100.0, listOf(VideoSource(20, "B", "Aksor", "https://player.aksor.tv/video/2"))),
        Episode("61", 1.0, listOf(VideoSource(60, "C", "Aksor", null)))
    )

    @Test fun feedPrefersExactVideoIdOverLabel() {
        assertEquals(1, episodeStartIndex(episodes, 20, "61"))
    }
    @Test fun missingVideoIdFallsBackToExactEpisodeLabel() {
        assertEquals(2, episodeStartIndex(episodes, 999, "61"))
    }
    @Test fun absentEpisodeFallsBackToBeginning() {
        assertEquals(0, episodeStartIndex(episodes, null, "6"))
        assertEquals(0, episodeStartIndex(emptyList(), 20, "2"))
    }
    @Test fun restoredSourceMustBelongToEpisodeChoices() {
        val a = "https://player.aksor.tv/video/1"
        val b = "https://player.aksor.tv/video/2"
        assertEquals(b, restoredEmbeddedUrl(a, listOf(a,b), b))
        assertEquals(a, restoredEmbeddedUrl(a, listOf(a,b), "https://player.aksor.tv/video/3"))
        assertEquals(a, restoredEmbeddedUrl(a, listOf(a,b), "https://example.com/"))
        assertEquals(a, restoredEmbeddedUrl(a, listOf(a,b), null))
    }
}
