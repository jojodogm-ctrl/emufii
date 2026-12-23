package eu.emufii.app.retro

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceView
import android.view.View
import android.widget.TextView
import android.widget.Toast
import eu.emufii.app.BuildConfig
import eu.emufii.app.R
import eu.emufii.app.library.Console
import eu.emufii.app.wg.EmufiiWgManager
import eu.emufii.app.wg.WgState
import java.io.Closeable
import java.net.InetAddress
import java.util.concurrent.Executors

internal class LinkPlay(
    private val activity: Activity,
    private val surface: SurfaceView,
    private val status: TextView,
    console: Console,
    private val room: LinkRoom,
    private val code: String,
    private val host: Boolean,
    private val filename: String?,
    private val partner: Uri?,
    private val partnerName: String?,
    private val subnet: String?,
) : Closeable, LinkControls {
    private val files = LinkFiles(activity, console)
    private val advance = console == Console.GBA
    private val game = if (host) room.host else room.guest
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var dialog: AlertDialog? = null
    private var source: Uri? = null
    private var save: LinkBattery? = null
    private var bios: ByteArray? = null
    @Volatile private var updated: ByteArray? = null
    private var playing = false
    private var writing = false
    private var peerReady = false
    private var lastReady: Boolean? = null
    private var playback: LinkPlayback? = null
    @Volatile private var closed = false
    @Volatile private var channel: LinkConnection? = null
    @Volatile private var lastFrame = 0L
    @Volatile override var buttons = 0
    @Volatile override var ready = false

    private fun title() = if (room.mode.trade && game != null)
        activity.getString(R.string.link_snapshot_title, game.name, if (game.french) "FR" else "EN")
    else activity.getString(R.string.link_single)

    private fun show(builder: AlertDialog.Builder) {
        dialog?.dismiss()
        dialog = builder.setTitle(title()).show()
    }

    private fun text(vararg ids: Int) = ids.joinToString("\n\n") { activity.getString(it) }

    fun start(error: Int? = null) {
        surface.holder.setFixedSize(if (advance) 240 else 160, if (advance) 160 else 144)
        val padding = (12 * activity.resources.displayMetrics.density).toInt()
        status.setBackgroundColor(0xD0000000.toInt())
        status.setPadding(padding, padding / 2, padding, padding / 2)
        status.visibility = View.GONE
        if (!room.mode.trade && !host) return begin()
        val message = if (room.mode.trade) text(R.string.link_import,
            if (host) R.string.link_trade_host else R.string.link_trade_guest,
            R.string.link_trade_preserve) else text(R.string.link_single_info, R.string.link_invalid_bios)
        val label = if (room.mode.trade) R.string.link_pick_save else R.string.link_pick_bios
        show(AlertDialog.Builder(activity)
            .setMessage(if (error == null) message else text(error) + "\n\n" + message)
            .setOnCancelListener { activity.finish() }
            .setNegativeButton(android.R.string.cancel) { _, _ -> activity.finish() }
            .setPositiveButton(label) { _, _ ->
                pick(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), IMPORT)
            })
    }

    private fun pick(intent: Intent, request: Int) {
        runCatching { activity.startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE), request) }
            .onFailure { if (request == EXPORT) exportDialog(true) else fail(R.string.link_session_unavailable) }
    }

    fun result(request: Int, uri: Uri?): Boolean {
        when (request) {
            IMPORT -> if (uri == null) activity.finish() else load(uri)
            EXPORT -> if (uri == null) exportDialog() else export(uri)
            else -> return false
        }
        return true
    }

    private fun post(action: () -> Unit) {
        main.post { if (!closed && !activity.isFinishing) action() }
    }

    private fun load(uri: Uri) {
        source = uri
        worker.execute {
            try {
                if (room.mode.trade) {
                    val kind = requireNotNull(game?.save)
                    save = requireNotNull(files.read(uri) { LinkBattery.read(kind, it) })
                    post {
                        val share = if (host) R.string.link_trade_host else R.string.link_trade_guest
                        show(AlertDialog.Builder(activity)
                            .setMessage(text(share, R.string.link_trade_hint, R.string.link_trade_preserve))
                            .setOnCancelListener { activity.finish() }
                            .setNegativeButton(android.R.string.cancel) { _, _ -> activity.finish() }
                            .setPositiveButton(if (host) R.string.link_host_ready else R.string.link_guest_ready) { _, _ -> begin() })
                    }
                } else {
                    bios = files.read(uri, LinkFirmware::read)
                    post { begin() }
                }
            } catch (_: Exception) {
                post { start(if (room.mode.trade) R.string.link_invalid_save else R.string.link_invalid_bios) }
            }
        }
    }

    private fun connection(): LinkConnection {
        if (BuildConfig.DEBUG && activity.intent.getStringExtra("testHub") == "127.0.0.1:${LinkWire.PORT}") {
            return LinkConnection(InetAddress.getByName("127.0.0.1"), null) { !closed }
        }
        val online = EmufiiWgManager.state.value as? WgState.Online
        require(online != null && online.code == code)
        val attempt = checkNotNull(EmufiiWgManager.onlineAttempt)
        val network = LinkSubnet(requireNotNull(subnet))
        return LinkConnection(network.local(online.ip), network) {
            !closed && EmufiiWgManager.onlineAttempt == attempt && EmufiiWgManager.state.value == online
        }
    }

    private fun begin() {
        status.setText(if (host) R.string.link_host_waiting else R.string.link_guest_waiting)
        status.visibility = View.VISIBLE
        worker.execute {
            var failure = R.string.retro_link_unknown
            try {
                val first = game?.let { files.cartridge(requireNotNull(activity.intent.data), filename, it, host) }
                val second = if (host && room.guest != null) {
                    if (room.host.id == room.guest.id) first
                    else files.cartridge(requireNotNull(partner), partnerName, room.guest, true)
                } else null
                failure = R.string.link_session_unavailable
                if (closed) return@execute
                connection().use { link ->
                    channel = link
                    val socket = link.connect(host)
                    failure = R.string.link_interrupted
                    lastFrame = SystemClock.elapsedRealtime()
                    post { main.postDelayed(watch, 1000) }
                    val wire = LinkWire(room, socket, this)
                    LinkPlayback(surface.holder, advance).use { output ->
                        playback = output
                        check(link.active())
                        updated = if (host) wire.host(code, save) { guest ->
                            LinkMachine.start(activity.applicationInfo.nativeLibraryDir, advance,
                                room.mode == LinkMode.WIRELESS_TRADE, checkNotNull(first), second, save?.ram, guest?.ram, bios)
                        } else wire.guest(code, save)
                    }
                }
                post {
                    playing = false
                    status.visibility = View.GONE
                    dialog?.dismiss()
                    exportDialog()
                }
            } catch (_: Exception) {
                val error = failure
                post { fail(error) }
            } catch (_: UnsatisfiedLinkError) {
                post { fail(R.string.link_session_unavailable) }
            } finally {
                channel = null
                playback = null
                main.removeCallbacks(watch)
                clearInput()
            }
        }
    }

    private val watch = object : Runnable {
        override fun run() {
            val connection = channel ?: return
            if (!connection.active() || SystemClock.elapsedRealtime() - lastFrame > 20000) connection.close()
            else main.postDelayed(this, 1000)
        }
    }

    override fun present(frame: ByteArray, samples: Int, peerReady: Boolean) {
        lastFrame = SystemClock.elapsedRealtime()
        if (lastReady != peerReady) {
            lastReady = peerReady
            post {
                playing = true
                this.peerReady = peerReady
                showReadiness()
            }
        }
        checkNotNull(playback).present(frame, samples)
    }

    private fun showReadiness() {
        val message = when {
            ready -> R.string.link_ready
            peerReady -> R.string.link_peer_ready
            else -> null
        }
        status.visibility = if (message == null) View.GONE else View.VISIBLE
        if (message != null) status.setText(message)
    }

    override fun retry() {
        ready = false
        lastReady = null
        post {
            peerReady = false
            showReadiness()
            Toast.makeText(activity, R.string.link_no_trade, Toast.LENGTH_LONG).show()
        }
    }

    fun back() {
        if (writing) return
        if (updated != null) return exportDialog()
        if (!playing || !room.mode.trade) return activity.finish()
        val builder = AlertDialog.Builder(activity)
            .setMessage(if (ready) R.string.link_ready else R.string.link_finish_check)
            .setNegativeButton(R.string.link_discard) { _, _ -> activity.finish() }
            .setNeutralButton(R.string.link_keep_playing) { _, _ ->
                ready = false
                showReadiness()
            }
        if (!ready) builder.setPositiveButton(R.string.link_finish) { _, _ ->
            ready = true
            showReadiness()
        }
        show(builder)
    }

    private fun exportDialog(failed: Boolean = false) {
        show(AlertDialog.Builder(activity)
            .setMessage(if (failed) R.string.link_export_failed else R.string.link_export_info)
            .setCancelable(false)
            .setNegativeButton(R.string.link_discard) { _, _ -> activity.finish() }
            .setPositiveButton(R.string.link_export) { _, _ ->
                val name = "${game!!.id}-trade-${System.currentTimeMillis()}.sav"
                pick(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                    .putExtra(Intent.EXTRA_TITLE, name), EXPORT)
            })
    }

    private fun export(uri: Uri) {
        if (writing || updated == null) return
        writing = true
        worker.execute {
            val result = runCatching { files.export(uri, checkNotNull(source), checkNotNull(updated)) }
            post {
                writing = false
                if (result.isSuccess) {
                    Toast.makeText(activity, R.string.link_export_ok, Toast.LENGTH_SHORT).show()
                    activity.finish()
                } else exportDialog(true)
            }
        }
    }

    private fun fail(message: Int) {
        playing = false
        dialog?.dismiss()
        status.setText(message)
        status.visibility = View.VISIBLE
    }

    private fun clearInput() {
        save?.clear()
        save = null
        bios?.fill(0)
        bios = null
    }

    override fun close() {
        closed = true
        channel?.close()
        dialog?.dismiss()
        main.removeCallbacksAndMessages(null)
        worker.execute {
            clearInput()
            updated?.fill(0)
            updated = null
        }
        worker.shutdown()
    }

    companion object {
        private const val IMPORT = 1081
        private const val EXPORT = 1082
    }
}
