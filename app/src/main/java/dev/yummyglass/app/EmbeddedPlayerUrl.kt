package dev.yummyglass.app

import java.net.URI

internal fun embeddedPlayerUrl(raw: String?): String? {
    val url = safePublicHttpsUrl(raw) ?: return null
    val host = URI(url).host.lowercase()
    return url.takeIf { host in setOf("alloha.yani.tv", "kodikplayer.com", "player.aksor.tv") }
}

internal fun restoredEmbeddedUrl(initial: String, choices: List<String>, saved: String?): String =
    embeddedPlayerUrl(saved)?.takeIf { it == initial || it in choices } ?: initial

internal fun embeddedSources(sources: List<VideoSource>): List<VideoSource> =
    sources.filter { embeddedPlayerUrl(it.embedUrl) != null }

internal fun embeddedNavigationAllowed(raw: String, mainFrame: Boolean): Boolean {
    if (mainFrame) return embeddedPlayerUrl(raw) != null
    if (safePublicHttpsUrl(raw) != null) return true
    val scheme = runCatching { URI(raw).scheme }.getOrNull()
    return scheme in setOf("about", "data", "blob")
}

internal enum class SourceAvailability(val reason: String) {
    SUPPORTED("Поддерживается"),
    MISSING_URL("Нет ссылки на видео"),
    UNSUPPORTED("Не поддерживается в приложении"),
    DISABLED("Просмотр отключён в этой сборке")
}

internal fun sourceAvailability(source: VideoSource, enabled: Boolean): SourceAvailability = when {
    !enabled -> SourceAvailability.DISABLED
    source.embedUrl == null -> SourceAvailability.MISSING_URL
    embeddedPlayerUrl(source.embedUrl) == null -> SourceAvailability.UNSUPPORTED
    else -> SourceAvailability.SUPPORTED
}
