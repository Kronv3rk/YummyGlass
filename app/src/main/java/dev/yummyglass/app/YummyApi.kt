package dev.yummyglass.app

import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

private const val BASE = "https://api.yani.tv"
private const val MAX_RESPONSE = 4 * 1024 * 1024
private fun officialConnection(uri: URI): HttpURLConnection = uri.toURL().openConnection() as HttpURLConnection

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

internal data class RecentVideo(val id: Long, val anime: Anime, val episode: String?,
    val dubbing: String?, val provider: String?, val date: Long?)

internal fun parseRecentVideos(raw: String): List<RecentVideo> {
    val root = Json.parseToJsonElement(raw) as? JsonObject
    val response = root?.get("response") as? JsonObject
    val videos = response?.get("new_videos") as? JsonArray
        ?: throw IllegalArgumentException("Missing recent videos")
    val parsed = videos.mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        val id = (item["video_id"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
            ?: return@mapNotNull null
        val anime = try { mapAnime(item) } catch (_: IllegalArgumentException) { return@mapNotNull null }
        RecentVideo(id, anime, item.string("ep_title"), item.string("dub_title"),
            item.string("player_title"), (item["date"] as? JsonPrimitive)?.longOrNull?.takeIf { it in 1..4_133_980_799L })
    }
    require(videos.isEmpty() || parsed.isNotEmpty()) { "Invalid recent video response" }
    require(parsed.groupBy { it.id }.values.all { group ->
        group.all { it.anime.id == group.first().anime.id }
    }) { "Conflicting anime IDs for video ID" }
    return parsed.distinctBy { it.id }
}

class ApiFailure(val status: Int) : Exception("HTTP $status")

class YummyApi internal constructor(
    private val token: String,
    private val cache: ResponseCache?,
    private val openConnection: (URI) -> HttpURLConnection
) {
    constructor(token: String) : this(token, null, ::officialConnection)
    internal constructor(token: String, directory: java.io.File) : this(token, DiskResponseCache(directory), ::officialConnection)
    init { require(token.isNotBlank() && token.none { it.isISOControl() }) }

    private fun <T> publicRead(url: String, policy: CachePolicy, force: Boolean, parse: (String) -> T): CachedValue<T> {
        val storage = cache
        return if (storage != null && publicCacheEligible(url))
            readCached(storage, url, policy, System.currentTimeMillis(), force, parse) { request(url) }
        else CachedValue(parse(request(url)), false, false)
    }

    internal suspend fun catalog(query: String, offset: Int = 0, filter: DiscoveryFilter = DiscoveryFilter(), force: Boolean = false): CachedValue<CatalogPage> = withContext(Dispatchers.IO) {
        publicRead(discoveryUrl(query, offset, filter), CachePolicy(300_000, 604_800_000), force, ::parseCatalogPage)
    }

    internal suspend fun detail(id: String, force: Boolean = false): CachedValue<Anime> = withContext(Dispatchers.IO) {
        require(id.matches(Regex("[1-9][0-9]{0,9}")))
        publicRead("$BASE/anime/$id", CachePolicy(900_000, 604_800_000), force) { raw ->
            parseDetail(raw).also { require(it.id == id) { "Unexpected anime ID" } }
        }
    }

    internal suspend fun episodes(id: String): List<Episode> = withContext(Dispatchers.IO) {
        require(id.matches(Regex("[1-9][0-9]{0,9}")))
        parseEpisodeDirectory(request("$BASE/anime/$id/videos"))
    }

    internal suspend fun recentVideos(): List<RecentVideo> = withContext(Dispatchers.IO) {
        parseRecentVideos(request("$BASE/feed"))
    }

    internal suspend fun schedule(force: Boolean = false): CachedValue<List<ScheduleItem>> = withContext(Dispatchers.IO) {
        publicRead("$BASE/anime/schedule", CachePolicy(120_000, 86_400_000), force, ::parseSchedule)
    }

    internal suspend fun login(email: String, password: String): AccountSession = withContext(Dispatchers.IO) {
        val access = parseLogin(request("$BASE/profile/login", body = loginBody(email, password)))
        val profile = parseProfile(request("$BASE/profile", access = access))
        AccountSession(access, profile, System.currentTimeMillis())
    }

    internal suspend fun refresh(current: AccountSession): AccountSession = withContext(Dispatchers.IO) {
        val access = parseRefresh(request("$BASE/profile/token", access = current.token))
        val profile = parseProfile(request("$BASE/profile", access = access))
        if (profile.id != current.profile.id) throw AccountIdentityException()
        current.copy(token = access, profile = profile, refreshedAt = System.currentTimeMillis())
    }

    internal suspend fun serverLibrary(session: AccountSession): List<ServerLibraryEntry> = withContext(Dispatchers.IO) {
        val profile = verifiedProfile(session)
        parseServerLibrary(request("$BASE/users/${profile.id}/lists", access = session.token))
    }

    private fun verifiedProfile(session: AccountSession): AccountProfile {
        require(session.profile.id > 0)
        val profile = parseProfile(request("$BASE/profile", access = session.token))
        if (profile.id != session.profile.id) throw AccountIdentityException()
        return profile
    }

    internal suspend fun updateStatus(session: AccountSession, candidate: StatusCandidate) = withContext(Dispatchers.IO) {
        val id = candidate.local.anime.id
        require(id.matches(Regex("[1-9][0-9]{0,9}")))
        val profile = verifiedProfile(session)
        val latest = parseServerLibrary(request("$BASE/users/${profile.id}/lists", access = session.token))
        if (!statusUnchanged(candidate, latest)) throw StaleStatusException()
        val status = candidate.local.status
        check(parseStatusUpdate(request("$BASE/anime/$id/list", access = session.token,
            body = statusUpdateBody(status), method = "PUT"), status))
    }

    private fun request(url: String, access: String? = null, body: String? = null, method: String = "POST"): String {
        val uri = URI.create(url)
        require(uri.scheme == "https" && uri.host == "api.yani.tv" && uri.userInfo == null && uri.port == -1)
        val connection = openConnection(uri)
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 12_000
            connection.setRequestProperty("X-Application", token)
            connection.setRequestProperty("Lang", "ru")
            connection.setRequestProperty("Accept", "application/json")
            access?.let { connection.setRequestProperty("Authorization", userAuthorization(it)) }
            connection.useCaches = false
            if (body != null) {
                connection.requestMethod = method
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val bytes = body.toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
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
