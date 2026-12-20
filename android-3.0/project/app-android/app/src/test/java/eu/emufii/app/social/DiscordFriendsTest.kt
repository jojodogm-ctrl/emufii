package eu.emufii.app.social

import eu.emufii.app.profile.DeviceLease
import eu.emufii.app.profile.DiscordAccount.SocialGrant
import eu.emufii.app.profile.Friend
import eu.emufii.discord.DiscordFriend
import eu.emufii.discord.DiscordStatus
import eu.emufii.discord.DiscordUser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscordFriendsTest {
    private val linked = DiscordAccountState(true, SocialGrant.GRANTED, DeviceLease(active = true, ownDiscordId = "1"))
    private val account = DiscordSide(
        status = DiscordStatus.READY,
        user = DiscordUser(1, "Player"),
        friends = listOf(
            DiscordFriend(2, "Sam", true, false, null, null, null, 0, 0),
            DiscordFriend(3, "Jo", false, false, null, null, null, 0, 0),
        ),
        account = linked,
    )

    private fun assemble(discord: DiscordSide, emufii: EmufiiSide = EmufiiSide()) =
        FriendsAssembly.assemble(emufii, Inbox(), discord, VoiceSide(), PartySide())

    @Test fun unavailableSdkKeepsAccountLinkWithoutShowingStaleContactsOrOfferingSignIn() {
        val local = EmufiiSide(friends = listOf(Friend("12345678", "Sam", 0)))
        val ui = assemble(account.copy(status = DiscordStatus.UNAVAILABLE), local)
        assertTrue(ui.discord.linked)
        assertFalse(ui.discord.available)
        assertNull(ui.discord.userName)
        assertNull(ui.discord.prompt)
        assertEquals(setOf(Source.EMUFII), ui.people.single().sources)
    }

    @Test fun guestWithoutSdkHasNoDiscordPrompt() {
        val ui = assemble(DiscordSide())
        assertFalse(ui.discord.linked)
        assertNull(ui.discord.prompt)
    }

    @Test fun activeDeviceCanGrantSocialAccessToAnAlreadyLinkedAccount() {
        val ui = assemble(DiscordSide(DiscordStatus.SIGNED_OUT, account = linked.copy(grant = SocialGrant.CONSENT_REQUIRED)))
        assertEquals(DiscordPrompt.AUTHORIZE, ui.discord.prompt)
    }

    @Test fun readySdkShowsOfflineFriendsAndMergesOnlyConfirmedMatches() {
        val emufii = EmufiiSide(friends = listOf(Friend("12345678", "Sam", 0)), discordLinks = mapOf("12345678" to 2L))
        val ui = assemble(account, emufii)
        assertNull(ui.discord.prompt)
        assertEquals(2, ui.people.size)
        assertEquals(setOf(Source.EMUFII, Source.DISCORD), ui.people.single { it.discordId == 2L }.sources)
        val other = ui.groups.single { it.group == Group.DISCORD }.people.single()
        assertEquals(3L, other.discordId)
        assertEquals(Presence.AWAY, other.presence)
    }
}
