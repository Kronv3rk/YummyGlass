package dev.yummyglass.app

import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import kotlinx.serialization.json.*

private val syncAnimeId = Regex("[1-9][0-9]{0,9}")

internal fun encodeStatusBaseline(value: StatusBaseline): String {
    require(value.accountId > 0 && value.statuses.keys.all(syncAnimeId::matches))
    return buildJsonObject {
        put("version", 1)
        put("accountId", value.accountId)
        put("statuses", buildJsonObject {
            value.statuses.toSortedMap().forEach { (id, status) -> put(id, status.name) }
        })
        put("pendingWrites", buildJsonObject {
            value.pendingWrites.toSortedMap().forEach { (id, status) -> put(id, status.name) }
        })
    }.toString()
}

internal fun decodeStatusBaseline(raw: String): StatusBaseline {
    val root = Json.parseToJsonElement(raw) as? JsonObject ?: throw IllegalArgumentException("Invalid baseline")
    require((root["version"] as? JsonPrimitive)?.intOrNull == 1)
    val account = (root["accountId"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
        ?: throw IllegalArgumentException("Invalid baseline owner")
    fun statuses(key: String, optional: Boolean = false): Map<String, WatchStatus> {
        val raw = root[key] ?: if (optional) return emptyMap() else throw IllegalArgumentException("Missing statuses")
        val entries = raw as? JsonObject ?: throw IllegalArgumentException("Invalid statuses")
        return entries.mapValues { (id, value) ->
            require(syncAnimeId.matches(id))
            val status = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: throw IllegalArgumentException("Invalid status")
            WatchStatus.valueOf(status)
        }
    }
    return StatusBaseline(account, statuses("statuses"), statuses("pendingWrites", optional = true))
}

/** A single current-account snapshot; callers must serialize synchronization and sign-out. */
internal class StatusBaselineStore(file: File) {
    private val atomic = AtomicFile(file)

    @Synchronized
    fun load(accountId: Long): StatusBaseline? {
        require(accountId > 0)
        val bytes = try {
            atomic.readFully()
        } catch (_: FileNotFoundException) {
            if (atomic.baseFile.exists() || File(atomic.baseFile.path + ".bak").exists())
                throw java.io.IOException("Status baseline unavailable")
            return null
        }
        val value = decodeStatusBaseline(String(bytes, Charsets.UTF_8))
        return value.takeIf { it.accountId == accountId }
    }

    @Synchronized
    fun save(value: StatusBaseline) {
        val bytes = encodeStatusBaseline(value).toByteArray(Charsets.UTF_8)
        val output = atomic.startWrite()
        try {
            output.write(bytes)
            atomic.finishWrite(output)
        } catch (e: Exception) {
            atomic.failWrite(output)
            throw e
        }
    }

    @Synchronized
    fun clear() {
        atomic.delete()
        check(!atomic.baseFile.exists() && !File(atomic.baseFile.path + ".bak").exists())
    }
}
