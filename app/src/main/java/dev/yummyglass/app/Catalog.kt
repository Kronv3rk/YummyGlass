package dev.yummyglass.app

data class Anime(
    val id: String,
    val title: String,
    val genre: String = "",
    val episodes: Int? = null,
    val year: Int? = null,
    val posterUrl: String? = null,
    val description: String? = null,
    val airedEpisodes: Int? = null,
    val type: String? = null
)

fun searchCatalog(items: List<Anime>, query: String): List<Anime> {
    val term = query.trim()
    return if (term.isEmpty()) items else items.filter {
        it.title.contains(term, ignoreCase = true) || it.genre.contains(term, ignoreCase = true)
    }
}

val sampleCatalog = listOf(
    Anime("1", "Лунная станция", "Фантастика", 12),
    Anime("2", "Морской ветер", "Приключения", 24),
    Anime("3", "Сад облаков", "Фэнтези", 12),
    Anime("4", "Город после дождя", "Драма", 10),
    Anime("5", "Последняя орбита", "Фантастика", 16),
    Anime("6", "Лисья тропа", "Приключения", 13)
)
