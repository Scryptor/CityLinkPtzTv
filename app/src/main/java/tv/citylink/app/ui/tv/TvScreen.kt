package tv.citylink.app.ui.tv

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import tv.citylink.app.data.SettingsStore
import tv.citylink.app.tv.TvChannel
import tv.citylink.app.tv.TvGuideRepository
import tv.citylink.app.tv.TvGuides
import tv.citylink.app.tv.TvPlaylistRepository
import tv.citylink.app.tv.TvProgramme
import tv.citylink.app.tv.tvGuideZone
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.nav.TvWatch
import java.io.IOException
import java.time.Instant
import java.time.LocalDate

internal class TvViewModel(
    private val repository: TvPlaylistRepository,
    private val guideRepository: TvGuideRepository,
    private val settings: SettingsStore,
) : ViewModel() {
    private var refreshJob: Job? = null
    private var lastRefresh: Long? = null
    private var restoredUrl: String? = null
    private var guideJob: Job? = null
    private var lastGuideCheck: Long? = null
    private var lastGuideDate: LocalDate? = null

    var channels by mutableStateOf(emptyList<TvChannel>())
        private set
    var category by mutableStateOf<String?>(null)
        private set
    var focusedUrl by mutableStateOf<String?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    var guide by mutableStateOf<TvGuides?>(null)
        private set
    var guideLoading by mutableStateOf(true)
        private set

    val preview = settings.tvPreview().catch { if (it is IOException) emit(false) else throw it }

    fun load(force: Boolean = false) {
        if (refreshJob?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        val previous = lastRefresh
        if (!force && previous != null && now - previous < 15 * 60_000) return
        lastRefresh = now
        refreshJob = viewModelScope.launch {
            failed = false
            if (channels.isEmpty()) {
                restoredUrl = try {
                    settings.lastTvChannel()
                } catch (_: IOException) {
                    null
                }
                update(repository.cached())
            }
            val fresh = repository.refresh()
            if (fresh != null) update(fresh) else failed = true
        }
    }

    fun selectCategory(value: String) {
        category = value
    }

    fun selectChannel(channel: TvChannel) {
        focusedUrl = channel.url
    }

    fun loadGuide() {
        if (guideJob?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        val today = LocalDate.now(tvGuideZone)
        val previous = lastGuideCheck
        if (lastGuideDate == today && previous != null && now - previous < 15 * 60_000) return
        lastGuideCheck = now
        lastGuideDate = today
        guideJob = viewModelScope.launch {
            guideRepository.updates(guide).collect { guide = it }
            guideLoading = false
        }
    }

    fun setPreview(enabled: Boolean) {
        viewModelScope.launch {
            try {
                settings.setTvPreview(enabled)
            } catch (_: IOException) {
                // Сохраняем последнее доступное значение.
            }
        }
    }

    fun rememberChannel(channel: TvChannel) {
        selectChannel(channel)
        viewModelScope.launch {
            try {
                settings.setLastTvChannel(channel.url)
            } catch (_: IOException) {
                // В текущем сеансе фокус уже запомнен.
            }
        }
    }

    private fun update(list: List<TvChannel>) {
        if (list.isEmpty()) return
        val initial = channels.isEmpty()
        val restored = list.find { it.url == restoredUrl }
        if (initial) focusedUrl = restored?.url
        if (list.none { it.category == category }) category = restored?.category ?: list.first().category
        channels = list
    }
}

@Composable
internal fun tvViewModel(entry: NavBackStackEntry): TvViewModel {
    val container = LocalAppContainer.current
    return viewModel(viewModelStoreOwner = entry) {
        TvViewModel(checkNotNull(container.tv), checkNotNull(container.tvGuide), container.settings)
    }
}

@Composable
internal fun TvScreen(nav: NavHostController, entry: NavBackStackEntry) {
    val vm = tvViewModel(entry)
    LaunchedEffect(vm) {
        vm.load()
        vm.loadGuide()
    }
    when {
        vm.channels.isEmpty() && vm.failed -> TvLoadError { vm.load(force = true) }
        vm.channels.isEmpty() -> TvLoading()
        else -> {
            val channels = vm.channels
            val logos = rememberTvLogos()
            val layoutScale = (LocalConfiguration.current.screenWidthDp / 1280f).coerceIn(1f, 1.16f)
            val previewEnabled by vm.preview.collectAsState(initial = true)
            val lifecycle by entry.lifecycle.currentStateFlow.collectAsState()
            var now by remember { mutableStateOf(Instant.now()) }
            val categories = remember(channels) { channels.map(TvChannel::category).distinct() }
            val category = vm.category
            val visible = remember(channels, category) { channels.filter { it.category == category } }
            var inspectedUrl by remember(category, vm.focusedUrl) {
                mutableStateOf(visible.find { it.url == vm.focusedUrl }?.url ?: visible.firstOrNull()?.url)
            }
            var touchSelectedUrl by remember(category, vm.focusedUrl) { mutableStateOf<String?>(null) }
            val inspectedChannel = visible.find { it.url == inspectedUrl } ?: visible.firstOrNull()
            val openChannel: (TvChannel) -> Unit = { channel ->
                vm.selectChannel(channel)
                nav.navigate(TvWatch(channel.category, channel.url)) { launchSingleTop = true }
            }
            LaunchedEffect(vm, lifecycle) {
                if (lifecycle != Lifecycle.State.RESUMED) return@LaunchedEffect
                while (true) {
                    now = Instant.now()
                    vm.loadGuide()
                    delay(20_000)
                }
            }
            Column(Modifier.fillMaxSize().tvBackdrop().padding(horizontal = 18.dp * layoutScale, vertical = 14.dp)) {
                Text("ТВ", style = MaterialTheme.typography.headlineMedium, color = TvColors.Text)
                if (vm.failed) {
                    Text("Показан сохранённый список каналов", color = TvColors.Muted)
                }
                BoxWithConstraints(Modifier.weight(1f).padding(top = 8.dp)) {
                    val compact = maxWidth < 740.dp
                    Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 19.dp * layoutScale)) {
                        val categoryState = rememberLazyListState()
                        val categoryFocus = remember { FocusRequester() }
                        val scope = rememberCoroutineScope()
                        val categoryIndex = categories.indexOf(category)
                        LaunchedEffect(categories, category) {
                            if (categoryIndex >= 0 && categoryState.layoutInfo.visibleItemsInfo.none { it.index == categoryIndex }) {
                                categoryState.scrollToItem(categoryIndex)
                            }
                        }
                        LazyColumn(
                            modifier = Modifier.width(if (compact) 126.dp else 204.dp * layoutScale).fillMaxHeight(),
                            state = categoryState,
                            contentPadding = PaddingValues(vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.5.dp * layoutScale),
                        ) {
                            items(categories, key = { it }) { item ->
                                val selected = item == category
                                TvCategoryTile(
                                    item, selected, compact, 46.dp * layoutScale,
                                    modifier = if (selected) Modifier.focusRequester(categoryFocus) else Modifier,
                                ) {
                                    vm.selectCategory(item)
                                }
                            }
                        }
                        TvChannelList(
                            visible, vm.focusedUrl,
                            Modifier.weight(1f).onPreviewKeyEvent { event ->
                                if (event.key != Key.DirectionLeft || event.type != KeyEventType.KeyDown || categoryIndex < 0) {
                                    return@onPreviewKeyEvent false
                                }
                                if (event.nativeKeyEvent.repeatCount == 0) scope.launch {
                                    if (categoryState.layoutInfo.visibleItemsInfo.none { it.index == categoryIndex }) {
                                        categoryState.scrollToItem(categoryIndex)
                                    }
                                    categoryFocus.requestFocusWhenReady()
                                }
                                true
                            },
                            logos = logos,
                            layoutScale = layoutScale,
                            onFocused = { channel ->
                                if (touchSelectedUrl != channel.url) touchSelectedUrl = null
                                inspectedUrl = channel.url
                            },
                            touchSelectedUrl = touchSelectedUrl,
                            onTap = { channel ->
                                if (touchSelectedUrl == channel.url) {
                                    openChannel(channel)
                                } else {
                                    touchSelectedUrl = channel.url
                                    inspectedUrl = channel.url
                                }
                            },
                            currentProgramme = { vm.guide?.schedule(it, now)?.current },
                            now = now,
                            onSelect = openChannel,
                        )
                        if (inspectedChannel != null) {
                            TvGuidePanel(
                                channel = inspectedChannel,
                                logos = logos,
                                schedule = vm.guide?.schedule(inspectedChannel, now),
                                loading = vm.guideLoading,
                                now = now,
                                previewEnabled = previewEnabled,
                                active = lifecycle == Lifecycle.State.RESUMED,
                                onTogglePreview = { vm.setPreview(!previewEnabled) },
                                modifier = Modifier.weight(if (compact) 1.05f else 1.45f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TvChannelList(
    channels: List<TvChannel>,
    focusedUrl: String?,
    modifier: Modifier = Modifier,
    logos: Set<String> = rememberTvLogos(),
    layoutScale: Float = 1f,
    onFocused: (TvChannel) -> Unit = {},
    touchSelectedUrl: String? = null,
    onTap: ((TvChannel) -> Unit)? = null,
    currentProgramme: ((TvChannel) -> TvProgramme?)? = null,
    now: Instant = Instant.EPOCH,
    onSelect: (TvChannel) -> Unit,
) {
    val listState = rememberLazyListState()
    val requester = remember { FocusRequester() }
    val focusIndex = remember(channels, focusedUrl) { channels.indexOfFirst { it.url == focusedUrl }.coerceAtLeast(0) }
    val focusUrl = channels.getOrNull(focusIndex)?.url
    LaunchedEffect(focusUrl, focusIndex) {
        if (focusUrl != null) {
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == focusIndex }) {
                listState.scrollToItem(focusIndex)
            }
            requester.requestFocusWhenReady()
        }
    }
    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp * layoutScale),
    ) {
        items(channels, key = { it.url }) { channel ->
            val touchFocus = if (onTap != null) remember { FocusRequester() } else null
            val initialFocus = if (channel.url == focusUrl) Modifier.focusRequester(requester) else Modifier
            val focus = if (touchFocus != null) initialFocus.focusRequester(touchFocus) else initialFocus
            val programme = currentProgramme?.invoke(channel)
            val touchSelected = channel.url == touchSelectedUrl
            TvChannelTile(
                channel = channel,
                logos = logos,
                programme = programme,
                now = now,
                minHeight = if (currentProgramme != null) 52.dp * layoutScale else 44.dp,
                selected = onTap == null && channel.url == focusedUrl,
                modifier = focus.onFocusChanged { if (it.isFocused) onFocused(channel) },
                showPlay = touchSelected,
                onTap = onTap?.let { tap ->
                    {
                        touchFocus?.requestFocus()
                        tap(channel)
                    }
                },
                onClick = { onSelect(channel) },
            )
        }
    }
}

@Composable
private fun TvLoadError(onRetry: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocusWhenReady() }
    Column(
        Modifier.fillMaxSize().tvBackdrop().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Не удалось загрузить список каналов", style = MaterialTheme.typography.titleLarge, color = TvColors.Text)
        TvOption(Modifier.width(208.dp).focusRequester(focus), onClick = onRetry) {
            Text("Повторить", Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
}

@Composable
internal fun TvLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("Загружаем список каналов…", color = TvColors.Text)
    }
}
