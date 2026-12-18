// SPDX-License-Identifier: GPL-3.0-only
package eu.emufii.app.retro.companion

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import eu.emufii.app.retro.companion.brawl.BrawlPresentationProbe

internal class HostSurfaceLuminance(private val surface: SurfaceView) {
    data class Observation(val level: Int, val capturedAtElapsedRealtimeMs: Long)

    private val handler = Handler(Looper.getMainLooper())
    private var bitmap: Bitmap? = null
    private var pixels = IntArray(0)
    private var pending = false
    private var closed = false
    private var requestedAt = 0L
    private var observation: Observation? = null

    fun poll(): Observation? {
        if (closed) return null
        val now = SystemClock.elapsedRealtime()
        if (!pending && now - requestedAt >= 100 && surface.width >= 16 && surface.height >= 16 && surface.holder.surface.isValid) {
            val width = minOf(320, surface.width)
            val height = (width.toLong() * surface.height / surface.width).toInt().coerceIn(12, 320)
            if (bitmap?.width != width || bitmap?.height != height) {
                bitmap?.recycle()
                bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                pixels = IntArray(width * height)
            }
            val destination = bitmap!!
            requestedAt = now
            pending = true
            try {
                PixelCopy.request(surface, destination, { result ->
                    pending = false
                    if (closed) {
                        destination.recycle()
                        bitmap = null
                    } else if (result == PixelCopy.SUCCESS) {
                        destination.getPixels(pixels, 0, width, 0, 0, width, height)
                        observation = Observation(BrawlPresentationProbe.level(pixels, width, height), SystemClock.elapsedRealtime())
                    }
                }, handler)
            } catch (_: IllegalArgumentException) {
                pending = false
            }
        }
        return observation?.takeIf { now - it.capturedAtElapsedRealtimeMs < 1500 }
    }

    fun close() {
        closed = true
        observation = null
        if (!pending) { bitmap?.recycle(); bitmap = null }
    }
}
