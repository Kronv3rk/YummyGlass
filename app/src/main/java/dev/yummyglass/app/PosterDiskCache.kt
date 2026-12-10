package dev.yummyglass.app

import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal fun posterDiskEligible(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    return uri.scheme == "https" && uri.host == "static.yani.tv" &&
        uri.userInfo == null && uri.port in listOf(-1, 443) && uri.rawQuery == null && uri.fragment == null
}

internal class PosterDiskCache(
    private val directory: File,
    private val maxBytes: Long = 64L * 1024 * 1024,
    private val maxFiles: Int = 128,
    private val maxEntryBytes: Int = 6 * 1024 * 1024,
    private val maxAgeMs: Long = 7L * 24 * 3600 * 1000
) {
    init { require(maxBytes > 0 && maxFiles > 0 && maxEntryBytes > 0 && maxAgeMs > 0) }

    private fun file(url: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        return File(directory, "$hash.poster")
    }

    @Synchronized
    fun get(url: String, now: Long = System.currentTimeMillis()): ByteArray? {
        if (!posterDiskEligible(url)) return null
        val file = file(url)
        if (!file.isFile) return null
        val age = now - file.lastModified()
        if (age !in 0..maxAgeMs || file.length() !in 1..maxEntryBytes.toLong()) {
            file.delete()
            return null
        }
        return file.inputStream().use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > maxEntryBytes) return null
                output.write(buffer, 0, count)
            }
            output.toByteArray().takeIf { it.isNotEmpty() }
        }
    }

    @Synchronized
    fun remove(url: String) {
        if (posterDiskEligible(url)) file(url).delete()
    }

    @Synchronized
    fun put(url: String, bytes: ByteArray, now: Long = System.currentTimeMillis()) {
        if (!posterDiskEligible(url) || bytes.size !in 1..maxEntryBytes || bytes.size > maxBytes) return
        check(directory.isDirectory || directory.mkdirs())
        val target = file(url)
        val temp = File.createTempFile("poster-", ".tmp", directory)
        try {
            temp.writeBytes(bytes)
            check(temp.setLastModified(now))
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
        val files = directory.listFiles { item -> item.isFile && item.name.endsWith(".poster") }
            .orEmpty().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        var count = files.size
        for (old in files) {
            if (total <= maxBytes && count <= maxFiles) break
            val length = old.length()
            if (old.delete()) { total -= length; count-- }
        }
    }
}
