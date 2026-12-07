package dev.yummyglass.app

internal sealed interface EmbeddedLoadState {
    data object Loading : EmbeddedLoadState
    data object Ready : EmbeddedLoadState
    data class Failed(val message: String) : EmbeddedLoadState
}

internal class EmbeddedSession(initialUrl: String) {
    var url = requireNotNull(embeddedPlayerUrl(initialUrl))
        private set
    var state: EmbeddedLoadState = EmbeddedLoadState.Loading
        private set
    private var generation = 0L

    fun begin(source: String): Long {
        url = requireNotNull(embeddedPlayerUrl(source))
        state = EmbeddedLoadState.Loading
        return ++generation
    }

    fun loaded(request: Long): Boolean {
        if (request != generation || state != EmbeddedLoadState.Loading) return false
        state = EmbeddedLoadState.Ready
        return true
    }

    fun failed(request: Long, message: String): Boolean {
        if (request != generation) return false
        state = EmbeddedLoadState.Failed(message)
        return true
    }
}
