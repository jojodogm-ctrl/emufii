package eu.emufii.app.update

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class UpdateChecksTest {
    private val release = AndroidRelease(
        ApkIdentity("eu.emufii.app", 171, "a".repeat(64)),
        "3.0.3", "b".repeat(64), URI("https://example.org/update.apk"), 1024
    )

    @Test fun everyReopenChecksEvenAfterARecentBackgroundLookup() = runBlocking {
        var time = 0L
        var calls = 0
        val checks = UpdateChecks(this, { time }) { calls++; release }
        assertEquals(release, checks.find(background = true)?.getOrThrow())
        repeat(3) {
            time += 1000
            assertEquals(release, checks.find(background = false)?.getOrThrow())
        }
        time += UPDATE_INTERVAL - 1
        assertNull(checks.find(background = true))
        time++
        assertEquals(release, checks.find(background = true)?.getOrThrow())
        assertEquals(5, calls)
    }

    @Test fun aForegroundRequestSharesTheRunningJob() = runBlocking {
        val gate = CountDownLatch(1)
        var calls = 0
        val checks = UpdateChecks(this, { 0L }) {
            calls++
            check(gate.await(5, TimeUnit.SECONDS))
            release
        }
        val background = async(start = CoroutineStart.UNDISPATCHED) { checks.find(background = true) }
        val foreground = async(start = CoroutineStart.UNDISPATCHED) { checks.find(background = false) }
        gate.countDown()
        assertEquals(release, background.await()?.getOrThrow())
        assertEquals(release, foreground.await()?.getOrThrow())
        assertEquals(1, calls)
    }

    @Test fun noNewReleaseIsDistinctFromSkippingTheCheck() = runBlocking {
        val checks = UpdateChecks(this, { 0L }) { null }
        val result = checkNotNull(checks.find(background = false))
        assertNull(result.getOrThrow())
        assertNull(checks.find(background = true))
    }

    @Test fun failedLookupCanRetryOnTheNextOpen() = runBlocking {
        var offline = true
        val checks = UpdateChecks(this, { 0L }) {
            if (offline) throw IOException("offline")
            release
        }
        assertTrue(checks.find(background = false)?.isFailure == true)
        offline = false
        assertEquals(release, checks.find(background = false)?.getOrThrow())
    }

    @Test fun noNotificationForInstalledDismissedOrPreviouslyNotifiedBuilds() {
        assertTrue(shouldNotifyUpdate(171, installed = 170, dismissed = 0, notified = 0))
        assertFalse(shouldNotifyUpdate(171, installed = 171, dismissed = 0, notified = 0))
        assertFalse(shouldNotifyUpdate(171, installed = 170, dismissed = 171, notified = 0))
        assertFalse(shouldNotifyUpdate(171, installed = 170, dismissed = 0, notified = 171))
        assertFalse(shouldNotifyUpdate(171, installed = 170, dismissed = 0, notified = 172))
        assertTrue(shouldNotifyUpdate(172, installed = 170, dismissed = 171, notified = 171))
    }
}
