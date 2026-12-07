package dev.yummyglass.app

import java.util.Locale

private fun genres(anime: Anime): Set<String> = anime.genre.split(',')
    .map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotBlank() }.toSet()

internal fun recommendAnime(items: List<Anime>, library: LibraryState): List<Anime> {
    val excluded = library.entries.map { it.anime.id }.toSet()
    val weights = mutableMapOf<String, Int>()
    library.entries.filter { it.status in setOf(WatchStatus.WATCHING, WatchStatus.COMPLETED, WatchStatus.PLANNED) }
        .forEach { entry ->
            val weight = if (entry.status == WatchStatus.PLANNED) 1 else 2
            genres(entry.anime).forEach { weights[it] = (weights[it] ?: 0) + weight }
        }
    return items.distinctBy { it.id }.filterNot { it.id in excluded }
        .map { anime -> anime to genres(anime).sumOf { weights[it] ?: 0 } }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }.take(8).map { it.first }
}

internal fun reminderEligible(next: Long?, now: Long): Boolean =
    next != null && next > now && next - now <= 60 * 86400L
