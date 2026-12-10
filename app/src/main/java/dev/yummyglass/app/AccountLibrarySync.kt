package dev.yummyglass.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val accountOperations = Mutex()

internal suspend fun <T> withAccountOperation(action: suspend () -> T): T =
    accountOperations.withLock { action() }

/** Call only inside withAccountOperation. */
internal suspend fun clearAccountSession(vault: SessionVault, baseline: StatusBaselineStore?) {
    withContext(Dispatchers.IO) {
        try { baseline?.clear() } finally { vault.clear() }
    }
}

private suspend fun activeSession(api: YummyApi, vault: SessionVault, current: AccountSession): AccountSession =
    if (refreshDue(current.refreshedAt, System.currentTimeMillis())) {
        api.refresh(current).also { withContext(Dispatchers.IO) { vault.save(it) } }
    } else current

internal suspend fun readStoredLibrary(api: YummyApi, vault: SessionVault): List<ServerLibraryEntry>? =
    withAccountOperation {
        val current = withContext(Dispatchers.IO) { vault.load() } ?: return@withAccountOperation null
        try {
            api.serverLibrary(activeSession(api, vault, current))
        } catch (e: AccountIdentityException) {
            clearAccountSession(vault, null)
            throw e
        } catch (e: ApiFailure) {
            if (e.status == 401) clearAccountSession(vault, null)
            throw e
        }
    }

internal suspend fun syncStoredStatuses(
    api: YummyApi,
    vault: SessionVault,
    baseline: StatusBaselineStore,
    local: () -> LibraryState,
    saveLocal: (LibraryState) -> Boolean
): StatusSyncResult? = withAccountOperation {
    val current = withContext(Dispatchers.IO) { vault.load() } ?: return@withAccountOperation null
    try {
        val active = activeSession(api, vault, current)
        val snapshot = withContext(Dispatchers.IO) { baseline.load(active.profile.id) }
        executeStatusSync(
            active.profile.id, snapshot,
            // Session mutations use the same lock; the API verifies the remote profile for each operation.
            currentAccount = { true },
            local = local,
            saveLocal = saveLocal,
            saveBaseline = baseline::save,
            readRemote = { api.serverLibrary(active) },
            writeRemote = { api.updateStatus(active, it) }
        )
    } catch (e: AccountIdentityException) {
        clearAccountSession(vault, baseline)
        throw e
    } catch (e: ApiFailure) {
        if (e.status == 401) clearAccountSession(vault, baseline)
        throw e
    }
}
