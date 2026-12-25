package eu.emufii.app.session

import eu.emufii.app.azahar.AzaharRoomAction
import eu.emufii.app.azahar.NetplayPlan
import eu.emufii.app.azahar.azaharRoomAction
import eu.emufii.app.network.Member
import eu.emufii.app.network.RoomRef
import eu.emufii.app.ui.screens.session.LaunchGate
import eu.emufii.app.ui.screens.session.sessionLaunchGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AzaharReadyCheckTest {
    private val host = Member("h", "Host", 0, setup = true, host = true)
    private val guest = Member("g", "Guest", 0, setup = true)
    private val check = AzaharReadyCheck()

    private fun ready(vararg players: Member, me: Member = host, now: Long = 0, launched: Boolean? = false) =
        check.observe(players.toList(), me.id, me.host, launched, now)

    @Test fun eitherPlayerCanLaunchFirstOnARelay() {
        for (me in listOf(host, guest)) {
            val role = if (me.host) Session.Role.HOST else Session.Role.GUEST
            assertEquals(LaunchGate.None, sessionLaunchGate(role, true, true, false, false, ready(host, guest, me = me)))
            for (delay in listOf(30_000L, 60_000L)) {
                assertTrue(ready(me, me = me, now = delay))
            }
            assertFalse(ready(me, me = me, now = 125_000))
        }
    }

    @Test fun leavingBeforeAgreementDoesNotUnlockLaunch() {
        assertFalse(ready(host))
        assertFalse(ready(host, guest.copy(setup = false)))
        assertFalse(ready(host, guest.copy(setup = null)))
        assertFalse(ready(host, now = 30_000))
        assertFalse(ready(guest, me = guest))
        assertFalse(ready(host, guest, me = guest.copy(id = "new")))
    }

    @Test fun aFailedHeartbeatCannotReuseThePreviousGroup() {
        assertTrue(ready(host, guest))
        assertFalse(check.observe(listOf(host, guest), null, true, false, 5_000))
        assertFalse(ready(host, now = 30_000))
        assertTrue(ready(host, guest, now = 35_000))
    }

    @Test fun aNewPlayerOrAChangeOfMindRevokesAgreement() {
        assertTrue(ready(host, guest))
        assertFalse(ready(host, guest, guest.copy(id = "late", setup = false)))
        assertFalse(ready(host, now = 30_000))
        assertTrue(ready(host, guest))
        assertFalse(ready(host, guest.copy(setup = false)))
        assertFalse(ready(host, now = 30_000))
        assertTrue(ready(host, guest))
        check.reset()
        assertFalse(ready(host, now = 30_000))
    }

    @Test fun aLaunchedHostCanBeAsleepButCannotOverrideAnUnreadyPlayer() {
        assertTrue(ready(guest, me = guest, launched = true))
        assertFalse(ready(guest, guest.copy(id = "late", setup = false), me = guest, launched = true))
        assertFalse(ready(guest.copy(setup = false), me = guest, launched = true))
    }

    @Test fun relayAndClassicRoomUseDifferentStartConditions() {
        for (role in Session.Role.entries) {
            assertEquals(LaunchGate.PlayersNotReady, sessionLaunchGate(role, true, true, true, false, false))
            assertEquals(LaunchGate.RelayUnavailable, sessionLaunchGate(role, true, false, true, false, true))
        }
        assertEquals(LaunchGate.HostNotLaunched, sessionLaunchGate(Session.Role.HOST, false, false, false, false, true))
        assertEquals(LaunchGate.HostNotLaunched, sessionLaunchGate(Session.Role.GUEST, false, false, false, false, true))
        assertEquals(LaunchGate.None, sessionLaunchGate(Session.Role.GUEST, false, true, false, false, true))
        assertEquals(LaunchGate.None, sessionLaunchGate(Session.Role.HOST, false, true, false, false, true))
        assertEquals(LaunchGate.HostNotLaunched, sessionLaunchGate(Session.Role.GUEST, false, true, false, false))
        assertEquals(LaunchGate.GuestsSettingUp, sessionLaunchGate(Session.Role.HOST, false, true, false, true))
    }

    @Test fun losingOrReplacingTheRelayRequiresFreshSetup() {
        val room = RoomRef("127.0.0.1", 24907, "LAB725")
        val relay = AzaharRelayEndpoint(room)
        assertFalse(relay.observe(null, 0))
        assertFalse(relay.observe(room, 5_000))
        assertFalse(relay.observe(null, 8_000))
        assertTrue(relay.observe(room, 20_000))
        assertTrue(relay.observe(room.copy(port = 24908), 21_000))
    }

    @Test fun onlyAFreshConfirmationOfTheRightRoomAllowsTheGameToStart() {
        val plan = NetplayPlan(NetplayPlan.Role.Guest, "127.0.0.1", roomName = "Emufii LAB725")
        assertEquals(AzaharRoomAction.Refresh, plan.azaharRoomAction(plan.roomName, false, false))
        assertEquals(AzaharRoomAction.Leave, plan.azaharRoomAction("Emufii OLD123", true, false))
        assertEquals(AzaharRoomAction.Wait, plan.azaharRoomAction(null, true, true))
        assertEquals(AzaharRoomAction.Wait, plan.azaharRoomAction("Emufii OLD123", true, true))
        assertEquals(AzaharRoomAction.Ready, plan.azaharRoomAction(plan.roomName, true, true))
        val retry = plan.copy(forceAzaharRejoin = true)
        assertEquals(AzaharRoomAction.Leave, retry.azaharRoomAction(plan.roomName, true, false))
        assertEquals(AzaharRoomAction.Ready, retry.azaharRoomAction(plan.roomName, true, true))
    }
}
