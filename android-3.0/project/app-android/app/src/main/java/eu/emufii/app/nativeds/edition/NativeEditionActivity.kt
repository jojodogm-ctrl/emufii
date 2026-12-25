package eu.emufii.app.nativeds.edition

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import eu.emufii.video.GameVideoSurface
import eu.emufii.video.EXTRA_VIDEO_GAME
import eu.emufii.video.VideoPreferences
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** An Emufii DSi edition (Mario Kart DS, Emufio Bros): straight into the game, whose own lobby picks the room and the players. */
class NativeEditionActivity : Activity() {
    private val video by lazy { VideoPreferences(this).read("DS", intent.getStringExtra(EXTRA_VIDEO_GAME)) }
    private lateinit var surface: GameVideoSurface
    private lateinit var status: TextView
    private val keys = AtomicInteger(0)
    @Volatile private var touch = false
    @Volatile private var touchX = 0
    @Volatile private var touchY = 0
    @Volatile private var running = false
    @Volatile private var screenRect = Rect()
    private var worker: Thread? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        surface = object : GameVideoSurface(this, video = video) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                if (!hasEffects) {
                    super.onMeasure(widthSpec, heightSpec)
                    return
                }
                val w = minOf(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec) * 2 / 3)
                super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(w * 3 / 2, MeasureSpec.EXACTLY))
            }
        }
        if (surface.hasEffects) {
            surface.setBufferSize(256, 384)
            surface.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ -> screenRect = Rect(l, t, r, b) }
        }
        status = TextView(this).apply { setTextColor(Color.WHITE); textSize = 18f; setPadding(48, 48, 48, 48) }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(video.border.matte ?: Color.BLACK)
            addView(surface, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            addView(status)
        })
        val dump = intent.getStringExtra(EXTRA_DUMP)?.let(Uri::parse) ?: return finish()
        val game = EditionGame.of(intent.getStringExtra(EXTRA_GAME)) ?: return finish()
        running = true
        worker = Thread({ play(dump, game) }, game.gameId).also { it.start() }
    }

    private fun show(text: String) = runOnUiThread {
        status.text = text
        status.visibility = if (text.isEmpty()) TextView.GONE else TextView.VISIBLE
    }

    private fun play(dump: Uri, game: EditionGame) {
        // Refuse before pairing or downloading anything: a build without the runner cannot play the edition at all.
        if (!KartEditionRunner.available) {
            show("Cette version d’Emufii n’a pas encore le moteur de ${game.title}.")
            return
        }
        val ready = try { NativeEditionSession(this, game).prepare(dump) { show(it) } }
            catch (e: Exception) { show(e.message ?: "Partie indisponible."); return }
        val work = File(filesDir, "emufii-native/run").apply { mkdirs() }
        // One save per edition, sized by the edition's own storage profile (Kart 256 KiB, Bros 8 KiB).
        val save = File(filesDir, "emufii-native/${game.gameId}.sav")
        val profile = KartEditionRunner.runnerProfile(ready.profile) ?: return show("Profil réseau ${game.title} refusé.")
        val runner = try { KartEditionRunner.open(ready.rom.readBytes(), profile, save.absolutePath, work.absolutePath) }
            catch (e: Exception) { show(e.message ?: "Le jeu n’a pas démarré."); return }
        val videoMatte = video.border.matte ?: Color.BLACK
        var audio: AudioTrack? = null
        var failure: Throwable? = null
        try {
            show("")
            audio = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(32768).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(32768).setTransferMode(AudioTrack.MODE_STREAM).build()
            audio.play()
            val bitmap = Bitmap.createBitmap(256, 384, Bitmap.Config.ARGB_8888)
            val samples = ShortArray(4096)
            val paint = Paint().apply { isFilterBitmap = false }
            var next = System.nanoTime()
            while (running) {
                runner.frame(keys.get(), touch, touchX, touchY)
                runner.error().takeIf { it.isNotEmpty() }?.let { show(it) }
                val frames = runner.audio(samples)
                if (frames > 0) audio.write(samples, 0, frames * 2, AudioTrack.WRITE_NON_BLOCKING)
                surface.drawPixels { canvas ->
                    bitmap.setPixels(runner.screens, 0, 256, 0, 0, 256, 384)
                    if (surface.hasEffects) {
                        canvas.drawBitmap(bitmap, null, canvas.clipBounds, paint)
                    } else {
                        canvas.drawColor(videoMatte)
                        val scale = minOf(canvas.width / 256f, canvas.height / 384f)
                        val w = (256 * scale).toInt()
                        val h = (384 * scale).toInt()
                        val rect = Rect((canvas.width - w) / 2, (canvas.height - h) / 2, (canvas.width + w) / 2, (canvas.height + h) / 2)
                        screenRect = rect
                        canvas.drawBitmap(bitmap, null, rect, paint)
                    }
                }
                next += FRAME_NS
                val wait = next - System.nanoTime()
                if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt()) else next = System.nanoTime()
            }
        } catch (e: Throwable) {
            failure = e
        } finally {
            fun cleanup(action: () -> Unit) {
                try { action() } catch (e: Throwable) {
                    val previous = failure
                    if (previous == null) failure = e else if (previous !== e) previous.addSuppressed(e)
                }
            }
            cleanup { audio?.stop() }
            cleanup { audio?.release() }
            cleanup { runner.close() }
        }
        failure?.let { throw it }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val r = screenRect
        if (r.width() == 0) return false
        touchX = ((event.x - r.left) * 256f / r.width()).toInt().coerceIn(0, 255)
        val y = ((event.y - r.top) * 384f / r.height()).toInt() - 192
        touchY = y.coerceIn(0, 191)
        touch = y >= 0 && event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL
        return true
    }

    private fun mask(code: Int) = when (code) {
        KeyEvent.KEYCODE_BUTTON_A -> KartEditionRunner.KEY_A
        KeyEvent.KEYCODE_BUTTON_B -> KartEditionRunner.KEY_B
        KeyEvent.KEYCODE_BUTTON_X -> KartEditionRunner.KEY_X
        KeyEvent.KEYCODE_BUTTON_Y -> KartEditionRunner.KEY_Y
        KeyEvent.KEYCODE_BUTTON_L1 -> KartEditionRunner.KEY_L
        KeyEvent.KEYCODE_BUTTON_R1 -> KartEditionRunner.KEY_R
        KeyEvent.KEYCODE_BUTTON_START -> KartEditionRunner.KEY_START
        KeyEvent.KEYCODE_BUTTON_SELECT -> KartEditionRunner.KEY_SELECT
        KeyEvent.KEYCODE_DPAD_UP -> KartEditionRunner.KEY_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> KartEditionRunner.KEY_DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> KartEditionRunner.KEY_LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> KartEditionRunner.KEY_RIGHT
        else -> 0
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val m = mask(keyCode)
        if (m == 0) return super.onKeyDown(keyCode, event)
        keys.updateAndGet { it or m }; return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val m = mask(keyCode)
        if (m == 0) return super.onKeyUp(keyCode, event)
        keys.updateAndGet { it and m.inv() }; return true
    }

    override fun onDestroy() {
        running = false
        worker?.join(2_000)
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_DUMP = "emufii.edition.dump"
        private const val EXTRA_GAME = "emufii.edition.game"
        // 560190 cycles per frame at 33.513982 MHz: 59.8261 Hz.
        private const val FRAME_NS = 16_715_000L

        fun start(context: Context, game: EditionGame, dump: Uri, videoGame: String? = null) =
            context.startActivity(Intent(context, NativeEditionActivity::class.java)
            .putExtra(EXTRA_DUMP, dump.toString())
            .putExtra(EXTRA_VIDEO_GAME, videoGame)
            .putExtra(EXTRA_GAME, game.gameId)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
