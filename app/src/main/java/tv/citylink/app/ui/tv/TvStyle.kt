package tv.citylink.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tv.citylink.app.tv.TvChannel
import tv.citylink.app.ui.components.onTouchClick
import java.io.IOException

internal object TvColors {
    val Background = Color(0xFF071316)
    val Card = Color(0xFF122226)
    val Outline = Color(0xFF2A4545)
    val Text = Color(0xFFF3F8F7)
    val Muted = Color(0xFFB5C8CA)
    val Green = Color(0xFF54E867)
    val Active = Color(0xFF17552D)
    val Focus = Color(0xFFD5EFEF)
    val FocusInk = Color(0xFF0D2425)
}

internal fun Modifier.tvBackdrop(): Modifier = drawWithCache {
    val horizon = Brush.linearGradient(
        listOf(TvColors.Background, Color(0xFF0C2620), TvColors.Background),
        start = Offset(0f, size.height * 0.85f),
        end = Offset(size.width, size.height * 0.12f),
    )
    val ribbon = Path().apply {
        moveTo(size.width * 0.26f, 0f)
        lineTo(size.width * 0.39f, 0f)
        cubicTo(size.width * 0.3f, size.height * 0.085f, size.width * 0.13f, size.height * 0.11f, 0f, size.height * 0.23f)
        lineTo(0f, size.height * 0.17f)
        close()
    }
    val light = Brush.radialGradient(
        listOf(Color(0xFF174830), Color.Transparent),
        center = Offset(size.width * 0.84f, 0f),
        radius = size.width.coerceAtLeast(1f) * 0.42f,
    )
    onDrawBehind {
        drawRect(horizon)
        drawRect(light)
        drawPath(ribbon, Color(0x164AD561))
    }
}

@Composable
internal fun TvOption(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    highlighted: Boolean = false,
    onTap: (() -> Unit)? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val text = if (highlighted) TvColors.FocusInk else TvColors.Text
    val frame = Border(BorderStroke(1.dp, if (selected || highlighted) TvColors.Green else TvColors.Outline), shape = shape)
    val focusFrame = Border(BorderStroke(2.dp, TvColors.Green), shape = shape)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().onTouchClick(onTap ?: onClick),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        border = ClickableSurfaceDefaults.border(border = frame, focusedBorder = focusFrame),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (highlighted) TvColors.Focus else TvColors.Card,
            contentColor = text,
            focusedContainerColor = TvColors.Focus,
            focusedContentColor = TvColors.FocusInk,
        ),
    ) {
        val gradient = when {
            LocalContentColor.current == TvColors.FocusInk -> listOf(Color(0xFFF0F9F8), TvColors.Focus)
            selected -> listOf(Color(0xFF247B40), TvColors.Active)
            else -> listOf(Color(0xFF172B2E), TvColors.Card)
        }
        Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(gradient))) { content() }
    }
}

@Composable
internal fun TvProgress(progress: Float, height: Dp, modifier: Modifier = Modifier, focused: Boolean = false) {
    val track = if (focused) Color(0xFFADCBCB) else Color(0xFF30494C)
    val fill = if (focused) Color(0xFF219A45) else TvColors.Green
    Box(modifier.height(height).clip(RoundedCornerShape(50)).background(track)) {
        Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(fill))
    }
}

@Composable
internal fun rememberTvLogos(): Set<String> {
    val assets = LocalContext.current.assets
    return remember(assets) {
        try {
            assets.list("tv-logos").orEmpty().filter { it.endsWith(".webp") }
                .mapTo(mutableSetOf()) { it.removeSuffix(".webp") }
        } catch (_: IOException) {
            emptySet()
        }
    }
}

@Composable
internal fun TvChannelLogo(channel: TvChannel, logos: Set<String>, modifier: Modifier = Modifier) {
    val logo = channel.logo
    val model = remember(logo, logos) {
        when {
            logo == null -> null
            logo in logos -> "file:///android_asset/tv-logos/$logo.webp"
            else -> logo.toHttpUrlOrNull()?.toString()
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        var loaded by remember(model) { mutableStateOf(false) }
        if (!loaded) TvLogoInitial(channel.name)
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { loaded = true },
                onError = { loaded = false },
            )
        }
    }
}

@Composable
private fun TvLogoInitial(name: String) {
    val focused = LocalContentColor.current == TvColors.FocusInk
    Box(
        Modifier.background(
            if (focused) Color(0xFFB8D2D2) else Color(0xFF263F42),
            RoundedCornerShape(6.dp),
        ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.first().uppercaseChar().toString(),
            style = MaterialTheme.typography.titleMedium,
            color = if (focused) TvColors.FocusInk else TvColors.Text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}
