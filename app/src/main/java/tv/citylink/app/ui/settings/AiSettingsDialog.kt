package tv.citylink.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import tv.citylink.app.data.AiReviewError
import tv.citylink.app.data.AiReviews
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiProvider
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.phone.StackOnPhone
import tv.citylink.app.ui.theme.Palette

@Composable
internal fun AiSettingsEntry(
    ai: AiReviews, enabled: Boolean, model: AiModel, onModel: (AiModel) -> Unit, onEnabled: (Boolean) -> Unit,
) {
    var show by remember { mutableStateOf(false) }
    val entry = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    ActionButton("Настроить GigaChat", { show = true }, Modifier.focusRequester(entry))
    if (show) key(model) {
        AiSettingsDialog(ai, enabled, model, onModel, onEnabled) {
            show = false
            scope.launch { entry.requestFocusWhenReady() }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiSettingsDialog(
    ai: AiReviews, enabled: Boolean, model: AiModel, onModel: (AiModel) -> Unit,
    onEnabled: (Boolean) -> Unit, onDismiss: () -> Unit,
) {
    val phone = LocalPhone.current
    var choosing by remember { mutableStateOf(false) }
    val cloud = model.provider == AiProvider.CLOUD
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var hasKey by remember { mutableStateOf<Boolean?>(null) }
    var editing by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val back = { if (editing) editing = false else onDismiss() }

    LaunchedEffect(ai) {
        try {
            hasKey = ai.hasKey(model.provider)
        } catch (e: AiReviewError) {
            hasKey = false
            problem = e.explanation
        }
    }
    fun check() {
        if (checking) return
        checking = true
        status = null
        problem = null
        scope.launch {
            try {
                ai.checkKey(model)
                status = if (cloud) "Cloud.ru принял ключ" else "GigaChat принял ключ"
            } catch (e: AiReviewError) {
                problem = e.explanation
            } finally {
                checking = false
            }
        }
    }

    Dialog(
        onDismissRequest = back,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            securePolicy = if (editing) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit,
        ),
    ) {
        Column(
            Modifier.padding(if (phone) 12.dp else 24.dp).widthIn(max = 660.dp).fillMaxWidth()
                .background(Palette.Surface, RoundedCornerShape(20.dp)).padding(if (phone) 16.dp else 26.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (editing) {
                AiKeySetup(ai, model, replacing = hasKey == true, onBack = back) {
                    hasKey = true
                    status = "Ключ проверен и сохранён"
                    problem = null
                    editing = false
                }
            } else {
                AiSettingsHeader("Готово", back)
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (phone) Text("AI-обзоры и поиск частей фильма", color = Palette.Text)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!phone) Text("AI-обзоры и поиск частей фильма", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                            color = Palette.Text)
                        FilterChip("Вкл", enabled, { onEnabled(true) })
                        FilterChip("Выкл", !enabled, { onEnabled(false) })
                    }
                    Column(Modifier.fillMaxWidth().background(Palette.Card, RoundedCornerShape(14.dp)).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StackOnPhone(8.dp, Alignment.CenterVertically) { flexible ->
                            Text("По умолчанию", flexible, color = Palette.Text)
                            ActionButton(model.label, { if (!checking) choosing = true }, primary = true)
                        }
                        val description = when (hasKey) {
                            null -> "Проверяем наличие ключа…"
                            true -> "Ключ сохранён на этом устройстве"
                            false -> if (cloud) "Нужен Key Secret от Cloud.ru" else "Нужен личный ключ GigaChat API для физлиц"
                        }
                        Text(problem ?: status ?: description, style = MaterialTheme.typography.bodyLarge,
                            color = when {
                                problem != null -> Palette.Gold
                                hasKey == true -> Color(0xFFA0E6B1)
                                else -> Palette.TextDim
                            })
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (hasKey) {
                            true -> {
                                ActionButton(if (checking) "Проверяем…" else "Проверить", ::check, Modifier.focusRequester(focus))
                                ActionButton("Заменить", { if (!checking) editing = true })
                                ActionButton("Удалить ключ", { if (!checking) confirming = true })
                            }
                            false -> ActionButton("Добавить ключ", { editing = true }, Modifier.focusRequester(focus), primary = true)
                            null -> Unit
                        }
                    }
                    Text((if (phone) "Стрелка рядом с кнопкой «Обзор ИИ» позволяет выбрать модель на один раз. "
                        else "Удерживайте ОК на кнопке AI, чтобы выбрать модель на один раз. ") +
                        if (cloud) "Проверка ключа отправляет короткий запрос в Cloud.ru." else "Обзоры используют токены вашего проекта.",
                        style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim)
                }
                LaunchedEffect(hasKey, confirming) {
                    if (hasKey != null && !confirming) focus.requestFocusWhenReady()
                }
            }
        }
    }
    if (choosing) AiModelPicker(ai, model, "Модель GigaChat по умолчанию", onDismiss = { choosing = false }) {
        choosing = false
        onModel(it)
    }
    if (confirming) ConfirmKeyRemoval(ai, model, onCancel = { confirming = false }) {
        confirming = false
        hasKey = false
        status = "Ключ удалён с устройства"
        problem = null
    }
}

@Composable
internal fun AiSettingsHeader(action: String, back: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Default.AutoAwesome, null, tint = Color(0xFFA0E6B1))
        Text("AI-обзоры", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
        ActionButton(action, back)
    }
}

@Composable
internal fun ConfirmKeyRemoval(ai: AiReviews, model: AiModel, onCancel: () -> Unit, onRemoved: () -> Unit) {
    val cancel = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val dismiss = { if (!busy) onCancel() }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) { cancel.requestFocusWhenReady() }
        Column(
            Modifier.padding(24.dp).widthIn(max = 500.dp).fillMaxWidth()
                .background(Palette.Surface, RoundedCornerShape(18.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Удалить ключ " + model.provider.title + "?", style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
            Text("Удалятся ключ и сохранённые обзоры только этого сервиса. Второй ключ останется на устройстве.",
                style = MaterialTheme.typography.bodyLarge, color = Palette.TextDim)
            problem?.let { Text(it, color = Palette.Gold) }
            StackOnPhone(14.dp) {
                ActionButton("Отмена", dismiss, Modifier.focusRequester(cancel))
                ActionButton(if (busy) "Удаляем…" else "Удалить", {
                    if (busy) return@ActionButton
                    busy = true
                    scope.launch {
                        try {
                            ai.configure("", model)
                            onRemoved()
                        } catch (e: AiReviewError) {
                            problem = e.explanation
                            busy = false
                        }
                    }
                })
            }
        }
    }
}
