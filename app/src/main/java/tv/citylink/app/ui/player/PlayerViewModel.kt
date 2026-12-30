package tv.citylink.app.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tv.citylink.app.data.AppSettings
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.Result
import tv.citylink.app.data.SkipMode
import tv.citylink.app.data.SkipRepository
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.data.FilmContinuation
import tv.citylink.app.data.FilmPart
import tv.citylink.app.data.ListPlayback
import tv.citylink.app.data.WatchStep
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.domain.EpisodeLogic
import tv.citylink.app.domain.FilmProgress
import tv.citylink.app.domain.ProgressLogic
import tv.citylink.app.domain.SeekAccel
import tv.citylink.app.domain.SkipAction
import tv.citylink.app.domain.SkipLogic
import tv.citylink.app.player.EngineError
import tv.citylink.app.player.EngineListener
import tv.citylink.app.player.EpisodeVoiceItem
import tv.citylink.app.player.EpisodeVoicePlayback
import tv.citylink.app.player.EpisodeVoiceState
import tv.citylink.app.player.EpisodeVoiceStatus
import tv.citylink.app.player.PlaybackEngine
import tv.citylink.app.player.ProgressSaver
import tv.citylink.app.domain.episodeLabel

enum class PlayerKey { LEFT, RIGHT, UP, DOWN, ENTER, BACK, PLAY_PAUSE, NEXT, PREV }

enum class PlayerButton(val label: String) {
    PREV("⏮"), PLAY_PAUSE("⏯"), NEXT("⏭"), EPISODES("☰ Серии"), MONO("🔊 Моно"), SPEED("1.0×"),
}

/** Панель эпизодов (↑ в плеере). */
data class PanelUi(val seasons: List<SeasonDto>, val seasonIndex: Int, val episodeIndex: Int, val currentEpisodeId: Int)

/** Режим разметки заставки (↓ в плеере). */
data class MarkUi(val step: MarkStep, val p1: Int, val p2: Int, val choice: MarkType, val positionSec: Int, val durationSec: Int)

data class CurrentVideo(val card: ContentDto, val episode: EpisodeDto)

data class PlayerUiState(
    val title: String = "",
    val subtitle: String = "",
    val currentVideo: CurrentVideo? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = false,
    val buffering: Boolean = true,
    val controlsVisible: Boolean = false,
    val focusedButton: PlayerButton? = null,
    val buttons: List<PlayerButton> = listOf(PlayerButton.PLAY_PAUSE),
    val error: String? = null,
    val countdown: Int? = null,
    val continuation: FilmContinuation? = null,
    val listOffer: WatchStep? = null,
    val filmExit: FilmExitPrompt? = null,
    val playNext: NextPlayback? = null,
    val seekTarget: Long? = null,
    val exit: Boolean = false,
    val isSeries: Boolean = false,
    val mono: Boolean = false,
    val speed: Float = 1f,
    val skipButton: String? = null,
    val panel: PanelUi? = null,
    val mark: MarkUi? = null,
) {
    val modalVisible: Boolean get() = filmExit != null || continuation != null || listOffer != null || error != null || countdown != null || panel != null || mark != null

    val speedLabel: String get() =
        if (speed % 1f == 0f) "%.1f".format(java.util.Locale.US, speed) else "%.2f".format(java.util.Locale.US, speed).trimEnd('0')
}

private val SPEEDS = listOf(1f, 1.25f, 1.5f, 0.75f)

