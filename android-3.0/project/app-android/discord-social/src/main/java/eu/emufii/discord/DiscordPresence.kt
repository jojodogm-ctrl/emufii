package eu.emufii.discord

/**
 * What the launcher wants Discord friends to see. The texts come from the app
 * so they follow its language; [room] makes the activity joinable and gives
 * it a party size.
 */
data class DiscordPresence(
    val details: String,
    val state: String? = null,
    val room: DiscordRoomRef? = null,
    val players: Int = 1,
    val maxPlayers: Int = 1,
    val startedAtEpochSeconds: Long? = null,
    /** Asset key uploaded in the Developer Portal (Rich Presence > Art Assets). */
    val largeImage: String? = null,
    val largeText: String? = null,
)

/** Activity fields exactly as the native bridge sends them to `discordpp::Activity`. */
data class ActivityFields(
    val details: String,
    val state: String?,
    val partyId: String?,
    val partySize: Int,
    val partyMax: Int,
    val joinSecret: String?,
    val startSeconds: Long,
    val largeImage: String?,
    val largeText: String?,
)

internal object PresenceMapper {
    // Discord rejects activity strings outside 2..128 characters.
    private fun text(value: String?): String? {
        val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val cut = if (trimmed.length <= 128) trimmed else trimmed.take(127) + "…"
        return if (cut.length < 2) "$cut " else cut
    }

    private val assetKey = Regex("[a-z0-9_-]{1,32}")

    fun map(presence: DiscordPresence): ActivityFields {
        val room = presence.room
        val max = presence.maxPlayers.coerceIn(1, 64)
        val size = presence.players.coerceIn(1, max)
        // A joinable party needs a free seat; a full room stays visible but not joinable.
        val secret = room?.takeIf { size < max }?.let(DiscordJoinSecret::encode)
        return ActivityFields(
            details = text(presence.details) ?: "Emufii",
            state = text(presence.state),
            partyId = room?.partyId,
            partySize = if (room != null) size else 0,
            partyMax = if (room != null) max else 0,
            joinSecret = secret,
            startSeconds = presence.startedAtEpochSeconds?.takeIf { it > 0 } ?: 0L,
            largeImage = presence.largeImage?.lowercase()?.takeIf(assetKey::matches),
            largeText = text(presence.largeText),
        )
    }
}
