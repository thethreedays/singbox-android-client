package io.github.thethreedays.singboxclient.subscription

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceConfigTest {
    @Test
    fun tuningIsOffUntilAsked() {
        val node = NodeFactory().create("n", Protocols.VLESS, "a.example", 443, "11111111-1111-4111-8111-111111111111", tls = true)!!
        val hy = NodeFactory().create("h", Protocols.HYSTERIA2, "h.example", 443, "secret")!!
        val plain = ConfigGenerator.generate(listOf(node, hy), node.id, false, UserSettings())
        assertFalse(plain.contains("tcp_fast_open"))
        assertFalse(plain.contains("tcp_multi_path"))
        assertFalse(plain.contains("up_mbps"))
        val tuned = ConfigGenerator.generate(
            listOf(node, hy),
            node.id,
            false,
            UserSettings(tcpFastOpen = true, multipathTcp = true, hysteriaUpMbps = 50, hysteriaDownMbps = 200),
        )
        assertTrue(tuned.contains("\"tcp_fast_open\":true"))
        assertTrue(tuned.contains("\"tcp_multi_path\":true"))
        assertTrue(tuned.contains("\"up_mbps\":50"))
        assertTrue(tuned.contains("\"down_mbps\":200"))
        val hyObject = tuned.substringAfter("\"type\":\"hysteria2\"")
        assertFalse(hyObject.substringBefore("\"type\":").contains("tcp_fast_open"))
    }
}
