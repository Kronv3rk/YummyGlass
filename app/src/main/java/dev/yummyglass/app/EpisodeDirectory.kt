package dev.yummyglass.app

import kotlinx.serialization.json.*

internal data class VideoSource(
    val id: Long,
    val dubbing: String?,
    val provider: String?,
    val embedUrl: String?,
    val views: Long? = null
)

internal data class Episode(
    val number: String,
    val index: Double?,
    val sources: List<VideoSource>
)

internal fun parseEpisodeDirectory(json: String): List<Episode> {
    val root = Json.parseToJsonElement(json) as? JsonObject
    val entries = root?.get("response") as? JsonArray
        ?: throw IllegalArgumentException("Missing episode response")
    data class Entry(val number: String, val index: Double?, val source: VideoSource)
    fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
        ?.trim()?.takeIf { it.isNotBlank() }
    val videos = entries.mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        val id = (item["video_id"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
            ?: return@mapNotNull null
        val number = item.text("number") ?: return@mapNotNull null
        val index = (item["index"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
        val metadata = item["data"] as? JsonObject
        Entry(number, index, VideoSource(
            id, metadata?.text("dubbing"), metadata?.text("player"),
            safePublicHttpsUrl(item.text("iframe_url")),
            (item["views"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }
        ))
    }
    require(entries.isEmpty() || videos.isNotEmpty()) { "Invalid episode response" }
    require(videos.groupBy { it.source.id }.values.all { group ->
        group.all { it.number == group.first().number }
    }) { "Conflicting episode numbers for video ID" }
    return videos.distinctBy { it.source.id }.groupBy { it.number }.map { (number, options) ->
        Episode(number, options.mapNotNull { it.index }.minOrNull(), options.map { it.source })
    }.sortedWith(compareBy<Episode> { it.number.toDoubleOrNull()?.takeIf(Double::isFinite) ?: Double.POSITIVE_INFINITY }
        .thenBy { it.index ?: Double.POSITIVE_INFINITY }
        .thenBy { it.number })
}

internal fun episodeStartIndex(episodes: List<Episode>, videoId: Long?, number: String?): Int {
    val exactVideo = if (videoId != null) episodes.indexOfFirst { episode ->
        episode.sources.any { it.id == videoId }
    } else -1
    if (exactVideo >= 0) return exactVideo
    return episodes.indexOfFirst { it.number == number }.coerceAtLeast(0)
}
