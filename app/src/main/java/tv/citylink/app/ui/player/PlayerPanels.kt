package tv.citylink.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.domain.episodeLabel
import tv.citylink.app.domain.episodeName
import tv.citylink.app.ui.detail.formatTime
import tv.citylink.app.ui.theme.Palette

/** Кнопка пропуска заставки/титров (режим «Кнопка»): Enter при скрытых контролах. */
@Composable
fun BoxScope.SkipPill(label: String, onTap: () -> Unit, touchLayout: Boolean) {
    Row(
        Modifier.align(Alignment.BottomEnd).padding(end = if (touchLayout) 20.dp else 56.dp, bottom = if (touchLayout) 24.dp else 120.dp)
            .background(Color.White, RoundedCornerShape(28.dp))
            .hudAction(label, onTap)
            .padding(horizontal = 26.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (touchLayout) label else "$label  ⏎", style = MaterialTheme.typography.titleLarge, color = Color.Black)
    }
}

@Composable
fun BoxScope.EpisodesPanel(p: PanelUi, vm: PlayerViewModel, touchLayout: Boolean) {
    val season = p.seasons.getOrNull(p.seasonIndex)
    val listState = rememberLazyListState()
    LaunchedEffect(p.seasonIndex, p.episodeIndex) {
        listState.animateScrollToItem((p.episodeIndex - 3).coerceAtLeast(0))
        // Длинные названия занимают две строки. На невысоком экране четвёртая
        // карточка может оказаться за краем, хотя пульт уже выбрал её.
        val layout = listState.layoutInfo
        val selected = layout.visibleItemsInfo.find { it.index == p.episodeIndex }
        if (selected == null || selected.offset + selected.size > layout.viewportEndOffset) {
            listState.scrollToItem(p.episodeIndex)
        }
    }
    Column(
        Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(520.dp)
            .background(Brush.horizontalGradient(listOf(Color(0xCC000000), Color(0xF20F0F12))))
            .padding(horizontal = if (touchLayout) 16.dp else 32.dp, vertical = if (touchLayout) 16.dp else 36.dp),
    ) {
        val title = season?.title?.ifEmpty { null } ?: "Сезон ${season?.seasonNum ?: 1}"
        val hasPrevious = p.seasonIndex > 0
        val hasNext = p.seasonIndex < p.seasons.lastIndex
        if (touchLayout) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (hasPrevious) HudButton("‹", "Предыдущий сезон") { vm.onKey(PlayerKey.LEFT, repeat = false) }
                Text(
                    title, style = MaterialTheme.typography.headlineSmall, color = Color.White,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (hasNext) HudButton("›", "Следующий сезон") { vm.onKey(PlayerKey.RIGHT, repeat = false) }
                HudButton("×", "Закрыть список серий") { vm.onKey(PlayerKey.BACK, repeat = false) }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p.seasons.size > 1) {
                    val tap = if (hasPrevious) Modifier.hudAction("Предыдущий сезон") { vm.onKey(PlayerKey.LEFT, repeat = false) } else Modifier
                    Text(if (hasPrevious) "◀ " else "   ", color = Palette.TextDim, style = MaterialTheme.typography.titleLarge, modifier = tap)
                }
                Text(title, style = MaterialTheme.typography.headlineSmall, color = Color.White,
                    modifier = Modifier.weight(1f, fill = false), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (hasNext) {
                    Text(
                        " ▶", color = Palette.TextDim, style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.hudAction("Следующий сезон") { vm.onKey(PlayerKey.RIGHT, repeat = false) },
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(season?.episodes.orEmpty(), key = { _, e -> e.id }) { i, e ->
                val focused = i == p.episodeIndex
                val current = e.id == p.currentEpisodeId
                val name = e.episodeName()
                val episodeLabel = e.episodeLabel(i + 1, name = name)
                Row(
                    Modifier.fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .background(if (focused) Color.White else Color(0x22FFFFFF), RoundedCornerShape(10.dp))
                        .then(if (current && !focused) Modifier.border(2.dp, Palette.Accent, RoundedCornerShape(10.dp)) else Modifier)
                        .hudAction(episodeLabel) { vm.onEpisodeTap(e.id) }
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val color = if (focused) Color.Black else Color.White
                    val meta = listOf(e.quality, e.translation).filter { it.isNotBlank() }.joinToString(" · ")
                    if (!touchLayout && name == null && e.seasonNum > 0) {
                        Text(episodeLabel, style = MaterialTheme.typography.titleMedium, color = color,
                            modifier = Modifier.width(120.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(meta, style = MaterialTheme.typography.bodyMedium, color = color.copy(alpha = 0.7f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    } else Column(Modifier.weight(1f)) {
                        Text(episodeLabel, style = MaterialTheme.typography.titleMedium, color = color,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodyMedium,
                            color = color.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (e.watched) Text("✓", color = if (focused) Palette.AccentDim else Palette.Accent, style = MaterialTheme.typography.titleMedium)
                    if (current) Text("  ▶", color = if (focused) Palette.AccentDim else Palette.Accent, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun BoxScope.SkipMarkOverlay(m: MarkUi, state: PlayerUiState, vm: PlayerViewModel, touchLayout: Boolean) {
    val hint = when (m.step) {
        MarkStep.POINT1 -> if (touchLayout) "Найдите начало отрезка" else "Перемотайте к началу отрезка (←/→) и нажмите Enter"
        MarkStep.POINT2 -> if (touchLayout) "Найдите конец отрезка" else "Перемотайте к концу отрезка и нажмите Enter"
        MarkStep.CHOOSE -> "Что это за отрезок?"
    }
    val horizontal = if (touchLayout) 20.dp else 56.dp
    val shown = state.seekTarget?.let { (it / 1000).toInt() } ?: m.positionSec
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF0000000))))
            .padding(
                start = horizontal,
                end = horizontal,
                top = if (touchLayout) 24.dp else 80.dp,
                bottom = if (touchLayout) 16.dp else 40.dp,
            ),
    ) {
        Text("Разметка заставки", style = MaterialTheme.typography.headlineSmall, color = Palette.Accent)
        Spacer(Modifier.height(6.dp))
        Text(hint, style = MaterialTheme.typography.titleLarge, color = Color.White)
        Spacer(Modifier.height(if (touchLayout) 6.dp else 18.dp))
        val dur = m.durationSec.coerceAtLeast(1).toFloat()
        val scrubModifier = if (m.step != MarkStep.CHOOSE && m.durationSec > 0) Modifier.playerScrub(vm) else Modifier
        BoxWithConstraints(Modifier.fillMaxWidth().height(if (touchLayout) 48.dp else 14.dp).then(scrubModifier)) {
            val w = maxWidth
            Box(Modifier.fillMaxWidth().height(6.dp).align(Alignment.Center).background(Color(0x55FFFFFF), RoundedCornerShape(3.dp)))
            if (m.step != MarkStep.POINT1) {
                val a = minOf(m.p1, if (m.step == MarkStep.CHOOSE) m.p2 else shown)
                val b = maxOf(m.p1, if (m.step == MarkStep.CHOOSE) m.p2 else shown)
                Box(
                    Modifier.align(Alignment.CenterStart).offset(x = w * (a / dur)).width(w * ((b - a) / dur))
                        .height(6.dp).background(Palette.Accent),
                )
            }
            Box(Modifier.align(Alignment.CenterStart).offset(x = (w - 4.dp) * (shown / dur).coerceIn(0f, 1f)).width(4.dp).height(14.dp).background(Color.White))
        }
        Spacer(Modifier.height(8.dp))
        Row {
            Text(formatTime(shown), style = MaterialTheme.typography.titleMedium, color = Color.White)
            if (m.step != MarkStep.POINT1) {
                Text("   начало: ${formatTime(m.p1)}", style = MaterialTheme.typography.titleMedium, color = Palette.Accent)
            }
            if (m.step == MarkStep.CHOOSE) {
                Text("   конец: ${formatTime(m.p2)}", style = MaterialTheme.typography.titleMedium, color = Palette.Accent)
            }
            Spacer(Modifier.weight(1f))
            Text(formatTime(m.durationSec), style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.7f))
        }
        if (touchLayout) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (m.step == MarkStep.CHOOSE) {
                    MarkType.entries.forEach { t ->
                        HudButton(t.label, selected = t == m.choice) { vm.onMarkTypeTap(t) }
                    }
                } else {
                    HudButton("−1 с", "Назад на секунду") { vm.onKey(PlayerKey.LEFT, repeat = false) }
                    val playLabel = if (state.playing) "Пауза" else "Воспроизвести"
                    HudButton(if (state.playing) "❚❚" else "▶", playLabel) { vm.onKey(PlayerKey.PLAY_PAUSE, repeat = false) }
                    HudButton("+1 с", "Вперёд на секунду") { vm.onKey(PlayerKey.RIGHT, repeat = false) }
                    HudButton(if (m.step == MarkStep.POINT1) "Задать начало" else "Задать конец") { vm.onKey(PlayerKey.ENTER, repeat = false) }
                }
                HudButton("Назад") { vm.onKey(PlayerKey.BACK, repeat = false) }
            }
        } else if (m.step == MarkStep.CHOOSE) {
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MarkType.entries.forEach { t ->
                    val focused = t == m.choice
                    Text(
                        t.label,
                        style = MaterialTheme.typography.titleLarge,
                        color = if (focused) Color.Black else Color.White,
                        modifier = Modifier.background(if (focused) Color.White else Color(0x33FFFFFF), RoundedCornerShape(24.dp))
                            .hudAction(t.label) { vm.onMarkTypeTap(t) }
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                    )
                }
            }
        }
        if (!touchLayout) {
            Spacer(Modifier.height(10.dp))
            Text("Back — шаг назад / выход", style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim)
        }
    }
}
