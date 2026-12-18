package eu.emufii.app.retro

import android.content.Context
import java.io.File

internal fun prepareDolphinSys(context: Context, dir: File): File {
    val sys = File(dir, "Sys")
    val stamp = File(dir, "dolphin-e8c4246-3")
    if (stamp.exists()) return sys
    // Every seat's new NAND starts from Sys/Wii: nothing an earlier build extracted may stay.
    check(!sys.exists() || sys.deleteRecursively()) { "Could not replace the Dolphin system files" }
    File(dir, "dolphin-e8c4246").delete()
    File(dir, "dolphin-e8c4246-2").delete()
    val assets = context.assets
    fun copy(path: String, target: File) {
        val children = assets.list(path).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            assets.open(path).use { source -> target.outputStream().use { source.copyTo(it) } }
        } else {
            target.mkdirs()
            children.forEach { copy("$path/$it", File(target, it)) }
        }
    }
    check(assets.list("dolphin-sys").orEmpty().isNotEmpty()) { "Dolphin system assets are missing" }
    copy("dolphin-sys", sys)
    stamp.writeText("e8c4246")
    return sys
}
