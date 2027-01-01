package tv.citylink.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.tv.material3.*
import kotlinx.coroutines.launch
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.components.SkeletonBox
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.settings.AiKeySetup
import tv.citylink.app.ui.settings.AiModelPicker
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.theme.Palette
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.phone.PhoneButton

@Composable
internal fun AiButton(onClick: () -> Unit, modifier: Modifier = Modifier, onChoose: (() -> Unit)? = null) {
    Button(
        onClick = onClick,
        onLongClick = onChoose,
        modifier = modifier.onTouchClick(onClick, onChoose),
        colors = ButtonDefaults.colors(
            containerColor = Color(0xFF27352E), contentColor = Color(0xFFA0E6B1),
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        scale = ButtonDefaults.scale(focusedScale = 1.06f),
    ) {
        Icon(Icons.Default.AutoAwesome, null, Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text("AI", style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun AiReviewsDialog(
    content: ContentDto, ai: AiReviews, initial: AiModel = AiModel.ULTRA, onDismiss: () -> Unit,
) {
    var model by remember { mutableStateOf(initial) }
    var choosing by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf(AiStage.SEARCHING) }
    var summary by remember { mutableStateOf<AiSummary?>(null) }
    var error by remember { mutableStateOf<AiReviewError?>(null) }
    var editing by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val close = remember { FocusRequester() }
    val retry = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val loading = summary == null && error == null
    val exit = { if (editing && (summary != null || error?.needsKey == false)) editing = false else onDismiss() }

    LaunchedEffect(content.id, model, attempt) {
        summary = null
        error = null
        stage = AiStage.SEARCHING
        scroll.scrollTo(0)
        try {
            summary = ai.summary(content, refresh = attempt > 0, model = model) { stage = it }
        } catch (failure: AiReviewError) {
            error = failure
            editing = failure.needsKey
        }
    }

    Dialog(
        onDismissRequest = exit,
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            securePolicy = if (editing) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit,
        ),
    ) {
        val phone = LocalPhone.current
        BoxWithConstraints(Modifier.fillMaxSize().then(if (phone) Modifier.safeDrawingPadding() else Modifier)) {
            val compact = maxHeight < 630.dp || maxWidth < 1000.dp
            val width = if (maxWidth < 820.dp) maxWidth else (maxWidth * .69f).coerceIn(620.dp, 900.dp)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .10f))
                .pointerInput(editing) { detectTapGestures { exit() } })
            Column(Modifier.align(Alignment.CenterEnd).width(width).fillMaxHeight()
                .background(Palette.Surface)
                .padding(horizontal = if (phone) 16.dp else if (compact) 26.dp else 42.dp,
                    vertical = if (compact) 20.dp else 32.dp)
                .onPreviewKeyEvent { event ->
                    if (editing || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionDown, Key.DirectionUp -> {
                            if (scroll.maxValue == 0) return@onPreviewKeyEvent false
                            val dy = (if (event.key == Key.DirectionDown) 1 else -1) * scroll.viewportSize * .66f
                            scope.launch { scroll.scrollBy(dy) }
                            true
                        }
                        else -> false
                    }
                }) {
                if (phone) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (editing) model.provider.title else "Обзор ИИ", Modifier.weight(1f),
                            color = Palette.Text, style = MaterialTheme.typography.titleLarge)
                        if (!editing && !loading) {
                            HeaderButton(Icons.Default.Key, "Ключ ${model.provider.title}") { editing = true }
                            HeaderButton(Icons.Default.Refresh, if (error != null) "Повторить" else "Обновить обзор",
                                Modifier.focusRequester(retry)) { attempt++ }
                        }
                        HeaderButton(Icons.Default.Close, "Закрыть AI", Modifier.focusRequester(close), exit)
                    }
                    if (!loading && (!editing || error?.needsKey == true)) {
                        PhoneButton(model.title + " ▾", Modifier.fillMaxWidth()) { choosing = true }
                    }
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Default.AutoAwesome, null, tint = Color(0xFFA0E6B1), modifier = Modifier.size(24.dp))
                    Text(if (editing) "GigaChat" else "Стоит ли смотреть?", Modifier.weight(1f),
                        color = Palette.Text, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!loading && (!editing || error?.needsKey == true)) {
                        ActionButton(model.title + " ▾", { choosing = true })
                    }
                    if (!editing && !loading) {
                        HeaderButton(Icons.Default.Key, "Ключ GigaChat") { editing = true }
                        HeaderButton(Icons.Default.Refresh, if (error != null) "Повторить" else "Обновить обзор",
                            Modifier.focusRequester(retry)) { attempt++ }
                    }
                    HeaderButton(Icons.Default.Close, "Закрыть AI", Modifier.focusRequester(close), exit)
                }
                LaunchedEffect(editing, model, error, attempt) {
                    if (!editing) (if (error != null) retry else close).requestFocusWhenReady()
                }
                Spacer(Modifier.height(if (compact) 14.dp else 22.dp))
                if (editing) {
                    AiKeySetup(ai, model, replacing = error?.needsKey != true, choosing = choosing,
                        message = error?.explanation?.takeIf { error?.needsKey == true }, onRemove = onDismiss,
                        onSaved = { editing = false; attempt++ })
                } else {
                    val title = content.title + if (content.year > 0) " · ${content.year}" else ""
                    Text(title, color = Palette.TextDim, style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(if (compact) 14.dp else 22.dp))
                    val data = summary
                    val failure = error
                    when {
                        data != null -> {
                            val style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = if (compact) 20.sp else 23.sp,
                                lineHeight = if (compact) 26.sp else 33.sp,
                            )
                            Column(Modifier.weight(1f).verticalScroll(scroll),
                                verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 20.dp)) {
                                data.paragraphs.forEachIndexed { i, paragraph ->
                                    val advice = i == data.paragraphs.lastIndex
                                    Text(paragraph, color = if (advice) Color(0xFFB5E9C2) else Palette.Text, style = style)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(model.label + (data.tokens?.let { "  ·  $it ток." } ?: "") + "  ·  ${data.opinions} ${opinionLabel(data.opinions)}  ·  ${data.sources.joinToString(", ")}",
                                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim)
                                if (!phone && (scroll.canScrollForward || scroll.canScrollBackward)) {
                                    Text(if (scroll.canScrollForward) "↓ Дальше" else "↑ Выше",
                                        Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium,
                                        color = Color(0xFFA0E6B1))
                                }
                            }
                        }
                        failure != null -> Text(failure.explanation, color = Palette.Text, style = MaterialTheme.typography.titleLarge)
                        else -> {
                            val status = when (stage) {
                                AiStage.SEARCHING -> "Ищем отзывы в интернете…"
                                AiStage.WRITING -> "Сопоставляем мнения…"
                                AiStage.RETRYING -> "Готовим обзор по другим отзывам…"
                            }
                            Text(status, color = Palette.Text, style = MaterialTheme.typography.titleLarge)
                            Text(model.label, color = Palette.TextDim, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(22.dp))
                            for (portion in listOf(.98f, .93f, .72f)) {
                                SkeletonBox(Modifier.fillMaxWidth(portion).height(16.dp))
                                Spacer(Modifier.height(10.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    if (choosing) AiModelPicker(ai, model, "Модель для обзора", onDismiss = { choosing = false }) {
        choosing = false
        if (model != it) {
            summary = null
            error = null
            editing = false
            attempt = 0
            model = it
        }
    }
}

private fun opinionLabel(n: Int) = if (n in 2..4) "мнения" else "мнений"
