package eu.emufii.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.SurfaceTexture
import android.util.AttributeSet
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.widget.FrameLayout

open class GameVideoSurface(
    context: Context,
    attrs: AttributeSet? = null,
    private val video: VideoSettings = VideoPreferences(context).read(),
) : FrameLayout(context, attrs) {
    interface Listener {
        fun created(surface: Surface)
        fun changed(surface: Surface) {}
        fun destroyed() {}
    }

    private val effect = VideoEffect(video)
    private val texture = if (effect.available) TextureView(context) else null
    val directSurface: SurfaceView? = if (texture == null) SurfaceView(context) else null
    private var listener: Listener? = null
    private var sourceWidth = 0
    private var sourceHeight = 0
    private var fixedBuffer = false
    val hasEffects: Boolean get() = texture != null

    @Volatile
    var surface: Surface? = null
        private set

    init {
        video.border.decorate(this)
        addView(texture ?: requireNotNull(directSurface), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        directSurface?.holder?.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) = attach(holder.surface)
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                listener?.changed(holder.surface)
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) = detach()
        })
        texture?.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                sizeTexture(texture)
                attach(Surface(texture))
            }
            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                sizeTexture(texture)
                surface?.let { listener?.changed(it) }
            }
            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                val old = surface
                detach()
                old?.release()
                return true
            }
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
        }
    }

    fun listen(listener: Listener) {
        this.listener = listener
        surface?.let(listener::created)
    }

    private fun attach(surface: Surface) {
        this.surface = surface
        listener?.created(surface)
    }

    private fun detach() {
        surface = null
        listener?.destroyed()
    }

    fun setBufferSize(width: Int, height: Int) {
        fixedBuffer = true
        setVideoSize(width, height)
        directSurface?.holder?.setFixedSize(width, height)
        texture?.surfaceTexture?.let(::sizeTexture)
    }

    private fun sizeTexture(texture: SurfaceTexture) {
        if (fixedBuffer && sourceWidth > 0 && sourceHeight > 0) {
            texture.setDefaultBufferSize(sourceWidth, sourceHeight)
        }
    }

    fun setVideoSize(width: Int, height: Int) {
        if (width == sourceWidth && height == sourceHeight) return
        sourceWidth = width
        sourceHeight = height
        updateEffect()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateEffect()
    }

    private fun updateEffect() {
        texture?.let { effect.apply(it, width.toFloat(), height.toFloat(), sourceWidth, sourceHeight) }
    }

    fun drawPixels(draw: (Canvas) -> Unit): Boolean {
        val target = surface?.takeIf { it.isValid } ?: return false
        val holder = directSurface?.holder
        val canvas = try {
            if (holder != null) holder.lockCanvas() else target.lockCanvas(null)
        } catch (_: IllegalArgumentException) {
            return false
        } catch (_: IllegalStateException) {
            return false
        } ?: return false
        var posted = true
        var drawingFailure: Throwable? = null
        try {
            draw(canvas)
        } catch (error: Throwable) {
            drawingFailure = error
            throw error
        } finally {
            try {
                if (holder != null) holder.unlockCanvasAndPost(canvas)
                else target.unlockCanvasAndPost(canvas)
            } catch (error: RuntimeException) {
                if (drawingFailure != null && drawingFailure !== error) drawingFailure.addSuppressed(error)
                else if (target.isValid) throw error
                posted = false
            }
        }
        return posted
    }
}
