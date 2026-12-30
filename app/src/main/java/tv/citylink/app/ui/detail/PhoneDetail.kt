package tv.citylink.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import tv.citylink.app.data.ReviewState
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.domain.episodeLabel
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.Badge
import tv.citylink.app.ui.components.cardBadges
import tv.citylink.app.ui.films.FilmDetailActions
import tv.citylink.app.ui.lists.AddToListButton
import tv.citylink.app.ui.phone.*
import tv.citylink.app.ui.theme.Palette
import java.util.Locale

@Composable
internal fun PhoneDetailLoading(error: String?, back: () -> Unit, retry: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        PhoneIcon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", onClick = back)
        if (error != null) PhoneMessage(error, "Повторить", retry) else PhoneMessage("Загружаем карточку…")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhoneDetail(
    state: DetailUiState,
    card: ContentDto,
    vm: DetailViewModel,
    onPlay: (EpisodeDto) -> Unit,
    onBack: () -> Unit,
    onFilm: (ContentDto) -> Unit,
    onStatus: () -> Unit,
    onReset: () -> Unit,
    onSkip: (SeasonDto) -> Unit,
    reviews: ReviewState?,
    onReviews: () -> Unit,
    onAi: (() -> Unit)?,
    chooseAi: () -> Unit,
) {
    var rating by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PhoneIcon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", onClick = onBack)
            val step = state.step
            Text(if (step == null) "" else "${step.name} · ${step.number} из ${step.total}",
                Modifier.weight(1f), color = PhoneGreen, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            PhoneIcon(Icons.Rounded.Refresh, "Обновить карточку", onClick = vm::refresh)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("summary") {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PhoneSynopsis(card, reviews?.likes)
                    val step = state.step
                    if (step != null) {
                        if (step.current.item.note.isNotBlank()) Text(step.current.item.note, color = Palette.Gold)
                        step.next?.let { Text("Далее по списку — ${it.item.label}", color = Palette.TextDim, fontSize = 14.sp) }
                    }
                    val target = state.playTarget
                    if (target != null) {
                        PhoneButton(state.playLabel, Modifier.fillMaxWidth(), Icons.Rounded.PlayArrow, primary = true) {
                            onPlay(target)
                        }
                    } else Text("Видео недоступно", color = Palette.TextDim)
                    state.playProgress?.takeIf { it.positionSec > 0 && it.durationSec > 0 }?.let {
                        ProgressLine((it.positionSec.toFloat() / it.durationSec).coerceIn(0f, 1f))
                    }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PhoneButton(STATUS_LABELS[card.libraryStatus] ?: "В библиотеку",
                            icon = if (card.libraryStatus.isEmpty()) Icons.Rounded.BookmarkAdd else null,
                            active = card.libraryStatus.isNotEmpty(), onClick = onStatus)
                        AddToListButton(card = card)
                        PhoneButton(card.libraryRating?.let { "$it / 10" } ?: "Оценить",
                            icon = Icons.Rounded.StarOutline, active = card.libraryRating != null) { rating = true }
                        if (reviews != null) PhoneButton("Отзывы" + (reviews.count?.let { " · $it" } ?: ""),
                            icon = Icons.Rounded.ChatBubbleOutline, onClick = onReviews)
                        if (onAi != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PhoneButton("Обзор ИИ", icon = Icons.Rounded.AutoAwesome, onClick = onAi)
                                PhoneIcon(Icons.Rounded.ExpandMore, "Выбрать модель для обзора", onClick = chooseAi)
                            }
                        }
                        PhoneButton("Моно", icon = Icons.AutoMirrored.Rounded.VolumeUp, active = state.mono, onClick = vm::toggleMono)
                        if (card.watchProgress != null) PhoneButton("Сбросить прогресс", onClick = onReset)
                    }
                    if (step == null) FilmDetailActions(card, onFilm)
                    PhoneDescription(card.description)
                }
            }
            if (state.showEpisodes || !card.isFilm) {
                phoneEpisodes(card, state.seasonIndex, state.playTarget, vm::selectSeason, onSkip, onPlay)
            }
        }
    }
    if (rating) RatingDialog(card.libraryRating, { vm.setRating(it); rating = false }) { rating = false }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneSynopsis(card: ContentDto, likes: Int?) {
    val poster = LocalAppContainer.current.imageUrl(card.sourceSite, card.imageHash)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(15.dp)) {
        AsyncImage(poster, null, Modifier.fillMaxWidth(.32f).aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(14.dp)).background(Palette.Card), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(card.title, fontSize = 23.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, color = Palette.Text)
            if (card.originalTitle.isNotBlank() && card.originalTitle != card.title) {
                Text(card.originalTitle, fontSize = 14.sp, color = Palette.TextDim)
            }
            val meta = listOf(card.year.takeIf { it > 0 }?.toString().orEmpty(),
                card.countries.joinToString(", ") { it.title }, cardBadges(card).quality.orEmpty())
                .filter { it.isNotEmpty() }.joinToString(" · ")
            if (meta.isNotBlank()) Text(meta, fontSize = 13.sp, color = Palette.TextDim)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (card.ratingKp > 0) Badge("КП " + "%.1f".format(Locale.US, card.ratingKp), Palette.AccentDim)
                if (card.ratingImdb > 0) Badge("IMDb " + "%.1f".format(Locale.US, card.ratingImdb), Palette.CardFocused)
                if (likes != null) Badge("♥ $likes", Palette.Card)
            }
            if (card.genres.isNotEmpty()) Text(card.genres.joinToString(", ") { it.title }, color = PhoneGreen, fontSize = 13.sp)
        }
    }
}

