package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class PlayerControlsTest {
    @Test fun periodicCheckpointIsSavedOnlyWhenPositionChanges() {
        val gate = CheckpointSaveGate(5000, 1000)
        assertFalse(gate.shouldSave(1000, 5000))
        assertFalse(gate.shouldSave(4000, 4999))
        assertTrue(gate.shouldSave(5000, 5000))
        assertFalse(gate.shouldSave(5000, 10000))
        assertTrue(gate.shouldSave(9000, 10000))
    }

    @Test fun explicitPauseAndCloseFlushWithoutWaiting() {
        val gate = CheckpointSaveGate(5000, 1000)
        assertTrue(gate.shouldSave(2000, 20, force = true))
        assertFalse(gate.shouldSave(2000, 21, force = true))
    }

    @Test fun monotonicClockResetDoesNotSuppressFutureSaves() {
        val gate = CheckpointSaveGate(5000, 1000)
        assertTrue(gate.shouldSave(2000, 8000))
        assertTrue(gate.shouldSave(3000, 10))
        assertFalse(gate.shouldSave(4000, 100))
    }

    @Test fun speedSelectionCyclesThroughSupportedValues() {
        assertEquals(1.25f, nextPlaybackSpeed(1f))
        assertEquals(1.5f, nextPlaybackSpeed(1.25f))
        assertEquals(2f, nextPlaybackSpeed(1.5f))
        assertEquals(.75f, nextPlaybackSpeed(2f))
        assertEquals(1f, nextPlaybackSpeed(.75f))
        assertEquals(1f, nextPlaybackSpeed(Float.NaN))
    }

    @Test fun timeFormattingSupportsLongEpisodesAndUnknownDuration() {
        assertEquals("00:00", playbackTime(-1))
        assertEquals("01:05", playbackTime(65_000))
        assertEquals("1:01:05", playbackTime(3_665_000))
    }
}
