package dev.yummyglass.app

import java.util.Locale

internal class CheckpointSaveGate(private val intervalMs: Long, initialPositionMs: Long) {
    private var lastPosition = initialPositionMs.coerceAtLeast(0)
    private var lastTime = 0L

    init { require(intervalMs > 0) }

    fun shouldSave(positionMs: Long, nowMs: Long, force: Boolean = false): Boolean {
        if (positionMs < 0 || positionMs == lastPosition) return false
        if (!force && nowMs >= lastTime && nowMs - lastTime < intervalMs) return false
        lastPosition = positionMs
        lastTime = nowMs
        return true
    }
}

private val playbackSpeeds = listOf(.75f, 1f, 1.25f, 1.5f, 2f)

internal fun nextPlaybackSpeed(current: Float): Float {
    val index = playbackSpeeds.indexOf(current)
    return if (index < 0) 1f else playbackSpeeds[(index + 1) % playbackSpeeds.size]
}

internal fun playbackTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}
