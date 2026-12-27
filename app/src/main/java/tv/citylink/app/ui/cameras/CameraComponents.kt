package tv.citylink.app.ui.cameras

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.theme.Palette

internal val CameraFocus = Color(0xFF81E58B)

/** Четыре физических пикселя на Full HD независимо от настройки масштаба текста. */
@Composable
internal fun Modifier.cameraFocus(enabled: Boolean, radius: Dp): Modifier {
    if (!enabled) return this
    val px = (LocalView.current.resources.displayMetrics.widthPixels / 480f).coerceAtLeast(2f)
    return drawBehind {
        val offset = px / 2 + 1f
        drawRoundRect(
            CameraFocus, topLeft = Offset(-offset, -offset),
            size = Size(size.width + offset * 2, size.height + offset * 2),
            cornerRadius = CornerRadius(radius.toPx() + offset), style = Stroke(width = px),
        )
    }
}

@Composable
internal fun CameraCard(
    tile: CameraTile,
    focused: Boolean,
    onOpen: () -> Unit,
    onStar: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    inStrip: Boolean = false,
    hasSound: Boolean = false,
    offline: Boolean = false,
) {
    val context = LocalContext.current
    val radius = if (compact) 9.dp else 12.dp
    val cover = tile.camera.cover
    Column(
        modifier.onTouchClick(onOpen, onStar).semantics(mergeDescendants = true) {
            selected = focused
            onClick("Открыть") { onOpen(); true }
            onLongClick(if (tile.favorite) "Из избранного" else "В избранное") { onStar(); true }
        },
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).cameraFocus(focused, radius)
                .clip(RoundedCornerShape(radius)).background(Palette.Surface),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(
                    if (offline) Icons.Filled.VideocamOff else Icons.Filled.Videocam,
                    contentDescription = null, modifier = Modifier.size(if (compact) 22.dp else 32.dp), tint = Palette.TextDim,
                )
                Text(if (offline) "Нет эфира" else "Нет снимка", fontSize = if (compact) 13.sp else 16.sp, color = Palette.TextDim)
            }
            if (!offline && !cover.isNullOrBlank()) {
                val model = remember(context, cover) {
                    ImageRequest.Builder(context).data(cover)
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .memoryCachePolicy(CachePolicy.DISABLED).build()
                }
                AsyncImage(model, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (tile.favorite) {
                Icon(
                    Icons.Filled.Star, "В избранном", tint = Palette.Gold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.72f), CircleShape)
                        .padding(6.dp).size(if (compact) 15.dp else 19.dp),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(
                tile.number.toString().padStart(2, '0'), fontSize = if (compact) 13.sp else 16.sp,
                color = if (focused) CameraFocus else Palette.TextDim,
            )
            Text(
                tile.camera.title, fontSize = if (compact) 15.sp else 19.sp,
                lineHeight = if (compact) 17.sp else 22.sp, fontWeight = FontWeight.SemiBold,
                color = if (focused) Color.White else Palette.Text, maxLines = if (inStrip || focused) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).then(if (focused) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier),
            )
            if (hasSound) Icon(Icons.AutoMirrored.Filled.VolumeUp, "Есть звук", Modifier.size(17.dp), tint = Palette.TextDim)
        }
    }
}

@Composable
internal fun CameraPill(
    text: String,
    focused: Boolean?,
    onSelect: () -> Unit,
    active: Boolean = false,
    small: Boolean = false,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    // В сетке и ленте один обработчик пульта. В настройках фокусом управляет Compose.
    var localFocus by remember { mutableStateOf(false) }
    val highlight = focused ?: localFocus
    val bg = if (active) Palette.AccentDim else Palette.Card
    val shape = RoundedCornerShape(28.dp)
    val label: @Composable () -> Unit = {
        Text(
            text, color = if (active || highlight) Color.White else Palette.Text, maxLines = 1,
            fontWeight = FontWeight.Medium, fontSize = if (small) 14.sp else 17.sp,
            modifier = Modifier.padding(horizontal = if (small) 12.dp else 18.dp, vertical = if (small) 7.dp else 10.dp),
        )
    }
    val frame = modifier.cameraFocus(highlight, 28.dp)
    if (focused == null) {
        Surface(
            onClick = onSelect, enabled = enabled,
            modifier = frame.onFocusChanged { localFocus = it.isFocused }
                .then(if (enabled) Modifier.onTouchClick(onSelect) else Modifier),
            shape = ClickableSurfaceDefaults.shape(shape),
            colors = ClickableSurfaceDefaults.colors(containerColor = bg, focusedContainerColor = bg),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        ) { label() }
    } else {
        Box(
            frame.background(bg, shape).onTouchClick(onSelect)
                .semantics { selected = focused; onClick { onSelect(); true } },
        ) { label() }
    }
}

@Composable
internal fun CameraHint(button: String, text: String, overVideo: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            button, color = Palette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.border(1.dp, Palette.TextDim.copy(alpha = .7f), RoundedCornerShape(5.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Text(text, color = if (overVideo) Color.White else Palette.TextDim, fontSize = 15.sp)
    }
}
