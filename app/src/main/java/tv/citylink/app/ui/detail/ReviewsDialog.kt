package tv.citylink.app.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.*
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import tv.citylink.app.data.Review
import tv.citylink.app.data.ReviewState
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.Badge
import tv.citylink.app.ui.components.isTelevision
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.Palette
import tv.citylink.app.ui.phone.LocalPhone
import java.util.Locale

@Composable
internal fun ReviewsButton(count: Int?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.onTouchClick(onClick),
        colors = ButtonDefaults.colors(
            containerColor = Palette.Card, contentColor = Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
        ),
        scale = ButtonDefaults.scale(focusedScale = 1.06f),
    ) {
        Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(18.dp))
        Spacer(Modifier.width(7.dp))
        Text("Отзывы", style = MaterialTheme.typography.titleMedium)
        if (count != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                count.toString(), style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.background(Palette.TextDim.copy(alpha = .24f), CircleShape)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
internal fun Likes(count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.ThumbUp, "Нравится", Modifier.size(16.dp), tint = Palette.TextDim)
        Text(count.toString(), style = MaterialTheme.typography.titleMedium, color = Palette.TextDim)
    }
}

@Composable
internal fun ReviewsDialog(
    content: ContentDto,
    poster: String?,
    state: ReviewState,
    onMore: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tv = isTelevision()
    var full by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf<Long?>(null) }
    val start = remember { FocusRequester() }
    val close = remember { FocusRequester() }
    val list = rememberLazyListState()
    val hasRows = state.items.isNotEmpty()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().then(if (LocalPhone.current) Modifier.safeDrawingPadding() else Modifier)) {
            val wide = maxWidth >= 820.dp
            val large = wide && full
            val compact = maxHeight < 630.dp || maxWidth < 950.dp
            val inset = if (compact) 22.dp else 42.dp
            val width = when {
                !wide -> maxWidth
                large -> maxWidth * .72f
                else -> (maxWidth * .55f).coerceAtLeast(620.dp)
            }
            val posterWidth = maxWidth - width
            if (large) {
                Box(Modifier.fillMaxSize().background(Palette.Bg)) {
                    if (poster != null) AsyncImage(
                        poster, null, Modifier.fillMaxSize().alpha(.12f), contentScale = ContentScale.Crop,
                    )
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Palette.Bg))))
                    ReviewPoster(content, poster, state.likes, Modifier.width(posterWidth).padding(inset))
                }
            } else if (wide) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .30f))
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } })
            }
            Column(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(width)
                    .background(if (large) Color.Transparent else Palette.Surface)
                    .padding(horizontal = inset, vertical = if (compact) 16.dp else 29.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Отзывы", color = Palette.Text, style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displaySmall)
                            state.count?.let {
                                Text(
                                    it.toString(), color = Palette.Text, style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.background(Palette.CardFocused, CircleShape)
                                        .padding(horizontal = 11.dp, vertical = 4.dp),
                                )
                            }
                        }
                        val allSeasons = content.seasons.size > 1 || content.contentType == "series"
                        val subtitle = when {
                            !allSeasons -> content.title
                            large -> "Все сезоны"
                            else -> "${content.title} · Все сезоны"
                        }
                        Text(subtitle, style = MaterialTheme.typography.titleMedium, color = Palette.TextDim,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                    if (wide) {
                        HeaderButton(
                            if (large) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            if (large) "Свернуть в панель" else "На весь экран",
                            onClick = { full = !full },
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    HeaderButton(Icons.Default.Close, "Закрыть отзывы", Modifier.focusRequester(close), onDismiss)
                }

                Spacer(Modifier.height(if (compact) 12.dp else 24.dp))
                if (hasRows) {
                    BoxWithConstraints(
                        Modifier.weight(1f).fillMaxWidth().onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionRight -> { if (wide) full = true; true }
                                Key.DirectionLeft -> {
                                    if (e.nativeKeyEvent.repeatCount == 0) {
                                        if (large) full = false else onDismiss()
                                    }
                                    true
                                }
                                else -> false
                            }
                        },
                    ) {
                        val maxText = (maxHeight - 135.dp).coerceAtLeast(80.dp)
                        LazyColumn(
                            state = list,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(4.dp),
                        ) {
                            itemsIndexed(state.items, key = { _, review -> review.id }) { index, review ->
                                ReviewRow(
                                    review, large, compact, maxText,
                                    expanded = review.id == expanded,
                                    onToggle = {
                                        selected = index
                                        expanded = if (expanded == review.id) null else review.id
                                    },
                                    onFocus = {
                                        if (selected != index) expanded = null
                                        selected = index
                                    },
                                    modifier = if (index == 0) Modifier.focusRequester(start) else Modifier,
                                )
                            }
                            if (state.loading || state.error != null) item(key = "more") {
                                ReviewStatus(state, onMore)
                            }
                        }
                        ReviewScrollbar(list, Modifier.align(Alignment.CenterEnd).offset(x = inset / 2))
                    }
                } else {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        ReviewStatus(state, onMore, Modifier.focusRequester(start))
                    }
                }
                if (tv && hasRows) {
                    Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .13f)))
                    Row(
                        Modifier.fillMaxWidth().padding(top = if (compact) 10.dp else 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val resize = when { large -> "← В панель     "; wide -> "→ Крупнее     "; else -> "" }
                        Text("↑ ↓  Листать     ${resize}↩ Назад", color = Palette.TextDim,
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        val total = state.count?.takeIf { it >= state.items.size }
                        Text(if (total != null) "${selected + 1} из $total" else "${selected + 1}",
                            color = Palette.TextDim, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        // Фокус переносим только при первой загрузке или повторе, но не при добавлении страниц.
        LaunchedEffect(hasRows, !hasRows && state.error != null) {
            (if (hasRows || state.error != null) start else close).requestFocusWhenReady()
        }
        LaunchedEffect(state.items.size, state.hasMore, state.error) {
            if (state.hasMore && state.error == null) {
                snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                    .first { it >= state.items.size - 5 }
                onMore()
            }
        }
    }
}

@Composable
internal fun HeaderButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick, modifier = modifier.size(46.dp).onTouchClick(onClick),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Palette.CardFocused, contentColor = Palette.Text,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(24.dp)) }
    }
}

