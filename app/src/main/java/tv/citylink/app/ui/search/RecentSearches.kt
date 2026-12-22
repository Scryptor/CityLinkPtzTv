package tv.citylink.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.citylink.app.data.RecentSearch
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.Palette

@Composable
internal fun RecentSearches(
    rows: List<RecentSearchRow>,
    firstFocus: FocusRequester,
    keyboardFocus: FocusRequester,
    restoreKey: String?,
    thumb: (RecentSearch) -> String?,
    onOpen: (RecentSearchRow) -> Unit,
    onRepeat: (RecentSearch) -> Unit,
    onRemove: (RecentSearch) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf<RecentSearchRow?>(null) }
    var focused by remember { mutableStateOf<String?>(null) }
    fun Modifier.trackFocus(id: String) = onFocusChanged {
        if (it.isFocused) focused = id else if (focused == id) focused = null
    }
    val keys = rows.map { it.entry.key }
    val targets = remember(keys) { keys.indices.map { if (it == 0) firstFocus else FocusRequester() } }
    // Ждём обновления DataStore. Удалённая строка уже не должна участвовать в поиске фокуса.
    var pendingIndex by remember { mutableStateOf(restoreKey?.let { keys.indexOf(it).coerceAtLeast(0) }) }
    LaunchedEffect(keys) {
        pendingIndex?.let { index ->
            val next = targets.getOrNull(index.coerceAtMost(targets.lastIndex)) ?: keyboardFocus
            next.requestFocusWhenReady()
            pendingIndex = null
        }
    }
    if (rows.isEmpty()) return

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val rowHeight = ((maxHeight - 108.dp) / 6).coerceIn(38.dp, 48.dp)
        Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.History, null, Modifier.size(20.dp), tint = Palette.TextDim)
                Text("Недавние поиски", style = MaterialTheme.typography.titleLarge, color = Palette.Text)
            }
            Spacer(Modifier.height(9.dp))
            // Обычная колонка из шести строк. При крупном масштабе прокрутится только история.
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                rows.forEachIndexed { index, row ->
                    val entry = row.entry
                    val progress = row.resume
                    key(entry.key) {
                        Row(Modifier.fillMaxWidth().height(rowHeight), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val openMenu = { menu = row }
                            RecentButton(
                                modifier = Modifier.weight(1f).focusRequester(targets[index]).trackFocus(entry.key),
                                onClick = { onOpen(row) }, onMenu = openMenu,
                            ) {
                                thumb(entry)?.let { url ->
                                    AsyncImage(
                                        model = url, contentDescription = null, contentScale = ContentScale.Crop,
                                        modifier = Modifier.size((rowHeight - 6.dp) * 2 / 3, rowHeight - 6.dp)
                                            .clip(RoundedCornerShape(4.dp)),
                                    )
                                }
                                Text(
                                    entry.title, modifier = Modifier.weight(1f).padding(start = 4.dp),
                                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                if (progress == null) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp))
                                } else {
                                    Icon(Icons.Default.PlayArrow, "Продолжить", Modifier.size(17.dp))
                                    if (entry.sourceSite != "video" && progress.episodeNum > 0) {
                                        Text("S${progress.seasonNum} E${progress.episodeNum}", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                            RecentButton(
                                modifier = Modifier.width(136.dp).trackFocus("query:${entry.key}"),
                                onClick = { onRepeat(entry) }, onMenu = openMenu,
                            ) {
                                Icon(Icons.Default.Search, "Повторить поиск", Modifier.padding(start = 7.dp).size(18.dp))
                                Text(entry.query, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(9.dp))
            val hint = when {
                focused == null -> "Удерживайте ОК на названии, чтобы открыть меню"
                focused?.startsWith("query:") == true -> "ОК  Повторить поиск      ←  К названию      Удержать ОК  Меню"
                else -> {
                    val play = rows.any { it.entry.key == focused && it.resume != null }
                    val action = if (play) "Продолжить" else "Открыть карточку"
                    "ОК  $action      →  К запросу      Удержать ОК  Меню"
                }
            }
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim, maxLines = 1)
        }
    }

    menu?.let { row ->
        SearchMenu(
            row.entry, onDismiss = { menu = null },
            onCard = { menu = null; onOpen(row.copy(resume = null)) },
            onRepeat = { menu = null; onRepeat(row.entry) },
            onRemove = {
                menu = null
                pendingIndex = keys.indexOf(row.entry.key).coerceAtLeast(0)
                onRemove(row.entry)
            },
            onClear = {
                menu = null
                pendingIndex = 0
                onClear()
            },
        )
    }
}

@Composable
private fun RecentButton(
    modifier: Modifier,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    Surface(
        onClick = onClick,
        onLongClick = onMenu,
        modifier = modifier.onPreviewKeyEvent {
            if (it.key != Key.Menu) false else {
                if (it.type == KeyEventType.KeyUp) onMenu()
                true
            }
        },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Palette.Card, contentColor = Palette.Text,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(
            Modifier.fillMaxSize().padding(start = 4.dp, end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
private fun SearchMenu(
    entry: RecentSearch,
    onDismiss: () -> Unit,
    onCard: () -> Unit,
    onRepeat: () -> Unit,
    onRemove: () -> Unit,
    onClear: () -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        LaunchedEffect(confirm) { first.requestFocusWhenReady() }
        Column(
            Modifier.width(420.dp).background(Palette.Surface, RoundedCornerShape(16.dp)).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (confirm) "Очистить историю поиска?" else entry.title,
                style = MaterialTheme.typography.headlineSmall, color = Palette.Text, maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (confirm) {
                ActionButton("Отмена", onDismiss, Modifier.focusRequester(first))
                ActionButton("Удалить всё", onClear)
            } else {
                ActionButton("Открыть карточку", onCard, Modifier.focusRequester(first))
                ActionButton("Повторить поиск", onRepeat)
                ActionButton("Убрать из истории", onRemove)
                ActionButton("Очистить историю", { confirm = true })
                ActionButton("Назад", onDismiss)
            }
        }
    }
}
