package com.mpds.online

import android.graphics.Bitmap
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.addCallback
import eu.emufii.dshle.DsRuntimeControls
import eu.emufii.video.GameVideoSurface
import eu.emufii.video.VideoSettings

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
    private var ownedSink: ((Bitmap) -> Unit)? = null
    private val ui=android.os.Handler(android.os.Looper.getMainLooper())
    private val updateWaiting=object:Runnable {
        override fun run() {
            if(!GameLink.bottomShouldRun || roomControls !== GameLink.runtimeUi) { finish();return }
            ui.postDelayed(this,200)
        }
    }

    class AspectSurface(ctx: android.content.Context, video: VideoSettings) : GameVideoSurface(ctx, video = video) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val aw = MeasureSpec.getSize(widthMeasureSpec)
            val ah = MeasureSpec.getSize(heightMeasureSpec)
            var h = ah
            var w = h * DsView.DS_W / DsView.DS_H
            if (w > aw) { w = aw; h = w * DsView.DS_H / DsView.DS_W }
            super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val owner = GameLink.runtimeUi ?: run { finish(); return }
        roomControls = owner
        surface = AspectSurface(this, owner.video)
        surface.setBufferSize(DsView.DS_W, DsView.DS_H)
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
        surface.drawPixels { canvas -> canvas.drawBitmap(bmp, null, canvas.clipBounds, null) }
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
