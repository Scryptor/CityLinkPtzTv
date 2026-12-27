package tv.citylink.app.ui.catalog

import tv.citylink.app.ui.components.requestFocusWhenReady
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.data.CatalogFilter
import tv.citylink.app.data.CatalogSection
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.ContentGrid
import tv.citylink.app.ui.components.EmptyState
import tv.citylink.app.ui.components.ErrorState
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.PageRetry
import tv.citylink.app.ui.components.SkeletonBox
import tv.citylink.app.ui.components.cardKey
import tv.citylink.app.ui.nav.openDetail
import tv.citylink.app.ui.theme.Insets
import tv.citylink.app.ui.theme.Palette

/** Константы фильтров — зеркало web/static/js/pages/catalog.js. */
object CatalogFilters {
    val TYPES = listOf("film" to "Фильмы", "series" to "Сериалы", "anime" to "Аниме", "cartoon" to "Мульт")
    val SORTS = listOf("" to "Дата", "kinopoisk" to "Рейтинг", "year" to "Год", "views" to "Просмотры")
    val GENRES = listOf(
        5 to "Боевик", 14 to "Комедия", 1 to "Драма", 3 to "Триллер", 12 to "Ужасы", 2 to "Фантастика",
        11 to "Фэнтези", 15 to "Мелодрама", 7 to "Приключения", 10 to "Детектив", 13 to "Криминал",
        71 to "Биография", 18 to "Военный", 19 to "Исторический", 9 to "Семейный", 20 to "Документальный",
        6 to "Мистика", 27 to "Спорт", 23 to "Музыкальный", 26 to "Артхаус", 28 to "Детский",
        22 to "Катастрофа", 24 to "Вестерн", 8 to "Психологический", 16 to "Романтика", 70 to "Телешоу",
        17 to "Мюзикл", 29 to "Спектакль", 30 to "Обучающий",
    )
    /** (yearFrom, yearTo) → подпись; (0, 0) — «Все». */
    val YEARS = listOf(
        (0 to 0) to "Все", (2025 to 2026) to "2025-2026", (2023 to 2024) to "2023-2024", (2020 to 2022) to "2020-2022",
        (2015 to 2019) to "2015-2019", (2010 to 2014) to "2010-2014", (2000 to 2009) to "2000-е",
        (1990 to 1999) to "90-е", (1900 to 1989) to "Классика",
    )
    val RATINGS = listOf(0.0 to "Любой", 8.0 to "8+", 7.0 to "7+", 6.0 to "6+")
    val QUALITIES = listOf("" to "Любое", "3" to "1080p", "2,3" to "720p+")
}

@Composable
fun CatalogScreen(nav: NavHostController) {
    val container = LocalAppContainer.current
    val vm = viewModel { CatalogViewModel(container.catalog) }
    val state by vm.state.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    var pendingFocus by remember { mutableStateOf(vm.lastFocusKey) }
    val firstChip = remember { FocusRequester() }

    BackHandler(enabled = state.panelOpen) { vm.closePanel() }
    LaunchedEffect(Unit) { if (pendingFocus == null) firstChip.requestFocusWhenReady() }

    Column(Modifier.fillMaxSize().padding(top = Insets.Vertical)) {
        LazyRow(
            Modifier.focusRestorer { firstChip },
            contentPadding = PaddingValues(horizontal = Insets.Horizontal, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(CatalogFilters.TYPES, key = { "t" + it.first }) { (v, l) ->
                FilterChip(
                    l, filter.type == v, onClick = { vm.update { it.copy(type = v) } },
                    modifier = if (v == filter.type) Modifier.focusRequester(firstChip) else Modifier,
                )
            }
            item { Box(Modifier.width(1.dp).height(28.dp).background(Palette.TextDim)) }
            if (filter.section == CatalogSection.CATALOG) {
                items(CatalogFilters.SORTS, key = { "s" + it.first }) { (v, l) ->
                    FilterChip(l, filter.sorting == v, onClick = { vm.update { it.copy(sorting = v) } })
                }
            }
            item {
                FilterChip(
                    if (state.activeCount > 0) "☰ Фильтры (${state.activeCount})" else "☰ Фильтры",
                    state.panelOpen || state.activeCount > 0, onClick = vm::togglePanel,
                )
            }
        }

        if (vm.hasSections) {
            LazyRow(
                Modifier.focusRestorer(),
                contentPadding = PaddingValues(horizontal = Insets.Horizontal, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(CatalogSection.entries.filter { it.supports(filter.type) }, key = { it.name }) { section ->
                    FilterChip(section.label, filter.section == section, onClick = { vm.selectSection(section) })
                }
            }
        }

        AnimatedVisibility(state.panelOpen) { FilterPanel(filter, state.genres, vm::update) }

        val error = state.error
        if (error != null && state.items.isNotEmpty()) {
            PageRetry(
                error,
                onRetry = {
                    pendingFocus = vm.lastFocusKey
                    vm.retry()
                },
                modifier = Modifier.padding(horizontal = Insets.Horizontal),
            )
        }
        when {
            error != null && state.items.isEmpty() -> ErrorState(error, onRetry = vm::retry)
            state.items.isEmpty() && state.loading -> Row(
                Modifier.padding(horizontal = Insets.Horizontal, vertical = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) { repeat(6) { SkeletonBox(Modifier.width(150.dp).height(225.dp)) } }
            state.items.isEmpty() -> EmptyState("Ничего не найдено", "Попробуйте ослабить фильтры")
            else -> ContentGrid(
                items = state.items,
                onItemClick = { nav.openDetail(it, container) },
                onItemFocus = { vm.lastFocusKey = it.cardKey(); pendingFocus = null },
                onNearEnd = vm::loadMore,
                focusKey = pendingFocus,
            )
        }
    }
}

@Composable
private fun FilterPanel(
    f: CatalogFilter,
    genres: List<Pair<Int, String>>,
    update: ((CatalogFilter) -> CatalogFilter) -> Unit,
) {
    Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilterRow("Жанр", listOf("" to "Все") + genres.map { it.first.toString() to it.second }, f.genres) { v ->
            update { it.copy(genres = v) }
        }
        FilterRow(
            "Год",
            CatalogFilters.YEARS.map { "${it.first.first}-${it.first.second}" to it.second },
            "${f.yearFrom}-${f.yearTo}",
        ) { v ->
            val (a, b) = v.split('-').map(String::toInt)
            update { it.copy(yearFrom = a, yearTo = b) }
        }
        FilterRow("Рейтинг", CatalogFilters.RATINGS.map { it.first.toString() to it.second }, f.kpFrom.toString()) { v ->
            update { it.copy(kpFrom = v.toDouble()) }
        }
        FilterRow("Качество", CatalogFilters.QUALITIES, f.quality) { v -> update { it.copy(quality = v) } }
    }
}

@Composable
private fun FilterRow(label: String, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = Palette.TextDim, modifier = Modifier.padding(start = Insets.Horizontal).width(110.dp))
        LazyRow(
            Modifier.focusRestorer(),
            contentPadding = PaddingValues(end = Insets.Horizontal, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(options, key = { it.first }) { (v, l) -> FilterChip(l, v == selected, onClick = { onPick(v) }) }
        }
    }
    Spacer(Modifier.height(2.dp))
}
