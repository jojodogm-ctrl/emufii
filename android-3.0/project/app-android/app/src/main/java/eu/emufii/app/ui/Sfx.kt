package eu.emufii.app.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import android.provider.DocumentsContract
import eu.emufii.app.settings.Atmosphere
import eu.emufii.app.settings.SoundPack
import android.provider.Settings
import android.view.View
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Indication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.semantics.Role
import eu.emufii.app.R

object Sfx {

    private var app: Context? = null

    /** The twelve sounds by the name a custom folder or a theme gives their file. */
    private enum class Slot(val file: String, val raw: Int) {
        HOVER("hover", R.raw.sfx_hover),
        CLICK("click", R.raw.sfx_click),
        CONFIRM("confirm", R.raw.sfx_confirm),
        POP("pop", R.raw.sfx_pop),
        NOTIFY("notify", R.raw.sfx_notify),
        TOGGLE("toggle", R.raw.sfx_toggle),
        TICK("tick", R.raw.sfx_tick),
        CARD_TOUCH("card_touch", R.raw.sfx_card_touch),
        CARD_SEAT("card_seat", R.raw.sfx_card_seat),
        DISC_DRAW("disc_draw", R.raw.sfx_disc_draw),
        NOTCH_OPEN("notch_open", R.raw.sfx_notch_open),
        NOTCH_CLOSE("notch_close", R.raw.sfx_notch_close),
    }

    /** One pool and its samples, swapped whole once every sample is asked for: never half of one, half of another. */
    private class Bank(val pool: SoundPool, val ids: IntArray, val custom: Boolean) {
        val loaded: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        fun id(slot: Slot) = ids[slot.ordinal]
    }

    @Volatile private var bank: Bank? = null
    private val pool: SoundPool? get() = bank?.pool
    private val hoverId get() = bank?.id(Slot.HOVER) ?: 0
    private val clickId get() = bank?.id(Slot.CLICK) ?: 0
    private val confirmId get() = bank?.id(Slot.CONFIRM) ?: 0
    private val popId get() = bank?.id(Slot.POP) ?: 0
    private val notifyId get() = bank?.id(Slot.NOTIFY) ?: 0
    private val toggleId get() = bank?.id(Slot.TOGGLE) ?: 0
    private val tickId get() = bank?.id(Slot.TICK) ?: 0
    private val cardTouchId get() = bank?.id(Slot.CARD_TOUCH) ?: 0
    private val cardSeatId get() = bank?.id(Slot.CARD_SEAT) ?: 0
    private val discDrawId get() = bank?.id(Slot.DISC_DRAW) ?: 0
    private val notchOpenId get() = bank?.id(Slot.NOTCH_OPEN) ?: 0
    private val notchCloseId get() = bank?.id(Slot.NOTCH_CLOSE) ?: 0

    @Volatile private var pack = SoundPack.CLASSIC
    private var preparing = false

    fun prepare(context: Context) {
        if (bank != null || preparing) return
        preparing = true
        app = context.applicationContext
        val atmosphere = Atmosphere.get(context)
        load(context.applicationContext, atmosphere.soundPack.value, atmosphere.soundFolder.value)
    }

    /**
     * Swaps the sounds in place; a custom folder's missing files fall back to the theme's, then to the shipped ones,
     * one by one. The shipped packs share their samples and differ only in rate, so between them nothing is reloaded.
     */
    fun usePack(context: Context, pack: SoundPack, folder: Uri?) {
        val custom = pack == SoundPack.CUSTOM && folder != null
        if (!custom && bank?.custom != true && bank != null) {
            this.pack = pack
            return
        }
        load(context.applicationContext, pack, folder)
    }

    /** Reloads under the theme just published: its sounds are read when a bank is built. */
    fun themeChanged(context: Context) {
        if (bank == null) return
        val atmosphere = Atmosphere.get(context)
        load(context.applicationContext, atmosphere.soundPack.value, atmosphere.soundFolder.value)
    }

