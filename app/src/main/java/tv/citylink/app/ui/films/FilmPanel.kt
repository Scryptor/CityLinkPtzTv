package tv.citylink.app.ui.films

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.*
import kotlinx.coroutines.withTimeoutOrNull
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.settings.AiModelPicker
import tv.citylink.app.ui.theme.Palette
import tv.citylink.app.ui.phone.LocalPhone

@Composable
internal fun FilmPanel(
    service: FilmOrders,
    anchor: ContentDto,
    current: FilmPart?,
    order: FilmOrder?,
    useAi: Boolean,
    pending: FilmPart?,
    missing: FilmPart?,
    onOrder: (FilmOrder) -> Unit,
    onChoose: (FilmPart) -> Unit,
    onDismiss: () -> Unit,
    addToList: (@Composable (FilmOrder) -> Unit)? = null,
    ai: AiReviews? = null,
    defaultModel: AiModel = AiModel.ULTRA,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var model by remember { mutableStateOf(defaultModel) }
    var choosing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val close = remember { FocusRequester() }
    val retry = remember { FocusRequester() }
    LaunchedEffect(attempt) {
        if (order != null) return@LaunchedEffect
        failed = false
        message = null
        val selected = model.takeIf { useAi }
        val found = try {
            withTimeoutOrNull(if (selected?.provider == AiProvider.CLOUD) 160_000L else 55_000L) {
                service.discover(anchor, selected)
            }
        } catch (e: AiReviewError) {
            message = if (e.needsKey) "Проверьте ключ в настройках AI или выберите другую модель." else e.explanation
            null
        }
        if (found != null) onOrder(found) else failed = true
    }
    if (choosing && ai != null) AiModelPicker(ai, model, "Повторить поиск", onDismiss = { choosing = false }) {
        choosing = false
        model = it
        attempt++
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.fillMaxSize().onTouchClick(onDismiss))
            Column(
                Modifier.widthIn(max = 570.dp).fillMaxSize().background(Palette.Surface)
                    .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 26.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Все части", style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
                        if (order != null) Text(
                            "${order.cycle.name}  ·  ${filmCount(order.movies.size)}",
                            style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (order != null && !LocalPhone.current) addToList?.invoke(order)
                    IconButton(onClick = onDismiss, modifier = Modifier.focusRequester(close).onTouchClick(onDismiss)) {
                        Icon(Icons.Filled.Close, "Закрыть список")
                    }
                }
                when {
                    order != null -> {
                        if (LocalPhone.current) addToList?.invoke(order)
                        if (missing != null || pending != null) {
                            Text(
                                if (pending != null) "Ищем в каталоге…"
                                else "«${missing?.label}» сейчас не удалось найти. Выберите фильм, чтобы повторить поиск.",
                                style = MaterialTheme.typography.bodyMedium, color = Palette.Text,
                            )
                        }
                        FilmRows(service, order, current, missing, onOrder, onChoose)
                    }
                    failed -> {
                        LaunchedEffect(Unit) { retry.requestFocusWhenReady() }
                        Text(message ?: "Не удалось подтвердить другие части этого фильма в каталоге.",
                            style = MaterialTheme.typography.titleMedium, color = Palette.Text)
                        ActionButton("Повторить поиск", { attempt++ }, Modifier.focusRequester(retry))
                        if (useAi && ai != null) ActionButton(model.label, { choosing = true })
                    }
                    else -> {
                        LaunchedEffect(Unit) { close.requestFocusWhenReady() }
                        Text("Ищем части и проверяем порядок…", color = Palette.Text)
                        if (useAi && ai != null) Text(model.label, color = Palette.TextDim)
                    }
                }
            }
        }
    }
}

