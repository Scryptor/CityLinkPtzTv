package tv.citylink.app.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.citylink.app.data.*
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.detail.formatTime
import tv.citylink.app.ui.nav.Player
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.theme.Palette

/** Запрашиваем только сериалы в видимой части списка. Открытие карточки и запуск — отдельные действия. */
@Composable
internal fun SeriesInList(
    row: WatchEntry,
    service: WatchLists,
    restoreEpisode: Int,
    play: (Player) -> Unit,
    heading: @Composable (Modifier) -> Unit,
) {
    val item = row.item
    var generation by remember { mutableIntStateOf(0) }
    var episodes by remember(item.key) { mutableStateOf<ListEpisodes?>(null) }
    var loading by remember(item.key) { mutableStateOf(true) }
    val header = remember { FocusRequester() }
    val target = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var headerFocused by remember { mutableStateOf(false) }
    var pending by remember { mutableIntStateOf(restoreEpisode) }
    var selectedId by remember { mutableIntStateOf(restoreEpisode) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { generation++ }
    LaunchedEffect(service, item.key, generation) {
        if (generation == 0) return@LaunchedEffect
        loading = true
        // При быстром листании не заполняем очередь запросами уже скрытых строк.
        delay(120)
        episodes = listOperation({}) { service.open(item)?.let(item::episodesForList) }
        loading = false
    }
    val data = episodes
    val index = data?.items?.indexOfFirst { it.id == selectedId }?.takeIf { it >= 0 } ?: data?.resumeIndex ?: 0
    val scroll = rememberLazyListState()
    suspend fun selectEpisode() {
        if (scroll.layoutInfo.visibleItemsInfo.none { it.index == index }) scroll.scrollToItem(index)
        if (headerFocused) target.requestFocusWhenReady()
    }
    LaunchedEffect(data, headerFocused) {
        if (data == null) return@LaunchedEffect
        if (pending != 0 && headerFocused) {
            pending = 0
            selectEpisode()
        } else if (scroll.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            scroll.scrollToItem(index)
        }
    }

    val showStrip = data == null || item.site == "serial" || item.season != null || data.items.size > 1
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Palette.Surface)) {
        heading(Modifier.focusRequester(header).onFocusChanged {
            if (headerFocused && !it.isFocused) pending = 0
            headerFocused = it.isFocused
        }.onPreviewKeyEvent { e ->
            if (showStrip && data != null && e.key == Key.DirectionDown && e.type == KeyEventType.KeyDown) {
                scope.launch { selectEpisode() }
                true
            } else false
        })
        if (showStrip) Column(
            Modifier.fillMaxWidth().padding(start = 13.dp, end = 13.dp, top = 6.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            when {
                data != null -> {
                    val selected = data.items[index]
                    val hint = buildString {
                        if (data.multipleSeasons) append("Сезон ${selected.season} · ")
                        append(selected.caption)
                        if (selected.positionSec > 0) append(" · ${formatTime(selected.positionSec)}")
                    }
                    if (LocalPhone.current) {
                        Text("Просмотрено ${data.completed} из ${data.items.size}", color = Palette.TextDim,
                            style = MaterialTheme.typography.bodyMedium)
                        Text(hint, color = Palette.Text, style = MaterialTheme.typography.labelLarge,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Просмотрено ${data.completed} из ${data.items.size}", color = Palette.TextDim,
                            style = MaterialTheme.typography.bodyMedium)
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                            Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Palette.Text,
                                style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val gap = 6.dp
                        val width = ((maxWidth + gap) / data.items.size - gap)
                            .coerceIn(if (data.multipleSeasons) 76.dp else if (LocalPhone.current) 48.dp else 44.dp, 82.dp)
                        LazyRow(Modifier.fillMaxWidth(), state = scroll, horizontalArrangement = Arrangement.spacedBy(gap)) {
                            itemsIndexed(data.items, key = { _, ep -> ep.id }) { i, ep ->
                                val description = if (data.multipleSeasons) "${item.label}, сезон ${ep.season}" else item.label
                                EpisodeButton(
                                    ep, ep.label(data.multipleSeasons), "$description, серия ${ep.number}",
                                    i == data.resumeIndex,
                                    Modifier.width(width).then(if (i == index) Modifier.focusRequester(target) else Modifier)
                                        .focusProperties { up = header }
                                        .onFocusChanged { if (it.isFocused) selectedId = ep.id },
                                ) { play(Player(data.contentId, ep.id, row.id)) }
                            }
                        }
                    }
                }
                loading -> Box(Modifier.fillMaxWidth().height(65.dp), contentAlignment = Alignment.CenterStart) {
                    Text("Загрузка серий…", color = Palette.TextDim, style = MaterialTheme.typography.bodyMedium)
                }
                else -> ListChoice("Повторить загрузку серий") {
                    header.requestFocus()
                    generation++
                }
            }
        }
    }
}

@Composable
private fun EpisodeButton(
    episode: ListEpisode,
    label: String,
    description: String,
    next: Boolean,
    modifier: Modifier,
    play: () -> Unit,
) {
    val status = when {
        episode.positionSec > 0 -> "Продолжить с ${formatTime(episode.positionSec)}"
        episode.watched -> "Просмотрено"
        next -> "Далее"
        else -> "Не просмотрено"
    }
    Surface(
        onClick = play,
        modifier = modifier.height(if (LocalPhone.current) 48.dp else 40.dp).onTouchClick(play).semantics {
            contentDescription = description
            stateDescription = status
        },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = when {
                next -> Palette.AccentDim
                episode.watched -> Color(0xFF203929)
                else -> Palette.CardFocused
            },
            contentColor = if (episode.watched && !next) Color(0xFFBCE8C2) else Palette.Text,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (next) Icon(Icons.Default.PlayArrow, null, Modifier.size(14.dp))
                else if (episode.watched) Icon(Icons.Default.Check, null, Modifier.size(14.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
            if (episode.positionSec > 0 && episode.durationSec > 0) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(
                    (episode.positionSec.toFloat() / episode.durationSec).coerceIn(0f,1f)
                ).height(3.dp).background(Palette.Accent))
            }
        }
    }
}
