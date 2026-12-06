package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class PosterUrlTest {
    @Test fun protocolRelativeCdnPosterUsesHttps() {
        assertEquals("https://static.yani.tv/posters/full/1636669570.jpg", safePosterUrl("//static.yani.tv/posters/full/1636669570.jpg"))
    }
    @Test fun protocolRelativeLocalAddressIsRejected() {
        assertNull(safePosterUrl("//127.0.0.1/poster.jpg"))
    }
    @Test fun httpsPosterIsAccepted() {
        assertEquals("https://cdn.example.org/poster.webp", safePosterUrl("https://cdn.example.org/poster.webp"))
    }
    @Test fun plainHttpIsRejected() {
        assertNull(safePosterUrl("http://cdn.example.org/poster.jpg"))
    }
    @Test fun userInfoIsRejected() {
        assertNull(safePosterUrl("https://user:pass@cdn.example.org/poster.jpg"))
    }
    @Test fun localAndNonHttpUrlsAreRejected() {
        for (url in listOf("https://localhost/a", "https://127.0.0.1/a", "file:///a", "/poster.jpg", "https://[::1]/a", "https://10.0.0.2/a")) {
            assertNull(url, safePosterUrl(url))
        }
    }
}
