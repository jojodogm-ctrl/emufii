package eu.emufii.app.ui.screens.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.res.ResourcesCompat
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.app.library.Rom
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal class ShelfInk(context: Context) {
    private val family = ResourcesCompat.getFont(context, R.font.figtree) ?: Typeface.DEFAULT
    private val bold = Typeface.create(family, 800, false)
    private val medium = Typeface.create(family, 650, false)
    private val labels = Console.entries.map { it.shortLabel.uppercase(Locale.ROOT) }
    private val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(175, 206, 175) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(48, 80, 72) }
    private val coverPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val waitingInk = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(22, 77, 67) }

    fun waitingCase(canvas: Canvas, console: Console, width: Float, height: Float, front: Bitmap?) {
        val aspect = FACE_ASPECT.getValue(shelfModel(console))
        val h = height / max(1f, aspect)
        val w = h * aspect
        val spine = w * 0.045f
        val left = (width - w - spine) / 2f
        val top = height - h
        val radius = h * 0.014f
        canvas.drawRoundRect(left, top, left + w + spine, height, radius, radius, edge)
        canvas.save()
        canvas.translate(left + spine, top)
        canvas.drawRoundRect(0f, 0f, w, h, radius, radius, paper)
        if (front == null) drawBadge(canvas, console, w, h, waitingInk)
        else canvas.drawBitmap(front, null, RectF(0f, 0f, w, h), coverPaint)
        canvas.restore()
    }

    private fun drawBadge(canvas: Canvas, console: Console, w: Float, h: Float, paint: Paint) {
        val label = labels[console.ordinal]
        val width = min(w * 0.74f, h * 0.68f)
        val x = w * 0.5f
        val y = h * 0.43f
        paint.typeface = bold
        paint.textSize = min(h * 0.19f, width * 0.44f)
        val available = width * 0.82f
        val advance = paint.measureText(label)
        if (advance > available) paint.textSize *= available / advance
        val halfHeight = paint.textSize * 0.64f
        val radius = halfHeight * 0.27f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = halfHeight * 0.085f
        canvas.drawRoundRect(x - width / 2f, y - halfHeight, x + width / 2f, y + halfHeight, radius, radius, paint)
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 0f
        val baseline = y - (paint.ascent() + paint.descent()) / 2f
        canvas.drawText(label, x - paint.measureText(label) / 2f, baseline, paint)
    }

    fun face(rom: Rom, aspect: Float): Bitmap = face(rom.console, aspect, rom.displayName)

    fun face(console: Console, aspect: Float, name: String?): Bitmap {
        val h = 320f
        val w = (h * aspect).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val margin = w * 0.07f
        val width = w - 2f * margin
        // Neutral pixels are screened. Red marks keep lettering and registration lines solid.
        paint.color = Color.RED
        if (name == null) {
            canvas.translate(0f, h * 0.07f)
        } else {
            paint.typeface = medium
            paint.textSize = h * 0.038f
            val platform = when (console) {
                Console.DS -> "Nintendo DS"
                Console.THREE_DS -> "Nintendo 3DS"
                Console.PS2 -> "PlayStation 2"
                else -> console.label
            }.uppercase(Locale.ROOT)
            canvas.drawText(TextUtils.ellipsize(platform, paint, width, TextUtils.TruncateAt.END).toString(), margin, h * 0.107f, paint)
        }

        drawBadge(canvas, console, w.toFloat(), h, paint)
        paint.color = Color.rgb(255, 128, 128)
        for (cx in floatArrayOf(margin, w - margin)) {
            for (cy in floatArrayOf(h * 0.19f, h * 0.68f)) {
                canvas.drawLine(cx - 3f, cy, cx + 3f, cy, paint)
                canvas.drawLine(cx, cy - 3f, cx, cy + 3f, paint)
            }
        }
        if (name == null) return bitmap
        canvas.drawLine(margin, h * 0.74f, w - margin, h * 0.74f, paint)

        paint.color = Color.RED
        paint.typeface = bold
        paint.textSize = h * 0.126f
        if (paint.measureText(name) > width) paint.textSize = h * 0.079f
        val title = StaticLayout.Builder.obtain(name, 0, name.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END).build()
        canvas.translate(margin, h * 0.78f)
        title.draw(canvas)
        return bitmap
    }

    fun spine(rom: Rom): Bitmap {
        val width = spineWidth(shelfModel(rom.console), 320)
        val bitmap = Bitmap.createBitmap(width, 320, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.rotate(90f)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.RED; typeface = medium; textSize = min(18f, width * .6f) }
        val title = TextUtils.ellipsize(rom.displayName, paint, 292f, TextUtils.TruncateAt.END)
        canvas.drawText(title.toString(), 14f, -width / 2f - (paint.ascent() + paint.descent()) / 2f, paint)
        return bitmap
    }
}
