package tv.citylink.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.SingletonImageLoader
import kotlinx.coroutines.delay
import tv.citylink.app.BuildConfig
import tv.citylink.app.data.AppSettings
import tv.citylink.app.data.CameraOptions
import tv.citylink.app.data.SkipMode
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.cameras.CameraPill
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.Stepper
import tv.citylink.app.ui.components.isTelevision
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.theme.Insets
import tv.citylink.app.ui.theme.Palette
import tv.citylink.app.update.ReleaseControls
import tv.citylink.app.update.UpdateControls

@Composable
fun SettingsScreen(@Suppress("UNUSED_PARAMETER") nav: NavHostController) {
    val container = LocalAppContainer.current
    val backendLabel = container.backend.description
    val ai = container.backend.aiReviews
    val context = LocalContext.current
    val vm = viewModel {
        SettingsViewModel(
            container.settings, container.content,
            clearImages = {
                SingletonImageLoader.get(context).let { loader ->
                    loader.memoryCache?.clear()
                    loader.diskCache?.clear()
                }
            },
        )
    }
    val s by vm.settings.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val first = remember { FocusRequester() }
    val tablet = !isTelevision()
    val phone = LocalPhone.current
    var editingScale by remember { mutableStateOf(false) }
    var editingDetailScale by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    var cameraSettings by rememberSaveable { mutableStateOf(false) }
    val cameraEntry = remember { FocusRequester() }
    var restoreCameraEntry by remember { mutableStateOf(false) }
    LaunchedEffect(cameraSettings) {
        if (!cameraSettings && !phone) {
            (if (restoreCameraEntry) cameraEntry else first).requestFocusWhenReady()
            restoreCameraEntry = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (cameraSettings) {
            CameraSettings(vm) {
                restoreCameraEntry = true
                cameraSettings = false
            }
        } else LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = if (phone) PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                else PaddingValues(horizontal = Insets.Horizontal, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!phone) item { Text("Настройки", style = MaterialTheme.typography.headlineMedium, color = Palette.Text) }
            item {
                Choice(
                    "Автовоспроизведение", "Следующая серия запускается после обратного отсчёта",
                    listOf(true to "Вкл", false to "Выкл"), s.autoplay, Modifier.focusRequester(first),
                ) { v -> vm.update { it.copy(autoplay = v) } }
            }
            item {
                Choice(
                    "Скрытие контролов", "Через сколько прячется панель плеера",
                    listOf(3000 to "3 с", 5000 to "5 с", 8000 to "8 с", 0 to "Никогда"), s.controlsTimeoutMs,
                ) { v -> vm.update { it.copy(controlsTimeoutMs = v) } }
            }
            if (!phone) item {
                Choice(
                    "Шаг перемотки", "При удержании ускоряется ×3 и ×6",
                    listOf(5 to "5 с", 10 to "10 с", 15 to "15 с", 30 to "30 с"), s.seekStepSec,
                ) { v -> vm.update { it.copy(seekStepSec = v) } }
            }
            item {
                Choice(
                    "Пропуск заставок", "Кнопка — предложить, Авто — пропускать сразу",
                    listOf(SkipMode.BUTTON to "Кнопка", SkipMode.AUTO to "Авто", SkipMode.OFF to "Выкл"), s.skipMode,
                ) { v -> vm.update { it.copy(skipMode = v) } }
            }
            item {
                Choice(
                    "Сохранение прогресса", "Как часто плеер сохраняет позицию просмотра",
                    listOf(1000 to "1 с", 3000 to "3 с", 5000 to "5 с", 10000 to "10 с", 15000 to "15 с"), s.saveIntervalMs,
                ) { v -> vm.update { it.copy(saveIntervalMs = v) } }
            }
            if (BuildConfig.FLAVOR == "standalone") {
                item {
                    val maxAuto = if (s.filmPromptMinutes == 0) AppSettings.FILM_MINUTES_MAX else s.filmPromptMinutes - 1
                    FilmMinutesSetting(
                        "Считать фильм просмотренным",
                        if (s.filmAutoMinutes == maxAuto && s.filmPromptMinutes > 0)
                            "Чтобы увеличить время, сначала увеличьте время вопроса ниже или отключите его."
                        else "Если до конца меньше указанного времени.\n0 — только по окончании фильма.",
                        s.filmAutoMinutes, (0..maxAuto).toList(),
                    ) { v -> vm.update { it.copy(filmAutoMinutes = v) } }
                }
                item {
                    FilmMinutesSetting(
                        "Спрашивать при выходе из фильма",
                        if (s.filmAutoMinutes == AppSettings.FILM_MINUTES_MAX)
                            "Вопрос отключён. Чтобы включить его, уменьшите время автоматической отметки."
                        else "Пока фильм ещё не отмечен и до конца меньше указанного времени. 0 — не спрашивать.",
                        s.filmPromptMinutes, listOf(0) + (s.filmAutoMinutes + 1..AppSettings.FILM_MINUTES_MAX),
                    ) { v -> vm.update { it.copy(filmPromptMinutes = v) } }
                }
            }
            if (!phone) item {
                SettingRow("Масштаб интерфейса", if (tablet) "Кнопки − и + меняют масштаб" else "Enter — изменить стрелками ←/→") {
                    Stepper(
                        value = s.uiScale, onChange = { v -> vm.update { it.copy(uiScale = v) } }, format = { "$it%" },
                        min = AppSettings.UI_SCALE_MIN, max = AppSettings.UI_SCALE_MAX, step = 5,
                        editing = editingScale, onEditingChange = { editingScale = it },
                    )
                }
            }
            if (!phone) item {
                SettingRow("Масштаб страницы тайтла", "Дополнительно к общему масштабу") {
                    Stepper(
                        value = s.detailScale, onChange = { v -> vm.update { it.copy(detailScale = v) } }, format = { "$it%" },
                        min = AppSettings.UI_SCALE_MIN, max = AppSettings.UI_SCALE_MAX, step = 5,
                        editing = editingDetailScale, onEditingChange = { editingDetailScale = it },
                    )
                }
            }
            if (ai != null) item {
                SettingRow("AI-обзоры", if (s.showAiReviews) s.aiModel.label else "GigaChat выключен") {
                    AiSettingsEntry(ai, s.showAiReviews, s.aiModel, onModel = { model ->
                        vm.update { it.copy(aiModel = model) }
                    }) { enabled ->
                        vm.update { it.copy(showAiReviews = enabled) }
                    }
                }
            }
            if (container.cameras != null) item {
                SettingRow("Камеры", "Звук при открытии и идентификатор установки") {
                    ActionButton("Настроить", { cameraSettings = true }, Modifier.focusRequester(cameraEntry))
                }
            }
            item {
                SettingRow("Кеш картинок", "Постеры скачаются заново") {
                    ActionButton("Очистить", onClick = vm::clearImageCache)
                }
            }
            item {
                SettingRow("Синхронизация", "Подтянуть обновления с karelia.pro сейчас") {
                    ActionButton("Синхронизировать", onClick = vm::syncNow)
                }
            }
            if (container.githubUpdates != null) {
                item {
                    Choice(
                        "Проверка обновлений", "Искать новую версию на GitHub при запуске",
                        listOf(true to "Вкл", false to "Выкл"), s.autoCheckUpdates,
                    ) { v -> vm.update { it.copy(autoCheckUpdates = v) } }
                }
                item {
                    Choice(
                        "Автозагрузка обновлений", "Скачивать в фоне. Установку подтверждаете вы",
                        listOf(true to "Вкл", false to "Выкл"), s.autoDownloadUpdates,
                    ) { v -> vm.update { it.copy(autoDownloadUpdates = v) } }
                }
            }
            item {
                SettingRow("Версия", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · $backendLabel", responsive = true) {
                    if (container.githubUpdates != null) ReleaseControls()
                    if (container.updates != null) UpdateControls()
                }
            }
        }

        message?.let { msg ->
            LaunchedEffect(msg) { delay(2500); vm.clearMessage() }
            Text(
                msg, color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp)
                    .background(Palette.Surface, RoundedCornerShape(12.dp)).padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun FilmMinutesSetting(
    label: String, desc: String, minutes: Int, choices: List<Int>, onChange: (Int) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    SettingRow(label, desc, responsive = true) {
        // Ноль доступен сразу перед минимальным допустимым временем вопроса.
        Stepper(
            value = choices.indexOf(minutes), max = choices.lastIndex,
            onChange = { onChange(choices[it]) }, format = { "${choices[it]} мин" },
            editing = editing, onEditingChange = { editing = it },
        )
    }
}

@Composable
internal fun CameraSettings(vm: SettingsViewModel, onBack: () -> Unit) {
    val phone = LocalPhone.current
    val options by vm.cameraOptions.collectAsStateWithLifecycle(CameraOptions())
    val change by vm.cameraIdChange.collectAsStateWithLifecycle()
    val first = remember { FocusRequester() }
    val regenerate = remember { FocusRequester() }
    var saving by remember { mutableStateOf(false) }
    val suffix = options.installationId?.replace(":", "")?.takeLast(8)?.chunked(4)?.joinToString(" · ")
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { first.requestFocusWhenReady() }
    LaunchedEffect(change) {
        if (saving && change == CameraIdChange.Idle) regenerate.requestFocusWhenReady()
        saving = change == CameraIdChange.Saving
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = if (phone) PaddingValues(16.dp) else PaddingValues(horizontal = Insets.Horizontal, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (!phone) CameraPill("← Настройки", null, onBack)
                Text("Камеры", style = MaterialTheme.typography.headlineMedium, color = Palette.Text)
            }
        }
        item {
            SettingRow("Звук при открытии", "Включать звук, если камера передаёт аудио", responsive = true) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    CameraPill("Вкл", null, { vm.setCameraSound(true) }, options.sound, modifier = Modifier.focusRequester(first))
                    CameraPill("Выкл", null, { vm.setCameraSound(false) }, !options.sound)
                }
            }
        }
        item {
            SettingRow("Идентификатор установки", suffix?.let { "Создан на этом устройстве · $it" } ?: "Загрузка…", responsive = true) {
                CameraPill(
                    if (change == CameraIdChange.Saving) "Сохранение…" else "Создать новый",
                    null, vm::requestCameraIdChange, modifier = Modifier.focusRequester(regenerate),
                    enabled = change != CameraIdChange.Saving,
                )
            }
        }
    }

    if (change == CameraIdChange.Confirm) {
        Dialog(onDismissRequest = vm::cancelCameraIdChange) {
            val cancel = remember { FocusRequester() }
            LaunchedEffect(Unit) { cancel.requestFocusWhenReady() }
            Column(
                Modifier.width(500.dp).background(Palette.Surface, RoundedCornerShape(18.dp)).padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Создать новый идентификатор?", style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
                Text("Старый идентификатор будет заменён. Избранные камеры и настройки звука сохранятся.", color = Palette.TextDim)
                if (phone) {
                    ActionButton("Отмена", vm::cancelCameraIdChange, Modifier.focusRequester(cancel), primary = true)
                    ActionButton("Создать новый", vm::confirmCameraIdChange)
                } else Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    CameraPill("Отмена", null, vm::cancelCameraIdChange, modifier = Modifier.focusRequester(cancel))
                    CameraPill("Создать новый", null, vm::confirmCameraIdChange)
                }
            }
        }
    }
}

@Composable
private fun SettingRow(label: String, desc: String, responsive: Boolean = false, control: @Composable () -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(Palette.Surface, RoundedCornerShape(12.dp)).padding(horizontal = if (LocalPhone.current) 16.dp else 24.dp, vertical = 16.dp),
    ) {
        val labels: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier) {
                Text(label, style = MaterialTheme.typography.titleLarge, color = Palette.Text)
                Text(desc, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim)
            }
        }
        if ((!isTelevision() && maxWidth < 820.dp) || (responsive && maxWidth < 620.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                labels(Modifier)
                control()
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                labels(Modifier.width(420.dp))
                control()
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun <T> Choice(
    label: String,
    desc: String,
    options: List<Pair<T, String>>,
    selected: T,
    firstModifier: Modifier = Modifier,
    onPick: (T) -> Unit,
) {
    SettingRow(label, desc) {
        FlowRow(
            Modifier.focusRestorer(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEachIndexed { i, (v, l) ->
                FilterChip(l, v == selected, onClick = { onPick(v) }, modifier = if (i == 0) firstModifier else Modifier)
            }
        }
    }
}
