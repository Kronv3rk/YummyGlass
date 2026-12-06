package dev.yummyglass.app

internal enum class AppSection(val route: String, val label: String) {
    CATALOG("catalog", "Каталог"),
    SEARCH("search", "Поиск"),
    SCHEDULE("schedule", "Расписание"),
    LIBRARY("library", "Мои аниме"),
    DOWNLOADS("downloads", "Загрузки");

    companion object {
        fun fromRoute(route: String): AppSection = entries.firstOrNull { it.route == route } ?: CATALOG
    }
}

internal data class LayoutPolicy(val sidebar: Boolean, val posterWidth: Int)

internal fun layoutPolicy(widthDp: Int): LayoutPolicy =
    LayoutPolicy(sidebar = widthDp >= 600, posterWidth = if (widthDp >= 840) 160 else 124)
