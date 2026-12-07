package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class LibraryAndDiscoveryTest {
    private val first = Anime("1", "First", "Drama", 12, 2024)
    private val second = Anime("2", "Second", "Fantasy", 24, 2025)

    @Test fun changingStatusReplacesEntryAndPreservesProgress() {
        val saved = LibraryState().save(first, WatchStatus.WATCHING).progress(first.id, 4)
        val changed = saved.save(first, WatchStatus.COMPLETED)
        assertEquals(1, changed.entries.size)
        assertEquals(4, changed.entries.single().watched)
        assertEquals(WatchStatus.COMPLETED, changed.entries.single().status)
    }
    @Test fun progressIsClampedToKnownEpisodeCount() {
        val saved = LibraryState().save(first, WatchStatus.WATCHING)
        assertEquals(12, saved.progress(first.id, 99).entries.single().watched)
        assertEquals(0, saved.progress(first.id, -1).entries.single().watched)
    }
    @Test fun removingEntryDoesNotRemoveOtherAnime() {
        val saved = LibraryState().save(first, WatchStatus.PLANNED).save(second, WatchStatus.WATCHING)
        assertEquals(listOf(second.id), saved.remove(first.id).entries.map { it.anime.id })
    }
    @Test fun roundTripPreservesLibraryAndRecentlyOpenedOrder() {
        val state = LibraryState().save(first, WatchStatus.WATCHING).progress(first.id, 3)
            .opened(first).opened(second).opened(first)
        assertEquals(state, decodeLibrary(encodeLibrary(state)))
        assertEquals(listOf(first.id, second.id), state.recent.map { it.id })
    }
    @Test fun invalidPersistenceIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { decodeLibrary("""{"entries":[]}""") }
    }
    @Test fun filtersUseServerCatalogInsteadOfSearchEndpoint() {
        assertEquals("https://api.yani.tv/anime?limit=30&offset=60&q=a%26b&from_year=2025&to_year=2025&status=ongoing&sort=year&sort_forward=false",
            discoveryUrl("a&b", 60, DiscoveryFilter(2025, "ongoing", "year")))
    }
    @Test fun defaultFiltersPreserveSearchContract() {
        assertEquals(catalogUrl("hello", 30), discoveryUrl("hello", 30, DiscoveryFilter()))
    }
    @Test fun yearSortExcludesFutureYearsUnlessAUserRequestsThem() {
        val current = java.time.Year.now().value
        assertTrue(discoveryUrl("", 0, DiscoveryFilter(sort = "year")).contains("to_year=$current"))
        assertFalse(discoveryUrl("", 0, DiscoveryFilter(status = "announcement", sort = "year")).contains("to_year="))
        assertTrue(discoveryUrl("", 0, DiscoveryFilter(year = current + 1, sort = "year")).contains("to_year=${current + 1}"))
    }
    @Test fun schedulePreservesUnknownDatesAndSortsKnownDates() {
        val items = parseSchedule("""{"response":[{"anime_id":1,"title":"Unknown","episodes":{"next_date":0}},{"anime_id":2,"title":"Later","episodes":{"next_date":2000000000,"aired":4}},{"anime_id":3,"title":"Soon","episodes":{"next_date":1900000000}}]}""")
        assertEquals(listOf("3","2","1"), items.map { it.anime.id })
        assertNull(items.last().nextEpochSeconds)
        assertEquals(4, items[1].anime.airedEpisodes)
    }
    @Test fun missingScheduleResponseIsNotAnEmptySchedule() {
        assertThrows(IllegalArgumentException::class.java) { parseSchedule("""{"error":"unauthorized"}""") }
    }
    @Test fun demoFilterDoesNotInventMissingYears() {
        assertEquals(listOf(second), filterDemo(listOf(first, second, Anime("3","Unknown")), DiscoveryFilter(year=2025)))
    }
}
