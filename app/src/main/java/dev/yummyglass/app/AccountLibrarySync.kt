package dev.yummyglass.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Read only: verify the current account and do not write statuses to the server. */
internal suspend fun readStoredLibrary(api: YummyApi, vault: SessionVault): List<ServerLibraryEntry>? {
    val current = withContext(Dispatchers.IO) { vault.load() } ?: return null
    try {
        val active = if (refreshDue(current.refreshedAt, System.currentTimeMillis())) {
            api.refresh(current).also { withContext(Dispatchers.IO) { vault.save(it) } }
        } else current
        return api.serverLibrary(active)
    } catch (e: AccountIdentityException) {
        withContext(Dispatchers.IO) { vault.clear() }
        throw e
    } catch (e: ApiFailure) {
        if (e.status == 401) withContext(Dispatchers.IO) { vault.clear() }
        throw e
    }
}