@Composable
internal fun PhoneDescription(description: String) {
    if (description.isBlank()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    var overflow by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable(enabled = expanded || overflow) { expanded = !expanded }) {
        Text(description, color = Palette.Text, fontSize = 15.sp, lineHeight = 22.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow })
        if (expanded || overflow) Text(if (expanded) "Свернуть" else "Подробнее",
            Modifier.padding(top = 4.dp), fontSize = 14.sp, color = PhoneGreen)
    }
}

private fun SeasonDto.phoneName(): String =
    title.ifBlank { if (seasonNum == 0) "Дополнительно" else "Сезон $seasonNum" }

@Composable
private fun PhoneSeasonPicker(seasons: List<SeasonDto>, index: Int, select: (Int) -> Unit) {
    val selected = seasons[index]
    val regular = seasons.filter { it.seasonNum > 0 }
    val suffix = if (selected.seasonNum > 0 && selected.phoneName() == "Сезон ${selected.seasonNum}" &&
        regular.indices.all { regular[it].seasonNum == it + 1 }) " из ${regular.size}" else ""
    var open by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(14.dp))
            .background(Palette.Card).clickable { open = true }.heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(selected.phoneName() + suffix, Modifier.weight(1f), color = PhoneGreen,
            fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Rounded.ExpandMore, "Выбрать сезон", tint = PhoneGreen)
    }
    if (open) Dialog(onDismissRequest = { open = false }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).background(Palette.Surface, RoundedCornerShape(18.dp))
            .padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Выберите сезон", Modifier.weight(1f).padding(start = 10.dp), color = Palette.Text,
                    fontWeight = FontWeight.Bold, fontSize = 20.sp)
                PhoneIcon(Icons.Rounded.Close, "Закрыть") { open = false }
            }
            LazyColumn(Modifier.weight(1f, fill = false), state = rememberLazyListState((index - 1).coerceAtLeast(0))) {
                itemsIndexed(seasons) { i, season ->
                    val active = i == index
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .then(if (active) Modifier.background(PhoneGreen.copy(.13f)) else Modifier)
                        .clickable { open = false; select(i) }.heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(season.phoneName(), Modifier.weight(1f), fontSize = 16.sp,
                            color = if (active) PhoneGreen else Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (active) Icon(Icons.Rounded.Check, "Выбран", tint = PhoneGreen)
                    }
                }
            }
        }
    }
}

