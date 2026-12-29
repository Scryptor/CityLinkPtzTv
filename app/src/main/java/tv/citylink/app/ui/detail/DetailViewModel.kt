package tv.citylink.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.LibraryRepository
import tv.citylink.app.data.ListPlayback
import tv.citylink.app.data.WatchStep
import tv.citylink.app.data.runCatchingApi
import tv.citylink.app.data.ProgressEvent
import tv.citylink.app.data.Result
import tv.citylink.app.data.SettingsStore
import tv.citylink.app.data.SkipRepository
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.WatchProgressDto
import tv.citylink.app.domain.EpisodeLogic
import tv.citylink.app.domain.ProgressLogic
import tv.citylink.app.ui.nav.Detail
import tv.citylink.app.ui.nav.resolveKey

data class DetailUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val content: ContentDto? = null,
    val step: WatchStep? = null,
    val seasonIndex: Int = 0,
    val playTarget: EpisodeDto? = null,
    val playLabel: String = "Смотреть",
    val mono: Boolean = false,
    val message: String? = null,
) {
    val showSeasonTabs: Boolean get() = (content?.seasons?.size ?: 0) > 1

    /** Фильм из одного файла — без списка; несколько файлов фильма — «версии». */
    val showEpisodes: Boolean get() = (content?.seasons?.sumOf { it.episodes.size } ?: 0) > 1
}

