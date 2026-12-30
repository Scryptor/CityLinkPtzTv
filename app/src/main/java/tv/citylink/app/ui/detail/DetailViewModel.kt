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

    /** Полоса под кнопкой относится к выбранной серии, даже если последним смотрели другой сезон. */
    val playProgress: WatchProgressDto?
        get() {
            val target = playTarget ?: return null
            val card = content ?: return null
            return card.watchProgress?.takeIf { card.isFilm || it.episodeId == target.id }
                ?: card.seasons.getOrNull(seasonIndex)?.latestProgress?.takeIf { it.episodeId == target.id }
                ?: target.takeIf { it.positionSec > 0 }?.let {
                    WatchProgressDto(card.id, it.id, it.positionSec, it.durationSec,
                        seasonNum = it.seasonNum, episodeNum = it.episodeNum)
                }
        }

    val showEpisodes: Boolean get() = content != null && !content.isFilm && content.seasons.sumOf { it.episodes.size } > 1

    /** Порядок файлов из карточки совпадает с выбором в плеере. Счётчик каталога может устареть. */
    val filmVersions = if (content?.isFilm == true) {
        content.seasons.flatMap { it.episodes }.distinctBy { it.id }
    } else emptyList()

    val filmResumeSec = if (content?.isFilm == true && playTarget != null) {
        (ProgressLogic.startPosition(playTarget, content.watchProgress, isFilm = true) / 1000).toInt()
    } else 0

    val canChangeVersion: Boolean get() = filmVersions.size > 1 && filmResumeSec > 0

    val askForVersion: Boolean get() = filmVersions.size > 1 && playTarget != null && !canChangeVersion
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
        _state.update { s ->
            val previous = if (resetSeason || c.isFilm) null else s.content?.seasons?.getOrNull(s.seasonIndex)
            val selected = previous?.let { old ->
                c.seasons.indexOfFirst { it.seasonNum == old.seasonNum && it.folderIndex == old.folderIndex }
                    .takeIf { it >= 0 }
            }
            s.withSelection(c, selected)
        }
    }

    private fun DetailUiState.withSelection(c: ContentDto, selected: Int?): DetailUiState {
        val season = selected?.let { c.seasons.getOrNull(it) }
        val target = if (season == null) EpisodeLogic.firstToPlay(c) else EpisodeLogic.firstInSeason(c, season)
        return copy(
            content = c,
            playTarget = target,
            playLabel = playLabel(c, target),
            seasonIndex = selected ?: target?.let { EpisodeLogic.seasonIndexOf(c, it.id) } ?: 0,
        )
    }

    private fun playLabel(c: ContentDto, target: EpisodeDto?): String {
        if (target == null) return "Нет видео"
        val start = (ProgressLogic.startPosition(target, c.watchProgress, c.isFilm) / 1000).toInt()
        val label = when {
            c.isFilm || !EpisodeLogic.isSeries(c) -> ""
            target.seasonNum == 0 && target.episodeNum == 0 -> {
                val season = c.seasons[EpisodeLogic.seasonIndexOf(c, target.id)]
                " выпуск ${season.episodes.indexOfFirst { it.id == target.id } + 1}"
            }
            else -> " ${target.code()}"
        }
        return if (start > 0) "Продолжить$label (${formatTime(start)})" else "Смотреть$label"
    }

    /** Плеер сохранил прогресс — обновить локально без перезапроса (аналог onPlayerClosed веба). */
    private suspend fun applyProgress(ev: ProgressEvent) {
        val c = _state.value.content ?: return
        val finished = ev.filmCompleted ?: ProgressLogic.isFinished(ev.positionSec, ev.durationSec)
        val ep = c.seasons.firstNotNullOfOrNull { season -> season.episodes.firstOrNull { it.id == ev.episodeId } }
            ?: return
        val next = when {
            !finished -> ep
            ep.seasonNum == 0 -> EpisodeLogic.nextUnwatched(c, ep.id)
            else -> EpisodeLogic.next(c, ep.id)
        }
        val progress = next?.let {
            WatchProgressDto(
                contentId = c.id, episodeId = it.id, seasonNum = it.seasonNum, episodeNum = it.episodeNum,
                positionSec = if (finished) it.positionSec else ev.positionSec,
                durationSec = if (finished) it.durationSec else ev.durationSec,
            )
        }
        val filmFinished = c.isFilm && finished
        val seasons = c.seasons.map { s ->
            val previous = c.watchProgress?.takeIf { p -> s.episodes.any { it.id == p.episodeId } } ?: s.latestProgress
            val latest = when {
                filmFinished -> null
                progress != null && s.episodes.any { it.id == progress.episodeId } -> progress
                previous?.episodeId == ep.id -> null
                else -> previous
            }
            s.copy(
                latestProgress = latest,
                episodes = s.episodes.map { e ->
                    when {
                        e.id != ep.id && !filmFinished -> e
                        finished -> e.copy(watched = e.watched || e.id == ep.id, positionSec = 0, durationSec = 0)
                        else -> e.copy(positionSec = ev.positionSec, durationSec = ev.durationSec)
                    }
                },
            )
        }
        // После последнего бонуса возвращаемся к начатой основной истории.
        val restored = if (finished && ep.seasonNum == 0 && progress == null) {
            val started = seasons.filter { it.seasonNum > 0 }.mapNotNull { it.latestProgress }
            if (started.size <= 1) started.firstOrNull() else {
                // Порядок сезонов не говорит, какой из них смотрели последним.
                val latest = watch.progressFor(listOf(c.id))[c.id]
                if (_state.value.content !== c) return
                started.firstOrNull { it.episodeId == latest?.episodeId } ?: started.first()
            }
        } else null
        val updated = c.copy(
            seasons = seasons,
            watchProgress = progress ?: restored,
            libraryStatus = ev.libraryStatus
                ?: if (c.libraryStatus.isEmpty() && ev.positionSec > 0) "watching" else c.libraryStatus,
        )
        setContent(updated, resetSeason = true)
    }

    fun selectSeason(i: Int) = _state.update { s ->
        val card = s.content ?: return@update s
        if (i in card.seasons.indices) s.withSelection(card, i) else s
    }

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
                        seasons = c.seasons.map { s -> s.copy(latestProgress = null, episodes = s.episodes.map { it.copy(positionSec = 0, durationSec = 0) }) },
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
