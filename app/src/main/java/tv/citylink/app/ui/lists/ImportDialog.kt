package tv.citylink.app.ui.lists

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.*
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tv.citylink.app.data.*
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.home.ConfirmDialog
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.phone.StackOnPhone
import tv.citylink.app.ui.theme.Palette

private object PickList : ActivityResultContracts.GetContent() {
    override fun createIntent(context: Context, input: String): Intent =
        Intent.createChooser(super.createIntent(context, input).putExtra(
            Intent.EXTRA_MIME_TYPES, arrayOf("text/plain", "application/pdf")
        ), "Список просмотра")
}

private data class Candidate(val row: ImportRow, val match: ListTitle? = null)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImportDialog(
    service: WatchLists, documents: ListDocuments, close: () -> Unit,
    save: (String, List<ListTitle>) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var receiving by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    var loading by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableIntStateOf(0) }
    var checked by remember { mutableStateOf(false) }
    val rows = remember { mutableStateListOf<Candidate>() }
    var correct by remember { mutableStateOf<Candidate?>(null) }
    val focus = remember { FocusRequester() }
    val checkFocus = remember { FocusRequester() }

    fun read(bytes: suspend () -> ByteArray) {
        loading = true
        scope.launch {
            try {
                val raw = documents.text(bytes())
                val draft = parseListText(raw)
                if (draft.name.isNotBlank()) name = draft.name
                text = raw.removePrefix("\uFEFF")
                problem = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                problem = "Не удалось прочитать список. Выберите TXT в UTF-8 или текстовый PDF до 2 МБ."
            } finally { loading = false }
        }
    }

    val picker = rememberLauncherForActivityResult(PickList) { uri ->
        if (uri?.scheme == "content") read {
            withContext(Dispatchers.IO) {
                checkNotNull(context.contentResolver.openInputStream(uri)).use { it.boundedBytes() }
            }
        } else problem = "Файл не выбран. Можно вставить текст или передать его с телефона."
    }
    fun check() {
        val draft = try { parseListText(text) } catch (e: IllegalArgumentException) {
            problem = e.message
            return
        }
        if (name.isBlank()) name = draft.name.ifBlank { "Мой список" }
        problem = null
        rows.clear()
        rows.addAll(draft.rows.map { Candidate(it) })
        checking = 1
        scope.launch {
            draft.rows.forEachIndexed { index, row ->
                checking = index+1
                val match = listOperation({}) { withTimeoutOrNull(18_000) { service.lookup(row) } }
                rows[index] = Candidate(row,match)
            }
            checking = 0
            checked = true
        }
    }
    if (receiving) {
        ReceiveList(documents, { receiving = false }) { data ->
            receiving = false
            pending = data
        }
        return
    }
    val bytes = pending
    if (bytes != null) {
        ConfirmDialog("Получен файл со списком. Открыть для проверки?", "Открыть",
            onConfirm = { pending = null; read { bytes } }, onDismiss = { pending = null })
        return
    }
    val phone = LocalPhone.current
    ListDialog("Импорт списка", close) {
        when {
            loading -> Text("Читаем документ…", color = Palette.Text)
            checking != 0 -> {
                Text("Проверяем в Ситилинке · $checking из ${rows.size}", color = Palette.Text)
                Text(rows[checking-1].row.label, color = Palette.TextDim)
                ActionButton("Отмена", close, Modifier.focusRequester(focus))
                LaunchedEffect(Unit) { focus.requestFocusWhenReady() }
            }
            checked -> {
                val titles = rows.mapNotNull { it.match }
                val missing = rows.size - titles.size
                val duplicates = titles.size - titles.distinctBy { it.key }.size
                ListField(name, "Название списка", { name = it; problem = null })
                Text("Найдено ${titles.size} из ${rows.size}. Выберите строку, чтобы исправить совпадение.",
                    color = if (missing > 0) Palette.Gold else Palette.TextDim)
                if (duplicates > 0) Text("Повторных пунктов — $duplicates. Оставим первое вхождение.", color = Palette.Gold)
                StackOnPhone(12.dp) {
                    ActionButton(if (missing == 0) "Создать список" else "Уточнить", {
                        when {
                            missing > 0 -> correct = rows.first { it.match == null }
                            name.isBlank() -> problem = "Введите название списка"
                            titles.isEmpty() -> problem = "Список пуст"
                            else -> save(name.trim(),titles)
                        }
                    }, Modifier.focusRequester(focus), primary = true)
                    ActionButton("К тексту", { checked = false; problem = null })
                }
                LaunchedEffect(Unit) { focus.requestFocusWhenReady() }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 250.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    itemsIndexed(rows) { index, candidate ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val card = candidate.match
                            ListChoice("${index+1}. " + (card?.let {
                                listOfNotNull(it.label, it.displayYear.takeIf { year -> year > 0 }).joinToString(" · ")
                            }
                                ?: "Найти · ${candidate.row.label}"), Modifier.weight(1f)) { correct = candidate }
                            FilterChip("Убрать", false, { rows.removeAt(index); if (rows.isEmpty()) checked = false })
                        }
                    }
                }
            }
            else -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton(if (phone) "С другого устройства" else "С телефона или ПК", { receiving = true }, Modifier.focusRequester(focus))
                    ActionButton("Из файла", {
                        try { picker.launch("*/*") } catch (_: android.content.ActivityNotFoundException) {
                            problem = if (phone) "Нет файлового менеджера. Вставьте текст списка."
                            else "Нет файлового менеджера. Вставьте текст или используйте телефон."
                        }
                    })
                    ActionButton("Вставить", {
                        val clip = runCatching {
                            context.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.text?.toString()
                        }.getOrNull()
                        if (clip.isNullOrBlank() || clip.length > MAX_LIST_TEXT) problem = "Скопируйте текст списка на этом устройстве."
                        else { text = clip; problem = null }
                    })
                }
                ListField(name, "Название списка", { name = it })
                ListField(text, "По одному на строку\nТор (2011)\nЛоки — сезон 2 (2023) | Заметка",
                    { text = it; problem = null }, lines = 5, limit = MAX_LIST_TEXT)
                Text("TXT или текстовый PDF до 2 МБ. В каталог отправляются названия для поиска совпадений.",
                    color = Palette.TextDim, style = MaterialTheme.typography.bodyMedium)
                ActionButton("Проверить", ::check, Modifier.focusRequester(checkFocus), primary = true)
                LaunchedEffect(Unit) { (if (text.isEmpty()) focus else checkFocus).requestFocusWhenReady() }
            }
        }
        problem?.let { Text(it,color = Palette.Gold) }
    }
    correct?.let { candidate ->
        FindTitleDialog(service, { correct = null }, candidate.row.title) { replacement ->
            val index = rows.indexOfFirst { it === candidate }
            if (index >= 0) rows[index] = candidate.copy(match = replacement.copy(note = candidate.row.note))
            correct = null
        }
    }
}

