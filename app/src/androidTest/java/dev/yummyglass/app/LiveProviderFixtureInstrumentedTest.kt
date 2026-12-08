package dev.yummyglass.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiveProviderFixtureInstrumentedTest {
    private val host = "alloha.yani.tv"
    private val anime = Anime("42", "Fixture")
    private val recent = RecentVideo(22, anime, "11", "Studio B", "Alloha", 100)
    private val old = Episode("1", 1.0, listOf(VideoSource(10, "Studio A", "Alloha", "https://alloha.yani.tv/old")))
    private val current = Episode("11", 11.0, listOf(VideoSource(21, "Studio A", "Alloha", "https://alloha.yani.tv/other"),
        VideoSource(22, "Studio B", "Alloha", "https://alloha.yani.tv/recent")))

    @Test fun recentFixtureUsesPublishedVideoIdentityInsteadOfFirstEpisodeOrDub() = runBlocking {
        val selected = findRecentProviderFixture(listOf(recent), host) { listOf(old, current) }
        assertEquals(Triple("42", current, "https://alloha.yani.tv/recent"), selected)
    }

    @Test fun removedRecentVideoDoesNotSilentlySelectOldOrDifferentHost() = runBlocking {
        val removed = current.copy(sources = listOf(VideoSource(22, "Studio B", "Kodik", "https://kodikplayer.com/recent")))
        assertNull(findRecentProviderFixture(listOf(recent), host) { listOf(old, removed) })
        assertNull(findRecentProviderFixture(listOf(recent), host) { listOf(old) })
    }
}
