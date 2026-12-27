package tv.citylink.app.ui.catalog

import tv.citylink.app.data.CatalogFilter
import tv.citylink.app.data.CatalogSection

/** Идентификаторы из фильтров каталога у всех четырёх источников karelia.pro. */
internal object CatalogFilters {
    val TYPES = listOf("film" to "Фильмы", "series" to "Сериалы", "anime" to "Аниме", "cartoon" to "Мультфильмы")
    val SORTS = listOf(
        "" to "По дате добавления", "year" to "По году выпуска", "kinopoisk" to "По рейтингу",
        "like" to "По голосованию", "views" to "По просмотрам",
    )
    val QUALITIES = listOf("2" to "720p", "3" to "1080p", "5" to "3D")
    val COUNTRIES = listOf(
        -1 to "Отечественные", -2 to "Зарубежные", 198 to "США", 171 to "Россия",
        197 to "Великобритания", 172 to "СССР", 227 to "Франция", 254 to "Япония",
        86 to "Канада", 52 to "Германия", 99 to "Южная Корея", 80 to "Италия",
        92 to "Китай", 79 to "Испания", 2 to "Австралия", 23 to "Бельгия",
        219 to "Украина", 239 to "Швеция", 216 to "Турция", 56 to "Гонконг", 62 to "Дания",
        77 to "Ирландия", 72 to "Индия", 141 to "Нидерланды", 128 to "Мексика", 146 to "Норвегия",
        166 to "Польша", -3 to "Другие",
    )

    // Используем только пока не получен справочник жанров текущего раздела.
    val GENRES = listOf(
        5 to "Боевик", 14 to "Комедия", 1 to "Драма", 3 to "Триллер", 12 to "Ужасы", 2 to "Фантастика",
        11 to "Фэнтези", 15 to "Мелодрама", 7 to "Приключения", 10 to "Детектив", 13 to "Криминал",
        71 to "Биография", 18 to "Военный", 19 to "Исторический", 9 to "Семейный", 20 to "Документальный",
        6 to "Мистика", 27 to "Спорт", 23 to "Музыкальный", 26 to "Артхаус", 28 to "Детский",
        22 to "Катастрофа", 24 to "Вестерн", 8 to "Психологический", 16 to "Романтика", 70 to "Телешоу",
        17 to "Мюзикл", 29 to "Спектакль", 30 to "Обучающий",
    )
}

internal enum class Field(val label: String) {
    TYPE("Тип контента"), SECTION("Подборка"), GENRES("Жанры"), COUNTRY("Страна"),
    YEAR("Год выпуска"), RATING("Рейтинг Кинопоиска"), QUALITY("Качество"), SORT("Сортировка"),
    RESET("Сбросить фильтры");

    val multiple get() = this == GENRES || this == QUALITY
    val range get() = this == YEAR || this == RATING
}

internal fun String.toggleId(id: String): String {
    val ids = split(',').filter(String::isNotEmpty).toMutableSet()
    if (!ids.add(id)) ids.remove(id)
    return ids.sortedBy { it.toInt() }.joinToString(",")
}

internal enum class GenreMode(val description: String) {
    ANY("Неважно"), INCLUDE("Включено"), EXCLUDE("Исключено"),
}

internal fun CatalogFilter.genreMode(id: Int) = when (id) {
    in excludedGenres -> GenreMode.EXCLUDE
    in includedGenres -> GenreMode.INCLUDE
    else -> GenreMode.ANY
}

internal fun CatalogFilter.cycleGenre(id: Int): CatalogFilter = when (genreMode(id)) {
    GenreMode.ANY -> copy(genres = genres.toggleId(id.toString()))
    GenreMode.INCLUDE -> copy(genres = genres.toggleId(id.toString()), excludedGenres = excludedGenres + id)
    GenreMode.EXCLUDE -> copy(excludedGenres = excludedGenres - id)
}

internal fun CatalogFilter.clearGenres() = copy(genres = "", excludedGenres = emptySet())

internal fun CatalogFilter.genreSummary(choices: List<Pair<Int, String>>): String {
    if (!hasGenreFilter) return "Все"
    val required = choices.filter { it.first in includedGenres }.map { it.second }
    val hidden = choices.filter { it.first in excludedGenres }.map { it.second }
    if (excludedGenres.isEmpty()) {
        return if (required.size == includedGenres.size && required.size <= 2) required.joinToString(", ")
        else "Выбрано ${includedGenres.size}"
    }
    val labels = required.map { "+$it" } + hidden.map { "−$it" }
    val text = labels.joinToString("  ")
    if (labels.size == includedGenres.size + excludedGenres.size && labels.size <= 2 && text.length <= 20) return text
    return if (includedGenres.isEmpty()) "Исключено ${excludedGenres.size}"
    else "+${includedGenres.size}  −${excludedGenres.size}"
}

internal fun CatalogFilter.orderLabel(): String {
    val criterion = CatalogFilters.SORTS.firstOrNull { it.first == sorting }?.second ?: "По дате добавления"
    return criterion + if (ascending) " ↑" else " ↓"
}

internal fun CatalogFilter.fields(standalone: Boolean) = Field.entries.filter {
    when (it) {
        Field.SECTION, Field.COUNTRY -> standalone
        Field.SORT -> section == CatalogSection.CATALOG
        else -> true
    }
}

internal fun countLabel(total: Int, type: String): String {
    val forms = when (type) {
        "series" -> listOf("сериал", "сериала", "сериалов")
        "cartoon" -> listOf("мультфильм", "мультфильма", "мультфильмов")
        "anime" -> return "$total аниме"
        else -> listOf("фильм", "фильма", "фильмов")
    }
    val form = when {
        total % 100 in 11..14 -> 2
        total % 10 == 1 -> 0
        total % 10 in 2..4 -> 1
        else -> 2
    }
    return "$total " + forms[form]
}

/** Ноль — граница не задана. Изменяем черновик, пока пользователь не нажмёт ОК. */
internal data class Bounds(val from: Int = 0, val to: Int = 0) {
    val label: String get() = when {
        from == 0 && to == 0 -> "Любой"
        from == 0 -> "до $to"
        to == 0 -> "от $from"
        from == to -> from.toString()
        else -> "$from–$to"
    }

    fun step(upper: Boolean, delta: Int, limits: IntRange): Bounds {
        val value = if (upper) to else from
        val initial = if (!upper && limits.last == 10) 8 else limits.last
        val next = if (value == 0) initial else value + delta
        return if (upper) copy(to = next.coerceIn(maxOf(limits.first, from), limits.last))
        else copy(from = next.coerceIn(limits.first, to.takeIf { it > 0 } ?: limits.last))
    }
}

internal fun CatalogFilter.bounds(field: Field) =
    if (field == Field.YEAR) Bounds(yearFrom, yearTo) else Bounds(kpFrom.toInt(), kpTo.toInt())
