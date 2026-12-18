package com.mpds.online

// The pinned core renders its receiver into both LCDs without exposing a phase through JNI.
// Match the invariant frame of the progress bar and the top title, independent of language and fill.
internal fun isReceiverScreen(top: IntArray, bottom: IntArray): Boolean {
    val border = 0xff9999b2.toInt()
    if (bottom[99 * 256 + 24] != border || top[0] != 0xff100f1a.toInt()) return false
    if (top[52 * 256 + 56] != 0xffff518d.toInt()) return false
    for (x in 24..231) {
        if (bottom[99 * 256 + x] != border || bottom[112 * 256 + x] != border) return false
    }
    return true
}