internal fun LazyListScope.phoneEpisodes(
    card: ContentDto,
    index: Int,
    target: EpisodeDto?,
    select: (Int) -> Unit,
    edit: ((SeasonDto) -> Unit)?,
    play: (EpisodeDto) -> Unit,
) {
    val season = card.seasons.getOrNull(index) ?: return
    if (card.seasons.size > 1) item("seasons") {
        PhoneSeasonPicker(card.seasons, index, select)
    }
    if (!card.isFilm && edit != null) item("skip") {
        PhoneButton("Заставка и титры", Modifier.padding(horizontal = 16.dp), icon = Icons.Rounded.SkipNext,
            active = season.skipSegment != null) { edit(season) }
    }
    itemsIndexed(season.episodes, key = { _, ep -> "episode:${season.id}:${ep.id}" }) { i, episode ->
        val current = target?.id == episode.id
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(14.dp))
            .background(if (current) PhoneGreen.copy(.13f) else Palette.Card).clickable { play(episode) }) {
            Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(if (episode.watched) Icons.Rounded.CheckCircle else Icons.Rounded.PlayCircle,
                    if (episode.watched) "Просмотрено" else null, tint = if (current || episode.watched) PhoneGreen else Palette.Text)
                Column(Modifier.weight(1f)) {
                    Text(if (card.isFilm) "Версия ${i + 1}" else episode.episodeLabel(i + 1),
                        color = Palette.Text, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val meta = listOf(episode.quality, episode.translation, episode.fileSize)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) Text(meta, color = Palette.TextDim, fontSize = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (episode.durationSec > 0) Text(formatTime(episode.durationSec), color = Palette.TextDim, fontSize = 12.sp)
            }
            if (episode.positionSec > 0 && episode.durationSec > 0) ProgressLine(episode.positionSec.toFloat() / episode.durationSec)
        }
    }
}

@Composable
private fun RatingDialog(selected: Int?, choose: (Int) -> Unit, dismiss: () -> Unit) {
    Dialog(onDismissRequest = dismiss) {
        Column(Modifier.background(Palette.Surface, RoundedCornerShape(18.dp)).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Моя оценка", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Palette.Text)
            for (values in (1..10).chunked(5)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (n in values) Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (n == selected) Palette.AccentDim else Palette.Card).clickable { choose(n) },
                        contentAlignment = Alignment.Center) {
                        Text(n.toString(), color = Palette.Text, fontSize = 16.sp)
                    }
                }
            }
            if (selected != null) PhoneButton("Снять оценку", Modifier.fillMaxWidth()) { choose(selected) }
            PhoneButton("Отмена", Modifier.fillMaxWidth(), onClick = dismiss)
        }
    }
}

@Composable
internal fun PhoneSkipEditor(season: SeasonDto, save: (Int, Int, Int) -> Unit, dismiss: () -> Unit) {
    val seg = season.skipSegment
    var start by rememberSaveable { mutableStateOf((seg?.introStartSec ?: 0).toString()) }
    var end by rememberSaveable { mutableStateOf((seg?.introEndSec ?: 0).toString()) }
    var outro by rememberSaveable { mutableStateOf((seg?.outroOffsetSec ?: 0).toString()) }
    Dialog(onDismissRequest = dismiss) {
        Column(Modifier.background(Palette.Surface, RoundedCornerShape(18.dp)).padding(16.dp)
            .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Заставка и титры", fontWeight = FontWeight.Bold, color = Palette.Text, fontSize = 20.sp)
            NumberField("Начало заставки, сек.", start, Modifier.fillMaxWidth(), 5) { start = it }
            NumberField("Конец заставки, сек.", end, Modifier.fillMaxWidth(), 5) { end = it }
            NumberField("До конца при титрах, сек.", outro, Modifier.fillMaxWidth(), 5) { outro = it }
            val a = start.toIntOrNull() ?: 0
            val b = end.toIntOrNull() ?: 0
            val o = outro.toIntOrNull() ?: 0
            when {
                maxOf(a, b, o) > 10800 -> Text("Максимум 10 800 секунд", color = Palette.Danger)
                a >= b && a != 0 -> Text("Конец заставки должен быть позже её начала", color = Palette.Danger)
                else -> PhoneButton("Сохранить", Modifier.fillMaxWidth(), primary = true) { save(a, b, o) }
            }
            PhoneButton("Сбросить", Modifier.fillMaxWidth()) { save(0, 0, 0) }
            PhoneButton("Отмена", Modifier.fillMaxWidth(), onClick = dismiss)
        }
    }
}
