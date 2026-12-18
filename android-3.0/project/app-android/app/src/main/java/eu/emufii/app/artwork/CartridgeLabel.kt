package eu.emufii.app.artwork

import android.graphics.Bitmap
import eu.emufii.app.library.Console
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The printed label on a photo of a whole 3DS, DS or Switch card: the card's label mesh prints it rather than the
 * cover. Null whenever the photo does not read as one upright card, or as its label alone.
 */
internal object CartridgeLabel {
    /**
     * Label width / height, card width / height, the label's margins in the card (left, top, right, bottom), and how
     * far down an opaque photo its header may start to be the label alone.
     */
    enum class Format(val aspect: Double, val cardAspect: Double, val margins: DoubleArray, val header: Double) {
        // Measured where each sample's GameTDB label lands on its LaunchBox photo: 20 3DS, 15 DS, 17 Switch cards.
        // archive.org's 3DS gamecard scans start their logo by 7.6 % of their height, opaque photos of whole cards
        // past 13 %. No source photographs a DS label alone, and a DS card's logo starts as high as 0.5 %.
        THREE_DS(.94, .945, doubleArrayOf(.107, .102, .106, .108), .1),
        DS(.92, .94, doubleArrayOf(.097, .047, .094, .126), 0.0),
        SWITCH(.74, .69, doubleArrayOf(.076, .072, .069, .131), .03),
    }

    fun format(console: Console): Format? = when (console) {
        Console.THREE_DS -> Format.THREE_DS
        Console.DS -> Format.DS
        Console.SWITCH -> Format.SWITCH
        else -> null
    }

    fun find(bitmap: Bitmap, format: Format): PhysicalCrop? = runCatching { shrunk(bitmap) { pixels, width, height -> find(pixels, width, height, format) } }.getOrNull()

    fun umd(bitmap: Bitmap): PhysicalCrop? = runCatching { shrunk(bitmap, ::umd) }.getOrNull()

    /** Box-averaged down to [SIDE] a row at a time: the 1024 px photo is never copied whole. */
    private fun <T> shrunk(bitmap: Bitmap, use: (IntArray, Int, Int) -> T): T {
        val factor = (max(bitmap.width, bitmap.height) + SIDE - 1) / SIDE
        val width = bitmap.width / factor
        val height = bitmap.height / factor
        val row = IntArray(bitmap.width)
        val sums = LongArray(width * 4)
        val small = IntArray(width * height)
        for (y in 0 until height) {
            sums.fill(0)
            for (dy in 0 until factor) {
                bitmap.getPixels(row, 0, bitmap.width, 0, y * factor + dy, bitmap.width, 1)
                for (x in 0 until width * factor) {
                    val pixel = row[x]
                    val alpha = (pixel ushr 24).toLong()
                    val at = x / factor * 4
                    sums[at] += alpha
                    sums[at + 1] += alpha * (pixel shr 16 and 0xFF)
                    sums[at + 2] += alpha * (pixel shr 8 and 0xFF)
                    sums[at + 3] += alpha * (pixel and 0xFF)
                }
            }
            for (x in 0 until width) {
                val alpha = sums[x * 4]
                if (alpha == 0L) continue
                small[y * width + x] = ((alpha / (factor * factor)).toInt() shl 24) or ((sums[x * 4 + 1] / alpha).toInt() shl 16) or
                    ((sums[x * 4 + 2] / alpha).toInt() shl 8) or (sums[x * 4 + 3] / alpha).toInt()
            }
        }
        return use(small, width, height)
    }

    /**
     * The printed disc of a UMD scan, as a square round its centre: LaunchBox scans the disc in its caddy, whose white
     * the disc's print would carry along its rim. Walking in from the caddy's outline, the disc starts where the white stops.
     */
    fun umd(argb: IntArray, width: Int, height: Int): PhysicalCrop? {
        if (width < MIN_SIDE || height < MIN_SIDE) return null
        val centreX = width / 2.0
        val centreY = height / 2.0
        fun at(radius: Double, dx: Double, dy: Double): Int? {
            val x = (centreX + radius * dx).toInt()
            val y = (centreY + radius * dy).toInt()
            return if (x in 0 until width && y in 0 until height) argb[y * width + x] else null
        }
        val radii = (0 until 360 step 5).mapNotNull { degrees ->
            val dx = cos(Math.toRadians(degrees.toDouble()))
            val dy = sin(Math.toRadians(degrees.toDouble()))
            var radius = hypot(centreX, centreY)
            while (radius > .3 * width && at(radius, dx, dy)?.let { it ushr 24 >= 128 } != true) radius--
            if (radius <= .3 * width) return@mapNotNull null
            var inner = radius
            var gap = 0
            while (radius > .3 * width && gap <= 2) {
                val pixel = at(radius, dx, dy) ?: break
                val low = min(pixel shr 16 and 0xFF, min(pixel shr 8 and 0xFF, pixel and 0xFF))
                val high = max(pixel shr 16 and 0xFF, max(pixel shr 8 and 0xFF, pixel and 0xFF))
                if (low > 200 && high - low < 30) { inner = radius; gap = 0 } else gap++
                radius--
            }
            inner / width
        }.sorted()
        if (radii.isEmpty()) return null
        val median = radii[radii.size / 2]
        // A white disc stops the walk inside its own print, at radii that disagree round it; measured 0.42 to 0.47.
        if (median < .4 || radii.count { abs(it - median) < .012 } < radii.size * .8) return null
        val radius = median * width
        return PhysicalCrop((centreX - radius) / width, (centreY - radius) / height, 2 * radius / width, 2 * radius / height)
    }

