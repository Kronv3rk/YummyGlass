package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class EmbeddedContinuationTest {
    private fun source(id: Long, number: Int, studio: String? = "Studio", provider: String? = "Aksor") =
        VideoSource(id, studio, provider, "https://player.aksor.tv/fixture/$number/$id")
    private fun ep(number: String, vararg sources: VideoSource) = Episode(number, number.toDoubleOrNull(), sources.toList())
    private val first = source(10, 1)
    private val second = source(21, 2)

    @Test fun keepsProviderAndDubbingEvenWhenAlternativeComesFirst() {
        val episodes = listOf(ep("1", first), ep("2", source(20, 2, "Other"), second))
        assertEquals(EmbeddedEpisodeChoice(episodes[1], second), nextEmbeddedEpisode(episodes, "1", first.embedUrl.orEmpty()))
    }

    @Test fun doesNotSkipImmediateEpisodeWithoutExactMatch() {
        val episodes = listOf(ep("1", first), ep("2", source(20, 2, "Other")), ep("3", source(30, 3)))
        assertNull(nextEmbeddedEpisode(episodes, "1", first.embedUrl.orEmpty()))
    }

    @Test fun doesNotGuessFromMissingMetadataOrAmbiguousCurrentSource() {
        val unknown = first.copy(dubbing = null)
        assertNull(nextEmbeddedEpisode(listOf(ep("1", unknown), ep("2", second)), "1", unknown.embedUrl.orEmpty()))
        assertNull(nextEmbeddedEpisode(listOf(ep("1", first, first.copy(id = 11, dubbing = "Other")), ep("2", second)), "1", first.embedUrl.orEmpty()))
    }

    @Test fun rejectsAmbiguousOrRepeatedTargetAndInvalidUrl() {
        assertNull(nextEmbeddedEpisode(listOf(ep("1", first), ep("2", second, source(22, 2))), "1", first.embedUrl.orEmpty()))
        assertNull(nextEmbeddedEpisode(listOf(ep("1", first), ep("2", second.copy(embedUrl = first.embedUrl))), "1", first.embedUrl.orEmpty()))
        assertNull(nextEmbeddedEpisode(listOf(ep("1", first), ep("2", second.copy(embedUrl = "https://example.invalid/fixture"))), "1", first.embedUrl.orEmpty()))
    }

    @Test fun stopsAtLastEpisodeAndRejectsUnknownOrDuplicateEpisode() {
        val episodes = listOf(ep("1", first), ep("2", second))
        assertNull(nextEmbeddedEpisode(episodes, "2", second.embedUrl.orEmpty()))
        assertNull(nextEmbeddedEpisode(episodes, "1", second.embedUrl.orEmpty()))
        assertNull(nextEmbeddedEpisode(episodes + ep("2", source(30, 3)), "1", first.embedUrl.orEmpty()))
    }
}
