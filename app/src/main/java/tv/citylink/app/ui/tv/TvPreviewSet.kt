package tv.citylink.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import tv.citylink.app.ui.components.onTouchClick

private val frameSideInset = 10.dp
private val frameTopInset = 8.dp
private val powerButtonSize = 52.dp
private val powerButtonTopInset = 6.dp

@Composable
internal fun TvPreviewSet(url: String, enabled: Boolean, active: Boolean, onToggle: () -> Unit) {
    val bezel = RoundedCornerShape(4.dp)
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().tvBacklight(enabled)
                .padding(start = frameSideInset, top = frameTopInset, end = frameSideInset)
                .clip(bezel)
                .background(Brush.verticalGradient(listOf(Color(0xFF6C7774), Color(0xFF111917), Color(0xFF303A36))))
                .border(1.dp, Brush.verticalGradient(listOf(Color(0xFFA1A8A6), Color(0xFF293430))), bezel)
                .padding(4.dp),
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                if (enabled && active) {
                    TvChannelPreview(url)
                } else {
                    TvPreviewMessage(if (enabled) null else "Превью выключено")
                }
            }
        }
        TvStand()
        TvPowerButton(enabled, onToggle)
    }
}

private fun Modifier.tvBacklight(enabled: Boolean): Modifier {
    if (!enabled) return this
    return drawWithCache {
        val light = greenLight(0.36f)
        val top = frameTopInset.toPx()
        val side = frameSideInset.toPx() + 3.dp.toPx()
        val middleY = (top + size.height) / 2f
        val horizontalRadius = size.width * 0.49f
        val verticalRadius = (size.height - top) * 0.49f
        val sideRadius = 22.dp.toPx()
        onDrawBehind {
            // Each light fades to transparent beyond the bezel, including outside the layout bounds.
            drawLight(light, Offset(center.x, top + 2.dp.toPx()), horizontalRadius, 33.dp.toPx())
            drawLight(light, Offset(center.x, size.height - 2.dp.toPx()), horizontalRadius, 38.dp.toPx())
            drawLight(light, Offset(side, middleY), sideRadius, verticalRadius)
            drawLight(light, Offset(size.width - side, middleY), sideRadius, verticalRadius)
        }
    }
}

private fun greenLight(alpha: Float): Brush = Brush.radialGradient(
    0f to TvColors.Green.copy(alpha = alpha),
    0.52f to TvColors.Green.copy(alpha = alpha * 0.34f),
    1f to TvColors.Green.copy(alpha = 0f),
    center = Offset.Zero,
    radius = 1f,
)

private fun DrawScope.drawLight(brush: Brush, position: Offset, radiusX: Float, radiusY: Float) {
    withTransform({
        translate(position.x, position.y)
        scale(radiusX, radiusY, pivot = Offset.Zero)
    }) {
        drawCircle(brush, radius = 1f, center = Offset.Zero)
    }
}

@Composable
private fun TvStand() {
    Canvas(Modifier.fillMaxWidth().height(28.dp)) {
        val shelf = Path().apply {
            moveTo(size.width * 0.045f, size.height * 0.61f)
            lineTo(size.width * 0.955f, size.height * 0.61f)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(shelf, Brush.verticalGradient(listOf(Color(0xFF132923), Color(0xFF3B5D50)), startY = size.height * 0.61f))

        val foot = Path().apply {
            moveTo(size.width * 0.15f, 0f)
            lineTo(size.width * 0.21f, 0f)
            lineTo(size.width * 0.12f, size.height * 0.87f)
            lineTo(size.width * 0.091f, size.height * 0.89f)
            close()
        }
        val footFinish = Brush.verticalGradient(listOf(Color(0xFF0A1110), Color(0xFF526861), Color(0xFF111B18)))
        drawPath(foot, footFinish)
        withTransform({ scale(-1f, 1f, center) }) {
            drawPath(foot, footFinish)
        }
    }
}

@Composable
private fun TvPowerButton(enabled: Boolean, onToggle: () -> Unit) {
    val tint = if (enabled) TvColors.Green else TvColors.Muted
    val glow = if (enabled) {
        Modifier.drawWithCache {
            val light = greenLight(0.33f)
            val position = Offset(size.width / 2f, (powerButtonTopInset + powerButtonSize / 2).toPx())
            val radiusX = minOf(size.width * 0.45f, 116.dp.toPx())
            val radiusY = 52.dp.toPx()
            onDrawBehind { drawLight(light, position, radiusX, radiusY) }
        }
    } else {
        Modifier
    }
    Box(
        Modifier.fillMaxWidth().then(glow).padding(top = powerButtonTopInset, bottom = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            onClick = onToggle,
            modifier = Modifier.size(powerButtonSize).onTouchClick(onToggle).semantics {
                role = Role.Button
                contentDescription = "Питание превью"
                stateDescription = if (enabled) "Включено" else "Выключено"
            },
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(2.dp, if (enabled) tint else TvColors.Outline), shape = CircleShape),
                focusedBorder = Border(BorderStroke(3.dp, TvColors.Green), shape = CircleShape),
            ),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (enabled) Color(0xFF103024) else TvColors.Card,
                contentColor = tint,
                focusedContainerColor = TvColors.Focus,
                focusedContentColor = TvColors.FocusInk,
            ),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
internal fun TvPreviewMessage(message: String?) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(Color(0xFF151F21), Color(0xFF080C0D), Color.Black)),
        ).padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (message != null) {
            Text(message, style = MaterialTheme.typography.bodyMedium, color = TvColors.Muted)
        }
    }
}
