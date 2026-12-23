package io.github.thethreedays.singboxclient.subscription

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeTunnelAndSingBox114Test {
    @Test
    fun parsesEdgeTunnelVlessWsEchEarlyDataAndPreservesPlus() {
        val link = "vless://11111111-1111-4111-8111-111111111111@104.16.0.1:2053" +
            "?security=tls&type=WS&ech=cloudflare-ech.com%2Bhttps%3A%2F%2Fdns.alidns.com%2Fdns-query" +
            "&host=node.example.com&fp=chrome&path=%2Fproxyip%3D1.1.1.1%2Ba%3Fed%3D2560#CF1"
        val node = ShareLinkParser.parse(link, NodeFactory())!!
        assertEquals("ws", node.network)
        assertEquals("node.example.com", node.sni)
        assertEquals("node.example.com", node.host)
        assertEquals(2560, node.maxEarlyData)
        assertEquals("Sec-WebSocket-Protocol", node.earlyDataHeaderName)
        assertEquals("/proxyip=1.1.1.1+a", node.path)
        assertTrue(node.echEnabled)
        assertEquals("cloudflare-ech.com", node.echQueryServerName)

        val json = ConfigGenerator.generate(listOf(node), node.id, false, UserSettings())
        val root = Json.parseToJsonElement(json).jsonObject
        val out = root.getValue("outbounds").jsonArray.map { it.jsonObject }.first { it.getValue("type").jsonPrimitive.content == "vless" }
        assertEquals("cloudflare-ech.com", out.getValue("tls").jsonObject.getValue("ech").jsonObject.getValue("query_server_name").jsonPrimitive.content)
        assertEquals(2560, out.getValue("transport").jsonObject.getValue("max_early_data").jsonPrimitive.int)
        assertEquals("doh-bootstrap", root.getValue("route").jsonObject.getValue("default_domain_resolver").jsonPrimitive.content)
        val dnsRules = root.getValue("dns").jsonObject.getValue("rules").jsonArray.map { it.jsonObject }
        dnsRules.filter { it["action"]?.jsonPrimitive?.content == "evaluate" }.forEach {
            assertFalse(it.containsKey("race"))
        }
    }

    @Test
    fun realityAlwaysEmitsUtlsAndUnpaddedBase64UrlKeyAccepted() {
        val pbk = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        assertTrue(ManualNode.isKey(pbk))
        val node = NodeFactory().create(
            name = "r",
            protocol = Protocols.VLESS,
            server = "1.2.3.4",
            port = 443,
            secret = "11111111-1111-4111-8111-111111111111",
            tls = true,
            sni = "www.microsoft.com",
            realityPublicKey = pbk,
        )!!
        val json = ConfigGenerator.generate(listOf(node), node.id, false, UserSettings())
        val root = Json.parseToJsonElement(json).jsonObject
        val out = root.getValue("outbounds").jsonArray.map { it.jsonObject }.first { it.getValue("type").jsonPrimitive.content == "vless" }
        assertTrue(out.getValue("tls").jsonObject.getValue("utls").jsonObject.getValue("enabled").jsonPrimitive.boolean)
    }

    @Test
    fun dropsDanglingWireGuardOnlyUrltestGroup() {
        val wg = NodeFactory().create(
            name = "wg",
            protocol = Protocols.WIREGUARD,
            server = "1.2.3.4",
            port = 51820,
            secret = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            peerPublicKey = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=",
            localAddress = "10.0.0.2/32",
        )!!
        val group = PolicyGroup("deadbeef", "wg-auto", PolicyGroup.URLTEST, listOf(wg.id))
        val json = ConfigGenerator.generate(listOf(wg), wg.id, false, UserSettings(), groups = listOf(group), activeGroupId = group.id)
        val root = Json.parseToJsonElement(json).jsonObject
        val proxy = root.getValue("outbounds").jsonArray.map { it.jsonObject }.first { it.getValue("tag").jsonPrimitive.content == "proxy" }
        val members = proxy.getValue("outbounds").jsonArray.map { it.jsonPrimitive.content }
        assertFalse(members.contains(group.tag))
    }
}
