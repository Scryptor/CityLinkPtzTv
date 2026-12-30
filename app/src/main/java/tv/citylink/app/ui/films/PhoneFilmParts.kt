package tv.citylink.app.ui.films

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.citylink.app.data.FilmPart
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.phone.PhoneGreen
import tv.citylink.app.ui.theme.Palette

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhoneFilmParts(
    button: String,
    position: String?,
    opener: FocusRequester,
    openPanel: () -> Unit,
    target: FilmPart?,
    nextLabel: String,
    preview: ContentDto?,
    choose: (FilmPart) -> Unit,
    modifier: Modifier,
) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Palette.Card)) {
        Row(Modifier.fillMaxWidth().focusRequester(opener).clickable(role = Role.Button, onClick = openPanel)
            .heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.AutoMirrored.Filled.List, null, Modifier.size(23.dp), tint = PhoneGreen)
            Column(Modifier.weight(1f)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(button, Modifier.align(Alignment.CenterVertically), color = Palette.Text,
                        fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    if (position != null) {
                        Text(position, Modifier.align(Alignment.CenterVertically)
                            .background(PhoneGreen.copy(.14f), CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
                            fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = PhoneGreen)
                    }
                }
                if (position != null && target == null) {
                    Text("Последняя часть", color = Palette.TextDim, fontSize = 13.sp)
                }
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = Palette.Text)
        }
        if (target != null) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(Palette.Text.copy(.14f)))
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { choose(target) }
                .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PartPoster(preview)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(nextLabel, color = Palette.TextDim, fontSize = 13.sp, lineHeight = 17.sp)
                    Text(target.title, color = Palette.Text, fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(21.dp), tint = Palette.Text)
            }
        }
    }
}

@Composable
internal fun PartPoster(preview: ContentDto?) {
    Box(Modifier.size(40.dp, 56.dp).clip(RoundedCornerShape(7.dp)).background(Palette.Surface),
        contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Movie, null, tint = Palette.Mint)
        if (preview != null && preview.imageHash.isNotBlank()) {
            val url = LocalAppContainer.current.thumbUrl(preview.sourceSite, preview.imageHash)
            AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
