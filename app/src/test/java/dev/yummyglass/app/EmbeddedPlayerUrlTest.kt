package dev.yummyglass.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmbeddedPlayerUrlTest {
    @Test fun acceptsOnlyKnownHttpsEmbedHosts() {
        assertEquals("https://kodikplayer.com/serial/123", embeddedPlayerUrl("//kodikplayer.com/serial/123"))
        assertEquals("https://alloha.yani.tv/?episode=1", embeddedPlayerUrl("https://alloha.yani.tv/?episode=1"))
        assertEquals("https://player.aksor.tv/video/1", embeddedPlayerUrl("https://player.aksor.tv/video/1"))
        listOf("http://kodikplayer.com/serial/123", "https://kodikplayer.com.evil.example/",
            "https://kodikplayer.com@evil.example/", "https://localhost/", "file:///data/local/tmp/test",
            "https://kodikplayer.com:444/", "https://example.com/").forEach { assertNull(embeddedPlayerUrl(it)) }
    }
}
