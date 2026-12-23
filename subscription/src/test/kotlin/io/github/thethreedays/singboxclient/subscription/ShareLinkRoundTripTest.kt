package io.github.thethreedays.singboxclient.subscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareLinkRoundTripTest {
    private val uuid = "11111111-1111-4111-8111-111111111111"

    @Test
    fun vlessRoundTripAndDedupe() = roundTrip(
        NodeFactory().create("东京", Protocols.VLESS, "a.example", 443, uuid, sni = "a.example", tls = true, network = "ws", path = "/ws", host = "a.example")!!,
    )

    @Test
    fun vmessRoundTripAndDedupe() = roundTrip(
        NodeFactory().create("大阪", Protocols.VMESS, "b.example", 443, uuid, method = "auto", network = "ws", path = "/v", host = "b.example", sni = "b.example", tls = true)!!,
    )

    @Test
    fun trojanRoundTripAndDedupe() = roundTrip(
        NodeFactory().create("京都", Protocols.TROJAN, "c.example", 443, "secret", sni = "c.example", tls = true)!!,
    )

    @Test
    fun shadowsocksRoundTripAndDedupe() {
        val node = NodeFactory().create("名古屋", Protocols.SHADOWSOCKS, "d.example", 8388, "pass", method = "aes-256-gcm")!!
        val link = ShareLinkEncoder.encode(node)!!
        assertTrue(link.startsWith("ss://"))
        assertFalse(link.substringAfter("ss://").substringBefore("@").contains("="))
        roundTrip(node)
    }

    @Test
    fun hysteria2KeepsObfsAndOmitsInsecureByDefault() {
        val node = NodeFactory().create(
            "札幌",
            Protocols.HYSTERIA2,
            "e.example",
            443,
            "hy-secret",
            sni = "e.example",
            tls = true,
            hopPorts = "20000:30000",
            obfs = "salamander",
            obfsPassword = "obfs-secret",
        )!!
        val link = ShareLinkEncoder.encode(node)!!
        assertTrue(link.contains("obfs=salamander"))
        assertTrue(link.contains("obfs-password=obfs-secret"))
        assertFalse(link.contains("insecure="))
        roundTrip(node)
        val flagged = node.copy(insecureRequested = true)
        assertTrue(ShareLinkEncoder.encode(flagged)!!.contains("insecure=1"))
    }

    @Test
    fun tuicUsesUuidAndPassword() {
        val node = NodeFactory().create("福冈", Protocols.TUIC, "f.example", 443, "$uuid:tuic-pass", sni = "f.example", tls = true, congestion = "bbr")!!
        val link = ShareLinkEncoder.encode(node)!!
        assertTrue(link.startsWith("tuic://$uuid:"))
        roundTrip(node)
    }

    @Test
    fun hiddenNameDoesNotKeepRemark() {
        val node = NodeFactory().create("家里备注", Protocols.VLESS, "a.example", 443, uuid, tls = true)!!
        val link = ShareLinkEncoder.encode(node, hideName = true)!!
        assertTrue(link.endsWith("#Hangxian"))
        assertFalse(link.contains("家里备注"))
    }

    @Test
    fun wireGuardIsBlocked() {
        val node = NodeFactory().create(
            "wg",
            Protocols.WIREGUARD,
            "wg.example",
            51820,
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            localAddress = "10.0.0.2/32",
            peerPublicKey = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        )!!
        assertNull(ShareLinkEncoder.encode(node))
        assertEquals("WireGuard 含私钥，不能生成二维码", ShareLinkEncoder.blockedReason(node))
    }

    private fun roundTrip(node: ProxyNode) {
        val link = ShareLinkEncoder.encode(node)
        assertNotNull(link)
        val parsed = SubscriptionTextParser.parse(link!!).nodes.single()
        assertEquals(node.protocol, parsed.protocol)
        assertEquals(node.server, parsed.server)
        assertEquals(node.port, parsed.port)
        assertEquals(node.secret, parsed.secret)
        assertEquals(node.obfs, parsed.obfs)
        assertEquals(node.obfsPassword, parsed.obfsPassword)
        val snapshot = ProfileSnapshot(nodes = listOf(parsed, parsed.copy(id = "dup", name = "copy")))
        val (next, removed) = NodeDedup.apply(snapshot)
        assertEquals(1, removed)
        assertEquals(1, next.nodes.size)
    }
}
