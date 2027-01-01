package tv.citylink.app.ui.settings

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.citylink.app.data.AiReviewError
import tv.citylink.app.data.AiReviews
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiProvider
import tv.citylink.app.player.isUgoosX4q
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.isTelevision
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.theme.Palette

// На Android TV обработчик OPEN_DOCUMENT часто оказывается заглушкой.
// GET_CONTENT через системный выбор позволяет открыть установленный файловый менеджер.
private object PickKeyFile : ActivityResultContracts.GetContent() {
    override fun createIntent(context: Context, input: String): Intent =
        Intent.createChooser(super.createIntent(context, input), "Файл с ключом GigaChat")
}

@Composable
internal fun AiKeySetup(
    ai: AiReviews, model: AiModel, replacing: Boolean, message: String? = null,
    choosing: Boolean = false, onBack: (() -> Unit)? = null, onRemove: (() -> Unit)? = null, onSaved: () -> Unit,
) {
    // Some set-top boxes run regular Android and do not advertise Leanback.
    val touchscreen = LocalContext.current.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) &&
        LocalConfiguration.current.touchscreen != Configuration.TOUCHSCREEN_NOTOUCH
    val transfer = if (!LocalPhone.current && (isTelevision() || isUgoosX4q() || !touchscreen)) ai.keyTransfer else null
    var manual by remember(ai, model) { mutableStateOf(false) }
    val title = if (replacing) "Заменить ключ" else "Добавить ключ"
    if (transfer != null && !manual) {
        // Пока модель выбирают, приём ключа с другого устройства должен быть закрыт.
        if (!choosing) AiKeyTransferPanel(transfer, model, title, message, { manual = true }, onBack, onSaved)
    } else {
        if (onBack != null) AiSettingsHeader("Назад", onBack)
        ManualKeySetup(ai, model, message ?: "$title ${model.provider.title}",
            onTransfer = if (transfer != null) ({ manual = false }) else null,
            onRemove = onRemove.takeIf { replacing }, onSaved = onSaved)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualKeySetup(
    ai: AiReviews, model: AiModel, title: String, onTransfer: (() -> Unit)?, onRemove: (() -> Unit)?, onSaved: () -> Unit,
) {
    val cloud = model.provider == AiProvider.CLOUD
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    var key by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(PickKeyFile) { uri ->
        if (uri == null) {
            problem = "Файл не выбран. Если нет проводника, вставьте ключ в поле выше."
        } else if (uri.scheme != "content") {
            problem = "Выберите файл через другой проводник или вставьте ключ."
        } else scope.launch {
            try {
                key = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                        val buffer = CharArray(1100)
                        var n = 0
                        while (n < buffer.size) {
                            val read = reader.read(buffer, n, buffer.size - n)
                            if (read <= 0) break
                            n += read
                        }
                        if (n in 1 until buffer.size) String(buffer, 0, n).trim().removePrefix("\uFEFF") else ""
                    }.orEmpty()
                }
                problem = if (key.isEmpty()) "Выберите текстовый файл с одним ключом." else null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                problem = "Не удалось прочитать файл."
            }
        }
    }
    fun save() {
        if (saving) return
        if (key.isBlank()) { problem = "Сначала укажите ключ."; return }
        saving = true
        scope.launch {
            try {
                ai.configure(key, model)
                key = ""
                onSaved()
            } catch (e: AiReviewError) {
                problem = e.explanation
                saving = false
            }
        }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, color = Palette.Text, style = MaterialTheme.typography.titleLarge)
        Text(if (cloud) "Вставьте Key Secret из Foundation Models без слова Bearer. Проверка отправит «OK» выбранной модели. Ключ сохранится зашифрованным на этом устройстве." else "Вставьте ключ для физлиц из кабинета Сбера или выберите файл .txt. Перед сохранением приложение проверит ключ и зашифрует его на этом устройстве.",
            color = Palette.TextDim, style = MaterialTheme.typography.bodyLarge)
        BasicTextField(
            value = key, onValueChange = { key = it.take(1100); problem = null },
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
                .border(2.dp, if (focused) Palette.Accent else Palette.CardFocused, RoundedCornerShape(10.dp))
                .padding(14.dp),
            readOnly = saving, singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Palette.Text),
            cursorBrush = SolidColor(Palette.Accent),
            decorationBox = { field ->
                Box { if (key.isEmpty()) Text(if (cloud) "Key Secret" else "Authorization key", color = Palette.TextDim); field() }
            },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("Из файла", {
                if (saving) return@ActionButton
                try { picker.launch("text/plain") }
                catch (_: android.content.ActivityNotFoundException) { problem = "Нет приложения для выбора файлов. Вставьте ключ в поле выше." }
            }, Modifier.focusRequester(first))
            ActionButton("Вставить", {
                if (saving) return@ActionButton
                // Доступ к буферу обмена только по явному нажатию. Не открываем URI из буфера.
                val clip = runCatching {
                    context.getSystemService(ClipboardManager::class.java)?.primaryClip
                        ?.getItemAt(0)?.text?.toString()?.trim()
                }.getOrNull()
                if (clip.isNullOrEmpty() || clip.length > 1024) {
                    problem = "Скопируйте ключ в буфер обмена на этом устройстве."
                } else {
                    key = clip
                    problem = null
                }
            })
            ActionButton(if (saving) "Проверяем…" else "Сохранить", ::save, primary = true)
            if (onTransfer != null) ActionButton("К QR-коду", { if (!saving) onTransfer() })
            if (onRemove != null) ActionButton("Удалить ключ", { if (!saving) confirming = true })
        }
        problem?.let { Text(it, color = Palette.Gold) }
        Text("Сайты получают название или ID фильма и год. Выбранный сервис получает название, год, тип, жанры, начало описания и фрагменты отзывов. Для поиска частей отправляются только названия и годы фильмов. История просмотра остаётся на устройстве.",
            color = Palette.TextDim, style = MaterialTheme.typography.bodyMedium)
    }
    if (confirming && onRemove != null) {
        ConfirmKeyRemoval(ai, model, onCancel = { confirming = false }, onRemoved = onRemove)
    }
    LaunchedEffect(Unit) { first.requestFocusWhenReady() }
}
