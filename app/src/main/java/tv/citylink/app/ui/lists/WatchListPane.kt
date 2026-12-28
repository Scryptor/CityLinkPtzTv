package tv.citylink.app.ui.lists

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.citylink.app.data.*
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.home.ConfirmDialog
import tv.citylink.app.ui.nav.Player
import tv.citylink.app.ui.theme.Insets
import tv.citylink.app.ui.theme.Palette

private enum class Edit { CREATE, IMPORT, RENAME, DELETE, ADD, ACTIONS, NOTE, REMOVE }

@Composable
internal fun WatchListPane(
    service: WatchLists,
    documents: ListDocuments?,
    initialListId: Int = 0,
    onEpisode: (Player) -> Unit,
    onOpen: (WatchEntry) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<List<WatchList>?>(null) }
    var selected by rememberSaveable { mutableIntStateOf(initialListId) }
    var last by rememberSaveable { mutableIntStateOf(0) }
    var lastEpisode by rememberSaveable { mutableIntStateOf(0) }
    var focus by remember { mutableStateOf<Int?>(last) }
    var edit by remember { mutableStateOf<Edit?>(null) }
    var subject by remember { mutableStateOf<WatchEntry?>(null) }
    var movingTo by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val createFocus = remember { FocusRequester() }
    val addFocus = remember { FocusRequester() }
    val active = data?.firstOrNull { it.id == selected } ?: data?.firstOrNull()
    fun reload() {
        scope.launch { data = listOperation({ message = it }) { service.lists() } }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reload() }
    LaunchedEffect(message) {
        if (message != null && data != null) { delay(3200); message = null }
    }
    fun change(target: Int = 0, added: ListTitle? = null, block: suspend () -> Unit) {
        if (saving) return
        val listId = active?.id
        saving = true
        edit = null
        movingTo = null
        scope.launch {
            listOperation({ message = it }) {
                block()
                data = service.lists()
            }
            saving = false
            val addedId = added?.let { title ->
                data?.firstOrNull { it.id == listId }?.entries?.firstOrNull { it.item.key == title.key }?.id
            }
            last = addedId ?: target
            focus = last
        }
    }
    fun pick(id: Int) {
        if (movingTo != null) return
        selected = id
        last = 0
        lastEpisode = 0
        focus = 0
    }
    val list = active
    val entry = subject
    val close = { edit = null; focus = last }
    val finishMove: (Boolean) -> Unit = { save ->
        val dest = movingTo
        if (entry != null && dest != null) {
            if (save) change(entry.id) { service.move(entry.id, dest) }
            else { movingTo = null; focus = entry.id }
        }
    }
    BackHandler(movingTo != null) { finishMove(false) }
    val loaded = data
    if (loaded == null) {
        Row(Modifier.padding(Insets.Horizontal)) {
            Text(message ?: "Загрузка…", color = Palette.TextDim)
            if (message != null) ActionButton("Повторить", ::reload)
        }
        return
    }
    LaunchedEffect(list?.id, list?.entries?.size, focus) {
        if (focus != null && list?.entries.isNullOrEmpty()) {
            (if (list == null) createFocus else addFocus).requestFocusWhenReady()
            focus = null
        }
    }
    Box(Modifier.fillMaxSize().padding(horizontal = Insets.Horizontal, vertical = 14.dp)) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            LazyColumn(Modifier.fillMaxWidth(0.29f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                items(loaded, key = { it.id }) { row ->
                    ListTile({ pick(row.id) }, Modifier.fillMaxWidth(), row.id == list?.id) {
                        Column(Modifier.padding(vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(row.name, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text("Просмотрено ${row.completed} из ${row.entries.size}", style = MaterialTheme.typography.bodyMedium)
                            if (row.entries.isNotEmpty()) {
                                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x447B867E))) {
                                    Box(Modifier.fillMaxHeight().fillMaxWidth(row.completed.toFloat()/row.entries.size).background(Palette.Accent))
                                }
                            }
                        }
                    }
                }
                item { ListChoice("＋ Создать список", Modifier.focusRequester(createFocus)) { if (movingTo == null) edit = Edit.CREATE } }
                if (documents != null) item { ListChoice("Импорт списка") { if (movingTo == null) edit = Edit.IMPORT } }
            }
            if (list == null) {
                Text("Создайте список или импортируйте готовый.", color = Palette.TextDim, modifier = Modifier.padding(18.dp))
            } else key(list.id) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (movingTo != null && entry != null) {
                        MoveBar(movingTo!!, list.entries.size, { movingTo = it }, finishMove)
                    } else {
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilterChip("＋ Добавить", false, { edit = Edit.ADD }, Modifier.focusRequester(addFocus))
                            FilterChip("Переименовать", false, { edit = Edit.RENAME })
                            FilterChip("Удалить", false, { edit = Edit.DELETE })
                        }
                    }
                    if (list.entries.isEmpty()) {
                        Text("Добавьте фильм или сериал здесь или из его карточки.", color = Palette.TextDim)
                    } else {
                        val rows = if (movingTo != null && entry != null) list.entries.toMutableList().apply {
                            removeAll { it.id == entry.id }
                            add(movingTo!!.coerceIn(0,size),entry)
                        } else list.entries
                        EntryRows(
                            rows, list.resume?.id, movingTo, focus, { focus = null }, service, lastEpisode,
                            play = { player ->
                                if (!saving && movingTo == null) {
                                    last = player.listEntryId
                                    lastEpisode = player.episodeId
                                    onEpisode(player)
                                }
                            },
                            open = { row ->
                                if (!saving && movingTo == null) {
                                    last = row.id
                                    lastEpisode = 0
                                    onOpen(row)
                                }
                            },
                            actions = { row ->
                                if (!saving && movingTo == null) {
                                    last = row.id
                                    lastEpisode = 0
                                    subject = row
                                    edit = Edit.ACTIONS
                                }
                            },
                        )
                    }
                }
            }
        }
        message?.let {
            Text(it, color = Palette.Text, modifier = Modifier.align(Alignment.BottomCenter)
                .background(Palette.Surface, RoundedCornerShape(14.dp)).padding(16.dp))
        }
    }
    when (edit) {
        Edit.CREATE -> EditTextDialog("Создать список", "", close) { name ->
            change { pick(service.create(name)) }
        }
        Edit.IMPORT -> if (documents != null) ImportDialog(service, documents, close) { name, titles ->
            change { pick(service.create(name,titles)) }
        }
        Edit.RENAME -> if (list != null) EditTextDialog("Название списка", list.name, close) { name ->
            change(last) { service.rename(list.id, name) }
        }
        Edit.DELETE -> if (list != null) ConfirmDialog("Удалить список «${list.name}»? История просмотра сохранится.", "Удалить",
            onConfirm = { change { service.delete(list.id); pick(0) } }, onDismiss = close)
        Edit.ADD -> if (list != null) FindTitleDialog(service, close) { title ->
            change(added = title) {
                if (service.add(list.id,listOf(title)) == 0) message = "Уже в списке"
            }
        }
        Edit.ACTIONS -> if (list != null && entry != null) {
            val first = remember { FocusRequester() }
            ListDialog(entry.item.label, close) {
                ListChoice(if (entry.done) "Снять отметку" else "Отметить просмотренным", Modifier.focusRequester(first)) {
                    change(entry.id) { service.setWatched(entry.id,!entry.done) }
                }
                if (list.entries.size > 1) ListChoice("Переместить") {
                    edit = null
                    movingTo = list.entries.indexOfFirst { it.id == entry.id }.coerceAtLeast(0)
                }
                ListChoice(if (entry.item.note.isEmpty()) "Добавить заметку" else "Изменить заметку") { edit = Edit.NOTE }
                ListChoice("Убрать из списка") { edit = Edit.REMOVE }
                LaunchedEffect(Unit) { first.requestFocusWhenReady() }
            }
        }
        Edit.NOTE -> if (entry != null) EditTextDialog("Заметка", entry.item.note, close, note = true) { text ->
            change(entry.id) { service.note(entry.id,text) }
        }
        Edit.REMOVE -> if (list != null && entry != null) ConfirmDialog("Убрать «${entry.item.label}» из списка?", "Убрать",
            onConfirm = {
                val index = list.entries.indexOfFirst { it.id == entry.id }
                val neighbor = list.entries.getOrNull(index+1) ?: list.entries.getOrNull(index-1)
                change(neighbor?.id ?: 0) { service.remove(entry.id); last = neighbor?.id ?: 0 }
            }, onDismiss = close)
        null -> Unit
    }
}

