package tv.citylink.app.ui.catalog

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

internal val FilterGreen = Color(0xFF77DB83)
private val FilterRed = Color(0xFFFF8985)
internal val FilterDim = Color(0xFFB9BBC4)
private val RuleColor = Color(0xFF34353B)

@Composable
internal fun CatalogScrim(onDismiss: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)).onTouchClick(onDismiss))
}

@Composable
internal fun CatalogPanel(
    vm: CatalogViewModel,
    state: CatalogUiState,
    filter: CatalogFilter,
    lastField: Field,
    onFocus: (Field) -> Unit,
    onDismiss: () -> Unit,
) {
    var page by remember { mutableStateOf<Field?>(null) }
    val field = page
    // Удержание ОК открыло панель. Остаток этого нажатия не должен выбрать первую строку.
    var openingPress by remember { mutableStateOf(true) }
    val back = { if (field == null) onDismiss() else page = null }
    BackHandler(enabled = state.panelOpen, onBack = back)
    BoxWithConstraints(Modifier.fillMaxHeight()) {
        val width = (maxWidth * 0.40f).coerceIn(406.dp, 610.dp).coerceAtMost(maxWidth)
        val height = ((maxHeight - 226.dp) / 9).coerceIn(48.dp, 64.dp)
        Column(
            Modifier.width(width).fillMaxHeight().background(Palette.Surface)
                .pointerInput(Unit) {} // Нажатия между строками не должны закрывать панель.
                .padding(horizontal = 20.dp)
                .onPreviewKeyEvent { e ->
                    if (openingPress && e.isOk()) {
                        if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) openingPress = false
                        else return@onPreviewKeyEvent true
                    }
                    if (e.key != Key.DirectionLeft || field?.range == true) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) back()
                    true
                }
                .focusProperties { if (state.panelOpen) exit = { FocusRequester.Cancel } }
                .focusGroup(),
        ) {
            Row(
                Modifier.fillMaxWidth().height(height * 1.55f).padding(horizontal = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (field == null) {
                    Icon(Icons.Default.Tune, null, Modifier.size(32.dp), tint = FilterGreen)
                } else {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад",
                        Modifier.size(32.dp).onTouchClick(back), tint = Palette.Text)
                }
                Text(field?.label ?: "Фильтры", Modifier.weight(1f), color = Palette.Text,
                    fontWeight = FontWeight.Bold, fontSize = if (field == null) 32.sp else 24.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val count = state.total?.let { countLabel(it, filter.type) }
                    ?: if (filter.excludedGenres.isNotEmpty() && state.items.isNotEmpty()) {
                        "Загружено ${state.items.size}"
                    } else null
                if (count != null || state.loading) {
                    Text(count ?: "…", color = FilterGreen, fontSize = 19.sp, fontWeight = FontWeight.Medium)
                }
            }
            Divider()
            key(field) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                    when (field) {
                        null -> {
                            val rows = filter.fields(vm.hasSections)
                            val initial = remember { lastField.takeIf { it in rows } ?: Field.TYPE }
                            for (row in rows) key(row) {
                                if (row == Field.GENRES || row == Field.SORT || row == Field.RESET) Divider()
                                val value = filter.summary(row, state.genres)
                                FilterRow(
                                    row.label, height, initial == row, value = value,
                                    active = filter.isFiltered(row), reset = row == Field.RESET,
                                    onFocus = { onFocus(row) },
                                ) {
                                    if (row == Field.RESET) vm.resetFilters() else page = row
                                }
                            }
                        }
                        Field.YEAR, Field.RATING -> RangeEditor(field, filter, height, onCancel = back) { bounds ->
                            vm.update {
                                if (field == Field.YEAR) it.copy(yearFrom = bounds.from, yearTo = bounds.to)
                                else it.copy(kpFrom = bounds.from.toDouble(), kpTo = bounds.to.toDouble())
                            }
                            back()
                        }
                        else -> FilterOptions(vm, field, filter, state.genres, height, back)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().height(height * 1.2f).padding(horizontal = 15.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val font = if (width < 460.dp) 14.sp else 16.sp
                if (field == Field.GENRES) {
                    Text("ОК", color = Palette.Text, fontSize = font, fontWeight = FontWeight.Bold)
                    Text("✓ Включить", color = FilterGreen, fontSize = font)
                    Text("→", color = FilterDim, fontSize = font)
                    Text("− Исключить", color = FilterRed, fontSize = font)
                    Text("→", color = FilterDim, fontSize = font)
                    Text("Снять", color = FilterDim, fontSize = font)
                    return@Row
                }
                val hints = when {
                    field == null -> listOf("↑↓  Выбрать", "ОК  Изменить", "←  В каталог")
                    field.range -> listOf("← →  Поле", "↑↓  Значение", "ОК  Готово")
                    field.multiple -> listOf("↑↓  Выбрать", "ОК  Отметить", "←  Готово")
                    else -> listOf("↑↓  Выбрать", "ОК  Принять", "←  Назад")
                }
                hints.forEach { Text(it, color = FilterDim, fontSize = font) }
            }
        }
    }
}

