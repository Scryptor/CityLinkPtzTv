package tv.citylink.app.player

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.decoder.CryptoConfig
import androidx.media3.decoder.DecoderException
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.SimpleDecoder
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DecoderAudioRenderer
import androidx.media3.extractor.MpegAudioUtil
import javazoom.jl.decoder.Bitstream
import javazoom.jl.decoder.Decoder
import javazoom.jl.decoder.JavaLayerException
import javazoom.jl.decoder.SampleBuffer
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
internal class Mp2AudioRenderer(
    eventHandler: Handler,
    eventListener: AudioRendererEventListener,
    sink: AudioSink,
) : DecoderAudioRenderer<Mp2Decoder>(eventHandler, eventListener, sink) {
    override fun getName() = "Mp2AudioRenderer"

    override fun supportsFormatInternal(format: Format): Int = when {
        format.sampleMimeType != MimeTypes.AUDIO_MPEG_L2 -> C.FORMAT_UNSUPPORTED_TYPE
        format.cryptoType != C.CRYPTO_TYPE_NONE -> C.FORMAT_UNSUPPORTED_DRM
        !sinkSupportsFormat(mp2OutputFormat(format)) -> C.FORMAT_UNSUPPORTED_SUBTYPE
        else -> C.FORMAT_HANDLED
    }

    override fun createDecoder(format: Format, cryptoConfig: CryptoConfig?) = Mp2Decoder(mp2OutputFormat(format))
    override fun getOutputFormat(decoder: Mp2Decoder): Format = decoder.outputFormat

    private fun mp2OutputFormat(format: Format): Format =
        Util.getPcmFormat(C.ENCODING_PCM_16BIT, format.channelCount, format.sampleRate)
}

@OptIn(UnstableApi::class)
internal class Mp2Decoder(
    val outputFormat: Format,
) : SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, DecoderException>(
    arrayOfNulls(8), arrayOfNulls(8),
) {
    private val frames = Mp2FrameDecoder()

    override fun getName() = "JLayer MP2"
    override fun createInputBuffer() = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)
    override fun createOutputBuffer() = SimpleDecoderOutputBuffer(::releaseOutputBuffer)
    override fun createUnexpectedDecodeException(error: Throwable) = DecoderException("MP2 decode failed", error)

    override fun decode(
        inputBuffer: DecoderInputBuffer,
        outputBuffer: SimpleDecoderOutputBuffer,
        reset: Boolean,
    ): DecoderException? {
        if (reset) frames.reset()
        val pcm = try {
            frames.decode(checkNotNull(inputBuffer.data))
        } catch (error: JavaLayerException) {
            return createUnexpectedDecodeException(error)
        } catch (error: LinkageError) {
            return createUnexpectedDecodeException(error)
        }
        if (pcm.channelCount != outputFormat.channelCount || pcm.sampleFrequency != outputFormat.sampleRate) {
            return DecoderException("MP2 channel count or sample rate changed")
        }
        outputBuffer.init(inputBuffer.timeUs, pcm.bufferLength * 2)
            .asShortBuffer().put(pcm.buffer, 0, pcm.bufferLength)
        return null
    }
}

@OptIn(UnstableApi::class)
internal class Mp2FrameDecoder {
    private val source = FrameInputStream()
    private val frameHeader = MpegAudioUtil.Header()
    private var bitstream: Bitstream? = null
    private var decoder = Decoder()

    fun decode(frame: ByteBuffer): SampleBuffer {
        val headerData = frame.duplicate().order(ByteOrder.BIG_ENDIAN)
        require(headerData.remaining() >= 4 && frameHeader.setForHeaderData(headerData.int))
        require(frameHeader.mimeType == MimeTypes.AUDIO_MPEG_L2 && frameHeader.frameSize == frame.remaining())

        // Media3 feeds one complete MPEG audio frame per sample. Keep the decoder
        // across frames so its synthesis filters keep their history.
        source.frame = frame
        val stream = bitstream ?: Bitstream(source).also { bitstream = it }
        try {
            val header = checkNotNull(stream.readFrame()) { "Missing MP2 frame" }
            return decoder.decodeFrame(header, stream) as SampleBuffer
        } finally {
            stream.closeFrame()
            source.frame = null
        }
    }

    fun reset() {
        bitstream = null
        decoder = Decoder()
    }

    private class FrameInputStream : InputStream() {
        var frame: ByteBuffer? = null

        override fun read(): Int = frame?.takeIf { it.hasRemaining() }?.get()?.toInt()?.and(0xff) ?: -1

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val current = frame ?: return -1
            val count = minOf(length, current.remaining())
            if (count == 0) return -1
            current.get(bytes, offset, count)
            return count
        }
    }
}