    /** The click in the pack just chosen, as soon as the pack can play it. */
    fun preview() {
        val b = bank
        if (b != null && b.id(Slot.CLICK) in b.loaded) answer(clickId, CLICK_VOLUME) else previewPending = true
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var previewPending = false

    /**
     * Its own thread: reading a custom folder asks the documents provider, and opening each file waits on storage. On
     * the main thread both held frames when a pack was picked.
     */
    private val loader = android.os.HandlerThread("SfxLoad").apply { start() }.let { android.os.Handler(it.looper) }

    private fun load(context: Context, pack: SoundPack, folder: Uri?) {
        val themed = eu.emufii.app.ui.theme.ThemeRegistry.active.sounds
        loader.post {
            val attrs = AudioAttributes.Builder()
                // Not SONIFICATION: that maps to STREAM_SYSTEM, which the Thor's volume rocker doesn't move.
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val p = SoundPool.Builder().setMaxStreams(MAX_STREAMS).setAudioAttributes(attrs).build()
            val own = if (pack == SoundPack.CUSTOM && folder != null) customFiles(context, folder) else emptyMap()
            val ids = IntArray(Slot.entries.size)
            val next = Bank(p, ids, custom = own.isNotEmpty())
            p.setOnLoadCompleteListener { _, id, status ->
                if (status != 0) return@setOnLoadCompleteListener
                next.loaded += id
                if (previewPending && bank === next && id == next.id(Slot.CLICK)) {
                    previewPending = false
                    answer(next.id(Slot.CLICK), CLICK_VOLUME)
                }
            }
            for (slot in Slot.entries) {
                val fromFolder = own[slot.file]?.let { uri ->
                    runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { p.load(it, 1) } }.getOrNull()
                }
                val fromTheme = if (fromFolder == null) themed[slot.file]?.let { path -> runCatching { p.load(path, 1) }.getOrNull() } else null
                ids[slot.ordinal] = fromFolder ?: fromTheme ?: p.load(context, slot.raw, 1)
            }
            main.post {
                val old = bank
                this.pack = pack
                bank = next
                preparing = false
                // The click may have loaded before this bank took over: the preview asked for it is played now.
                if (previewPending && next.id(Slot.CLICK) in next.loaded) {
                    previewPending = false
                    answer(next.id(Slot.CLICK), CLICK_VOLUME)
                }
                // Released at once, the pool cut the switch's own click mid-wave: the tick heard on every change of pack.
                // Off the main thread: SoundPool.release held it 100 to 140 ms on the Thor.
                old?.let { main.postDelayed({ kotlin.concurrent.thread(name = "sfx-release") { it.pool.release() } }, RELEASE_AFTER_MS) }
            }
        }
    }

