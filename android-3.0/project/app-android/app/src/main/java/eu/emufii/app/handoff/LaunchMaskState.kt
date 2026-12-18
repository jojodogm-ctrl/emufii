package eu.emufii.app.handoff

internal class LaunchMaskState(private val callerPackage: String, val targetPackage: String) {
    var closed = false
        private set
    var started = false
        private set
    var targetSeen = false
        private set

    fun start(actualPackage: String): Boolean {
        if (closed || started || actualPackage != targetPackage) return false
        started = true
        return true
    }

    fun foreground(packageName: String?): Boolean {
        if (closed) return false
        if (packageName == targetPackage) targetSeen = true
        else if (packageName != null && (packageName != callerPackage || targetSeen)) close()
        return !closed
    }

    fun close() { closed = true }
}
