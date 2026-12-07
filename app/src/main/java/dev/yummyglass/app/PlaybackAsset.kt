package dev.yummyglass.app

internal enum class StreamKind { PROGRESSIVE, HLS, DASH }

internal data class PlaybackAsset(
    val id: String,
    val title: String,
    val quality: String,
    val url: String,
    val kind: StreamKind,
    val offlinePermitted: Boolean
) {
    val canDownload: Boolean
        get() = offlinePermitted && kind == StreamKind.PROGRESSIVE &&
            safePublicHttpsUrl(url) == url
}

// An iframe is never inferred to be a direct stream. Provider adapters must
// explicitly register authorized streams and their offline capabilities.
internal fun playableAsset(
    source: VideoSource,
    approvedAssets: Map<Long, PlaybackAsset> = emptyMap()
): PlaybackAsset? = approvedAssets[source.id]?.takeIf { safePublicHttpsUrl(it.url) == it.url }

internal fun resumePosition(positionMs: Long, durationMs: Long): Long {
    val position = positionMs.coerceAtLeast(0L)
    return if (durationMs > 0 && position >= (durationMs - 1_000).coerceAtLeast(0L)) 0 else position
}

internal object PlaybackCatalog {
    private val sample = PlaybackAsset(
        "bbb-480p-30s",
        "Big Buck Bunny",
        "480p · 30 с",
        "https://raw.githubusercontent.com/bower-media-samples/big-buck-bunny-480p-30s/b2fcfd503b8683b177fde855824096f05b89550d/video.mp4",
        StreamKind.PROGRESSIVE,
        true
    )
    val assets: List<PlaybackAsset> get() = if (BuildConfig.DEMO_MEDIA) listOf(sample) else emptyList()
    fun find(id: String?) = assets.firstOrNull { it.id == id }
}