@Composable
private fun FilmRows(
    service: FilmOrders,
    order: FilmOrder,
    current: FilmPart?,
    missing: FilmPart?,
    onOrder: (FilmOrder) -> Unit,
    onChoose: (FilmPart) -> Unit,
) {
    val cycle = order.cycle
    var watched by remember(cycle.id) { mutableStateOf(emptySet<Int>()) }
    var available by remember(cycle.id) { mutableStateOf<Set<Int>?>(null) }
    var showExtras by rememberSaveable(cycle.id) { mutableStateOf(current in cycle.extras) }
    var last by rememberSaveable(cycle.id) { mutableStateOf(current?.kp) }
    val focus = remember(cycle.id) { cycle.parts.associate { it.kp to FocusRequester() } }
    val initial = focus.getValue(last ?: order.movies.first().kp)
    LaunchedEffect(cycle.id) { watched = service.watched(cycle) }
    LaunchedEffect(cycle.id) { available = service.available(cycle) }
    LaunchedEffect(cycle.id) { initial.requestFocusWhenReady() }
    val releaseTab = remember { FocusRequester() }
    val storyTab = remember { FocusRequester() }
    if (cycle.chronology.isNotEmpty()) {
        val target = focus.getValue(current?.takeIf { it in order.movies || showExtras }?.kp ?: order.movies.first().kp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip("По дате выхода", !order.story, { onOrder(cycle.ordered(false)) }, Modifier.focusRequester(releaseTab).focusProperties { down = target })
            FilterChip("По сюжету", order.story, { onOrder(cycle.ordered(true)) }, Modifier.focusRequester(storyTab).focusProperties { down = target })
        }
    } else {
        val source = when (cycle.source) {
            OrderSource.GUIDE -> "По дате выхода"
            OrderSource.CATALOG -> "По дате выхода  ·  Найдено в Ситилинке"
            OrderSource.AI -> "По дате выхода  ·  AI и каталог Ситилинка"
        }
        Text(source, color = Palette.TextDim, style = MaterialTheme.typography.bodyMedium)
    }
    val select: (FilmPart) -> Unit = { last = it.kp; onChoose(it) }
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        @Composable fun movie(part: FilmPart, number: Int?) {
            val find = part == missing || available?.contains(part.kp) == false
            FilmLine(part, number, part == current, part.kp in watched, find && part != current,
                { select(part) }, Modifier.focusRequester(focus.getValue(part.kp)).focusProperties {
                    if (number == 1 && cycle.chronology.isNotEmpty()) up = if (order.story) storyTab else releaseTab
                })
        }
        order.movies.forEachIndexed { i, part -> key(part.kp) { movie(part, i + 1) } }
        if (cycle.extras.isNotEmpty()) {
            val toggle = { showExtras = !showExtras }
            FilmSurface(toggle, false, Modifier.padding(top = 4.dp)) {
                Text("Дополнительно", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(if (showExtras) "Скрыть" else "+${cycle.extras.size}", style = MaterialTheme.typography.labelLarge)
            }
            if (showExtras) cycle.extras.forEach { part -> key(part.kp) { movie(part, null) } }
        }
    }
}

@Composable
private fun FilmLine(
    part: FilmPart,
    number: Int?,
    current: Boolean,
    watched: Boolean,
    find: Boolean,
    click: () -> Unit,
    modifier: Modifier,
) {
    FilmSurface(click, current, modifier) {
        Text(number?.toString() ?: "·", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(23.dp))
        Text(part.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(part.year.toString(), style = MaterialTheme.typography.bodyMedium)
        if (watched) Icon(Icons.Filled.Check, "Просмотрено", Modifier.size(17.dp))
        if (current || find) Text(if (current) "Здесь" else "Найти", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun FilmSurface(click: () -> Unit, current: Boolean, modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Surface(
        onClick = click,
        modifier = modifier.fillMaxWidth().onTouchClick(click),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (current) Color(0xFF22452E) else Palette.Card,
            contentColor = if (current) Color(0xFFC4F4CB) else Palette.Text,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 37.dp).padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}
