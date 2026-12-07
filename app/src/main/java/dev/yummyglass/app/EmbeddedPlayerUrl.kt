package dev.yummyglass.app

import java.net.URI

internal fun embeddedPlayerUrl(raw: String?): String? {
    val url = safePublicHttpsUrl(raw) ?: return null
    val host = URI(url).host.lowercase()
    return url.takeIf { host in setOf("alloha.yani.tv", "kodikplayer.com", "player.aksor.tv") }
}

internal fun restoredEmbeddedUrl(initial: String, choices: List<String>, saved: String?): String =
    embeddedPlayerUrl(saved)?.takeIf { it == initial || it in choices } ?: initial
