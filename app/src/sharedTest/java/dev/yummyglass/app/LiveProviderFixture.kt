package dev.yummyglass.app

import java.net.URI

internal suspend fun findRecentProviderFixture(feed: List<RecentVideo>, host: String,
    episodesFor: suspend (String) -> List<Episode>): Triple<String, Episode, String>? {
    val provider = when (host) {
        "player.aksor.tv" -> "Aksor"
        "alloha.yani.tv" -> "Alloha"
        "kodikplayer.com" -> "Kodik"
        else -> return null
    }
    val ordered = (feed.filter { it.provider?.contains(provider, ignoreCase = true) == true } + feed)
        .distinctBy { it.id }
    val cache = mutableMapOf<String, List<Episode>>()
    for (video in ordered) {
        val id = video.anime.id
        if (id !in cache && cache.size >= 12) continue
        val episodes = cache[id] ?: episodesFor(id).also { cache[id] = it }
        for (episode in episodes) {
            if (!video.episode.isNullOrBlank() && episode.number != video.episode.trim()) continue
            val source = episode.sources.firstOrNull { it.id == video.id } ?: continue
            val url = embeddedPlayerUrl(source.embedUrl) ?: continue
            if (URI(url).host.equals(host, ignoreCase = true)) return Triple(id, episode, url)
        }
    }
    return null
}
