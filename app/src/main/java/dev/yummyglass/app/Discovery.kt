package dev.yummyglass.app

import java.net.URLEncoder
import kotlinx.serialization.json.*

internal data class DiscoveryFilter(
    val year: Int? = null,
    val status: String? = null,
    val sort: String? = null
) {
    init {
        require(year == null || year in 1900..2100)
        require(status == null || status in setOf("ongoing", "released", "announcement"))
        require(sort == null || sort in setOf("catalog", "year", "title", "rating"))
    }
}
internal fun discoveryUrl(query: String, offset: Int, filter: DiscoveryFilter): String {
    require(offset >= 0)
    if (filter == DiscoveryFilter()) return catalogUrl(query, offset)
    val params = mutableListOf("limit=$CATALOG_PAGE_SIZE", "offset=$offset")
    query.trim().takeIf { it.isNotBlank() }?.let { params += "q=" + URLEncoder.encode(it, "UTF-8") }
    filter.year?.let { params += listOf("from_year=$it", "to_year=$it") }
    if (filter.sort == "year" && filter.year == null && filter.status != "announcement")
        params += "to_year=${java.time.Year.now().value}"
    filter.status?.let { params += "status=$it" }
    filter.sort?.takeIf { it != "catalog" }?.let { params += listOf("sort=$it", "sort_forward=" + (it == "title")) }
    return "https://api.yani.tv/anime?" + params.joinToString("&")
}
internal fun filterDemo(items: List<Anime>, filter: DiscoveryFilter): List<Anime> {
    val filtered = items.filter { filter.year == null || it.year == filter.year }
    return when (filter.sort) {
        "year" -> filtered.sortedByDescending { it.year ?: Int.MIN_VALUE }
        "title" -> filtered.sortedBy { it.title }
        else -> filtered
    }
}
internal data class ScheduleItem(val anime: Anime, val nextEpochSeconds: Long?)
internal fun parseSchedule(raw: String): List<ScheduleItem> {
    val root = Json.parseToJsonElement(raw) as? JsonObject
    val items = root?.get("response") as? JsonArray ?: throw IllegalArgumentException("Missing schedule response")
    return items.map { element ->
        val item = element.jsonObject
        val date = ((item["episodes"] as? JsonObject)?.get("next_date") as? JsonPrimitive)
            ?.longOrNull?.takeIf { it in 1..4_133_980_799L }
        ScheduleItem(mapAnime(item), date)
    }.distinctBy { it.anime.id }.sortedWith(compareBy<ScheduleItem> { it.nextEpochSeconds ?: Long.MAX_VALUE }.thenBy { it.anime.title })
}
