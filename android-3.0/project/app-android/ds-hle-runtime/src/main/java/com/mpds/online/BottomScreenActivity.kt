package com.mpds.online

import android.graphics.Bitmap
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.addCallback
import eu.emufii.dshle.DsRuntimeControls

/**
 * The DS BOTTOM screen, launched by [MainActivity] directly onto the Thor's lower panel via
 * ActivityOptions.setLaunchDisplayId(displayId). A real Activity (not a Presentation) so it works even when the
 * iiSU launcher / AYN Dual Screen Assistant owns that display and keeps it out of the presentation-display category.
 *
 * Renders the DS bottom framebuffer 1:1 into a 256x192 fixed surface (GPU-composited upscale, letterboxed to keep
 * 4:3) and hosts the touch UI. Both activities dispatch the physical gamepad to GameLink.
 */
class BottomScreenActivity : androidx.activity.ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(eu.emufii.dshle.DsHleRuntime.localeContext(newBase))
    }

    private lateinit var surface: AspectSurface
    private lateinit var panel: FrameLayout
    private var roomControls: DsRuntimeControls? = null
    @Volatile private var ready = false
    private var ownedSink: ((Bitmap) -> Unit)? = null
    private val ui=android.os.Handler(android.os.Looper.getMainLooper())
    private val updateWaiting=object:Runnable {
        override fun run() {
            if(!GameLink.bottomShouldRun || roomControls !== GameLink.runtimeUi) { finish();return }
            ui.postDelayed(this,200)
        }
    }

    class AspectSurface(ctx: android.content.Context) : SurfaceView(ctx) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val aw = MeasureSpec.getSize(widthMeasureSpec)
            val ah = MeasureSpec.getSize(heightMeasureSpec)
            var h = ah
            var w = h * DsView.DS_W / DsView.DS_H
            if (w > aw) { w = aw; h = w * DsView.DS_H / DsView.DS_W }
            setMeasuredDimension(w, h)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val owner = GameLink.runtimeUi ?: run { finish(); return }
        roomControls = owner
        surface = AspectSurface(this)
        surface.holder.setFixedSize(DsView.DS_W, DsView.DS_H)
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) { ready = true }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) { ready = false }
        })
        panel = FrameLayout(this).apply {
            addView(eu.emufii.dshle.DsHleRuntime.createUi(this@BottomScreenActivity, owner.onTouchDisplay(surface)))
        }
        setContentView(panel)
        onBackPressedDispatcher.addCallback(this) { owner.navigationBack() }
        ui.post(updateWaiting)

        ownedSink = { bmp -> blit(bmp) }
        GameLink.bottomSink = ownedSink
        android.util.Log.i("MPDS-life", "BottomScreenActivity created on display ${display?.displayId}")
    }

    override fun onStart() {
        super.onStart()
        roomControls?.panelWindow?.value = panel
    }

    override fun onStop() {
        if (roomControls?.panelWindow?.compareAndSet(panel, null) == true) GameLink.releaseTouchControls()
        super.onStop()
    }

    private fun blit(bmp: Bitmap) {
        if (!ready) return
        val c = surface.holder.lockCanvas() ?: return
        try { c.drawBitmap(bmp, 0f, 0f, null) } finally { surface.holder.unlockCanvasAndPost(c) }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val owner = roomControls ?: return super.dispatchKeyEvent(event)
        if (owner.state.value.lobbyVisible) return owner.navigationKey(event) || super.dispatchKeyEvent(event)
        return GameLink.dispatchPadKey(event) || super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val owner = roomControls ?: return super.dispatchGenericMotionEvent(event)
        if (owner.state.value.lobbyVisible) return owner.navigationMotion(event) || super.dispatchGenericMotionEvent(event)
        return GameLink.dispatchPadMotion(event) || super.dispatchGenericMotionEvent(event)
    }

    override fun onDestroy() {
        ui.removeCallbacks(updateWaiting)
        super.onDestroy()
        if (GameLink.bottomSink === ownedSink) {
            GameLink.bottomSink = null
        }
        android.util.Log.i("MPDS-life", "BottomScreenActivity destroyed")
    }
}
