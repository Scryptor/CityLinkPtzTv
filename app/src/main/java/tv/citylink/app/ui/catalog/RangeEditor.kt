package tv.citylink.app.ui.catalog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import tv.citylink.app.data.CatalogFilter
import tv.citylink.app.data.CatalogSection
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.Palette
import java.time.Year

@Composable
internal fun RangeEditor(
    field: Field,
    filter: CatalogFilter,
    height: Dp,
    onCancel: () -> Unit,
    onApply: (Bounds) -> Unit,
) {
    val year = field == Field.YEAR
    val limits = remember { if (year) 1900..Year.now().value else 1..10 }
    var draft by remember { mutableStateOf(filter.bounds(field)) }
    val start = remember { FocusRequester() }
    val end = remember { FocusRequester() }
    val reset = remember { FocusRequester() }
    LaunchedEffect(Unit) { start.requestFocusWhenReady() }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (upper in listOf(false, true)) {
            val value = if (upper) draft.to else draft.from
            var focused by remember { mutableStateOf(false) }
            fun step(by: Int) { draft = draft.step(upper, by, limits) }
            Column(
                Modifier.weight(1f)
                    .focusRequester(if (upper) end else start)
                    .focusProperties {
                        canFocus = true
                        right = if (upper) reset else end
                        left = if (upper) start else FocusRequester.Cancel
                    }
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent { e ->
                        if (!upper && e.key == Key.DirectionLeft) {
                            if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) onCancel()
                            return@onPreviewKeyEvent true
                        }
                        if (e.key != Key.DirectionUp && e.key != Key.DirectionDown) return@onPreviewKeyEvent false
                        if (e.type == KeyEventType.KeyDown) {
                            val delta = if (year && e.nativeKeyEvent.repeatCount >= 6) 5 else 1
                            step(if (e.key == Key.DirectionUp) delta else -delta)
                        }
                        true
                    }
                    .clickable { onApply(draft) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(if (upper) "До" else "От", color = Palette.Text, fontSize = 21.sp)
                val color = if (focused) FilterGreen else FilterDim
                Icon(Icons.Default.KeyboardArrowUp, "Увеличить",
                    Modifier.size(44.dp).onTouchClick({ step(1) }), tint = color)
                Box(
                    Modifier.fillMaxWidth().height(80.dp).then(if (focused) Modifier.filterFocus() else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (value == 0) "—" else value.toString(), color = Palette.Text,
                        fontSize = 42.sp, fontWeight = FontWeight.Bold)
                }
                Icon(Icons.Default.KeyboardArrowDown, "Уменьшить",
                    Modifier.size(44.dp).onTouchClick({ step(-1) }), tint = color)
            }
        }
    }
    Divider()
    val other = if (year) Field.RATING else Field.YEAR
    val bounds = filter.bounds(other)
    if (bounds != Bounds()) Summary(other.label, bounds.label, active = true, height)
    if (filter.section == CatalogSection.CATALOG) Summary("Сортировка", filter.orderLabel(), false, height)
    Divider()
    Box(Modifier.focusRequester(reset).focusProperties { left = end; up = end }) {
        FilterRow(if (year) "Сбросить год" else "Сбросить рейтинг", height, initial = false, reset = true) {
            onApply(Bounds())
        }
    }
}

@Composable
private fun Summary(label: String, value: String, active: Boolean, height: Dp) {
    Row(Modifier.fillMaxWidth().height(height).padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Palette.Text, fontSize = 18.sp)
        Text(value, color = if (active) FilterGreen else FilterDim, fontSize = 18.sp)
    }
}
