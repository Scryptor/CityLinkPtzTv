package tv.citylink.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import tv.citylink.app.data.ReviewState
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.ui.phone.PhoneButton
import tv.citylink.app.ui.phone.PhoneGreen
import tv.citylink.app.ui.theme.Palette

private data class DetailAction(
    val label: String,
    val icon: ImageVector,
    val click: () -> Unit,
    val active: Boolean = false,
    val count: Int? = null,
    val chooseModel: (() -> Unit)? = null,
    val checked: Boolean? = null,
)

@Composable
internal fun PhoneDetailActions(
    state: DetailUiState,
    onPlay: (EpisodeDto) -> Unit,
    onReset: () -> Unit,
    onStatus: () -> Unit,
    onRate: () -> Unit,
    onList: (() -> Unit)?,
    reviews: ReviewState?,
    onReviews: () -> Unit,
    onAi: (() -> Unit)?,
    chooseAi: () -> Unit,
    onMono: () -> Unit,
    onVersions: (() -> Unit)? = null,
) {
    val card = state.content ?: return
    val status = STATUS_LABELS[card.libraryStatus]?.substringAfter(' ')
    val actions = buildList {
        add(DetailAction(status ?: "В библиотеку",
            if (status == null) Icons.Outlined.BookmarkAdd else Icons.Rounded.Bookmark, onStatus, active = status != null))
        if (onList != null) add(DetailAction("В список", Icons.AutoMirrored.Rounded.PlaylistAdd, onList))
        add(DetailAction(card.libraryRating?.let { "$it / 10" } ?: "Оценить",
            if (card.libraryRating == null) Icons.Rounded.StarOutline else Icons.Rounded.Star, onRate,
            active = card.libraryRating != null))
        if (reviews != null) add(DetailAction("Отзывы", Icons.Rounded.ChatBubbleOutline, onReviews, count = reviews.count))
        if (onAi != null) add(DetailAction("Обзор ИИ", Icons.Rounded.AutoAwesome, onAi, chooseModel = chooseAi))
        add(DetailAction("Моно", Icons.AutoMirrored.Rounded.VolumeUp, onMono, checked = state.mono))
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PlayRow(state, onPlay, onReset)
        if (onVersions != null) PhoneButton("Выбрать версию", Modifier.fillMaxWidth(), Icons.Rounded.VideoLibrary, onClick = onVersions)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Размер выбираем для всей сетки, чтобы смена статуса не меняла высоту ряда.
            val width = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
            val columns = if (width < 286.dp) 1 else 2
            val labelSize = when {
                columns == 1 -> 15.sp
                width < 312.dp -> 13.sp
                width < 344.dp -> 14.sp
                else -> 15.sp
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in actions.chunked(columns)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (action in row) {
                            ActionTile(action, labelSize, Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayRow(state: DetailUiState, onPlay: (EpisodeDto) -> Unit, onReset: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val target = state.playTarget
        if (target != null) {
            Box(Modifier.weight(1f).heightIn(min = 52.dp).fillMaxHeight().clip(shape).background(PhoneGreen)
                .clickable(role = Role.Button) { onPlay(target) }, contentAlignment = Alignment.Center) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(24.dp), tint = Palette.Bg)
                    Text(state.playLabel, color = Palette.Bg, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                        lineHeight = 21.sp, textAlign = TextAlign.Center)
                }
                state.playProgress?.takeIf { it.positionSec > 0 && it.durationSec > 0 }?.let {
                    val fraction = (it.positionSec.toFloat() / it.durationSec).coerceIn(0f, 1f)
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Palette.Bg.copy(.12f))) {
                        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Palette.Bg.copy(.58f)))
                    }
                }
            }
        } else Text("Видео недоступно", Modifier.weight(1f), color = Palette.TextDim)
        if (state.content?.watchProgress != null) {
            Box(Modifier.width(52.dp).heightIn(min = 52.dp).fillMaxHeight().clip(shape).background(Palette.Card)
                .clickable(role = Role.Button, onClick = onReset), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.RestartAlt, "Сбросить прогресс", tint = Palette.Text)
            }
        }
    }
}

@Composable
private fun ActionTile(action: DetailAction, labelSize: TextUnit, modifier: Modifier) {
    val compact = labelSize < 15.sp
    val active = action.active || action.checked == true
    val color = if (active) PhoneGreen else Palette.Text
    val click = if (action.checked != null) {
        Modifier.toggleable(action.checked, role = Role.Switch) { action.click() }
    } else {
        Modifier.then(if (action.active) Modifier.semantics { selected = true } else Modifier)
            .clickable(role = Role.Button, onClick = action.click)
    }
    val inset = if (compact) 8.dp else 13.dp
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(if (active) PhoneGreen.copy(.13f) else Palette.Card)) {
        Row(Modifier.weight(1f).fillMaxHeight().then(click)
            .padding(start = inset, end = if (action.chooseModel != null) 0.dp else inset, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp)) {
            Icon(action.icon, null, Modifier.size(if (compact) 18.dp else 21.dp),
                tint = if (action.chooseModel != null) PhoneGreen else color)
            Text(action.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = color,
                fontSize = labelSize, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (action.count != null) {
                Text(action.count.toString(), Modifier.background(Palette.Text.copy(.14f), CircleShape)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                    fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = Palette.Text)
            }
            if (action.checked != null) MonoSwitch(action.checked)
        }
        // Отдельная кнопка выбора модели не запускает сам обзор.
        if (action.chooseModel != null) {
            Box(Modifier.width(48.dp).fillMaxHeight().clickable(role = Role.Button, onClick = action.chooseModel),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.ExpandMore, "Выбрать модель для обзора", tint = Palette.Text)
            }
        }
    }
}

@Composable
internal fun MonoSwitch(enabled: Boolean) {
    Box(Modifier.size(32.dp, 18.dp).background(if (enabled) PhoneGreen else Palette.TextDim.copy(.46f), CircleShape)
        .padding(2.dp), contentAlignment = if (enabled) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.size(14.dp).background(if (enabled) Palette.Bg else Palette.Text, CircleShape))
    }
}
