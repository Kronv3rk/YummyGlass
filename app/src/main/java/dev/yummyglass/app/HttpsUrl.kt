package dev.yummyglass.app

import java.net.URI

internal fun safePublicHttpsUrl(raw: String?): String? {
    val uri = raw?.let { runCatching { URI(if (it.startsWith("//")) "https:$it" else it) }.getOrNull() } ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (uri.scheme != "https" || uri.userInfo != null || uri.port !in listOf(-1, 443)) return null
    if (!host.contains('.') || host.endsWith(".local") || host.endsWith(".localhost") ||
        host.all { it.isDigit() || it == '.' } || host.contains(':')) return null
    return uri.toASCIIString()
}
