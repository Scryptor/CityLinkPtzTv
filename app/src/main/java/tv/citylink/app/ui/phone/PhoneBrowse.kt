package tv.citylink.app.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.first
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.Badge
import tv.citylink.app.ui.components.SkeletonBox
import tv.citylink.app.ui.components.cardBadges
import tv.citylink.app.ui.components.cardKey
import tv.citylink.app.ui.theme.Palette

private val posterShape = RoundedCornerShape(13.dp)

internal fun posterColumns(widthDp: Int): Int = ((widthDp - 20) / 148).coerceIn(1, 4)

@Composable
internal fun PhonePoster(
    item: ContentDto,
    url: String?,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val badges = remember(item) { cardBadges(item) }
    Column(modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick,
        role = Role.Button)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(posterShape).background(Palette.Card)) {
            AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            (badges.rating ?: badges.userRating)?.let {
                Badge(it, if (badges.rating != null) Palette.AccentDim else Palette.Purple, Modifier.padding(7.dp))
            }
            badges.quality?.let { Badge(it, Color(0xC4000000), Modifier.align(Alignment.TopEnd).padding(7.dp)) }
            badges.episode?.let { Badge(it, Color(0xCC000000), Modifier.align(Alignment.BottomStart).padding(8.dp)) }
            badges.newEpisodes?.let { Badge(it, Palette.AccentDim, Modifier.align(Alignment.BottomEnd).padding(8.dp)) }
            badges.progress?.let { ProgressLine(it, Modifier.align(Alignment.BottomStart)) }
        }
        Text(item.title, Modifier.padding(top = 7.dp), color = Palette.Text, fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (badges.meta.isNotEmpty()) Text(badges.meta, color = Palette.TextDim, fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ProgressLine(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(.20f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(PhoneGreen))
    }
}

@Composable
internal fun <T> PhoneTabs(
    options: List<Pair<T, String>>,
    current: T,
    select: (T) -> Unit,
) {
    val activeIndex = options.indexOfFirst { it.first == current }.coerceAtLeast(0)
    val list = rememberLazyListState()
    LaunchedEffect(activeIndex) {
        val layout = list.layoutInfo
        if (layout.visibleItemsInfo.none { it.index == activeIndex && it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset }) {
            list.scrollToItem(activeIndex)
        }
    }
    LazyRow(
        state = list,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(options) { (id, label) ->
            val active = current == id
            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp))
                .semantics { selected = active }.clickable(role = Role.Tab) { select(id) },
                contentAlignment = Alignment.Center) {
                Text(label, Modifier.background(if (active) PhoneGreen.copy(.15f) else Palette.Card, RoundedCornerShape(20.dp))
                    .padding(horizontal = 15.dp, vertical = 8.dp),
                    color = if (active) PhoneGreen else Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
internal fun PhoneGrid(
    cards: List<ContentDto>,
    loadMore: () -> Unit,
    open: (ContentDto) -> Unit,
    error: String? = null,
    retry: () -> Unit = {},
    state: LazyGridState = rememberLazyGridState(),
    showLoadMore: Boolean = false,
) {
    val container = LocalAppContainer.current
    val unique = remember(cards) { cards.distinctBy { it.cardKey() } }
    val onEnd by rememberUpdatedState(loadMore)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = posterColumns(maxWidth.value.toInt())
        LaunchedEffect(state, unique.size, columns) {
            snapshotFlow {
                state.canScrollBackward &&
                    (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= unique.size - columns * 2
            }.first { it }
            onEnd()
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns), state = state, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(unique, key = { it.cardKey() }) { card ->
                PhonePoster(card, container.thumbUrl(card.sourceSite, card.imageHash)) { open(card) }
            }
            if (error != null) item(span = { GridItemSpan(maxLineSpan) }) {
                PhoneMessage(error, "Повторить", retry)
            } else if (showLoadMore) item(span = { GridItemSpan(maxLineSpan) }) {
                // Неполная выдача может помещаться на экране без прокрутки.
                PhoneButton("Показать ещё", Modifier.fillMaxWidth(), onClick = loadMore)
            }
        }
    }
}

@Composable
internal fun PhoneLoading() {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2), modifier = Modifier.fillMaxSize(), userScrollEnabled = false,
        contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(4) { SkeletonBox(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) }
    }
}
