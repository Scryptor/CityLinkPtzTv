package tv.citylink.app.ui.detail

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.withResumed
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import androidx.tv.material3.Border
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.citylink.app.AppContainer
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.WatchStep
import tv.citylink.app.ui.settings.AiModelPicker
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.domain.ProgressLogic
import tv.citylink.app.domain.episodeLabel
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.Badge
import tv.citylink.app.ui.components.ErrorState
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.PivotScroll
import tv.citylink.app.ui.components.SkeletonBox
import tv.citylink.app.ui.components.Stepper
import tv.citylink.app.ui.components.isTelevision
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.films.FilmDetailActions
import tv.citylink.app.ui.lists.AddToListButton
import tv.citylink.app.ui.lists.AddToListDialog
import tv.citylink.app.ui.nav.CardFadeMillis
import tv.citylink.app.ui.nav.Catalog
import tv.citylink.app.ui.nav.openDetail
import tv.citylink.app.ui.nav.Detail
import tv.citylink.app.ui.nav.Player
import tv.citylink.app.ui.theme.Insets
import tv.citylink.app.ui.theme.Palette
import tv.citylink.app.ui.phone.LocalPhone

val STATUS_LABELS = linkedMapOf(
    "watching" to "▶ Смотрю",
    "planned" to "☆ Запланировано",
    "completed" to "✓ Просмотрено",
    "dropped" to "✕ Брошено",
)

internal fun detailViewModel(entry: NavBackStackEntry, container: AppContainer): DetailViewModel =
    ViewModelProvider.create(entry, viewModelFactory {
        initializer {
            DetailViewModel(
                entry.toRoute<Detail>(), container.content, container.library, container.watch,
                container.skip, container.settings, container.pendingResolve, container.backend.watchLists,
            )
        }
    })[DetailViewModel::class]

