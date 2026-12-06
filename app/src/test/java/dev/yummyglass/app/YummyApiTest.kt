package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class YummyApiTest {
    @Test fun listMapsFieldsWithoutInventingEpisodeCount() {
        val result = parseCatalog("""{"response":[{"anime_id":42,"title":"Title","year":2024,"poster":{"big":"https://example.org/poster.jpg"},"type":{"name":"TV"}}]}""")
        assertEquals(1, result.size)
        assertEquals("42", result.single().id)
        assertEquals("Title", result.single().title)
        assertEquals(2024, result.single().year)
        assertEquals("https://example.org/poster.jpg", result.single().posterUrl)
        assertNull(result.single().episodes)
        assertEquals("", result.single().genre)
    }

    @Test fun detailMapsGenresAndEpisodes() {
        val result = parseDetail("""{"response":{"anime_id":42,"title":"Title","genres":[{"title":"Drama"},{"title":"Fantasy"}],"episodes":{"count":12,"aired":7},"description":"Synopsis"}}""")
        assertEquals("Drama, Fantasy", result.genre)
        assertEquals(12, result.episodes)
        assertEquals(7, result.airedEpisodes)
        assertEquals("Synopsis", result.description)
    }

    @Test fun duplicateIdsAreRemoved() {
        assertEquals(1, parseCatalog("""{"response":[{"anime_id":42,"title":"One"},{"anime_id":42,"title":"Two"}]}""").size)
    }

    @Test fun missingResponseIsNotAnEmptyCatalog() {
        assertThrows(IllegalArgumentException::class.java) { parseCatalog("""{"error":"Unauthorized"}""") }
    }

    @Test fun invalidRecordFailsInsteadOfCreatingFakeTitle() {
        assertThrows(IllegalArgumentException::class.java) { parseCatalog("""{"response":[{"anime_id":42}]}""") }
    }

    @Test fun searchEncodesUserInput() {
        assertEquals("https://api.yani.tv/search?q=a%26b+%2F+c&limit=30&offset=0", catalogUrl("a&b / c"))
    }

    @Test fun emptySearchUsesCatalog() {
        assertEquals("https://api.yani.tv/anime?limit=30&offset=0", catalogUrl(" "))
    }
}
