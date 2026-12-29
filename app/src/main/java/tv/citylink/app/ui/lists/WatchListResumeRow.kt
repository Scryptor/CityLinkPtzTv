package tv.citylink.app.ui.lists

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.data.WatchList
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.theme.Insets
import tv.citylink.app.ui.theme.Palette

@Composable
internal fun WatchListResumeRow(
    lists: List<WatchList>, focusKey: String?, focus: (ContentDto, String) -> Unit, open: (Int) -> Unit,
) {
    val margin = if (LocalPhone.current) 16.dp else Insets.Horizontal
    Column {
        Text("Продолжить по списку", style = MaterialTheme.typography.headlineSmall, color = Palette.Text,
            modifier = Modifier.padding(start = margin))
        LazyRow(contentPadding = PaddingValues(horizontal = margin, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(lists, key = { it.id }) { list ->
                val entry = list.resume ?: return@items
                val item = entry.item
                val key = "list/${list.id}"
                val number = list.entries.indexOf(entry) + 1
                val position = "Пункт $number из ${list.entries.size}"
                val requester = remember { FocusRequester() }
                LaunchedEffect(focusKey) { if (key == focusKey) requester.requestFocusWhenReady() }
                ListTile({ open(entry.id) }, Modifier.width(300.dp).focusRequester(requester).onFocusChanged {
                    if (it.isFocused) focus(ContentDto(sourceSite = item.site, sourceId = item.sourceId,
                        title = item.label, year = item.displayYear, imageHash = entry.imageHash,
                        description = item.note.ifEmpty { "${list.name}  ·  $position" }), key)
                }) {
                    Column(Modifier.padding(vertical = 5.dp)) {
                        Text(list.name,
                            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.label, style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(position, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
