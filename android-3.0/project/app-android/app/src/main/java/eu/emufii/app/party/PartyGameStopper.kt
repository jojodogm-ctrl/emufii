package eu.emufii.app.party

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import eu.emufii.app.MainActivity
import eu.emufii.app.library.Console
import eu.emufii.app.library.EmulatorPick
import eu.emufii.app.library.emulatorPackages
import kotlinx.coroutines.delay

object PartyGameStopper {
    var service: AccessibilityService? = null
    suspend fun stop(context: Context, console: Console): Boolean {
        val pkg = EmulatorPick.packageFor(context, console) ?: return true
        if (pkg !in console.emulatorPackages) return false
        val connected = service ?: return false
        val resources = runCatching { context.packageManager.getResourcesForApplication("com.android.settings") }.getOrNull() ?: return false
        fun label(name: String): String? = resources.getIdentifier(name, "string", "com.android.settings")
            .takeIf { it != 0 }?.let { resources.getString(it) }
        val stopText = label("force_stop") ?: return false
        val warning = label("force_stop_dlg_text") ?: return false
        val appLabel = context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
        var clicked = false; var confirmed = false
        val info = connected.serviceInfo
        val packages = info.packageNames
        info.packageNames = (packages.orEmpty().toList() + "com.android.settings").distinct().toTypedArray()
        connected.serviceInfo = info
        fun nodes(root: AccessibilityNodeInfo): Sequence<AccessibilityNodeInfo> = sequence {
            yield(root)
            for (i in 0 until root.childCount) root.getChild(i)?.let { yieldAll(nodes(it)) }
        }
        fun click(node: AccessibilityNodeInfo): Boolean {
            var item: AccessibilityNodeInfo? = node
            repeat(4) {
                val current = item ?: return false
                if (current.isEnabled && current.isClickable) return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                item = current.parent
            }
            return false
        }
        try {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            repeat(40) {
                delay(250)
                val root = connected.rootInActiveWindow ?: return@repeat
                if (root.packageName?.toString() != "com.android.settings") return@repeat
                val all = nodes(root).take(1500).toList()
                if (!clicked && all.any { it.text?.toString() == appLabel }) {
                    val button = all.firstOrNull { it.text?.toString()?.equals(stopText, ignoreCase = true) == true }
                    if (button != null && !button.isEnabled) return true
                    if (button != null) clicked = click(button)
                } else if (clicked && !confirmed && all.any { it.text?.toString() == warning }) {
                    all.firstOrNull { it.viewIdResourceName == "android:id/button1" }?.let { confirmed = click(it) }
                } else if (confirmed && all.any { it.text?.toString() == appLabel }) {
                    val button = all.firstOrNull { it.text?.toString()?.equals(stopText, ignoreCase = true) == true }
                    if (button != null && !button.isEnabled) return true
                }
            }
            return false
        } finally {
            val current = connected.serviceInfo
            current.packageNames = packages
            connected.serviceInfo = current
            context.startActivity(Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
    }
}