@Composable
fun DetailScreen(nav: NavHostController, entry: NavBackStackEntry) {
    val container = LocalAppContainer.current
    val route = remember(entry) { entry.toRoute<Detail>() }
    val vm = remember(entry, container) { detailViewModel(entry, container) }
    val state by vm.state.collectAsStateWithLifecycle()

    // Открываем плеер только по явному «Смотреть». При возврате с него остаёмся на карточке.
    var playRequested by rememberSaveable { mutableStateOf(route.playFilmKp > 0 || route.playListItem) }
    val tv = isTelevision()
    var visible by rememberSaveable {
        mutableStateOf(!tv || nav.previousBackStackEntry?.destination?.hasRoute<Catalog>() != true)
    }
    val ready = state.content != null || state.error != null
    if (!visible) LaunchedEffect(ready) {
        // Не прерываем переход тяжёлой первой компоновкой. На медленной сети
        // показываем обычный индикатор, не оставляя сетку надолго без ответа.
        if (!ready) delay(220)
        visible = true
    }
    val opacity = animateFloatAsState(if (visible) 1f else 0f, tween(CardFadeMillis), label = "detail")
    val c = state.content
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = opacity.value }
            .then(if (c == null) Modifier.background(Palette.Bg) else Modifier),
    ) {
        when {
            c == null && LocalPhone.current -> PhoneDetailLoading(state.error, { nav.popBackStack() }, vm::retry)
            state.error != null && c == null -> ErrorState(state.error!!, onRetry = vm::retry)
            c == null -> if (visible) DetailSkeleton()
            else -> WithFilmVersionPicker(state, onStart = { ep ->
                if (nav.currentBackStackEntry == entry) nav.navigate(Player(c.id, ep.id, route.listEntryId))
            }) { play, changeVersion ->
                LaunchedEffect(state.loading, c.id, playRequested) {
                    if (state.loading || !playRequested) return@LaunchedEffect
                    entry.lifecycle.withResumed {
                        playRequested = false
                        val match = if (route.playListItem) state.step?.current?.id == route.listEntryId
                            else c.isFilm && c.ratingKpId.toIntOrNull() == route.playFilmKp
                        if (nav.currentBackStackEntry == entry && match) state.playTarget?.let(play)
                    }
                }
                DetailContent(
                    state, c, vm, onPlay = play, onVersions = changeVersion,
                    onBack = { nav.popBackStack() },
                    onFilm = { nav.openDetail(it, container) },
                )
            }
        }
        state.message?.let { msg ->
            LaunchedEffect(msg) { delay(2500); vm.clearMessage() }
            Text(
                msg, color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp)
                    .background(Palette.Surface, RoundedCornerShape(12.dp)).padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun DetailSkeleton() {
    Row(Modifier.padding(horizontal = Insets.Horizontal, vertical = 48.dp)) {
        SkeletonBox(Modifier.width(240.dp).height(360.dp))
        Spacer(Modifier.width(40.dp))
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SkeletonBox(Modifier.width(520.dp).height(40.dp))
            SkeletonBox(Modifier.width(300.dp).height(20.dp))
            SkeletonBox(Modifier.width(700.dp).height(90.dp))
            SkeletonBox(Modifier.width(260.dp).height(48.dp))
        }
    }
}

/** Цвет, постер и градиенты кешируются вместе, пока анимируется остальная карточка. */
@Composable
private fun DetailBackdrop(poster: String?, tvFilm: Boolean) {
    if (poster == null) {
        Box(Modifier.fillMaxSize().background(Palette.Bg))
        return
    }
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .background(Palette.Bg),
    ) {
        AsyncImage(
            model = poster, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = if (tvFilm) Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(.56f)
                else Modifier.fillMaxSize(),
            alignment = if (tvFilm) BiasAlignment(0f, -.8f) else Alignment.Center,
            alpha = if (tvFilm) .50f else .28f,
            colorFilter = if (tvFilm) ColorFilter.tint(Color(0xFF8CD7B3), BlendMode.Modulate) else null,
        )
        val shade = if (tvFilm) Brush.horizontalGradient(
            .46f to Palette.Bg, .67f to Palette.Bg.copy(.75f), 1f to Palette.Bg.copy(.30f),
        ) else Brush.horizontalGradient(
            0f to Palette.Bg, .7f to Palette.Bg.copy(.75f), 1f to Palette.Bg.copy(.4f),
        )
        Box(Modifier.fillMaxSize().background(shade))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Palette.Bg)))
    }
}

