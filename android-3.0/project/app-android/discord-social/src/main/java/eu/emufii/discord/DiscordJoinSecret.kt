package eu.emufii.discord

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Locale

/**
 * The Emufii room a Discord activity points at. [code] is the public room code
 * that the session finder already shows; [voiceKey] is a host-drawn random key
 * that only travels through Discord invites and join requests. Without it the
 * room can still be joined, but its voice lobby cannot.
 */
data class DiscordRoomRef(val game: String, val code: String, val voiceKey: String? = null) {
    init {
        require(DiscordJoinSecret.isGame(game)) { "discord-room-game" }
        require(DiscordJoinSecret.isCode(code)) { "discord-room-code" }
        require(voiceKey == null || DiscordJoinSecret.isVoiceKey(voiceKey)) { "discord-voice-key" }
    }

    /** Public identity: shown as the Discord party id, never enough to enter voice. */
    val partyId: String get() = "emufii:$game:$code"

    fun withoutVoiceKey(): DiscordRoomRef = if (voiceKey == null) this else copy(voiceKey = null)
}

/** Join secrets, party ids and invite links exchanged with Discord. */
object DiscordJoinSecret {
    private const val VERSION = "emufii1"
    private val game = Regex("[a-z0-9][a-z0-9-]{0,31}")
    private val code = Regex("(?:[A-Z0-9]{4}|[A-Z]{3}-[0-9]{3}|[A-Z]{4}-[0-9]{4})")
    private val voiceKey = Regex("[a-z2-7]{20}")
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz234567"
    private val random = SecureRandom()

    // Discord caps activity secrets at 128 characters.
    const val MAX_SECRET = 128

    internal fun isGame(value: String) = game.matches(value)
    internal fun isCode(value: String) = code.matches(value)
    internal fun isVoiceKey(value: String) = voiceKey.matches(value)

    /** 100 bits, base32 lowercase: drawn once by the host for each room it opens. */
    fun newVoiceKey(): String = buildString { repeat(20) { append(ALPHABET[random.nextInt(32)]) } }

    fun encode(room: DiscordRoomRef): String =
        listOfNotNull(VERSION, room.game, room.code, room.voiceKey).joinToString(":")

    fun decode(secret: String): DiscordRoomRef? {
        if (secret.length > MAX_SECRET || secret.any { it.code > 127 }) return null
        val parts = secret.split(':')
        if (parts.size !in 3..4 || parts[0] != VERSION) return null
        if (!isGame(parts[1]) || !isCode(parts[2])) return null
        val key = parts.getOrNull(3)
        if (key != null && !isVoiceKey(key)) return null
        return DiscordRoomRef(parts[1], parts[2], key)
    }

    /** A friend's party id, as published by [DiscordRoomRef.partyId]. Never carries a voice key. */
    fun fromPartyId(partyId: String?): DiscordRoomRef? {
        val parts = partyId?.takeIf { it.length <= MAX_SECRET }?.split(':') ?: return null
        if (parts.size != 3 || parts[0] != "emufii" || !isGame(parts[1]) || !isCode(parts[2])) return null
        return DiscordRoomRef(parts[1], parts[2])
    }

    /**
     * Discord voice lobby secret. Lobbies are per application, so the key keeps
     * a recycled room code from landing in a stranger's call.
     */
    fun lobbySecret(room: DiscordRoomRef): String? =
        room.voiceKey?.let { "emufii1-voice:${room.game}:${room.code}:$it" }

    /**
     * Discord opens `<launch url>/_discord/join?secret=...` when an invite is
     * accepted on a phone. Only the configured https host is trusted.
     */
    fun fromLink(link: String, host: String): DiscordRoomRef? {
        if (link.length > 512) return null
        val uri = runCatching { URI(link) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host?.lowercase(Locale.ROOT) != host.lowercase(Locale.ROOT)) return null
        if (uri.rawUserInfo != null || uri.port != -1 || uri.rawFragment != null) return null
        if (!uri.rawPath.orEmpty().endsWith("/_discord/join")) return null
        val query = uri.rawQuery?.split('&') ?: return null
        val secrets = query.filter { it.startsWith("secret=") }
        if (secrets.size != 1) return null
        val secret = runCatching {
            URLDecoder.decode(secrets.single().removePrefix("secret="), StandardCharsets.UTF_8)
        }.getOrNull() ?: return null
        return decode(secret)
    }
}
