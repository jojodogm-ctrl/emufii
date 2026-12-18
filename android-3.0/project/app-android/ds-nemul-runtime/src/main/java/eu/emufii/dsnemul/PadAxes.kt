package eu.emufii.dsnemul

/** A gamepad d-pad reported as HAT axes (the Thor, most Bluetooth pads) or the left stick, folded into the
 * engine's key mask: bits 4 right, 5 left, 6 up, 7 down, as [NemulGameActivity] maps the d-pad keys. */
internal object PadAxes {
    const val RIGHT = 1 shl 4
    const val LEFT = 1 shl 5
    const val UP = 1 shl 6
    const val DOWN = 1 shl 7
    private const val DPAD = RIGHT or LEFT or UP or DOWN
    private const val THRESHOLD = 0.5f

    /** [keys] with its d-pad bits replaced by HAT + stick (threshold 0.5); every other button kept. */
    fun withAxes(keys: Int, hatX: Float, hatY: Float, stickX: Float, stickY: Float): Int {
        val x = hatX + stickX
        val y = hatY + stickY
        var mask = keys and DPAD.inv()
        if (x < -THRESHOLD) mask = mask or LEFT
        if (x > THRESHOLD) mask = mask or RIGHT
        if (y < -THRESHOLD) mask = mask or UP
        if (y > THRESHOLD) mask = mask or DOWN
        return mask
    }
}
