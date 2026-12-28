package tv.citylink.app.ui.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import tv.citylink.app.data.AppSettings
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.FilmContinuation
import tv.citylink.app.data.FilmCycle
import tv.citylink.app.data.FilmPart
import tv.citylink.app.data.SkipRepository
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.data.api.dto.StreamResponse
import tv.citylink.app.player.EngineError
import tv.citylink.app.player.EngineListener
import tv.citylink.app.player.EpisodeVoiceState
import tv.citylink.app.player.EpisodeVoiceStatus
import tv.citylink.app.player.PlaybackEngine
import tv.citylink.app.testutil.TestListPlayback
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule

class FakeEngine : PlaybackEngine {
    lateinit var listener: EngineListener
    val loads = mutableListOf<Pair<String, Long>>()
    val log = mutableListOf<String>()
    override var positionMs = 0L
    override var durationMs = 1_500_000L
    override var isPlaying = false
    override fun attach(l: EngineListener) { listener = l }
    override fun load(url: String, startMs: Long) { loads += url to startMs; positionMs = startMs; isPlaying = true }
    override fun play() { isPlaying = true; log += "play" }
    override fun pause() { isPlaying = false; log += "pause" }
    override fun seekTo(ms: Long) { positionMs = ms; log += "seek:$ms" }
    override fun retry() { log += "retry" }
    override fun setSpeed(speed: Float) { log += "speed:$speed" }
    override fun setMono(on: Boolean) { log += "mono:$on" }
    override fun release() { log += "release" }
}

private fun ep(id: Int, s: Int, e: Int, pos: Int = 0, dur: Int = 0) =
    EpisodeDto(id = id, seasonId = 100 + s, seasonNum = s, episodeNum = e, positionSec = pos, durationSec = dur, title = "Ep$e")

private val SERIES = ContentDto(
    id = 7, title = "Сериал", contentType = "series",
    seasons = listOf(SeasonDto(id = 101, seasonNum = 1, episodes = listOf(ep(1, 1, 1, pos = 60, dur = 1500), ep(2, 1, 2)))),
)
private val FILM = ContentDto(
    id = 8, title = "Фильм", contentType = "film",
    seasons = listOf(SeasonDto(id = 200, seasonNum = 0, episodes = listOf(ep(5, 0, 0)))),
)

class PlayerViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())

    private val api = FakeApi().apply {
        onContent = { id -> if (id == 7) SERIES else FILM }
        onStream = { id -> StreamResponse(url = "/proxy/hls/s1/hls/$id/index.m3u8", directUrl = "http://s1/hls/$id/index.m3u8") }
    }
    private val engine = FakeEngine()
    private val voice = EpisodeVoiceState()
    private val settings = MutableStateFlow(AppSettings())

    private fun TestScope.vm(
        contentId: Int = 7,
        episodeId: Int = 1,
        lists: TestListPlayback? = null,
        nextFilm: suspend (ContentDto) -> FilmContinuation? = { null },
    ): PlayerViewModel {
        val vm = PlayerViewModel(
            contentId, episodeId, ContentRepository(api), WatchRepository(api), SkipRepository(api), settings,
            absolute = { "http://srv" + it }, engine = engine, voice = voice, nextFilm = nextFilm, listEntryId = if (lists != null) 42 else 0, lists = lists,
        )
        runCurrent()
        return vm
    }

    @Test fun missingEpisodeFromTheListDoesNotStartADifferentOne() = runTest(main.dispatcher) {
        val c = SERIES.copy(sourceSite = "serial", sourceId = 35212)
        api.onContent = { c }
        val lists = TestListPlayback(c,1)
        val vm = vm(episodeId = 999, lists = lists)
        assertTrue(engine.loads.isEmpty())
        assertNull(lists.started)
        assertTrue(vm.state.value.error != null)
    }

    @Test fun endOfListedSeasonOffersNextListItemNotTheNextSeason() = runTest(main.dispatcher) {
        val c = SERIES.copy(sourceSite="serial", sourceId=35212, seasons=SERIES.seasons +
            SeasonDto(id=102,seasonNum=2,episodes=listOf(ep(3,2,1))))
        api.onContent = { c }
        val lists = TestListPlayback(c,1)
        val vm = vm(lists = lists)
        assertEquals(42, lists.started)
        engine.listener.onEnded(); runCurrent()
        assertNull(lists.finished)
        assertEquals(5,vm.state.value.countdown)
        vm.onKey(PlayerKey.ENTER,false); runCurrent()
        assertNull(voice.playback?.next)
        engine.listener.onEnded(); runCurrent()
        assertEquals(42, lists.finished)
        assertEquals(87,vm.state.value.listOffer?.next?.id)
        assertNull(vm.state.value.countdown)
        assertEquals(2,engine.loads.size)
        vm.onKey(PlayerKey.BACK,false); runCurrent()
        assertTrue(vm.state.value.exit)
    }

    @Test fun lastItemExitsWithoutOfferingUnrelatedFilmCycle() = runTest(main.dispatcher) {
        val c = FILM.copy(sourceSite="video", sourceId=8103)
        api.onContent = { c }
        val vm = vm(8,5,TestListPlayback(c,null,withNext=false)) { error("Здесь нет продолжения") }
        engine.listener.onEnded(); runCurrent()
        assertNull(vm.state.value.listOffer)
        assertNull(vm.state.value.continuation)
        assertTrue(vm.state.value.exit)
    }

    @Test fun listedFilmUsesTheListInsteadOfItsFranchise() = runTest(main.dispatcher) {
        val c = FILM.copy(sourceSite="video", sourceId=8103)
        api.onContent = { c }
        val vm = vm(8,5,TestListPlayback(c,null)) { error("Лишний запрос к киноциклу") }
        engine.listener.onEnded(); runCurrent()
        assertEquals("Ванда/Вижн",vm.state.value.listOffer?.next?.item?.title)
        assertEquals(1,engine.loads.size)
        assertFalse(vm.state.value.exit)
    }

    @Test fun filmEndUsesTheOrderEditedRemotelyWhileWatching() = runTest(main.dispatcher) {
        val c = FILM.copy(sourceSite = "video", sourceId = 8103)
        api.onContent = { c }
        val lists = TestListPlayback(c, null)
        val vm = vm(8, 5, lists)
        lists.next = lists.current.copy(id = 98, item = lists.current.item.copy(sourceId = 4627, title = "Железный человек 2"))
        engine.listener.onEnded()
        runCurrent()
        assertEquals(98, vm.state.value.listOffer?.next?.id)
        assertEquals(1, engine.loads.size)
    }

    @Test fun removingListWhileWatchingFinishesNormallyWithoutStaleOffer() = runTest(main.dispatcher) {
        val c = FILM.copy(sourceSite = "video", sourceId = 8103)
        api.onContent = { c }
        val lists = TestListPlayback(c, null)
        val vm = vm(8, 5, lists) { error("Плеер не должен искать другой киноцикл") }
        lists.removed = true
        assertFalse(vm.state.value.exit)
        engine.listener.onEnded()
        runCurrent()
        assertNull(vm.state.value.listOffer)
        assertTrue(vm.state.value.exit)
    }

    @Test fun startsFromSavedPositionWithDirectUrl() = runTest(main.dispatcher) {
        val vm = vm()
        assertEquals("http://s1/hls/1/index.m3u8" to 60_000L, engine.loads.single())
        assertEquals("Сериал", vm.state.value.title)
        assertEquals("S1E1 — Ep1", vm.state.value.subtitle)
    }

    @Test fun voiceTracksTheNewEpisodeThroughLoadAndActualPlayback() = runTest(main.dispatcher) {
        val vm = vm()
        assertEquals(1, voice.playback?.current?.id)
        assertEquals(2, voice.playback?.next?.id)
        assertEquals(EpisodeVoiceStatus.LOADING, voice.playback?.status)
        engine.listener.onPlayingChanged(true)
        assertEquals(EpisodeVoiceStatus.PLAYING, voice.playback?.status)

        engine.listener.onMediaNext()
        runCurrent()
        assertEquals(2, voice.playback?.current?.id)
        assertNull(voice.playback?.next)
        assertEquals(EpisodeVoiceStatus.LOADING, voice.playback?.status)
        engine.listener.onPlayingChanged(true)
        assertEquals(EpisodeVoiceStatus.PLAYING, voice.playback?.status)

        vm.requestExit()
        runCurrent()
        assertNull(voice.playback)
    }

    @Test fun voiceReportsAnEpisodeThatCouldNotBeLoaded() = runTest(main.dispatcher) {
        api.onStream = { StreamResponse() }
        vm()
        assertEquals(1, voice.playback?.current?.id)
        assertEquals(EpisodeVoiceStatus.ERROR, voice.playback?.status)
    }

    @Test fun oldEngineCallbacksCannotChangeTheVoiceStatusOfTheNewEpisode() = runTest(main.dispatcher) {
        val vm = vm()
        engine.listener.onPlayingChanged(true)
        val result = CompletableDeferred<StreamResponse>()
        api.onStream = { result.await() }
        vm.next()
        runCurrent()
        engine.listener.onError(EngineError.SOURCE)
        assertEquals(1, engine.loads.size)
        assertEquals(EpisodeVoiceStatus.LOADING, voice.playback?.status)

        result.complete(StreamResponse())
        runCurrent()
        assertEquals(EpisodeVoiceStatus.ERROR, voice.playback?.status)
        engine.listener.onPlayingChanged(true)
        assertEquals(EpisodeVoiceStatus.ERROR, voice.playback?.status)
    }

    @Test fun missingStreamShowsError() = runTest(main.dispatcher) {
        api.onStream = { throw HttpException(Response.error<Any>(404, "".toResponseBody())) }
        val vm = vm()
        assertEquals("Нет ссылки на видео", vm.state.value.error)
        assertTrue(engine.loads.isEmpty())
    }

    @Test fun directFailsFallsBackToProxy() = runTest(main.dispatcher) {
        val vm = vm()
        engine.positionMs = 90_000
        engine.listener.onError(EngineError.SOURCE)
        runCurrent()
        assertEquals("http://srv/proxy/hls/s1/hls/1/index.m3u8" to 90_000L, engine.loads[1])
        engine.listener.onError(EngineError.SOURCE) // прокси тоже упал → ошибка
        runCurrent()
        assertEquals("Не удалось загрузить видео", vm.state.value.error)
    }

    @Test fun decoderErrorRetriesTwiceThenFails() = runTest(main.dispatcher) {
        val vm = vm()
        repeat(2) { engine.listener.onError(EngineError.DECODER); runCurrent() }
        assertEquals(2, engine.log.count { it == "retry" })
        assertNull(vm.state.value.error)
        engine.listener.onError(EngineError.DECODER)
        runCurrent()
        assertEquals("Ошибка воспроизведения", vm.state.value.error)
    }

    @Test fun endedWithAutoplayStartsCountdown() = runTest(main.dispatcher) {
        val vm = vm()
        engine.positionMs = 1_500_000
        engine.listener.onEnded()
        runCurrent()
        assertEquals(5, vm.state.value.countdown)
        assertTrue("progress:1:1500" in api.calls) // финальный прогресс → сервер отметит серию
        advanceTimeBy(5_100)
        runCurrent()
        assertNull(vm.state.value.countdown)
        assertEquals("http://s1/hls/2/index.m3u8" to 0L, engine.loads.last())
        assertEquals("S1E2 — Ep2", vm.state.value.subtitle)
    }

    @Test fun countdownEnterPlaysNowBackCancels() = runTest(main.dispatcher) {
        val vm = vm()
        engine.listener.onEnded(); runCurrent()
        vm.onKey(PlayerKey.BACK, repeat = false); runCurrent()
        assertNull(vm.state.value.countdown)
        assertEquals(1, engine.loads.size)
        assertFalse(vm.state.value.exit)
        engine.listener.onEnded(); runCurrent()
        vm.onKey(PlayerKey.ENTER, repeat = false); runCurrent()
        assertEquals(2, engine.loads.size)
    }

    @Test fun endedWithoutAutoplayNoCountdown() = runTest(main.dispatcher) {
        settings.value = AppSettings(autoplay = false)
        val vm = vm()
        engine.listener.onEnded(); runCurrent()
        assertNull(vm.state.value.countdown)
    }

    @Test fun endedFilmNoCountdown() = runTest(main.dispatcher) {
        val vm = vm(contentId = 8, episodeId = 5)
        engine.listener.onEnded()
        runCurrent()
        assertNull(vm.state.value.countdown)
        assertTrue(vm.state.value.exit)
    }

    private val continuation = FilmCycle("sample", "Цикл", listOf(
        FilmPart(101, 2001, "Начало", 1), FilmPart(102, 2005, "Продолжение", 2),
    )).ordered(false).let { FilmContinuation(it, it.movies.last()) }

    @Test fun filmOfferRequiresConfirmationEvenWithAutoplayAndMultipleVersions() = runTest(main.dispatcher) {
        settings.value = AppSettings(autoplay = true)
        api.onContent = { FILM.copy(seasons = listOf(SeasonDto(id = 200, episodes = listOf(ep(5, 0, 0), ep(6, 0, 1))))) }
        var calls = 0
        val vm = vm(8, 5) { calls++; continuation }
        engine.positionMs = engine.durationMs - 12_000
        vm.tick()
        runCurrent()
        assertNull(vm.state.value.continuation)
        assertEquals(0, calls)
        engine.listener.onEnded()
        runCurrent()
        engine.listener.onEnded()
        vm.tick()
        vm.onStop()
        advanceTimeBy(15_000)
        runCurrent()
        assertEquals(1, calls)
        assertEquals(continuation, vm.state.value.continuation)
        assertNull(vm.state.value.countdown)
        assertFalse(vm.state.value.exit)
        assertEquals(1, engine.loads.size)
        assertEquals("progress:5:1500", api.calls.last { it.startsWith("progress:") })
        vm.onKey(PlayerKey.BACK, repeat = false)
        runCurrent()
        assertTrue(vm.state.value.exit)
        assertEquals(1, engine.loads.size)
    }

    @Test fun earlyBackDoesNotAskAboutAnotherFilm() = runTest(main.dispatcher) {
        var asked = false
        val vm = vm(8, 5) { asked = true; continuation }
        engine.positionMs = engine.durationMs - 15_000
        vm.onKey(PlayerKey.BACK, repeat = false)
        runCurrent()
        assertFalse(asked)
        assertTrue(vm.state.value.exit)
        assertNull(vm.state.value.continuation)
    }

    @Test fun serialNeverConsultsFilmOrder() = runTest(main.dispatcher) {
        val vm = vm(7, 2) { error("unexpected film lookup") }
        engine.listener.onEnded()
        runCurrent()
        assertTrue(vm.state.value.exit)
        assertNull(vm.state.value.continuation)
    }

    @Test fun backWithControlsHidesThem() = runTest(main.dispatcher) {
        val vm = vm()
        vm.onKey(PlayerKey.ENTER, repeat = false)
        assertTrue(vm.state.value.controlsVisible)
        assertEquals(PlayerButton.PLAY_PAUSE, vm.state.value.focusedButton)
        vm.onKey(PlayerKey.BACK, repeat = false); runCurrent()
        assertFalse(vm.state.value.controlsVisible)
        assertFalse(vm.state.value.exit)
        vm.onKey(PlayerKey.BACK, repeat = false); runCurrent()
        assertTrue(vm.state.value.exit)
    }

    @Test fun hiddenControlsArrowsSeekWithAcceleration() = runTest(main.dispatcher) {
        val vm = vm() // позиция 60 с
        vm.onKey(PlayerKey.RIGHT, repeat = false)
        assertEquals(70_000L, vm.state.value.seekTarget)
        repeat(4) { vm.onKey(PlayerKey.RIGHT, repeat = true) } // 3 повтора ×1, 4-й уже ×3
        assertEquals(70_000L + 3 * 10_000 + 30_000, vm.state.value.seekTarget)
        advanceTimeBy(800); runCurrent()
        assertEquals("seek:130000", engine.log.last())
        assertTrue("progress:1:130" in api.calls) // после seek — немедленное сохранение
    }

    @Test fun controlsLeftRightMoveBetweenButtonsThenSeekAtEdge() = runTest(main.dispatcher) {
        val vm = vm()
        vm.onKey(PlayerKey.ENTER, repeat = false)
        vm.onKey(PlayerKey.LEFT, repeat = false)
        assertEquals(PlayerButton.PREV, vm.state.value.focusedButton)
        vm.onKey(PlayerKey.LEFT, repeat = false) // край — перемотка
        assertEquals(50_000L, vm.state.value.seekTarget)
        vm.onKey(PlayerKey.ENTER, repeat = false) // Enter коммитит перемотку
        assertEquals("seek:50000", engine.log.last())
    }

    @Test fun timelineScrubPreviewsThenCommitsOneSeekAndSavesProgress() = runTest(main.dispatcher) {
        val vm = vm()
        vm.onKey(PlayerKey.ENTER, repeat = false)
        vm.onTouchSeekStart(0.25f)
        vm.onTouchSeekMove(0.5f)
        runCurrent()
        assertEquals(750_000L, vm.state.value.seekTarget)
        assertEquals(60_000L, engine.positionMs)
        assertTrue(api.calls.none { it.startsWith("progress:") })

        vm.onTouchSeekEnd(commit = true)
        runCurrent()
        assertNull(vm.state.value.seekTarget)
        assertEquals(listOf("seek:750000"), engine.log)
        assertTrue("progress:1:750" in api.calls)
    }

    @Test fun stopPausesAndFlushes() = runTest(main.dispatcher) {
        val vm = vm()
        engine.positionMs = 300_000
        vm.tick()
        vm.onStop(); runCurrent()
        assertEquals("pause", engine.log.last())
        assertTrue("progress:1:300" in api.calls)
    }

    @Test fun mediaNextPlaysNextEpisode() = runTest(main.dispatcher) {
        vm()
        engine.listener.onMediaNext(); runCurrent()
        assertEquals("http://s1/hls/2/index.m3u8" to 0L, engine.loads.last())
    }

    // ---- по итогам ревью ----

    @Test fun switchingEpisodeIgnoresTicksUntilLoaded() = runTest(main.dispatcher) {
        api.onStream = { id ->
            if (id == 2) kotlinx.coroutines.delay(1000)
            StreamResponse(url = "/proxy/hls/s1/hls/$id/index.m3u8", directUrl = "http://s1/hls/$id/index.m3u8")
        }
        val vm = vm()
        engine.positionMs = 1_400_000 // старая серия почти в конце
        vm.next(); runCurrent()
        assertEquals("pause", engine.log.last()) // старое видео остановлено до загрузки новой
        repeat(3) { vm.tick(); advanceTimeBy(300); runCurrent() } // ответ /stream ещё не пришёл
        vm.requestExit(); runCurrent()
        assertTrue(api.calls.none { it.startsWith("progress:2:") }) // позиция старой серии не записана в новую
        advanceTimeBy(2000); runCurrent()
    }

    @Test fun retryAfterContentLoadFailure() = runTest(main.dispatcher) {
        var fail = true
        api.onContent = { if (fail) throw java.io.IOException() else SERIES }
        val vm = vm()
        assertEquals("Сервер недоступен", vm.state.value.error)
        fail = false
        vm.onKey(PlayerKey.ENTER, repeat = false); runCurrent()
        assertNull(vm.state.value.error)
        assertEquals(1, engine.loads.size)
    }

    @Test fun retryResumesFromCurrentPosition() = runTest(main.dispatcher) {
        val vm = vm()
        engine.positionMs = 2_400_000
        engine.listener.onError(EngineError.SOURCE); runCurrent()
        engine.listener.onError(EngineError.SOURCE); runCurrent()
        assertEquals("Не удалось загрузить видео", vm.state.value.error)
        vm.onKey(PlayerKey.ENTER, repeat = false); runCurrent()
        assertEquals(2_400_000L, engine.loads.last().second)
    }

    @Test fun returningToEpisodeUsesSessionPosition() = runTest(main.dispatcher) {
        val vm = vm()
        engine.positionMs = 300_000
        vm.next(); runCurrent() // сохраняет 300 с у серии 1
        vm.prev(); runCurrent()
        assertEquals("http://s1/hls/1/index.m3u8" to 300_000L, engine.loads.last())
    }

    @Test fun failedSaveIsRetriedOnExit() = runTest(main.dispatcher) {
        var failing = true
        api.onSaveProgress = { if (failing) throw java.io.IOException() else tv.citylink.app.data.api.dto.StatusResponse("ok") }
        val vm = vm()
        engine.positionMs = 500_000
        vm.onKey(PlayerKey.RIGHT, repeat = false)
        advanceTimeBy(800); runCurrent() // seek → сохранение падает
        failing = false
        vm.requestExit(); runCurrent()
        assertTrue(api.calls.any { it == "progress:1:510" })
    }
}
