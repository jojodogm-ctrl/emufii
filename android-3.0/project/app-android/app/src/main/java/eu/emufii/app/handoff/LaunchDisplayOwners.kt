package eu.emufii.app.handoff

internal class LaunchDisplayOwners {
    private val owners = mutableMapOf<Int, Int>()

    @Synchronized fun register(displayId: Int): () -> Unit {
        require(displayId >= 0)
        owners[displayId] = (owners[displayId] ?: 0) + 1
        var removed = false
        return {
            synchronized(this) {
                if (!removed) {
                    removed = true
                    val remaining = (owners[displayId] ?: 1) - 1
                    if (remaining == 0) owners.remove(displayId) else owners[displayId] = remaining
                }
            }
        }
    }

    @Synchronized fun snapshot(targetDisplayId: Int): Set<Int> = owners.keys.toSet() + targetDisplayId
}