/** 754 → "12:34", 3723 → "1:02:03". */
fun formatTime(sec: Int): String {
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun EpisodeDto.code(): String = "S${seasonNum}E${episodeNum}"

class DetailViewModel(
    private val route: Detail,
    private val contentRepo: ContentRepository,
    private val library: LibraryRepository,
    private val watch: WatchRepository,
    private val skip: SkipRepository,
    private val settings: SettingsStore,
    private val pendingResolve: MutableMap<String, ContentDto>,
    private val lists: ListPlayback? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    private var monoJob: Job? = null

    init {
        viewModelScope.launch {
            watch.events.collect { ev -> if (ev.contentId == _state.value.content?.id) applyProgress(ev) }
        }
        load()
    }

    fun retry() = load()

    private fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val r = if (route.listEntryId > 0) {
                loadListEntry()
            } else if (route.id > 0) {
                contentRepo.detail(route.id)
            } else {
                val key = resolveKey(route.sourceSite, route.sourceId)
                val card = pendingResolve[key] ?: ContentDto(sourceSite = route.sourceSite, sourceId = route.sourceId)
                contentRepo.resolve(card).also { if (it is Result.Ok) pendingResolve.remove(key) }
            }
            when (r) {
                is Result.Ok -> {
                    setContent(r.value, resetSeason = true)
                    _state.update { it.copy(loading = false) }
                    observeMono(r.value.id)
                    if (route.searchQuery.isNotBlank()) {
                        settings.searchHistory.record(r.value, route.searchQuery, route.searchType)
                    }
                }
                is Result.Err -> _state.update { it.copy(loading = false, error = r.message) }
            }
        }
    }

    private suspend fun loadListEntry(): Result<ContentDto> {
        val unavailable = Result.Err("Пункт списка сейчас недоступен. Проверьте фильм или сезон в каталоге.")
        val service = lists ?: return unavailable
        val result = runCatchingApi {
            val step = service.step(route.listEntryId) ?: return@runCatchingApi null
            val content = service.open(step.current.item)?.let(step::scope) ?: return@runCatchingApi null
            _state.update { it.copy(step = step) }
            content
        }
        return when (result) {
            is Result.Err -> result
            is Result.Ok -> result.value?.let { Result.Ok(it) } ?: unavailable
        }
    }

    private fun observeMono(contentId: Int) {
        monoJob?.cancel()
        monoJob = viewModelScope.launch {
            settings.monoFor(contentId).collect { on -> _state.update { it.copy(mono = on) } }
        }
    }

    private fun setContent(card: ContentDto, resetSeason: Boolean) {
        val step = _state.value.step
        val c = if (step == null) card else step.scope(card) ?: return toast("Выбранный сезон недоступен")
        val target = EpisodeLogic.firstToPlay(c)
        _state.update { s ->
            s.copy(
                content = c,
                playTarget = target,
                playLabel = playLabel(c, target),
                seasonIndex = if (resetSeason) EpisodeLogic.initialSeasonIndex(c) else s.seasonIndex.coerceIn(0, (c.seasons.size - 1).coerceAtLeast(0)),
            )
        }
    }

    private fun playLabel(c: ContentDto, target: EpisodeDto?): String {
        if (target == null) return "Нет видео"
        val start = (ProgressLogic.startPosition(target, c.watchProgress, c.isFilm) / 1000).toInt()
        return when {
            c.isFilm || !EpisodeLogic.isSeries(c) -> if (start > 0) "Продолжить (${formatTime(start)})" else "Смотреть"
            start > 0 -> "Продолжить ${target.code()} (${formatTime(start)})"
            else -> "Смотреть ${target.code()}"
        }
    }

    /** Плеер сохранил прогресс — обновить локально без перезапроса (аналог onPlayerClosed веба). */
    private fun applyProgress(ev: ProgressEvent) {
        val c = _state.value.content ?: return
        val finished = ev.filmCompleted ?: ProgressLogic.isFinished(ev.positionSec, ev.durationSec)
        val filmFinished = c.isFilm && finished
        val seasons = c.seasons.map { s ->
            s.copy(
                latestProgress = if (filmFinished) null else s.latestProgress,
                episodes = s.episodes.map { e ->
                    when {
                        e.id != ev.episodeId && !filmFinished -> e
                        finished -> e.copy(watched = e.watched || e.id == ev.episodeId, positionSec = 0, durationSec = 0)
                        else -> e.copy(positionSec = ev.positionSec, durationSec = ev.durationSec)
                    }
                },
            )
        }
        var updated = c.copy(seasons = seasons)
        val ep = EpisodeLogic.ordered(updated).firstOrNull { it.id == ev.episodeId }
        val wp = if (finished) {
            EpisodeLogic.next(updated, ev.episodeId)?.let { WatchProgressDto(episodeId = it.id, seasonNum = it.seasonNum, episodeNum = it.episodeNum) }
        } else {
            WatchProgressDto(
                episodeId = ev.episodeId, positionSec = ev.positionSec, durationSec = ev.durationSec,
                seasonNum = ep?.seasonNum ?: 0, episodeNum = ep?.episodeNum ?: 0,
            )
        }
        updated = updated.copy(
            watchProgress = wp,
            libraryStatus = ev.libraryStatus
                ?: if (updated.libraryStatus.isEmpty() && ev.positionSec > 0) "watching" else updated.libraryStatus,
        )
        setContent(updated, resetSeason = true)
    }

    fun selectSeason(i: Int) = _state.update { it.copy(seasonIndex = i) }

    /** null — убрать из библиотеки. */
    fun setStatus(status: String?) {
        val c = _state.value.content ?: return
        viewModelScope.launch {
            val r = if (status == null) library.remove(c.id) else library.setStatus(c.id, status)
            if (r is Result.Ok) mutate {
                if (status == null) it.copy(libraryStatus = "", libraryRating = null) else it.copy(libraryStatus = status)
            } else toast((r as Result.Err).message)
        }
    }

    /** Повторный выбор той же оценки — снять её. */
    fun setRating(rating: Int) {
        val c = _state.value.content ?: return
        val newRating = if (c.libraryRating == rating) 0 else rating
        viewModelScope.launch {
            when (val r = library.setRating(c.id, newRating)) {
                is Result.Ok -> mutate {
                    it.copy(
                        libraryRating = newRating.takeIf { v -> v > 0 },
                        libraryStatus = it.libraryStatus.ifEmpty { "watching" },
                    )
                }
                is Result.Err -> toast(r.message)
            }
        }
    }

    /** Для отдельного сезона другие пункты того же сериала остаются нетронутыми. */
    fun resetProgress() {
        val c = _state.value.content ?: return
        viewModelScope.launch {
            val season = _state.value.step?.current?.item?.season
            val r = if (season == null) watch.dismiss(c.id) else try {
                (lists ?: return@launch toast("Список недоступен")).resetSeason(c.id, season)
                Result.Ok(Unit)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                Result.Err("Не удалось сбросить прогресс сезона")
            }
            when (r) {
                is Result.Ok -> {
                    val cleared = c.copy(
                        watchProgress = null,
                        seasons = c.seasons.map { s -> s.copy(episodes = s.episodes.map { it.copy(positionSec = 0, durationSec = 0) }) },
                    )
                    setContent(cleared, resetSeason = true)
                }
                is Result.Err -> toast(r.message)
            }
        }
    }

    fun refresh() {
        val c = _state.value.content ?: return
        viewModelScope.launch {
            when (val r = contentRepo.refresh(c.id)) {
                is Result.Ok -> { setContent(r.value, resetSeason = false); toast("Обновлено") }
                is Result.Err -> toast(r.message)
            }
        }
    }

    fun toggleMono() {
        val c = _state.value.content ?: return
        val on = !_state.value.mono
        _state.update { it.copy(mono = on) }
        viewModelScope.launch { settings.setMono(c.id, on) }
    }

    fun saveSkip(seasonId: Int, introStart: Int, introEnd: Int, outroOffset: Int) {
        viewModelScope.launch {
            when (val r = skip.save(seasonId, introStart, introEnd, outroOffset)) {
                is Result.Ok -> {
                    val cleared = introStart == 0 && introEnd == 0 && outroOffset == 0
                    mutate { c ->
                        c.copy(seasons = c.seasons.map { s ->
                            if (s.id == seasonId) s.copy(skipSegment = if (cleared) null else r.value) else s
                        })
                    }
                }
                is Result.Err -> toast("Ошибка сохранения")
            }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun toast(msg: String) = _state.update { it.copy(message = msg) }

    private fun mutate(f: (ContentDto) -> ContentDto) {
        val c = _state.value.content ?: return
        setContent(f(c), resetSeason = false)
    }
}
