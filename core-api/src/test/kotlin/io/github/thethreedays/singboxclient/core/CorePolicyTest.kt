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
        assertFalse(cleaned.contains("/sub"))
        assertTrue(cleaned.contains("vmess://***"))
        assertTrue(cleaned.contains("https://***@example.com/***"))
    }

    @Test
    fun stripsAddressesUuidsAndKnownSecrets() {
        val raw = "dial 203.0.113.8 [2001:db8::1] id 123e4567-e89b-12d3-a456-426614174000 host node.example"
        val cleaned = LogRedactor.redact(raw, listOf("node.example", "super-secret-token"))
        assertFalse(cleaned.contains("203.0.113.8"))
        assertFalse(cleaned.contains("2001:db8"))
        assertFalse(cleaned.contains("123e4567"))
        assertFalse(cleaned.contains("node.example"))
        assertTrue(cleaned.contains("dial"))
    }
}

class LogRingTest {
    @Test
    fun dropsOldestWhenFull() {
        val ring = LogRing(2)
        ring.append(1, LogLevel.INFO, "app", "a")
        ring.append(2, LogLevel.INFO, "app", "b")
        ring.append(3, LogLevel.WARN, "app", "c")
        val snapshot = ring.snapshot()
        assertEquals(2, snapshot.size)
        assertEquals("b", snapshot[0].message)
        assertEquals("c", snapshot[1].message)
    }

    @Test
    fun exportFiltersLevelAndQuery() {
        val ring = LogRing(8)
        ring.append(1, LogLevel.DEBUG, "app", "noise")
        ring.append(2, LogLevel.ERROR, "core", "failed handshake")
        val text = ring.export(LogLevel.WARN, "hand")
        assertTrue(text.contains("failed handshake"))
        assertFalse(text.contains("noise"))
    }
}

class RuleSetCheckTest {
    @Test
    fun acceptsWhenUnpinnedAndRejectsMismatch() {
        val bytes = "srs".toByteArray()
        val accepted = RuleSetCheck.decide(bytes, null) as RuleSetVerdict.Accepted
        assertEquals(64, accepted.sha256.length)
        val wrong = "a".repeat(64)
        val rejected = RuleSetCheck.decide(bytes, wrong)
        assertTrue(rejected is RuleSetVerdict.Rejected)
        val again = RuleSetCheck.decide(bytes, accepted.sha256)
        assertTrue(again is RuleSetVerdict.Accepted)
    }

    @Test
    fun rejectsOversizedPayload() {
        val huge = ByteArray(CoreLimits.RULESET_MAX_BYTES + 1)
        val verdict = RuleSetCheck.decide(huge, null)
        assertTrue(verdict is RuleSetVerdict.Rejected)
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
