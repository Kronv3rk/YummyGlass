package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class EpisodeDirectoryTest {
    @Test fun sortsNumbersNumericallyWhenIndexesAreUnrelatedToEpisodeNumbers() {
        val episodes = parseEpisodeDirectory("""{"response":[
            {"video_id":1,"number":"59","index":100}, {"video_id":2,"number":"6","index":200},
            {"video_id":3,"number":"61","index":300}, {"video_id":4,"number":"10","index":20},
            {"video_id":5,"number":"2","index":900}, {"video_id":6,"number":"1","index":500}
        ]}""")
        assertEquals(listOf("1", "2", "6", "10", "59", "61"), episodes.map { it.number })
    }
    @Test fun groupsAlternativeDubsByEpisodeAndOrdersByIndex() {
        val episodes = parseEpisodeDirectory("""{"response":[
            {"video_id":21,"number":"2","index":2,"iframe_url":"https://player.example/2","data":{"dubbing":"Studio B","player":"Provider B"}},
            {"video_id":11,"number":"1","index":1,"iframe_url":"//player.example/1","data":{"dubbing":"Studio A","player":"Provider A"}},
            {"video_id":12,"number":"1","index":1,"iframe_url":"https://player.example/1b","data":{"dubbing":"Studio B","player":"Provider B"}}
        ]}""")
        assertEquals(listOf("1", "2"), episodes.map { it.number })
        assertEquals(listOf("Studio A", "Studio B"), episodes[0].sources.map { it.dubbing })
        assertEquals("https://player.example/1", episodes[0].sources[0].embedUrl)
    }

    @Test fun viewsArePreservedWithoutInventingARating() {
        val episode = parseEpisodeDirectory("""{"response":[
            {"video_id":1,"number":"1","views":12345,"data":{"dubbing":"Studio A","player":"Aksor"}},
            {"video_id":2,"number":"1","views":0},
            {"video_id":3,"number":"1","views":-1},
            {"video_id":4,"number":"1"}
        ]}""").single()
        assertEquals(listOf(12345L, 0L, null, null), episode.sources.map { it.views })
    }

    @Test fun sourceStatusDistinguishesMissingAndUnsupportedUrls() {
        assertEquals(SourceAvailability.MISSING_URL, sourceAvailability(VideoSource(1, "A", "Other", null), true))
        assertEquals(SourceAvailability.UNSUPPORTED, sourceAvailability(VideoSource(2, "B", "Other", "https://example.invalid/video"), true))
        assertEquals(SourceAvailability.SUPPORTED, sourceAvailability(VideoSource(3, "C", "Aksor", "https://player.aksor.tv/video"), true))
        assertEquals(SourceAvailability.DISABLED, sourceAvailability(VideoSource(3, "C", "Aksor", "https://player.aksor.tv/video"), false))
    }

    @Test fun preservesSpecialEpisodeLabels() {
        val episodes = parseEpisodeDirectory("""{"response":[{"video_id":7,"number":"OVA 1","index":1.5}]}""")
        assertEquals("OVA 1", episodes.single().number)
        assertNull(episodes.single().sources.single().embedUrl)
    }

    @Test fun conflictingEpisodeNumbersForOneVideoIdAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            parseEpisodeDirectory("""{"response":[
                {"video_id":7,"number":"1"},{"video_id":7,"number":"2"}
            ]}""")
        }
    }

    @Test fun duplicateVideoIdsDoNotDuplicateChoices() {
        val episodes = parseEpisodeDirectory("""{"response":[
            {"video_id":7,"number":"1"},{"video_id":7,"number":"1"}
        ]}""")
        assertEquals(1, episodes.single().sources.size)
    }

    @Test fun rejectsUnsafeEmbedSchemesAndLocalAddresses() {
        val episodes = parseEpisodeDirectory("""{"response":[
            {"video_id":1,"number":"1","iframe_url":"javascript:alert(1)"},
            {"video_id":2,"number":"1","iframe_url":"//127.0.0.1/a"},
            {"video_id":3,"number":"1","iframe_url":"http://player.example/a"},
            {"video_id":4,"number":"1","iframe_url":"https://user@player.example/a"}
        ]}""")
        assertTrue(episodes.single().sources.all { it.embedUrl == null })
    }

    @Test fun emptyResponseIsValidButMissingResponseIsAnError() {
        assertTrue(parseEpisodeDirectory("""{"response":[]}""").isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            parseEpisodeDirectory("""{"error":"unavailable"}""")
        }
    }

    @Test fun entirelyMalformedResponseIsNotAnEmptyDirectory() {
        assertThrows(IllegalArgumentException::class.java) {
            parseEpisodeDirectory("""{"response":[{"number":"1"},{"video_id":2,"number":""},null]}""")
        }
    }

    @Test fun malformedEntriesDoNotBecomeInventedEpisodes() {
        val episodes = parseEpisodeDirectory("""{"response":[{"video_id":1},{"video_id":2,"number":""},{"number":"1"},{"video_id":3,"number":"3"}]}""")
        assertEquals(listOf("3"), episodes.map { it.number })
    }
}