private fun InputStream.boundedBytes(): ByteArray {
    val buffer = ByteArray(MAX_LIST_BYTES+1)
    var n = 0
    while (n < buffer.size) {
        val read = read(buffer,n,buffer.size-n)
        if (read <= 0) break
        n += read
    }
    require(n in 1..MAX_LIST_BYTES)
    return buffer.copyOf(n)
}

/** Четыре свободных модуля по краям. Целые пиксели сохраняют резкие границы на экранах разной плотности. */
@Composable
private fun TransferCode(bits: Array<BooleanArray>) {
    Canvas(Modifier.size(164.dp)) {
        drawRect(Color.White)
        val unit = (size.minDimension.toInt() / (bits.size + 8)).coerceAtLeast(1)
        val inset = (size.minDimension.toInt() - bits.size * unit) / 2
        val square = Size(unit.toFloat(), unit.toFloat())
        bits.forEachIndexed { y, row ->
            row.forEachIndexed { x, dark ->
                if (dark) drawRect(Color.Black, Offset((inset + x * unit).toFloat(), (inset + y * unit).toFloat()), square)
            }
        }
    }
}

@Composable
private fun ReceiveList(documents: ListDocuments, close: () -> Unit, received: (ByteArray) -> Unit) {
    var session by remember { mutableStateOf<ListReceiver?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val cancel = remember { FocusRequester() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { close() }
    LaunchedEffect(Unit) {
        try {
            withContext(Dispatchers.IO) {
                documents.receiver().use { receiver ->
                    withContext(Dispatchers.Main) { session = receiver }
                    val data = withTimeoutOrNull(300_000) { receiver.receive() }
                    withContext(Dispatchers.Main) {
                        if (data == null) error = "Время ожидания истекло" else received(data)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "Не удалось открыть приём. Проверьте подключение к домашней сети."
        }
    }
    val phone = LocalPhone.current
    ListDialog(if (phone) "Передать на телефон" else "Передать на телевизор", close) {
        if (error == null) {
            val active = session
            if (active == null) Text("Готовим адрес…", color = Palette.TextDim)
            else {
                if (phone) {
                    TransferCode(active.qrCode)
                    Text("Откройте адрес на другом устройстве в той же сети.", color = Palette.Text)
                    Text(active.url, color = Palette.Accent, style = MaterialTheme.typography.titleMedium)
                } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    TransferCode(active.qrCode)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Наведите камеру телефона на код или откройте адрес на компьютере в той же сети.",
                            color = Palette.Text, style = MaterialTheme.typography.bodyLarge)
                        Text(active.url, color = Palette.Accent, style = MaterialTheme.typography.titleMedium)
                    }
                }
                Text("Одноразовая ссылка действует 5 минут, пока это окно открыто. Передача без шифрования. Используйте доверенную домашнюю сеть.",
                    color = Palette.TextDim)
            }
        } else Text(error!!,color = Palette.Gold)
        ActionButton("Отмена", close, Modifier.focusRequester(cancel))
        LaunchedEffect(Unit) { cancel.requestFocusWhenReady() }
    }
}
