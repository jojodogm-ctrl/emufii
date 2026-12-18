package com.mpds.online

import android.view.Display

/**
 * Debug builds only: `adb shell setprop debug.emufii.virtual_panel 1` lets the emulator's second display, a virtual
 * presentation display, stand in for the Thor's built-in lower screen. Release and preview builds never accept it.
 */
object VirtualPanel {
    const val PROPERTY = "debug.emufii.virtual_panel"
    private const val TYPE_VIRTUAL = 5

    fun accepts(display: Display, debug: Boolean): Boolean =
        debug && accepts(debug, displayType(display), systemProperty(PROPERTY))

    fun accepts(debug: Boolean, type: Int?, property: String?): Boolean =
        debug && type == TYPE_VIRTUAL && property?.trim() == "1"

    // Display.getType and SystemProperties are hidden.
    private fun displayType(display: Display): Int? =
        runCatching { Display::class.java.getMethod("getType").invoke(display) as Int }.getOrNull()

    private fun systemProperty(name: String): String? =
        runCatching {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, name) as String
        }.getOrNull()
}
