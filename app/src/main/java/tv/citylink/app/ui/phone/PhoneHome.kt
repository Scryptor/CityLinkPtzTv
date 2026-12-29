package tv.citylink.app.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import tv.citylink.app.data.WatchList
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.cardBadges
import tv.citylink.app.ui.components.cardKey
import tv.citylink.app.ui.home.HOME_SECTIONS
import tv.citylink.app.ui.home.HomeUiState
import tv.citylink.app.ui.home.HomeViewModel
import tv.citylink.app.ui.lists.WatchListResumeRow
import tv.citylink.app.ui.lists.listOperation
import tv.citylink.app.ui.nav.Detail
import tv.citylink.app.ui.nav.Player
import tv.citylink.app.ui.nav.openDetail
import tv.citylink.app.ui.theme.Palette

@Composable
internal fun PhoneHome(nav: NavHostController) {
    val app = LocalAppContainer.current
    val vm = viewModel { HomeViewModel(app.watch, app.content, app.catalog) }
    val state by vm.state.collectAsStateWithLifecycle()
    val picks by vm.picks.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val version = app.backend.listApi?.changes?.collectAsStateWithLifecycle()?.value
    var activeLists by remember { mutableStateOf(emptyList<WatchList>()) }
    var dismiss by remember { mutableStateOf<ContentDto?>(null) }
    LaunchedEffect(version) {
        activeLists = listOperation({}) {
            app.backend.watchLists?.lists()?.filter { it.lastId != null && it.resume != null }
        }.orEmpty()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onResume() }
    val open: (ContentDto) -> Unit = { nav.openDetail(it, app) }
    Box(Modifier.fillMaxSize()) {
        when (val s = state) {
            HomeUiState.Loading -> PhoneLoading()
            is HomeUiState.Error -> PhoneMessage(s.message, "Повторить", vm::retry)
            HomeUiState.Empty -> {
                val connected by app.networkAvailable.collectAsStateWithLifecycle()
                PhoneMessage(if (connected) "Загружаем каталог…" else "Нет подключения к сети",
                    "Обновить", vm::syncNow)
            }
            is HomeUiState.Ready -> {
                val featured = s.continueItems.firstOrNull() ?: s.updates.firstOrNull()
                    ?: HOME_SECTIONS.firstNotNullOfOrNull { picks[it]?.firstOrNull() } ?: s.history.firstOrNull()
                LazyColumn(
                    Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    if (featured != null) item("hero") {
                        val ep = featured.watchProgress?.episodeId?.takeIf { it > 0 && featured in s.continueItems }
                        PhoneFeature(featured, ep != null, open = { open(featured) }) {
                            if (ep != null) nav.navigate(Player(featured.id, ep)) else open(featured)
                        }
                    }
                    fun row(key: String, title: String, cards: List<ContentDto>, more: () -> Unit = {}) {
                        if (cards.isEmpty()) return
                        item(key) {
                            PosterRow(title, cards, open, more, if (key == "continue") { c -> dismiss = c } else null)
                        }
                    }
                    row("continue", "Продолжить просмотр", s.continueItems)
                    if (activeLists.isNotEmpty()) item("watchLists") {
                        WatchListResumeRow(activeLists, null, { _, _ -> }) { nav.navigate(Detail(listEntryId = it)) }
                    }
                    row("updates", "Обновления", s.updates, vm::loadMoreUpdates)
                    row("history", "Недавно просмотренные", s.history)
                    for (section in HOME_SECTIONS) {
                        row(section.key, section.label, picks[section].orEmpty()) { vm.loadMorePicks(section) }
                    }
                }
            }
        }
        message?.let {
            LaunchedEffect(it) { delay(3000); vm.clearMessage() }
            Text(it, Modifier.align(Alignment.BottomCenter).padding(12.dp)
                .background(Palette.Card, RoundedCornerShape(14.dp)).padding(14.dp), color = Palette.Text)
        }
    }
    dismiss?.let { item ->
        Dialog(onDismissRequest = { dismiss = null }) {
            Column(Modifier.background(Palette.Surface, RoundedCornerShape(20.dp)).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(item.title, color = Palette.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                PhoneButton("Убрать из продолжения", Modifier.fillMaxWidth()) { vm.dismiss(item.id); dismiss = null }
                PhoneButton("Отмена", Modifier.fillMaxWidth(), primary = true) { dismiss = null }
            }
        }
    }
}

@Composable
private fun PhoneFeature(item: ContentDto, resume: Boolean, open: () -> Unit, play: () -> Unit) {
    val url = LocalAppContainer.current.imageUrl(item.sourceSite, item.imageHash)
    val badges = remember(item) { cardBadges(item) }
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(20.dp))
        .background(Palette.Surface).clickable(onClick = open)) {
        Box(Modifier.matchParentSize()) {
            AsyncImage(url, null, Modifier.align(Alignment.CenterEnd).fillMaxWidth(.58f).fillMaxHeight(),
                contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                .42f to Palette.Surface, .68f to Palette.Surface.copy(.74f), 1f to Color.Transparent,
            )))
        }
        Column(Modifier.fillMaxWidth(.72f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (resume) "СМОТРЕЛИ РАНЕЕ" else "В КАТАЛОГЕ", color = PhoneGreen, fontSize = 11.sp,
                letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
            Text(item.title, color = Color.White, fontSize = 22.sp, lineHeight = 26.sp,
                fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(badges.episode, badges.meta.split(" · ").take(2).joinToString(" · ")).joinToString(" · "), color = Palette.Text,
                fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            PhoneButton(if (resume) "Продолжить" else "Подробнее", primary = true,
                icon = if (resume) Icons.Rounded.PlayArrow else null, onClick = play)
        }
        if (resume) badges.progress?.let { ProgressLine(it, Modifier.align(Alignment.BottomStart)) }
    }
}

@Composable
private fun PosterRow(
    title: String, items: List<ContentDto>, open: (ContentDto) -> Unit,
    more: () -> Unit, dismiss: ((ContentDto) -> Unit)?,
) {
    val app = LocalAppContainer.current
    val unique = remember(items) { items.distinctBy { it.cardKey() } }
    val list = rememberLazyListState()
    val next by rememberUpdatedState(more)
    LaunchedEffect(list, unique.size) {
        snapshotFlow {
            list.canScrollBackward && (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= unique.size - 4
        }.first { it }
        next()
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, Modifier.padding(horizontal = 16.dp), fontWeight = FontWeight.Bold, color = Palette.Text, fontSize = 19.sp)
        LazyRow(state = list, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(unique, key = { it.cardKey() }) { item ->
                PhonePoster(item, app.thumbUrl(item.sourceSite, item.imageHash), Modifier.width(134.dp),
                    onLongClick = dismiss?.let { action -> { action(item) } }) { open(item) }
            }
        }
    }
}
