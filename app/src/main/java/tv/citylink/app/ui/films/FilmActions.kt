package tv.citylink.app.ui.films

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.Palette
import tv.citylink.app.ui.phone.LocalPhone

@Composable
internal fun FilmDetailActions(film: ContentDto, onOpen: (ContentDto) -> Unit, tvLayout: Boolean = false) {
    if (!film.isFilm || film.sourceSite != "video" || film.sourceId <= 0) return
    val service = LocalAppContainer.current.backend.filmOrders ?: return
    var suggestion by remember(film.sourceId) { mutableStateOf<FilmSuggestion?>(null) }
    LaunchedEffect(film.sourceId, film.ratingKpId) {
        suggestion = FilmSuggestion(film, service.find(film))
    }
    suggestion?.let {
        val modifier = if (LocalPhone.current) Modifier else Modifier.padding(top = if (tvLayout) 20.dp else 12.dp)
        FilmActions(service, it, fromSearch = false, onOpen = onOpen, modifier = modifier, tvLayout = tvLayout)
    }
}

@Composable
internal fun FilmSearchAction(
    query: String,
    results: List<ContentDto>,
    onOpen: (ContentDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val service = LocalAppContainer.current.backend.filmOrders ?: return
    var suggestion by remember(query) { mutableStateOf<FilmSuggestion?>(null) }
    LaunchedEffect(query, results) { suggestion = service.suggest(query, results) }
    suggestion?.let { FilmActions(service, it, fromSearch = true, onOpen = onOpen, modifier = modifier) }
}

/** Постер и нажатие могут запросить одну часть в любом порядке. Не кешируем неудачу. */
private class PartPreview(private val service: FilmOrders, val part: FilmPart) {
    private val mutex = Mutex()
    var card by mutableStateOf<ContentDto?>(null)
        private set

    suspend fun load(): ContentDto? = mutex.withLock {
        card ?: service.resolve(part)?.also { card = it }
    }
}

@Composable
internal fun FilmActions(
    service: FilmOrders,
    suggestion: FilmSuggestion,
    fromSearch: Boolean,
    onOpen: (ContentDto) -> Unit,
    modifier: Modifier,
    tvLayout: Boolean = false,
) = key(suggestion.anchor.sourceId) {
    val container = LocalAppContainer.current
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val anchor = suggestion.anchor
    var order by remember(suggestion.order) { mutableStateOf(suggestion.order) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<FilmPart?>(null) }
    var missing by remember { mutableStateOf<FilmPart?>(null) }
    val scope = rememberCoroutineScope()
    val opener = remember { FocusRequester() }
    val selected = order
    val current = if (fromSearch) null else selected?.cycle?.part(anchor)
    val index = selected?.movies?.indexOf(current) ?: -1
    val target = selected?.next(current) ?: selected?.movies?.firstOrNull()?.takeIf { index < 0 }
    val phoneDetail = LocalPhone.current && !fromSearch
    val preview = if ((phoneDetail || tvLayout) && target != null) {
        remember(service, target) { PartPreview(service, target) }
    } else null
    if (preview != null) LaunchedEffect(preview) {
        delay(250)
        if (pending == null && missing == null) withTimeoutOrNull(9_000) { preview.load() }
    }
    // Киноцикл поставщика можно определить без AI. Явный запрос пользователя имеет приоритет.
    LaunchedEffect(expanded, anchor.sourceId) {
        if (!fromSearch && !expanded && order == null) {
            delay(650)
            val found = withTimeoutOrNull(9_000) { service.discover(anchor, model = null) }
            if (found != null) order = found
        }
    }
    val button = if (order == null) "Найти все части" else "Все части"
    val openPanel = { expanded = true }
    val choose: (FilmPart) -> Unit = { part ->
        if (pending == null) {
            if (part == current) {
                expanded = false
                scope.launch { opener.requestFocusWhenReady() }
            } else {
                missing = null
                pending = part
            }
        }
    }

    LaunchedEffect(pending) {
        val part = pending ?: return@LaunchedEffect
        val found = withTimeoutOrNull(14_000) {
            if (preview != null && part == preview.part) preview.load() else service.resolve(part)
        }
        pending = null
        if (found == null) {
            missing = part
            expanded = true
        } else {
            onOpen(found)
        }
    }
    val position = if (selected != null && index >= 0) "${index + 1} из ${selected.movies.size}" else null
    val nextLabel = when {
        pending != null && !expanded -> "Ищем в каталоге…"
        index < 0 -> "Начало серии"
        selected?.story == true -> "Дальше по сюжету"
        else -> "Следующая часть"
    }
    if (tvLayout) {
        TvFilmParts(button, position, opener, openPanel, target, nextLabel, preview?.card, choose, modifier)
    } else if (phoneDetail) {
        PhoneFilmParts(
            button, position, opener, openPanel, target, nextLabel, preview?.card, choose, modifier,
        )
    } else Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (fromSearch) {
            val title = if (selected != null) "Все части по порядку  ·  ${filmCount(selected.movies.size)}" else button
            val subtitle = selected?.let { "Сначала — ${it.movies.first().label}  ·  ${it.movies.first().year}" }
                ?: "Проверить порядок просмотра"
            FilmButton(title, subtitle, openPanel, Modifier.weight(1f).focusRequester(opener), list = true)
        } else {
            FilmButton(
                if (position != null) "$button  ·  $position" else button,
                null, openPanel, Modifier.focusRequester(opener), list = true,
            )
            if (target != null) {
                FilmButton(nextLabel, target.label, { choose(target) }, Modifier.weight(1f, fill = false))
            } else if (selected != null) {
                Text("Последняя часть", style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim)
            }
        }
    }

    if (expanded) {
        FilmPanel(
            service, anchor, current, order, settings.showAiReviews, pending, missing,
            ai = container.backend.aiReviews, defaultModel = settings.aiModel,
            onOrder = { updated ->
                order = updated
                // Смена экрана сразу после выбора не должна отменить запись настройки.
                container.appScope.launch { service.saveOrder(updated) }
            },
            onChoose = choose,
            addToList = { tv.citylink.app.ui.lists.AddToListButton(cycle = it) },
            onDismiss = {
                pending = null
                missing = null
                expanded = false
                scope.launch { opener.requestFocusWhenReady() }
            },
        )
    }
}

internal fun filmCount(n: Int): String = "$n " + when {
    n % 100 in 11..14 -> "фильмов"
    n % 10 == 1 -> "фильм"
    n % 10 in 2..4 -> "фильма"
    else -> "фильмов"
}

@Composable
private fun FilmButton(
    title: String,
    subtitle: String?,
    click: () -> Unit,
    modifier: Modifier,
    list: Boolean = false,
) {
    Surface(
        onClick = click,
        modifier = modifier.onTouchClick(click),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.025f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (list) Color(0xFF20372B) else Palette.Card,
            contentColor = if (list) Color(0xFFB9EDC6) else Palette.Text,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
        ),
    ) {
        Row(
            Modifier.heightIn(min = 46.dp).padding(horizontal = 15.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (list) Icon(Icons.AutoMirrored.Filled.List, null, Modifier.size(22.dp))
            Column(Modifier.weight(1f, fill = false)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = if (LocalPhone.current) 3 else if (list && subtitle != null) 2 else 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (subtitle != null) Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(18.dp))
        }
    }
}
