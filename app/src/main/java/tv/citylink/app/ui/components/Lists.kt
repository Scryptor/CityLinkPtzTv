package tv.citylink.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import kotlinx.coroutines.flow.first
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.theme.Insets
import tv.citylink.app.ui.theme.Palette

/**
 * Скролл к фокусу «с якорем»: сфокусированный элемент держится на [leading] от
 * начала (а не прижимается к краю, как по умолчанию) — привычное TV-поведение.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PivotScroll(leading: Dp, keepVisible: Boolean = false, content: @Composable () -> Unit) {
    val px = with(LocalDensity.current) { leading.toPx() }
    val spec = remember(px, keepVisible) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                if (keepVisible && offset >= 0 && offset + size <= containerSize) return 0f
                val target = if (size + px > containerSize) containerSize - size else px
                return offset - target
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

@Composable
private fun rememberPreloader(items: List<ContentDto>): (Int) -> Unit {
    val container = LocalAppContainer.current
    val ctx = LocalPlatformContext.current
    return remember(items) {
        { index ->
            val loader = SingletonImageLoader.get(ctx)
            for (i in index + 1..minOf(index + 6, items.lastIndex)) {
                val it = items[i]
                container.thumbUrl(it.sourceSite, it.imageHash)?.let { url ->
                    loader.enqueue(ImageRequest.Builder(ctx).data(url).build())
                }
            }
        }
    }
}

@Composable
fun ContentRow(
    title: String,
    items: List<ContentDto>,
    onItemClick: (ContentDto) -> Unit,
    modifier: Modifier = Modifier,
    onItemFocus: (ContentDto) -> Unit = {},
    onLongClick: ((ContentDto) -> Unit)? = null,
    onNearEnd: () -> Unit = {},
    focusKey: String? = null,
    rowKey: String = title,
) {
    val unique = remember(items) { items.distinctBy { it.cardKey() } }
    val preload = rememberPreloader(unique)
    val list = rememberLazyListState()
    val onEnd by rememberUpdatedState(onNearEnd)
    // При прокрутке пальцем фокус не переходит с карточки на карточку.
    LaunchedEffect(list, unique.size) {
        snapshotFlow {
            list.canScrollBackward && (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= unique.size - 3
        }.first { it }
        onEnd()
    }
    Column(modifier) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            color = Palette.Text,
            modifier = Modifier.padding(start = Insets.Horizontal, bottom = 4.dp),
        )
        PivotScroll(Insets.Horizontal) {
            LazyRow(
                state = list,
                modifier = Modifier.focusRestorer(),
                contentPadding = PaddingValues(horizontal = Insets.Horizontal, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                itemsIndexed(unique, key = { _, it -> it.cardKey() }) { i, item ->
                    PosterCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        onLongClick = onLongClick?.let { { it(item) } },
                        onFocus = {
                            onItemFocus(item)
                            preload(i)
                            if (i >= unique.size - 5) onNearEnd()
                        },
                        requestFocus = focusKey != null && focusKey == rowFocusKey(rowKey, item),
                    )
                }
            }
        }
    }
}

/** Ключ фокуса карточки в ряду: один тайтл бывает в нескольких рядах главной. */
fun rowFocusKey(rowKey: String, item: ContentDto) = "$rowKey/${item.cardKey()}"

@Composable
fun ContentGrid(
    items: List<ContentDto>,
    onItemClick: (ContentDto) -> Unit,
    modifier: Modifier = Modifier,
    columns: Int = 6,
    state: LazyGridState = rememberLazyGridState(),
    onItemFocus: (ContentDto) -> Unit = {},
    onNearEnd: () -> Unit = {},
    focusKey: String? = null,
    keepHighlightKey: String? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = Insets.Horizontal, vertical = 16.dp),
    onLongClick: (() -> Unit)? = null,
) {
    val unique = remember(items) { items.distinctBy { it.cardKey() } }
    val preload = rememberPreloader(unique)
    val onEnd by rememberUpdatedState(onNearEnd)
    LaunchedEffect(state, unique.size, columns) {
        snapshotFlow {
            state.canScrollBackward && (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= unique.size - columns
        }.first { it }
        onEnd()
    }
    PivotScroll(120.dp) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = state,
            modifier = modifier.focusRestorer(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            itemsIndexed(unique, key = { _, it -> it.cardKey() }) { i, item ->
                PosterCard(
                    item = item,
                    onClick = { onItemClick(item) },
                    onFocus = {
                        onItemFocus(item)
                        preload(i + columns - 1)
                        if (i >= unique.size - columns * 2) onNearEnd()
                    },
                    requestFocus = focusKey != null && focusKey == item.cardKey(),
                    keepHighlight = keepHighlightKey != null && keepHighlightKey == item.cardKey(),
                    width = null,
                    onLongClick = onLongClick,
                )
            }
        }
    }
}
