package tv.citylink.app.ui.lists

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.OnScreenKeyboard
import tv.citylink.app.ui.components.requestFocusWhenReady

/** На ТВ используем клавиатуру поиска. Системная IME может перехватывать стрелки даже после «Готово». */
@Composable
internal fun RemoteListField(
    value: String,
    hint: String,
    update: (String) -> Unit,
    modifier: Modifier,
    limit: Int,
    lines: Int,
    submit: (() -> Unit)?,
) {
    var editing by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    fun append(c: Char) {
        if (value.length < limit) update(value + c)
    }
    fun erase() {
        if (value.isNotEmpty()) update(value.dropLast(if (value.last().isLowSurrogate()) 2 else 1))
    }
    BackHandler(editing) {
        field.requestFocus()
        editing = false
    }
    Column(
        Modifier.fillMaxWidth().onFocusChanged { if (!it.hasFocus) editing = false }
            .focusGroup().onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    e.key == Key.Backspace -> { erase(); true }
                    e.key == Key.Enter && !editing && submit != null && value.isNotBlank() -> { submit(); true }
                    e.utf16CodePoint in 32..65535 && !e.isCtrlPressed && !e.isAltPressed -> {
                        append(e.utf16CodePoint.toChar())
                        true
                    }
                    else -> false
                }
            },
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ListTile({ editing = !editing }, modifier.focusRequester(field)) {
            if (editing && value.isNotEmpty()) {
                // На длинной строке оставляем видимым вводимый конец текста.
                val scroll = rememberScrollState()
                Text(value.takeLast(160).substringAfterLast('\n'), modifier = Modifier.weight(1f)
                    .horizontalScroll(scroll, enabled = false), style = MaterialTheme.typography.bodyLarge)
                LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
            } else {
                Text(value.ifEmpty { hint }, modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge, maxLines = lines, overflow = TextOverflow.Ellipsis)
            }
            Text(if (editing) "ОК · Скрыть" else "ОК · Ввод", style = MaterialTheme.typography.labelMedium)
        }
        if (editing) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                OnScreenKeyboard(
                    onChar = { append(if (value.isEmpty()) it.uppercaseChar() else it) },
                    onBackspace = ::erase,
                    onClear = { update("") },
                    onVoice = null,
                    firstKeyFocus = first,
                    widthScale = minOf(1f, maxWidth / 578.dp),
                )
            }
            if (lines > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in ".,:-|") FilterChip(c.toString(), false, { append(c) })
                    FilterChip("Новая строка", false, { append('\n') })
                }
            }
            LaunchedEffect(Unit) { first.requestFocusWhenReady() }
        }
    }
}
