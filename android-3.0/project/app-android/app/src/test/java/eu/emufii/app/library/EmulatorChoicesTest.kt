package eu.emufii.app.library

import eu.emufii.app.azahar.AzaharPackage
import eu.emufii.app.wfc.MelonDsPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmulatorChoicesTest {
    private fun variant(key: String, online: Boolean = false, update: Long = 1L) =
        EmulatorVariant(key.substringBefore('#'), key, null, update, key, online)

    @Test fun changingOneModeLeavesTheOtherAlone() {
        val standard = variant("org.ppsspp.ppsspp", online = true)
        val gold = variant("org.ppsspp.ppssppgold", online = true)
        val core = variant("com.retroarch#ppsspp")
        val picks = EmulatorChoices(Console.PSP, listOf(standard, gold, core), gold.key, standard.key)
        assertEquals(gold, picks.solo)
        assertEquals(standard, picks.multiplayer)
        assertEquals(core, picks.soloFor(core.key))
        assertEquals(gold, picks.soloFor("removed"))
        assertEquals(standard, picks.copy(soloKey = core.key).multiplayer)
        assertEquals(gold, picks.copy(multiplayerKey = gold.key).solo)
        assertEquals(standard, picks.copy(multiplayerKey = core.key).multiplayer)
        assertNull(picks.copy(variants = listOf(core)).multiplayer)
    }

    @Test fun dsWirelessRequiresAnEditionButWfcCanStillUseMelon() {
        fun ds(pkg: String) = variant(pkg, MelonDsPackage.supportsNetplay(pkg))
        val melon = ds(MelonDsPackage.MAIN)
        val edition = ds(MelonDsPackage.DUALS_EMUFII)
        val dev = ds(MelonDsPackage.DUALS_DEV)
        val picks = EmulatorChoices(Console.DS, listOf(melon, ds(MelonDsPackage.DUALS)), melon.key, dev.key)
        assertNull(picks.multiplayer)
        assertEquals(melon, picks.wfc)
        val installed = picks.copy(variants = listOf(edition, dev, melon))
        assertEquals(melon, installed.solo)
        assertEquals(dev, installed.multiplayer)
        assertEquals(edition, installed.copy(multiplayerKey = null).multiplayer)
        assertEquals(melon, installed.copy(variants = listOf(melon)).wfc)
    }

    @Test fun automaticSwitchUsesNewestEligibleEdenAndPreservesOrderForTies() {
        val eden = variant("dev.eden.eden_emulator", true, 10)
        val nightly = variant("dev.eden.eden_emulator.nightly", true, 20)
        val fork = variant("org.citron.citron_emu", false, 30)
        val picks = EmulatorChoices(Console.SWITCH, listOf(eden, nightly, fork), fork.key, null)
        assertEquals(fork, picks.solo)
        assertEquals(nightly, picks.multiplayer)
        assertEquals(eden, picks.copy(variants = listOf(eden, nightly.copy(lastUpdate = 10))).multiplayer)
        assertEquals(nightly, picks.copy(soloKey = null, multiplayerKey = eden.key).solo)
    }

    @Test fun azaharRfIsOfferedBesideAzaharAndNeverPickedOverIt() {
        val installed = Console.THREE_DS.emulatorPackages.map { variant(it, online = true) }
        val picks = EmulatorChoices(Console.THREE_DS, installed, null, null)
        assertEquals(AzaharPackage.MAIN, picks.multiplayer?.key)
        assertEquals(AzaharPackage.MAIN, picks.solo?.key)
        assertEquals(AzaharPackage.RF, picks.copy(multiplayerKey = AzaharPackage.RF).multiplayer?.key)
        assertEquals(AzaharPackage.RF, picks.copy(variants = installed.filter { it.key == AzaharPackage.RF }).multiplayer?.key)
    }

    @Test fun builtInSessionsIgnoreExternalSoloCores() {
        val own = variant("eu.emufii.app", true)
        val a = variant("com.retroarch#nestopia")
        val b = variant("com.retroarch#fceumm")
        val picks = EmulatorChoices(Console.NES, listOf(own, a, b), a.key, b.key)
        assertEquals(a, picks.solo)
        assertEquals(b, picks.soloFor(b.key))
        assertEquals(own, picks.multiplayer)
        assertEquals(own, picks.copy(variants = listOf(own)).solo)
    }
}
