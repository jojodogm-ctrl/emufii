package eu.emufii.app.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object JingleLevelDecoder {
    /** Measure only the part heard in the carousel, regardless of the cached file's extension. */
    suspend fun measure(file: File, durationLimitMs: Long): Float? = withContext(Dispatchers.IO) {
        if (durationLimitMs <= 0) return@withContext null
        withTimeoutOrNull(5_000L) {
            val source = MediaExtractor()
            try {
                file.inputStream().use { source.setDataSource(it.fd) }
                val track = (0 until source.trackCount).firstOrNull {
                    source.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: return@withTimeoutOrNull null
                source.selectTrack(track)
                val format = source.getTrackFormat(track)
                if (format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_RAW) {
                    readPcm(source, format, durationLimitMs)
                } else {
                    decode(source, format, durationLimitMs)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            } finally {
                source.release()
            }
        }
    }

    private suspend fun readPcm(source: MediaExtractor, format: MediaFormat, limitMs: Long): Float? {
        val window = PcmWindow(format, limitMs)
        var buffer = ByteBuffer.allocateDirect(32 * 1024)
        while (!window.full) {
            currentCoroutineContext().ensureActive()
            val size = source.sampleSize
            if (size < 0) break
            if (size > 1024 * 1024) return null
            if (size > buffer.capacity()) buffer = ByteBuffer.allocateDirect(size.toInt())
            buffer.clear()
            if (source.readSampleData(buffer, 0) < 0) break
            window.consume(buffer)
            if (!source.advance()) break
        }
        return window.gain()
    }

    private suspend fun decode(source: MediaExtractor, format: MediaFormat, limitMs: Long): Float? {
        val codec = MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputEnded = false
            var window: PcmWindow? = null
            while (window?.full != true) {
                currentCoroutineContext().ensureActive()
                val input = if (inputEnded) -1 else codec.dequeueInputBuffer(0)
                if (input >= 0) {
                    val buffer = requireNotNull(codec.getInputBuffer(input))
                    val pts = source.sampleTime
                    val size = source.readSampleData(buffer, 0)
                    if (size < 0) {
                        inputEnded = true
                        codec.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    } else {
                        codec.queueInputBuffer(input, 0, size, pts, 0)
                        source.advance()
                    }
                }

                val output = codec.dequeueOutputBuffer(info, if (input < 0) 10_000L else 0L)
                if (output < 0) continue
                try {
                    if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        val pcm = window ?: PcmWindow(codec.getOutputFormat(output), limitMs).also { window = it }
                        pcm.consume(requireNotNull(codec.getOutputBuffer(output)))
                    }
                } finally {
                    codec.releaseOutputBuffer(output, false)
                }
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
            }
            return window?.gain()
        } finally {
            codec.release()
        }
    }

    private class PcmWindow(format: MediaFormat, limitMs: Long) {
        private val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).also { require(it in 8_000..384_000) }
        private val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).also { require(it in 1..8) }
        private val encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        private val sampleBytes = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> 1
            AudioFormat.ENCODING_PCM_16BIT -> 2
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 4
            else -> throw IllegalArgumentException("Unsupported PCM encoding")
        }
        private val meter = JingleLevelMeter(rate, channels)
        private val frameLimit = minOf(limitMs, Long.MAX_VALUE / rate) * rate / 1000
        private var frames = 0L
        val full get() = frames >= frameLimit

        fun consume(buffer: ByteBuffer) {
            buffer.order(ByteOrder.nativeOrder())
            val count = minOf(frameLimit - frames, (buffer.remaining() / (sampleBytes * channels)).toLong()).toInt()
            val samples = count * channels
            when (encoding) {
                AudioFormat.ENCODING_PCM_16BIT -> repeat(samples) { meter.addSample(buffer.short / 32768.0) }
                AudioFormat.ENCODING_PCM_FLOAT -> repeat(samples) { meter.addSample(buffer.float.toDouble()) }
                AudioFormat.ENCODING_PCM_8BIT -> repeat(samples) { meter.addSample(((buffer.get().toInt() and 255) - 128) / 128.0) }
                AudioFormat.ENCODING_PCM_32BIT -> repeat(samples) { meter.addSample(buffer.int / 2147483648.0) }
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> repeat(samples) {
                    val low = buffer.get().toInt() and 255
                    val mid = buffer.get().toInt() and 255
                    val high = buffer.get().toInt()
                    meter.addSample(((high shl 16) or (mid shl 8) or low) / 8388608.0)
                }
            }
            frames += count
        }

        fun gain() = if (frames > 0) meter.gain() else null
    }
}