@Composable
private fun MoveBar(position: Int, size: Int, move: (Int) -> Unit, finish: (Boolean) -> Unit) {
    val grab = remember { FocusRequester() }
    fun shift(delta: Int) = move((position+delta).coerceIn(0, size-1))
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).onPreviewKeyEvent { e ->
        val delta = when (e.key) { Key.DirectionDown -> 1; Key.DirectionUp -> -1; else -> return@onPreviewKeyEvent false }
        if (e.type == KeyEventType.KeyDown) shift(delta)
        true
    }, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip("Готово", true, { finish(true) },
            Modifier.focusProperties { left = FocusRequester.Cancel }.focusRequester(grab))
        FilterChip("↑", false, { shift(-1) })
        FilterChip("↓", false, { shift(1) })
        FilterChip("Отмена", false, { finish(false) }, Modifier.focusProperties { right = FocusRequester.Cancel })
        Text("${position+1} из $size", color = Palette.Text)
    }
    LaunchedEffect(Unit) { grab.requestFocusWhenReady() }
}

@Composable
private fun EntryRows(
    rows: List<WatchEntry>, resume: Int?, movingTo: Int?, focus: Int?, focused: () -> Unit,
    service: WatchLists, lastEpisode: Int, play: (Player) -> Unit,
    open: (WatchEntry) -> Unit, actions: (WatchEntry) -> Unit,
) {
    val scroll = rememberLazyListState()
    val target = remember { FocusRequester() }
    val toFocus = rows.indexOfFirst { it.id == focus }.takeIf { it >= 0 }
        ?: rows.indexOfFirst { it.id == resume }.coerceAtLeast(0)
    LaunchedEffect(focus, movingTo) {
        if (movingTo != null) scroll.scrollToItem((movingTo - 1).coerceAtLeast(0))
        else if (focus != null) {
            scroll.scrollToItem((toFocus - 1).coerceAtLeast(0))
            target.requestFocusWhenReady()
            focused()
        }
    }
    LazyColumn(state = scroll, verticalArrangement = Arrangement.spacedBy(5.dp),
        contentPadding = PaddingValues(bottom = 28.dp)) {
        itemsIndexed(rows, key = { _, row -> row.id }) { index, row ->
            val more = { actions(row) }
            val heading: @Composable (Modifier) -> Unit = { modifier ->
                ListTile({ open(row) }, modifier.then(if (index == toFocus) Modifier.focusRequester(target) else Modifier),
                    selected = if (movingTo != null) movingTo == index else row.id == resume,
                    onLongClick = more) {
                    Text((index+1).toString(), Modifier.width(27.dp), style = MaterialTheme.typography.titleMedium)
                    Column(Modifier.weight(1f)) {
                        Text(row.item.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (row.item.note.isNotBlank()) Text(row.item.note, style = MaterialTheme.typography.bodyMedium,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    row.item.displayYear.takeIf { it > 0 }?.let { Text("$it", style = MaterialTheme.typography.bodyMedium) }
                    if (row.done) Icon(Icons.Default.Check, "Просмотрено", Modifier.size(18.dp))
                    else if (row.id == resume && movingTo == null) Text("Далее", style = MaterialTheme.typography.labelMedium)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f)) {
                    if (row.item.site != "video" && movingTo == null) {
                        SeriesInList(row, service, if (focus == row.id) lastEpisode else 0, play, heading)
                    } else heading(Modifier)
                }
                ListTile(more, Modifier.width(48.dp)) {
                    Icon(Icons.Default.MoreHoriz, "Действия · ${row.item.label}", Modifier.size(22.dp))
                }
            }
        }
    }
}
