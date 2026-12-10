package dev.yummyglass.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class PosterDiskCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val a = "https://static.yani.tv/a.jpg"
    private val b = "https://static.yani.tv/b.jpg"
    private val c = "https://static.yani.tv/c.jpg"
    private fun cache() = PosterDiskCache(folder.root, 8, 2, 4, 1000)

    @Test fun survivesNewInstance() {
        val data = byteArrayOf(1,2,3,4)
        assertNull(cache().get(a, 1000))
        cache().put(a, data, 1000)
        assertArrayEquals(data, cache().get(a, 1001))
    }

    @Test fun evictsOldestWhenLimitExceeded() {
        val cache = cache()
        cache.put(a, byteArrayOf(1,2,3,4), 1000)
        cache.put(b, byteArrayOf(1,2,3,4), 1100)
        cache.put(c, byteArrayOf(1,2,3,4), 1200)
        assertNull(cache.get(a, 1200))
        assertNotNull(cache.get(b, 1200))
        assertNotNull(cache.get(c, 1200))
    }

    @Test fun rejectsExpiredOrFutureData() {
        val cache = cache()
        cache.put(a, byteArrayOf(1), 1000)
        assertNull(cache.get(a, 2001))
        cache.put(a, byteArrayOf(1), 3000)
        assertNull(cache.get(a, 2999))
    }

    @Test fun rejectsOversizeAndPrivateUrls() {
        val cache = cache()
        cache.put(a, byteArrayOf(1,2,3,4,5), 1000)
        assertNull(cache.get(a, 1001))
        assertFalse(posterDiskEligible("https://static.yani.tv/a.jpg?token=example"))
        assertFalse(posterDiskEligible("https://localhost/a.jpg"))
        assertFalse(posterDiskEligible("http://static.yani.tv/a.jpg"))
        assertTrue(posterDiskEligible(a))
    }

    @Test fun invalidatedImageIsRemoved() {
        val cache = cache()
        cache.put(a, byteArrayOf(1), 1000)
        cache.remove(a)
        assertNull(cache.get(a, 1001))
    }
}
