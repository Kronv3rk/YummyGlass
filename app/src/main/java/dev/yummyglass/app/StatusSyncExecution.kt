package dev.yummyglass.app

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class StatusSyncResult(
    val uploaded: Int,
    val conflicts: Set<String>,
    val deferred: Set<String>
)

/**
 * The caller serializes sync runs and account changes. Storage callbacks run without
 * suspension so a remote read cannot overwrite a newer local edit.
 * writeRemote must verify the owner and the expected server status before each write.
 */
internal suspend fun executeStatusSync(
    accountId: Long,
    baseline: StatusBaseline?,
    currentAccount: () -> Boolean,
    local: () -> LibraryState,
    saveLocal: (LibraryState) -> Boolean,
    saveBaseline: (StatusBaseline) -> Unit,
    readRemote: suspend () -> List<ServerLibraryEntry>,
    writeRemote: suspend (StatusCandidate) -> Unit
): StatusSyncResult {
    suspend fun checkAccount() {
        currentCoroutineContext().ensureActive()
        if (!currentAccount()) throw AccountIdentityException()
    }

    require(accountId > 0 && (baseline == null || baseline.accountId == accountId))
    checkAccount()
    val remote = readRemote()
    checkAccount()
    val before = local()
    val plan = planAutomaticStatusSync(accountId, baseline, before, remote)
    if (plan.library != before) check(saveLocal(plan.library)) { "Could not save library" }
    var agreed = plan.baseline
    saveBaseline(agreed)

    var uploaded = 0
    val conflicts = plan.conflicts.toMutableSet()
    val deferred = linkedSetOf<String>()
    for (candidate in plan.uploads) {
        checkAccount()
        val id = candidate.local.anime.id
        if (local().entries.firstOrNull { it.anime.id == id }?.status != candidate.local.status) {
            deferred.add(id)
            continue
        }
        try {
            writeRemote(candidate)
        } catch (_: StaleStatusException) {
            checkAccount()
            conflicts.add(id)
            continue
        }
        checkAccount()
        val confirmed = readRemote()
        checkAccount()
        if (confirmed.firstOrNull { it.anime.id == id }?.status != candidate.local.status) {
            conflicts.add(id)
            continue
        }
        // Record the confirmed write, not a local edit that may have occurred in flight.
        agreed = agreed.copy(statuses = agreed.statuses + (id to candidate.local.status))
        saveBaseline(agreed)
        uploaded++
    }
    return StatusSyncResult(uploaded, conflicts.toSet(), deferred.toSet())
}
