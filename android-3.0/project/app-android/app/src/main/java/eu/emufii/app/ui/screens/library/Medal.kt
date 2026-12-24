package eu.emufii.app.ui.screens.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** An app's box, for what never had one: its icon on a coin, [size] across with the edge that shows on its right. */
@Composable
internal fun Medal(icon: ImageBitmap?, size: Dp, modifier: Modifier = Modifier, shadow: Boolean = true) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Spacer(Modifier.fillMaxSize().then(if (shadow) Modifier.footShadow(-size * 0.04f) else Modifier).drawWithCache {
            val edge = this.size.minDimension * EDGE
            val r = (this.size.minDimension - edge) / 2f
            val at = Offset(r, r)
            val gold = Brush.sweepGradient(Gold, at)
            val side = Brush.verticalGradient(listOf(GoldLit, GoldDeep), startY = 0f, endY = r * 2f)
            val face = Brush.radialGradient(0f to Color.White, 0.7f to FaceMid, 1f to FaceLow, center = Offset(r * 0.74f, r * 0.64f), radius = r * 1.35f)
            val hair = 0.9.dp.toPx()
            onDrawBehind {
                drawCircle(side, r, Offset(at.x + edge, at.y + edge * 0.15f))
                rotate(GOLD_FROM, at) { drawCircle(gold, r, at) }
                drawCircle(Color.White.copy(alpha = 0.5f), r - hair / 2f, at, style = Stroke(hair))
                drawCircle(face, r * FACE, at)
                drawCircle(GoldDeep.copy(alpha = 0.5f), r * FACE, at, style = Stroke(hair))
            }
        })
        if (icon != null) Image(icon, null, Modifier.offset(x = -size * (EDGE / 2f), y = -size * (EDGE / 2f)).size(size * ICON))
    }
}

/** The dark at the foot of what stands on a plate, reaching [spread] past its sides. */
internal fun Modifier.footShadow(spread: Dp = 5.dp): Modifier = drawWithCache {
    val reach = size.width / 2f + spread.toPx()
    val foot = Offset(size.width / 2f, size.height)
    val dark = Brush.radialGradient(0f to FootInk, 0.6f to FootInk.copy(alpha = FootInk.alpha * 0.45f), 1f to Color.Transparent, center = foot, radius = reach)
    onDrawBehind {
        scale(1f, FOOT_DEPTH.toPx() / reach, foot) { drawCircle(dark, reach, foot) }
    }
}

private val FootInk = Color(0xFF342C26).copy(alpha = 0.42f)
private val FOOT_DEPTH = 5.dp
private const val EDGE = 0.045f
private const val FACE = 0.83f
private const val ICON = 0.5f
private const val GOLD_FROM = 120f
private val GoldDeep = Color(0xFF7F5E20)
private val GoldLit = Color(0xFFB98F3B)
private val FaceMid = Color(0xFFEBE7E1)
private val FaceLow = Color(0xFFD9D4CC)
private val Gold = listOf(
    Color(0xFFF8ECC0), Color(0xFFC79A3C), Color(0xFFFFF5D2), Color(0xFFB28128), Color(0xFFF1DC9A), Color(0xFFC79A3C), Color(0xFFF8ECC0),
)
