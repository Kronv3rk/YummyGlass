package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ReliabilityTest {
    private val cache = MemoryResponseCache()
    private val key = "catalog"
    private val policy = CachePolicy(100, 1000)
    private fun read(now: Long, force: Boolean = false, fetch: () -> String): CachedValue<Int> =
        readCached(cache, key, policy, now, force, String::toInt, fetch)

    @Test fun freshCacheAvoidsNetwork() {
        assertEquals(7, read(100) { "7" }.value)
        val result = read(150) { error("network called") }
        assertEquals(7, result.value)
        assertTrue(result.fromCache)
        assertFalse(result.stale)
    }
    @Test fun forcedRefreshReplacesFreshCache() {
        read(100) { "7" }
        assertEquals(8, read(150, true) { "8" }.value)
        assertEquals(8, read(160) { error("network called") }.value)
    }
    @Test fun offlineFallbackIsExplicitAndExpires() {
        read(100) { "7" }
        assertTrue(read(300) { throw IOException() }.stale)
        assertThrows(IOException::class.java) { read(1200) { throw IOException() } }
    }
    @Test fun rateLimitFallsBackButUnauthorizedDoesNot() {
        read(100) { "7" }
        assertTrue(read(300) { throw ApiFailure(420) }.stale)
        assertThrows(ApiFailure::class.java) { read(300) { throw ApiFailure(401) } }
    }
    @Test fun certificateFailureIsNotHiddenByCache() {
        read(100) { "7" }
        assertThrows(javax.net.ssl.SSLHandshakeException::class.java) {
            read(300) { throw javax.net.ssl.SSLHandshakeException("fixture") }
        }
        assertEquals(7, read(350) { throw IOException() }.value)
    }
    @Test fun cancellationDoesNotReturnStaleData() {
        read(100) { "7" }
        assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            read(300) { throw kotlinx.coroutines.CancellationException("fixture") }
        }
    }
    @Test fun timeoutMayReturnStaleData() {
        read(100) { "7" }
        assertTrue(read(300) { throw java.net.SocketTimeoutException("fixture") }.stale)
    }
    @Test fun invalidNetworkResponseDoesNotPoisonCache() {
        read(100) { "7" }
        assertThrows(NumberFormatException::class.java) { read(300) { "bad" } }
        assertEquals(7, read(350) { throw IOException() }.value)
    }
    @Test fun futureTimestampIsNotTrusted() {
        read(200) { "7" }
        assertThrows(IOException::class.java) { read(100) { throw IOException() } }
    }
    @Test fun cacheKeysDoNotIncludeSearchOrAccountRequests() {
        assertTrue(publicCacheEligible("https://api.yani.tv/anime?limit=30&offset=0"))
        assertTrue(publicCacheEligible("https://api.yani.tv/anime/42"))
        assertTrue(publicCacheEligible("https://api.yani.tv/anime/schedule"))
        assertFalse(publicCacheEligible("https://api.yani.tv/search?q=test"))
        assertFalse(publicCacheEligible("https://api.yani.tv/anime?q=test"))
        assertFalse(publicCacheEligible("https://api.yani.tv/profile"))
        assertFalse(publicCacheEligible("https://api.yani.tv/anime/42/videos"))
        assertFalse(publicCacheEligible("https://other.example/anime"))
    }
    @Test fun recommendationsExcludeSavedAndPreferMatchingGenres() {
        val known = Anime("1", "Known", "Drama, Fantasy")
        val related = Anime("2", "Related", "fantasy")
        val other = Anime("3", "Other", "Action")
        val state = LibraryState().save(known, WatchStatus.WATCHING)
        assertEquals(listOf(related), recommendAnime(listOf(known, related, other), state))
        assertTrue(recommendAnime(listOf(related), LibraryState()).isEmpty())
    }
    @Test fun recommendationsDoNotLearnFromDroppedItems() {
        val known = Anime("1", "Known", "Drama")
        val state = LibraryState().save(known, WatchStatus.DROPPED)
        assertTrue(recommendAnime(listOf(Anime("2","Other","Drama")), state).isEmpty())
    }
    @Test fun onlyFutureKnownDatesCanBeScheduled() {
        assertTrue(reminderEligible(1200, 1000))
        assertFalse(reminderEligible(1000, 1000))
        assertFalse(reminderEligible(null, 1000))
        assertFalse(reminderEligible(1000 + 90 * 86400L, 1000))
    }
}
