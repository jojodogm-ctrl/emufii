package eu.emufii.app.retro.companion

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Rect
import android.text.util.Linkify
import android.text.method.LinkMovementMethod
import android.util.LruCache
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import eu.emufii.app.R
import eu.emufii.app.retro.companion.brawl.BrawlRenderer
import eu.emufii.app.retro.companion.sunshine.SunshineBoard
import eu.emufii.app.retro.companion.sunshine.SunshineWorld
import eu.emufii.app.retro.companion.capture.SunshineGpuCaptureTest
import org.json.JSONObject
import java.io.File
import java.util.Locale

internal class CompanionView(context: Context, private val assets: File?, private val profile: Int, private val seat: Int,
                             private val sharedBrawl: BrawlRenderer? = null) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bitmaps = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val frames = mutableMapOf<Int, FloatArray>()
    private val doubleDashMaps by lazy {
        runCatching { JSONObject(File(assets, "duo_hud.json").readText()).getJSONObject("maps") }.getOrNull()
    }
    private val localBrawl by lazy { BrawlRenderer(context, assets) { postInvalidateOnAnimation() } }
    private val brawlRenderer get() = sharedBrawl ?: localBrawl
    private var state: CompanionState? = null
    private var message: String? = null
    private var credits: AlertDialog? = null
    private var licences: AlertDialog? = null
    private var overview = true
    private val sunshineBoard = lazy { SunshineBoard(context, assets, ::image) { postInvalidateOnAnimation() } }

    init { contentDescription = context.getString(R.string.wiids_companion) }
    fun update(next: CompanionState?, message: String?, world: SunshineWorld? = null,
               captures: SunshineGpuCaptureTest.Images? = null, captureTest: Boolean = false) {
        state = next; this.message = message
        if (profile == 6 && sharedBrawl == null) brawlRenderer.update { index -> next?.value(index) }
        if (profile == 4) sunshineBoard.value.update(world, captures, captureTest)
        invalidate()
    }

    fun observeBrawlPresentation(level: Int, capturedAtElapsedRealtimeMs: Long) {
        if (profile == 6) brawlRenderer.setPresentationObservation(level, capturedAtElapsedRealtimeMs)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (profile == 6 && message == null) {
            canvas.drawColor(Color.BLACK)
            brawlRenderer.draw(canvas, width, (height - 64).coerceAtLeast(0))
            paint.color = Color.rgb(159, 183, 196); paint.textSize = 21f * resources.displayMetrics.scaledDensity
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(context.getString(R.string.wiids_credits_button), width / 2f, height - 14f, paint)
            return
        }
        if (profile == 4 && message == null) {
            canvas.drawColor(Color.BLACK)
            val scale = minOf(width / 1200f, height / 1000f)
            if (scale <= 0) return
            canvas.save()
            canvas.translate((width - 1200 * scale) / 2, (height - 1000 * scale) / 2)
            canvas.scale(scale, scale)
            sunshineBoard.value.draw(canvas, state)
            canvas.restore()
            return
        }
        canvas.drawColor(Color.rgb(15, 20, 27))
        val scale = minOf(width / 1200f, height / 1000f)
        if (scale <= 0) return
        canvas.save()
        canvas.translate((width - 1200 * scale) / 2, (height - 1000 * scale) / 2)
        canvas.scale(scale, scale)
        text(canvas, when (profile) {
            1 -> "Mario Kart Wii"
            2 -> "New Super Mario Bros. Wii"
            3 -> "Mario Kart: Double Dash!!"
            4 -> "Super Mario Sunshine"
            else -> context.getString(R.string.wiids_companion)
        }, 48f, 66f, 34f)
        text(canvas, "Emufii · P$seat", 1150f, 66f, 24f, Color.rgb(66, 215, 225), Paint.Align.RIGHT)
        val snapshot = state
        if (message != null) {
            val remaining = message!!
            paint.textSize = 28f
            var start = 0
            var line = 0
            while (start < remaining.length && line < 10) {
                val count = paint.breakText(remaining, start, remaining.length, true, 1050f, null).coerceAtLeast(1)
                text(canvas, remaining.substring(start, start + count), 75f, 360f + line * 38f, 28f, Color.LTGRAY)
                start += count
                line++
            }
        } else if (profile == 4) {
            sunshineBoard.value.draw(canvas, snapshot)
        } else if (snapshot?.available == true) {
            when (profile) {
                1 -> race(canvas, snapshot)
                2 -> platform(canvas, snapshot)
                3 -> doubleDash(canvas, snapshot)
            }
        } else {
            text(canvas, message ?: context.getString(R.string.wiids_waiting), 600f, 470f, 28f,
                Color.LTGRAY, Paint.Align.CENTER)
        }
        text(canvas, context.getString(R.string.wiids_credits_button), 600f, 961f, 21f,
            Color.rgb(159, 183, 196), Paint.Align.CENTER)
        canvas.restore()
    }

    private fun race(canvas: Canvas, snapshot: CompanionState) {
        val course = snapshot.value(5)?.toInt() ?: return
        val frame = frames.getOrPut(course) {
            runCatching {
                val json = JSONObject(File(assets, "course_%02d.json".format(Locale.ROOT, course)).readText()).getJSONArray("frame")
                FloatArray(4) { json.getDouble(it).toFloat() }
            }.getOrDefault(floatArrayOf())
        }
        val map = image("course_%02d.png".format(Locale.ROOT, course))
        if (map != null && frame.size == 4 && frame.all(Float::isFinite) && frame[2] > frame[0] && frame[3] > frame[1]) {
            var x0 = frame[0]; var z0 = frame[1]; var x1 = frame[2]; var z1 = frame[3]
            val localX = snapshot.player(seat - 1, 0)
            val localZ = snapshot.player(seat - 1, 1)
            if (!overview && localX != null && localZ != null) {
                val w = (x1 - x0) / 2; val h = (z1 - z0) / 2
                x0 = (localX - w / 2).coerceIn(frame[0], frame[2] - w)
                z0 = (localZ - h / 2).coerceIn(frame[1], frame[3] - h)
                x1 = x0 + w; z1 = z0 + h
            }
            val source = Rect(((x0 - frame[0]) / (frame[2] - frame[0]) * map.width).toInt(),
                ((z0 - frame[1]) / (frame[3] - frame[1]) * map.height).toInt(),
                ((x1 - frame[0]) / (frame[2] - frame[0]) * map.width).toInt(),
                ((z1 - frame[1]) / (frame[3] - frame[1]) * map.height).toInt())
            val mapScale = minOf(760f / source.width(), 710f / source.height())
            val mapWidth = source.width() * mapScale
            val mapHeight = source.height() * mapScale
            val destination = RectF(30f + (760 - mapWidth) / 2, 160f + (710 - mapHeight) / 2,
                30f + (760 + mapWidth) / 2, 160f + (710 + mapHeight) / 2)
            canvas.drawBitmap(map, source, destination, paint)
            for (i in 0 until snapshot.players) {
                val x = snapshot.player(i, 0) ?: continue
                val z = snapshot.player(i, 1) ?: continue
                if (x < x0 || x > x1 || z < z0 || z > z1) continue
                val px = destination.left + (x - x0) / (x1 - x0) * destination.width()
                val py = destination.top + (z - z0) / (z1 - z0) * destination.height()
                val who = snapshot.player(i, 2)?.toInt()
                paint.color = if (i == seat - 1) Color.CYAN else Color.WHITE
                canvas.drawCircle(px, py, if (i == seat - 1) 24f else 18f, paint)
                if (who != null) picture(canvas, "face_%02d.png".format(Locale.ROOT, who), px - 15, py - 15, 30f, 30f)
            }
        } else text(canvas, context.getString(R.string.wiids_map_unavailable), 390f, 490f, 24f, Color.LTGRAY, Paint.Align.CENTER)
        text(canvas, time(snapshot.value(7)), 1145f, 136f, 32f, Color.WHITE, Paint.Align.RIGHT)
        val order = (0 until snapshot.players).sortedBy { snapshot.player(it, 3) ?: 99f }
        order.forEachIndexed { row, player ->
            val y = 195f + row * 57
            val character = snapshot.player(player, 2)?.toInt() ?: return@forEachIndexed
            text(canvas, number(snapshot.player(player, 3)), 825f, y + 28, 25f)
            picture(canvas, "face_%02d.png".format(Locale.ROOT, character), 865f, y, 42f, 42f)
            text(canvas, "P${player + 1}", 925f, y + 28, 25f, if (player == seat - 1) Color.CYAN else Color.WHITE)
            val item = snapshot.player(player, 6)?.toInt()
            if (item != null) picture(canvas, "item_%02d.png".format(Locale.ROOT, item), 1080f, y, 42f, 42f)
        }
    }

    private fun platform(canvas: Canvas, snapshot: CompanionState) {
        val world = snapshot.value(5)?.toInt()
        val course = snapshot.value(6)?.toInt()
        if (world != null && course != null) text(canvas, "${context.getString(R.string.wiids_world)} ${world + 1}-${course + 1}", 55f, 145f, 42f)
        picture(canvas, "clock.png", 930f, 103f, 42f, 42f)
        text(canvas, number(snapshot.value(7)), 1145f, 143f, 40f, Color.WHITE, Paint.Align.RIGHT)
        val stars = snapshot.value(11)?.toInt()
        for (i in 0..2) picture(canvas, if (stars != null && stars and (1 shl i) != 0) "starCoin.png" else "starCoinOff.png",
            430f + i * 120f, 210f, 90f, 90f)
        for (i in 0 until snapshot.players) {
            val character = snapshot.player(i, 2)?.toInt() ?: continue
            val y = 370f + i * 112f
            paint.color = Color.rgb(27, 35, 45)
            canvas.drawRoundRect(RectF(50f, y - 20f, 1150f, y + 72f), 22f, 22f, paint)
            picture(canvas, "character$character.png", 75f, y - 6f, 62f, 62f)
            text(canvas, "P${i + 1}", 170f, y + 36f, 34f, if (i == seat - 1) Color.CYAN else Color.WHITE)
            text(canvas, "× ${number(snapshot.player(i, 7))}", 330f, y + 36f, 34f)
            picture(canvas, "coin.png", 820f, y + 1f, 46f, 46f)
            text(canvas, "× ${number(snapshot.player(i, 8))}", 910f, y + 36f, 34f)
        }
        text(canvas, context.getString(R.string.wiids_score, number(snapshot.value(9))), 600f, 886f, 30f, Color.WHITE, Paint.Align.CENTER)
        snapshot.player(seat - 1, 9)?.let { progress ->
            paint.color = Color.rgb(50, 65, 78)
            canvas.drawRoundRect(RectF(100f, 810f, 1100f, 828f), 9f, 9f, paint)
            paint.color = Color.CYAN
            canvas.drawCircle(100f + progress.coerceIn(0f, 1f) * 1000f, 819f, 15f, paint)
            picture(canvas, "goalFlag.png", 1090f, 783f, 42f, 44f)
        }
    }

    private fun doubleDash(canvas: Canvas, snapshot: CompanionState) {
        val course = snapshot.value(5)?.toInt()
        val entry = course?.let { doubleDashMaps?.optJSONObject(it.toString()) }
        val bounds = entry?.optJSONArray("bounds")?.takeIf { it.length() == 4 }
            ?.let { values -> FloatArray(4) { values.optDouble(it).toFloat() } }
        val axes = entry?.optJSONArray("axes")?.takeIf { it.length() == 2 }
            ?.let { values -> List(2) { values.optString(it) } }
        val map = course?.let { image("overview/duo_overview_$it.png") }
        val focus = snapshot.value(12)?.toInt()?.takeIf { seat == 1 && snapshot.value(13) == 0f }
        val mirror = snapshot.value(11) == 1f
        if (map != null && !mirror && entry?.optString("alignment") == "verified" &&
            bounds != null && bounds.all(Float::isFinite) && bounds[2] > bounds[0] && bounds[3] > bounds[1] &&
            axes != null && axes.all { it in setOf("x", "z", "-x", "-z") }) {
            val scale = minOf(760f / (bounds[2] - bounds[0]), 710f / (bounds[3] - bounds[1]))
            val w = (bounds[2] - bounds[0]) * scale
            val h = (bounds[3] - bounds[1]) * scale
            val target = RectF(30f + (760 - w) / 2, 160f + (710 - h) / 2, 30f + (760 + w) / 2, 160f + (710 + h) / 2)
            canvas.drawBitmap(map, null, target, paint)
            fun axis(name: String, x: Float, z: Float) = when (name) { "x" -> x; "z" -> z; "-x" -> -x; else -> -z }
            for (i in 0 until snapshot.players) {
                val x = snapshot.player(i, 0) ?: continue
                val z = snapshot.player(i, 1) ?: continue
                val u = axis(axes[0], x, z); val v = axis(axes[1], x, z)
                if (u !in bounds[0]..bounds[2] || v !in bounds[1]..bounds[3]) continue
                val px = target.left + (u - bounds[0]) * scale
                val py = target.top + (v - bounds[1]) * scale
                paint.color = if (i == focus) Color.CYAN else Color.WHITE
                canvas.drawCircle(px, py, if (i == focus) 23f else 18f, paint)
                val character = snapshot.player(i, if (snapshot.player(i, 11) == 1f) 7 else 2)?.toInt()
                if (character != null) picture(canvas, "duo_mapicon_%02d.png".format(Locale.ROOT, character), px - 16, py - 16, 32f, 32f)
            }
        } else text(canvas, context.getString(if (mirror) R.string.wiids_mirror_unavailable else R.string.wiids_map_unavailable),
            410f, 490f, 24f, Color.LTGRAY, Paint.Align.CENTER)
        text(canvas, time(snapshot.value(7)), 1145f, 136f, 32f, Color.WHITE, Paint.Align.RIGHT)
        val order = (0 until snapshot.players).sortedBy { snapshot.player(it, 3) ?: 99f }
        order.forEachIndexed { row, kart ->
            val y = 200f + row * 82f
            text(canvas, number(snapshot.player(kart, 3)), 825f, y + 28, 25f)
            snapshot.player(kart, 2)?.toInt()?.let { picture(canvas, "duo_face_%02d.png".format(Locale.ROOT, it), 865f, y, 40f, 40f) }
            snapshot.player(kart, 7)?.toInt()?.let { picture(canvas, "duo_face_%02d.png".format(Locale.ROOT, it), 910f, y, 40f, 40f) }
            text(canvas, "K${kart + 1}", 965f, y + 28, 25f, if (kart == focus) Color.CYAN else Color.WHITE)
            val lap = snapshot.player(kart, 4)?.let { completed ->
                snapshot.value(8)?.takeIf { it >= 1f }?.let { total -> (completed + 1f).coerceAtMost(total) }
            }
            text(canvas, "${number(lap)}/${number(snapshot.value(8))}", 965f, y + 56, 19f, Color.LTGRAY)
            for (slot in 0..1) snapshot.player(kart, if (slot == 0) 6 else 8)?.toInt()?.takeIf { it != 16 }?.let { kind ->
                picture(canvas, "duo_item_%02d.png".format(Locale.ROOT, kind), 1060f + slot * 46, y, 40f, 40f)
            }
        }
    }

    private fun image(name: String): Bitmap? {
        bitmaps.get(name)?.let { return it }
        val root = assets ?: return null
        val file = File(root, name)
        if (!file.isFile || file.length() > 16 * 1024 * 1024) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096) return null
        return BitmapFactory.decodeFile(file.path)?.also { bitmaps.put(name, it) }
    }
    private fun picture(canvas: Canvas, name: String, x: Float, y: Float, w: Float, h: Float) {
        image(name)?.let { canvas.drawBitmap(it, null, RectF(x, y, x + w, y + h), paint) }
    }
    private fun text(canvas: Canvas, text: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE, align: Paint.Align = Paint.Align.LEFT) {
        paint.color = color; paint.textSize = size; paint.textAlign = align; paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
        canvas.drawText(text, x, y, paint)
    }
    private fun number(value: Float?) = value?.toInt()?.toString() ?: "—"
    private fun time(value: Float?): String = value?.let { "%d:%05.2f".format(Locale.ROOT, it.toInt() / 60, it % 60) } ?: "—"

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (profile == 6 && message == null) {
            if (event.action == MotionEvent.ACTION_UP) {
                if (event.y >= height - 64f) showCredits()
                performClick()
            }
            return true
        }
        if (event.action == MotionEvent.ACTION_UP) {
            val scale = minOf(width / 1200f, height / 1000f)
            if (scale <= 0) return false
            val x = (event.x - (width - 1200 * scale) / 2) / scale
            val y = (event.y - (height - 1000 * scale) / 2) / scale
            if (x !in 0f..1200f || y !in 0f..1000f) return false
            if (y > 910f) showCredits() else if (profile == 1) { overview = !overview; invalidate() }
            performClick()
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
    private fun showCredits() {
        if (credits != null) return
        val content = TextView(context).apply {
            text = context.getString(R.string.wiids_credits_text) + "\n\n" + context.getString(R.string.wiids_double_dash_credits) +
                if (profile == 4) "\n\n" + context.getString(R.string.wiids_sunshine_credits) else ""
            setPadding(32, 24, 32, 24)
            autoLinkMask = Linkify.WEB_URLS
            movementMethod = LinkMovementMethod.getInstance()
        }
        val scroll = ScrollView(context).apply { addView(content) }
        credits = AlertDialog.Builder(context).setTitle(R.string.wiids_credits_title).setView(scroll)
            .setNeutralButton(R.string.wiids_license) { _, _ ->
                val license = listOf("GPL-3.0.txt", "Brawl-WiiDS-NOTICES.md", "WiiDS-art-NOTICES.md", "gclib-MIT.txt", "noclip-MIT.txt", "Pillow-HPND.txt", "Sunshine-CC0.txt")
                    .joinToString("\n\n") { name -> context.assets.open("licenses/$name").bufferedReader().use { it.readText() } }
                val view = TextView(context).apply { text = license; setPadding(24, 24, 24, 24) }
                licences = AlertDialog.Builder(context).setTitle(R.string.wiids_license).setView(ScrollView(context).apply { addView(view) })
                    .setPositiveButton(R.string.wiids_close, null).create().also { window ->
                        window.setOnDismissListener { licences = null }
                        window.show()
                    }
            }.setPositiveButton(R.string.wiids_close, null).create().also {
                it.setOnDismissListener { credits = null }
                it.show()
            }
    }
    override fun onDetachedFromWindow() {
        credits?.dismiss(); credits = null
        licences?.dismiss(); licences = null
        if (sunshineBoard.isInitialized()) sunshineBoard.value.close()
        if (profile == 6 && sharedBrawl == null) brawlRenderer.close()
        bitmaps.evictAll()
        super.onDetachedFromWindow()
    }
}
