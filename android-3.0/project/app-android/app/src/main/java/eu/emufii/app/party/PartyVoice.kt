package eu.emufii.app.party

/** The party's voice is Discord's: without the Social SDK in the build, microphone and overlay serve nothing. */
object PartyVoice {
    val available: Boolean get() = eu.emufii.discord.DiscordSocial.bundled
}
