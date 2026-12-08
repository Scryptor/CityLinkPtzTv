package tv.citylink.app.player

import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(UnstableApi::class)
class TvVideoDecoderTest {
    private val amlogic = avcDecoder("OMX.amlogic.avc.decoder.awesome2", hardware = true)

    @Test
    fun selectsGoogleDecoderEvenWhenX4qReportsSoftwareOnlyFalse() {
        val google = avcDecoder("OMX.google.h264.decoder", hardware = false)

        assertEquals(listOf(google), ugoosTvAvcDecoders(listOf(amlogic, google)))
    }

    @Test
    fun keepsAvailableDecoderWhenDeviceHasNoSoftwareAvcDecoder() {
        assertEquals(listOf(amlogic), ugoosTvAvcDecoders(listOf(amlogic)))
    }

    private fun avcDecoder(name: String, hardware: Boolean): MediaCodecInfo = MediaCodecInfo.newInstance(
        name, MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H264, null,
        hardware, false, hardware, false, false,
    )
}
