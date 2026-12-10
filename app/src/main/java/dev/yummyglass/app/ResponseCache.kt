package dev.yummyglass.app

import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException

internal data class CacheRecord(val savedAt: Long, val raw: String)
internal data class CachePolicy(val freshMs: Long, val maxAgeMs: Long) {
    init { require(freshMs >= 0 && maxAgeMs >= freshMs) }
}
internal data class CachedValue<T>(val value: T, val fromCache: Boolean, val stale: Boolean)
internal interface ResponseCache {
    fun get(key: String): CacheRecord?
    fun put(key: String, record: CacheRecord)
}

internal class MemoryResponseCache : ResponseCache {
    private val entries = mutableMapOf<String, CacheRecord>()
    override fun get(key: String) = entries[key]
    override fun put(key: String, record: CacheRecord) { entries[key] = record }
}

internal fun publicCacheEligible(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    if (uri.scheme != "https" || uri.host != "api.yani.tv" || uri.userInfo != null ||
        uri.port != -1 || uri.fragment != null) return false
    return when {
        uri.path == "/anime" -> uri.rawQuery.orEmpty().split('&').all {
            it.isEmpty() || it.substringBefore('=') in setOf("limit","offset","from_year","to_year","status","sort","sort_forward")
        }
        uri.rawQuery != null -> false
        uri.path == "/anime/schedule" -> true
        else -> uri.path.matches(Regex("/anime/[1-9][0-9]{0,9}"))
    }
}

internal fun isTemporaryReadFailure(error: Exception): Boolean =
    (error is IOException && error !is javax.net.ssl.SSLException && error !is java.net.ProtocolException) ||
        (error is ApiFailure && (error.status in listOf(408, 420, 429) || error.status in 500..599))

internal fun <T> readCached(
    cache: ResponseCache, key: String, policy: CachePolicy, now: Long, force: Boolean,
    parse: (String) -> T, fetch: () -> String
): CachedValue<T> {
    val record = runCatching { cache.get(key) }.getOrNull()
    val age = record?.let { now - it.savedAt }
    val cached = if (record != null && age != null && age in 0..policy.maxAgeMs)
        runCatching { parse(record.raw) }.getOrNull() else null
    if (!force && cached != null && age != null && age <= policy.freshMs)
        return CachedValue(cached, true, false)
    val raw = try { fetch() }
    catch (e: CancellationException) { throw e }
    catch (e: Exception) {
        if (cached != null && isTemporaryReadFailure(e)) return CachedValue(cached, true, true)
        throw e
    }
    val value = parse(raw)
    runCatching { cache.put(key, CacheRecord(now, raw)) }
    return CachedValue(value, false, false)
}

internal class DiskResponseCache(private val directory: File) : ResponseCache {
    companion object {
        private const val MAX_ENTRY = 4 * 1024 * 1024 + 8
        private const val MAX_TOTAL = 16L * 1024 * 1024
        private const val MAX_FILES = 64
    }
    private fun file(key: String): File {
        val name = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        return File(directory, "$name.cache")
    }
    private fun cacheFiles(): List<File> =
        directory.listFiles { item -> item.isFile && item.name.endsWith(".cache") }.orEmpty().toList()

    private fun savedAt(file: File): Long =
        runCatching { java.io.DataInputStream(file.inputStream()).use { it.readLong() } }.getOrDefault(Long.MIN_VALUE)

    private fun markRecent(file: File) {
        // Older Android file systems can report modification times only to the nearest second.
        val latest = cacheFiles().filter { it != file }.maxOfOrNull { it.lastModified() } ?: 0L
        val next = if (latest <= Long.MAX_VALUE - 1000) latest + 1000 else latest
        file.setLastModified(maxOf(System.currentTimeMillis(), next))
    }

    @Synchronized
    override fun get(key: String): CacheRecord? {
        require(publicCacheEligible(key))
        val f = file(key)
        if (!f.exists() || f.length() !in 8L..MAX_ENTRY.toLong()) return null
        val bytes = AtomicFile(f).readFully()
        if (bytes.size !in 8..MAX_ENTRY) return null
        val savedAt = ByteBuffer.wrap(bytes, 0, 8).long
        markRecent(f)
        return CacheRecord(savedAt, String(bytes, 8, bytes.size - 8, Charsets.UTF_8))
    }
    @Synchronized
    override fun put(key: String, record: CacheRecord) {
        require(publicCacheEligible(key))
        val raw = record.raw.toByteArray(Charsets.UTF_8)
        if (raw.size > MAX_ENTRY - 8) return
        check(directory.exists() || directory.mkdirs())
        val f = file(key)
        val atomic = AtomicFile(f)
        val out = atomic.startWrite()
        try {
            out.write(ByteBuffer.allocate(8).putLong(record.savedAt).array())
            out.write(raw)
            atomic.finishWrite(out)
        } catch (e: Exception) {
            atomic.failWrite(out)
            throw e
        }
        markRecent(f)
        val files = cacheFiles().sortedWith(
            compareBy<File> { it == f }.thenBy { it.lastModified() }.thenBy { savedAt(it) }.thenBy { it.name }
        )
        var bytes = files.sumOf { it.length() }
        var count = files.size
        for (old in files) {
            if (bytes <= MAX_TOTAL && count <= MAX_FILES) break
            val length = old.length()
            if (old.delete()) { bytes -= length; count-- }
        }
    }
}
