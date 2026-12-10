package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class DownloadQueuePolicyTest {
    private fun asset(id: String, allowed: Boolean = true, kind: StreamKind = StreamKind.PROGRESSIVE, quality: String = "1080p") =
        PlaybackAsset(id, id, quality, "https://cdn.example/$id.mp4", kind, allowed)

    @Test fun addOnlyMissingOrFailedApprovedDownloads() {
        val items = listOf(
            QueueItem(asset("new"), null), QueueItem(asset("failed"), QueueStage.FAILED),
            QueueItem(asset("complete"), QueueStage.COMPLETED), QueueItem(asset("queued"), QueueStage.QUEUED),
            QueueItem(asset("paused"), QueueStage.STOPPED), QueueItem(asset("restricted", false), null),
            QueueItem(asset("hls", kind = StreamKind.HLS), null)
        )
        assertEquals(listOf("new", "failed"), queueTargets(items, QueueAction.ADD).map { it.id })
    }

    @Test fun pauseAndResumeOnlyApplicableStates() {
        val items = QueueStage.entries.map { QueueItem(asset(it.name), it) }
        assertEquals(setOf("QUEUED", "DOWNLOADING"), queueTargets(items, QueueAction.PAUSE).map { it.id }.toSet())
        assertEquals(listOf("STOPPED"), queueTargets(items, QueueAction.RESUME).map { it.id })
    }

    @Test fun duplicateIdsAreDeduplicatedAndConflictsRejected() {
        val one = QueueItem(asset("a"), null)
        assertEquals(listOf(one.asset), queueTargets(listOf(one, one), QueueAction.ADD))
        assertTrue(queueTargets(listOf(one, QueueItem(asset("a", quality = "720p"), null)), QueueAction.ADD).isEmpty())
    }

    @Test fun seasonRespectsChosenProviderDubbingAndQuality() {
        val source = VideoSource(1, "Studio", "Provider", null)
        val other = VideoSource(2, "Other", "Provider", null)
        val episodes = listOf(Episode("1", 1.0, listOf(source, other)), Episode("2", 2.0, listOf(VideoSource(3, "Studio", "Provider", null))))
        val plan = planSeason(episodes, SeasonChoice("Provider", "Studio", "1080p"),
            mapOf(1L to asset("ep1"), 2L to asset("other"), 3L to asset("ep2", quality = "720p")))
        assertEquals(listOf("ep1"), plan.assets.map { it.id })
        assertEquals(listOf("2"), plan.unavailable)
    }

    @Test fun seasonDoesNotInferDownloadFromIframeOrChooseAmbiguousSource() {
        val a = VideoSource(1, "Studio", "Provider", "https://cdn.example/a.mp4")
        val b = VideoSource(2, "Studio", "Provider", "https://cdn.example/b.mp4")
        val episode = Episode("1", 1.0, listOf(a,b))
        val choice = SeasonChoice("Provider", "Studio", "1080p")
        assertEquals(listOf("1"), planSeason(listOf(episode), choice, emptyMap()).unavailable)
        assertEquals(listOf("1"), planSeason(listOf(episode), choice, mapOf(1L to asset("a"), 2L to asset("b"))).unavailable)
    }

    @Test fun seasonDoesNotReuseOneAssetForDifferentEpisodes() {
        val episodes = listOf(1L,2L).map { Episode(it.toString(), it.toDouble(), listOf(VideoSource(it, "Studio", "Provider", null))) }
        val plan = planSeason(episodes, SeasonChoice("Provider", "Studio", "1080p"), mapOf(1L to asset("same"), 2L to asset("same")))
        assertTrue(plan.assets.isEmpty())
        assertEquals(listOf("1","2"), plan.unavailable)
    }

    @Test fun confirmedBatchSkipsCompletedAndReportsReadAndDispatchErrors() = kotlinx.coroutines.runBlocking {
        val candidates = listOf(asset("completed"), asset("queued"), asset("read-error"), asset("send-error"))
        val sent = mutableListOf<String>()
        val result = dispatchQueueActions(candidates, QueueAction.PAUSE, readStage = { item ->
            when (item.id) {
                "completed" -> QueueStage.COMPLETED
                "read-error" -> throw java.io.IOException("fixture")
                else -> QueueStage.QUEUED
            }
        }, dispatch = { item ->
            if (item.id == "send-error") error("fixture")
            sent += item.id
        })
        assertEquals(listOf("queued"), sent)
        assertEquals(QueueDispatchResult(1, 1, 2), result)
    }

    @Test fun unknownStateIsNotTreatedAsMissingAndDuplicateCandidatesAreNotRepeated() = kotlinx.coroutines.runBlocking {
        val first = asset("new")
        val sent = mutableListOf<String>()
        val result = dispatchQueueActions(listOf(first, first, asset("unknown")), QueueAction.ADD,
            readStage = { if (it.id == "unknown") QueueStage.UNKNOWN else null },
            dispatch = { sent += it.id })
        assertEquals(listOf("new"), sent)
        assertEquals(QueueDispatchResult(1, 1, 0), result)
    }

    @Test fun cancelledBatchDoesNotSendRemainingCommands() {
        val sent = mutableListOf<String>()
        assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            kotlinx.coroutines.runBlocking {
                dispatchQueueActions(listOf(asset("first"), asset("second")), QueueAction.ADD,
                    readStage = { if (it.id == "first") throw kotlinx.coroutines.CancellationException("fixture") else null },
                    dispatch = { sent += it.id })
            }
        }
        assertTrue(sent.isEmpty())
    }

    @Test fun insufficientFreeSpaceRejectsNewTransfer() {
        assertFalse(hasDownloadSpace(64L * 1024 * 1024))
        assertTrue(hasDownloadSpace(512L * 1024 * 1024))
        assertFalse(hasDownloadSpace(-1))
    }
}
