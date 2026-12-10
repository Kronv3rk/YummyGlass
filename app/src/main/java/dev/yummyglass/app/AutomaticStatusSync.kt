package dev.yummyglass.app

internal data class StatusBaseline(
    val accountId: Long,
    val statuses: Map<String, WatchStatus>,
    val pendingWrites: Map<String, WatchStatus> = emptyMap()
) {
    init { require(pendingWrites.all { (id, status) -> statuses[id]?.let { it != status } == true }) }
}

internal data class AutomaticStatusPlan(
    val library: LibraryState,
    val baseline: StatusBaseline,
    val uploads: List<StatusCandidate>,
    val conflicts: Set<String>
)

/**
 * Compare both sides with their last agreed status. A pending upload does not advance the
 * baseline until a later server read confirms it. Missing and unknown statuses never
 * authorize a write or deletion.
 */
internal fun planAutomaticStatusSync(
    accountId: Long,
    baseline: StatusBaseline?,
    local: LibraryState,
    remote: List<ServerLibraryEntry>
): AutomaticStatusPlan {
    require(accountId > 0 && (baseline == null || baseline.accountId == accountId))
    require(local.entries.distinctBy { it.anime.id }.size == local.entries.size)
    require(remote.groupBy { it.anime.id }.values.all { entries ->
        entries.map { it.status to it.favorite }.distinct().size == 1
    })
    val old = baseline?.statuses.orEmpty()
    val localById = local.entries.associateBy { it.anime.id }
    val remoteById = remote.associateBy { it.anime.id }
    val agreed = old.toMutableMap()
    val pending = baseline?.pendingWrites.orEmpty().toMutableMap()
    val updated = local.entries.associateBy { it.anime.id }.toMutableMap()
    val uploads = mutableListOf<StatusCandidate>()
    val conflicts = linkedSetOf<String>()

    for (id in localById.keys + remoteById.keys + old.keys) {
        val entry = localById[id]
        val server = remoteById[id]
        val localStatus = entry?.status
        val remoteStatus = server?.status
        // Resolve an interrupted write before interpreting differences as new edits.
        val sent = pending[id]
        if (sent != null) {
            when {
                remoteStatus == sent -> {
                    agreed[id] = sent
                    pending.remove(id)
                }
                remoteStatus == old[id] -> pending.remove(id)
                remoteStatus != null && remoteStatus == localStatus -> {
                    agreed[id] = remoteStatus
                    pending.remove(id)
                }
                else -> {
                    conflicts.add(id)
                    continue
                }
            }
        }
        val previous = agreed[id]
        when {
            entry == null && server == null -> agreed.remove(id)
            entry == null && previous == null && remoteStatus != null -> {
                updated[id] = LibraryEntry(checkNotNull(server).anime, remoteStatus)
                agreed[id] = remoteStatus
            }
            entry == null && previous == null && remoteStatus == null -> Unit
            localStatus == null || remoteStatus == null -> conflicts.add(id)
            localStatus == remoteStatus -> agreed[id] = localStatus
            previous == null -> conflicts.add(id)
            localStatus == previous -> {
                updated[id] = checkNotNull(entry).copy(status = remoteStatus)
                agreed[id] = remoteStatus
            }
            remoteStatus == previous -> uploads.add(StatusCandidate(checkNotNull(entry), remoteStatus))
            else -> conflicts.add(id)
        }
    }
    return AutomaticStatusPlan(
        local.copy(entries = updated.values.toList()),
        StatusBaseline(accountId, agreed.toMap(), pending.toMap()),
        uploads.toList(),
        conflicts.toSet()
    )
}
