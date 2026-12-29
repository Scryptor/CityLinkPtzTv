package tv.citylink.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.Palette

private val FilmGreen = Color(0xFF69DC58)

@Composable
internal fun FilmExitDialog(
    prompt: FilmExitPrompt,
    onMark: () -> Unit,
    onPlayNext: () -> Unit,
    onLater: () -> Unit,
    onBack: () -> Unit,
) {
    val back = { if (!prompt.busy) onBack() }
    val next = prompt.nextTitle?.takeIf { it.isNotBlank() }
    val play = remember { FocusRequester() }
    val mark = remember { FocusRequester() }
    val later = remember { FocusRequester() }
    val lastChoice = remember(next) { mutableStateOf(if (next == null) mark else play) }
    Dialog(
        onDismissRequest = back,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        LaunchedEffect(prompt.busy, next) {
            if (!prompt.busy) lastChoice.value.requestFocusWhenReady()
        }
        BoxWithConstraints(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            val compact = maxWidth < 760.dp || maxHeight < 420.dp
            val poster = prompt.poster?.takeIf { it.isNotBlank() && maxWidth >= 640.dp }
            val posterWidth = minOf(maxWidth * .28f, if (next == null) 168.dp else 244.dp)
            val padding = if (compact) 16.dp else 26.dp
            val gap = if (compact) 9.dp else 16.dp
            val type = MaterialTheme.typography
            val buttonText = if (compact) type.titleMedium else type.titleLarge
            Row(
                Modifier.widthIn(max = if (poster == null) 630.dp else 856.dp).fillMaxWidth()
                    .background(Palette.Bg, RoundedCornerShape(22.dp)).padding(padding),
                horizontalArrangement = Arrangement.spacedBy(padding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (poster != null) {
                    AsyncImage(
                        model = poster, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.width(posterWidth).aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(12.dp)).background(Palette.Card),
                    )
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    Text(
                        prompt.title, color = FilmGreen, style = type.headlineMedium,
                        fontSize = if (compact) 24.sp else 31.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "Отметить фильм как просмотренный?", color = Palette.Text, style = type.headlineMedium,
                        fontSize = if (compact) 20.sp else 25.sp,
                    )
                    RemainingFilmTime(prompt, compact)
                    when {
                        prompt.busy -> Text("Подождите…", color = Palette.TextDim, style = type.titleMedium)
                        prompt.error != null -> Text(prompt.error, color = Color(0xFFFFA6A6), style = type.titleMedium)
                        prompt.note.isNotBlank() -> Text(
                            prompt.note, color = Palette.Gold, style = type.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (next != null) {
                        FilmExitAction(
                            { lastChoice.value = play; onPlayNext() }, prompt.busy, Modifier.fillMaxWidth().focusRequester(play)
                                .focusProperties { down = mark },
                        ) {
                            Icon(Icons.Filled.PlayArrow, null, Modifier.size(if (compact) 32.dp else 46.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                prompt.nextLabel?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Text(
                                    next, style = if (compact) type.titleLarge else type.headlineSmall,
                                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                                Text("Отметить и смотреть дальше", style = buttonText)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        FilmExitAction({ lastChoice.value = mark; onMark() }, prompt.busy, Modifier.weight(1f).focusRequester(mark)) {
                            Text(
                                if (next == null) "Да, отметить" else "Отметить и выйти",
                                style = buttonText, textAlign = TextAlign.Center,
                            )
                        }
                        FilmExitAction({ lastChoice.value = later; onLater() }, prompt.busy, Modifier.weight(1f).focusRequester(later)) {
                            Text("Досмотрю позже", style = buttonText, textAlign = TextAlign.Center)
                        }
                    }
                    Row(
                        Modifier.onTouchClick(back), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.size(25.dp), tint = Palette.TextDim)
                        Text("Назад — вернуться к фильму", color = Palette.TextDim, style = buttonText)
                    }
                }
            }
        }
    }
}

@Composable
private fun RemainingFilmTime(prompt: FilmExitPrompt, compact: Boolean) {
    val seconds = (prompt.durationMs - prompt.positionMs).coerceAtLeast(0L) / 1000
    val progress = (prompt.positionMs.toFloat() / prompt.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    val shape = RoundedCornerShape(5.dp)
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Schedule, null, Modifier.size(24.dp), tint = Palette.TextDim)
            Text(
                "До конца ${seconds / 60} мин ${seconds % 60} с", color = Palette.TextDim,
                style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            )
        }
        Box(Modifier.fillMaxWidth().height(8.dp).background(Color.White.copy(alpha = .35f), shape)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(FilmGreen, shape))
        }
    }
}

@Composable
private fun FilmExitAction(
    click: () -> Unit,
    busy: Boolean,
    modifier: Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Surface(
        onClick = click, enabled = !busy,
        modifier = modifier.onTouchClick({ if (!busy) click() }),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Palette.CardFocused, contentColor = Palette.Text,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            content = content,
        )
    }
}
