package tv.citylink.app.player.preview

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.exoplayer.MediaExtractorCompat
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import java.io.Closeable

/** Один программный декодер на жест. Аппаратный декодер остаётся у основного плеера. */
@OptIn(UnstableApi::class)
internal class PreviewDecoder : Closeable {
    private var codec: MediaCodec? = null
    private var pixels = IntArray(0)

    fun decode(bytes: ByteArray, expectedBytes: Int): Bitmap? {
        if (bytes.size < 5 * TsExtractor.TS_PACKET_SIZE) return null
        // Видеокадр может занимать несколько PES. Границу кадра находит Media3.
        val extractor = MediaExtractorCompat(
            {
                arrayOf(TsExtractor(
                    TsExtractor.MODE_HLS, TsExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA,
                    SubtitleParser.Factory.UNSUPPORTED, TimestampAdjuster(0),
                    DefaultTsPayloadReaderFactory(), TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES,
                ))
            },
            { ByteArrayDataSource(bytes) },
        )
        try {
            extractor.setDataSource(Uri.EMPTY, 0)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_AVC
            } ?: return null
            extractor.selectTrack(track)
            if (extractor.sampleSize !in 1L..PreviewSource.MAX_FRAME_BYTES.toLong() ||
                extractor.sampleFlags and MediaCodec.BUFFER_FLAG_KEY_FRAME == 0) return null
            // Размер из индекса включает служебные данные TS. Если сервер отдал
            // другой клип (например, начало фильма), не кешируем чужой кадр.
            if (extractor.sampleSize !in (expectedBytes * 9L / 10 - 2048)..(expectedBytes + 2048L)) return null
            val decoder = codec ?: start(extractor.getTrackFormat(track)) ?: return null
            val input = decoder.dequeueInputBuffer(50_000)
            if (input < 0) return null
            val size = extractor.readSampleData(checkNotNull(decoder.getInputBuffer(input)), 0)
            if (size <= 0) return null
            decoder.queueInputBuffer(input, 0, size, 0,
                MediaCodec.BUFFER_FLAG_KEY_FRAME or MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            val info = MediaCodec.BufferInfo()
            repeat(3) {
                val output = decoder.dequeueOutputBuffer(info, 200_000)
                if (output == MediaCodec.INFO_TRY_AGAIN_LATER) return null
                if (output >= 0) {
                    try {
                        return decoder.getOutputImage(output)?.use { image -> thumbnail(image) }
                    } finally {
                        decoder.releaseOutputBuffer(output, false)
                    }
                }
            }
            return null
        } finally {
            extractor.release()
            codec?.flush()
        }
    }

    private fun start(format: MediaFormat): MediaCodec? {
        if (format.getInteger(MediaFormat.KEY_WIDTH) !in 1..1920 ||
            format.getInteger(MediaFormat.KEY_HEIGHT) !in 1..1088) return null
        // На X4Q у OMX.google.h264.decoder неверный признак softwareOnly.
        val name = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull {
            !it.isEncoder && (it.name == "OMX.google.h264.decoder" || it.name == "c2.android.avc.decoder")
        }?.name ?: return null
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, PreviewSource.MAX_FRAME_BYTES)
        val result = MediaCodec.createByCodecName(name)
        try {
            result.configure(format, null, null, 0)
            result.start()
        } catch (e: Exception) {
            result.release()
            throw e
        }
        codec = result
        return result
    }

    // Одно значение яркости на пару U/V. Читаем строки целиком, без JNI-вызова на пиксель.
    private fun thumbnail(image: Image): Bitmap {
        val crop = image.cropRect
        require(crop.width() in 2..1920 && crop.height() in 2..1088)
        val w = crop.width() / 2
        val h = crop.height() / 2
        if (pixels.size < w * h) pixels = IntArray(w * h)
        val (y, u, v) = image.planes
        require(y.pixelStride == 1 && u.pixelStride in 1..2 && v.pixelStride in 1..2)
        val rowY = ByteArray(w * 2)
        val rowU = ByteArray((w - 1) * u.pixelStride + 1)
        val rowV = ByteArray((w - 1) * v.pixelStride + 1)
        val us = u.pixelStride
        val vs = v.pixelStride
        for (row in 0 until h) {
            y.buffer.position((crop.top + 2 * row) * y.rowStride + crop.left)
            y.buffer.get(rowY)
            u.buffer.position((crop.top / 2 + row) * u.rowStride + crop.left / 2 * us)
            u.buffer.get(rowU)
            v.buffer.position((crop.top / 2 + row) * v.rowStride + crop.left / 2 * vs)
            v.buffer.get(rowV)
            for (x in 0 until w) {
                val luma = 298 * ((rowY[x * 2].toInt() and 255) - 16) + 128
                val cb = (rowU[x * us].toInt() and 255) - 128
                val cr = (rowV[x * vs].toInt() and 255) - 128
                val r = ((luma + 459 * cr) shr 8).coerceIn(0, 255)
                val g = ((luma - 55 * cb - 136 * cr) shr 8).coerceIn(0, 255)
                val b = ((luma + 541 * cb) shr 8).coerceIn(0, 255)
                pixels[row * w + x] = (r shl 16) or (g shl 8) or b or 0xff000000.toInt()
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.RGB_565)
    }

    override fun close() {
        val old = codec
        codec = null
        old?.release()
    }
}
