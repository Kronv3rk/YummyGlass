package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class AutomaticStatusSyncTest {
    private val a = Anime("1", "One", episodes = 12)
    private val b = Anime("2", "Two")
    private val owner = 42L
    private fun baseline(vararg pairs: Pair<String, WatchStatus>) = StatusBaseline(owner, mapOf(*pairs))
    private fun server(anime: Anime, status: WatchStatus?) = ServerLibraryEntry(anime, status, false)

    @Test fun firstSyncImportsRemoteOnlyButNeverUploadsUnassociatedLocalRecords() {
        val local = LibraryState().save(a, WatchStatus.WATCHING).progress(a.id, 4)
        val result = planAutomaticStatusSync(owner, null, local, listOf(server(b, WatchStatus.PLANNED)))
        assertEquals(WatchStatus.WATCHING, result.library.entries.first { it.anime.id == a.id }.status)
        assertEquals(4, result.library.entries.first { it.anime.id == a.id }.watched)
        assertEquals(WatchStatus.PLANNED, result.library.entries.first { it.anime.id == b.id }.status)
        assertTrue(result.uploads.isEmpty())
        assertEquals(setOf(a.id), result.conflicts)
        assertEquals(mapOf(b.id to WatchStatus.PLANNED), result.baseline.statuses)
    }

    @Test fun localChangeUploadsOnlyWhenServerStillMatchesAgreedStatus() {
        val local = LibraryState().save(a, WatchStatus.COMPLETED).progress(a.id, 12)
        val result = planAutomaticStatusSync(owner, baseline(a.id to WatchStatus.WATCHING), local,
            listOf(server(a, WatchStatus.WATCHING)))
        assertEquals(listOf(StatusCandidate(local.entries.single(), WatchStatus.WATCHING)), result.uploads)
        assertTrue(result.conflicts.isEmpty())
        assertEquals(WatchStatus.WATCHING, result.baseline.statuses[a.id])
    }

    @Test fun serverChangeIsImportedWithoutResettingLocalProgressOrRecentTitles() {
        val local = LibraryState().save(a, WatchStatus.WATCHING).progress(a.id, 4).opened(b)
        val result = planAutomaticStatusSync(owner, baseline(a.id to WatchStatus.WATCHING), local,
            listOf(server(a, WatchStatus.PAUSED)))
        assertEquals(local.entries.single().copy(status = WatchStatus.PAUSED), result.library.entries.single())
        assertEquals(local.recent, result.library.recent)
        assertEquals(WatchStatus.PAUSED, result.baseline.statuses[a.id])
        assertTrue(result.uploads.isEmpty())
    }

    @Test fun simultaneousDifferentChangesRemainConflictsAcrossRetries() {
        val local = LibraryState().save(a, WatchStatus.COMPLETED)
        val before = baseline(a.id to WatchStatus.WATCHING)
        val remote = listOf(server(a, WatchStatus.PAUSED))
        val first = planAutomaticStatusSync(owner, before, local, remote)
        assertEquals(local, first.library)
        assertEquals(setOf(a.id), first.conflicts)
        assertTrue(first.uploads.isEmpty())
        assertEquals(before, first.baseline)
        assertEquals(first, planAutomaticStatusSync(owner, first.baseline, first.library, remote))
    }

    @Test fun sameChangeOnBothSidesNeedsNoWrite() {
        val local = LibraryState().save(a, WatchStatus.COMPLETED)
        val result = planAutomaticStatusSync(owner, baseline(a.id to WatchStatus.WATCHING), local,
            listOf(server(a, WatchStatus.COMPLETED)))
        assertEquals(WatchStatus.COMPLETED, result.baseline.statuses[a.id])
        assertTrue(result.uploads.isEmpty())
        assertTrue(result.conflicts.isEmpty())
    }

    @Test fun removalsAndUnknownStatusNeverTriggerWritesOrRestoreDeletedEntries() {
        val before = baseline(a.id to WatchStatus.WATCHING, b.id to WatchStatus.PLANNED)
        val local = LibraryState().save(b, WatchStatus.PLANNED)
        val result = planAutomaticStatusSync(owner, before, local, listOf(server(a, WatchStatus.WATCHING), server(b, null)))
        assertEquals(local, result.library)
        assertTrue(result.uploads.isEmpty())
        assertEquals(setOf(a.id, b.id), result.conflicts)
        assertEquals(before, result.baseline)
        val missing = planAutomaticStatusSync(owner, before, local, emptyList())
        assertEquals(local, missing.library)
        assertTrue(missing.uploads.isEmpty())
        assertEquals(setOf(b.id), missing.conflicts)
        assertEquals(mapOf(b.id to WatchStatus.PLANNED), missing.baseline.statuses)
    }

    @Test fun baselineOfAnotherAccountCannotAuthorizeWrites() {
        val local = LibraryState().save(a, WatchStatus.COMPLETED)
        assertThrows(IllegalArgumentException::class.java) {
            planAutomaticStatusSync(43, baseline(a.id to WatchStatus.WATCHING), local, listOf(server(a, WatchStatus.WATCHING)))
        }
    }

    @Test fun conflictingRemoteDuplicatesAreRejected() {
        val local = LibraryState().save(a, WatchStatus.WATCHING)
        assertThrows(IllegalArgumentException::class.java) {
            planAutomaticStatusSync(owner, null, local,
                listOf(server(a, WatchStatus.WATCHING), server(a, WatchStatus.PAUSED)))
        }
    }
}
