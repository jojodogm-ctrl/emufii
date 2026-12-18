package com.mpds.online

import android.graphics.Bitmap
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

/**
 * Process-wide bridge between the two activities that make up the dual-screen game on AYN Thor-class clamshells:
 *  - [MainActivity] on the TOP panel (display 0): renders the DS top screen, owns the emulation/render loop.
 *  - [BottomScreenActivity] on the BOTTOM panel (display N): renders the DS touch screen + takes stylus touch.
 *
 * Both activities live in the same process, so a plain singleton is the simplest safe channel. Input is merged from
 * every source (overlay buttons, and the physical gamepad handled in BOTH activities so key focus landing on either
 * display still drives the game). The render thread (in MainActivity's DsView) pushes each bottom framebuffer to
 * [bottomSink], which BottomScreenActivity sets to blit into its surface.
 */
object GameLink {
    @Volatile internal var runtimeUi: eu.emufii.dshle.DsRuntimeControls? = null
    internal val notices=RoomGameNotices()
    // ---- input (all volatile: written on UI/input threads, read on the render thread) ----
    @Volatile var overlay = 0
    @Volatile private var padKeys = 0
    @Volatile private var padAxes = 0
    @Volatile var touchX = 0
    @Volatile var touchY = 0
    @Volatile var touchDown = false

    fun buttonMask(): Int = overlay or padKeys or padAxes

    fun setTouch(x: Int, y: Int, down: Boolean) { touchX = x; touchY = y; touchDown = down }

    fun releaseTouchControls() {
        overlay = 0
        setTouch(0, 0, false)
    }

    fun releaseControls() {
        releaseTouchControls()
        padKeys = 0
        padAxes = 0
    }

    fun dispatchPadKey(event: KeyEvent): Boolean {
        val bit = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> NativeBridge.Keys.A
            KeyEvent.KEYCODE_BUTTON_B -> NativeBridge.Keys.B
            KeyEvent.KEYCODE_BUTTON_X -> NativeBridge.Keys.X
            KeyEvent.KEYCODE_BUTTON_Y -> NativeBridge.Keys.Y
            KeyEvent.KEYCODE_BUTTON_L1 -> NativeBridge.Keys.L
            KeyEvent.KEYCODE_BUTTON_R1 -> NativeBridge.Keys.R
            KeyEvent.KEYCODE_BUTTON_START -> NativeBridge.Keys.START
            KeyEvent.KEYCODE_BUTTON_SELECT -> NativeBridge.Keys.SELECT
            KeyEvent.KEYCODE_DPAD_UP -> NativeBridge.Keys.UP
            KeyEvent.KEYCODE_DPAD_DOWN -> NativeBridge.Keys.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> NativeBridge.Keys.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> NativeBridge.Keys.RIGHT
            else -> return event.isFromSource(InputDevice.SOURCE_GAMEPAD) || event.isFromSource(InputDevice.SOURCE_JOYSTICK)
        }
        if (runtimeUi?.state?.value?.awaitingFrame == true) return true
        when (event.action) {
            KeyEvent.ACTION_DOWN -> padKeys = padKeys or bit
            KeyEvent.ACTION_UP -> padKeys = padKeys and bit.inv()
        }
        return true
    }

    fun dispatchPadMotion(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) && !event.isFromSource(InputDevice.SOURCE_GAMEPAD)) return false
        if (runtimeUi?.state?.value?.awaitingFrame == true) return true
        val hx = event.getAxisValue(MotionEvent.AXIS_HAT_X) + event.getAxisValue(MotionEvent.AXIS_X)
        val hy = event.getAxisValue(MotionEvent.AXIS_HAT_Y) + event.getAxisValue(MotionEvent.AXIS_Y)
        var m = 0
        if (hx < -0.5f) m = m or NativeBridge.Keys.LEFT
        if (hx >  0.5f) m = m or NativeBridge.Keys.RIGHT
        if (hy < -0.5f) m = m or NativeBridge.Keys.UP
        if (hy >  0.5f) m = m or NativeBridge.Keys.DOWN
        padAxes = m
        return true
    }

    // ---- bottom framebuffer out (set by BottomScreenActivity, invoked by the DsView render thread) ----
    @Volatile var bottomSink: ((Bitmap) -> Unit)? = null

    // ---- lifecycle signal: MainActivity sets false to ask the bottom activity to finish ----
    @Volatile var bottomShouldRun = false
}
