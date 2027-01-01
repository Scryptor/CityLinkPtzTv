package tv.citylink.app.ui.settings

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import tv.citylink.app.data.AiKeyPhase
import tv.citylink.app.data.AiKeyTransfer
import tv.citylink.app.data.AiKeyTransferState
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiReviewError
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.TransferCode
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.Palette

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiKeyTransferPanel(
    transfer: AiKeyTransfer, model: AiModel, title: String, message: String?,
    onManual: () -> Unit, onBack: (() -> Unit)?, onSaved: () -> Unit,
) {
    var session by remember { mutableStateOf<AiKeyTransferState?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val saved by rememberUpdatedState(onSaved)
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }

    // Слушаем только при открытом окне. После возврата из фона прежняя ссылка уже недействительна.
    LifecycleStartEffect(transfer, model, attempt) {
        failure = null
        val job = scope.launch {
            try {
                transfer.receive(model) {
                    ensureActive()
                    session = it
                }
                ensureActive()
                saved()
            } catch (e: AiReviewError) {
                ensureActive()
                session = null
                failure = e.explanation
            }
        }
        onStopOrDispose {
            job.cancel()
            session = null
        }
    }

    val active = session
    val checking = active?.phase == AiKeyPhase.CHECKING
    val waiting = active?.phase == AiKeyPhase.WAITING
    val mint = Color(0xFFA0E6B1)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxHeight < 320.dp
        val qrSide = (maxHeight - 86.dp).coerceIn(132.dp, 224.dp)
        val codeWidth = (maxWidth * .46f).coerceAtMost(310.dp)
        val gap = if (compact) 6.dp else 10.dp
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (active != null && waiting) {
                    Column(
                        Modifier.width(codeWidth),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TransferCode(active.qrCode, Modifier.size(minOf(qrSide, codeWidth)).clip(RoundedCornerShape(12.dp)).semantics {
                            contentDescription = "QR-код для настройки ключа"
                        })
                        // Оставляем весь адрес в одну строку, в том числе для четырёх трёхзначных октетов.
                        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val fontSize = with(LocalDensity.current) { (maxWidth * 1.6f / active.url.length).toSp() }
                            Text(active.url, color = Palette.Mint, style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace, fontSize = fontSize, maxLines = 1)
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(gap)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.AutoAwesome, null, Modifier.size(22.dp), tint = mint)
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Palette.Text)
                        if (active != null && !checking) TransferCountdown(active.expiresAtElapsedMs)
                    }
                    Text(model.label, style = MaterialTheme.typography.titleMedium, color = mint)
                    when {
                        active == null -> Text(failure ?: "Готовим ссылку…",
                            color = if (failure != null) Palette.Gold else Palette.TextDim)
                        waiting -> {
                            val hint = active.problem ?: message
                            if (hint != null) Text(hint, style = MaterialTheme.typography.bodyMedium,
                                color = if (active.problem != null) Palette.Gold else Palette.TextDim)
                            Text("Отсканируйте QR‑код телефоном или откройте ссылку на компьютере в той же домашней сети.",
                                style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                                color = Palette.Text)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text("Код для ПК", style = MaterialTheme.typography.bodyLarge, color = Palette.TextDim)
                                Text(active.code.chunked(3).joinToString(" "), color = Palette.Text,
                                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.headlineSmall)
                            }
                        }
                        else -> BrowserStatus(active)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (failure != null) ActionButton("Обновить код", { attempt++ }, Modifier.focusRequester(first))
                        if (!checking) ActionButton("Ввести на ТВ", onManual,
                            if (failure == null) Modifier.focusRequester(first) else Modifier)
                        if (active != null && !waiting && !checking) ActionButton("Новый код", { attempt++ })
                        if (onBack != null) ActionButton("Назад", onBack,
                            if (checking) Modifier.focusRequester(first) else Modifier)
                    }
                }
            }
            if (failure == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Info, null, Modifier.size(18.dp), tint = mint)
                    Text("Не закрывайте это окно до завершения настройки.",
                        style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
                }
            }
        }
    }
    LaunchedEffect(attempt, failure, checking) {
        if (!checking || onBack != null) first.requestFocusWhenReady()
    }
}

@Composable
private fun BrowserStatus(state: AiKeyTransferState) {
    val (icon, title, hint) = when (state.phase) {
        AiKeyPhase.CONNECTED -> if (state.problem != null) {
            Triple(Icons.Outlined.Warning, state.problem, "Проверьте данные в браузере и повторите попытку.")
        } else {
            Triple(Icons.Outlined.Devices, "Браузер подключён",
                "Вставьте ключ в браузере и нажмите «Проверить и сохранить».")
        }
        AiKeyPhase.CHECKING -> Triple(Icons.Outlined.HourglassTop, "Ключ получен. Проверяем доступ…", null)
        AiKeyPhase.DISCONNECTED -> Triple(Icons.Outlined.WifiOff, "Связь с браузером потеряна",
            "Вернитесь на ту же страницу в браузере или нажмите «Новый код» на телевизоре.")
        AiKeyPhase.WAITING -> return
    }
    val warning = state.phase == AiKeyPhase.DISCONNECTED || state.problem != null
    Row(
        Modifier.fillMaxWidth().background(Palette.Card, RoundedCornerShape(14.dp)).padding(16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = if (warning) Palette.Gold else Palette.Mint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = if (warning) Palette.Gold else Palette.Text, style = MaterialTheme.typography.titleLarge)
            if (hint != null) Text(hint, color = Palette.TextDim, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun TransferCountdown(deadline: Long) {
    fun remaining() = (deadline - SystemClock.elapsedRealtime() + 999).coerceAtLeast(0) / 1000
    var seconds by remember(deadline) { mutableLongStateOf(remaining()) }
    LaunchedEffect(deadline) {
        while (seconds > 0) {
            delay(1000)
            seconds = remaining()
        }
    }
    Icon(Icons.Outlined.Timer, null, Modifier.size(17.dp), tint = Palette.TextDim)
    val minutes = (seconds / 60).toString().padStart(2, '0')
    val rest = (seconds % 60).toString().padStart(2, '0')
    Text("$minutes:$rest", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim)
}
