package dev.yummyglass.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class StatusSyncExecutionTest {
    private val a = Anime("1", "One", episodes = 12)
    private val b = Anime("2", "Two")
    private val account = 42L
    private class Fixture {
        var local = LibraryState()
        var baseline: StatusBaseline? = null
        var remote = listOf<ServerLibraryEntry>()
        var active = true
        var writes = 0
        var reads = 0
        var failSave = false
        var failAfterWrite = false
        var beforeWrite: (StatusCandidate) -> Unit = {}
        var afterRead: () -> Unit = {}
        suspend fun run() = executeStatusSync(
            42, baseline,
            currentAccount = { active },
            local = { local },
            saveLocal = { next -> if (failSave) false else { local = next; true } },
            saveBaseline = { baseline = it },
            readRemote = { reads++; remote.also { afterRead() } },
            writeRemote = { candidate ->
                beforeWrite(candidate)
                if (!statusUnchanged(candidate, remote)) throw StaleStatusException()
                writes++
                remote = remote.map { if (it.anime.id == candidate.local.anime.id) it.copy(status = candidate.local.status) else it }
                if (failAfterWrite) throw IOException("Lost acknowledgement")
            }
        )
    }

    private fun fixture() = Fixture().apply {
        local = LibraryState().save(a, WatchStatus.COMPLETED).progress(a.id, 12)
        baseline = StatusBaseline(account, mapOf(a.id to WatchStatus.WATCHING))
        remote = listOf(ServerLibraryEntry(a, WatchStatus.WATCHING, false))
    }

    @Test fun uploadIsConfirmedByFreshReadAndNotRepeated() = runBlocking {
        val f = fixture()
        val result = f.run()
        assertEquals(1, result.uploaded)
        assertEquals(WatchStatus.COMPLETED, f.baseline!!.statuses[a.id])
        assertEquals(12, f.local.entries.single().watched)
        assertEquals(0, f.run().uploaded)
        assertEquals(1, f.writes)
    }

    @Test fun lostAcknowledgementDoesNotRepeatAnAlreadyAppliedWrite() = runBlocking {
        val f = fixture().apply { failAfterWrite = true }
        try { f.run(); fail("Expected connection failure") } catch (_: IOException) {}
        assertEquals(WatchStatus.WATCHING, f.baseline!!.statuses[a.id])
        assertEquals(WatchStatus.COMPLETED, f.baseline!!.pendingWrites[a.id])
        f.failAfterWrite = false
        assertEquals(0, f.run().uploaded)
        assertEquals(WatchStatus.COMPLETED, f.baseline!!.statuses[a.id])
        assertTrue(f.baseline!!.pendingWrites.isEmpty())
        assertEquals(1, f.writes)
    }

    @Test fun revertingLocalStatusWhileAcknowledgementIsLostPreservesTheNewEdit() = runBlocking {
        val f = fixture().apply {
            beforeWrite = { local = local.save(a, WatchStatus.WATCHING) }
            failAfterWrite = true
        }
        try { f.run(); fail("Expected connection failure") } catch (_: IOException) {}
        assertEquals(WatchStatus.WATCHING, f.local.entries.single().status)
        assertEquals(WatchStatus.COMPLETED, f.remote.single().status)
        f.beforeWrite = {}
        f.failAfterWrite = false
        assertEquals(1, f.run().uploaded)
        assertEquals(WatchStatus.WATCHING, f.local.entries.single().status)
        assertEquals(WatchStatus.WATCHING, f.remote.single().status)
        assertEquals(2, f.writes)
    }

    @Test fun serverChangeBeforeWriteRemainsConflict() = runBlocking {
        val f = fixture().apply {
            beforeWrite = { remote = listOf(ServerLibraryEntry(a, WatchStatus.PAUSED, false)) }
        }
        val result = f.run()
        assertEquals(setOf(a.id), result.conflicts)
        assertEquals(0, f.writes)
        assertEquals(WatchStatus.WATCHING, f.baseline!!.statuses[a.id])
        assertEquals(WatchStatus.COMPLETED, f.local.entries.single().status)
    }

    @Test fun failedLocalPersistencePreventsAllWrites() = runBlocking {
        val f = fixture().apply {
            remote = remote + ServerLibraryEntry(b, WatchStatus.PLANNED, false)
            failSave = true
        }
        try { f.run(); fail("Expected storage failure") } catch (_: IllegalStateException) {}
        assertEquals(0, f.writes)
        assertEquals(mapOf(a.id to WatchStatus.WATCHING), f.baseline!!.statuses)
        assertEquals(listOf(a.id), f.local.entries.map { it.anime.id })
    }

    @Test fun signOutDuringReadPreventsLocalAndRemoteChanges() = runBlocking {
        val f = fixture().apply { afterRead = { active = false } }
        try { f.run(); fail("Expected session invalidation") } catch (_: AccountIdentityException) {}
        assertEquals(0, f.writes)
        assertEquals(WatchStatus.WATCHING, f.baseline!!.statuses[a.id])
    }

    @Test fun newerLocalEditDuringWriteIsPreservedForNextPass() = runBlocking {
        val f = fixture().apply { beforeWrite = { local = local.save(a, WatchStatus.PAUSED) } }
        assertEquals(1, f.run().uploaded)
        assertEquals(WatchStatus.PAUSED, f.local.entries.single().status)
        assertEquals(WatchStatus.COMPLETED, f.baseline!!.statuses[a.id])
        f.beforeWrite = {}
        assertEquals(1, f.run().uploaded)
        assertEquals(WatchStatus.PAUSED, f.remote.single().status)
    }
}
