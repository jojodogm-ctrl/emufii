package eu.emufii.app.ui.screens.library

import eu.emufii.app.artwork.manualCacheKey
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Bump when the same game would come out of [spineLayout] or [spineInks] looking different: every spine kept is made again. */
internal const val SPINE_GENERATOR = 1

internal enum class SpineSource { Own, Printed, Made }

internal class Spine<T>(val source: SpineSource, val image: T)

/**
 * The spine of a game's case, picked the same way by the shelf, the box viewer and a flat thumbnail: the player's
 * own, else the one its release prints (a scan, or the strip of its wrap), else one made in the style of its box.
 */
internal inline fun <T : Any> resolveSpine(own: () -> T?, printed: () -> T?, made: () -> T?): Spine<T>? =
    own()?.let { Spine(SpineSource.Own, it) }
        ?: printed()?.let { Spine(SpineSource.Printed, it) }
        ?: made()?.let { Spine(SpineSource.Made, it) }

/** The shelf's rule for a scan: wider than half its length, it is not a spine. */
internal fun spineShaped(width: Int, height: Int): Boolean = min(width, height) * 2 <= max(width, height)

/** What a console's real cases print their spine on. */
internal enum class SpineBase { Black, White, Cover }

internal fun spineBase(model: String): SpineBase = when (model) {
    "gamecube", "ps2", "psp", "retail-bluray" -> SpineBase.Black
    "wii", "ds", "three_ds" -> SpineBase.White
    // Cardboard boxes and Switch sleeves carry the cover's own colour round the edge.
    else -> SpineBase.Cover
}

internal data class SpineInks(val paper: Int, val title: Int, val band: Int, val label: Int)

/** [tone] is the cover's, null for a grey one. */
internal fun spineInks(base: SpineBase, tone: Int?): SpineInks {
    val colour = tone?.let { it or OPAQUE }
    val paper = when (base) {
        SpineBase.Black -> BLACK_PAPER
        SpineBase.White -> WHITE_PAPER
        SpineBase.Cover -> colour ?: GREY_PAPER
    }
    val band = if (base == SpineBase.Cover) shade(paper) else colour ?: GREY_BAND
    return SpineInks(paper, legibleOn(paper), band, legibleOn(band))
}

/** White or black, whichever stands out more. */
internal fun legibleOn(paper: Int): Int = if (contrast(WHITE, paper) >= contrast(BLACK, paper)) WHITE else BLACK

/** The WCAG contrast ratio, 1 to 21. */
internal fun contrast(ink: Int, paper: Int): Float {
    val a = luminance(ink)
    val b = luminance(paper)
    return (max(a, b) + 0.05f) / (min(a, b) + 0.05f)
}

private fun luminance(argb: Int): Float {
    fun channel(shift: Int): Float {
        val c = (argb shr shift and 0xFF) / 255f
        return if (c <= 0.03928f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    }
    return 0.2126f * channel(16) + 0.7152f * channel(8) + 0.0722f * channel(0)
}

private fun shade(argb: Int): Int {
    fun channel(shift: Int) = ((argb shr shift and 0xFF) * BAND_SHADE).toInt() shl shift
    return OPAQUE or channel(16) or channel(8) or channel(0)
}

internal data class SpineText(val text: String, val size: Float)

/**
 * [text] on one line no longer than [room]: shrunk from [size] down to [floor], then cut short. [measure] gives a
 * text's length at a size.
 */
internal fun fitSpineText(text: String, size: Float, floor: Float, room: Float, measure: (String, Float) -> Float): SpineText {
    var fitted = size
    var length = measure(text, fitted)
    while (length > room && fitted > floor) {
        // A font's advance is not quite proportional to its size: a step at least, until it fits.
        fitted = max(floor, min(fitted * room / length, fitted - 0.5f))
        length = measure(text, fitted)
    }
    if (length <= room) return SpineText(text, fitted)
    for (kept in text.length - 1 downTo 1) {
        if (text[kept - 1].isHighSurrogate()) continue
        val cut = text.take(kept).trimEnd() + ELLIPSIS
        if (measure(cut, fitted) <= room) return SpineText(cut, fitted)
    }
    return SpineText("", fitted)
}

/**
 * Where the lines go, in pixels from the head of the spine: a band [band] long with the console's name, then the
 * title from [titleStart], both read from the head down unless the band is wide enough to set the name [across].
 */
internal class SpineLayout(val band: Float, val across: Boolean, val label: SpineText, val title: SpineText, val titleStart: Float)

internal fun spineLayout(width: Int, height: Int, console: String, title: String, measure: (String, Float) -> Float): SpineLayout {
    // The type follows the spine's breadth, up to what a line needs: a cardboard box's edge is five disc cases wide.
    val unit = min(width.toFloat(), height * UNIT_SHARE)
    val pad = unit * 0.3f
    val across = width > unit * 1.4f
    val label = fitSpineText(console, unit * 0.36f, unit * 0.12f, if (across) width - unit * 0.24f else height * BAND_SHARE - 2f * pad, measure)
    val band = if (across) unit * 0.8f else measure(label.text, label.size) + 2f * pad
    val start = band + pad
    val size = min(width * 0.56f, height * TITLE_SHARE)
    return SpineLayout(band, across, label, fitSpineText(title, size, unit * 0.32f, height - start - pad, measure), start)
}

/** A spine to make: all it is drawn from, and so all its [key] is made of. */
internal class SpineDesign(val model: String, val console: String, val title: String, tone: Int?, val height: Int) {
    val width = spineWidth(model, height)
    val inks = spineInks(spineBase(model), tone)
    val key = manualCacheKey(
        listOf(SPINE_GENERATOR, model, console, width, height, inks.paper, inks.title, inks.band, inks.label, title).joinToString("\n")
    )
}

/** How a picture is laid on a spine: [turned] a quarter when it lies on its side, then scaled. */
internal class SpineFit(val turned: Boolean, val scale: Float)

/**
 * A scan keeps its whole length, as the shelf fits it. A picture of the player's [cover]s the spine instead, what
 * runs over cropped evenly: whatever its shape it comes out a spine's.
 */
internal fun spineFit(width: Int, height: Int, spineWidth: Int, spineHeight: Int, cover: Boolean): SpineFit {
    val along = spineHeight.toFloat() / max(width, height)
    val wide = spineWidth.toFloat() / min(width, height)
    return SpineFit(width > height, if (cover) max(along, wide) else along)
}

private const val OPAQUE = 0xFF shl 24
private const val WHITE = -1
private const val BLACK = OPAQUE
private const val BLACK_PAPER = 0xFF121214.toInt()
private const val WHITE_PAPER = 0xFFF4F3EF.toInt()
private const val GREY_PAPER = 0xFF3B3B42.toInt()
private const val GREY_BAND = 0xFF8C8C94.toInt()
private const val BAND_SHADE = 0.62f
private const val ELLIPSIS = "…"
private const val UNIT_SHARE = 0.09f
private const val TITLE_SHARE = 0.075f
private const val BAND_SHARE = 0.22f
