package tv.citylink.app.ui.nav

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import tv.citylink.app.R
import tv.citylink.app.ui.components.onTouchClick

private val RailWidth = 80.dp
private val LabelSize = 19.sp
private val Panel = Color(0xFF0D0D10)
private val FocusBand = Color(0xFF3D3D42)
private val Mint = Color(0xFF43F7A1)
private val Label = Color(0xFFBDBDC5)

@OptIn(ExperimentalTextApi::class)
private val DrawerFont = FontFamily(
    Font(R.font.manrope, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.manrope, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(750))),
)
private val Wordmark = buildAnnotatedString {
    append("CityLink")
    withStyle(SpanStyle(color = Mint)) { append("TV") }
}

/** У разделов постоянный отступ под значки. Плеер и детали занимают весь экран. */
@Composable
internal fun AppDrawer(
    items: List<TopItem>,
    route: Any,
    onSelect: (Any) -> Unit,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().padding(start = RailWidth)) {
            content()
        }
        DrawerOverlay(items, route, onSelect)
    }
}

@Composable
private fun DrawerOverlay(items: List<TopItem>, route: Any, onSelect: (Any) -> Unit) {
    val current = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    var touchOpen by remember { mutableStateOf(false) }
    val open = hasFocus || touchOpen
    val progress = animateFloatAsState(if (open) 1f else 0f, tween(200), label = "drawer")
    // Семь кеглей вмещают «Настройки» и логотип. Учитываем фактический
    // размер текста при нелинейном масштабировании шрифтов в Android.
    val width = with(LocalDensity.current) {
        maxOf(230.dp, RailWidth + LabelSize.toDp() * 7 + 16.dp)
    }

    // Только раскрытие пальцем забирает Back. Для пульта сохраняем навигацию раздела.
    BackHandler(enabled = touchOpen) { touchOpen = false }
    BoxWithConstraints(Modifier.fillMaxSize().drawerBackground(width, progress)) {
        if (touchOpen) Box(Modifier.fillMaxSize().onTouchClick({ touchOpen = false }))
        val inset = minOf(40.dp, maxHeight / 18)
        // Высота логотипа равна одной строке. При крупном масштабе оставляем
        // запас ещё в одну строку на оба промежутка, включая отступ от настроек.
        val rowHeight = minOf(
            (maxHeight * .089f).coerceIn(48.dp, 60.dp),
            (maxHeight - inset * 2) / (items.size + 2),
        )
        Column(
            Modifier.fillMaxHeight().width(if (touchOpen) width else RailWidth)
                .onFocusChanged {
                    hasFocus = it.hasFocus
                    if (it.hasFocus) touchOpen = false
                }
                .focusProperties { enter = { current } }
                .focusGroup()
                // Для пульта граница группы остаётся левее первой карточки.
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .width(width)
                .drawWithContent {
                    clipRect(right = RailWidth.toPx() + (size.width - RailWidth.toPx()) * progress.value) {
                        this@drawWithContent.drawContent()
                    }
                }
                .padding(vertical = inset),
        ) {
            DrawerBrand(rowHeight, open) { touchOpen = !touchOpen }
            Spacer(Modifier.weight(.35f))
            items.forEach { item ->
                if (item.route == Settings) Spacer(Modifier.weight(.65f))
                val active = item.route == route
                DrawerItem(item, active, current, rowHeight, progress, open) {
                    if (!active) {
                        touchOpen = false
                        onSelect(item.route)
                    } else if (!hasFocus) {
                        // На планшете повторное касание текущего раздела раскрывает подписи.
                        touchOpen = !touchOpen
                    }
                }
            }
        }
    }
}

/** Двигаем готовый градиент вместе с краем панели. Сетка и текст не меняют размер по кадрам. */
private fun Modifier.drawerBackground(width: Dp, progress: State<Float>) = drawWithCache {
    val fadeSize = Size(68.dp.toPx(), size.height)
    val fade = Brush.horizontalGradient(
        0f to Panel, .3f to Panel.copy(alpha = .88f),
        .7f to Panel.copy(alpha = .22f), 1f to Panel.copy(alpha = 0f),
        endX = fadeSize.width,
    )
    onDrawBehind {
        val fraction = progress.value
        val edge = RailWidth.toPx() + (width - RailWidth).toPx() * fraction
        if (fraction > 0f) drawRect(Color.Black, alpha = .42f * fraction)
        drawRect(Panel, size = Size(edge, size.height))
        if (fraction > 0f) translate(left = edge) {
            drawRect(fade, size = fadeSize, alpha = fraction)
        }
    }
}

@Composable
private fun DrawerBrand(height: Dp, open: Boolean, onToggle: () -> Unit) {
    val brandSize = with(LocalDensity.current) { minOf(22.sp.toDp(), height * .68f).toSp() }
    Row(Modifier.height(height), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.width(RailWidth).fillMaxHeight()
                .focusProperties { canFocus = false }
                .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painterResource(R.drawable.ic_drawer_play),
                contentDescription = if (open) "Свернуть меню" else "Раскрыть меню",
                modifier = Modifier.size(28.dp),
            )
        }
        Text(
            Wordmark, modifier = if (open) Modifier else Modifier.clearAndSetSemantics { },
            color = Color.White, fontFamily = DrawerFont, fontSize = brandSize, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DrawerItem(
    item: TopItem,
    active: Boolean,
    current: FocusRequester,
    height: Dp,
    progress: State<Float>,
    open: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val ink = when {
        focused -> Color.White
        active -> Mint
        else -> Label
    }
    Row(
        Modifier.fillMaxWidth().height(height).drawBehind {
            if (focused) {
                val edge = RailWidth.toPx() + (size.width - RailWidth.toPx()) * progress.value
                val stripe = 4.dp.toPx()
                drawRect(FocusBand, size = Size(edge, size.height))
                drawRect(Mint, Offset(edge - stripe, 0f), Size(stripe, size.height))
            }
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(RailWidth).fillMaxHeight()
                .then(if (active) Modifier.focusRequester(current) else Modifier)
                .onFocusChanged { focused = it.isFocused }
                .selectable(active, interactionSource = null, indication = null, role = Role.Tab, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (active && item.route == Catalog) Icons.Rounded.Window else item.icon,
                contentDescription = item.label, modifier = Modifier.size(26.dp),
                tint = if (active || focused) ink else Color(0xFFE5E5EA),
            )
        }
        Box(
            Modifier.weight(1f).fillMaxHeight()
                .then(if (open) Modifier.onTouchClick(onClick) else Modifier)
                .clearAndSetSemantics { }
                .padding(end = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                item.label, color = ink, fontFamily = DrawerFont, fontSize = LabelSize,
                fontWeight = if (focused || active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
