package tv.citylink.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class Mp2FrameDecoderTest {
    @Test
    fun decodesConsecutiveStereoFramesAndResetsOnDiscontinuity() {
        // Synthetic 1 kHz tone, 48 kHz stereo, 192 kbps MPEG Audio Layer II.
        val tone = checkNotNull(javaClass.getResourceAsStream("/tv/tone.mp2")).use { it.readBytes() }
        val decoder = Mp2FrameDecoder()
        val frameSize = 576
        val frames = tone.asList().chunked(frameSize).map { bytes ->
            decoder.decode(ByteBuffer.wrap(bytes.toByteArray())).let { pcm ->
                assertEquals(2304, pcm.bufferLength)
                assertEquals(2, pcm.channelCount)
                assertEquals(48_000, pcm.sampleFrequency)
                pcm.buffer.copyOf(pcm.bufferLength)
            }
        }
        assertEquals(5, frames.size)
        assertTrue(frames.last().any { it.toInt() > 1000 })
        assertTrue(frames.last().any { it.toInt() < -1000 })
        decoder.reset()
        val resetFrame = decoder.decode(ByteBuffer.wrap(tone, 0, frameSize))
        assertTrue(frames.first().contentEquals(resetFrame.buffer.copyOf(resetFrame.bufferLength)))
    }
}
