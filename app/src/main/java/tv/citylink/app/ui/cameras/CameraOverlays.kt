package tv.citylink.app.ui.cameras

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import tv.citylink.app.player.CameraAudio
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.phone.PhoneButton
import tv.citylink.app.ui.theme.Palette

@Composable
private fun OverlayIcon(icon: ImageVector, label: String, onTap: () -> Unit, tint: Color = Color.White) {
    Icon(
        icon, label,
        Modifier.background(Color.Black.copy(alpha = .65f), CircleShape).onTouchClick(onTap).padding(if (LocalPhone.current) 13.dp else 11.dp).size(22.dp),
        tint = tint,
    )
}

@Composable
internal fun CameraHeader(
    state: CameraWatchState,
    onBack: () -> Unit,
    onSound: () -> Unit,
    onStar: (String) -> Unit,
) {
    val tile = state.playing ?: return
    val hasAudio = state.audio == CameraAudio.Available
    val audio = when (state.audio) {
        CameraAudio.Checking -> null
        CameraAudio.None -> "Нет аудиодорожки"
        CameraAudio.Unsupported -> "Формат звука не поддерживается"
        CameraAudio.Available -> if (state.sound) "Звук включён" else "Звук выключен"
    }
    val status = when (state.phase) {
        CameraPhase.Live -> "Прямой эфир"
        CameraPhase.Connecting -> "Подключаемся…"
        else -> "Нет эфира"
    }
    Row(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Palette.Scrim, Color.Transparent)))
            .padding(start = 36.dp, end = 36.dp, top = 30.dp, bottom = 54.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        OverlayIcon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", onBack)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tile.number.toString().padStart(2, '0'), fontSize = 21.sp, color = Palette.Text)
                Text(
                    tile.camera.title, Modifier.basicMarquee(), fontSize = 26.sp, color = Color.White,
                    maxLines = 1, fontWeight = FontWeight.Bold,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.phase == CameraPhase.Live) Box(Modifier.size(8.dp).background(CameraFocus, CircleShape))
                Text(status, color = Color.White, fontSize = 16.sp)
                if (audio != null) {
                    Icon(if (hasAudio && state.sound) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        null, Modifier.padding(start = 8.dp).size(16.dp), tint = Color.White)
                    Text(audio, color = Color.White, fontSize = 16.sp)
                }
            }
        }
        if (hasAudio && state.stripId == null) {
            OverlayIcon(if (state.sound) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                if (state.sound) "Выключить звук" else "Включить звук", onSound)
        }
        OverlayIcon(
            if (tile.favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
            if (tile.favorite) "Из избранного" else "В избранное", { onStar(tile.id) },
            tint = if (tile.favorite) Palette.Gold else Color.White,
        )
    }
}

@Composable
internal fun CameraFooter(
    state: CameraWatchState,
    onStep: (Int) -> Unit,
    onList: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = state.grid.visible
    val index = items.indexOfFirst { it.id == state.playingId }
    if (index < 0) return
    BoxWithConstraints(
        modifier.fillMaxWidth().background(
            Brush.verticalGradient(0f to Color.Transparent, .5f to Color.Black.copy(alpha = .64f), 1f to Palette.Scrim),
        )
            .padding(start = 36.dp, end = 36.dp, top = 54.dp, bottom = 26.dp),
    ) {
        val phone = LocalPhone.current
        val wide = !phone && maxWidth > 680.dp
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (wide) CameraHint("↑ ↓", "Переключить", overVideo = true)
            if (phone) PhoneButton("Список камер", onClick = onList)
            else Box(Modifier.onTouchClick(onList)) { CameraHint("ОК", "Список камер", overVideo = true) }
            if (wide) CameraHint("↩", "К сетке", overVideo = true)
            Spacer(Modifier.weight(1f))
            OverlayIcon(Icons.Filled.ChevronLeft, "Предыдущая камера", { onStep(-1) })
            Text("${index + 1} из ${items.size}", color = Color.White, fontSize = 16.sp)
            OverlayIcon(Icons.Filled.ChevronRight, "Следующая камера", { onStep(1) })
        }
    }
}

internal enum class WatchAction(val label: String) {
    Retry("Повторить"), List("Список камер"), Exit("К сетке")
}

@Composable
internal fun CameraError(phase: CameraPhase, actions: List<WatchAction>, index: Int, onAction: (WatchAction) -> Unit) {
    val (title, description) = when (phase) {
        CameraPhase.Denied -> "Нет доступа" to "Эта камера недоступна с текущего подключения."
        CameraPhase.Offline -> "Нет подключения к сети" to "Проверьте соединение и попробуйте ещё раз."
        CameraPhase.Missing -> "Камера недоступна" to "Список камер изменился. Выберите другую камеру."
        CameraPhase.Failed -> "Не удалось загрузить камеры" to "Проверьте соединение и повторите попытку."
        else -> "Нет прямого эфира" to "Камера не присылает новые кадры. Попробуйте ещё раз или выберите другую камеру."
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .65f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(560.dp).background(Palette.Surface, RoundedCornerShape(18.dp)).padding(30.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Text(title, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Palette.Text)
            Text(description, fontSize = 17.sp, lineHeight = 24.sp, color = Palette.TextDim)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                actions.forEachIndexed { i, action -> CameraPill(action.label, index == i, { onAction(action) }) }
            }
        }
    }
}