    fun find(argb: IntArray, width: Int, height: Int, format: Format): PhysicalCrop? {
        if (width < MIN_SIDE || height < MIN_SIDE) return null
        val opaque = argb.all { it ushr 24 >= 128 }
        val corners = intArrayOf(argb[0], argb[width - 1], argb[(height - 1) * width], argb[height * width - 1])
        // An opaque photo on a plain backdrop: the backdrop is what its four corners share.
        val ground = if (opaque && corners.all { a -> corners.all { b -> difference(a, b) <= BACKDROP } })
            (0..2).fold(0) { colour, channel -> colour or (corners.sumOf { it shr 8 * channel and 0xFF } / 4 shl 8 * channel) } else null
        val rows = IntArray(height)
        val columns = IntArray(width)
        for (y in 0 until height) for (x in 0 until width) {
            val pixel = argb[y * width + x]
            if (pixel ushr 24 >= 128 && (ground == null || difference(pixel, ground) > BACKDROP)) { rows[y]++; columns[x]++ }
        }
        val top = rows.indexOfFirst { it > width * .2 }
        val left = columns.indexOfFirst { it > height * .2 }
        if (top < 0 || left < 0) return null
        val bottom = rows.indexOfLast { it > width * .2 } + 1
        val right = columns.indexOfLast { it > height * .2 } + 1
        val cardWidth = right - left
        val cardHeight = bottom - top
        fun pixel(x: Int, y: Int) = argb[y * width + x]

        // A label scanned alone can have a margin as plain as a shell all round: its header settles it first.
        if (opaque && abs(ln(cardWidth.toDouble() / cardHeight / format.aspect)) <= LABEL_SLACK && headerAtTop(argb, width, left, top, right, bottom, format))
            return PhysicalCrop(left.toDouble() / width, top.toDouble() / height, cardWidth.toDouble() / width, cardHeight.toDouble() / height)
        if (!shellAround(argb, width, left, top, right, bottom, format.margins)) return null
        if (abs(ln(cardWidth.toDouble() / cardHeight / format.cardAspect)) > CARD_SLACK) return null

        val prior = doubleArrayOf(left + format.margins[0] * cardWidth, top + format.margins[1] * cardHeight,
            right - format.margins[2] * cardWidth, bottom - format.margins[3] * cardHeight)
        val span = intArrayOf(cardWidth, cardHeight, cardWidth, cardHeight)
        val outer = intArrayOf(left, top, right, bottom)
        val options = (0 until 4).map { side ->
            val vertical = side % 2 == 0
            val length = if (vertical) width else height
            val lines = if (vertical) top + (cardHeight * .3).toInt() until top + (cardHeight * .7).toInt()
                else left + (cardWidth * .25).toInt() until left + (cardWidth * .75).toInt()
            fun strength(line: Int, at: Int): Int = when {
                at <= 0 || at >= length - 1 -> 0
                vertical -> difference(pixel(at + 1, line), pixel(at - 1, line))
                else -> difference(pixel(line, at + 1), pixel(line, at - 1))
            }
            // Less room inward: the top of the logo's letters and of the code line draw lines as straight as an edge.
            var low = (prior[side] - (if (side < 2) OUTWARD else INWARD) * span[side]).toInt()
            var high = (prior[side] + (if (side < 2) INWARD else OUTWARD) * span[side]).toInt() + 1
            // Never the card's own outline, nor the bevel along it.
            val keep = max(3, (.02 * span[side]).toInt())
            if (side < 2) low = max(low, outer[side] + keep) else high = min(high, outer[side] - keep)
            low = max(low, 1)
            high = min(high, length - 1)
            val hits = DoubleArray(length)
            val near = DoubleArray(length)
            val marked = BooleanArray(length)
            for (line in lines) {
                marked.fill(false)
                for (at in low until high) {
                    val here = strength(line, at)
                    if (here >= EDGE && here >= strength(line, at - 1) && here > strength(line, at + 1)) {
                        hits[at]++
                        marked[at - 1] = true; marked[at] = true; marked[at + 1] = true
                    }
                }
                for (at in marked.indices) if (marked[at]) near[at]++
            }
            val count = max(1, lines.count())
            (low until high).filter { at ->
                near[at] / count >= SUPPORT && near[at] >= near[at - 1] && near[at] > near[at + 1]
            }.map { at ->
                val weight = hits[at - 1] + hits[at] + hits[at + 1]
                // The label starts a pixel past the line its edge draws.
                at + (hits[at + 1] - hits[at - 1]) / weight + (if (side < 2) 1 else -1) to near[at] / count
            }.sortedByDescending { it.second }.take(3).ifEmpty { return null }
        }
        var best: DoubleArray? = null
        var bestScore = Double.NEGATIVE_INFINITY
        // A rim or a recess draws a line beside the label's own edge on some shells: the label's lines are those whose
        // rectangle has the label's proportions, nearest where the label usually sits.
        for ((l, supportL) in options[0]) for ((t, supportT) in options[1]) for ((r, supportR) in options[2]) for ((b, supportB) in options[3]) {
            if (r <= l || b <= t) continue
            val error = abs(ln((r - l) / (b - t) / format.aspect))
            if (error > SLACK) continue
            val edges = doubleArrayOf(l, t, r, b)
            val offset = (0 until 4).sumOf { abs(edges[it] - prior[it]) / span[it] }
            val score = supportL + supportT + supportR + supportB - 4 * error - 4 * offset
            if (score > bestScore) { bestScore = score; best = edges }
        }
        val (l, t, r, b) = best ?: return null
        // Two percent in from each edge: a sliver of shell along the label shows, two percent of its margin does not.
        val insetX = INSET * (r - l)
        val insetY = INSET * (b - t)
        return PhysicalCrop((l + insetX) / width, (t + insetY) / height, (r - l - 2 * insetX) / width, (b - t - 2 * insetY) / height)
    }

