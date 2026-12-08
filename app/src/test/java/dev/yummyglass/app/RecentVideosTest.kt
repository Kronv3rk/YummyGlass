package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class RecentVideosTest {
    @Test fun preservesFeedOrderAndSeparateDubbingsForSameAnime() {
        val videos = parseRecentVideos("""{"response":{"new_videos":[
            {"video_id":12,"anime_id":5,"title":"First","ep_title":"18","dub_title":"Studio A","player_title":"Kodik","date":100},
            {"video_id":11,"anime_id":5,"title":"First","ep_title":"18","dub_title":"Studio B","date":90},
            {"video_id":10,"anime_id":6,"title":"Second","ep_title":"1","date":80}
        ]}}""")
        assertEquals(listOf(12L, 11L, 10L), videos.map { it.id })
        assertEquals(listOf("5", "5", "6"), videos.map { it.anime.id })
        assertEquals("18", videos.first().episode)
        assertEquals("Studio A", videos.first().dubbing)
    }

    @Test fun conflictingAnimeIdsForOneVideoIdAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            parseRecentVideos("""{"response":{"new_videos":[
                {"video_id":7,"anime_id":5,"title":"First"},
                {"video_id":7,"anime_id":6,"title":"Second"}
            ]}}""")
        }
    }

    @Test fun missingFeedIsAnErrorRatherThanAnEmptyList() {
        assertThrows(IllegalArgumentException::class.java) { parseRecentVideos("""{"response":{}}""") }
    }

    @Test fun malformedItemDoesNotHideValidRecentVideos() {
        val videos = parseRecentVideos("""{"response":{"new_videos":[
            {"video_id":3,"anime_id":5,"title":"First","date":9223372036854775807},
            {"video_id":0,"anime_id":6,"title":"Broken"},
            null,
            {"video_id":2,"anime_id":7,"title":"Second","date":100},
            {"video_id":2,"anime_id":7,"title":"Duplicate"}
        ]}}""")
        assertEquals(listOf(3L, 2L), videos.map { it.id })
        assertNull(videos.first().date)
        assertEquals(100L, videos.last().date)
    }

    @Test fun aNonEmptyButEntirelyInvalidFeedIsAnError() {
        assertThrows(IllegalArgumentException::class.java) {
            parseRecentVideos("""{"response":{"new_videos":[{"video_id":0},null]}}""")
        }
        assertTrue(parseRecentVideos("""{"response":{"new_videos":[]}}""").isEmpty())
    }

}
