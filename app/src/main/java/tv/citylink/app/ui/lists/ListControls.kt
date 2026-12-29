package tv.citylink.app.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.*
import kotlinx.coroutines.CancellationException
import tv.citylink.app.data.*
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.isTelevision
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.theme.Palette

@Composable
internal fun ListDialog(
    title: String,
    close: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val phone = LocalPhone.current
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(if (phone) 12.dp else 20.dp).widthIn(max = 620.dp).fillMaxWidth().imePadding()
                .background(Palette.Surface, RoundedCornerShape(20.dp))
                .verticalScroll(rememberScrollState()).padding(if (phone) 16.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = Palette.Text,
                    modifier = Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis)
                FilterChip("Закрыть", false, close)
            }
            content()
        }
    }
}

@Composable
internal fun ListField(
    value: String,
    hint: String,
    update: (String) -> Unit,
    modifier: Modifier = Modifier,
    limit: Int = MAX_LIST_NAME,
    lines: Int = 1,
    submit: (() -> Unit)? = null,
) {
    if (isTelevision()) {
        RemoteListField(value, hint, update, modifier, limit, lines, submit)
        return
    }
    var focused by remember { mutableStateOf(false) }
    val manager = LocalFocusManager.current
    BasicTextField(
        value, onValueChange = { if (it.length <= limit) update(it) },
        modifier = modifier.fillMaxWidth().onFocusChanged { focused = it.hasFocus }
            .onPreviewKeyEvent { event ->
                // После закрытия клавиатуры стрелки должны выводить фокус из поля к кнопкам.
                val direction = when (event.key) {
                    Key.DirectionUp -> FocusDirection.Up
                    Key.DirectionDown -> FocusDirection.Down
                    else -> return@onPreviewKeyEvent false
                }
                event.type == KeyEventType.KeyDown && manager.moveFocus(direction)
            }
            .border(2.dp, if (focused) Palette.Accent else Palette.CardFocused, RoundedCornerShape(10.dp)).padding(12.dp),
        singleLine = lines == 1, maxLines = lines,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Palette.Text),
        cursorBrush = SolidColor(Palette.Accent),
        keyboardOptions = KeyboardOptions(imeAction = if (submit != null) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = {
            defaultKeyboardAction(ImeAction.Done)
            if (submit != null && value.isNotBlank()) {
                manager.moveFocus(FocusDirection.Down)
                submit()
            }
        }),
        decorationBox = { field ->
            Box { if (value.isEmpty()) Text(hint, color = Palette.TextDim); field() }
        },
    )
}

@Composable
internal fun ListTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    Surface(
        onClick = onClick, onLongClick = onLongClick,
        modifier = modifier.onTouchClick(onClick, onLongClick),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color(0xFF22452E) else Palette.Card,
            contentColor = if (selected) Color(0xFFC4F4CB) else Palette.Text,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
        ),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (LocalPhone.current) 48.dp else 44.dp).padding(horizontal = 13.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            content = content)
    }
}

@Composable
internal fun ListChoice(text: String, modifier: Modifier = Modifier, click: () -> Unit) {
    ListTile(click, modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun EditTextDialog(
    title: String,
    initial: String,
    close: () -> Unit,
    note: Boolean = false,
    save: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    val commit = { if (note || value.isNotBlank()) save(value.trim()) }
    ListDialog(title, close) {
        ListField(value, if (note) "Ваша заметка" else "Название списка", { value = it },
            Modifier.focusRequester(focus), limit = if (note) MAX_NOTE_LENGTH else MAX_LIST_NAME,
            lines = if (note) 4 else 1, submit = if (note) null else commit)
        ActionButton("Сохранить", commit, primary = true)
        LaunchedEffect(Unit) { focus.requestFocusWhenReady() }
    }
}

/** Отмена диалога или уход с экрана не должны превращаться в ошибку сети. */
internal suspend fun <T> listOperation(failed: (String) -> Unit, block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    failed("Не удалось выполнить действие. Попробуйте ещё раз.")
    null
}
