package tv.citylink.app.camera

import org.junit.Assert.*
import org.junit.Test

class CameraStreamHealthTest {
    private var time = 0L
    private val health = CameraStreamHealth { time }

    @Test fun liveRequiresFrameAndAdvancingPlaylist() {
        health.playlist(7, 3, 5_000, ended = false)
        assertEquals(StreamHealth.Connecting, health.status())
        health.frame()
        assertEquals(StreamHealth.Connecting, health.status())
        health.playlist(8, 3, 5_000, ended = false)
        assertEquals(StreamHealth.Live, health.status())
        time = 14_999L
        health.playlist(8, 3, 5_000, ended = false)
        assertEquals(StreamHealth.Live, health.status())
        time++
        assertEquals(StreamHealth.Stalled, health.status())
    }

    @Test fun tenSecondClipWithEndListIsNotLiveEvenWithFrames() {
        health.playlist(0, 1, 10_000, ended = true)
        health.frame()
        assertEquals(StreamHealth.Ended, health.status())
    }

    @Test fun missingFrameTimesOutEvenWhenPlaylistAdvances() {
        health.playlist(0, 3, 10_000, ended = false)
        time = 11_999L
        health.playlist(3, 3, 10_000, ended = false)
        assertEquals(StreamHealth.Connecting, health.status())
        time++
        assertEquals(StreamHealth.Stalled, health.status())
    }

    @Test fun missingTargetDurationHasThirtySecondLimit() {
        health.playlist(0, 3, -1, ended = false)
        health.frame()
        health.playlist(0, 4, -1, ended = false)
        time = 29_999L
        assertEquals(StreamHealth.Live, health.status())
        time++
        assertEquals(StreamHealth.Stalled, health.status())
    }

    @Test fun noSegmentsAndPersistentBufferingAreNotALiveStream() {
        health.playlist(0, 0, 5_000, ended = false)
        assertEquals(StreamHealth.Stalled, health.status())
        val waiting = CameraStreamHealth { time }
        waiting.playlist(0, 3, 5_000, ended = false)
        waiting.frame()
        waiting.buffering(true)
        time = 15_000L
        waiting.playlist(3, 3, 5_000, ended = false)
        assertEquals(StreamHealth.Stalled, waiting.status())
    }

    @Test fun firstFrameDuringStartupBufferingIsNotProofOfPlayback() {
        health.buffering(true)
        health.playlist(1, 3, 5_000, ended = false)
        time = 3_000
        health.frame()
        health.playlist(2, 3, 5_000, ended = false)
        assertEquals(StreamHealth.Connecting, health.status())
        time = 17_999
        health.playlist(5, 3, 5_000, ended = false)
        assertEquals(StreamHealth.Connecting, health.status())
        time++
        assertEquals(StreamHealth.Stalled, health.status())
    }

    @Test fun leavingStartupBufferingAllowsALiveStream() {
        health.buffering(true)
        health.playlist(1, 3, 5_000, ended = false)
        health.frame()
        health.playlist(2, 3, 5_000, ended = false)
        health.buffering(false)
        assertEquals(StreamHealth.Live, health.status())
    }
}
