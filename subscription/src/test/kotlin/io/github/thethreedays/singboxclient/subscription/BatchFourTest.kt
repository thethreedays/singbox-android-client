package io.github.thethreedays.singboxclient.subscription

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitAndEvasionTest {
    @Test
    fun splitDnsUsesLocalRuleSetAndSeparateDetours() {
        val node = node("exit")
        val rule = BinaryRuleSet("geosite-cn", "https://example.com/geosite-cn.srs", "direct", "/data/geosite-cn.srs")
        val json = ConfigGenerator.generate(
            nodes = listOf(node),
            selectedNodeId = node.id,
            autoSelect = false,
            settings = UserSettings(splitDns = true, dnsRace = false),
            ruleSets = listOf(rule),
        )
        val root = Json.parseToJsonElement(json).jsonObject
        val servers = root.getValue("dns").jsonObject.getValue("servers").jsonArray.map { it.jsonObject }
        val byTag = servers.associateBy { it.getValue("tag").jsonPrimitive.content }
        assertEquals("proxy", byTag.getValue("doh-cloudflare").getValue("detour").jsonPrimitive.content)
        assertEquals("direct", byTag.getValue("doh-cn").getValue("detour").jsonPrimitive.content)
        val rules = root.getValue("dns").jsonObject.getValue("rules").jsonArray.map { it.jsonObject }
        assertEquals("geosite-cn", rules.first().getValue("rule_set").jsonPrimitive.content)
        assertEquals("doh-cn", rules.first().getValue("server").jsonPrimitive.content)
        val tags = root.getValue("outbounds").jsonArray.map { it.jsonObject.getValue("tag").jsonPrimitive.content }
        assertTrue(tags.contains("direct"))
    }

    @Test
    fun splitDnsStaysOffWithoutTheLocalRuleSet() {
        val node = node("exit")
        val json = ConfigGenerator.generate(
            nodes = listOf(node),
            selectedNodeId = node.id,
            autoSelect = false,
            settings = UserSettings(splitDns = true),
        )
        val text = json
        assertFalse(text.contains("doh-cn"))
        assertFalse(text.contains("\"detour\":\"direct\""))
    }

    @Test
    fun evasionOptionsAreOptIn() {
        val hy = NodeFactory().create(
            "hy",
            Protocols.HYSTERIA2,
            "hy.example",
            443,
            "secret",
            hopPorts = "20000-40000",
        )!!
        val ss = NodeFactory().create(
            "ss",
            Protocols.SHADOWSOCKS,
            "ss.example",
            443,
            "A" + "A".repeat(15),
            method = "2022-blake3-aes-128-gcm",
        )!!
        val vless = node("web")
        val plain = ConfigGenerator.generate(listOf(hy, ss, vless), vless.id, false, UserSettings())
        assertFalse(plain.contains("server_ports"))
        assertFalse(plain.contains("fragment"))
        assertFalse(plain.contains("multiplex"))
        assertFalse(plain.contains("\"port\":443"))
        val on = ConfigGenerator.generate(
            listOf(hy, ss, vless),
            vless.id,
            false,
            UserSettings(tlsFragment = true, recordFragment = true, muxPadding = true, blockQuic = true, portHop = true),
        )
        assertTrue(on.contains("\"server_ports\":[\"20000:40000\"]"))
        assertTrue(on.contains("\"fragment\":true"))
        assertTrue(on.contains("\"record_fragment\":true"))
        assertTrue(on.contains("\"padding\":true"))
        assertTrue(on.contains("2022-blake3-aes-128-gcm"))
        assertTrue(on.contains("\"network\":\"udp\""))
        val hyTls = Json.parseToJsonElement(on).jsonObject.getValue("outbounds").jsonArray
            .map { it.jsonObject }
            .first { it.getValue("type").jsonPrimitive.content == "hysteria2" }
            .getValue("tls").jsonObject
        assertFalse(hyTls.containsKey("fragment"))
    }

    @Test
    fun hopRangeIsNormalizedOrDropped() {
        assertEquals("20000:40000", HopPorts.normalize("20000-40000"))
        assertNull(HopPorts.normalize("40000-20000"))
        assertNull(HopPorts.normalize("not-a-range"))
    }
}

private fun node(name: String): ProxyNode {
    val uuid = "11111111-1111-4111-8111-${name.hashCode().toUInt().toString().padStart(12, '0').take(12)}"
    return NodeFactory().create(name, Protocols.VLESS, "$name.example", 443, uuid, tls = true, sni = "$name.example")!!
}
