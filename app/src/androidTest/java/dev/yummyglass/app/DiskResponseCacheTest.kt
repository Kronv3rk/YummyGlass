package dev.yummyglass.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DiskResponseCacheTest {
    @Test fun publicResponsesPersistWithoutCachingAccountData() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "cache_test_" + System.nanoTime())
        val key = "https://api.yani.tv/anime/42"
        val record = CacheRecord(123L, """{"response":{"anime_id":42,"title":"Test"}}""")
        try {
            DiskResponseCache(directory).put(key, record)
            assertEquals(record, DiskResponseCache(directory).get(key))
            assertNull(DiskResponseCache(directory).get("https://api.yani.tv/anime/43"))
            assertThrows(IllegalArgumentException::class.java) {
                DiskResponseCache(directory).put("https://api.yani.tv/profile", record)
            }
        } finally { directory.deleteRecursively() }
    }

    @Test fun diskCacheHasBoundedSizeAndEntryCount() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "cache_test_" + System.nanoTime())
        try {
            val storage = DiskResponseCache(directory)
            repeat(80) { i ->
                storage.put("https://api.yani.tv/anime/${i+1}", CacheRecord(123L, "a".repeat(1024)))
            }
            assertTrue(directory.listFiles()!!.size <= 64)
            assertTrue(directory.listFiles()!!.sumOf { it.length() } <= 16L * 1024 * 1024)
        } finally { directory.deleteRecursively() }
    }
}
