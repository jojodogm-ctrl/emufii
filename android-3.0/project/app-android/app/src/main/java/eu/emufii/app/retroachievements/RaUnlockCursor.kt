package eu.emufii.app.retroachievements

internal data class RaUnlock(
    val id: Int,
    val gameId: Int,
    val title: String,
    val game: String,
    val description: String,
    val points: Int,
    val at: Long,
    val hardcore: Boolean,
) {
    val key: String get() = "$id:$hardcore"
}

/** The API dates have second precision. Keep the unlocks at the newest second to handle ties. */
internal data class RaUnlockCursor(val at: Long, val ties: Set<String>) {
    fun lookbackMinutes(now: Long): Long =
        ((now - at) / 60_000L + 5).coerceIn(15, 7 * 24 * 60L)

    fun fresh(rows: List<RaUnlock>, now: Long): List<RaUnlock> = rows
        .filter { it.at <= now + 60_000L && (it.at > at || (it.at == at && it.key !in ties)) }
        .distinctBy { it.at to it.key }
        .sortedWith(compareBy({ it.at }, { it.id }, { it.hardcore }))

    fun advance(fresh: List<RaUnlock>): RaUnlockCursor {
        val last = fresh.last().at
        val keys = fresh.asSequence().filter { it.at == last }.map { it.key }.toSet()
        return RaUnlockCursor(last, if (last == at) ties + keys else keys)
    }
}
