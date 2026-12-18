package eu.emufii.app.ui.sky

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import eu.emufii.app.ui.theme.LocalEmufiiDarkTheme

/** The PC rail's glyphs, same 24-unit grid and 2.1 stroke. */
enum class SkyGlyph { Library, Music, Sessions, Friends, Settings, Search, Add }

@Composable
fun SkyIcon(glyph: SkyGlyph, color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    val path = GLYPHS.getValue(glyph)
    Canvas(modifier.size(size)) {
        val unit = this.size.minDimension / 24f
        scale(unit, unit, pivot = Offset.Zero) {
            drawPath(
                path,
                color = color,
                style = Stroke(width = 2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
internal fun EmbossedSkyIcon(glyph: SkyGlyph, modifier: Modifier) {
    val path = GLYPHS.getValue(glyph)
    val dark = LocalEmufiiDarkTheme.current
    val ink = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val highlight = if (dark) lerp(ink, Color(0xFFFFF8E8), 0.85f) else muted
    val middle = if (dark) lerp(ink, Color(0xFFE6E0D9), 0.75f) else muted
    val base = lerp(muted, ink, 0.12f)
    val edge = if (dark) lerp(muted, Color.Black, 0.32f) else base
    val shadow = if (dark) Color.Black.copy(alpha = 0.65f) else muted.copy(alpha = 0.16f)
    Spacer(modifier.drawWithCache {
        val unit = size.minDimension / 24f
        val stroke = Stroke(width = 1.85f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val face = Brush.linearGradient(
            0f to highlight, 0.45f to middle, 1f to base,
            start = Offset.Zero, end = Offset(6.72f, 24f)
        )
        onDrawBehind {
            scale(unit, unit, pivot = Offset.Zero) {
                translate(top = 1.55f) { drawPath(path, shadow, style = stroke) }
                translate(top = 0.58f) { drawPath(path, edge, style = stroke) }
                translate(top = -0.48f) { drawPath(path, face, style = stroke) }
            }
        }
    })
}

private fun svg(d: String): Path = PathParser().parsePathString(d).toPath()

private fun roundRect(x: Float, y: Float, w: Float, h: Float, r: Float) =
    Path().apply { addRoundRect(RoundRect(Rect(x, y, x + w, y + h), CornerRadius(r))) }

private fun circle(cx: Float, cy: Float, r: Float) =
    Path().apply { addOval(Rect(cx - r, cy - r, cx + r, cy + r)) }

private fun Path.with(other: Path): Path = apply { addPath(other) }

private val GLYPHS: Map<SkyGlyph, Path> = mapOf(
    SkyGlyph.Library to roundRect(3.5f, 4f, 7f, 16f, 2f).with(roundRect(13.5f, 4f, 7f, 16f, 2f)),
    SkyGlyph.Music to svg("M9 18V5l12-2v13").with(circle(6f, 18f, 3f)).with(circle(18f, 16f, 3f)),
    SkyGlyph.Sessions to svg("M3 11.4l.5-3.1A3 3 0 0 1 6.4 5.8h6.2a3 3 0 0 1 2.9 2.3")
        .with(svg("M10.4 10.6h6.8a3.2 3.2 0 0 1 3.1 2.6l.6 3.4a1.7 1.7 0 0 1-2.9 1.5l-1.2-1.4h-6l-1.2 1.4a1.7 1.7 0 0 1-2.9-1.5l.6-3.4a3.2 3.2 0 0 1 3.1-2.6z"))
        .with(svg("M11.4 14.1h2.6M12.7 12.8v2.6M17.3 13.6v.01")),
    SkyGlyph.Friends to circle(9f, 8.5f, 3.5f)
        .with(svg("M2.5 20c.8-3.6 3.4-5.3 6.5-5.3s5.7 1.7 6.5 5.3"))
        .with(svg("M16 5.2a3.4 3.4 0 0 1 0 6.6M18.5 14.9c1.6.8 2.6 2.4 3 5.1")),
    SkyGlyph.Settings to circle(12f, 12f, 3f)
        .with(svg("M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z")),
    SkyGlyph.Search to circle(11f, 11f, 7f).with(svg("M21 21 16.65 16.65")),
    SkyGlyph.Add to svg("M12 5v14M5 12h14"),
)
