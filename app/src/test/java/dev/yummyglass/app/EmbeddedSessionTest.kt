package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class EmbeddedSessionTest {
    private val first = "https://player.aksor.tv/fixture/1"
    private val second = "https://alloha.yani.tv/fixture/1"

    @Test fun delayedCallbacksFromOldSourceDoNotChangeNewState() {
        val session = EmbeddedSession(first)
        val old = session.begin(first)
        val current = session.begin(second)
        assertFalse(session.loaded(old))
        assertFalse(session.failed(old, "HTTP 500"))
        assertEquals(EmbeddedLoadState.Loading, session.state)
        assertTrue(session.loaded(current))
        assertEquals(EmbeddedLoadState.Ready, session.state)
        assertEquals(second, session.url)
    }

    @Test fun finishAfterErrorDoesNotEraseError() {
        val session = EmbeddedSession(first)
        val request = session.begin(first)
        assertTrue(session.failed(request, "HTTP 500"))
        assertFalse(session.loaded(request))
        assertEquals(EmbeddedLoadState.Failed("HTTP 500"), session.state)
    }

    @Test fun retryRetainsSourceButRejectsOldCallbacks() {
        val session = EmbeddedSession(first)
        val old = session.begin(second)
        assertTrue(session.failed(old, "Недоступен"))
        val retry = session.begin(session.url)
        assertNotEquals(old, retry)
        assertEquals(second, session.url)
        assertFalse(session.failed(old, "Старая ошибка"))
        assertTrue(session.loaded(retry))
        assertEquals(EmbeddedLoadState.Ready, session.state)
    }

    @Test fun invalidSourceDoesNotInvalidateCurrentLoad() {
        val session = EmbeddedSession(first)
        val request = session.begin(first)
        assertThrows(IllegalArgumentException::class.java) { session.begin("https://example.com/") }
        assertEquals(first, session.url)
        assertTrue(session.loaded(request))
    }
}
