package tv.citylink.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.phone.PhoneIcon
import tv.citylink.app.ui.theme.Palette

/** Один маршрут для кнопки карточки и явного «Смотреть» из списка или подсказки следующей части. */
@Composable
internal fun WithFilmVersionPicker(
    state: DetailUiState,
    onStart: (EpisodeDto) -> Unit,
    content: @Composable (play: (EpisodeDto) -> Unit, changeVersion: (() -> Unit)?) -> Unit,
) {
    val versions = state.filmVersions
    var choosing by rememberSaveable(state.content?.id, versions.map { it.id }) { mutableStateOf(false) }
    val open = { choosing = true }
    content({ episode -> if (state.askForVersion) open() else onStart(episode) },
        if (state.canChangeVersion) open else null)
    if (choosing && versions.size > 1) {
        FilmVersionDialog(state, close = { choosing = false }) { episode ->
            choosing = false
            onStart(episode)
        }
    }
}

@Composable
private fun FilmVersionDialog(state: DetailUiState, close: () -> Unit, play: (EpisodeDto) -> Unit) {
    val card = state.content ?: return
    val phone = LocalPhone.current
    val versions = state.filmVersions
    val start = versions.indexOfFirst { it.id == state.playTarget?.id }.coerceAtLeast(0)
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(if (phone) 12.dp else 28.dp).widthIn(max = 570.dp).fillMaxWidth()
                .background(Palette.Surface, RoundedCornerShape(22.dp)).padding(if (phone) 16.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Выберите версию", fontSize = if (phone) 20.sp else 26.sp,
                        fontWeight = FontWeight.Bold, color = Palette.Text)
                    Text(card.title, fontSize = if (phone) 14.sp else 16.sp,
                        color = Palette.TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (state.filmResumeSec > 0) Text("Продолжить с ${formatTime(state.filmResumeSec)}",
                        color = Palette.Mint, fontSize = if (phone) 14.sp else 16.sp, fontWeight = FontWeight.SemiBold)
                }
                if (phone) PhoneIcon(Icons.Rounded.Close, "Закрыть", onClick = close)
            }
            val scroll = rememberLazyListState(initialFirstVisibleItemIndex = start)
            LazyColumn(Modifier.weight(1f, fill = false), state = scroll, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                itemsIndexed(versions, key = { _, version -> version.id }) { i, version ->
                    VersionRow(
                        version, i + 1, phone, selected = i == start && state.filmResumeSec > 0,
                        tooShort = i != start && version.durationSec in 1..state.filmResumeSec,
                        modifier = if (i == start) Modifier.focusRequester(focus) else Modifier,
                    ) { play(version) }
                }
            }
            if (!phone) LaunchedEffect(Unit) { focus.requestFocusWhenReady() }
        }
    }
}

@Composable
private fun VersionRow(
    file: EpisodeDto, number: Int, phone: Boolean, selected: Boolean, tooShort: Boolean,
    modifier: Modifier, onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val tint = if (focused) Palette.Bg else Palette.Text
    val meta = listOf(file.translation, file.fileSize).filter { it.isNotBlank() }.joinToString(" · ")
        .ifBlank { file.sourceTitle.ifBlank { file.title } }
    Row(
        modifier.fillMaxWidth().clip(shape).onFocusChanged { focused = it.isFocused }
            .background(if (focused) Palette.Mint else if (selected) Palette.Mint.copy(.11f) else Palette.Card)
            .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 68.dp).padding(horizontal = if (phone) 12.dp else 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.PlayCircle, null, Modifier.size(if (phone) 24.dp else 28.dp),
            tint = if (focused) Palette.Bg else Palette.Mint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Версия $number", fontSize = if (phone) 16.sp else 19.sp, fontWeight = FontWeight.Bold, color = tint)
                if (file.quality.isNotBlank()) {
                    Text(file.quality, Modifier.background(tint.copy(.12f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp), fontSize = if (phone) 12.sp else 14.sp,
                        fontWeight = FontWeight.SemiBold, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (meta.isNotBlank()) Text(meta, color = if (focused) Palette.Bg else Palette.Text.copy(.78f),
                fontSize = if (phone) 14.sp else 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (tooShort || file.watched) Text(if (tooShort) "Эта версия короче, начнётся сначала" else "Просмотрено",
                color = if (focused) Palette.Bg else Palette.Mint, fontSize = if (phone) 13.sp else 15.sp)
        }
        if (selected) Icon(Icons.Rounded.Check, "Последняя выбранная версия", tint = if (focused) Palette.Bg else Palette.Mint)
    }
}
