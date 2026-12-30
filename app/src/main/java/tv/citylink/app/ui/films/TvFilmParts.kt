package tv.citylink.app.ui.films

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.*
import tv.citylink.app.data.FilmPart
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.theme.Palette

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun TvFilmParts(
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
    Row(modifier.fillMaxWidth().height(78.dp).clip(RoundedCornerShape(14.dp)).background(Palette.Card.copy(.92f)),
        verticalAlignment = Alignment.CenterVertically) {
        PartAction(Modifier.weight(.41f).focusRequester(opener), openPanel) {
            val accent = if (LocalContentColor.current == Palette.Text) Palette.Mint else Palette.AccentDim
            Icon(Icons.AutoMirrored.Filled.List, null, Modifier.size(28.dp), tint = accent)
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(button, Modifier.align(Alignment.CenterVertically), fontSize = 20.sp, lineHeight = 23.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (position != null) {
                    Text(position, Modifier.align(Alignment.CenterVertically).background(accent.copy(.16f), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                        fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1)
                    if (target == null) Text("Последняя часть", Modifier.align(Alignment.CenterVertically),
                        fontSize = 15.sp, color = LocalContentColor.current.copy(.75f))
                }
            }
            Icon(Icons.Rounded.ChevronRight, null)
        }
        if (target != null) {
            Box(Modifier.width(1.dp).fillMaxHeight(.67f).background(Palette.Text.copy(.24f)))
            PartAction(Modifier.weight(.59f), { choose(target) }) {
                PartPoster(preview)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(nextLabel, color = LocalContentColor.current.copy(.72f),
                        fontSize = 15.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(target.title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                        lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(25.dp))
            }
        }
    }
}

@Composable
private fun PartAction(modifier: Modifier, click: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxHeight().onTouchClick(click),
        onClick = click,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(13.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, contentColor = Palette.Text,
            focusedContainerColor = Color.White, focusedContentColor = Palette.Bg),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}
