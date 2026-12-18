package eu.emufii.app.retro

internal object DolphinPad {
    // App-only button bits: excluded from the Remote mask and its GC projection.
    const val NUNCHUK_C_BIT = 12
    const val NUNCHUK_Z_BIT = 13
    fun usesNunchuk(productCode: String?, companionProfile: Int = 0) = companionProfile == 5 || productCode?.startsWith("RMG") == true
    private const val TOUCH_IR_HALF_RANGE = 244
    private const val TOUCH_IR_CENTER_Y = 466
    data class IrPosition(val x: Float, val y: Float) {
        fun move(dx: Float, dy: Float) = if (!dx.isFinite() || !dy.isFinite()) this else
            IrPosition((x - dx * TOUCH_IR_HALF_RANGE).coerceIn(40f, 983f),
                (y + dy * TOUCH_IR_HALF_RANGE).coerceIn(0f, 1022f))
    }
    fun irFromAxes(axes: FloatArray): IrPosition {
        fun axis(value: Float) = if (value.isFinite()) value.coerceIn(-1f, 1f) else 0f
        return IrPosition(512 + axis(axes[2]) * 450, 384 + axis(axes[3]) * 330)
    }
    fun record(wii: Boolean, buttons: Int, axes: FloatArray, sideways: Boolean = false,
               pointer: WiiPointer.Position? = null, shakeAcceleration: Int = 0, productCode: String? = null, irPosition: IrPosition? = null): ByteArray {
        val out = ByteArray(if (wii) 44 else 8)
        fun word(offset: Int, value: Int) {
            out[offset] = value.toByte()
            out[offset + 1] = (value shr 8).toByte()
        }
        fun stick(value: Float) = (value.coerceIn(-1f, 1f) * 127).toInt().toByte()
        fun trigger(value: Float) = (value.coerceIn(0f, 1f) * 255).toInt()
        var gc = buttons
        if (wii) {
            gc = 0
            for ((remote, pad) in listOf(0 to 8, 1 to 9, 2 to 12, 4 to 10, 5 to 11,
                8 to 3, 9 to 2, 10 to 0, 11 to 1)) {
                if (buttons and (1 shl remote) != 0) gc = gc or (1 shl pad)
            }
        }
        if (axes[4] > 0.5f) gc = gc or (1 shl 6)
        if (axes[5] > 0.5f) gc = gc or (1 shl 5)
        word(0, gc)
        out[2] = stick(axes[0]); out[3] = stick(-axes[1])
        out[4] = stick(axes[2]); out[5] = stick(-axes[3])
        out[6] = trigger(axes[4]).toByte(); out[7] = trigger(axes[5]).toByte()
        if (wii) {
            out[8] = 0x20
            if (usesNunchuk(productCode)) {
                // Dolphin Nunchuk calibration: min32, center128, max224.
                // Android Y points down; the Nunchuk report's Y points up.
                fun nunchukStick(value: Float): Byte {
                    val unit = if (value.isFinite()) value.coerceIn(-1f, 1f) else 0f
                    val magnitude = (kotlin.math.abs(unit) * 96 + 0.5f).toInt()
                    return (128 + if (unit < 0f) -magnitude else magnitude).toByte()
                }
                out[8] = 0x21 // visible IR retained; extension variant1 = Nunchuk
                out[36] = nunchukStick(axes[0]); out[37] = nunchukStick(-axes[1])
                // 10-bit resting acceleration512/512/716, zero low bits.
                out[38] = 0x80.toByte(); out[39] = 0x80.toByte(); out[40] = 0xB3.toByte()
                var released = 0x03 // Z=bit0, C=bit1; zero means pressed
                if (buttons and (1 shl NUNCHUK_C_BIT) != 0) released = released and 0x02.inv()
                if (buttons and (1 shl NUNCHUK_Z_BIT) != 0) released = released and 0x01.inv()
                out[41] = released.toByte()
            }
            var remote = buttons and 0x0F7F
            if (sideways) {
                remote = remote and 0x0F00.inv()
                for ((screen, physical) in listOf(8 to 11, 9 to 10, 10 to 8, 11 to 9)) {
                    if (buttons and (1 shl screen) != 0) remote = remote or (1 shl physical)
                }
            }
            word(10, remote)
            var tiltX = 0
            var tiltY = 0
            var vertical = 0
            if (axes[4] > 0.5f) {
                val xTilt = axes[2].coerceIn(-1f, 1f)
                val yTilt = axes[3].coerceIn(-1f, 1f)
                tiltX = (xTilt * 104).toInt()
                tiltY = (yTilt * 104).toInt()
                vertical = (104 * (kotlin.math.sqrt((1 - xTilt * xTilt - yTilt * yTilt).coerceAtLeast(0f)) - 1)).toInt()
            }
            word(12, tiltX + shakeAcceleration)
            word(14, tiltY + shakeAcceleration)
            word(16, vertical + shakeAcceleration)
            val x = irPosition?.x?.takeIf { it.isFinite() }?.coerceIn(40f, 983f)?.toInt() ?: pointer?.let { (512 + (1 - 2 * it.x) * TOUCH_IR_HALF_RANGE).toInt() }
                ?: (512 + axes[2].coerceIn(-1f, 1f) * 450).toInt()
            val y = irPosition?.y?.takeIf { it.isFinite() }?.coerceIn(0f, 1022f)?.toInt() ?: pointer?.let { (TOUCH_IR_CENTER_Y + (2 * it.y - 1) * TOUCH_IR_HALF_RANGE).toInt() }
                ?: (384 + axes[3].coerceIn(-1f, 1f) * 330).toInt()
            for (i in 0..3) {
                val px = if (i < 2) x + if (i == 0) -40 else 40 else 1023
                val py = if (i < 2) y else 1023
                val at = 18 + i * 3
                out[at] = px.toByte(); out[at + 1] = py.toByte()
                out[at + 2] = (5 or ((px shr 8) shl 4) or ((py shr 8) shl 6)).toByte()
            }
        }
        return out
    }
}
