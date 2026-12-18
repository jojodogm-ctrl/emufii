package eu.emufii.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import eu.emufii.app.R
import eu.emufii.app.ui.notify.Notices

/** [label] names the clip for the system, and is not shown to the user. */
fun copyToClipboard(context: Context, label: String, value: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, value))
    Notices.success(context.getString(R.string.common_copied, value), key = "copied")
}
