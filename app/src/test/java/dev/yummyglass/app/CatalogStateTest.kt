package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException

class CatalogStateTest {
    @Test fun selectedAnimeSurvivesSavedState() {
        val anime = Anime("42", "Название", "Драма", 12, 2025, "https://static.example/42.jpg", "Описание", 4, "TV")
        assertEquals(anime, restoreCatalogSelection(saveCatalogSelection(anime)))
        assertNull(restoreCatalogSelection(saveCatalogSelection(null)))
    }

    @Test fun savedStateDoesNotContainLargeApiDescriptionOrBrokenUrl() {
        val anime = Anime("42", "Название", posterUrl = "https://static.example/" + "a".repeat(9000), description = "a".repeat(200_000))
        val restored = checkNotNull(restoreCatalogSelection(saveCatalogSelection(anime)))
        assertEquals("42", restored.id)
        assertEquals("Название", restored.title)
        assertNull(restored.description)
        assertNull(restored.posterUrl)
    }

    @Test fun invalidSavedStateIsIgnored() {
        assertNull(restoreCatalogSelection(listOf("invalid")))
        assertNull(restoreCatalogSelection(listOf(true, "", "Название", "", null, null, null, null, null, null)))
    }

    @Test fun feedShowsOneCardPerAnimeEpisodeInServerOrder() {
        val first = Anime("42", "First")
        val other = Anime("43", "Other")
        val newest = RecentVideo(10, first, "11", "Dream Cast", "Alloha", 100)
        val differentAnime = RecentVideo(11, other, "11", "Studio", "Kodik", 99)
        val duplicateDub = RecentVideo(12, first, "11", "Dubbed", "Alloha", 98)
        val earlierEpisode = RecentVideo(13, first, "10", "Studio", "Aksor", 97)
        val duplicateProvider = RecentVideo(14, first, " 11 ", "Studio", "Kodik", 96)
        val state = RecentFeedState().succeeded(listOf(newest, differentAnime, duplicateDub, earlierEpisode, duplicateProvider))
        assertEquals(listOf(newest, differentAnime, earlierEpisode), state.items)
        assertEquals(state.items, state.begin().failed(SocketTimeoutException(), "Offline").items)
    }

    @Test fun feedDoesNotMergeVideosWhoseEpisodeIsUnknown() {
        val anime = Anime("42", "First")
        val first = RecentVideo(10, anime, null, "Studio A", "Aksor", 100)
        val second = RecentVideo(11, anime, null, "Studio B", "Kodik", 99)
        assertEquals(listOf(first, second), RecentFeedState().succeeded(listOf(first, second)).items)
    }


    @Test fun feedRetainsOrderOnTemporaryRefreshFailureButNotOnUnauthorized() {
        val video = RecentVideo(1, Anime("42", "Test"), "1", null, null, 100)
        val state = RecentFeedState().succeeded(listOf(video)).begin()
        assertTrue(state.loading)
        val timeout = state.failed(SocketTimeoutException(), "Нет соединения")
        assertEquals(listOf(video), timeout.items)
        assertFalse(timeout.loading)
        assertEquals("Нет соединения", timeout.error)
        assertTrue(state.failed(ApiFailure(503), "Сбой").items.isNotEmpty())
        assertTrue(state.failed(ApiFailure(401), "Нет доступа").items.isEmpty())
        assertTrue(state.failed(SSLHandshakeException("fixture"), "TLS").items.isEmpty())
        assertEquals(RecentFeedState(), state.succeeded(emptyList()))
    }
}
