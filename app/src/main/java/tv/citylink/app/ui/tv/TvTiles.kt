package tv.citylink.app.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Hd
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Mood
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.citylink.app.tv.TV_STREAM_STATUS_REFRESH_MS
import tv.citylink.app.tv.TvChannel
import tv.citylink.app.tv.TvProgramme
import tv.citylink.app.ui.LocalAppContainer
import java.time.Instant

private val categoryIcons = mapOf(
    "Эфирные" to Icons.Outlined.LiveTv,
    "Развлекательные" to Icons.Outlined.StarOutline,
    "Кино" to Icons.Outlined.Theaters,
    "Познавательные" to Icons.Outlined.School,
    "Новости" to Icons.Outlined.Newspaper,
    "Детские" to Icons.Outlined.Mood,
    "Музыка" to Icons.Outlined.MusicNote,
    "Спорт" to Icons.Outlined.EmojiEvents,
    "HD каналы" to Icons.Outlined.Hd,
)

@Composable
internal fun TvCategoryTile(
    label: String,
    selected: Boolean,
    compact: Boolean,
    minHeight: Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    TvOption(modifier = modifier, selected = selected, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = minHeight).padding(horizontal = if (compact) 9.dp else 13.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!compact) {
                if (label == "Для взрослых") {
                    Text("18+", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(22.dp))
                } else {
                    Icon(
                        categoryIcons[label] ?: Icons.Outlined.FavoriteBorder,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Text(
                label,
                style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val ratingAtEnd = Regex("""\s*\((0|6|12|16|18)\+\)\s*$""")

@Composable
internal fun TvChannelTile(
    channel: TvChannel,
    logos: Set<String>,
    programme: TvProgramme?,
    now: Instant,
    minHeight: Dp,
    selected: Boolean,
    showPlay: Boolean,
    modifier: Modifier,
    onTap: (() -> Unit)?,
    onClick: () -> Unit,
) {
    val streamStatus = LocalAppContainer.current.tvStreamStatus
    val locked by produceState(false, channel.url, streamStatus) {
        if (streamStatus == null) return@produceState
        while (true) {
            streamStatus.isStub(channel.url)?.let { value = it }
            delay(TV_STREAM_STATUS_REFRESH_MS)
        }
    }
    val title = programme?.title
    val rating = remember(title) { title?.let(ratingAtEnd::find) }
    TvOption(
        modifier = modifier,
        selected = selected,
        highlighted = showPlay,
        onTap = onTap,
        onClick = onClick,
    ) {
        val focused = LocalContentColor.current == TvColors.FocusInk
        Row(
            Modifier.fillMaxWidth().heightIn(min = minHeight)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvChannelLogo(channel, logos, Modifier.width(52.dp).height(31.dp))
            Box(Modifier.width(1.dp).height(29.dp).background(
                if (focused) Color(0xFF94B9BB) else TvColors.Outline,
            ))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        channel.name,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (locked) {
                        Icon(Icons.Outlined.Lock, "Канал показывает заглушку", Modifier.size(16.dp))
                    }
                    if (rating != null) {
                        Text(
                            "${rating.groupValues[1]}+",
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.background(
                                if (focused) Color(0xFFB5D2D3) else Color(0xFF2A4145),
                                RoundedCornerShape(50),
                            ).padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (showPlay) {
                        Icon(Icons.Outlined.PlayArrow, "Смотреть эфир", Modifier.size(18.dp))
                    }
                }
                if (title != null) {
                    val programmeTitle = rating?.let { title.substring(0, it.range.first).trimEnd() } ?: title
                    Text(
                        programmeTitle.ifBlank { title },
                        color = if (focused) TvColors.FocusInk else TvColors.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TvProgress(programme.elapsedFraction(now), 3.dp, Modifier.fillMaxWidth().padding(top = 3.dp), focused)
                }
            }
        }
    }
}
