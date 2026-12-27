package tv.citylink.app.ui.catalog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import tv.citylink.app.data.CatalogFilter
import tv.citylink.app.data.CatalogSection

@Composable
internal fun FilterOptions(
    vm: CatalogViewModel,
    field: Field,
    filter: CatalogFilter,
    genres: List<Pair<Int, String>>,
    height: Dp,
    back: () -> Unit,
) {
    if (field == Field.GENRES) {
        val initial = remember { genres.firstOrNull { filter.genreMode(it.first) != GenreMode.ANY }?.first }
        FilterRow("Все жанры", height, initial == null, checked = !filter.hasGenreFilter) {
            vm.update { it.clearGenres() }
        }
        for ((id, title) in genres) key(id) {
            FilterRow(title, height, initial == id, genre = filter.genreMode(id)) {
                vm.update { it.cycleGenre(id) }
            }
        }
        return
    }
    val options = when (field) {
        Field.TYPE -> CatalogFilters.TYPES
        Field.SECTION -> CatalogSection.entries.filter { it.supports(filter.type) }.map { it.key to it.label }
        Field.COUNTRY -> listOf("0" to "Любая") + CatalogFilters.COUNTRIES.map { it.first.toString() to it.second }
        Field.QUALITY -> listOf("" to "Любое") + CatalogFilters.QUALITIES.filter { vm.hasSections || it.first != "5" }
        Field.SORT -> CatalogFilters.SORTS.filter { vm.hasSections || it.first != "like" }
        else -> return
    }
    val chosen = when (field) {
        Field.TYPE -> filter.type
        Field.SECTION -> filter.section.key
        Field.COUNTRY -> filter.country.toString()
        Field.QUALITY -> filter.quality
        Field.SORT -> filter.sorting
        else -> return
    }.split(',')
    val initial = remember { options.firstOrNull { it.first in chosen }?.first ?: options.first().first }
    for ((id, title) in options) {
        key(id) {
            FilterRow(title, height, initial == id, checked = id in chosen) {
                when (field) {
                    Field.TYPE -> vm.update { it.copy(type = id) }
                    Field.SECTION -> vm.selectSection(CatalogSection.entries.first { it.key == id })
                    Field.COUNTRY -> vm.update { it.copy(country = id.toInt()) }
                    Field.QUALITY -> vm.update { it.copy(quality = if (id.isEmpty()) "" else it.quality.toggleId(id)) }
                    Field.SORT -> vm.update { it.copy(sorting = id) }
                    else -> Unit
                }
                if (!field.multiple) back()
            }
        }
    }
    if (field == Field.SORT && vm.hasSections) {
        Divider()
        for (ascending in listOf(false, true)) {
            FilterRow(if (ascending) "По возрастанию  ↑" else "По убыванию  ↓", height,
                initial = false, checked = ascending == filter.ascending) {
                vm.update { it.copy(ascending = ascending) }
                back()
            }
        }
    }
}
