package tv.citylink.app.ui.nav

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.theme.Palette

private val IconSlot = 56.dp
private val RailWidth = IconSlot + 24.dp
private val Extension = 200.dp

/** У разделов постоянный отступ под значки. Плеер и детали занимают весь экран. */
@Composable
internal fun AppDrawer(
    items: List<TopItem>,
    route: Any,
    onSelect: (Any) -> Unit,
    content: @Composable () -> Unit,
) {
    val selected = items.indexOfFirst { it.route == route }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().padding(start = RailWidth)) {
            content()
        }
        DrawerOverlay(items, selected, onSelect)
    }
}

@Composable
private fun DrawerOverlay(items: List<TopItem>, selected: Int, onSelect: (Any) -> Unit) {
    val current = remember { FocusRequester() }
    var open by remember { mutableStateOf(false) }
    val progress = animateFloatAsState(if (open) 1f else 0f, tween(200), label = "drawer")

    // Одно значение управляет шторкой, затемнением и выделением. Читаем его только
    // при рисовании, чтобы не перемерять сетку и не пересобирать подписи по кадрам.
    Box(Modifier.fillMaxSize().drawBehind {
        val fraction = progress.value
        if (fraction > 0f) drawRect(Color.Black, alpha = 0.32f * fraction)
        drawRect(
            lerp(Palette.Bg, Palette.Surface, fraction),
            size = Size(RailWidth.toPx() + Extension.toPx() * fraction, size.height),
        )
    }) {
        Column(
            Modifier.fillMaxHeight().width(RailWidth)
                .onFocusChanged { open = it.hasFocus }
                .focusProperties { enter = { current } }
                .focusGroup()
                // Область поиска фокуса остаётся слева от первой карточки даже
                // при открытом меню. Подписи рисуются за её пределами.
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .width(RailWidth + Extension)
                .padding(horizontal = 12.dp, vertical = 27.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            items.forEachIndexed { index, item ->
                val active = index == selected
                val click = { if (!active) onSelect(item.route) }
                var focused by remember { mutableStateOf(false) }
                val ink = when {
                    focused -> Color.Black
                    active -> Color.White
                    else -> Palette.TextDim
                }
                Row(
                    Modifier.drawWithContent {
                        val width = size.height + (size.width - size.height) * progress.value
                        if (focused || active) {
                            drawRoundRect(
                                if (focused) Color.White else Palette.AccentDim,
                                size = Size(width, size.height),
                                cornerRadius = CornerRadius(size.height / 2),
                            )
                        }
                        clipRect(right = width) { this@drawWithContent.drawContent() }
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(IconSlot)
                            .then(if (active) Modifier.focusRequester(current) else Modifier)
                            .onFocusChanged { focused = it.isFocused }
                            .selectable(active, interactionSource = null, indication = null, role = Role.Tab, onClick = click),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(item.icon, contentDescription = item.label, tint = ink)
                    }
                    Box(
                        Modifier.weight(1f).size(IconSlot)
                            .then(if (open) Modifier.onTouchClick(click) else Modifier)
                            .clearAndSetSemantics { },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(item.label, color = ink, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}
