package eu.emufii.app.ui.sky

import eu.emufii.app.network.CoordinatorError
import eu.emufii.app.network.parseSparkProfile
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SparkCheckTest {
    @Test fun countdownRoundsUpAndStopsAtZero() {
        assertEquals(300, sparkWaitSeconds(301000L, 1000L))
        assertEquals(1, sparkWaitSeconds(301000L, 300999L))
        assertEquals(0, sparkWaitSeconds(301000L, 301000L))
        assertEquals(0, sparkWaitSeconds(301000L, 301001L))
    }

    @Test fun profileRestoresTheServerDelayWithoutChangingTheVerdict() {
        val now = System.currentTimeMillis()
        val me = parseSparkProfile(JSONObject().put("spark", true).put("spark_retry_after", 73))
        assertTrue(me.spark)
        assertTrue(me.checkAfter in now + 73000L..System.currentTimeMillis() + 73000L)
        assertEquals(0L, parseSparkProfile(JSONObject()).checkAfter)
        assertEquals(0L, parseSparkProfile(JSONObject().put("spark_retry_after", -1)).checkAfter)
    }

    @Test fun cooldownIsAnHttpRefusalAndKeepsTheLastConfirmedStatus() {
        val error: CoordinatorError = CoordinatorError.RetryLater(429, "spark_cooldown", 38)
        assertEquals(429, (error as CoordinatorError.Http).status)
        val previous = parseSparkProfile(JSONObject().put("spark", true))
        val updated = previous.copy(checkAfter = 5000L + (error as CoordinatorError.RetryLater).seconds * 1000L)
        assertTrue(updated.spark)
        assertEquals(38, sparkWaitSeconds(updated.checkAfter, 5000L))
    }
}
