package eu.emufii.app.theme

import android.graphics.Bitmap
import android.graphics.Color
import eu.emufii.app.R
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

internal enum class PolarArt(val label: Int) {
    Valley(R.string.polar_valley),
    Moon(R.string.polar_moon),
    Cabin(R.string.polar_cabin),
    Pine(R.string.polar_pine),
    Fox(R.string.polar_fox),
    Spark(R.string.polar_spark),
    Lantern(R.string.polar_lantern),
    Cloud(R.string.polar_cloud);

    fun bitmap(): Bitmap = when (this) {
        Valley -> valley()
        Moon -> sprite(
            "....wwwww....",
            "..wwyyyyyww..",
            ".wwyyyyyyyww.",
            ".wyyoyyyyyyw.",
            "wyyoooyyyyyyw",
            "wyyyyyyyyyyyw",
            "wyyyyyyyyoyyw",
            "wyyyyyyyoooyw",
            "wyyoyyyyyyyyo",
            ".oyyyyyyyyyo.",
            ".ooyyyyyyyoo.",
            "..oooyyyooo..",
            "....ooooo....",
        )
        Cabin -> sprite(
            "...........dd...",
            ".......ww..rr...",
            "......wbbw.rr...",
            ".....wbrrbwww...",
            "....wbrorrbbbw..",
            "...wbrroorrbbbw.",
            "..wbrroyyorrbbbw",
            ".wbrrooyyoorrbbd",
            "wbbbbbbbbbbbbbbd",
            ".drdddddrrddrrd.",
            ".dryyydrrdyyryd.",
            ".dryyydrrdyyryd.",
            ".drrrrdrrdrrrrd.",
            "wwbbwwdrrdbbwwwb",
            "bbbbbbddddbbbbbb",
        )
        Pine -> sprite(
            ".....w.....",
            "....www....",
            "...wwbbw...",
            "...btttb...",
            "..wwbtbww..",
            ".wwbbbbbbw.",
            "..tttgttt..",
            ".wwttgttww.",
            "wwwwbbwwbbw",
            ".tttgggttt.",
            "ttgggdgggtt",
            "....drd....",
            "...wwwww...",
        )
        Fox -> sprite(
            "..d.......d.....",
            "..dod...dod.....",
            "..drowwword.....",
            "..doooooood.....",
            ".doooooooood....",
            ".dowdowodwod..ww",
            ".dwwworwwwd..www",
            "..dwwddwwd..woow",
            "...dyyyydd..oood",
            "..drrroooddooord",
            "..doowwooooord..",
            "..drrwwrrrdd....",
            "..dddddddd......",
        )
        Spark -> sprite("...y...", "...w...", "..ywy..", "ywwwwwy", "..ywy..", "...w...", "...y...")
        Lantern -> sprite(
            "...ddd...", "..d...d..", "..d...d..", ".ddddddd.", "ddrrrrrdd",
            ".doyyyod.", ".dywwwyd.", ".dywwwyd.", ".doyyyod.", ".ddddddd.", "...rrr...",
        )
        Cloud -> sprite(
            ".......www..........",
            ".....wwwwww.........",
            "....wwwwwwww..www...",
            "..wwwwwwwwwwwwwwww..",
            ".wwwwwwwwwwwwwwwwww.",
            "bbbbbbbbbbbbbbbbbbbb",
            "...bbbbbbbbbbbbbb...",
        )
    }
}

private val palette = mapOf(
    'w' to 0xfff1ffff, 'b' to 0xff8bbeec, 'd' to 0xff201a43, 'r' to 0xffa44246,
    'o' to 0xffff8844, 'y' to 0xffffdf7d, 't' to 0xff369c9c, 'g' to 0xff174567,
)

private fun sprite(vararg rows: String): Bitmap {
    val bitmap = Bitmap.createBitmap(rows.maxOf { it.length }, rows.size, Bitmap.Config.ARGB_8888)
    rows.forEachIndexed { y, row ->
        row.forEachIndexed { x, pixel -> palette[pixel]?.let { bitmap.setPixel(x, y, it.toInt()) } }
    }
    return bitmap
}

private fun valley(): Bitmap {
    val width = 320
    val height = 180
    val pixels = IntArray(width * height)
    val random = Random(731)
    for (x in 0 until width) {
        val wave = 39 + 14 * sin(x * 0.035) + 6 * sin(x * 0.079)
        val ridge = 96 - abs(x - 160) / 5 + (13 * sin(x * 0.066) + 5 * sin(x * 0.14)).toInt() + random.nextInt(3)
        val shore = 137 - abs(x - 160) / 7 + (4 * sin(x * 0.08)).toInt()
        for (y in 0 until height) {
            val glow = (1 - abs(y - wave) / 29).coerceAtLeast(0.0) * (0.65 + 0.35 * sin(x * 0.32))
            val shade = y / 3
            pixels[y * width + x] = when {
                y >= 145 -> if (random.nextInt(22) == 0) 0xff4883ad.toInt() else 0xff19335a.toInt()
                y >= shore -> if (y < shore + 3) 0xff83c7e2.toInt() else 0xff122541.toInt()
                y >= ridge -> when {
                    y < ridge + 4 + random.nextInt(4) -> 0xffb0e1fc.toInt()
                    x % 45 + y % 53 < 41 -> 0xff435891.toInt()
                    else -> 0xff293a70.toInt()
                }
                else -> Color.rgb(16 + shade, 15 + shade + (140 * glow).toInt(), 58 + shade * 2 + (86 * glow).toInt())
            }
        }
    }
    repeat(155) {
        pixels[random.nextInt(58) * width + random.nextInt(width)] = 0xffbdecff.toInt()
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}
