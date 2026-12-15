package io.github.thethreedays.singboxclient.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceTest {
    @Test
    fun scorePrefersLowLossAndKeepsHysteresis() {
        val slow = NodeSample("slow", latencyMs = 80.0, loss = 0.4, jitterMs = 30.0)
        val fast = NodeSample("fast", latencyMs = 40.0, loss = 0.0, jitterMs = 2.0, downBytesPerSec = 2_000_000)
        assertTrue(NodeScore.cost(fast) < NodeScore.cost(slow))
        val chosen = NodeScore.choose("slow", listOf(slow, fast), tolerance = 5.0)
        assertEquals("fast", chosen)
        val close = NodeSample("close", latencyMs = 78.0)
        assertEquals("slow", NodeScore.choose("slow", listOf(slow, close), tolerance = 50.0))
    }

    @Test
    fun speedMathRejectsBadInputsAndCleartext() {
        assertEquals(1_000_000L, SpeedMath.bytesPerSec(1_000, 1_000_000L))
        assertEquals(0L, SpeedMath.bytesPerSec(0, 1))
        assertTrue(SpeedMath.urlAllowed("https://speed.cloudflare.com/__down?bytes=200000"))
        assertFalse(SpeedMath.urlAllowed("http://example.com/a"))
        assertFalse(SpeedMath.urlAllowed("https://user:pw@example.com/a"))
    }

    @Test
    fun recoveryIgnoresVpnAndSameTransport() {
        assertTrue(NetworkRecovery.switched("wifi", "cellular"))
        assertFalse(NetworkRecovery.switched("wifi", "wifi"))
        assertFalse(NetworkRecovery.switched(null, "cellular"))
        assertFalse(NetworkRecovery.switched("vpn", "wifi"))
        assertFalse(NetworkRecovery.switched("wifi", "vpn"))
    }
}