@Composable
private fun ReviewPoster(content: ContentDto, poster: String?, likes: Int?, modifier: Modifier) {
    Column(modifier) {
        if (poster != null) AsyncImage(
            poster, null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3).clip(RoundedCornerShape(10.dp)),
        )
        Spacer(Modifier.height(18.dp))
        Text(content.title, color = Palette.Text, style = MaterialTheme.typography.headlineMedium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (content.originalTitle.isNotEmpty() && content.originalTitle != content.title) {
            Text(content.originalTitle, color = Palette.TextDim, style = MaterialTheme.typography.titleLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (content.ratingKp > 0) Badge("КП ${"%.1f".format(Locale.US, content.ratingKp)}", Palette.AccentDim)
            if (content.ratingImdb > 0) Badge("IMDb ${"%.1f".format(Locale.US, content.ratingImdb)}", Color(0xFF8D6E00))
            likes?.let { Likes(it) }
        }
    }
}

@Composable
private fun ReviewStatus(state: ReviewState, onMore: () -> Unit, button: Modifier = Modifier) {
    Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val label = when {
            state.loading -> "Загружаем отзывы…"
            state.error != null -> "Не удалось загрузить отзывы"
            else -> "Пока нет отзывов"
        }
        Text(label, color = Palette.TextDim, style = MaterialTheme.typography.titleLarge)
        if (state.error != null) {
            Spacer(Modifier.height(14.dp))
            ActionButton("Повторить", onClick = onMore, modifier = button)
        }
    }
}

@Composable
private fun ReviewRow(
    review: Review,
    large: Boolean,
    compact: Boolean,
    maxText: Dp,
    expanded: Boolean,
    onToggle: () -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier,
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var overflow by remember(review.text) { mutableStateOf(false) }
    val toggle = { if (expanded || overflow) onToggle() }
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = toggle,
        modifier = modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onFocus() }
            .onTouchClick(toggle).onPreviewKeyEvent { e ->
                if (!expanded || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val direction = when {
                    e.key == Key.DirectionDown && scroll.canScrollForward -> 1
                    e.key == Key.DirectionUp && scroll.canScrollBackward -> -1
                    else -> return@onPreviewKeyEvent false
                }
                scope.launch { scroll.scrollBy(scroll.viewportSize * .7f * direction) }
                true
            },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Palette.CardFocused),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = shape)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(Modifier.padding(horizontal = if (compact) 14.dp else 22.dp, vertical = if (compact) 12.dp else 18.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 17.dp)) {
            val colors = listOf(Color(0xFF73509E), Color(0xFF376184), Color(0xFF2C7269), Color(0xFF985742))
            Box(
                Modifier.size(if (compact) 38.dp else 48.dp).clip(CircleShape)
                    .background(colors[Math.floorMod(review.author.hashCode(), colors.size)]),
                contentAlignment = Alignment.Center,
            ) {
                Text(review.author.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = Color.White)
                if (review.avatar != null) AsyncImage(review.avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(review.author, fontWeight = FontWeight.SemiBold, fontSize = if (compact) 16.sp else 19.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = Palette.Text, modifier = Modifier.weight(1f))
                    Text(review.date, color = Color(0xFFB7B7C2), fontSize = if (compact) 13.sp else 16.sp)
                }
                Spacer(Modifier.height(6.dp))
                val size = when { large && compact -> 20; large -> 24; compact -> 17; else -> 21 }
                Text(
                    review.text, fontSize = size.sp, lineHeight = (size * 1.39f).sp, color = Palette.Text,
                    maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow },
                    modifier = if (expanded) Modifier.heightIn(max = maxText).verticalScroll(scroll) else Modifier,
                )
                if (overflow || expanded) {
                    Spacer(Modifier.height(8.dp))
                    Text(if (expanded) "Свернуть" else "Читать целиком", color = Color(0xFF87D889),
                        style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
    LaunchedEffect(expanded) { if (!expanded) scroll.scrollTo(0) }
}

@Composable
private fun ReviewScrollbar(list: androidx.compose.foundation.lazy.LazyListState, modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier.fillMaxHeight().width(3.dp)) {
        val layout = list.layoutInfo
        val visible = layout.visibleItemsInfo.size
        val total = layout.totalItemsCount
        if (total <= visible || visible == 0) return@Canvas
        val height = size.height * visible / total
        val y = (size.height - height) * list.firstVisibleItemIndex / (total - visible)
        drawRect(Color.White.copy(alpha = .09f))
        drawRect(Palette.TextDim, androidx.compose.ui.geometry.Offset(0f, y),
            androidx.compose.ui.geometry.Size(size.width, height))
    }
}
