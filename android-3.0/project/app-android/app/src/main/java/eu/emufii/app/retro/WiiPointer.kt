package eu.emufii.app.retro

internal object WiiPointer {
    data class Position(val x: Float, val y: Float)

    fun fromSurface(x: Float, y: Float, width: Int, height: Int, viewport: IntArray): Position? {
        if (width <= 0 || height <= 0 || viewport.size != 6 ||
            viewport[2] <= viewport[0] || viewport[3] <= viewport[1] ||
            viewport[4] <= 0 || viewport[5] <= 0 || !x.isFinite() || !y.isFinite()) return null
        val px = x / width * viewport[4]
        val py = y / height * viewport[5]
        return Position(
            ((px - viewport[0]) / (viewport[2] - viewport[0])).coerceIn(0f, 1f),
            ((py - viewport[1]) / (viewport[3] - viewport[1])).coerceIn(0f, 1f),
        )
    }
}
