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

    @Test fun onlyEmbeddedProvidersAreSelectable() {
        val sources = listOf(
            VideoSource(1, "A", "Aksor", "https://player.aksor.tv/fixture"),
            VideoSource(2, "B", "Other", "https://example.invalid/fixture"),
            VideoSource(3, "C", "Alloha", "//alloha.yani.tv/fixture"),
            VideoSource(4, "D", "Kodik", "http://kodikplayer.com/fixture"),
            VideoSource(5, "E", "Unknown", null)
        )
        assertEquals(listOf(1L, 3L), embeddedSources(sources).map { it.id })
    }

    @Test fun externalNavigationIsBlockedInEveryFrame() {
        listOf("intent://fixture/#Intent;scheme=fixture;end", "mailto:test@example.invalid",
            "market://details?id=example", "file:///data/local/tmp/fixture",
            "http://player.aksor.tv/fixture").forEach {
            org.junit.Assert.assertFalse(embeddedNavigationAllowed(it, true))
            org.junit.Assert.assertFalse(embeddedNavigationAllowed(it, false))
        }
        org.junit.Assert.assertTrue(embeddedNavigationAllowed("https://player.aksor.tv/fixture", true))
        org.junit.Assert.assertFalse(embeddedNavigationAllowed("https://example.invalid/", true))
        org.junit.Assert.assertTrue(embeddedNavigationAllowed("https://example.invalid/", false))
        org.junit.Assert.assertTrue(embeddedNavigationAllowed("about:blank", false))
        org.junit.Assert.assertFalse(embeddedNavigationAllowed("about:blank", true))
    }

}
