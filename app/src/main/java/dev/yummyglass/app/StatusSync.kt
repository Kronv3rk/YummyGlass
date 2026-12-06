package dev.yummyglass.app

import kotlinx.serialization.json.*

internal data class StatusCandidate(val local: LibraryEntry, val server: WatchStatus?)

internal fun statusListId(status: WatchStatus): Int = when (status) {
    WatchStatus.WATCHING -> 0
    WatchStatus.PLANNED -> 1
    WatchStatus.COMPLETED -> 2
    WatchStatus.DROPPED -> 3
    WatchStatus.PAUSED -> 5
}

internal fun statusUpdateBody(status: WatchStatus): String =
    buildJsonObject { put("list", statusListId(status)) }.toString()

internal fun statusCandidates(local: LibraryState, remote: List<ServerLibraryEntry>): List<StatusCandidate> {
    val server = remote.associateBy { it.anime.id }
    return local.entries.mapNotNull { entry ->
        val existing = server[entry.anime.id]
        when {
            existing == null -> StatusCandidate(entry, null)
            existing.status != null && existing.status != entry.status -> StatusCandidate(entry, existing.status)
            else -> null
        }
    }
}

internal fun statusUnchanged(candidate: StatusCandidate, latest: List<ServerLibraryEntry>): Boolean {
    val entry = latest.firstOrNull { it.anime.id == candidate.local.anime.id }
    return if (candidate.server == null) entry == null else entry?.status == candidate.server
}

internal fun parseStatusUpdate(raw: String, expected: WatchStatus): Boolean {
    val response = (Json.parseToJsonElement(raw) as? JsonObject)?.get("response") as? JsonObject ?: return false
    val success = (response["success"] as? JsonPrimitive)?.booleanOrNull == true
    val id = ((response["list"] as? JsonObject)?.get("id") as? JsonPrimitive)?.intOrNull
    return success && id == statusListId(expected)
}

internal fun acceptServerStatus(local: LibraryState, candidate: StatusCandidate): LibraryState {
    val status = requireNotNull(candidate.server)
    val existing = local.entries.firstOrNull { it.anime.id == candidate.local.anime.id }
    require(existing == candidate.local)
    return local.save(candidate.local.anime, status)
}

internal class StaleStatusException : Exception("Server status changed")
