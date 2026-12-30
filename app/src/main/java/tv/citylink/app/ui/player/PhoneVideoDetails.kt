package tv.citylink.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import tv.citylink.app.domain.EpisodeLogic
import tv.citylink.app.ui.detail.PhoneDescription
import tv.citylink.app.ui.detail.phoneEpisodes
import tv.citylink.app.ui.phone.PhoneGreen
import tv.citylink.app.ui.theme.Palette

/** Прокручивается только описание со списком. Само видео остаётся в верхней части окна. */
@Composable
internal fun PhoneVideoDetails(video: CurrentVideo, subtitle: String, play: (Int) -> Unit) {
    val (card, episode) = video
    val activeSeason = remember(video) { EpisodeLogic.seasonIndexOf(card, episode.id) }
    var season by rememberSaveable { mutableIntStateOf(activeSeason) }
    var previous by rememberSaveable { mutableIntStateOf(episode.id) }
    val list = rememberLazyListState()
    LaunchedEffect(episode.id) {
        // Серия могла смениться и в полноэкранном режиме, пока список не был виден.
        if (episode.id != previous) {
            previous = episode.id
            season = activeSeason
            list.scrollToItem(0)
        }
    }
    LazyColumn(Modifier.fillMaxSize().background(Palette.Bg), state = list,
        contentPadding = PaddingValues(top = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item("summary") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(card.title, fontSize = 21.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold,
                    color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOf(subtitle, card.year.takeIf { it > 0 }?.toString().orEmpty(), episode.quality)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, color = PhoneGreen, fontSize = 14.sp, lineHeight = 18.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                PhoneDescription(card.description)
            }
        }
        if (card.seasons.sumOf { it.episodes.size } > 1) {
            phoneEpisodes(card, season, episode, { season = it }, edit = null) { play(it.id) }
        }
    }
}
