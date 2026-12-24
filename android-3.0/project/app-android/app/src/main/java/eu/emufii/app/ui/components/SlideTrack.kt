package eu.emufii.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import eu.emufii.app.ui.theme.accentUi

/** A value along a track, 0 to 1, filled from [zero] to [at]: a finger slides its thumb, or taps where it goes. */
@Composable
internal fun SlideTrack(at: Float, modifier: Modifier = Modifier, zero: Float = 0f, enabled: Boolean = true, onSlide: (Float) -> Unit) {
    val slide by rememberUpdatedState(onSlide)
    val accent = accentUi()
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(
        modifier
            .fillMaxWidth()
            .height(THUMB + 6.dp)
            .pointerInput(enabled) { if (enabled) detectTapGestures { slide(share(it.x)) } }
            .pointerInput(enabled) { if (enabled) detectHorizontalDragGestures { change, _ -> slide(share(change.position.x)) } }
    ) {
        val r = THUMB.toPx() / 2f
        val y = size.height / 2f
        fun x(share: Float) = r + share.coerceIn(0f, 1f) * (size.width - r * 2f)
        val track = 4.5.dp.toPx()
        drawLine(ink.copy(alpha = 0.14f), Offset(r, y), Offset(size.width - r, y), track, StrokeCap.Round)
        if (zero > 0f && zero < 1f) drawLine(ink.copy(alpha = 0.5f), Offset(x(zero), y - 5.dp.toPx()), Offset(x(zero), y + 5.dp.toPx()), 1.dp.toPx())
        drawLine(accent, Offset(x(zero), y), Offset(x(at), y), track, StrokeCap.Round)
        drawCircle(Color.Black.copy(alpha = 0.16f), r + 0.6.dp.toPx(), Offset(x(at), y + 1.dp.toPx()))
        drawCircle(accent, r, Offset(x(at), y))
        drawCircle(Color.White, r - 1.6.dp.toPx(), Offset(x(at), y))
    }
}

private fun PointerInputScope.share(x: Float): Float =
    ((x - THUMB.toPx() / 2f) / (size.width - THUMB.toPx()).coerceAtLeast(1f)).coerceIn(0f, 1f)

private val THUMB = 13.dp