class PlayerViewModel(
    private val contentId: Int,
    private val startEpisodeId: Int,
    private val contentRepo: ContentRepository,
    private val watch: WatchRepository,
    private val skip: SkipRepository,
    private val settings: StateFlow<AppSettings>,
    private val absolute: (String) -> String,
    val engine: PlaybackEngine,
    private val loadMono: suspend () -> Boolean = { false },
    private val saveMono: suspend (Boolean) -> Unit = {},
    /** Скоуп, переживающий экран: финальное сохранение в onCleared (вместо runBlocking на main). */
    private val flushScope: CoroutineScope? = null,
    private val voice: EpisodeVoiceState = EpisodeVoiceState.shared,
    private val nextFilm: suspend (ContentDto) -> FilmContinuation? = { null },
    private val listEntryId: Int = 0,
    private val lists: ListPlayback? = null,
    private val localFilms: Boolean = false,
    private val resolveFilm: suspend (FilmPart) -> ContentDto? = { null },
    private val poster: (ContentDto) -> String? = { null },
) : ViewModel() {
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var step: WatchStep? = null
    private var content: ContentDto? = null
    private var episode: EpisodeDto? = null
    private var monoOn = false

    private var proxyUrl: String? = null
    private var usingFallback = false
    private var decoderRetries = 0
    private var seekRepeat = 0
    private var touchSeeking = false
    // Только телефон приостанавливает незавершённую загрузку и автопереход в фоне.
    private val phoneVisible = MutableStateFlow(true)
    private var markRepeat = 0
    private var outroDone = false
    private var markWasPlaying = false
    private var skipAction: (() -> Unit)? = null
    private val mark = SkipMarkState()
    private var hideJob: Job? = null
    private var countdownJob: Job? = null
    private var leaving = false

    /** Идёт смена серии: старое видео ещё в движке — тики/снимки позиции игнорируются. */
    private var loading = false
    private var loadJob: Job? = null
    private var engineEpisodeId: Int? = null
    // До подготовки HLS длительность другой версии часто неизвестна.
    private var transferredFilmStartMs = 0L
    private val isCurrentEpisodeLoaded: Boolean
        get() = engineEpisodeId != null && engineEpisodeId == episode?.id
    private val voiceOwner = Any()
    private var voicePlayback: EpisodeVoicePlayback? = null

    /** Позиции серий в этом сеансе (id → мс): возврат к серии и повтор после ошибки. */
    private val sessionPositions = mutableMapOf<Int, Pair<Long, Long>>()

    private val saver = ProgressSaver(
        viewModelScope,
        intervalMs = { settings.value.saveIntervalMs.toLong() },
    ) { ep, pos, dur, filmCompleted ->
        val saved = watch.saveProgress(contentId, ep, pos, dur, filmCompleted) is Result.Ok
        if (saved && step != null && (filmCompleted ?: ProgressLogic.isFinished(pos, dur)) &&
            content?.let { EpisodeLogic.endsStory(it, ep) } == true
        ) {
            lists?.finish(listEntryId)
        }
        saved
    }

    private val seek = DeferredSeek(viewModelScope) { ms -> commitSeek(ms) }

    init {
        voice.claim(voiceOwner)
        engine.attach(object : EngineListener {
            override fun onBuffering(buffering: Boolean) {
                if (isCurrentEpisodeLoaded) _state.update { it.copy(buffering = buffering) }
            }
            override fun onPlayingChanged(playing: Boolean) {
                if (!isCurrentEpisodeLoaded) return
                if (playing) checkTransferredStart()
                if (playing && (!phoneVisible.value || _state.value.filmExit != null)) {
                    engine.pause()
                    return
                }
                _state.update { it.copy(playing = playing) }
                if (playing) {
                    publishVoiceStatus(EpisodeVoiceStatus.PLAYING)
                } else if (voicePlayback?.status == EpisodeVoiceStatus.PLAYING) {
                    publishVoiceStatus(EpisodeVoiceStatus.PAUSED)
                }
                if (playing) { decoderRetries = 0; scheduleHide() }
                else viewModelScope.launch { snapshot(false); saver.flush() }
            }
            override fun onEnded() {
                if (!isCurrentEpisodeLoaded || _state.value.filmExit != null || leaving) return
                if (checkTransferredStart()) engine.play() else handleEnded()
            }
            override fun onError(error: EngineError) {
                if (isCurrentEpisodeLoaded) handleError(error)
            }
            override fun onMediaNext() { next() }
            override fun onMediaPrev() { prev() }
        })
        viewModelScope.launch {
            monoOn = loadMono()
            if (monoOn) engine.setMono(true)
            _state.update { it.copy(mono = monoOn) }
            loadContent()
        }
    }

    private fun retryLoad() {
        _state.update { it.copy(error = null, buffering = true) }
        viewModelScope.launch { loadContent() }
    }

    private suspend fun loadContent() {
        when (val r = contentRepo.detail(contentId)) {
            is Result.Ok -> {
                val card = if (listEntryId > 0) {
                    step = lists?.step(listEntryId)
                    step?.scope(r.value) ?: return fail("Пункт списка недоступен")
                } else r.value
                val selected = EpisodeLogic.ordered(card).firstOrNull { it.id == startEpisodeId }
                if (listEntryId > 0 && startEpisodeId > 0 && selected == null) {
                    return fail("Выбранное видео больше недоступно. Откройте список ещё раз.")
                }
                if (card.isFilm && startEpisodeId > 0 && selected == null) {
                    return fail("Выбранная версия больше недоступна. Обновите карточку фильма.")
                }
                val ep = selected ?: EpisodeLogic.firstToPlay(card) ?: return fail("Нет видео")
                content = card
                if (step != null) lists?.start(listEntryId)
                playEpisode(ep, resume = true)
            }
            is Result.Err -> fail(r.message)
        }
    }

    // ---------- позиция, прогресс, заставки ----------

    /** Раз в ~секунду, пока экран виден (цикл живёт в PlayerScreen, а не здесь). */
    fun tick() {
        if (!phoneVisible.value || !isCurrentEpisodeLoaded || _state.value.filmExit != null) return
        _state.update { it.copy(positionMs = engine.positionMs, durationMs = engine.durationMs) }
        snapshot(engine.isPlaying)
        checkSkip()
    }

    /** Если сохранённая секунда оказалась за концом другого монтажа, начинаем его с начала. */
    private fun checkTransferredStart(): Boolean {
        val start = transferredFilmStartMs
        if (start <= 0 || engine.durationMs <= 0) return false
        transferredFilmStartMs = 0
        if (start < engine.durationMs) return false
        engine.seekTo(0)
        return true
    }

    private fun snapshot(playing: Boolean) {
        val ep = episode ?: return
        if (!isCurrentEpisodeLoaded || _state.value.filmExit != null) return
        if (checkTransferredStart() || transferredFilmStartMs > 0) return
        if (engine.positionMs > 0) sessionPositions[ep.id] = engine.positionMs to engine.durationMs
        recordPosition(ep.id, engine.positionMs, engine.durationMs, playing)
    }

    private fun recordPosition(id: Int, pos: Long, dur: Long, playing: Boolean) {
        val completed = if (localFilms && content?.isFilm == true) {
            ProgressLogic.filmProgress(pos, dur, settings.value) == FilmProgress.FINISHED
        } else null
        saver.onTick(id, (pos / 1000).toInt(), (dur / 1000).toInt(), playing, completed)
    }

    private fun currentSeason(): SeasonDto? {
        val c = content ?: return null
        val ep = episode ?: return null
        return c.seasons.firstOrNull { it.seasonNum == ep.seasonNum && it.folderIndex == ep.folderIndex }
    }

    private fun checkSkip() {
        val s = _state.value
        val c = content ?: return
        val ep = episode ?: return
        if (s.mark != null || s.panel != null || s.countdown != null || s.error != null) return
        val mode = settings.value.skipMode
        val action = SkipLogic.decide(
            engine.positionMs / 1000.0, engine.durationMs / 1000.0, currentSeason()?.skipSegment, mode,
            hasNext = EpisodeLogic.next(c, ep.id) != null, outroDone = outroDone,
        )
        val run: (() -> Unit)? = when (action) {
            is SkipAction.Intro -> { { engine.seekTo(action.toSec * 1000L); clearSkip() } }
            SkipAction.Outro -> { { outroDone = true; clearSkip(); next() } }
            SkipAction.None -> null
        }
        when {
            run == null -> clearSkip()
            mode == SkipMode.AUTO -> run()
            else -> {
                skipAction = run
                val label = if (action is SkipAction.Intro) "Пропустить заставку" else "Следующая серия"
                _state.update { it.copy(skipButton = label) }
            }
        }
    }

    private fun clearSkip() {
        skipAction = null
        if (_state.value.skipButton != null) _state.update { it.copy(skipButton = null) }
    }

    // ---------- эпизоды ----------

    private fun publishVoiceStatus(status: EpisodeVoiceStatus) {
        val snapshot = voicePlayback?.copy(status = status) ?: return
        voicePlayback = snapshot
        voice.publish(voiceOwner, snapshot)
    }

    private fun publishVoiceEpisode(c: ContentDto, ep: EpisodeDto) {
        fun item(episode: EpisodeDto) = EpisodeVoiceItem.from(c, episode, EpisodeLogic.isSupplementary(c, episode))
        val snapshot = EpisodeVoicePlayback(c.id, c.isFilm, item(ep), EpisodeLogic.next(c, ep.id)?.let(::item),
            EpisodeVoiceStatus.LOADING)
        voicePlayback = snapshot
        voice.publish(voiceOwner, snapshot)
    }

    /**
     * @param resume стартовать с сохранённой на сервере позиции
     * @param startOverride явная позиция (повтор после ошибки — с текущего места)
     */
    fun playEpisode(ep: EpisodeDto, resume: Boolean, startOverride: Long? = null) {
        val c = content ?: return
        countdownJob?.cancel()
        seek.cancel()
        touchSeeking = false
        _state.update { it.copy(seekTarget = null, playing = false) }
        // Смена озвучки в открытом плеере учитывает и перемотку после последнего сохранения.
        val switchingFile = c.isFilm && isCurrentEpisodeLoaded && episode?.id != ep.id
        val currentTime = if (switchingFile) engine.positionMs else null
        if (episode != null && !loading) snapshot(false)
        loadJob?.cancel()
        loading = true
        engineEpisodeId = null
        publishVoiceEpisode(c, ep)
        if (episode != null) engine.pause()
        loadJob = viewModelScope.launch {
            saver.flush()
            episode = ep
            usingFallback = false
            decoderRetries = 0
            outroDone = false
            clearSkip()
            val ordinal = currentSeason()?.episodes?.indexOfFirst { it.id == ep.id }?.plus(1) ?: 1
            val series = EpisodeLogic.isSeries(c)
            _state.update {
                it.copy(
                    title = c.title,
                    currentVideo = CurrentVideo(c, ep),
                    subtitle = if (series) ep.episodeLabel(ordinal, compact = true) else "",
                    isSeries = series,
                    buttons = buttonsFor(c),
                    error = null,
                    countdown = null,
                    buffering = true,
                    positionMs = 0,
                )
            }
            when (val r = watch.stream(ep.id)) {
                is Result.Ok -> {
                    proxyUrl = r.value.url.takeIf { it.isNotEmpty() }?.let(absolute)
                    val primary = r.value.directUrl.ifEmpty { proxyUrl.orEmpty() }
                    if (primary.isEmpty()) {
                        loading = false
                        return@launch fail("Нет ссылки на видео")
                    }
                    usingFallback = primary == proxyUrl
                    if (!phoneVisible.value) phoneVisible.first { it }
                    val start = startOverride ?: currentTime ?: startFor(ep, resume, c)
                    val transferred = switchingFile || (c.isFilm && c.watchProgress?.let { it.episodeId != ep.id } == true)
                    val position = if (transferred && ep.durationSec * 1000L in 1L..start) 0L else start
                    transferredFilmStartMs = if (transferred) position else 0L
                    engineEpisodeId = ep.id
                    loading = false
                    engine.load(primary, position)
                }
                is Result.Err -> {
                    loading = false
                    fail(if (r.code == 404) "Нет ссылки на видео" else r.message)
                }
            }
        }
    }

    private fun startFor(ep: EpisodeDto, resume: Boolean, c: ContentDto): Long {
        val film = localFilms && c.isFilm
        sessionPositions[ep.id]?.let { (pos, dur) ->
            if (film) return if (ProgressLogic.filmProgress(pos, dur, settings.value) == FilmProgress.FINISHED) 0L else pos
            return if (ProgressLogic.isFinished((pos / 1000).toInt(), (dur / 1000).toInt())) 0L else pos
        }
        return if (resume) ProgressLogic.startPosition(ep, c.watchProgress, c.isFilm) else 0L
    }

    private fun buttonsFor(c: ContentDto): List<PlayerButton> =
        if (EpisodeLogic.isSeries(c)) {
            listOf(PlayerButton.PREV, PlayerButton.PLAY_PAUSE, PlayerButton.NEXT, PlayerButton.EPISODES, PlayerButton.MONO, PlayerButton.SPEED)
        } else listOf(PlayerButton.PLAY_PAUSE, PlayerButton.MONO, PlayerButton.SPEED)

    fun next() {
        val c = content ?: return
        val ep = episode ?: return
        EpisodeLogic.next(c, ep.id)?.let { playEpisode(it, resume = false) }
    }

    fun prev() {
        val c = content ?: return
        val ep = episode ?: return
        EpisodeLogic.prev(c, ep.id)?.let { playEpisode(it, resume = false) }
    }

    private fun fail(msg: String) {
        publishVoiceStatus(EpisodeVoiceStatus.ERROR)
        _state.update { it.copy(error = msg, buffering = false) }
    }

    private fun handleError(error: EngineError) {
        if (!phoneVisible.value) {
            fail("Воспроизведение прервано")
            return
        }
        when {
            error == EngineError.SOURCE && !usingFallback && proxyUrl != null -> {
                usingFallback = true
                publishVoiceStatus(EpisodeVoiceStatus.LOADING)
                engine.load(proxyUrl!!, engine.positionMs)
            }
            error == EngineError.SOURCE -> fail("Не удалось загрузить видео")
            decoderRetries < 2 -> {
                decoderRetries++
                publishVoiceStatus(EpisodeVoiceStatus.LOADING)
                engine.retry()
            }
            else -> fail("Ошибка воспроизведения")
        }
    }

    private fun handleEnded() {
        val c = content ?: return
        val ep = episode ?: return
        val next = EpisodeLogic.next(c, ep.id)
        val finalItem = c.isFilm || (step != null && next == null && EpisodeLogic.endsStory(c, ep.id))
        // До первого suspend: во время сохранения движок может прислать ещё одну паузу
        // с позицией за долю секунды до конца. Она не должна отменить досмотр.
        if (finalItem) {
            engineEpisodeId = null
            seek.cancel()
            voice.clear(voiceOwner)
        }
        val dur = engine.durationMs.takeIf { it > 0 } ?: engine.positionMs
        recordPosition(ep.id, dur, dur, false)
        viewModelScope.launch {
            saver.flush()
            if (leaving || episode?.id != ep.id) return@launch
            if (finalItem) {
                // Пока шёл фильм, с другого устройства могли переставить или удалить следующий пункт.
                val listOffer = if (step != null) lists?.step(listEntryId)?.takeIf { it.next != null } else null
                val offer = if (step == null) nextFilm(c) else null
                if (leaving) return@launch
                if (offer == null && listOffer == null) requestExit()
                else _state.update {
                    it.copy(continuation = offer, listOffer = listOffer, controlsVisible = false, playing = false, buffering = false,
                        skipButton = null, seekTarget = null)
                }
                return@launch
            }
            when {
                next == null -> requestExit()
                settings.value.autoplay -> startCountdown(next)
                else -> showControls()
            }
        }
    }

    private fun startCountdown(next: EpisodeDto) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            for (s in 5 downTo 1) {
                _state.update { it.copy(countdown = s) }
                delay(1000)
                if (!phoneVisible.value) phoneVisible.first { it }
            }
            _state.update { it.copy(countdown = null) }
            playEpisode(next, resume = false)
        }
    }

    // ---------- перемотка, контролы ----------

    private fun commitSeek(ms: Long) {
        transferredFilmStartMs = 0
        engine.seekTo(ms)
        _state.update { it.copy(positionMs = ms, seekTarget = null) }
        val ep = episode ?: return
        recordPosition(ep.id, ms, engine.durationMs, false)
        viewModelScope.launch { saver.flush() }
    }

    private fun nudgeSeek(dir: Int, repeat: Boolean) {
        seekRepeat = if (repeat) seekRepeat + 1 else 0
        val step = SeekAccel.step(settings.value.seekStepSec, seekRepeat)
        seek.nudge(dir * step, engine.positionMs, engine.durationMs)
        _state.update { it.copy(seekTarget = seek.target.value) }
    }

    internal fun phoneSkip(forward: Boolean) {
        val s = _state.value
        if (s.exit || s.modalVisible || !isCurrentEpisodeLoaded || engine.durationMs <= 0 || !phoneVisible.value) return
        val offset = if (forward) 10_000L else -10_000L
        seek.cancel()
        commitSeek((engine.positionMs + offset).coerceIn(0L, (engine.durationMs - 1000).coerceAtLeast(0)))
        scheduleHide()
    }

    fun onTouchSeekStart(fraction: Float) {
        val s = _state.value
        if (s.exit || s.filmExit != null || s.continuation != null || s.listOffer != null || loading || engine.durationMs <= 0) return
        if (s.error != null || s.countdown != null || s.panel != null) return
        val canScrub = s.mark?.let { it.step != MarkStep.CHOOSE } ?: s.controlsVisible
        if (!canScrub) return
        seek.cancel()
        hideJob?.cancel()
        touchSeeking = true
        onTouchSeekMove(fraction)
    }

    fun onTouchSeekMove(fraction: Float) {
        if (!touchSeeking) return
        val duration = engine.durationMs.coerceAtLeast(0)
        val end = if (_state.value.mark == null) (duration - 1000).coerceAtLeast(0) else duration
        val target = (fraction.coerceIn(0f, 1f) * duration).toLong().coerceAtMost(end)
        _state.update { it.copy(seekTarget = target) }
    }

    fun onTouchSeekEnd(commit: Boolean) {
        if (!touchSeeking) return
        touchSeeking = false
        val s = _state.value
        val target = s.seekTarget
        _state.update { it.copy(seekTarget = null) }
        if (commit && target != null && !s.exit && s.error == null && s.countdown == null) {
            if (s.mark == null) commitSeek(target)
            else {
                engine.seekTo(target)
                publishMark()
            }
        }
        scheduleHide()
    }

    fun togglePlay() {
        if (engine.isPlaying) engine.pause() else engine.play()
        _state.update { it.copy(playing = engine.isPlaying) }
    }

    fun toggleMono() {
        monoOn = !monoOn
        engine.setMono(monoOn)
        _state.update { it.copy(mono = monoOn) }
        viewModelScope.launch { saveMono(monoOn) }
    }

    fun cycleSpeed() {
        val next = SPEEDS[(SPEEDS.indexOf(_state.value.speed) + 1).mod(SPEEDS.size)]
        engine.setSpeed(next)
        _state.update { it.copy(speed = next) }
    }

    private fun showControls(focus: PlayerButton? = _state.value.focusedButton ?: PlayerButton.PLAY_PAUSE) {
        _state.update { it.copy(controlsVisible = true, focusedButton = focus) }
        scheduleHide()
    }

    private fun hideControls() {
        hideJob?.cancel()
        _state.update { it.copy(controlsVisible = false, focusedButton = null) }
    }

    private fun scheduleHide() {
        hideJob?.cancel()
        val timeout = settings.value.controlsTimeoutMs
        if (timeout <= 0 || !_state.value.controlsVisible || touchSeeking) return
        hideJob = viewModelScope.launch {
            delay(timeout.toLong())
            if (engine.isPlaying && !seek.pending) hideControls()
        }
    }

    private fun activate(button: PlayerButton) {
        when (button) {
            PlayerButton.PREV -> prev()
            PlayerButton.NEXT -> next()
            PlayerButton.PLAY_PAUSE -> togglePlay()
            PlayerButton.EPISODES -> { hideControls(); openPanel() }
            PlayerButton.MONO -> toggleMono()
            PlayerButton.SPEED -> cycleSpeed()
        }
    }

    fun onVideoTap() {
        val s = _state.value
        if (s.exit || s.modalVisible) return
        if (s.controlsVisible) onKey(PlayerKey.BACK, repeat = false)
        else showControls(PlayerButton.PLAY_PAUSE)
    }

    fun onExitTap() {
        val s = _state.value
        if (!s.exit && !s.modalVisible && s.controlsVisible) requestExit()
    }

    fun onControlTap(button: PlayerButton) {
        val s = _state.value
        if (s.exit || s.modalVisible || !s.controlsVisible || button !in s.buttons) return
        if (loading && button in listOf(PlayerButton.PREV, PlayerButton.NEXT, PlayerButton.EPISODES)) return
        onTouchSeekEnd(commit = false)
        seek.commitNow()
        _state.update { it.copy(focusedButton = button) }
        activate(button)
        scheduleHide()
    }

    fun onSkipTap() {
        val s = _state.value
        if (!s.exit && !s.modalVisible && !s.controlsVisible) skipAction?.invoke()
    }

    fun onMarkTap() {
        val s = _state.value
        if (!s.exit && !s.modalVisible && !loading && s.isSeries) {
            onTouchSeekEnd(commit = false)
            seek.commitNow()
            enterMark()
        }
    }

    fun onMarkTypeTap(type: MarkType) {
        if (_state.value.mark?.step == MarkStep.CHOOSE) saveMark(type)
    }

    fun onCountdownTap(startNow: Boolean) {
        if (_state.value.countdown != null) countdownKey(if (startNow) PlayerKey.ENTER else PlayerKey.BACK)
    }

    // ---------- клавиши ----------

    /** Таблица клавиш раздела 6.4 спеки. true — клавиша обработана. */
    fun onKey(key: PlayerKey, repeat: Boolean): Boolean {
        val s = _state.value
        if (s.exit || leaving) return true
        if (s.filmExit != null) {
            if (key == PlayerKey.BACK && !repeat) cancelFilmExit()
            return true
        }
        if (s.continuation != null || s.listOffer != null) {
            if (key == PlayerKey.BACK) requestExit()
            return true
        }
        onTouchSeekEnd(commit = false)
        when {
            s.error != null -> {
                if (key == PlayerKey.BACK) requestExit()
                else if (key == PlayerKey.ENTER) {
                    val ep = episode
                    if (content == null) retryLoad()
                    else if (ep != null) playEpisode(ep, resume = true, startOverride = engine.positionMs.takeIf { it > 0 })
                }
            }
            s.countdown != null -> countdownKey(key)
            s.mark != null -> markKey(key, repeat)
            s.panel != null -> panelKey(key, s.panel)
            key == PlayerKey.PLAY_PAUSE -> { togglePlay(); showControls() }
            key == PlayerKey.NEXT -> next()
            key == PlayerKey.PREV -> prev()
            s.controlsVisible -> controlsKey(key, repeat, s)
            else -> hiddenKey(key, repeat, s)
        }
        return true
    }

    private fun countdownKey(key: PlayerKey) {
        if (key != PlayerKey.ENTER && key != PlayerKey.BACK) return
        countdownJob?.cancel()
        _state.update { it.copy(countdown = null) }
        if (key == PlayerKey.ENTER) next() else showControls()
    }

    private fun hiddenKey(key: PlayerKey, repeat: Boolean, s: PlayerUiState) {
        when (key) {
            PlayerKey.BACK -> requestExit()
            PlayerKey.ENTER -> skipAction?.invoke() ?: showControls(PlayerButton.PLAY_PAUSE)
            PlayerKey.LEFT -> nudgeSeek(-1, repeat)
            PlayerKey.RIGHT -> nudgeSeek(+1, repeat)
            PlayerKey.UP -> if (s.isSeries) openPanel() else showControls(PlayerButton.PLAY_PAUSE)
            PlayerKey.DOWN -> if (s.isSeries) enterMark() else showControls(PlayerButton.PLAY_PAUSE)
            else -> Unit
        }
    }

    private fun controlsKey(key: PlayerKey, repeat: Boolean, s: PlayerUiState) {
        when (key) {
            PlayerKey.BACK -> {
                seek.cancel()
                _state.update { it.copy(seekTarget = null) }
                hideControls()
                return
            }
            PlayerKey.ENTER -> when {
                seek.pending -> seek.commitNow()
                s.focusedButton != null -> activate(s.focusedButton)
                else -> togglePlay()
            }
            PlayerKey.LEFT, PlayerKey.RIGHT -> {
                val dir = if (key == PlayerKey.RIGHT) 1 else -1
                val idx = s.buttons.indexOf(s.focusedButton)
                val target = if (idx >= 0) s.buttons.getOrNull(idx + dir) else null
                if (target != null && !seek.pending) {
                    seekRepeat = 0
                    _state.update { it.copy(focusedButton = target) }
                } else nudgeSeek(dir, repeat)
            }
            PlayerKey.UP -> if (seek.pending) seek.commitNow() else if (s.isSeries) { hideControls(); openPanel() }
            PlayerKey.DOWN -> if (s.focusedButton == null) _state.update { it.copy(focusedButton = PlayerButton.PLAY_PAUSE) }
            else -> Unit
        }
        scheduleHide()
    }

    // ---------- панель эпизодов ----------

    private fun openPanel() {
        val c = content ?: return
        val ep = episode ?: return
        val si = EpisodeLogic.seasonIndexOf(c, ep.id)
        val ei = c.seasons.getOrNull(si)?.episodes?.indexOfFirst { it.id == ep.id }?.coerceAtLeast(0) ?: 0
        clearSkip()
        _state.update { it.copy(panel = PanelUi(c.seasons, si, ei, ep.id)) }
    }

    private fun panelKey(key: PlayerKey, p: PanelUi) {
        val season = p.seasons.getOrNull(p.seasonIndex)
        when (key) {
            PlayerKey.BACK -> _state.update { it.copy(panel = null) }
            PlayerKey.UP, PlayerKey.DOWN -> {
                val max = (season?.episodes?.size ?: 1) - 1
                val ei = (p.episodeIndex + if (key == PlayerKey.DOWN) 1 else -1).coerceIn(0, max.coerceAtLeast(0))
                _state.update { it.copy(panel = p.copy(episodeIndex = ei)) }
            }
            PlayerKey.LEFT, PlayerKey.RIGHT -> {
                val si = (p.seasonIndex + if (key == PlayerKey.RIGHT) 1 else -1).coerceIn(0, p.seasons.lastIndex)
                if (si != p.seasonIndex) _state.update { it.copy(panel = p.copy(seasonIndex = si, episodeIndex = 0)) }
            }
            PlayerKey.ENTER -> season?.episodes?.getOrNull(p.episodeIndex)?.let(::selectEpisode)
            PlayerKey.PLAY_PAUSE -> togglePlay()
            else -> Unit
        }
    }

    /** Выбор под видео на телефоне. Доступны только файлы текущего пункта подборки. */
    fun onInlineEpisode(episodeId: Int) {
        val s = _state.value
        if (s.exit || leaving || loading || s.modalVisible || !phoneVisible.value) return
        val target = content?.seasons?.firstNotNullOfOrNull { season ->
            season.episodes.firstOrNull { it.id == episodeId }
        } ?: return
        if (target.id == episode?.id) return
        onTouchSeekEnd(commit = false)
        seek.commitNow()
        selectEpisode(target)
    }

    fun onEpisodeTap(episodeId: Int) {
        val p = _state.value.panel ?: return
        p.seasons.getOrNull(p.seasonIndex)?.episodes?.firstOrNull { it.id == episodeId }?.let(::selectEpisode)
    }

    private fun selectEpisode(target: EpisodeDto) {
        _state.update { it.copy(panel = null) }
        if (target.id != episode?.id) playEpisode(target, resume = true)
    }

    // ---------- разметка заставки ----------

    private fun enterMark() {
        markWasPlaying = engine.isPlaying
        engine.pause()
        mark.enter()
        markRepeat = 0
        clearSkip()
        hideControls()
        publishMark()
    }

    private fun publishMark() {
        _state.update {
            it.copy(
                mark = MarkUi(
                    mark.step, mark.p1, mark.p2, mark.choice,
                    (engine.positionMs / 1000).toInt(), (engine.durationMs / 1000).toInt(),
                ),
                positionMs = engine.positionMs,
            )
        }
    }

    private fun exitMark() {
        _state.update { it.copy(mark = null) }
        if (markWasPlaying) engine.play()
    }

    private fun markKey(key: PlayerKey, repeat: Boolean) {
        when (key) {
            PlayerKey.LEFT, PlayerKey.RIGHT -> {
                val dir = if (key == PlayerKey.RIGHT) 1 else -1
                if (mark.step == MarkStep.CHOOSE) mark.moveChoice(dir)
                else {
                    markRepeat = if (repeat) markRepeat + 1 else 0
                    val ms = (engine.positionMs + dir * SeekAccel.markStep(markRepeat) * 1000L).coerceIn(0, engine.durationMs)
                    engine.seekTo(ms)
                }
            }
            PlayerKey.ENTER -> {
                if (mark.step == MarkStep.CHOOSE) return saveMark(mark.choice)
                mark.press((engine.positionMs / 1000).toInt())
                markRepeat = 0
            }
            PlayerKey.BACK -> if (!mark.back()) return exitMark()
            PlayerKey.PLAY_PAUSE -> { togglePlay(); markWasPlaying = engine.isPlaying }
            else -> Unit
        }
        publishMark()
    }

    private fun saveMark(type: MarkType) {
        val season = currentSeason() ?: return exitMark()
        val (a, b, o) = mark.result(type, (engine.durationMs / 1000).toInt(), season.skipSegment)
        exitMark()
        viewModelScope.launch {
            val r = skip.save(season.id, a, b, o)
            if (r is Result.Ok) {
                val cleared = a == 0 && b == 0 && o == 0
                content = content?.let { c ->
                    c.copy(seasons = c.seasons.map { s -> if (s.id == season.id) s.copy(skipSegment = if (cleared) null else r.value) else s })
                }
            }
        }
    }

    // ---------- выход, жизненный цикл ----------

    fun requestExit() {
        val s = _state.value
        if (leaving || s.filmExit != null) return
        onTouchSeekEnd(commit = false)
        seek.commitNow()
        val c = content
        if (localFilms && c?.isFilm == true && isCurrentEpisodeLoaded && !s.modalVisible) {
            val position = engine.positionMs
            val duration = engine.durationMs
            if (ProgressLogic.filmProgress(position, duration, settings.value) == FilmProgress.ASK_ON_EXIT) {
                askFilmExit(c, position, duration)
                return
            }
        }
        leaving = true
        loadJob?.cancel()
        voice.clear(voiceOwner)
        viewModelScope.launch {
            snapshot(false)
            saver.flush()
            _state.update { it.copy(exit = true) }
        }
    }

    private fun askFilmExit(c: ContentDto, position: Long, duration: Long) {
        val prompt = FilmExitPrompt(c.title, poster(c), position, duration, engine.isPlaying)
        recordPosition(engineEpisodeId ?: return, position, duration, false)
        hideControls()
        clearSkip()
        _state.update { it.copy(filmExit = prompt.copy(busy = true), playing = false, seekTarget = null) }
        engine.pause()
        viewModelScope.launch {
            // Приоритет у списка, даже если текущий пункт успели удалить с другого устройства.
            val ready = try {
                if (listEntryId > 0) prompt.copy(list = lists?.step(listEntryId))
                else prompt.copy(sequel = nextFilm(c))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                prompt
            }
            _state.update { it.copy(filmExit = ready) }
        }
    }

    fun cancelFilmExit() {
        val prompt = _state.value.filmExit ?: return
        if (prompt.busy || leaving) return
        _state.update { it.copy(filmExit = null) }
        if (prompt.wasPlaying) engine.play()
    }

    /** Сначала подтверждаем запись, только затем закрываем плеер или переходим дальше. */
    fun confirmFilmExit(markWatched: Boolean, playNext: Boolean = false) {
        val prompt = _state.value.filmExit ?: return
        val ep = episode ?: return
        if (leaving || prompt.busy || (playNext && (!markWatched || prompt.nextTitle == null))) return
        _state.update { it.copy(filmExit = prompt.copy(busy = true, error = null)) }
        viewModelScope.launch {
            val destination = if (playNext) resolveNext(prompt) ?: return@launch else null
            val position = if (markWatched) prompt.durationMs else prompt.positionMs
            recordPosition(ep.id, position, prompt.durationMs, false)
            if (!saver.flush()) {
                recordPosition(ep.id, prompt.positionMs, prompt.durationMs, false)
                _state.update { it.copy(filmExit = prompt.copy(error = "Не удалось сохранить просмотр. Попробуйте ещё раз.")) }
                return@launch
            }
            // ON_STOP и onCleared больше не должны записать старую позицию поверх отметки.
            leaving = true
            engineEpisodeId = null
            voice.clear(voiceOwner)
            _state.update { it.copy(filmExit = null, exit = destination == null, playNext = destination) }
        }
    }

    private suspend fun resolveNext(prompt: FilmExitPrompt): NextPlayback? {
        var retry = prompt.copy(error = "Не удалось открыть продолжение. Попробуйте ещё раз.")
        val target = try {
            withTimeoutOrNull(14_000) {
                val next = prompt.list?.next
                if (next != null) {
                    val latest = lists?.step(listEntryId)
                    if (latest?.next?.id == next.id) NextPlayback.ListItem(next.id)
                    else {
                        retry = prompt.copy(list = latest, error = "Список изменился. Выберите действие ещё раз.")
                        null
                    }
                } else {
                    val part = prompt.sequel?.next ?: return@withTimeoutOrNull null
                    resolveFilm(part)?.let { NextPlayback.Film(it, part.kp) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (target == null) _state.update { it.copy(filmExit = retry) }
        return target
    }

    /** Home/сон приставки: пауза и немедленное сохранение. */
    internal fun phoneVisibility(visible: Boolean) {
        phoneVisible.value = visible
        if (!visible) {
            onStop()
            if (!_state.value.modalVisible) showControls()
        }
    }

    fun onStop() {
        onTouchSeekEnd(commit = false)
        engine.pause()
        _state.update { it.copy(playing = false) }
        viewModelScope.launch {
            snapshot(false)
            saver.flush()
        }
    }

    override fun onCleared() {
        voice.clear(voiceOwner)
        if (episode != null) {
            // последний шанс сохранить, если экран закрыли не через requestExit
            snapshot(false)
            flushScope?.launch { saver.flush() }
        }
        engine.release()
    }
}
