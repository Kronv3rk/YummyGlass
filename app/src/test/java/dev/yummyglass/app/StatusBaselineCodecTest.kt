package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test

class StatusBaselineCodecTest {
    @Test fun roundTripPreservesOwnerAndAgreedStatuses() {
        val baseline = StatusBaseline(42, mapOf("1" to WatchStatus.WATCHING, "2" to WatchStatus.PAUSED),
            mapOf("1" to WatchStatus.COMPLETED))
        assertEquals(baseline, decodeStatusBaseline(encodeStatusBaseline(baseline)))
        assertEquals(StatusBaseline(42, emptyMap()), decodeStatusBaseline(encodeStatusBaseline(StatusBaseline(42, emptyMap()))))
    }

    @Test fun invalidBaselineCannotBeInterpretedAsFirstSync() {
        for (raw in listOf(
            """{}""",
            """{"version":2,"accountId":42,"statuses":{}}""",
            """{"version":1,"accountId":0,"statuses":{}}""",
            """{"version":1,"accountId":42,"statuses":{"1":"unknown"}}""",
            """{"version":1,"accountId":42,"statuses":{"bad":"WATCHING"}}""",
            """{"version":1,"accountId":42,"statuses":{"1":null}}""",
            """{"version":1,"accountId":42,"statuses":{},"pendingWrites":{"1":"COMPLETED"}}""",
            """{"version":1,"accountId":42,"statuses":{"1":"WATCHING"},"pendingWrites":{"1":"WATCHING"}}"""
        )) {
            assertThrows("Invalid snapshot accepted: $raw", IllegalArgumentException::class.java) {
                decodeStatusBaseline(raw)
            }
        }
    }

    @Test fun invalidOwnerAndAnimeIdCannotBeSaved() {
        assertThrows(IllegalArgumentException::class.java) {
            encodeStatusBaseline(StatusBaseline(0, emptyMap()))
        }
        assertThrows(IllegalArgumentException::class.java) {
            encodeStatusBaseline(StatusBaseline(42, mapOf("bad" to WatchStatus.WATCHING)))
        }
    }
}
