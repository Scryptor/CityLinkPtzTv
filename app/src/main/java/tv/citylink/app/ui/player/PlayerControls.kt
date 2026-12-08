package tv.citylink.app.ui.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.detail.formatTime
import tv.citylink.app.ui.theme.Palette

@Composable
fun BoxScope.BufferingSpinner() {
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "a")
    Canvas(Modifier.align(Alignment.Center).size(64.dp).rotate(angle)) {
        drawArc(Palette.Accent, 0f, 270f, false, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun ControlsLayer(state: PlayerUiState, vm: PlayerViewModel, touchLayout: Boolean) {
    val horizontal = if (touchLayout) 20.dp else 56.dp
    Box(Modifier.fillMaxSize()) {
        if (state.controlsVisible) {
            Row(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .padding(start = horizontal, end = horizontal, top = if (touchLayout) 12.dp else 32.dp, bottom = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (touchLayout) HudButton("←", "Выйти из плеера", onTap = vm::onExitTap)
                Column(Modifier.weight(1f)) {
                    Text(state.title, style = MaterialTheme.typography.headlineMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state.subtitle.isNotEmpty()) {
                        Text(state.subtitle, style = MaterialTheme.typography.titleLarge, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (touchLayout && state.isSeries) {
                    HudButton("Разметка", "Разметить заставку или титры", onTap = vm::onMarkTap)
                }
            }
        }

        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                .padding(
                    start = horizontal,
                    end = horizontal,
                    top = if (touchLayout) 36.dp else 60.dp,
                    bottom = if (touchLayout) 16.dp else 36.dp,
                ),
        ) {
            ProgressBar(state, vm, touchLayout)
            if (state.controlsVisible) {
                Spacer(Modifier.height(if (touchLayout) 12.dp else 20.dp))
                if (touchLayout) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.buttons.forEach { b -> ControlButton(b, state, vm) }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        state.buttons.forEach { b -> ControlButton(b, state, vm) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressBar(state: PlayerUiState, vm: PlayerViewModel, touchLayout: Boolean) {
    val dur = state.durationMs.coerceAtLeast(1)
    val shown = state.seekTarget ?: state.positionMs
    val frac = (shown.toFloat() / dur).coerceIn(0f, 1f)
    val playedFrac = (state.positionMs.toFloat() / dur).coerceIn(0f, 1f)
    Column {
        if (state.seekTarget != null) {
            val delta = ((state.seekTarget - state.positionMs) / 1000).toInt()
            Text(
                (if (delta >= 0) "+" else "−") + formatTime(kotlin.math.abs(delta)) + "   →   " + formatTime((state.seekTarget / 1000).toInt()),
                style = MaterialTheme.typography.headlineSmall, color = Color.White,
            )
            Spacer(Modifier.height(10.dp))
        }
        val scrubModifier = if (state.controlsVisible && state.durationMs > 0) Modifier.playerScrub(vm) else Modifier
        Box(Modifier.fillMaxWidth().height(if (touchLayout && state.controlsVisible) 48.dp else 6.dp).then(scrubModifier)) {
            Box(Modifier.align(Alignment.Center).fillMaxWidth().height(6.dp).background(Color(0x55FFFFFF), RoundedCornerShape(3.dp))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(playedFrac).background(Palette.Accent, RoundedCornerShape(3.dp)))
                if (state.seekTarget != null) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Color.White.copy(alpha = 0.6f), RoundedCornerShape(3.dp)))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(formatTime((shown / 1000).toInt()), style = MaterialTheme.typography.titleMedium, color = Color.White)
            Spacer(Modifier.weight(1f))
            Text(formatTime((state.durationMs / 1000).toInt()), style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.7f))
        }
    }
}

/** Полоса ловит касание и перетаскивание, не добавляя фокусируемый элемент в HUD. */
internal fun Modifier.playerScrub(vm: PlayerViewModel): Modifier = pointerInput(vm) {
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        vm.onTouchSeekStart(down.position.x / size.width)
        var commit = false
        try {
            commit = drag(down.id) { change ->
                change.consume()
                vm.onTouchSeekMove(change.position.x / size.width)
            }
        } finally {
            vm.onTouchSeekEnd(commit)
        }
    }
}

@Composable
private fun ControlButton(b: PlayerButton, state: PlayerUiState, vm: PlayerViewModel) {
    val label = when (b) {
        PlayerButton.PLAY_PAUSE -> if (state.playing) "❚❚" else "▶"
        else -> labelFor(b, state)
    }
    val accessibleName = when (b) {
        PlayerButton.PLAY_PAUSE -> if (state.playing) "Пауза" else "Воспроизвести"
        PlayerButton.PREV -> "Предыдущая серия"
        PlayerButton.NEXT -> "Следующая серия"
        else -> label
    }
    HudButton(label, accessibleName, selected = state.focusedButton == b) { vm.onControlTap(b) }
}

@Composable
internal fun HudButton(
    label: String,
    accessibleName: String = label,
    selected: Boolean = false,
    onTap: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .background(if (selected) Color.White else Color(0x33FFFFFF), shape)
            .then(if (selected) Modifier else Modifier.border(1.dp, Color(0x44FFFFFF), shape))
            .hudAction(accessibleName, onTap)
            .padding(horizontal = 22.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleLarge, color = if (selected) Color.Black else Color.White)
    }
}

internal fun Modifier.hudAction(label: String, onTap: () -> Unit): Modifier =
    onTouchClick(onClick = onTap).semantics(mergeDescendants = true) {
        role = Role.Button
        contentDescription = label
        onClick { onTap(); true }
    }

/** Подписи кнопок, зависящие от состояния (моно/скорость — Task 11). */
fun labelFor(b: PlayerButton, state: PlayerUiState): String = when (b) {
    PlayerButton.MONO -> if (state.mono) "🔊 Моно ✓" else "🔊 Моно"
    PlayerButton.SPEED -> "${state.speedLabel}×"
    else -> b.label
}

@Composable
fun BoxScope.NextCountdown(seconds: Int, vm: PlayerViewModel, touchLayout: Boolean) {
    Column(
        Modifier.align(Alignment.BottomEnd).padding(end = if (touchLayout) 16.dp else 56.dp, bottom = if (touchLayout) 24.dp else 160.dp)
            .background(Color(0xE61A1A1F), RoundedCornerShape(16.dp))
            .border(2.dp, Palette.Accent, RoundedCornerShape(16.dp))
            .padding(horizontal = 28.dp, vertical = 20.dp),
    ) {
        Text("Следующая серия через $seconds", style = MaterialTheme.typography.headlineSmall, color = Color.White)
        Spacer(Modifier.height(6.dp))
        if (touchLayout) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudButton("Сейчас") { vm.onCountdownTap(startNow = true) }
                HudButton("Отмена") { vm.onCountdownTap(startNow = false) }
            }
        } else {
            Text("Enter — сейчас · Back — отмена", style = MaterialTheme.typography.bodyLarge, color = Palette.TextDim)
        }
    }
}

@Composable
fun BoxScope.ErrorLayer(message: String, vm: PlayerViewModel, touchLayout: Boolean) {
    Column(
        Modifier.align(Alignment.Center).padding(horizontal = if (touchLayout) 12.dp else 0.dp)
            .background(Color(0xE61A1A1F), RoundedCornerShape(16.dp))
            .padding(horizontal = 40.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = MaterialTheme.typography.headlineSmall, color = Color.White)
        Spacer(Modifier.height(10.dp))
        if (touchLayout) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudButton("Повторить") { vm.onKey(PlayerKey.ENTER, repeat = false) }
                HudButton("Выйти") { vm.onKey(PlayerKey.BACK, repeat = false) }
            }
        } else {
            Text("Enter — повторить · Back — выход", style = MaterialTheme.typography.bodyLarge, color = Palette.TextDim)
        }
    }
}
