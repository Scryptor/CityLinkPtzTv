package tv.citylink.app.player

import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

internal fun isUgoosX4q(): Boolean =
    Build.MANUFACTURER.equals("UGOOS", ignoreCase = true) && Build.MODEL.equals("X4Q", ignoreCase = true)

@OptIn(UnstableApi::class)
internal fun DefaultRenderersFactory.configureTvVideoDecoder(): DefaultRenderersFactory {
    if (isUgoosX4q()) {
        // The X4Q's Amlogic decoder and graphics driver can deadlock when IPTV playback stops.
        setMediaCodecSelector { mimeType, secure, tunneling ->
            val decoders = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
            if (mimeType == MimeTypes.VIDEO_H264) ugoosTvAvcDecoders(decoders) else decoders
        }
    }
    return this
}

@OptIn(UnstableApi::class)
internal fun ugoosTvAvcDecoders(decoders: List<MediaCodecInfo>): List<MediaCodecInfo> =
    // Ugoos firmware reports softwareOnly=false for the Google AVC decoder.
    decoders.filter { it.softwareOnly || it.name == "OMX.google.h264.decoder" }.ifEmpty { decoders }
