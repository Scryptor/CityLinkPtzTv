package tv.citylink.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Четыре свободных модуля по краям. Целые пиксели сохраняют резкие границы на экранах разной плотности. */
@Composable
internal fun TransferCode(bits: Array<BooleanArray>, modifier: Modifier = Modifier.size(164.dp)) {
    Canvas(modifier) {
        drawRect(Color.White)
        val unit = (size.minDimension.toInt() / (bits.size + 8)).coerceAtLeast(1)
        val inset = (size.minDimension.toInt() - bits.size * unit) / 2
        val square = Size(unit.toFloat(), unit.toFloat())
        bits.forEachIndexed { y, row ->
            row.forEachIndexed { x, dark ->
                if (dark) drawRect(Color.Black, Offset((inset + x * unit).toFloat(), (inset + y * unit).toFloat()), square)
            }
        }
    }
}
