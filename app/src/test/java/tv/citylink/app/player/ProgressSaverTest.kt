package tv.citylink.app.player

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressSaverTest {
    @Test fun flushOnStop() = runTest {
        val saved = mutableListOf<Triple<Int, Int, Int>>()
        val saver = ProgressSaver(backgroundScope, intervalMs = { 5000 }, now = { testScheduler.currentTime }) { e, p, d, _ -> saved += Triple(e, p, d); true }
        saver.onTick(episodeId = 9, positionSec = 120, durationSec = 1500, playing = true)
        saver.flush()
        advanceUntilIdle()
        assertEquals(listOf(Triple(9, 120, 1500)), saved)
        saver.flush() // без новых данных — повторно не шлём
        assertEquals(1, saved.size)
    }

    @Test fun intervalRespected() = runTest {
        var count = 0
        val saver = ProgressSaver(backgroundScope, intervalMs = { 5000 }, now = { testScheduler.currentTime }) { _, _, _, _ -> count++; true }
        for (sec in 1..5) {
            advanceTimeBy(1000)
            saver.onTick(1, sec, 1500, playing = true)
            runCurrent()
        }
        assertEquals(1, count)
        for (sec in 6..10) {
            advanceTimeBy(1000)
            saver.onTick(1, sec, 1500, playing = true)
            runCurrent()
        }
        assertEquals(2, count)
    }

    @Test fun pausedTicksDoNotSave() = runTest {
        var count = 0
        val saver = ProgressSaver(backgroundScope, intervalMs = { 1000 }, now = { testScheduler.currentTime }) { _, _, _, _ -> count++; true }
        repeat(5) { advanceTimeBy(1000); saver.onTick(1, 30, 1500, playing = false); runCurrent() }
        assertEquals(0, count)
    }

    @Test fun zeroPositionNotSaved() = runTest {
        var count = 0
        val saver = ProgressSaver(backgroundScope, intervalMs = { 1000 }, now = { testScheduler.currentTime }) { _, _, _, _ -> count++; true }
        saver.onTick(1, 0, 1500, playing = true)
        saver.flush()
        assertEquals(0, count)
    }

    @Test fun noOverlap() = runTest {
        var active = 0
        var maxActive = 0
        val saver = ProgressSaver(backgroundScope, intervalMs = { 1000 }, now = { testScheduler.currentTime }) { _, _, _, _ ->
            active++; maxActive = maxOf(maxActive, active); delay(3000); active--; true
        }
        repeat(6) { i ->
            advanceTimeBy(1000)
            saver.onTick(1, i + 1, 1500, playing = true)
            runCurrent()
        }
        launch { saver.flush() }
        advanceUntilIdle()
        assertEquals(1, maxActive)
    }
}
