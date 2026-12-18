package eu.emufii.app.ui.screens.onboarding

import eu.emufii.app.settings.OnboardingMigration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkOnboardingTest {
    private val app = "eu.emufii.app"

    @Test fun onlyAnExistingPublicInstallGetsTheOneTimePage() {
        assertTrue(OnboardingMigration.showArtworkUpgrade(true, false, app, 169))
        assertFalse(OnboardingMigration.showArtworkUpgrade(true, true, app, 169))
        assertFalse(OnboardingMigration.showArtworkUpgrade(true, false, app, 168))
        assertFalse(OnboardingMigration.showArtworkUpgrade(true, false, app, 170))
        assertFalse(OnboardingMigration.showArtworkUpgrade(true, false, "$app.preview", 169))
    }

    @Test fun freshAndUnfinishedInstallsKeepTheNormalFlow() {
        assertFalse(OnboardingMigration.showArtworkUpgrade(false, false, app, 169))
        val inputs = OnbInputs(false, emptySet(), voice = false, secondDisplay = false)
        assertEquals(OnbPage.WELCOME, OnboardingFlow.resume(inputs, null))
        assertEquals(OnbPage.FOLDER, OnboardingFlow.resume(inputs, OnbPage.FOLDER))
        assertEquals(1, OnboardingFlow.pages(inputs).count { it == OnbPage.ARTWORK })
        assertEquals(OnbPage.DONE, OnboardingFlow.pages(inputs).last())
        assertFalse(OnbPage.ARTWORK in OnboardingFlow.pages(inputs.copy(onlineOnly = true)))
    }

    @Test fun upgradeHasNoOtherPageEvenWithASavedStep() {
        for (online in listOf(null, false, true)) {
            val inputs = OnbInputs(online, emptySet(), voice = true, secondDisplay = true, artworkOnly = true)
            assertEquals(listOf(OnbPage.ARTWORK), OnboardingFlow.pages(inputs))
            assertEquals(OnbPage.ARTWORK, OnboardingFlow.resume(inputs, OnbPage.DONE))
            assertNull(OnboardingFlow.previous(inputs, OnbPage.ARTWORK))
            assertNull(OnboardingFlow.next(inputs, OnbPage.ARTWORK))
        }
    }
}
