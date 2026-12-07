package dev.yummyglass.app

internal class PlaybackCheckpoint(initialPositionMs: Long) {
    var positionMs = initialPositionMs.coerceAtLeast(0L)
        private set

    fun capture(currentPositionMs: Long, durationMs: Long, ready: Boolean, ended: Boolean) {
        if (ended) {
            positionMs = 0L
        } else if (ready && currentPositionMs >= 0) {
            positionMs = resumePosition(currentPositionMs, durationMs)
        }
    }
}
