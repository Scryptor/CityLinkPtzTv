package tv.citylink.app.ui.cameras

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import tv.citylink.app.player.CameraAudio
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.theme.Palette

@Composable
internal fun CameraStrip(
    state: CameraWatchState,
    soundFocused: Boolean,
    onSound: () -> Unit,
    onSelect: (String) -> Unit,
    onStar: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = state.grid.visible
    val index = items.indexOfFirst { it.id == state.stripId }
    if (index < 0) return
    if (LocalPhone.current) {
        PhoneCameraStrip(state, index, onSelect, onStar, modifier)
        return
    }
    BoxWithConstraints(
        modifier.fillMaxWidth().background(
            Brush.verticalGradient(0f to Color.Transparent, .32f to Palette.Scrim, 1f to Palette.Bg),
        ),
    ) {
        val small = maxWidth < 720.dp
        val count = if (small) 3 else 5
        val start = (index - count / 2).coerceIn(0, (items.size - count).coerceAtLeast(0))
        val margin = if (small) 16.dp else 36.dp
        val gap = if (small) 10.dp else 16.dp
        val width = (maxWidth - margin * 2 - gap * (count - 1)) / count
        Column(
            Modifier.fillMaxWidth().padding(horizontal = margin).padding(top = if (small) 24.dp else 58.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(if (small) 10.dp else 17.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    if (state.grid.favoritesOnly) "Избранные" else "Все камеры",
                    fontSize = if (small) 16.sp else 21.sp, color = Color.White, fontWeight = FontWeight.Bold,
                )
                Text("${index + 1} из ${items.size}", color = Palette.Text, fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                if (state.audio == CameraAudio.Available) {
                    CameraPill(if (state.sound) "Выключить звук" else "Включить звук", soundFocused, onSound, small = true)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                items.drop(start).take(count).forEach { tile ->
                    key(tile.id) {
                        CameraCard(
                            tile, focused = !soundFocused && tile.id == state.stripId,
                            onOpen = { onSelect(tile.id) }, onStar = { onStar(tile.id) },
                            modifier = Modifier.width(width), compact = true, inStrip = true,
                            offline = tile.id in state.grid.offline,
                        )
                    }
                }
            }
            if (!small) Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
            ) {
                CameraHint("← →", "Камеры")
                if (state.audio == CameraAudio.Available) CameraHint(if (soundFocused) "↓" else "↑", if (soundFocused) "К ленте" else "Звук")
                CameraHint("ОК", "Выбрать")
                CameraHint("↩", "Закрыть")
            }
        }
    }
}
