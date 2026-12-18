package eu.emufii.app.artwork

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverUpgradeTest {
    private val saved = "https://cdn2.steamgriddb.com/grid/old.png"
    private val scan = "https://art.gametdb.com/wii/cover/US/RMCE01.png"

    @Test fun build168KeepsPicksAndWorkingFallbacksButRetriesMissesOnce() {
        val entries = mutableMapOf<String, Any>(
            "icons_provider_v2" to true, "grid_and_banner_fallbacks_v1" to true,
            "pick:custom" to "content://images/1", "pick:remote" to saved,
            "url:old" to saved, "url:missing" to "", "miss:missing" to 123L,
            "miss:old" to 100L, "other" to true,
        )
        for ((key, value) in coverCacheChanges(entries, "new")) {
            if (value == null) entries.remove(key) else entries[key] = value
        }
        assertEquals("content://images/1", entries["pick:custom"])
        assertEquals(saved, entries["pick:remote"])
        assertEquals(true, entries["other"])
        assertEquals(saved, entries["fallback:old"])
        assertFalse(entries.keys.any { it.startsWith("miss:") || it.startsWith("url:") })

        entries["url:old"] = scan
        entries["url:missing"] = ""
        entries["miss:missing"] = 456L
        assertTrue(coverCacheChanges(entries, "new").isEmpty())
        val next = coverCacheChanges(entries, "next")
        assertEquals(setOf("miss:missing", "url:missing", CATALOGUE_REVISION), next.keys)
    }

    @Test fun currentProviderHitsStayInPlaceOnFirstCatalogueStamp() {
        val changes = coverCacheChanges(mapOf(
            "icons_provider_v2" to true, "icons_provider_v3" to true, "url:hit" to saved,
        ), "new")
        assertEquals(mapOf(CATALOGUE_REVISION to "new"), changes)
    }

    @Test fun anOfflineLaunchCanKeepTheOldCoverUntilTheNewScanLoads() = runBlocking {
        var online = false
        suspend fun lookup() = firstAvailableCover(sequenceOf(scan),
            prepare = { online }, missing = { false }, fallback = { saved })
        assertEquals(saved, lookup())
        online = true
        assertEquals(scan, lookup())
    }

    @Test fun confirmedMissingScansGiveWayToOtherCandidates() = runBlocking {
        val second = "https://images.launchbox-app.com/cover.jpg"
        assertEquals(second, firstAvailableCover(sequenceOf(scan, second),
            prepare = { it == second }, missing = { it == scan }, fallback = { saved }))
        assertNull(firstAvailableCover(sequenceOf(scan),
            prepare = { false }, missing = { true }, fallback = { saved }))
        assertTrue(isScanMiss(scan))
        assertTrue(isScanMiss(second))
        assertFalse(isScanMiss(saved))
        assertFalse(isScanMiss(CATALOGUE_REVISION))
    }
}
