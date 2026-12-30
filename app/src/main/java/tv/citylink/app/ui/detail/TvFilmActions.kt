package tv.citylink.app.ui.detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.*
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.Palette

/** Одинаковая ширина колонок оставляет предсказуемый путь для стрелок пульта. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvFilmActions(
    state: DetailUiState,
    playFocus: FocusRequester,
    reviewsFocus: FocusRequester,
    aiFocus: FocusRequester,
    onPlay: () -> Unit,
    onStatus: () -> Unit,
    onList: (() -> Unit)?,
    onRating: (Int) -> Unit,
    reviewCount: Int?,
    onReviews: (() -> Unit)?,
    onAi: (() -> Unit)?,
    chooseAi: () -> Unit,
    onMono: () -> Unit,
    onRefresh: () -> Unit,
) {
    val card = state.content ?: return
    var rating by remember(card.id) { mutableStateOf(false) }
    val status = STATUS_LABELS[card.libraryStatus]?.substringAfter(' ')
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = if (width < 530.dp) 2 else 4
        val compact = width / columns < 168.dp
        FlowRow(
            Modifier.fillMaxWidth(), maxItemsInEachRow = columns,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val tile = Modifier.weight(1f).height(if (compact) 54.dp else 58.dp)
            if (state.playTarget != null) {
                val label = if (state.filmResumeSec > 0 && (state.playProgress?.durationSec ?: 0) > 0) "Продолжить" else state.playLabel
                FilmButton(label, Icons.Rounded.PlayArrow, onPlay, tile.focusRequester(playFocus),
                    compact, primary = true)
            }
            FilmButton(status ?: "В библиотеку",
                if (status == null) Icons.Outlined.BookmarkAdd else Icons.Rounded.Bookmark, onStatus,
                if (state.playTarget == null) tile.focusRequester(playFocus) else tile, compact, active = status != null)
            if (onList != null) FilmButton("В список", Icons.AutoMirrored.Rounded.PlaylistAdd, onList, tile, compact)
            FilmButton(card.libraryRating?.let { "$it / 10" } ?: "Оценить",
                if (card.libraryRating == null) Icons.Rounded.StarOutline else Icons.Rounded.Star,
                { rating = true }, tile, compact, active = card.libraryRating != null)
            if (onReviews != null) FilmButton("Отзывы", Icons.Rounded.ChatBubbleOutline, onReviews,
                tile.focusRequester(reviewsFocus), compact, count = reviewCount)
            if (onAi != null) FilmButton("Обзор ИИ", Icons.Rounded.AutoAwesome, onAi, tile.focusRequester(aiFocus),
                compact, onHold = chooseAi)
            FilmButton("Моно", Icons.AutoMirrored.Rounded.VolumeUp, onMono, tile, compact, checked = state.mono)
            FilmButton("Обновить", Icons.Rounded.Refresh, onRefresh, tile, compact)
        }
    }
    if (rating) TvRatingDialog(card.libraryRating, { rating = false }) {
        rating = false
        onRating(it)
    }
}

@Composable
private fun FilmButton(
    label: String, icon: ImageVector?, click: () -> Unit, modifier: Modifier,
    compact: Boolean = false, primary: Boolean = false, active: Boolean = false,
    count: Int? = null, checked: Boolean? = null, onHold: (() -> Unit)? = null,
) {
    val highlighted = active || checked == true
    val fill = when {
        primary -> Palette.Mint
        highlighted -> Palette.Mint.copy(.16f)
        else -> Palette.Card.copy(.92f)
    }
    val ink = when {
        primary -> Palette.Bg
        highlighted -> Palette.Mint
        else -> Palette.Text
    }
    Surface(
        onClick = click, onLongClick = onHold,
        modifier = modifier.onTouchClick(click, onHold).then(if (checked != null) Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        } else Modifier),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(11.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = fill, contentColor = ink,
            focusedContainerColor = if (primary) Palette.Mint else Color.White, focusedContentColor = Palette.Bg,
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White))),
    ) {
        val tint = LocalContentColor.current
        Row(Modifier.fillMaxSize().padding(horizontal = if (compact) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp, Alignment.CenterHorizontally)) {
            if (icon != null) Icon(icon, null, Modifier.size(if (compact && !primary) 20.dp else 24.dp),
                tint = if (onHold != null && tint == Palette.Text) Palette.Mint else tint)
            Text(label, Modifier.weight(1f, fill = false),
                fontWeight = if (primary) FontWeight.Bold else FontWeight.SemiBold,
                fontSize = if (compact) 15.sp else 17.sp, lineHeight = 19.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            if (count != null) Text(count.toString(), Modifier.background(tint.copy(.14f), CircleShape)
                .padding(horizontal = 7.dp, vertical = 2.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (checked != null) MonoSwitch(checked)
            if (onHold != null) Icon(Icons.Rounded.ExpandMore, "Удерживайте ОК для выбора модели", Modifier.size(19.dp))
        }
    }
}

@Composable
private fun TvRatingDialog(selected: Int?, dismiss: () -> Unit, choose: (Int) -> Unit) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = dismiss) {
        Column(Modifier.width(380.dp).background(Palette.Surface, RoundedCornerShape(18.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Моя оценка", color = Palette.Text, style = MaterialTheme.typography.headlineSmall)
            for (row in (1..10).chunked(5)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (value in row) {
                        val focus = if (value == (selected ?: 1)) Modifier.focusRequester(first) else Modifier
                        FilmButton(value.toString(), null, { choose(value) },
                            Modifier.weight(1f).height(46.dp).then(focus), active = value == selected)
                    }
                }
            }
            if (selected != null) FilmButton("Снять оценку", Icons.Rounded.StarOutline, { choose(selected) },
                Modifier.fillMaxWidth().height(46.dp))
        }
        LaunchedEffect(Unit) { first.requestFocusWhenReady() }
    }
}

@Composable
internal fun TvFilmProgress(state: DetailUiState, onVersions: (() -> Unit)?, onReset: () -> Unit) {
    val progress = state.playProgress
    val hasProgress = state.content?.watchProgress != null
    if (!hasProgress && onVersions == null && progress == null) return
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val file = state.playTarget
            val index = state.filmVersions.indexOfFirst { it.id == file?.id }
            if (index >= 0 && file != null) {
                val label = listOfNotNull(if (state.filmVersions.size > 1) "Версия ${index + 1}" else null,
                    file.quality, file.translation).filter { it.isNotBlank() }.joinToString(" · ")
                if (label.isNotEmpty()) Text(label, color = Palette.Text, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (progress != null && progress.durationSec > 0 && progress.positionSec > 0) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val fraction = (progress.positionSec.toFloat() / progress.durationSec).coerceIn(0f, 1f)
                    Box(Modifier.weight(1f).height(4.dp).background(Palette.CardFocused, CircleShape)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Palette.Mint, CircleShape))
                    }
                    Text("${formatTime(progress.positionSec)} / ${formatTime(progress.durationSec)}",
                        color = Palette.TextDim, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (onVersions != null) FilmButton("Выбрать версию", Icons.Rounded.VideoLibrary, onVersions,
            Modifier.width(194.dp).height(48.dp), compact = true)
        if (hasProgress) FilmButton("Сбросить", Icons.Rounded.RestartAlt, onReset,
            Modifier.width(135.dp).height(48.dp), compact = true)
    }
}
