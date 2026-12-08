package dev.yummyglass.app

import androidx.compose.runtime.saveable.listSaver

internal fun saveCatalogSelection(anime: Anime?): List<Any?> =
    if (anime == null || anime.id.isBlank() || anime.id.length > 64 || anime.title.isBlank()) listOf(false)
    else listOf(true, anime.id, anime.title.take(1024), anime.genre.take(1024), anime.episodes,
        anime.year, anime.posterUrl?.takeIf { it.length <= 2048 }, anime.description?.takeIf { it.length <= 8192 },
        anime.airedEpisodes, anime.type?.take(256))

internal fun restoreCatalogSelection(saved: List<Any?>): Anime? {
    if (saved.size != 10 || saved[0] != true) return null
    val id = (saved[1] as? String)?.takeIf { it.isNotBlank() && it.length <= 64 } ?: return null
    val title = (saved[2] as? String)?.takeIf { it.isNotBlank() && it.length <= 1024 } ?: return null
    return Anime(id, title, (saved[3] as? String).orEmpty().take(1024),
        (saved[4] as? Int)?.takeIf { it >= 0 }, (saved[5] as? Int)?.takeIf { it >= 0 },
        (saved[6] as? String)?.takeIf { it.length <= 2048 },
        (saved[7] as? String)?.takeIf { it.length <= 8192 },
        (saved[8] as? Int)?.takeIf { it >= 0 }, (saved[9] as? String)?.take(256))
}

internal val CatalogSelectionSaver = listSaver<Anime?, Any?>(
    save = { saveCatalogSelection(it) }, restore = ::restoreCatalogSelection
)

internal val DiscoveryFilterSaver = listSaver<DiscoveryFilter, Any?>(
    save = { listOf(it.year, it.status, it.sort) },
    restore = { saved ->
        if (saved.size != 3) DiscoveryFilter()
        else runCatching { DiscoveryFilter(saved[0] as? Int, saved[1] as? String, saved[2] as? String) }
            .getOrDefault(DiscoveryFilter())
    }
)

internal data class RecentFeedState(
    val items: List<RecentVideo> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null
) {
    fun begin() = copy(loading = true, error = null)
    fun succeeded(items: List<RecentVideo>) = RecentFeedState(items = items.distinctBy { video ->
        val episode = video.episode?.trim()?.takeIf { it.isNotEmpty() }
        Triple(video.anime.id, episode, video.id.takeIf { episode == null })
    })
    fun failed(cause: Exception, message: String) = RecentFeedState(
        items = if (isTemporaryReadFailure(cause)) items else emptyList(),
        error = message
    )
}
