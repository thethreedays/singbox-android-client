package io.github.thethreedays.singboxclient.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class TunnelPolicyTest {
    @Test
    fun fullTunnelAddsBothFamiliesAndDropsExcludes() {
        val enforced = TunnelPolicy.enforceFullTunnel(
            TunSpec(
                mtu = 1500,
                addresses = listOf(Cidr("172.19.0.1", 30)),
                routes = listOf(Cidr("10.0.0.0", 8)),
                excludeRoutes = listOf(Cidr("1.1.1.1", 32)),
                dnsServers = listOf("172.19.0.2"),
            ),
        )
        assertTrue(enforced.addresses.any { it.address.contains(':') })
        assertTrue(enforced.routes.any { it.address == "0.0.0.0" && it.prefix == 0 })
        assertTrue(enforced.routes.any { it.address == "::" && it.prefix == 0 })
        assertTrue(enforced.excludeRoutes.isEmpty())
        assertTrue(enforced.dnsServers.any { it.contains(':') })
    }
}

class EwmaTest {
    @Test
    fun firstSampleIsItself() {
        assertEquals(100.0, Ewma.next(null, 100.0, 0.5), 0.001)
    }

    @Test
    fun blendsHistory() {
        assertEquals(50.0, Ewma.next(100.0, 0.0, 0.5), 0.001)
    }
}

class HysteresisSelectorTest {
    @Test
    fun smallImprovementDoesNotSwitch() {
        val chosen = HysteresisSelector.choose(
            currentId = "a",
            rttMs = mapOf("a" to 100.0, "b" to 80.0),
            toleranceMs = 50.0,
        )
        assertEquals("a", chosen)
    }

    @Test
    fun clearImprovementSwitches() {
        val chosen = HysteresisSelector.choose(
            currentId = "a",
            rttMs = mapOf("a" to 100.0, "b" to 40.0),
            toleranceMs = 50.0,
        )
        assertEquals("b", chosen)
    }
}

class LogRedactorTest {
    @Test
    fun stripsSecrets() {
        val raw = """get https://user:token@example.com/sub?token=abc vmess://abcd {"password":"secret"}"""
        val cleaned = LogRedactor.redact(raw)
        assertFalse(cleaned.contains("token@"))
        assertFalse(cleaned.contains("abcd"))
        assertFalse(cleaned.contains("secret"))
        assertTrue(cleaned.contains("vmess://***"))
        assertTrue(cleaned.contains("https://***@example.com/sub?token=***"))
    }
}

class LatencyRunnerTest {
    @Test
    fun concurrencyStaysBounded() = runBlocking {
        val runner = LatencyRunner<Int>(maxConcurrency = 4, timeoutMs = 5_000)
        val inFlight = AtomicInteger()
        val maxSeen = AtomicInteger()
        val events = runner.probeAll((1..12).toList()) {
            val now = inFlight.incrementAndGet()
            maxSeen.updateAndGet { current -> maxOf(current, now) }
            delay(40)
            inFlight.decrementAndGet()
            1L
        }
        assertEquals(12, events.size)
        assertTrue(maxSeen.get() in 1..4)
    }

    @Test
    fun cancellationDoesNotWaitForTimeout() = runBlocking {
        val runner = LatencyRunner<Int>(maxConcurrency = 1, timeoutMs = 30_000)
        val started = CompletableDeferred<Unit>()
        val job = async {
            runner.probeAll(listOf(1)) {
                started.complete(Unit)
                delay(30_000)
                1L
            }
        }
        started.await()
        val began = System.nanoTime()
        job.cancel()
        job.join()
        val elapsedMs = (System.nanoTime() - began) / 1_000_000
        assertTrue(elapsedMs < 5_000)
    }
}
