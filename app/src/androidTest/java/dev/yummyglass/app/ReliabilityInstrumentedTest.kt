package dev.yummyglass.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ReliabilityInstrumentedTest {
    @Test fun publicCachePersistsAndRejectsPrivateEndpoints() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "cache-test-" + System.nanoTime())
        val key = "https://api.yani.tv/anime/42"
        val record = CacheRecord(123L, """{"response":{"anime_id":42,"title":"Test"}}""")
        try {
            DiskResponseCache(directory).put(key, record)
            val reopened = DiskResponseCache(directory)
            assertEquals(record, reopened.get(key))
            assertThrows(IllegalArgumentException::class.java) {
                reopened.put("https://api.yani.tv/profile", record)
            }
            assertEquals(1, directory.listFiles()!!.count { it.name.endsWith(".cache") })
        } finally { directory.deleteRecursively() }
    }

    @Test fun cacheEvictsOldRecordsAndPreservesNewest() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "cache-test-" + System.nanoTime())
        val cache = DiskResponseCache(directory)
        try {
            val raw = "x".repeat(4 * 1024 * 1024)
            for (id in 1..5) {
                cache.put("https://api.yani.tv/anime/$id", CacheRecord(id.toLong(), raw))
                Thread.sleep(25)
            }
            val files = directory.listFiles()!!.filter { it.name.endsWith(".cache") }
            assertTrue(files.sumOf { it.length() } <= 16L * 1024 * 1024)
            assertNull(cache.get("https://api.yani.tv/anime/1"))
            assertNotNull(cache.get("https://api.yani.tv/anime/5"))
        } finally { directory.deleteRecursively() }
    }
}