@Composable
private fun DetailContent(
    state: DetailUiState,
    c: ContentDto,
    vm: DetailViewModel,
    onPlay: (EpisodeDto) -> Unit,
    onVersions: (() -> Unit)?,
    onBack: () -> Unit,
    onFilm: (ContentDto) -> Unit,
) {
    val container = LocalAppContainer.current
    val tablet = !isTelevision()
    val reviewFeed = remember(c.id, c.commentsCount, c.likesCount) {
        container.backend.reviews?.takeIf { c.sourceId > 0 }?.feed(c)
    }
    val reviews = reviewFeed?.state?.collectAsStateWithLifecycle()?.value
    var showReviews by remember(c.id) { mutableStateOf(false) }
    val reviewsFocus = remember { FocusRequester() }
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val ai = if (settings.showAiReviews) container.backend.aiReviews else null
    var reviewModel by remember(c.id) { mutableStateOf<AiModel?>(null) }
    var choosingModel by remember(c.id) { mutableStateOf(false) }
    val aiFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(reviewFeed) { reviewFeed?.preload() }
    var statusMenu by remember { mutableStateOf(false) }
    var skipEditor by remember { mutableStateOf<SeasonDto?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    val playFocus = remember { FocusRequester() }
    var initialFocusDone by remember { mutableStateOf(false) }

    val tvFilm = c.isFilm && !tablet
    DetailBackdrop(container.imageUrl(c.sourceSite, c.imageHash), tvFilm)

    val phone = LocalPhone.current
    if (phone) {
        PhoneDetail(state, c, vm, onPlay, onBack, onFilm, onVersions,
            onStatus = { statusMenu = true }, onReset = { confirmReset = true },
            onSkip = { skipEditor = it },
            reviews = reviews, onReviews = { showReviews = true },
            onAi = if (ai != null) ({ reviewModel = settings.aiModel }) else null,
            chooseAi = { choosingModel = true },
        )
    } else PivotScroll(80.dp, keepVisible = c.isFilm || state.step != null) {
        // На «Смотреть» оставляем видимыми название и позицию в списке, включая отдельные сезоны.
        // Вертикальных блоков максимум пять. Ленивыми остаются только длинные ряды.
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(top = if (tablet) 14.dp else if (tvFilm) 32.dp else 40.dp, bottom = 60.dp),
        ) {
            if (tablet) {
                ActionButton(
                    "‹ Назад", onClick = onBack,
                    modifier = Modifier.padding(start = Insets.Horizontal, bottom = 16.dp),
                )
            }
            Hero(
                state, c, playFocus, tvFilm,
                onPlay = { state.playTarget?.let(onPlay) }, onVersions = onVersions,
                onReviews = if (reviews != null) ({ showReviews = true }) else null,
                reviewCount = reviews?.count,
                likes = reviews?.likes,
                reviewsFocus = reviewsFocus,
                onAi = if (ai != null) ({ reviewModel = settings.aiModel }) else null,
                chooseAi = { choosingModel = true },
                aiFocus = aiFocus,
                onFilm = onFilm,
                onStatus = { statusMenu = true },
                onRating = vm::setRating,
                onMono = vm::toggleMono,
                onReset = { confirmReset = true },
                onRefresh = vm::refresh,
            )
            if (tvFilm) {
                Column(Modifier.fillMaxWidth().padding(horizontal = Insets.Horizontal)) {
                    TvFilmProgress(state, onVersions) { confirmReset = true }
                    if (state.step == null) FilmDetailActions(c, onFilm, tvLayout = true)
                    else ListStepInfo(state.step)
                }
            }
            if (state.showEpisodes) {
                if (state.showSeasonTabs) {
                    PivotScroll(Insets.Horizontal) {
                        LazyRow(
                            Modifier.focusRestorer().padding(top = 28.dp),
                            contentPadding = PaddingValues(horizontal = Insets.Horizontal),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            itemsIndexed(c.seasons, key = { _, s -> "${s.id}:${s.folderIndex}" }) { i, s ->
                                FilterChip(s.title.ifEmpty { "Сезон ${s.seasonNum}" }, i == state.seasonIndex, onClick = { vm.selectSeason(i) })
                            }
                        }
                    }
                }
                c.seasons.getOrNull(state.seasonIndex)?.let { season ->
                    EpisodesRow(c, season, state.playTarget, onPlay)
                    if (!c.isFilm) SkipInfo(season, onEdit = { skipEditor = season })
                }
            }
        }
    }

    if (!phone) LaunchedEffect(c.id) {
        if (!initialFocusDone) {
            playFocus.requestFocusWhenReady()
            initialFocusDone = true
        }
    }

    if (ai != null) {
        if (choosingModel) AiModelPicker(ai, settings.aiModel, "Модель для обзора", onDismiss = {
            choosingModel = false
            if (!phone) scope.launch { aiFocus.requestFocusWhenReady() }
        }) {
            choosingModel = false
            reviewModel = it
        }
        reviewModel?.let { model ->
            AiReviewsDialog(c, ai, model) {
                reviewModel = null
                if (!phone) scope.launch { aiFocus.requestFocusWhenReady() }
            }
        }
    }
    if (showReviews && reviewFeed != null && reviews != null) {
        ReviewsDialog(
            c, container.imageUrl(c.sourceSite, c.imageHash), reviews,
            onMore = { scope.launch { reviewFeed.loadMore() } },
            onDismiss = {
                showReviews = false
                if (!phone) scope.launch { reviewsFocus.requestFocusWhenReady() }
            },
        )
    }
    if (statusMenu) StatusMenu(c.libraryStatus, onPick = { vm.setStatus(it); statusMenu = false }, onDismiss = { statusMenu = false })
    skipEditor?.let { s ->
        SkipEditorDialog(s, onSave = { a, b, o -> vm.saveSkip(s.id, a, b, o); skipEditor = null }, onDismiss = { skipEditor = null })
    }
    if (confirmReset) tv.citylink.app.ui.home.ConfirmDialog(
        title = state.step?.current?.item?.takeIf { it.season != null }?.let {
            "Сбросить прогресс только для «${it.label}»?"
        } ?: "Сбросить прогресс просмотра «${c.title}»?",
        confirm = "Сбросить",
        onConfirm = { vm.resetProgress(); confirmReset = false },
        onDismiss = { confirmReset = false },
    )
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun Hero(
    state: DetailUiState,
    c: ContentDto,
    playFocus: FocusRequester,
    tvFilm: Boolean,
    onPlay: () -> Unit,
    onVersions: (() -> Unit)?,
    onReviews: (() -> Unit)?,
    reviewCount: Int?,
    likes: Int?,
    reviewsFocus: FocusRequester,
    onAi: (() -> Unit)?,
    chooseAi: () -> Unit,
    aiFocus: FocusRequester,
    onFilm: (ContentDto) -> Unit,
    onStatus: () -> Unit,
    onRating: (Int) -> Unit,
    onMono: () -> Unit,
    onReset: () -> Unit,
    onRefresh: () -> Unit,
) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val container = LocalAppContainer.current
    var expanded by remember { mutableStateOf(false) }
    val compact = c.isFilm && maxWidth < 1100.dp
    val poster = when {
        tvFilm -> (maxWidth * .22f).coerceAtMost(300.dp)
        compact -> maxWidth * .20f
        else -> 240.dp
    }
    Row(Modifier.padding(horizontal = Insets.Horizontal)) {
        val shape = RoundedCornerShape(12.dp)
        Box(Modifier.width(poster).height(poster * 1.5f)
            .then(if (tvFilm) Modifier.clip(shape) else Modifier).background(Palette.Card, shape)) {
            container.imageUrl(c.sourceSite, c.imageHash)?.let {
                AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Spacer(Modifier.width(if (compact) 24.dp else 40.dp))
        Column(Modifier.weight(1f)) {
            state.step?.let { step ->
                val season = step.current.item.season?.let { "  ·  Сезон $it" }.orEmpty()
                Text("${step.name}  ·  ${step.number} из ${step.total}$season", color = Palette.Accent,
                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val original = c.originalTitle.takeIf { it.isNotEmpty() && it != c.title }
            if (tvFilm) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(c.title, style = MaterialTheme.typography.displaySmall, fontSize = if (compact) 34.sp else 39.sp,
                        color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (original != null) Text(original, Modifier.align(Alignment.CenterVertically),
                        style = MaterialTheme.typography.titleLarge, fontSize = 23.sp, color = Palette.TextDim,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(c.title, style = if (compact) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displaySmall,
                    color = Palette.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (original != null) Text(original, style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    color = Palette.TextDim, maxLines = 1)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (c.ratingKp > 0) Badge("КП ${"%.1f".format(java.util.Locale.US, c.ratingKp)}", Palette.AccentDim)
                if (c.ratingImdb > 0) Badge("IMDb ${"%.1f".format(java.util.Locale.US, c.ratingImdb)}", Color(0xFF8D6E00))
                if (!tvFilm) c.libraryRating?.let { Badge("★$it", Palette.Purple) }
                val meta = buildList {
                    if (c.year > 0) add(c.year.toString())
                    when { c.has1080 -> add("1080p"); c.has720 -> add("720p") }
                    if (c.countries.isNotEmpty()) add(c.countries.joinToString(", ") { it.title })
                }.joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.titleMedium, color = Palette.TextDim,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (likes != null) Likes(likes)
            }
            if (c.genres.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(c.genres.joinToString(", ") { it.title }, style = MaterialTheme.typography.titleMedium,
                    color = if (tvFilm) Palette.Mint else Palette.Accent, maxLines = if (tvFilm) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis)
            }
            if (c.description.isNotEmpty()) {
                Spacer(Modifier.height(if (tvFilm) 4.dp else 12.dp))
                Surface(
                    onClick = { expanded = !expanded },
                    modifier = Modifier
                        .focusProperties { down = if (!tvFilm && onReviews != null) reviewsFocus else playFocus }
                        .onTouchClick({ expanded = !expanded }),
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color(0x22FFFFFF)),
                    border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(1.dp, Color(0x55FFFFFF)))),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                ) {
                    Text(
                        c.description, style = MaterialTheme.typography.bodyLarge, color = Palette.Text.copy(alpha = 0.9f),
                        maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                        modifier = if (tvFilm) Modifier.padding(vertical = 6.dp) else Modifier.padding(8.dp),
                    )
                }
            }

            if (tvFilm) {
                Spacer(Modifier.height(20.dp))
                val lists = container.backend.watchLists
                var adding by remember(c.id) { mutableStateOf(false) }
                TvFilmActions(
                    state, playFocus, reviewsFocus, aiFocus, onPlay, onStatus,
                    onList = if (lists != null) ({ adding = true }) else null,
                    onRating, reviewCount, onReviews, onAi, chooseAi, onMono, onRefresh,
                )
                if (adding && lists != null) AddToListDialog(lists, c, null) { adding = false }
                return@Column
            }

            state.playProgress?.takeIf { it.positionSec > 0 && it.durationSec > 0 }?.let { wp ->
                Spacer(Modifier.height(12.dp))
                val label = (if (wp.seasonNum > 0) "Сезон ${wp.seasonNum}, серия ${wp.episodeNum} — " else "") +
                    "${formatTime(wp.positionSec)} / ${formatTime(wp.durationSec)}"
                Text(label, style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim)
                Spacer(Modifier.height(6.dp))
                Box(Modifier.width(360.dp).height(4.dp).background(Color(0x33FFFFFF), RoundedCornerShape(2.dp))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((wp.positionSec.toFloat() / wp.durationSec).coerceIn(0f, 1f)).background(Palette.Accent, RoundedCornerShape(2.dp)))
                }
            }

            Spacer(Modifier.height(if (compact) 12.dp else 20.dp))
            FlowRow(
                Modifier.focusRestorer { playFocus },
                horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DetailButton(
                    label = "▶  ${state.playLabel}", onClick = onPlay, color = Palette.Accent,
                    modifier = Modifier.focusRequester(playFocus),
                )
                if (onVersions != null) ActionButton("Выбрать версию", onClick = onVersions)
                if (onReviews != null || onAi != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (onReviews != null) ReviewsButton(reviewCount, onReviews, Modifier.focusRequester(reviewsFocus))
                        if (onAi != null) AiButton(onAi, Modifier.focusRequester(aiFocus), chooseAi)
                    }
                }
                ActionButton(STATUS_LABELS[c.libraryStatus] ?: "+ В библиотеку", onClick = onStatus, active = c.libraryStatus.isNotEmpty())
                AddToListButton(card = c)
                ActionButton(if (state.mono) "🔊 Моно: вкл" else "🔊 Моно", onClick = onMono, active = state.mono)
                if (c.watchProgress != null) ActionButton("✕ Сбросить", onClick = onReset)
                if (compact) {
                    IconButton(onClick = onRefresh, modifier = Modifier.size(40.dp).onTouchClick(onRefresh)) {
                        Icon(Icons.Filled.Refresh, "Обновить карточку", Modifier.size(19.dp))
                    }
                } else ActionButton("⟳", onClick = onRefresh)
            }
            if (state.step == null) FilmDetailActions(c, onFilm)
            else ListStepInfo(state.step)
            Spacer(Modifier.height(14.dp))
            FlowRow(
                Modifier.focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "Оценка:", style = MaterialTheme.typography.titleMedium, color = Palette.TextDim,
                    modifier = Modifier.align(Alignment.CenterVertically).padding(end = 6.dp),
                )
                for (i in 1..10) {
                    DetailButton(
                        label = i.toString(), onClick = { onRating(i) },
                        color = if ((c.libraryRating ?: 0) >= i) Palette.Purple else Palette.Card,
                        rating = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun ListStepInfo(step: WatchStep) {
    Spacer(Modifier.height(10.dp))
    if (step.current.item.note.isNotBlank()) {
        Text(step.current.item.note, style = MaterialTheme.typography.bodyLarge, color = Palette.Gold)
    }
    step.next?.let { next ->
        Text("Далее по списку — ${next.item.label}", color = Palette.TextDim,
            style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Кнопки первого кадра: одно изменение масштаба, без отдельных слоёв для цвета и рамки. */
@Composable
private fun DetailButton(
    label: String,
    onClick: () -> Unit,
    color: Color,
    modifier: Modifier = Modifier,
    rating: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val scale = animateFloatAsState(
        if (!focused) 1f else if (rating) 1.1f else 1.06f,
        animationSpec = tween(110),
        label = "detailFocus",
    )
    Box(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .background(if (focused) Color.White else color, CircleShape)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .then(
                if (rating) Modifier.size(40.dp)
                else Modifier.defaultMinSize(minWidth = 58.dp, minHeight = 40.dp).padding(ButtonDefaults.ContentPadding),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = if (rating) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
            color = if (focused) Color.Black else Color.White,
        )
    }
}

@Composable
internal fun EpisodesRow(
    c: ContentDto,
    season: SeasonDto,
    target: EpisodeDto?,
    onPlay: (EpisodeDto) -> Unit,
) = key(season.id, season.folderIndex) {
    // У каждого сезона свой LazyRow. Иначе focusRestorer при возврате к сериям
    // повторно освобождает уже удалённую карточку предыдущего сезона.
    val targetIdx = season.episodes.indexOfFirst { it.id == target?.id }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (targetIdx - 1).coerceAtLeast(0))
    LaunchedEffect(target?.id) { listState.scrollToItem((targetIdx - 1).coerceAtLeast(0)) }
    val defaultFocus = remember { FocusRequester() }
    PivotScroll(Insets.Horizontal) {
        LazyRow(
            state = listState,
            modifier = Modifier.padding(top = 20.dp).focusRestorer { defaultFocus },
            contentPadding = PaddingValues(horizontal = Insets.Horizontal, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            itemsIndexed(season.episodes, key = { _, e -> e.id }) { i, e ->
                EpisodeTile(
                    e,
                    isFilm = c.isFilm,
                    title = if (c.isFilm) "Версия ${i + 1}" else e.episodeLabel(i + 1),
                    current = e.id == target?.id,
                    onClick = { onPlay(e) },
                    modifier = if (i == targetIdx) Modifier.focusRequester(defaultFocus) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun EpisodeTile(e: EpisodeDto, isFilm: Boolean, title: String, current: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.width(240.dp).height(118.dp).onTouchClick(onClick),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (current) Palette.CardFocused else Palette.Card,
            contentColor = Palette.Text,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (current) Border(BorderStroke(2.dp, Palette.Accent)) else Border.None,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, modifier = Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge,
                        maxLines = if (isFilm) 1 else 2, overflow = TextOverflow.Ellipsis)
                    if (e.watched) Text("  ✓", style = MaterialTheme.typography.titleLarge, color = Palette.Accent)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    listOf(e.quality, e.translation, e.fileSize).filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.alpha(0.75f),
                )
            }
            if (e.durationSec > 0 && ProgressLogic.startPosition(e, null, isFilm) > 0L) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x33FFFFFF))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(e.positionSec.toFloat() / e.durationSec).background(Palette.Accent))
                }
            }
        }
    }
}

@Composable
private fun SkipInfo(season: SeasonDto, onEdit: () -> Unit) {
    val seg = season.skipSegment
    val text = if (seg == null || (seg.introEndSec == 0 && seg.outroOffsetSec == 0)) {
        "Заставка сезона не размечена — разметить можно в плеере (↓) или здесь"
    } else buildList {
        if (seg.introEndSec > 0) add("заставка ${formatTime(seg.introStartSec)}–${formatTime(seg.introEndSec)}")
        if (seg.outroOffsetSec > 0) add("титры за ${formatTime(seg.outroOffsetSec)} до конца")
    }.joinToString(", ").replaceFirstChar { it.uppercase() }
    Row(
        Modifier.padding(horizontal = Insets.Horizontal, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Palette.TextDim)
        ActionButton("Изменить", onClick = onEdit)
    }
}

@Composable
private fun StatusMenu(current: String, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocusWhenReady() }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(360.dp).background(Palette.Surface, RoundedCornerShape(16.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val options = STATUS_LABELS.entries.map { it.key to it.value } + (null to "− Убрать")
            options.forEachIndexed { i, (value, label) ->
                val isCurrent = value == current || (value == null && current.isEmpty())
                Surface(
                    onClick = { onPick(value) },
                    modifier = Modifier.fillMaxWidth().then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .onTouchClick({ onPick(value) }),
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isCurrent && value != null) Palette.AccentDim else Palette.Card,
                        contentColor = Palette.Text,
                        focusedContainerColor = Color.White,
                        focusedContentColor = Color.Black,
                    ),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
                ) {
                    Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
                }
            }
        }
    }
}

@Composable
private fun SkipEditorDialog(season: SeasonDto, onSave: (Int, Int, Int) -> Unit, onDismiss: () -> Unit) {
    if (LocalPhone.current) {
        PhoneSkipEditor(season, onSave, onDismiss)
        return
    }
    val tablet = !isTelevision()
    val seg = season.skipSegment
    var start by remember { mutableStateOf(seg?.introStartSec ?: 0) }
    var end by remember { mutableStateOf(seg?.introEndSec ?: 0) }
    var outro by remember { mutableStateOf(seg?.outroOffsetSec ?: 0) }
    var editing by remember { mutableStateOf(-1) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocusWhenReady() }
    Dialog(onDismissRequest = { if (editing >= 0) editing = -1 else onDismiss() }) {
        Column(
            Modifier.width(620.dp).background(Palette.Surface, RoundedCornerShape(16.dp)).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Заставка: ${season.title.ifEmpty { "сезон ${season.seasonNum}" }}", style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
            Text(
                if (tablet) "Кнопки − и + меняют время" else "Enter — изменить значение стрелками ←/→, Enter — готово",
                style = MaterialTheme.typography.bodyMedium, color = Palette.TextDim,
            )
            @Composable
            fun field(idx: Int, label: String, value: Int, set: (Int) -> Unit, mod: Modifier = Modifier) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = MaterialTheme.typography.titleMedium, color = Palette.Text, modifier = Modifier.width(260.dp))
                    Stepper(
                        value = value, onChange = set, format = ::formatTime, modifier = mod, step = 1, max = 3 * 3600,
                        editing = editing == idx, onEditingChange = { editing = if (it) idx else -1 },
                    )
                }
            }
            field(0, "Начало заставки", start, { start = it }, Modifier.focusRequester(first))
            field(1, "Конец заставки", end, { end = it })
            field(2, "Титры: за сколько до конца", outro, { outro = it })
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ActionButton("Сохранить", onClick = { onSave(minOf(start, end), maxOf(start, end), outro) }, primary = true)
                ActionButton("Сбросить", onClick = { onSave(0, 0, 0) })
                ActionButton("Отмена", onClick = onDismiss)
            }
        }
    }
}
