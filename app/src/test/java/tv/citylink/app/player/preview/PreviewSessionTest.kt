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
        val session = PreviewSession(10_000, 0)
        backgroundScope.launch {
            session.run({ testScheduler.currentTime }, { t ->
                requested += t
                delay(125)
                t
            }) { shown += it }
        }
        repeat(20) {
            advanceTimeBy(50)
            session.moveTo(20_000L + 10_000 * it)
        }
        advanceTimeBy(500)
        assertTrue(shown.size in 5..7)
        assertEquals(requested, shown)
        assertEquals(210_000L, shown.last())
        assertEquals(shown.sorted().distinct(), shown)
    }

    @Test fun reversalCancelsInFlightAndDiscardsOlderResponse() = runTest {
        var cancelled = false
        val shown = mutableListOf<Long>()
        val session = PreviewSession(100_000, 90_000)
        backgroundScope.launch {
            session.run({ testScheduler.currentTime }, { t ->
                if (t == 100_000L) try { awaitCancellation() } finally { cancelled = true }
                t
            }) { shown += it }
        }
        runCurrent()
        session.moveTo(90_000)
        runCurrent()
        assertTrue(cancelled)
        assertEquals(listOf(90_000L), shown)
    }

    @Test fun lateFrameIsSkippedButLastTargetGetsAChance() = runTest {
        val shown = mutableListOf<Long>()
        val session = PreviewSession(10_000, 0)
        backgroundScope.launch {
            session.run({ testScheduler.currentTime }, { t ->
                if (t == 10_000L) delay(350)
                t
            }) { shown += it }
        }
        advanceTimeBy(50)
        session.moveTo(20_000)
        advanceTimeBy(400)
        assertEquals(listOf(20_000L), shown)
    }

    @Test fun failuresDoNotBlockLaterTargetsOrCommit() = runTest {
        val shown = mutableListOf<Long>()
        val session = PreviewSession(10_000, 0)
        val job = backgroundScope.launch {
            session.run({ testScheduler.currentTime }, { t ->
                when (t) {
                    10_000L -> error("decoder unavailable")
                    20_000L -> null
                    40_000L -> awaitCancellation()
                    else -> t
                }
            }) { shown += it }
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
}
