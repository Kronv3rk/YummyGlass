package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class PlaybackCheckpointTest {
    @Test fun failedPreparationPreservesStoredPosition() {
        val checkpoint = PlaybackCheckpoint(15_000)
        checkpoint.capture(0, -9223372036854775807L, false, false)
        assertEquals(15_000L, checkpoint.positionMs)
    }

    @Test fun readyPlaybackUpdatesPositionAndBufferingDoesNotResetIt() {
        val checkpoint = PlaybackCheckpoint(15_000)
        checkpoint.capture(20_000, 30_000, true, false)
        assertEquals(20_000L, checkpoint.positionMs)
        checkpoint.capture(0, 0, false, false)
        assertEquals(20_000L, checkpoint.positionMs)
    }

    @Test fun nearEndResetsPosition() {
        val checkpoint = PlaybackCheckpoint(20_000)
        checkpoint.capture(29_500, 30_000, true, false)
        assertEquals(0L, checkpoint.positionMs)
    }

    @Test fun explicitSeekToBeginningIsSaved() {
        val checkpoint = PlaybackCheckpoint(15_000)
        checkpoint.capture(0, 30_000, true, false)
        assertEquals(0L, checkpoint.positionMs)
    }

    @Test fun endedPlaybackResetsPosition() {
        val checkpoint = PlaybackCheckpoint(20_000)
        checkpoint.capture(30_000, 30_000, false, true)
        assertEquals(0L, checkpoint.positionMs)
    }

    @Test fun invalidPositionDoesNotOverwriteCheckpoint() {
        val checkpoint = PlaybackCheckpoint(15_000)
        checkpoint.capture(-1, 30_000, true, false)
        assertEquals(15_000L, checkpoint.positionMs)
    }
}
