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
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.Palette

@Composable
internal fun AiSettingsEntry(ai: AiReviews, enabled: Boolean, onEnabled: (Boolean) -> Unit) {
    var show by remember { mutableStateOf(false) }
    val entry = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    ActionButton("Настроить GigaChat", { show = true }, Modifier.focusRequester(entry))
    if (show) AiSettingsDialog(ai, enabled, onEnabled) {
        show = false
        scope.launch { entry.requestFocusWhenReady() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiSettingsDialog(ai: AiReviews, enabled: Boolean, onEnabled: (Boolean) -> Unit, onDismiss: () -> Unit) {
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
            hasKey = ai.hasKey()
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
                ai.checkKey()
                status = "GigaChat принял ключ"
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
            Modifier.padding(24.dp).widthIn(max = 660.dp).fillMaxWidth()
                .background(Palette.Surface, RoundedCornerShape(20.dp)).padding(26.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.AutoAwesome, null, tint = Color(0xFFA0E6B1))
                Text("AI-обзоры", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
                ActionButton(if (editing) "Назад" else "Готово", back)
            }
            if (editing) {
                AiKeySetup(ai, if (hasKey == true) "Заменить ключ GigaChat" else "Добавить ключ GigaChat") {
                    hasKey = true
                    status = "Ключ проверен и сохранён"
                    problem = null
                    editing = false
                }
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Кнопка AI рядом с отзывами", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                            color = Palette.Text)
                        FilterChip("Вкл", enabled, { onEnabled(true) })
                        FilterChip("Выкл", !enabled, { onEnabled(false) })
                    }
                    Column(Modifier.fillMaxWidth().background(Palette.Card, RoundedCornerShape(14.dp)).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("GigaChat 3 Ultra", color = Palette.Text, style = MaterialTheme.typography.titleLarge)
                        val description = when (hasKey) {
                            null -> "Проверяем наличие ключа…"
                            true -> "Ключ сохранён на этом устройстве"
                            false -> "Нужен личный ключ GigaChat API для физлиц"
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
                    Text("По нажатию AI приложение ищет мнения в интернете. GigaChat готовит два коротких абзаца за токены вашего проекта. Проверка ключа не создаёт обзор.",
                        style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim)
                }
                LaunchedEffect(hasKey, confirming) {
                    if (hasKey != null && !confirming) focus.requestFocusWhenReady()
                }
            }
        }
    }
    if (confirming) ConfirmKeyRemoval(ai, onCancel = { confirming = false }) {
        confirming = false
        hasKey = false
        status = "Ключ удалён с устройства"
        problem = null
    }
}

@Composable
internal fun ConfirmKeyRemoval(ai: AiReviews, onCancel: () -> Unit, onRemoved: () -> Unit) {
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
            Text("Удалить ключ GigaChat?", style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
            Text("На этом устройстве сотрутся ключ и сохранённые AI-обзоры. Для новых обзоров понадобится снова ввести ключ.",
                style = MaterialTheme.typography.bodyLarge, color = Palette.TextDim)
            problem?.let { Text(it, color = Palette.Gold) }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ActionButton("Отмена", dismiss, Modifier.focusRequester(cancel))
                ActionButton(if (busy) "Удаляем…" else "Удалить", {
                    if (busy) return@ActionButton
                    busy = true
                    scope.launch {
                        try {
                            ai.configure("")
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