    /** `hover.ogg`, `Click.wav`…: the name before the extension, any case. */
    private fun customFiles(context: Context, tree: Uri): Map<String, Uri> = runCatching {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val out = mutableMapOf<String, Uri>()
        context.contentResolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1)?.substringBeforeLast('.')?.lowercase() ?: continue
                out[name] = DocumentsContract.buildDocumentUriUsingTree(tree, id)
            }
        }
        out
    }.getOrDefault(emptyMap())

    /** Screen arrival lands the cursor twice; play one hover, not two. */
    private var settleUntil = 0L
    private var settledHoverPlayed = false

    fun settle(windowMs: Long = 400) {
        settleUntil = android.os.SystemClock.uptimeMillis() + windowMs
        settledHoverPlayed = false
    }

    private var lastHover = 0L

    fun hover() {
        val now = android.os.SystemClock.uptimeMillis()
        // The navigator and the ring both announce one move.
        if (now - lastHover < HOVER_ECHO_MS) return
        // A move the row answered with its own sound (a value turned, the logo stepped): the navigator's hover follows it.
        if (now - answeredAt < ANSWER_MS) return
        lastHover = now
        if (now < settleUntil) {
            if (settledHoverPlayed) return
            settledHoverPlayed = true
        }
        play(hoverId, HOVER_VOLUME)
    }

    private var answeredAt = Long.MIN_VALUE / 2
    private var clickAt = Long.MIN_VALUE / 2
    @Volatile private var clickStream = 0
    private var clickPool: SoundPool? = null

    /**
     * One press, one sound. The navigator's A and `Modifier.tap` click before the handler runs: a handler's own click is
     * dropped, and its own sound (a toggle, a tick) stops that click and plays instead.
     */
    fun click() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - answeredAt < ANSWER_MS) return
        answeredAt = now
        clickAt = now
        clickPool = pool
        play(clickId, CLICK_VOLUME) { clickStream = it }
    }

    private fun answer(id: Int, volume: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - clickAt < ANSWER_MS) clickPool?.let { from -> audio.post { from.stop(clickStream) } }
        clickAt = Long.MIN_VALUE / 2
        answeredAt = now
        play(id, volume)
    }

    fun confirm() = answer(confirmId, CONFIRM_VOLUME)

    fun pop() = answer(popId, POP_VOLUME)

    fun alert() = play(notifyId, NOTIFY_VOLUME)

    fun toggle() = answer(toggleId, CLICK_VOLUME)

    fun tick() = answer(tickId, HOVER_VOLUME)

    /** The box viewer's insertion: a card meets its slot and clicks home, or a drive takes a disc. */
    fun cardTouch() = play(cardTouchId, CARD_VOLUME)

    fun cardSeat() = play(cardSeatId, CLICK_VOLUME)

    fun discDraw() = play(discDrawId, DISC_VOLUME)

    fun notchOpen() = answer(notchOpenId, NOTCH_VOLUME)

    fun notchClose() = answer(notchCloseId, NOTCH_VOLUME)

    internal fun physicalCue(name: String) {
        when (name) {
            "lift" -> pop()
            "card-touch" -> cardTouch()
            "card-seat" -> cardSeat()
        }
    }

    /**
     * Its own thread: on the Thor `SoundPool.play` waits on the audio server now and then, 60 ms at a time, and on the
     * main thread each wait was a frozen frame of the carousel under a quick run of presses. Played in the order asked,
     * a click and the sound that stops it included.
     */
    private val audio = android.os.HandlerThread("Sfx", android.os.Process.THREAD_PRIORITY_AUDIO).apply { start() }.let { android.os.Handler(it.looper) }

    internal fun workshopEnabled(): Boolean {
        val context = app ?: return false
        return pack != SoundPack.OFF && runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) != 0
        }.getOrDefault(true)
    }

    private fun play(id: Int, volume: Float, stream: (Int) -> Unit = {}) {
        val context = app ?: return
        val b = bank ?: return
        if (id == 0 || id !in b.loaded) return
        val p = b.pool
        if (pack == SoundPack.OFF) return
        val rate = pack.rate
        audio.post {
            val on = runCatching {
                Settings.System.getInt(
                    context.contentResolver,
                    Settings.System.SOUND_EFFECTS_ENABLED,
                    1
                ) != 0
            }.getOrDefault(true)
            if (on) stream(p.play(id, volume, volume, 1, 0, rate))
        }
    }

    private const val MAX_STREAMS = 6
    /** Past the longest sample, `sfx_disc_draw` at the soft pack's rate. */
    private const val RELEASE_AFTER_MS = 2500L
    private const val HOVER_ECHO_MS = 60L
    /** Under the pad's fastest repeat (110 ms): two presses never fall inside it, one press's sounds always do. */
    private const val ANSWER_MS = 60L

    private const val HOVER_VOLUME = 0.55f
    private const val CLICK_VOLUME = 1.0f
    private const val CONFIRM_VOLUME = 0.85f
    private const val POP_VOLUME = 0.7f
    private const val NOTIFY_VOLUME = 0.8f
    private const val CARD_VOLUME = 0.8f
    private const val DISC_VOLUME = 0.5f
    private const val NOTCH_VOLUME = 0.6f
}

/** For Material controls that take onClick directly and bypass `Modifier.tap`. */
fun sounded(onClick: () -> Unit): () -> Unit = { Sfx.click(); onClick() }

@Composable
fun Modifier.tap(
    enabled: Boolean = true,
    role: Role? = null,
    sound: () -> Unit = Sfx::click,
    onClick: () -> Unit
): Modifier {
    return this.clickable(enabled = enabled, role = role) { sound(); onClick() }
}

@Composable
fun Modifier.tap(
    interactionSource: MutableInteractionSource,
    indication: Indication?,
    enabled: Boolean = true,
    role: Role? = null,
    onClick: () -> Unit
): Modifier {
    return this.clickable(
        interactionSource = interactionSource,
        indication = indication,
        enabled = enabled,
        role = role
    ) { Sfx.click(); onClick() }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.tapOrHold(
    interactionSource: MutableInteractionSource,
    indication: Indication?,
    enabled: Boolean = true,
    onLongClick: () -> Unit,
    onClick: () -> Unit
): Modifier {
    return this.combinedClickable(
        interactionSource = interactionSource,
        indication = indication,
        enabled = enabled,
        onLongClick = { Sfx.click(); onLongClick() },
        onClick = { Sfx.click(); onClick() }
    )
}

@Composable
fun SilenceSystemSfx() {
    val view = LocalView.current
    SideEffect {
        // `playSoundEffect` is gated by the flag on the calling view, not always Compose's.
        var v: View? = view
        while (v != null) {
            v.isSoundEffectsEnabled = false
            v = v.parent as? View
        }
    }
}
