package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class StatusSyncTest {
    private val a = Anime("1", "One", episodes = 12)
    private val b = Anime("2", "Two")
    private val c = Anime("3", "Three")

    @Test fun listIdsFollowOfficialContract() {
        assertEquals(0, statusListId(WatchStatus.WATCHING))
        assertEquals(1, statusListId(WatchStatus.PLANNED))
        assertEquals(2, statusListId(WatchStatus.COMPLETED))
        assertEquals(3, statusListId(WatchStatus.DROPPED))
        assertEquals(5, statusListId(WatchStatus.PAUSED))
        assertEquals("""{"list":2}""", statusUpdateBody(WatchStatus.COMPLETED))
    }

    @Test fun candidatesExcludeAgreedAndUnknownServerStatus() {
        val local = LibraryState().save(a, WatchStatus.WATCHING).save(b, WatchStatus.PLANNED).save(c, WatchStatus.PAUSED)
        val remote = listOf(ServerLibraryEntry(a, WatchStatus.COMPLETED, false), ServerLibraryEntry(c, null, true))
        val candidates = statusCandidates(local, remote)
        assertEquals(setOf("1", "2"), candidates.map { it.local.anime.id }.toSet())
        assertEquals(WatchStatus.COMPLETED, candidates.first { it.local.anime.id == "1" }.server)
        assertNull(candidates.first { it.local.anime.id == "2" }.server)
        assertTrue(statusCandidates(local, listOf(ServerLibraryEntry(a, WatchStatus.WATCHING, false))).none { it.local.anime.id == "1" })
    }

    @Test fun staleServerSnapshotBlocksUpdate() {
        val candidate = StatusCandidate(LibraryEntry(a, WatchStatus.WATCHING), WatchStatus.COMPLETED)
        assertTrue(statusUnchanged(candidate, listOf(ServerLibraryEntry(a, WatchStatus.COMPLETED, false))))
        assertFalse(statusUnchanged(candidate, listOf(ServerLibraryEntry(a, WatchStatus.PAUSED, false))))
        assertFalse(statusUnchanged(candidate, emptyList()))
        val absent = candidate.copy(server = null)
        assertTrue(statusUnchanged(absent, emptyList()))
        assertFalse(statusUnchanged(absent, listOf(ServerLibraryEntry(a, null, true))))
    }

    @Test fun acknowledgedStatusMustMatchRequest() {
        assertTrue(parseStatusUpdate("""{"response":{"success":true,"list":{"id":2}}}""", WatchStatus.COMPLETED))
        assertFalse(parseStatusUpdate("""{"response":{"success":true,"list":{"id":0}}}""", WatchStatus.COMPLETED))
        assertFalse(parseStatusUpdate("""{"response":{"success":false,"list":{"id":2}}}""", WatchStatus.COMPLETED))
    }

    @Test fun acceptingServerStatusPreservesLocalProgress() {
        val local = LibraryState().save(a, WatchStatus.WATCHING).progress(a.id, 5)
        val candidate = StatusCandidate(local.entries.single(), WatchStatus.COMPLETED)
        val result = acceptServerStatus(local, candidate)
        assertEquals(5, result.entries.single().watched)
        assertEquals(WatchStatus.COMPLETED, result.entries.single().status)
    }
}
