package tv.citylink.app.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.Palette
import tv.citylink.app.ui.LocalAppContainer

/** Добавление с карточки или из «Все части». Сезон и весь сериал — разные пункты. */
@Composable
internal fun AddToListButton(
    card: ContentDto? = null,
    cycle: FilmOrder? = null,
    modifier: Modifier = Modifier,
) {
    val service = LocalAppContainer.current.backend.watchLists ?: return
    if (card == null && cycle == null) return
    val opener = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var showing by remember { mutableStateOf(false) }
    val label = if (cycle == null) "+ В список" else "+ Весь цикл в список"
    if (cycle == null) ActionButton(label, { showing = true }, modifier.focusRequester(opener))
    else FilterChip(label, false, { showing = true }, modifier.focusRequester(opener))
    if (showing) PickDestination(service, card, cycle) {
        showing = false
        scope.launch { opener.requestFocusWhenReady() }
    }
}

@Composable
private fun PickDestination(service: WatchLists, card: ContentDto?, cycle: FilmOrder?, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var lists by remember { mutableStateOf<List<WatchList>?>(null) }
    var create by remember { mutableStateOf(false) }
    var season by remember { mutableStateOf<Int?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val doneFocus = remember { FocusRequester() }
    val titles = cycle?.listTitles() ?: listOf(checkNotNull(card).listTitle(season))
    val seasons = card?.takeUnless { it.isFilm }?.seasons.orEmpty().filter { it.episodes.isNotEmpty() }
    LaunchedEffect(Unit) { lists = listOperation({ feedback = it }) { service.lists() } }
    fun save(target: WatchList?, name: String) {
        if (saving) return
        saving = true
        scope.launch {
            listOperation({ feedback = it }) {
                val count = if (target != null) service.add(target.id, titles) else {
                    service.create(name, titles)
                    titles.size
                }
                feedback = when {
                    count == 0 -> "Уже в списке «$name»"
                    count == 1 -> "Добавлено в «$name»"
                    else -> "В «$name» добавлено фильмов — $count"
                }
            }
            saving = false
        }
    }
    if (create) {
        EditTextDialog("Новый список", cycle?.cycle?.name.orEmpty(), { create = false }) {
            create = false
            save(null, it)
        }
        return
    }
    ListDialog("Добавить в список", close) {
        when {
            feedback != null -> {
                Text(feedback!!, color = Palette.Text)
                ActionButton("Готово", close, Modifier.focusRequester(doneFocus), primary = true)
                LaunchedEffect(Unit) { doneFocus.requestFocusWhenReady() }
            }
            lists == null || saving -> Text("Загрузка…", color = Palette.TextDim)
            else -> {
                if (seasons.isNotEmpty()) {
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { FilterChip("Весь сериал", season == null, { season = null }) }
                        items(seasons.size) { i ->
                            val s = seasons[i]
                            FilterChip(s.title.ifBlank { "Сезон ${s.seasonNum}" }, season == s.seasonNum, { season = s.seasonNum })
                        }
                    }
                } else if (cycle != null) {
                    Text("${cycle.cycle.name} · ${cycle.label} · ${titles.size}", color = Palette.TextDim)
                }
                ListChoice("＋ Создать список", Modifier.focusRequester(first)) { create = true }
                lists.orEmpty().forEach { list ->
                    val containsAll = titles.all { t -> list.entries.any { it.item.key == t.key } }
                    ListChoice((if (containsAll) "✓ " else "") + list.name) { save(list, list.name) }
                }
                LaunchedEffect(Unit) { first.requestFocusWhenReady() }
            }
        }
    }
}

/** Из списка можно сразу найти фильм без перехода в другой раздел. */
@Composable
internal fun FindTitleDialog(
    service: WatchLists,
    close: () -> Unit,
    initial: String = "",
    selected: (ListTitle) -> Unit,
) {
    var query by remember { mutableStateOf(initial) }
    var hits by remember { mutableStateOf<List<ContentDto>>(emptyList()) }
    var series by remember { mutableStateOf<ContentDto?>(null) }
    var seasons by remember { mutableStateOf<List<Int>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val input = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    fun search() {
        if (loading || query.isBlank()) return
        val text = query.trim()
        loading = true
        error = null
        hits = emptyList()
        scope.launch {
            val result = listOperation({ error = it }) { service.search(text) }
            if (query.trim() == text && result != null) {
                hits = result
                if (result.isEmpty()) error = "Ничего не найдено. Измените запрос."
            }
            loading = false
        }
    }
    fun choose(card: ContentDto) {
        if (card.isFilm) { selected(card.listTitle()); return }
        series = card
        loading = true
        scope.launch {
            seasons = listOperation({ error = it }) { service.seasons(card) }.orEmpty()
            loading = false
        }
    }
    ListDialog(series?.title ?: "Добавить из каталога", close) {
        val s = series
        when {
            s == null -> {
                ListField(query, "Название фильма или сериала", { query = it; hits = emptyList(); error = null },
                    Modifier.focusRequester(input), limit = 240, submit = ::search)
                ActionButton("Найти", ::search, primary = true)
                LaunchedEffect(Unit) { if (initial.isBlank()) input.requestFocusWhenReady() else search() }
                hits.forEachIndexed { i, card ->
                    val label = listOfNotNull(card.title, card.year.takeIf { it > 0 },
                        tv.citylink.app.ui.components.TYPE_LABELS[card.contentType]).joinToString(" · ")
                    ListChoice(label, if (i == 0) Modifier.focusRequester(first) else Modifier) { choose(card) }
                }
            }
            !loading -> {
                ListChoice("Добавить целиком", Modifier.focusRequester(first)) { selected(s.listTitle()) }
                seasons.forEach { number ->
                    ListChoice(if (number == 0) "Дополнительно" else "Сезон $number") { selected(s.listTitle(number)) }
                }
            }
        }
        if (loading) Text("Поиск…", color = Palette.TextDim)
        error?.let { Text(it, color = Palette.Gold) }
        LaunchedEffect(loading, s) {
            if (!loading && (hits.isNotEmpty() || s != null)) first.requestFocusWhenReady()
        }
    }
}
