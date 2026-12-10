package dev.yummyglass.app

import android.content.Context
import kotlinx.serialization.json.*

internal enum class WatchStatus(val label: String) {
    PLANNED("Буду смотреть"), WATCHING("Смотрю"), COMPLETED("Просмотрено"),
    PAUSED("Отложено"), DROPPED("Брошено")
}

internal data class LibraryEntry(val anime: Anime, val status: WatchStatus, val watched: Int = 0)

internal data class LibraryState(
    val entries: List<LibraryEntry> = emptyList(),
    val recent: List<Anime> = emptyList()
) {
    fun save(anime: Anime, status: WatchStatus): LibraryState {
        val old = entries.firstOrNull { it.anime.id == anime.id }
        val watched = (old?.watched ?: 0).coerceIn(0, anime.episodes ?: Int.MAX_VALUE)
        val entry = LibraryEntry(anime, status, watched)
        return copy(entries = listOf(entry) + entries.filterNot { it.anime.id == anime.id })
    }
    fun progress(id: String, watched: Int) = copy(entries = entries.map {
        if (it.anime.id == id) it.copy(watched = watched.coerceIn(0, it.anime.episodes ?: Int.MAX_VALUE)) else it
    })
    fun remove(id: String) = copy(entries = entries.filterNot { it.anime.id == id })
    fun opened(anime: Anime) = copy(recent = (listOf(anime) + recent.filterNot { it.id == anime.id }).take(50))
}

private fun Anime.asJson() = buildJsonObject {
    put("id", id); put("title", title); put("genre", genre)
    episodes?.let { put("episodes", it) }
    year?.let { put("year", it) }
    posterUrl?.let { put("posterUrl", it) }
    description?.let { put("description", it) }
    airedEpisodes?.let { put("aired", it) }
    type?.let { put("type", it) }
}
private fun JsonObject.asAnime(): Anime {
    fun text(k: String) = (get(k) as? JsonPrimitive)?.contentOrNull
    fun number(k: String) = (get(k) as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
    val id = text("id")?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("Invalid id")
    val title = text("title")?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("Invalid title")
    return Anime(id, title, text("genre").orEmpty(), number("episodes"), number("year"),
        text("posterUrl"), text("description"), number("aired"), text("type"))
}
internal fun encodeLibrary(state: LibraryState): String = buildJsonObject {
    put("version", 1)
    put("entries", buildJsonArray {
        state.entries.forEach { entry ->
            add(buildJsonObject {
                put("anime", entry.anime.asJson())
                put("status", entry.status.name)
                put("watched", entry.watched)
            })
        }
    })
    put("recent", buildJsonArray { state.recent.forEach { add(it.asJson()) } })
}.toString()

internal fun decodeLibrary(raw: String): LibraryState {
    val root = Json.parseToJsonElement(raw) as? JsonObject ?: throw IllegalArgumentException("Invalid library")
    require((root["version"] as? JsonPrimitive)?.intOrNull == 1)
    val entries = root["entries"] as? JsonArray ?: throw IllegalArgumentException("Missing entries")
    val recent = root["recent"] as? JsonArray ?: throw IllegalArgumentException("Missing recent")
    return LibraryState(entries.map { value ->
        val item = value.jsonObject
        val anime = item.getValue("anime").jsonObject.asAnime()
        val watched = item.getValue("watched").jsonPrimitive.int.coerceIn(0, anime.episodes ?: Int.MAX_VALUE)
        LibraryEntry(anime, WatchStatus.valueOf(item.getValue("status").jsonPrimitive.content), watched)
    }.distinctBy { it.anime.id }, recent.map { it.jsonObject.asAnime() }.distinctBy { it.id }.take(50))
}

internal class LibraryStore(context: Context, demo: Boolean, namespace: String = if (demo) "library_demo" else "library_live") {
    private val app = context.applicationContext
    private val legacy = app.getSharedPreferences(namespace, Context.MODE_PRIVATE)
    private val file = android.util.AtomicFile(java.io.File(app.noBackupFilesDir, "$namespace.json"))
    private var ready = false
    private var lastSaved: LibraryState? = null

    @Synchronized
    fun load(): LibraryState {
        val bytes = try { file.readFully() } catch (_: java.io.FileNotFoundException) {
            if (file.baseFile.exists() || java.io.File(file.baseFile.path + ".bak").exists()) throw java.io.IOException("Library unavailable")
            null
        }
        val state = if (bytes != null) {
            decodeLibrary(String(bytes, Charsets.UTF_8))
        } else {
            val raw = legacy.getString("library", null)
            val migrated = raw?.let(::decodeLibrary) ?: LibraryState()
            if (raw != null) write(migrated)
            migrated
        }
        lastSaved = state
        ready = true
        return state
    }

    private fun write(state: LibraryState) {
        val bytes = encodeLibrary(state).toByteArray(Charsets.UTF_8)
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }

    @Synchronized
    fun save(state: LibraryState): Boolean = try {
        if (!ready) load()
        if (state != lastSaved) {
            write(state)
            lastSaved = state
        }
        true
    } catch (_: Exception) { false }
}
