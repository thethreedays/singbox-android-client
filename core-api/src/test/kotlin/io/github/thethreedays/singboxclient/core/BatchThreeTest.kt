package io.github.thethreedays.singboxclient.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {
    @Test
    fun roundTripAndRejectsTamper() {
        val password = "correct horse".toCharArray()
        val plain = "nodes-and-rules".toByteArray()
        val file = BackupCrypto.encrypt(password.copyOf(), plain)
        assertEquals("nodes-and-rules", BackupCrypto.decrypt(password.copyOf(), file).toString(Charsets.UTF_8))
        file[file.size - 1] = (file[file.size - 1].toInt() xor 1).toByte()
        assertThrows(BackupCrypto.Rejected::class.java) {
            BackupCrypto.decrypt(password.copyOf(), file)
        }
        assertThrows(BackupCrypto.Rejected::class.java) {
            BackupCrypto.encrypt("short".toCharArray(), plain)
        }
    }
}

class LeakCheckTest {
    @Test
    fun parsesTraceAndClassifies() {
        val ip = LeakCheck.parseTraceIp("fl=1\nip=203.0.113.8\nts=1\n")
        assertEquals("203.0.113.8", ip)
        assertEquals(LeakCheck.Level.OK, LeakCheck.dnsFinding(listOf("172.19.0.2")).level)
        assertEquals(LeakCheck.Level.LEAK, LeakCheck.dnsFinding(listOf("8.8.8.8")).level)
        assertEquals(LeakCheck.Level.LEAK, LeakCheck.ipv6Finding(listOf("2001:db8::1"), "2001:db8::1").level)
        assertTrue(LeakCheck.isGlobalIpv6("2001:db8::1"))
        assertFalse(LeakCheck.isGlobalIpv6("fe80::1"))
        assertTrue(LeakCheck.exitUrlAllowed(LeakCheck.DEFAULT_EXIT_URL))
        assertFalse(LeakCheck.exitUrlAllowed("http://1.1.1.1/cdn-cgi/trace"))
    }

    @Test
    fun stunRoundTripAddress() {
        val request = LeakCheck.bindingRequest(ByteArray(12) { it.toByte() })
        assertEquals(20, request.size)
        assertEquals(0x01, request[1].toInt())
        val mapped = byteArrayOf(203.toByte(), 0, 113, 9)
        val cookie = byteArrayOf(0x21, 0x12, 0xA4.toByte(), 0x42)
        val xored = ByteArray(4) { (mapped[it].toInt() xor cookie[it].toInt()).toByte() }
        val packet = ByteArray(32)
        packet[0] = 0x01
        packet[1] = 0x01
        packet[20] = 0x00
        packet[21] = 0x20
        packet[22] = 0x00
        packet[23] = 0x08
        packet[25] = 0x01
        xored.copyInto(packet, 28)
        assertEquals("203.0.113.9", LeakCheck.xorMappedAddress(packet))
        assertEquals(LeakCheck.Level.LEAK, LeakCheck.stunFinding("203.0.113.8", "198.51.100.4", setOf("198.51.100.4")).level)
        assertEquals(LeakCheck.Level.OK, LeakCheck.stunFinding("203.0.113.8", "203.0.113.8", emptySet()).level)
    }
}

class TrafficLedgerTest {
    @Test
    fun diffsFromBaselineAndPrunesOldDays() {
        val first = mapOf("a" to TrafficLedger.Counter(10, 20))
        assertTrue(TrafficLedger.diff(emptyMap(), first).isEmpty())
        val second = mapOf("a" to TrafficLedger.Counter(15, 40))
        val delta = TrafficLedger.diff(first, second)
        assertEquals(5, delta.getValue("a").up)
        assertEquals(20, delta.getValue("a").down)
        val reset = TrafficLedger.diff(second, mapOf("a" to TrafficLedger.Counter(1, 1)))
        assertEquals(1, reset.getValue("a").up)
        var history = TrafficLedger.add(emptyMap(), day = 100, delta = delta)
        history = TrafficLedger.add(history, day = 100, delta = delta)
        assertEquals(10, history.getValue(100L).getValue("a").up)
        history = TrafficLedger.add(history, day = 200, delta = delta, keepDays = 90)
        assertFalse(history.containsKey(100L))
    }
}

class PowerPolicyTest {
    @Test
    fun slowsRefreshAndProbes() {
        val hour = 3_600_000L
        assertFalse(PowerPolicy.shouldRefresh(true, powerSaveMode = true, screenOn = true, intervalHours = 6, elapsedMs = 12 * hour))
        assertFalse(PowerPolicy.shouldRefresh(true, powerSaveMode = false, screenOn = false, intervalHours = 6, elapsedMs = 6 * hour))
        assertTrue(PowerPolicy.shouldRefresh(true, powerSaveMode = false, screenOn = false, intervalHours = 6, elapsedMs = 12 * hour))
        assertEquals(2, PowerPolicy.latencyConcurrency(true, powerSaveMode = true))
        assertEquals(8, PowerPolicy.latencyConcurrency(true, powerSaveMode = false))
        assertEquals("15m", PowerPolicy.urltestInterval(true, powerSaveMode = true))
    }
}
