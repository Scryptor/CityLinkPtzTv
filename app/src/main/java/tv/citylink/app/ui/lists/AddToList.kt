package tv.citylink.app.ui.lists

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import kotlinx.coroutines.launch
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.Palette
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.phone.PhoneButton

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
    if (LocalPhone.current) PhoneButton(label, modifier.focusRequester(opener)) { showing = true }
    else if (cycle == null) ActionButton(label, { showing = true }, modifier.focusRequester(opener))
    else FilterChip(label, false, { showing = true }, modifier.focusRequester(opener))
    if (showing) AddToListDialog(service, card, cycle) {
        showing = false
        scope.launch { opener.requestFocusWhenReady() }
    }
}

@Composable
internal fun AddToListDialog(service: WatchLists, card: ContentDto?, cycle: FilmOrder?, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var lists by remember { mutableStateOf<List<WatchList>?>(null) }
    var create by remember { mutableStateOf(false) }
    var season by remember { mutableStateOf<Int?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val doneFocus = remember { FocusRequester() }
    val titles = cycle?.listTitles() ?: listOf(checkNotNull(card).listTitle(season))
    val available = card?.takeUnless { it.isFilm }?.seasons.orEmpty().filter { it.episodes.isNotEmpty() }
    // Список хранит номер сезона. За одним S0 могут стоять несколько папок.
    val seasons = available.distinctBy { it.seasonNum }
    val multipleExtras = available.count { it.seasonNum == 0 } > 1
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
        // Запускаем чтение из композиции самого окна, когда оно уже наблюдает за состоянием.
        LaunchedEffect(service) {
            if (lists == null) lists = listOperation({ feedback = it }) { service.lists() }
        }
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
                            val name = if (multipleExtras && s.seasonNum == 0) "Все допматериалы"
                                else s.title.ifBlank { "Сезон ${s.seasonNum}" }
                            FilterChip(name, season == s.seasonNum, { season = s.seasonNum })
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
    var nextPages by remember { mutableStateOf(emptyMap<String, Int>()) }
    var focusIndex by remember { mutableIntStateOf(0) }
    val more = remember { FocusRequester() }
    var series by remember { mutableStateOf<ContentDto?>(null) }
    var seasons by remember { mutableStateOf<List<Int>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val input = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    fun load(pages: Map<String, Int>? = null) {
        if (loading || query.isBlank()) return
        val text = query.trim()
        loading = true
        error = null
        if (pages == null) {
            hits = emptyList()
            nextPages = emptyMap()
        }
        focusIndex = hits.size
        scope.launch {
            val result = listOperation({ error = it }) { service.search(text, pages) }
            if (query.trim() == text && result != null) {
                hits = (hits + result.items).distinctBy { it.sourceSite to it.sourceId }
                nextPages = result.next
                if (nextPages.any { (site, number) -> number == (pages?.get(site) ?: 1) }) {
                    error = "Доступны не все разделы. Нажмите «Показать ещё», чтобы повторить поиск."
                } else if (hits.isEmpty() && nextPages.isEmpty()) error = "Ничего не найдено. Измените запрос."
            }
            loading = false
        }
    }
    fun search() = load()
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
                ListField(query, "Название фильма или сериала", { query = it; hits = emptyList(); nextPages = emptyMap(); error = null },
                    Modifier.focusRequester(input), limit = 240, submit = ::search)
                ActionButton("Найти", ::search, primary = true)
                LaunchedEffect(Unit) { if (initial.isBlank()) input.requestFocusWhenReady() else search() }
                hits.forEachIndexed { i, card ->
                    val label = listOfNotNull(card.title, card.year.takeIf { it > 0 },
                        tv.citylink.app.ui.components.TYPE_LABELS[card.contentType]).joinToString(" · ")
                    ListChoice(label, if (i == focusIndex) Modifier.focusRequester(first) else Modifier) {
                        if (!loading) choose(card)
                    }
                }
                if (nextPages.isNotEmpty()) ListChoice("Показать ещё", Modifier.focusRequester(more)) { load(nextPages) }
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
        LaunchedEffect(loading, s, hits.size, focusIndex) {
            if (!loading) {
                when {
                    s != null || focusIndex < hits.size -> first.requestFocusWhenReady()
                    nextPages.isNotEmpty() -> more.requestFocusWhenReady()
                    hits.isNotEmpty() -> focusIndex = hits.lastIndex
                }
            }
        }
    }
}
