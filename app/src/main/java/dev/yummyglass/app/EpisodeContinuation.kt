package dev.yummyglass.app

internal fun nextEpisodeAsset(
    episodes: List<Episode>,
    current: String,
    choice: SeasonChoice,
    approvedAssets: Map<Long, PlaybackAsset>
): PlaybackAsset? {
    if (episodes.map { it.number }.distinct().size != episodes.size) return null
    val index = episodes.indexOfFirst { it.number == current }
    if (index < 0 || index >= episodes.lastIndex) return null
    fun matching(episode: Episode) = episode.sources
        .filter { it.provider == choice.provider && it.dubbing == choice.dubbing }
        .mapNotNull { playableAsset(it, approvedAssets) }
        .filter { it.quality == choice.quality }
        .distinct().singleOrNull()
    val next = matching(episodes[index + 1]) ?: return null
    if (episodes.count { matching(it)?.id == next.id } != 1) return null
    return next
}

internal data class EmbeddedEpisodeChoice(val episode: Episode, val source: VideoSource)

internal fun nextEmbeddedEpisode(episodes: List<Episode>, current: String, currentUrl: String): EmbeddedEpisodeChoice? {
    if (episodes.map { it.number }.distinct().size != episodes.size) return null
    val index = episodes.indexOfFirst { it.number == current }
    if (index < 0 || index >= episodes.lastIndex) return null
    val url = embeddedPlayerUrl(currentUrl) ?: return null
    val source = episodes[index].sources.filter { embeddedPlayerUrl(it.embedUrl) == url }.distinct().singleOrNull() ?: return null
    val provider = source.provider?.takeIf { it.isNotBlank() } ?: return null
    val dubbing = source.dubbing?.takeIf { it.isNotBlank() } ?: return null
    val next = episodes[index + 1]
    val match = embeddedSources(next.sources).filter { it.provider == provider && it.dubbing == dubbing }
        .distinct().singleOrNull() ?: return null
    if (embeddedPlayerUrl(match.embedUrl) == url) return null
    return EmbeddedEpisodeChoice(next, match)
}

internal fun shouldAutoDownload(
    enabled: Boolean, completed: Boolean, next: PlaybackAsset?, stage: QueueStage?, freeBytes: Long
): Boolean = enabled && completed && next?.canDownload == true && stage == null && hasDownloadSpace(freeBytes)

internal fun canContinueOffline(next: PlaybackAsset?, stage: QueueStage?) =
    next?.canDownload == true && stage == QueueStage.COMPLETED

internal fun availableQualityHeights(heights: List<Int>) =
    heights.filter { it > 0 }.distinct().sortedDescending()
