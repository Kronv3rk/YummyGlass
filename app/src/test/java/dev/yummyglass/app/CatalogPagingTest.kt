package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class CatalogPagingTest {
    private val first = Anime("1", "First")
    private val second = Anime("2", "Second")

    @Test fun offsetIsIncludedInCatalogAndSearchUrls() {
        assertEquals("https://api.yani.tv/anime?limit=30&offset=30", catalogUrl("", 30))
        assertEquals("https://api.yani.tv/search?q=a%26b&limit=30&offset=60", catalogUrl("a&b", 60))
    }

    @Test fun negativeOffsetIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { catalogUrl("", -1) }
    }

    @Test fun offsetUsesRawRecordCountNotDistinctCount() {
        val page = parseCatalogPage("""{"response":[{"anime_id":1,"title":"First"},{"anime_id":1,"title":"Duplicate"},{"anime_id":2,"title":"Second"}]}""")
        assertEquals(3, page.receivedCount)
        assertEquals(listOf("1", "2"), page.items.map { it.id })
    }

    @Test fun nextPageRetainsExistingItemsAndDeduplicates() {
        val current = CatalogPaging(listOf(first), 30, true)
        val next = current.append(CatalogPage(listOf(first, second), 30))
        assertEquals(listOf(first, second), next.items)
        assertEquals(60, next.nextOffset)
        assertTrue(next.hasMore)
    }

    @Test fun shortPageEndsPagination() {
        val next = CatalogPaging().append(CatalogPage(listOf(first), 1))
        assertFalse(next.hasMore)
        assertEquals(1, next.nextOffset)
    }

    @Test fun repeatedPageStopsInsteadOfLooping() {
        val next = CatalogPaging(listOf(first), 30, true).append(CatalogPage(listOf(first), 30))
        assertFalse(next.hasMore)
    }
}
