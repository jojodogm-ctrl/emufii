package eu.emufii.app.gameart

/** A decoded picture: ARGB [pixels] row after row, 0 where nothing is drawn. */
internal class Raster(val width: Int, val height: Int, val pixels: IntArray) {
    companion object {
        /** The largest side of a picture this package decodes. */
        const val MAX_SIDE = 512
    }
}
