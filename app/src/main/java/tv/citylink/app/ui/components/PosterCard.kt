package tv.citylink.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.CardScale
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.theme.Palette

val CARD_WIDTH = 150.dp
private val shape = RoundedCornerShape(8.dp)

/** Стабильный ключ карточки: у результатов каталога/поиска id == 0. */
fun ContentDto.cardKey(): String = if (id > 0) "id:$id" else "src:$sourceSite:$sourceId"

@Composable
fun PosterCard(
    item: ContentDto,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onFocus: () -> Unit = {},
    requestFocus: Boolean = false,
    keepHighlight: Boolean = false,
    width: Dp? = CARD_WIDTH,
) {
    val container = LocalAppContainer.current
    val interaction = remember { MutableInteractionSource() }
    val hasFocus by interaction.collectIsFocusedAsState()
    val focused = hasFocus || keepHighlight
    val focusProgress = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(160),
        label = "posterFocus",
    )
    val badges = remember(item) { cardBadges(item) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(hasFocus) { if (hasFocus) onFocus() }
    if (requestFocus) LaunchedEffect(Unit) { focusRequester.requestFocusWhenReady() }

    Column(
        modifier.then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .onTouchClick(
                onClick = { onFocus(); onClick() },
                onLongClick = onLongClick?.let { action -> { onFocus(); action() } },
            ),
    ) {
        Card(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                // Увеличиваем постер с рамкой только при отрисовке. Так верхняя
                // граница фокуса для PivotScroll остаётся на месте при смене карточки.
                .drawWithContent {
                    val zoom = 1f + minOf(0.04f, 12.dp.toPx() / size.height.coerceAtLeast(1f)) * focusProgress.value
                    scale(zoom, pivot = Offset(size.width / 2f, size.height)) {
                        this@drawWithContent.drawContent()
                    }
                }
                .then(if (focused) Modifier.border(3.dp, Color.White, shape) else Modifier)
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { e ->
                    // Кнопка Menu на пульте = долгое нажатие
                    if (onLongClick != null && e.key == Key.Menu && e.type == KeyEventType.KeyUp) {
                        onLongClick(); true
                    } else false
                },
            interactionSource = interaction,
            shape = CardDefaults.shape(shape),
            scale = CardScale.None,
            border = CardDefaults.border(focusedBorder = Border.None),
            colors = CardDefaults.colors(containerColor = Palette.Card),
        ) {
            Box(Modifier.fillMaxSize()) {
                val url = container.thumbUrl(item.sourceSite, item.imageHash)
                if (url != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalPlatformContext.current).data(url).build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                val topLeft = badges.rating ?: badges.userRating
                if (topLeft != null) {
                    Badge(
                        topLeft,
                        if (badges.rating != null) Palette.AccentDim else Palette.Purple,
                        Modifier.align(Alignment.TopStart).padding(6.dp),
                    )
                }
                badges.quality?.let { Badge(it, Color(0xCC000000), Modifier.align(Alignment.TopEnd).padding(6.dp)) }
                badges.episode?.let { Badge(it, Color(0xCC000000), Modifier.align(Alignment.BottomStart).padding(6.dp, 6.dp, 6.dp, 10.dp)) }
                badges.newEpisodes?.let { Badge(it, Palette.Accent, Modifier.align(Alignment.BottomEnd).padding(6.dp, 6.dp, 6.dp, 10.dp)) }
                badges.progress?.let { p ->
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66000000))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(p).background(Palette.Accent))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            item.title,
            style = MaterialTheme.typography.titleSmall,
            color = if (focused) Palette.Text else Palette.Text.copy(alpha = 0.85f),
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            badges.meta,
            style = MaterialTheme.typography.bodySmall,
            color = Palette.TextDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun Badge(text: String, bg: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.background(bg, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
    )
}
