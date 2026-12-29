package tv.citylink.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.data.*
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.phone.StackOnPhone
import tv.citylink.app.ui.theme.Palette
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun AiModelPicker(
    ai: AiReviews, current: AiModel, title: String, onDismiss: () -> Unit, onPick: (AiModel) -> Unit,
) {
    val phone = LocalPhone.current
    var provider by remember { mutableStateOf(current.provider) }
    var confirm by remember { mutableStateOf<AiModel?>(null) }
    val activeTab = remember { FocusRequester() }
    val focus = remember { FocusRequester() }
    val back = { if (confirm != null) confirm = null else onDismiss() }
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(if (phone) 12.dp else 18.dp).widthIn(max = 680.dp).fillMaxWidth()
            .background(Palette.Surface, RoundedCornerShape(18.dp)).padding(if (phone) 16.dp else 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val pending = confirm
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, Modifier.weight(1f), color = Palette.Text, style = MaterialTheme.typography.titleLarge)
                ActionButton("Назад", back, Modifier.focusRequester(focus))
            }
            if (pending != null) {
                LaunchedEffect(pending) { focus.requestFocusWhenReady() }
                Text("Запросы к ${pending.label} могут быть платными. Стоимость зависит от тарифа Cloud.ru.",
                    color = Palette.Gold)
                ActionButton("Выбрать ${pending.title}", { onPick(pending) })
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AiProvider.entries.forEach { item ->
                        FilterChip(item.title, item == provider, { provider = item },
                            if (item == provider) Modifier.focusRequester(activeTab) else Modifier)
                    }
                }
                key(provider) {
                    val selected = remember { FocusRequester() }
                    var info by remember { mutableStateOf<List<AiModelInfo>?>(null) }
                    var status by remember { mutableStateOf("Проверяем список моделей…") }
                    val models = info ?: AiModel.entries.filter { it.provider == provider }.map { AiModelInfo(it) }
                    val initial = models.firstOrNull { it.model == current } ?: models.first()
                    LaunchedEffect(provider) {
                        try {
                            if (ai.hasKey(provider)) {
                                val result = ai.models(provider)
                                info = result.ifEmpty { null }
                                status = when {
                                    result.isEmpty() -> "Сервис не вернул список. Показаны встроенные модели."
                                    provider == AiProvider.CLOUD -> "Доступ зависит от ключа. Тарифы могут измениться."
                                    result.any { it.remaining != null } -> "Остаток токенов указан для доступных пакетов."
                                    else -> "Сбер не сообщил остаток токенов."
                                }
                            } else status = "Для подключения понадобится ключ ${provider.title}."
                        } catch (_: AiReviewError) {
                            status = "Список недоступен. Показаны встроенные модели."
                        }
                    }
                    Text(status, color = Palette.TextDim, style = MaterialTheme.typography.bodyMedium)
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        models.forEach { entry ->
                            val model = entry.model
                            key(model) {
                                StackOnPhone(12.dp, Alignment.CenterVertically) { flexible ->
                                    val button = (if (phone) Modifier.fillMaxWidth() else Modifier.width(196.dp))
                                        .then(if (entry == initial) Modifier.focusRequester(selected) else Modifier)
                                        .then(if (entry == models.first()) Modifier.focusProperties { up = activeTab } else Modifier)
                                    ActionButton((if (model == current) "✓ " else "") + model.title, {
                                        if (entry.paid || model.paid) confirm = model else onPick(model)
                                    }, button, primary = model == current)
                                    Column(flexible) {
                                        Text(model.hint, style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
                                        if (entry.remaining != null) Text(
                                            "Осталось " + NumberFormat.getIntegerInstance(Locale.forLanguageTag("ru")).format(entry.remaining) + " ток.",
                                            style = MaterialTheme.typography.bodySmall, color = Palette.TextDim)
                                        if (entry.paid || model.paid) Text("Платная модель", color = Palette.Gold,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                    if (!phone) LaunchedEffect(initial.model) { selected.requestFocusWhenReady() }
                }
            }
        }
    }
}
