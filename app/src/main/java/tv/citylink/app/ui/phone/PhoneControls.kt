package tv.citylink.app.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import tv.citylink.app.ui.theme.Palette

internal val PhoneGreen = Color(0xFF78DE83)

@Composable
internal fun PhoneIcon(
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    color: Color = Palette.Text,
    onClick: () -> Unit,
) {
    Box(
        modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = color, modifier = Modifier.size(24.dp))
    }
}

@Composable
internal fun PhoneButton(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val color = when {
        primary -> Palette.Bg
        active -> PhoneGreen
        else -> Palette.Text
    }
    val background = when {
        primary -> PhoneGreen
        active -> PhoneGreen.copy(alpha = .14f)
        else -> Palette.Card
    }
    Row(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(background)
            .then(if (active) Modifier.semantics { selected = true } else Modifier)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(19.dp), tint = color)
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = color, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun PhoneMessage(message: String, action: String? = null, retry: () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = Palette.TextDim, textAlign = TextAlign.Center, fontSize = 15.sp)
        if (action != null) PhoneButton(action, primary = true, onClick = retry)
    }
}

/** Сохраняет горизонтальные группы телевизора. На узком экране каждый элемент получает всю ширину. */
@Composable
internal fun StackOnPhone(
    gap: Dp,
    alignment: Alignment.Vertical = Alignment.Top,
    content: @Composable (Modifier) -> Unit,
) {
    if (LocalPhone.current) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content(Modifier.fillMaxWidth())
        }
    } else Row(verticalAlignment = alignment, horizontalArrangement = Arrangement.spacedBy(gap)) {
        content(Modifier.weight(1f))
    }
}
