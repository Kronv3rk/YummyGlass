package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class CatalogTest {
    private val items = listOf(
        Anime("1", "Лунная станция", "Фантастика", 12),
        Anime("2", "Морской ветер", "Приключения", 24)
    )
    @Test fun blankQueryReturnsAll() {
        assertEquals(items, searchCatalog(items, "  "))
    }
    @Test fun titleSearchIgnoresCaseAndSpaces() {
        assertEquals(listOf(items[0]), searchCatalog(items, " ЛУННАЯ "))
    }
    @Test fun genreSearchWorks() {
        assertEquals(listOf(items[1]), searchCatalog(items, "приключения"))
    }
    @Test fun missingQueryReturnsEmpty() {
        assertTrue(searchCatalog(items, "999").isEmpty())
    }
}
