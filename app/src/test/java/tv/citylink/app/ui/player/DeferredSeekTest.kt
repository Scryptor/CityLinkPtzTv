package tv.citylink.app.ui.player

import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeferredSeekTest {
    @Test fun nudgesAccumulateAndCommitAfterSilence() = runTest {
        val commits = mutableListOf<Long>()
        val seek = DeferredSeek(backgroundScope, commitDelayMs = 700) { commits += it }
        repeat(3) { seek.nudge(+10, currentMs = 60_000, durationMs = 1_000_000) }
        assertEquals(90_000L, seek.target.value)
        advanceTimeBy(699); runCurrent()
        assertEquals(emptyList<Long>(), commits)
        advanceTimeBy(2); runCurrent()
        assertEquals(listOf(90_000L), commits)
        assertNull(seek.target.value)
    }

    @Test fun commitNow() = runTest {
        val commits = mutableListOf<Long>()
        val seek = DeferredSeek(backgroundScope, commitDelayMs = 700) { commits += it }
        seek.nudge(-10, currentMs = 60_000, durationMs = 1_000_000)
        seek.commitNow()
        assertEquals(listOf(50_000L), commits)
        advanceTimeBy(2000); runCurrent()
        assertEquals(1, commits.size)
        seek.commitNow() // нечего коммитить
        assertEquals(1, commits.size)
    }

    @Test fun clamped() = runTest {
        val seek = DeferredSeek(backgroundScope, commitDelayMs = 700) {}
        seek.nudge(-30, currentMs = 5_000, durationMs = 100_000)
        assertEquals(0L, seek.target.value)
        seek.cancel()
        seek.nudge(+60, currentMs = 95_000, durationMs = 100_000)
        assertEquals(99_000L, seek.target.value)
    }

    @Test fun ignoredWhenDurationUnknown() = runTest {
        val seek = DeferredSeek(backgroundScope, commitDelayMs = 700) {}
        seek.nudge(+10, currentMs = 30_000, durationMs = 0)
        assertNull(seek.target.value)
    }
}
