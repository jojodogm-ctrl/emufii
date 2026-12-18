package eu.emufii.app.artwork

import android.content.Context
import android.graphics.Bitmap
import androidx.core.content.edit
import kotlin.math.abs

/**
 * GameTDB files a Switch release sold only as a download under a stand-in sleeve: flat red, a banner in the
 * middle, a shop label below. It is not a box. Seen once, its address is kept so the ranking puts it behind every
 * real scan without fetching it again; it still prints when nothing else exists for the game.
 */
internal object EshopTemplates {
    private const val PREFS = "eshop-templates"
    private const val KEY = "urls"

    @Volatile
    private var urls: Set<String>? = null

    fun known(context: Context, url: String): Boolean = url in all(context)

    fun mark(context: Context, url: String) {
        val current = all(context)
        if (url in current) return
        val next = current + url
        urls = next
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putStringSet(KEY, next) }
    }

    private fun all(context: Context): Set<String> = urls ?: synchronized(this) {
        urls ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY, emptySet()).orEmpty().toSet().also { urls = it }
    }

    /** True for the red stand-in, decoded at any size; [wrap] reads the front half of a full sleeve. */
    fun looksLikeTemplate(bitmap: Bitmap, wrap: Boolean = false): Boolean = runCatching {
        val source = if (wrap) Bitmap.createBitmap(bitmap, bitmap.width / 2, 0, bitmap.width - bitmap.width / 2, bitmap.height) else bitmap
        val small = Bitmap.createScaledBitmap(source, GRID_W, GRID_H, true)
        // Both side margins under the Switch header and the band under the screenshot: on the stand-in they are all
        // the template's red (192, 0, 16); a real cover with a red header leaves them in its artwork.
        val cells = (HEADER_ROWS until GRID_H).flatMap { y -> listOf(0, 1, GRID_W - 2, GRID_W - 1).map { x -> x to y } } +
            (GRID_H - 4 until GRID_H).flatMap { y -> (0 until GRID_W).map { x -> x to y } }
        val red = cells.count { (x, y) ->
            val pixel = small.getPixel(x, y)
            abs(android.graphics.Color.red(pixel) - 192) <= 36 && android.graphics.Color.green(pixel) <= 36 && android.graphics.Color.blue(pixel) <= 48
        }
        red >= cells.size * 9 / 10
    }.getOrDefault(false)

    private const val GRID_W = 24
    private const val GRID_H = 36
    private const val HEADER_ROWS = 6
}
