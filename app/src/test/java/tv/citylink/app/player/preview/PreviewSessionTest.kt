package tv.citylink.app.player.preview

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.ui.player.DeferredSeek

@OptIn(ExperimentalCoroutinesApi::class)
class PreviewSessionTest {
    @Test fun sustainedRepeatsSampleLatestWithoutBacklogOrStarvation() = runTest {
        val requested = mutableListOf<Long>()
        val shown = mutableListOf<Long>()
        val session = PreviewSession(10_000, 0) { testScheduler.currentTime }
        backgroundScope.launch {
            session.run({ t ->
                requested += t
                delay(125)
                t
            }) { _, value -> shown += value }
        }
        repeat(20) {
            advanceTimeBy(50)
            session.moveTo(20_000L + 10_000 * it)
        }
        advanceTimeBy(500)
        assertTrue(shown.size in 5..7)
        // Невостребованный прогноз при остановке не должен попасть на экран.
        assertEquals(requested.filter { it <= 210_000 }, shown)
        assertTrue(requested.size <= shown.size + 1)
        assertEquals(210_000L, shown.last())
        assertEquals(shown.sorted().distinct(), shown)
    }

    @Test fun reversalCancelsInFlightAndDiscardsOlderResponse() = runTest {
        var cancelled = false
        val shown = mutableListOf<Long>()
        val session = PreviewSession(100_000, 90_000) { testScheduler.currentTime }
        backgroundScope.launch {
            session.run({ t ->
                if (t == 100_000L) try { awaitCancellation() } finally { cancelled = true }
                t
            }) { _, value -> shown += value }
        }
        runCurrent()
        session.moveTo(90_000)
        runCurrent()
        assertTrue(cancelled)
        assertEquals(listOf(90_000L), shown)
    }

    @Test fun lateFrameIsSkippedButLastTargetGetsAChance() = runTest {
        val shown = mutableListOf<Long>()
        val session = PreviewSession(10_000, 0) { testScheduler.currentTime }
        backgroundScope.launch {
            session.run({ t ->
                if (t == 10_000L) delay(350)
                t
            }) { _, value -> shown += value }
        }
        advanceTimeBy(50)
        session.moveTo(20_000)
        advanceTimeBy(400)
        assertEquals(listOf(20_000L), shown)
    }

    @Test fun failuresDoNotBlockLaterTargetsOrCommit() = runTest {
        val shown = mutableListOf<Long>()
        val session = PreviewSession(10_000, 0) { testScheduler.currentTime }
        val job = backgroundScope.launch {
            session.run({ t ->
                when (t) {
                    10_000L -> error("decoder unavailable")
                    20_000L -> null
                    40_000L -> awaitCancellation()
                    else -> t
                }
            }) { _, value -> shown += value }
        }
        val commits = mutableListOf<Long>()
        val seek = DeferredSeek(backgroundScope) {
            commits += it
            job.cancel()
        }
        repeat(4) {
            seek.nudge(10, 0, 90_000)
            session.moveTo(checkNotNull(seek.target.value))
            if (it < 3) advanceTimeBy(250)
        }
        advanceTimeBy(699)
        runCurrent()
        assertEquals(listOf(30_000L), shown)
        assertTrue(commits.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(40_000L), commits)
        assertTrue(job.isCompleted)
        assertNull(seek.target.value)
    }

    @Test fun holdsStayCloseToTheCursorEvenWithQuarterSecondDownloads() = runTest {
        val lag = mutableListOf<Long>()
        var cursor = 10_000L
        val session = PreviewSession(cursor, 0) { testScheduler.currentTime }
        backgroundScope.launch {
            session.run({ t -> delay(250); t }) { _, frame ->
                lag += cursor - frame
            }
        }
        repeat(40) {
            advanceTimeBy(50)
            cursor += 10_000
            session.moveTo(cursor)
            runCurrent()
        }
        assertTrue("No frames during motion: $lag", lag.size >= 5)
        assertTrue("Unexpected prediction: $lag", lag.all { it in 0L..10_000L })
        advanceTimeBy(650)
        assertEquals(0L, lag.last())
    }

    @Test fun suddenStopDoesNotShowAPredictionPastTheSelectedTime() = runTest {
        val shown = mutableListOf<Long>()
        val session = PreviewSession(100_000, 110_000) { testScheduler.currentTime }
        backgroundScope.launch {
            session.run({ t -> delay(130); t }) { _, value -> shown += value }
        }
        repeat(4) {
            advanceTimeBy(50)
            session.moveTo(90_000L - it * 10_000)
        }
        advanceTimeBy(650)
        assertTrue(shown.all { it >= 60_000L })
        assertEquals(60_000L, shown.last())
    }

    @Test fun unsupportedClipsBackOffRatherThanHammeringTheServer() = runTest {
        var requests = 0
        val session = PreviewSession(10_000, 0) { testScheduler.currentTime }
        backgroundScope.launch {
            session.run<Long>({ requests++; null }) { _, _ -> fail() }
        }
        repeat(100) {
            advanceTimeBy(50)
            session.moveTo(20_000L + it * 10_000)
        }
        assertTrue("requests=$requests", requests in 1..5)
    }

    @Test fun failedForecastAtTheEndStillRequestsTheFinalSelection() = runTest {
        val shown = mutableListOf<Long>()
        val session = PreviewSession(10_000, 0) { testScheduler.currentTime }
        backgroundScope.launch {
            session.run({ t ->
                delay(130)
                t.takeIf { it <= 40_000 }
            }) { _, value -> shown += value }
        }
        repeat(3) {
            advanceTimeBy(50)
            session.moveTo(20_000L + it * 10_000)
        }
        advanceTimeBy(650)
        assertEquals(40_000L, shown.last())
    }

    @Test fun fastHoldsIncludeTheTimeToDrawOnTheNextScreenRefresh() = runTest {
        val lag = mutableListOf<Long>()
        var cursor = 60_000L
        val session = PreviewSession(cursor, 0) { testScheduler.currentTime }
        backgroundScope.launch {
            session.run({ t -> delay(120); t }) { _, frame ->
                backgroundScope.launch {
                    delay(35)
                    if (testScheduler.currentTime >= 500) lag += cursor - frame
                }
            }
        }
        repeat(80) {
            advanceTimeBy(50)
            cursor += 60_000
            session.moveTo(cursor)
            runCurrent()
        }
        assertTrue("No progress while held: $lag", lag.size >= 15)
        assertTrue("Frames off by at least a minute: $lag", lag.count { it != 0L } <= 2)
    }
}