@Composable
internal fun Divider() {
    Spacer(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 7.dp).height(1.dp).background(RuleColor))
}

@Composable
internal fun FilterRow(
    label: String,
    height: Dp,
    initial: Boolean,
    value: String? = null,
    checked: Boolean = false,
    genre: GenreMode? = null,
    active: Boolean = false,
    reset: Boolean = false,
    onFocus: () -> Unit = {},
    onClick: () -> Unit,
) {
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (initial) requester.requestFocusWhenReady() }
    val ink = when {
        focused -> Color.White
        genre == GenreMode.EXCLUDE -> FilterRed
        genre == GenreMode.INCLUDE || checked -> FilterGreen
        else -> Palette.Text
    }
    Row(
        Modifier.fillMaxWidth().height(height).padding(vertical = 2.dp)
            .focusRequester(requester)
            .focusProperties { canFocus = true }
            .onFocusChanged {
                focused = it.isFocused
                if (focused) onFocus()
            }
            .onPreviewKeyEvent { e ->
                if (e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                if (!reset && value != null && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) onClick()
                true
            }
            .then(if (focused) Modifier.filterFocus() else Modifier)
            .semantics { if (genre != null) stateDescription = genre.description }
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (reset) {
            Icon(Icons.Default.RestartAlt, null, Modifier.size(23.dp), tint = ink)
            Spacer(Modifier.width(10.dp))
        }
        Text(label, color = ink, fontSize = 19.sp, fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = if (value == null) Modifier.weight(1f) else Modifier)
        if (value != null) {
            Text(value, Modifier.weight(1f).padding(start = 10.dp), color = when {
                focused -> Color.White
                active -> FilterGreen
                else -> FilterDim
            }, textAlign = TextAlign.End, fontSize = 18.sp,
                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(10.dp))
            Icon(Icons.Default.ChevronRight, null, Modifier.size(22.dp), tint = if (focused) ink else FilterDim)
        } else if (genre == GenreMode.EXCLUDE) {
            Icon(Icons.Default.Remove, null, Modifier.size(26.dp), tint = FilterRed)
        } else if (genre == GenreMode.INCLUDE || checked) {
            Icon(Icons.Default.Check, null, Modifier.size(23.dp), tint = if (genre != null) FilterGreen else ink)
        }
    }
}

internal fun Modifier.filterFocus(): Modifier {
    val shape = RoundedCornerShape(11.dp)
    return background(Color(0xFF21442E), shape).border(2.dp, FilterGreen, shape)
}

internal fun CatalogFilter.isFiltered(field: Field) = when (field) {
    Field.GENRES -> hasGenreFilter
    Field.COUNTRY -> country != 0
    Field.QUALITY -> quality.isNotEmpty()
    Field.YEAR, Field.RATING -> bounds(field) != Bounds()
    Field.SECTION -> section != CatalogSection.CATALOG
    else -> false
}

internal fun CatalogFilter.summary(field: Field, choices: List<Pair<Int, String>>): String? = when (field) {
    Field.TYPE -> CatalogFilters.TYPES.first { it.first == type }.second
    Field.SECTION -> section.label
    Field.GENRES -> genreSummary(choices)
    Field.COUNTRY -> CatalogFilters.COUNTRIES.find { it.first == country }?.second ?: "Любая"
    Field.YEAR, Field.RATING -> bounds(field).label
    Field.QUALITY -> CatalogFilters.QUALITIES.filter { it.first in quality.split(',') }
        .joinToString(", ") { it.second }.ifEmpty { "Любое" }
    Field.SORT -> orderLabel()
    Field.RESET -> null
}
