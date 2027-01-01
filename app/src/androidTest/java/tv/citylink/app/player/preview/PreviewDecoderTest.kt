package tv.citylink.app.player.preview

import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewDecoderTest {
    // Synthetic red clip, generated with ffmpeg -f lavfi -i color=c=red:s=160x96:r=25
    // -frames:v 3 -c:v libx264 -profile:v main -bsf:v filter_units=remove_types=6 -f mpegts preview-red.ts
    @Test fun decodesIndependentRedFramesAfterMissingData() {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("preview-red.ts")
            .use { it.readBytes() }
        PreviewDecoder().use { decoder ->
            repeat(3) {
                assertNull(decoder.decode(bytes.copyOf(200), 1128))
                assertNull(decoder.decode(bytes, 130_000))
                val frame = checkNotNull(decoder.decode(bytes, 1128))
                assertEquals(5 * frame.height, 3 * frame.width)
                val pixel = frame.getPixel(frame.width / 2, frame.height / 2)
                assertTrue(Color.red(pixel) > 200 && Color.green(pixel) < 60 && Color.blue(pixel) < 60)
            }
        }
    }
}