    /** A plain band of shell down each side of the card, much the same colour all round: a photo of the label alone has none. */
    private fun shellAround(argb: IntArray, width: Int, left: Int, top: Int, right: Int, bottom: Int, margins: DoubleArray): Boolean {
        val cardWidth = right - left
        val cardHeight = bottom - top
        fun band(side: Int, size: Int) = (.015 * size).toInt() + 1 to max((.015 * size).toInt() + 2, (min(.05, margins[side] - .015) * size).toInt())
        val (leftIn, leftOut) = band(0, cardWidth)
        val (topIn, topOut) = band(1, cardHeight)
        val (rightIn, rightOut) = band(2, cardWidth)
        val (bottomIn, bottomOut) = band(3, cardHeight)
        val middleRows = top + cardHeight / 4 until bottom - cardHeight / 4
        val middleColumns = left + cardWidth / 4 until right - cardWidth / 4
        val strips = listOf(
            middleRows to (left + leftIn until left + leftOut),
            (top + topIn until top + topOut) to middleColumns,
            middleRows to (right - rightOut until right - rightIn),
            (bottom - bottomOut until bottom - bottomIn) to middleColumns,
        )
        val medians = strips.map { (ys, xs) ->
            val pixels = ys.flatMap { y -> xs.map { x -> argb[y * width + x] } }
            if (pixels.isEmpty()) return false
            val median = (0..2).fold(0) { colour, channel -> colour or (pixels.map { it shr 8 * channel and 0xFF }.sorted()[pixels.size / 2] shl 8 * channel) }
            if (pixels.count { difference(it, median) <= RING } < pixels.size * .75) return false
            median
        }
        return (0..2).all { channel -> medians.maxOf { it shr 8 * channel and 0xFF } - medians.minOf { it shr 8 * channel and 0xFF } <= 2 * RING }
    }

    /** The label's header in the card's first rows: the red band of a Switch label, the dark logo on white of a 3DS one. */
    private fun headerAtTop(argb: IntArray, width: Int, left: Int, top: Int, right: Int, bottom: Int, format: Format): Boolean {
        val cardWidth = right - left
        val cardHeight = bottom - top
        val columns = left + cardWidth / 10 until right - cardWidth / 10
        for (y in top until top + cardHeight / 4) {
            val pixels = columns.map { argb[y * width + it] }
            val header = if (format == Format.SWITCH) pixels.count { (it shr 16 and 0xFF) > 150 && (it shr 8 and 0xFF) < 90 && (it and 0xFF) < 90 } > pixels.size * .5
            else {
                val luma = pixels.map { ((it shr 16 and 0xFF) + (it shr 8 and 0xFF) + (it and 0xFF)) / 3.0 }
                luma.count { it < 110 } > pixels.size * .05 && luma.count { it > 170 } > pixels.size * .5
            }
            if (header) return y - top < format.header * cardHeight
        }
        return false
    }

    private fun difference(a: Int, b: Int) = max(abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)),
        max(abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)), abs((a and 0xFF) - (b and 0xFF))))

    private const val SIDE = 256
    private const val MIN_SIDE = 48
    private const val BACKDROP = 24
    private const val RING = 28
    private const val EDGE = 12
    private const val OUTWARD = .045
    private const val INWARD = .03
    private const val SUPPORT = .5
    private const val SLACK = .05
    private const val CARD_SLACK = .07
    private const val LABEL_SLACK = .04
    private const val INSET = .02
}
