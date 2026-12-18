// SPDX-License-Identifier: GPL-3.0-only
// Map presentation adapted from Maddex712/WiiDS c13ad40e4d93d54ec49514223f9fd6347a20df99.
package eu.emufii.app.retro.companion.sunshine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import eu.emufii.app.R
import eu.emufii.app.retro.companion.CompanionState
import eu.emufii.app.retro.companion.capture.SunshineGpuCaptureTest
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

internal class SunshineBoard(
    private val context: Context,
    assets: File?,
    private val image: (String) -> Bitmap?,
    private val invalidate: () -> Unit,
) {
    private data class Layer(val epoch: Long, val sequence: Long, val bitmap: Bitmap, val fit: SunshineMapFraming.Fit)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "SunshineCompanionMap") }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val mapRect = RectF(365f, 205f, 1155f, 727f)
    private var metadata: JSONObject? = null
    private var world: SunshineWorld? = null
    private var layer: Layer? = null
    private var requested = ""
    private var failed = ""
    private var markerX = Float.NaN
    private var markerY = Float.NaN
    private var sky: Bitmap? = null
    private var skySequence = 0L
    private var photo: Bitmap? = null
    private var photoSequence = 0L
    private var photoScene = -1
    private var captureTest = false
    @Volatile private var closed = false

    init {
        worker.execute {
            val data = runCatching {
                val file = assets?.let { File(it, "sunshine_world.json") } ?: return@runCatching null
                if (!file.isFile || file.length() !in 1..(2 * 1024 * 1024)) return@runCatching null
                JSONObject(file.readText()).takeIf { it.optInt("schema") == 1 && it.optString("gameId") == "GMSP01" &&
                    it.optString("dolSha1") == "a2edfa86880845f663f6f3b49e27cc9409d202bf" }
            }.getOrNull()
            main.post { if (!closed) { metadata = data; invalidate() } }
        }
    }

    fun update(next: SunshineWorld?, captures: SunshineGpuCaptureTest.Images? = null, test: Boolean = false) {
        if (closed) return
        captureTest = test
        val capturedSky = captures?.sky
        if (capturedSky?.sequence != skySequence) {
            sky?.recycle(); sky = capturedSky?.let { Bitmap.createBitmap(it.copyArgb(), it.width, it.height, Bitmap.Config.ARGB_8888) }
            skySequence = capturedSky?.sequence ?: 0
        }
        val capturedPhoto = captures?.photo(next)
        if (capturedPhoto?.sequence != photoSequence) {
            photo?.recycle(); photo = capturedPhoto?.let { Bitmap.createBitmap(it.copyArgb(), it.width, it.height, Bitmap.Config.ARGB_8888) }
            photoSequence = capturedPhoto?.sequence ?: 0
        }
        photoScene = if (next == null || capturedPhoto == null) -1 else next.stage shl 8 or next.scenario
        val before = world
        world = next
        if (next == null || !next.active() || next.epoch != before?.epoch) {
            markerX = Float.NaN
            if (next == null || !next.active()) requested = ""
        }
        val mesh = next?.mesh ?: return
        val key = "${next.epoch}:${next.meshSequence}"
        if (key == requested) return
        requested = key
        worker.execute {
            val built = runCatching { raster(mesh) }.getOrNull()
            main.post {
                if (closed || requested != key || world?.epoch != next.epoch) built?.first?.recycle()
                else {
                    layer?.bitmap?.recycle()
                    layer = built?.let { Layer(next.epoch, next.meshSequence, it.first, it.second) }
                    failed = if (built == null) key else ""
                    invalidate()
                }
            }
        }
    }

    fun draw(canvas: Canvas, snapshot: CompanionState?) {
        canvas.drawColor(Color.BLACK)
        val packet = world ?: return
        // Match the original application/fader policy. Unknown data and boot/movie stay black.
        if (!packet.presentationVisible()) return
        val composite = canvas.saveLayerAlpha(0f, 0f, 1200f, 1000f, packet.fade)
        backdrop(canvas)
        text(canvas, "Super Mario Sunshine", 48f, 66f, 34f)
        val coherent = snapshot?.available == true && packet.active() && packet.appState == 5 &&
            snapshot.value(5)?.toInt() == packet.stage && snapshot.value(6)?.toInt() == packet.scenario &&
            abs(snapshot.frame.toDouble() - packet.frame.toDouble()) < 180
        if (packet.stage == 15 || !coherent) {
            // Press Start already owns the upper logo. File selection gets the original lower logo.
            if (packet.appState == 5 && packet.stage == 15 && packet.cardScreen >= 0 && !packet.titleEligible()) {
                picture(canvas, "option-title_logo.png", RectF(310f, 220f, 890f, 510f))
                text(canvas, context.getString(R.string.wiids_sunshine_files), 600f, 630f, 32f, Color.LTGRAY, Paint.Align.CENTER)
            }
            footer(canvas)
            canvas.restoreToCount(composite)
            return
        }
        text(canvas, stageName(packet), 55f, 135f, 40f)
        episodeName(packet)?.let { text(canvas, it, 55f, 178f, 25f, Color.rgb(255, 224, 115)) }
        val postcard = SunshineGpuCaptureTest.originalPostcard(packet)?.let(image)
            ?: photo?.takeIf { photoScene == (packet.stage shl 8 or packet.scenario) }
        paint.color = Color.rgb(235, 226, 196)
        canvas.drawRoundRect(RectF(43f, 208f, 327f, 489f), 17f, 17f, paint)
        postcard?.let { picture(canvas, it, RectF(54f, 219f, 316f, 478f)) }
        paint.color = Color.rgb(235, 226, 196)
        canvas.drawRoundRect(RectF(mapRect.left - 10, mapRect.top - 10, mapRect.right + 10, mapRect.bottom + 10), 24f, 24f, paint)
        val current = layer?.takeIf { it.epoch == packet.epoch && it.sequence == packet.meshSequence }
        if (current != null) {
            canvas.drawBitmap(current.bitmap, null, mapRect, paint)
            marker(canvas, current, snapshot)
        } else {
            paint.color = Color.rgb(35, 86, 136)
            canvas.drawRoundRect(mapRect, 14f, 14f, paint)
            val unavailable = packet.mesh == null && packet.triangleCount == 0 && packet.poolUsed > 0 ||
                failed == "${packet.epoch}:${packet.meshSequence}"
            text(canvas, context.getString(if (unavailable) R.string.wiids_sunshine_map_unavailable else R.string.wiids_sunshine_mapping),
                mapRect.centerX(), mapRect.centerY(), 26f, Color.WHITE, Paint.Align.CENTER)
        }
        if (packet.truncated()) text(canvas, context.getString(R.string.wiids_sunshine_map_partial),
            mapRect.centerX(), 756f, 19f, Color.LTGRAY, Paint.Align.CENTER)
        shineGrid(canvas, packet)
        val counters = listOf("shine_icon" to snapshot.value(11), "bluecoin_icon" to snapshot.value(12),
            "coin_icon" to snapshot.value(9), "mario_icon" to snapshot.value(10))
        counters.forEachIndexed { index, (icon, value) ->
            val x = 55f + index * 282f
            picture(canvas, "game_6-$icon.png", RectF(x, 765f, x + 58, 823f))
            gameNumber(canvas, value?.toInt(), x + 75, 777f, 46f)
        }
        text(canvas, context.getString(R.string.wiids_sunshine_health), 55f, 869f, 23f, Color.LTGRAY)
        text(canvas, "${snapshot.value(7)?.toInt()?.toString() ?: "—"}/8", 225f, 869f, 30f)
        val hasFludd = snapshot.value(15) == 1f
        val currentWater = snapshot.value(13)
        val maximum = snapshot.value(8)
        val nozzle = snapshot.value(14)?.toInt()
        val nozzles = context.resources.getStringArray(R.array.wiids_sunshine_nozzles)
        val waterTitle = if (!hasFludd) context.getString(R.string.wiids_sunshine_no_fludd)
            else nozzle?.takeIf { it in nozzles.indices }?.let { nozzles[it] } ?: "FLUDD"
        text(canvas, waterTitle, 470f, 869f, 23f, Color.LTGRAY)
        paint.color = Color.rgb(42, 64, 78)
        canvas.drawRoundRect(RectF(655f, 846f, 1110f, 877f), 12f, 12f, paint)
        if (hasFludd && currentWater != null && maximum != null && maximum > 0) {
            paint.color = Color.rgb(66, 199, 239)
            canvas.drawRoundRect(RectF(655f, 846f, 655f + (currentWater / maximum).coerceIn(0f, 1f) * 455f, 877f), 12f, 12f, paint)
            text(canvas, "${(currentWater / maximum * 100).roundToInt()}%", 1135f, 870f, 22f, Color.WHITE, Paint.Align.RIGHT)
        }
        footer(canvas)
        canvas.restoreToCount(composite)
    }

    private fun backdrop(canvas: Canvas) {
        val bitmap = sky ?: return
        val rows = bitmap.height.toFloat()
        val pixelAspect = (16f / 9f * rows) / bitmap.width
        val cropWidth = (1200f / 1000f) * rows / pixelAspect
        paint.alpha = 255
        canvas.drawBitmap(bitmap, Rect((bitmap.width - cropWidth).toInt().coerceAtLeast(0), 0,
            bitmap.width, rows.toInt().coerceAtLeast(1)), RectF(0f, 0f, 1200f, 1000f), paint)
    }
    private fun footer(canvas: Canvas) {
        if (captureTest) text(canvas, context.getString(R.string.wiids_capture_test), 600f, 920f, 18f, Color.rgb(255, 207, 87), Paint.Align.CENTER)
        text(canvas, context.getString(R.string.wiids_credits_button), 600f, 961f, 21f, Color.rgb(159, 183, 196), Paint.Align.CENTER)
    }

    private fun language(packet: SunshineWorld): JSONObject? {
        val languages = metadata?.optJSONObject("languages") ?: return null
        val code = arrayOf("en", "ge", "fr", "sp", "it").getOrNull(packet.language)
        return code?.let { languages.optJSONObject(it) } ?: languages.optJSONObject("en")
            ?: languages.keys().asSequence().firstOrNull()?.let { languages.optJSONObject(it) }
    }
    private fun stageName(packet: SunshineWorld): String = language(packet)?.optJSONArray("stage")
        ?.optString(packet.displayArea)?.takeIf { it.isNotBlank() }
        ?: context.getString(R.string.wiids_sunshine_stage, packet.stage)
    private fun episodeName(packet: SunshineWorld): String? {
        if (packet.selectedEpisode !in 0..7 || packet.shineArea !in 2..8) return null
        val id = metadata?.optJSONObject("episodeIds")?.optJSONArray(packet.shineArea.toString())?.optInt(packet.selectedEpisode, -1) ?: return null
        val index = metadata?.optJSONArray("scenarioMessageIndices")?.optInt(id, -1) ?: return null
        return language(packet)?.optJSONArray("scenario")?.optString(index)?.takeIf { it.isNotBlank() }
    }
    private fun shineGrid(canvas: Canvas, packet: SunshineWorld) {
        if (packet.shineArea !in 2..8 || packet.ownedMask < 0) return
        for (index in 0..7) {
            val x = 55f + index % 4 * 68f
            val y = 545f + index / 4 * 88f
            paint.alpha = if (packet.ownedMask and (1 shl index) != 0) 255 else 70
            picture(canvas, "game_6-shine_icon.png", RectF(x, y, x + 51, y + 51))
            paint.alpha = 255
            picture(canvas, "select-sc_number_${index + 1}.png", RectF(x + 28, y + 35, x + 53, y + 66))
            if (packet.selectedEpisode == index && packet.stage !in 21..52) {
                paint.color = Color.rgb(255, 229, 92); paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f
                canvas.drawCircle(x + 25, y + 25, 31f, paint); paint.style = Paint.Style.FILL
            }
        }
    }
    private fun marker(canvas: Canvas, current: Layer, snapshot: CompanionState) {
        val x = snapshot.player(0, 0) ?: return
        val z = snapshot.player(0, 1) ?: return
        val targetX = (mapRect.left + (x * current.fit.k + current.fit.ox) / 720f * mapRect.width()).coerceIn(mapRect.left + 22, mapRect.right - 22)
        val targetY = (mapRect.top + (z * current.fit.k + current.fit.oz) / 476f * mapRect.height()).coerceIn(mapRect.top + 22, mapRect.bottom - 22)
        if (!markerX.isFinite() || abs(targetX - markerX) + abs(targetY - markerY) > 200) { markerX = targetX; markerY = targetY }
        else { markerX += (targetX - markerX) * .45f; markerY += (targetY - markerY) * .45f }
        paint.color = Color.WHITE
        canvas.drawCircle(markerX, markerY, 22f, paint)
        paint.color = Color.rgb(225, 51, 53); paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f
        canvas.drawCircle(markerX, markerY, 22f, paint); paint.style = Paint.Style.FILL
        picture(canvas, "game_6-mario_icon.png", RectF(markerX - 17, markerY - 17, markerX + 17, markerY + 17))
    }

    private fun raster(mesh: FloatArray): Pair<Bitmap, SunshineMapFraming.Fit>? {
        val fit = SunshineMapFraming.fit(mesh, mesh.size / 11, 720, 476) ?: return null
        val ground = Bitmap.createBitmap(1440, 952, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(ground); val p = Paint(Paint.ANTI_ALIAS_FLAG); val path = Path()
        val order = (fit.draw.indices).filter { fit.draw[it] }.sortedBy { mesh[it * 11 + 6] }
        for (index in order) {
            if (closed || Thread.currentThread().isInterrupted) { ground.recycle(); return null }
            val at = index * 11
            path.reset(); path.moveTo((mesh[at] * fit.k + fit.ox) * 2, (mesh[at + 1] * fit.k + fit.oz) * 2)
            path.lineTo((mesh[at + 2] * fit.k + fit.ox) * 2, (mesh[at + 3] * fit.k + fit.oz) * 2)
            path.lineTo((mesh[at + 4] * fit.k + fit.ox) * 2, (mesh[at + 5] * fit.k + fit.oz) * 2); path.close()
            p.color = if (mesh[at + 10] != 0f) Color.rgb(96, 178, 240) else {
                val t = ((mesh[at + 6] - fit.lowY) / maxOf(1f, fit.highY - fit.lowY)).coerceIn(0f, 1f)
                val base = if (t < .45f) mix(0xfff6de96.toInt(), 0xff62ba48.toInt(), minOf(1f, t * 2.2f))
                    else mix(0xff62ba48.toInt(), 0xffece6d2.toInt(), (t - .45f) / .55f)
                val shade = .6f + .45f * maxOf(0f, mesh[at + 7] * -.45f + abs(mesh[at + 8]) * .8f + mesh[at + 9] * -.4f)
                Color.rgb(minOf(255, (Color.red(base) * shade).roundToInt()), minOf(255, (Color.green(base) * shade).roundToInt()),
                    minOf(255, (Color.blue(base) * shade).roundToInt()))
            }
            canvas.drawPath(path, p)
        }
        val small = Bitmap.createScaledBitmap(ground, 720, 476, true); ground.recycle()
        val output = Bitmap.createBitmap(720, 476, Bitmap.Config.ARGB_8888)
        val result = Canvas(output); result.drawColor(Color.rgb(70, 156, 222))
        val offsets = IntArray(2); val glow = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        glow.maskFilter = BlurMaskFilter(16f, BlurMaskFilter.Blur.NORMAL)
        val halo = small.extractAlpha(glow, offsets); val tint = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = Color.rgb(116, 181, 231) }
        repeat(2) { result.drawBitmap(halo, offsets[0].toFloat(), offsets[1].toFloat(), tint) }
        glow.maskFilter = BlurMaskFilter(3f, BlurMaskFilter.Blur.OUTER)
        val rim = small.extractAlpha(glow, offsets); tint.color = Color.rgb(36, 64, 110)
        repeat(3) { result.drawBitmap(rim, offsets[0].toFloat(), offsets[1].toFloat(), tint) }
        result.drawBitmap(small, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        small.recycle(); halo.recycle(); rim.recycle()
        return output to fit
    }
    private fun mix(a: Int, b: Int, t: Float) = Color.rgb((Color.red(a) + (Color.red(b) - Color.red(a)) * t).roundToInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).roundToInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).roundToInt())
    private fun picture(canvas: Canvas, name: String, bounds: RectF) {
        image(name)?.let { picture(canvas, it, bounds) }
    }
    private fun picture(canvas: Canvas, bitmap: Bitmap, bounds: RectF) {
            val scale = minOf(bounds.width() / bitmap.width, bounds.height() / bitmap.height)
            val w = bitmap.width * scale; val h = bitmap.height * scale
            canvas.drawBitmap(bitmap, null, RectF(bounds.centerX() - w / 2, bounds.centerY() - h / 2,
                bounds.centerX() + w / 2, bounds.centerY() + h / 2), paint)
    }
    private fun gameNumber(canvas: Canvas, number: Int?, x: Float, y: Float, height: Float) {
        if (number == null) { text(canvas, "—", x, y + height, height); return }
        var pen = x
        number.toString().forEach { digit ->
            val bitmap = image("game_6-coin_number_$digit.png")
            if (bitmap != null) {
                val w = height * bitmap.width / bitmap.height
                canvas.drawBitmap(bitmap, null, RectF(pen, y, pen + w, y + height), paint); pen += w * .88f
            }
        }
    }
    private fun text(canvas: Canvas, value: String, x: Float, y: Float, size: Float,
                     color: Int = Color.WHITE, align: Paint.Align = Paint.Align.LEFT) {
        paint.color = color; paint.textSize = size; paint.textAlign = align; paint.alpha = 255
        paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        val maximum = if (align == Paint.Align.LEFT) 1100f else 1000f
        val width = paint.measureText(value); if (width > maximum) paint.textSize *= maximum / width
        canvas.drawText(value, x, y, paint)
    }
    fun close() {
        closed = true; requested = ""; worker.shutdownNow()
        layer?.bitmap?.recycle(); layer = null
        sky?.recycle(); sky = null; photo?.recycle(); photo = null
    }
}
