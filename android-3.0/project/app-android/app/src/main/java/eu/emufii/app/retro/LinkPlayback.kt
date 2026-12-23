package eu.emufii.app.retro

import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.view.SurfaceHolder
import java.io.Closeable
import java.nio.ByteBuffer

internal class LinkPlayback(private val holder: SurfaceHolder, advance: Boolean) : Closeable {
    private val image = if (advance) Bitmap.createBitmap(240, 160, Bitmap.Config.RGB_565)
        else Bitmap.createBitmap(160, 144, Bitmap.Config.RGB_565)
    private val audio = runCatching {
        val format = AudioFormat.Builder()
            .setSampleRate(48000)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(4800 * 4, AudioTrack.getMinBufferSize(
                48000, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)))
            .build()
    }.getOrNull()
    private var primed = 0

    fun present(frame: ByteArray, samples: Int) {
        audio?.let {
            val written = it.write(frame, image.byteCount, samples * 4, AudioTrack.WRITE_NON_BLOCKING)
            if (primed < 2400 * 4 && written > 0) {
                primed += written
                if (primed >= 2400 * 4) it.play()
            }
        }
        if (!holder.surface.isValid) return
        image.copyPixelsFromBuffer(ByteBuffer.wrap(frame))
        val canvas = holder.lockCanvas() ?: return
        try {
            canvas.drawBitmap(image, null, canvas.clipBounds, null)
        } finally {
            holder.unlockCanvasAndPost(canvas)
        }
    }

    override fun close() {
        audio?.release()
        image.recycle()
    }
}
