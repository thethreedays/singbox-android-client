package io.github.thethreedays.singboxclient.subscription

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TunModeConfigTest {
    private val uuid = "123e4567-e89b-12d3-a456-426614174000"

    @Test
    fun tunDefaultKeepsTunnelAndDoesNotOpenLan() {
        val node = NodeFactory().create("n", Protocols.VLESS, "a.example", 443, uuid, tls = true)!!
        val json = ConfigGenerator.generate(listOf(node), node.id, false, UserSettings())
        assertTrue(json.contains("\"type\":\"tun\""))
        assertFalse(json.contains("\"listen\":\"0.0.0.0\""))
        assertFalse(json.contains("\"listen_port\":7890"))
    }

    @Test
    fun proxyOnlyOmitsTunAndBindsLoopback() {
        val node = NodeFactory().create("n", Protocols.VLESS, "a.example", 443, uuid, tls = true)!!
        val json = ConfigGenerator.generate(listOf(node), node.id, false, UserSettings(tunEnabled = false))
        assertFalse(json.contains("\"type\":\"tun\""))
        assertTrue(json.contains("\"type\":\"mixed\""))
        assertTrue(json.contains("\"listen\":\"127.0.0.1\""))
        assertTrue(json.contains("\"listen_port\":7890"))
        assertFalse(json.contains("\"listen\":\"0.0.0.0\""))
        assertTrue(json.contains("\"final\":\"proxy\""))
        assertTrue(json.contains("hijack-dns"))
    }

    @Test
    fun proxyOnlyLanBindOnlyWhenShareLanIsOn() {
        val node = NodeFactory().create("n", Protocols.VLESS, "a.example", 443, uuid, tls = true)!!
        val json = ConfigGenerator.generate(
            listOf(node),
            node.id,
            false,
            UserSettings(tunEnabled = false, shareLan = true),
        )
        assertFalse(json.contains("\"type\":\"tun\""))
        assertTrue(json.contains("\"listen\":\"0.0.0.0\""))
        assertTrue(json.contains("\"listen_port\":7890"))
        assertFalse(json.contains("\"listen\":\"127.0.0.1\""))
        val keyOff = ConfigGenerator.cacheKey(listOf(node), node.id, false, UserSettings())
        val keyProxy = ConfigGenerator.cacheKey(listOf(node), node.id, false, UserSettings(tunEnabled = false))
        assertTrue(keyOff != keyProxy)
    }
}
