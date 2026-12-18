package eu.emufii.app.party

internal fun partyOverlayVisible(appVisible: Boolean, inParty: Boolean, voiceConnected: Boolean = true): Boolean =
    inParty && !appVisible && voiceConnected

internal fun activePartyVoice(inParty: Boolean, connected: Boolean, mode: VoiceMode): Boolean =
    inParty && connected && mode == VoiceMode.EMUFII

internal fun reportedPartyVoice(preferred: VoiceMode, connected: Boolean, inOwnRoom: Boolean): VoiceMode = when {
    preferred != VoiceMode.EMUFII -> preferred
    connected && inOwnRoom -> VoiceMode.EMUFII
    else -> VoiceMode.NONE
}

internal fun bubbleFaces(members: List<Bubble>): List<Bubble> {
    val seated = members.distinctBy { it.id }.sortedByDescending { it.me }
    if (seated.size <= 4) return seated
    val visible = seated.sortedByDescending { it.me || it.talking }.take(4)
    return seated.filter { it in visible }
}
