package tv.citylink.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import tv.citylink.app.ui.theme.Insets
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.phone.PhoneButton
import tv.citylink.app.ui.theme.Palette

@Composable
private fun shimmerAlpha(): Float {
    val t = rememberInfiniteTransition(label = "shimmer")
    val a by t.animateFloat(0.35f, 0.75f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a")
    return a
}

@Composable
fun SkeletonBox(modifier: Modifier = Modifier) {
    Box(modifier.alpha(shimmerAlpha()).background(Palette.Card, RoundedCornerShape(8.dp)))
}

@Composable
fun SkeletonRow(title: String, count: Int = 7, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            color = Palette.TextDim,
            modifier = Modifier.padding(start = Insets.Horizontal, bottom = 4.dp),
        )
        Row(Modifier.padding(horizontal = Insets.Horizontal, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            repeat(count) {
                Column(Modifier.width(CARD_WIDTH)) {
                    SkeletonBox(Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                    Spacer(Modifier.height(8.dp))
                    SkeletonBox(Modifier.fillMaxWidth(0.8f).height(14.dp))
                    Spacer(Modifier.height(6.dp))
                    SkeletonBox(Modifier.fillMaxWidth(0.6f).height(10.dp))
                }
            }
        }
    }
}

/** Ошибка следующей страницы оставляет загруженные карточки и фокус на месте. */
@Composable
fun PageRetry(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(vertical = 6.dp),
    ) {
        FilterChip("Повторить", selected = false, onClick = onRetry)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim, maxLines = 1)
    }
}

/** Экран ошибки с «Повторить» — фокус сразу на кнопке. */
@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { fr.requestFocusWhenReady() }
    Column(
        modifier.fillMaxSize().padding(48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = MaterialTheme.typography.headlineSmall, color = Palette.Text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRetry, modifier = Modifier.focusRequester(fr).onTouchClick(onRetry)) { Text("Повторить") }
    }
}

@Composable
fun EmptyState(title: String, subtitle: String? = null, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier.fillMaxSize().padding(48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = Palette.Text, textAlign = TextAlign.Center)
        if (subtitle != null) {
            Spacer(Modifier.height(12.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyLarge, color = Palette.TextDim, textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(24.dp))
            action()
        }
    }
}

/** Кнопка-чип фильтра: зелёная заливка = активен, белая рамка/подсветка = фокус. */
@Composable
fun FilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (LocalPhone.current) {
        PhoneButton(label, modifier, active = selected, onClick = onClick)
        return
    }
    Surface(
        onClick = onClick,
        modifier = modifier.onTouchClick(onClick),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(20.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Palette.AccentDim else Palette.Card,
            contentColor = Palette.Text,
            focusedContainerColor = if (selected) Palette.Accent else Color.White,
            focusedContentColor = if (selected) Color.White else Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp))
    }
}

/** Основная/вторичная кнопка действий (Detail, диалоги). */
@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    active: Boolean = false,
) {
    if (LocalPhone.current) {
        PhoneButton(text, modifier, primary = primary, active = active, onClick = onClick)
        return
    }
    Button(
        onClick = onClick,
        modifier = modifier.onTouchClick(onClick),
        colors = ButtonDefaults.colors(
            containerColor = when {
                primary -> Palette.Accent
                active -> Palette.Purple
                else -> Palette.Card
            },
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        scale = ButtonDefaults.scale(focusedScale = 1.06f),
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Числовой степпер: Enter — режим правки (←/→ меняют значение, Enter/Back — выход).
 * Вне режима правки стрелки двигают фокус как обычно.
 */
@Composable
fun Stepper(
    value: Int,
    onChange: (Int) -> Unit,
    format: (Int) -> String,
    modifier: Modifier = Modifier,
    min: Int = 0,
    max: Int = Int.MAX_VALUE,
    step: Int = 1,
    editing: Boolean,
    onEditingChange: (Boolean) -> Unit,
) {
    val tabletControls = !isTelevision()
    val toggleEditing = { onEditingChange(!editing) }
    fun adjust(direction: Int) {
        val adjusted = (value.toLong() + direction * step.toLong()).coerceIn(min.toLong(), max.toLong())
        onChange(adjusted.toInt())
    }
    if (LocalPhone.current) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            PhoneButton("−", Modifier.width(48.dp)) { adjust(-1) }
            Text(format(value), color = Palette.Text, style = MaterialTheme.typography.titleMedium)
            PhoneButton("+", Modifier.width(48.dp)) { adjust(1) }
        }
        return
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tabletControls) ActionButton("−", onClick = { adjust(-1) })
        Surface(
            onClick = toggleEditing,
            modifier = modifier.onTouchClick(toggleEditing).onKeyEvent { e ->
                if (!editing || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { adjust(-1); true }
                    Key.DirectionRight -> { adjust(1); true }
                    Key.DirectionUp, Key.DirectionDown -> true
                    Key.Back, Key.Escape -> { onEditingChange(false); true }
                    else -> false
                }
            },
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (editing) Palette.AccentDim else Palette.Card,
                contentColor = Palette.Text,
                focusedContainerColor = if (editing) Palette.Accent else Color.White,
                focusedContentColor = if (editing) Color.White else Color.Black,
            ),
        ) {
            Text(
                (if (editing) "◀  " else "") + format(value) + (if (editing) "  ▶" else ""),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = if (tabletControls) 12.dp else 18.dp, vertical = 10.dp),
            )
        }
        if (tabletControls) ActionButton("+", onClick = { adjust(1) })
    }
}
