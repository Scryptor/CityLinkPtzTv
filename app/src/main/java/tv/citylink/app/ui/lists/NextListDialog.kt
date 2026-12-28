package tv.citylink.app.ui.lists

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.data.WatchStep
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.Palette

@Composable
internal fun NextListDialog(step: WatchStep, close: () -> Unit, open: (Int, Boolean) -> Unit) {
    val next = step.next ?: return
    val first = remember { FocusRequester() }
    ListDialog("Далее по списку", close) {
        if (step.current.item.note.isNotBlank()) {
            Text(step.current.item.note, color = Palette.Gold, style = MaterialTheme.typography.bodyLarge)
        }
        Text("${step.name}  ·  ${step.number+1} из ${step.total}", color = Palette.Accent)
        Text(next.item.label, style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
        if (next.item.note.isNotBlank()) Text(next.item.note, color = Palette.TextDim)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionButton("Смотреть", { open(next.id,true) }, Modifier.focusRequester(first), primary = true)
            ActionButton("Карточка", { open(next.id,false) })
        }
        LaunchedEffect(Unit) { first.requestFocusWhenReady() }
    }
}
