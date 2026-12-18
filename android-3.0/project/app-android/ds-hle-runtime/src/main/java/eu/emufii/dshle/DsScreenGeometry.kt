package eu.emufii.dshle

enum class DsScreenArrangement(val bufferWidth: Int, val bufferHeight: Int) {
    STACKED(256, 384), SIDE_BY_SIDE(512, 192), TOP_ONLY(256, 192)
}

object DsScreenGeometry {
    data class Size(val width: Int, val height: Int)
    data class Touch(val x: Int, val y: Int)

    fun fit(arrangement: DsScreenArrangement, width: Int, height: Int): Size {
        if (width <= 0 || height <= 0) return Size(0, 0)
        val scale = minOf(width.toDouble() / arrangement.bufferWidth, height.toDouble() / arrangement.bufferHeight)
        return Size((arrangement.bufferWidth * scale).toInt().coerceAtLeast(1),
            (arrangement.bufferHeight * scale).toInt().coerceAtLeast(1))
    }

    fun touch(arrangement: DsScreenArrangement, width: Int, height: Int, x: Float, y: Float): Touch? =
        when (arrangement) {
            DsScreenArrangement.STACKED -> lowerTouch(width, height, x, y * 2 - height)
            DsScreenArrangement.SIDE_BY_SIDE -> lowerTouch(width, height, x * 2 - width, y)
            DsScreenArrangement.TOP_ONLY -> null
        }

    fun lowerTouch(width: Int, height: Int, x: Float, y: Float): Touch? {
        if (width <= 0 || height <= 0 || !x.isFinite() || !y.isFinite() || x < 0 || y < 0 || x >= width || y >= height) return null
        return Touch((x * 256 / width).toInt().coerceIn(0, 255), (y * 192 / height).toInt().coerceIn(0, 191))
    }
}
