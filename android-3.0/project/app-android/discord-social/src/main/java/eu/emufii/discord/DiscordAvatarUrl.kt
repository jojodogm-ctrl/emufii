package eu.emufii.discord

import java.net.URI

object DiscordAvatarUrl {
    private val PATH = Regex("/avatars/[0-9]{1,20}/(a_)?[0-9a-f]{8,64}\\.(png|gif)")

    /** The SDK's CDN link without its query, or null for anything but a user's own picture on Discord's CDN. */
    fun clean(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.host != "cdn.discordapp.com" || uri.port != -1 || uri.rawUserInfo != null) return null
        val path = uri.rawPath ?: return null
        if (!PATH.matches(path)) return null
        return "https://cdn.discordapp.com$path"
    }

    fun sized(url: String, px: Int): String = "$url?size=$px"
}
