package tv.citylink.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import tv.citylink.app.ui.theme.Palette

private val LAYOUTS = mapOf(
    "ru" to listOf("1234567890", "йцукенгшщзхъ", "фывапролджэё", "ячсмитьбю"),
    "en" to listOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm"),
)

/** Экранная клавиатура (раскладки как в веб-клиенте). */
@Composable
fun OnScreenKeyboard(
    onChar: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onVoice: (() -> Unit)?,
    firstKeyFocus: FocusRequester,
    modifier: Modifier = Modifier,
    historyFocus: FocusRequester? = null,
    widthScale: Float = 1f,
) {
    var lang by rememberSaveable { mutableStateOf("ru") }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LAYOUTS.getValue(lang).forEachIndexed { r, row ->
            Row(
                modifier = if (r == 0 && historyFocus != null) Modifier.focusProperties { up = historyFocus } else Modifier,
                horizontalArrangement = Arrangement.spacedBy(6.dp * widthScale),
            ) {
                row.forEachIndexed { i, ch ->
                    Key(
                        ch.toString(), width = 42.dp * widthScale,
                        onClick = { onChar(ch) },
                        modifier = if (r == 1 && i == 0) Modifier.focusRequester(firstKeyFocus) else Modifier,
                    )
                }
            }
        }
        Row(
            modifier = if (historyFocus != null) Modifier.focusProperties { down = historyFocus } else Modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp * widthScale),
        ) {
            Key(if (lang == "ru") "EN" else "RU", onClick = { lang = if (lang == "ru") "en" else "ru" }, width = 76.dp * widthScale)
            Key("Пробел", onClick = { onChar(' ') }, width = 170.dp * widthScale)
            Key("⌫", onClick = onBackspace, width = 76.dp * widthScale)
            Key("Очистить", onClick = onClear, width = 120.dp * widthScale)
            if (onVoice != null) Key("🎤", onClick = onVoice, width = 64.dp * widthScale)
        }
    }
}

@Composable
private fun Key(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = 42.dp) {
    Surface(
        onClick = onClick,
        modifier = modifier.width(width).height(46.dp).onTouchClick(onClick),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Palette.Card,
            contentColor = Palette.Text,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.12f),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}
