package dev.yummyglass.app

import kotlinx.serialization.json.*

internal data class AccountProfile(val id: Long, val nickname: String)

internal class AccountIdentityException : IllegalArgumentException("Session profile changed")

internal data class AccountSession(val token: String, val profile: AccountProfile, val refreshedAt: Long) {
    override fun toString() = "AccountSession(profile=$profile, refreshedAt=$refreshedAt)"
}

private fun responseObject(raw: String): JsonObject =
    (Json.parseToJsonElement(raw) as? JsonObject)?.get("response") as? JsonObject
        ?: throw IllegalArgumentException("Invalid response")

internal fun userAuthorization(token: String): String {
    require(token.isNotBlank() && token.length <= 8192 && token.none { it.isWhitespace() || it.isISOControl() })
    return "Bearer $token"
}

internal fun loginBody(login: String, password: String): String {
    require(login.isNotBlank() && password.isNotEmpty())
    return buildJsonObject {
        put("login", login.trim())
        put("password", password)
        put("need_json", true)
    }.toString()
}

internal fun parseLogin(raw: String): String {
    val result = responseObject(raw)
    require((result["success"] as? JsonPrimitive)?.booleanOrNull == true)
    return parseToken(result)
}

private fun parseToken(result: JsonObject): String {
    val token = (result["token"] as? JsonPrimitive)?.contentOrNull
        ?: throw IllegalArgumentException("Missing session")
    userAuthorization(token)
    return token
}

internal fun parseRefresh(raw: String) = parseToken(responseObject(raw))

internal fun parseProfile(raw: String): AccountProfile {
    val result = responseObject(raw)
    val id = (result["id"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
        ?: throw IllegalArgumentException("Invalid profile")
    val nickname = (result["nickname"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: throw IllegalArgumentException("Invalid profile")
    return AccountProfile(id, nickname)
}

internal fun refreshDue(last: Long, now: Long) = last <= 0 || now < last || now - last >= 172_800_000L

internal data class ServerLibraryEntry(val anime: Anime, val status: WatchStatus?, val favorite: Boolean)

internal fun parseServerLibrary(raw: String): List<ServerLibraryEntry> {
    val items = (Json.parseToJsonElement(raw) as? JsonObject)?.get("response") as? JsonArray
        ?: throw IllegalArgumentException("Missing list")
    val parsed = items.map { value ->
        val item = value.jsonObject
        val list = ((item["user"] as? JsonObject)?.get("list") as? JsonObject)
        val status = when (((list?.get("list") as? JsonObject)?.get("href") as? JsonPrimitive)?.contentOrNull) {
            "watch_now" -> WatchStatus.WATCHING
            "will" -> WatchStatus.PLANNED
            "watched" -> WatchStatus.COMPLETED
            "lost" -> WatchStatus.DROPPED
            "postpone" -> WatchStatus.PAUSED
            else -> null
        }
        ServerLibraryEntry(mapAnime(item), status, (list?.get("is_fav") as? JsonPrimitive)?.booleanOrNull == true)
    }
    require(parsed.groupBy { it.anime.id }.values.all { rows ->
        rows.map { it.status to it.favorite }.distinct().size == 1
    }) { "Conflicting server library entries" }
    return parsed.distinctBy { it.anime.id }
}

internal data class LibraryImport(val result: LibraryState, val added: Int, val conflicts: Int)

internal fun previewImport(local: LibraryState, remote: List<ServerLibraryEntry>): LibraryImport {
    val existing = local.entries.associateBy { it.anime.id }
    val distinct = remote.distinctBy { it.anime.id }
    val additions = distinct.filter { it.status != null && it.anime.id !in existing }
        .map { LibraryEntry(it.anime, checkNotNull(it.status)) }
    val conflicts = distinct.count { it.status != null && existing[it.anime.id]?.let { old -> old.status != it.status } == true }
    return LibraryImport(local.copy(entries = local.entries + additions), additions.size, conflicts)
}
