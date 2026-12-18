package eu.emufii.app.ui.nav

import androidx.compose.ui.geometry.Rect
import kotlin.math.abs
import kotlin.math.max

enum class NavDir {
    Up, Down, Left, Right;

    val opposite: NavDir
        get() = when (this) {
            Up -> Down
            Down -> Up
            Left -> Right
            Right -> Left
        }

    val isHorizontal: Boolean get() = this == Left || this == Right
}

enum class NavAxis { Horizontal, Vertical, Both }

internal fun NavAxis.holds(dir: NavDir): Boolean = when (this) {
    NavAxis.Horizontal -> dir.isHorizontal
    NavAxis.Vertical -> !dir.isHorizontal
    NavAxis.Both -> true
}

/**
 * The desktop's `navigation.ts` scoring, `gap + 2.5 × perpendicular`, pure so `NavGeometryTest` pins it. The
 * perpendicular part is the distance between the two extents rather than between centres: measured from
 * centres, a wide row below outscored the narrow switch right under the cursor, which then could not be reached
 * at all. The centres only break ties between overlapping candidates.
 */
object NavGeometry {

    const val PERPENDICULAR_WEIGHT = 2.5f
    const val ALIGN_WEIGHT = 0.1f

    /** Null when [to] does not lie beyond [from]'s edge in [dir]. [span] drops the centre tie-break: a whole list is one candidate. */
    fun score(from: Rect, to: Rect, dir: NavDir, tolerance: Float, span: Boolean = false): Float? {
        val gap: Float
        val offset: Float
        val align: Float
        when (dir) {
            NavDir.Right, NavDir.Left -> {
                if (dir == NavDir.Right && to.left < from.right - tolerance) return null
                if (dir == NavDir.Left && to.right > from.left + tolerance) return null
                gap = if (dir == NavDir.Right) to.left - from.right else from.left - to.right
                offset = apart(from.top, from.bottom, to.top, to.bottom)
                align = abs(to.center.y - from.center.y)
            }
            NavDir.Down, NavDir.Up -> {
                if (dir == NavDir.Down && to.top < from.bottom - tolerance) return null
                if (dir == NavDir.Up && to.bottom > from.top + tolerance) return null
                gap = if (dir == NavDir.Down) to.top - from.bottom else from.top - to.bottom
                offset = apart(from.left, from.right, to.left, to.right)
                align = abs(to.center.x - from.center.x)
            }
        }
        return max(gap, 0f) + PERPENDICULAR_WEIGHT * offset + if (span) 0f else ALIGN_WEIGHT * align
    }

    private fun apart(aStart: Float, aEnd: Float, bStart: Float, bEnd: Float): Float =
        max(0f, max(bStart - aEnd, aStart - bEnd))

    /** Index of the best candidate, or -1. Ties keep the earlier one, as the desktop's strict `<` does. */
    fun best(from: Rect, candidates: List<Rect>, dir: NavDir, tolerance: Float, span: (Int) -> Boolean = { false }): Int {
        var best = -1
        var bestScore = Float.POSITIVE_INFINITY
        candidates.forEachIndexed { i, rect ->
            val s = score(from, rect, dir, tolerance, span(i)) ?: return@forEachIndexed
            if (s < bestScore) {
                bestScore = s
                best = i
            }
        }
        return best
    }

    /**
     * Whether the cursor jumps rather than glides from [from] to [to]: the empty space between their edges is more than
     * a row of the cards' height (rows are 38 to 46 dp), or an eighth of the window's [shorter] side on a large screen.
     */
    fun distant(from: Rect, to: Rect, shorter: Float, density: Float): Boolean {
        val dx = max(0f, max(to.left - from.right, from.left - to.right))
        val dy = max(0f, max(to.top - from.bottom, from.top - to.bottom))
        val limit = max(DISTANT_DP * density, DISTANT_SHARE * shorter)
        return dx * dx + dy * dy > limit * limit
    }

    const val DISTANT_DP = 64f
    const val DISTANT_SHARE = 0.125f

    /** Reading order: top to bottom, then start to end, rows grouped within [rowSlack]. */
    fun first(candidates: List<Rect>, rowSlack: Float): Int {
        if (candidates.isEmpty()) return -1
        return candidates.indices.minWith(
            compareBy<Int> { (candidates[it].top / max(rowSlack, 1f)).toInt() }.thenBy { candidates[it].left }
        )
    }
}
