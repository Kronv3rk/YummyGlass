package dev.yummyglass.app

internal const val CATALOG_PAGE_SIZE = 30

internal data class CatalogPage(val items: List<Anime>, val receivedCount: Int)

internal data class CatalogPaging(
    val items: List<Anime> = emptyList(),
    val nextOffset: Int = 0,
    val hasMore: Boolean = true
) {
    fun append(page: CatalogPage): CatalogPaging {
        val merged = (items + page.items).distinctBy { it.id }
        return CatalogPaging(
            items = merged,
            nextOffset = nextOffset + page.receivedCount,
            hasMore = page.receivedCount >= CATALOG_PAGE_SIZE && merged.size > items.size
        )
    }
}
