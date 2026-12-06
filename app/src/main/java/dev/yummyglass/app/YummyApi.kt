package dev.yummyglass.app

import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

private const val BASE = "https://api.yani.tv"
private const val MAX_RESPONSE = 4 * 1024 * 1024

internal fun catalogUrl(query: String, offset: Int = 0): String {
    require(offset >= 0)
    val q = query.trim()
    return if (q.isEmpty()) "$BASE/anime?limit=$CATALOG_PAGE_SIZE&offset=$offset"
    else "$BASE/search?q=${URLEncoder.encode(q, "UTF-8")}&limit=$CATALOG_PAGE_SIZE&offset=$offset"
}

private fun JsonObject.string(key: String): String? =
    (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject.number(key: String): Int? =
    (get(key) as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }

internal fun mapAnime(item: JsonObject): Anime {
    val id = item.number("anime_id")?.takeIf { it > 0 }
        ?: throw IllegalArgumentException("Invalid anime_id")
    val title = item.string("title") ?: throw IllegalArgumentException("Missing title")
    val genres = (item["genres"] as? JsonArray).orEmpty().mapNotNull {
        (it as? JsonObject)?.string("title")
    }.joinToString(", ")
    val episodes = item["episodes"] as? JsonObject
    val poster = item["poster"] as? JsonObject
    return Anime(
        id = id.toString(),
        title = title,
        genre = genres,
        episodes = episodes?.number("count"),
        year = item.number("year")?.takeIf { it > 0 },
        posterUrl = poster?.string("big") ?: poster?.string("medium"),
        description = item.string("description"),
        airedEpisodes = episodes?.number("aired"),
        type = (item["type"] as? JsonObject)?.string("name")
    )
}

internal fun parseCatalog(json: String): List<Anime> = parseCatalogPage(json).items

internal fun parseCatalogPage(json: String): CatalogPage {
    val root = Json.parseToJsonElement(json) as? JsonObject
    val entries = root?.get("response") as? JsonArray
        ?: throw IllegalArgumentException("Missing catalog response")
    val items = entries.map {
        mapAnime(it as? JsonObject ?: throw IllegalArgumentException("Invalid catalog item"))
    }.distinctBy { it.id }
    return CatalogPage(items, entries.size)
}

internal fun parseDetail(json: String): Anime {
    val root = Json.parseToJsonElement(json) as? JsonObject
    val item = root?.get("response") as? JsonObject
        ?: throw IllegalArgumentException("Missing detail response")
    return mapAnime(item)
}

class ApiFailure(val status: Int) : Exception("HTTP $status")

class YummyApi(private val token: String) {
    init { require(token.isNotBlank() && token.none { it.isISOControl() }) }

    internal suspend fun catalog(query: String, offset: Int = 0, filter: DiscoveryFilter = DiscoveryFilter()): CatalogPage = withContext(Dispatchers.IO) {
        parseCatalogPage(request(discoveryUrl(query, offset, filter)))
    }

    suspend fun detail(id: String): Anime = withContext(Dispatchers.IO) {
        require(id.matches(Regex("[1-9][0-9]{0,9}")))
        parseDetail(request("$BASE/anime/$id"))
    }

    internal suspend fun episodes(id: String): List<Episode> = withContext(Dispatchers.IO) {
        require(id.matches(Regex("[1-9][0-9]{0,9}")))
        parseEpisodeDirectory(request("$BASE/anime/$id/videos"))
    }

    internal suspend fun schedule(): List<ScheduleItem> = withContext(Dispatchers.IO) {
        parseSchedule(request("$BASE/anime/schedule"))
    }

    private fun request(url: String): String {
        val connection = URI.create(url).toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 12_000
            connection.setRequestProperty("X-Application", token)
            connection.setRequestProperty("Lang", "ru")
            connection.setRequestProperty("Accept", "application/json")
            val status = connection.responseCode
            if (status !in 200..299) throw ApiFailure(status)
            return connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_RESPONSE) { "Response too large" }
                    output.write(buffer, 0, count)
                }
                output.toString("UTF-8")
            }
        } finally {
            connection.disconnect()
        }
    }
}
