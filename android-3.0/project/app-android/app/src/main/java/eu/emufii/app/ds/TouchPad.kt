package eu.emufii.app.ds

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mpds.online.NativeBridge.Keys
import eu.emufii.app.ds.TouchControl.*
import eu.emufii.app.library.Console

internal enum class TouchControl(val dsKey: Int = 0) {
    Dpad, X(Keys.X), Y(Keys.Y), A(Keys.A), B(Keys.B), L(Keys.L), R(Keys.R),
    Select(Keys.SELECT), Start(Keys.START), Menu,
    Up(Keys.UP), Right(Keys.RIGHT), Down(Keys.DOWN), Left(Keys.LEFT),
    One, Two, C, Z, Mode, Stick, CUp, CRight, CDown, CLeft,
}

internal enum class TouchPad(val faces: String, vararg val buttons: TouchControl) {
    Diamond("ABXY", X, Y, A, B, L, R, Select, Start),
    GameBoy("AB", A, B, Select, Start),
    Advance("AB", A, B, L, R, Select, Start),
    Nes("AB", A, B, Select, Start),
    MasterSystem("1 2", One, Two),
    MegaDrive("ABC XYZ", X, Y, Z, A, B, C, Mode, Start),
    N64("AB C", A, B, CUp, CRight, CDown, CLeft, Z, L, R, Start),
}

internal val Console.touchPad: TouchPad?
    get() = when (this) {
        Console.DS, Console.SNES -> TouchPad.Diamond
        Console.GB, Console.GBC -> TouchPad.GameBoy
        Console.GBA -> TouchPad.Advance
        Console.NES -> TouchPad.Nes
        Console.MASTER_SYSTEM -> TouchPad.MasterSystem
        Console.MEGA_DRIVE -> TouchPad.MegaDrive
        Console.N64 -> TouchPad.N64
        else -> null
    }

internal data class TouchViewport(val gameWidth: Dp, val padHeight: Dp, val padScale: Float)

internal fun DsTouchLayout.viewport(
    pad: TouchPad, width: Dp, height: Dp, aspect: Float, editing: Boolean, extra: Dp,
): TouchViewport {
    val controls = visible || editing
    val centered = (height - extra).coerceAtLeast(0.dp)
    if (height > width) {
        val minimum = when {
            !controls -> 56.dp
            pad == TouchPad.N64 -> 224.dp
            else -> 172.dp
        }
        val band = minOf(maxOf(56.dp, minimum - extra), centered * .27f)
        val game = minOf(width, (centered - band * 2) * aspect)
        val limit = if (pad == TouchPad.N64) 344.dp else 296.dp
        val bottom = minOf(limit, (centered - game / aspect) / 2 + extra)
        return TouchViewport(game, bottom, minOf(1f, bottom / minimum, width / 280.dp))
    }

    val rail = if (controls) railWidth(pad) else 100.dp
    val game = minOf(width - minOf(rail, width * .21f) * 2, centered * aspect)
    val side = (width - game) / 2
    val minimum = when {
        !controls -> 56.dp
        pad == TouchPad.N64 -> 360.dp
        else -> rail + targetSize * (if (TouchControl.L in pad.buttons) 3 else 2) + 32.dp
    }
    return TouchViewport(game, height, minOf(1f, side / rail, height / minimum))
}
