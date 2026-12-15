package io.github.thethreedays.singboxclient.subscription

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Base64

class SubscriptionParserTest {
    private val uuid = "11111111-1111-1111-1111-111111111111"

    @Test
    fun parsesShareLinksAndDedupes() {
        val vmessJson = """
            {"ps":"vmess-a","add":"a.example","port":"443","id":"$uuid","aid":"0","net":"ws","host":"a.example","path":"/ws","tls":"tls","sni":"a.example"}
        """.trim()
        val vmess = "vmess://" + Base64.getEncoder().encodeToString(vmessJson.toByteArray())
        val vless = "vless://$uuid@b.example:443?encryption=none&security=tls&sni=b.example&type=ws&path=%2Fvless#vless-b"
        val vlessAgain = "vless://$uuid@b.example:443?encryption=none&security=tls&sni=b.example&type=ws&path=%2Fvless#dup"
        val trojan = "trojan://example-password@c.example:443?security=tls&sni=c.example&allowInsecure=1#trojan-c"
        val ssUser = Base64.getEncoder().encodeToString("aes-256-gcm:example-password".toByteArray())
        val ss = "ss://$ssUser@d.example:8388#ss-d"
        val legacy = Base64.getEncoder().encodeToString("aes-256-gcm:example-password@e.example:8388".toByteArray())
        val hy2 = "hysteria2://example-password@f.example:443?sni=f.example#hy2-f"
        val tuic = "tuic://22222222-2222-2222-2222-222222222222:example-password@g.example:443?congestion_control=bbr&sni=g.example&alpn=h3#tuic-g"
        val ipv6 = "vless://$uuid@[2001:db8::1]:443?encryption=none&security=tls#v6"
        val text = listOf(vmess, vless, vlessAgain, trojan, ss, "ss://$legacy", hy2, tuic, ipv6).joinToString("\n")
        val wrapped = Base64.getEncoder().encodeToString(text.toByteArray())

        val parsed = SubscriptionTextParser.parse(wrapped)
        assertEquals(8, parsed.nodes.size)
        assertEquals(0, parsed.skipped)
        assertEquals("vless-b", parsed.nodes.first { it.server == "b.example" }.name)
        assertTrue(parsed.nodes.first { it.protocol == Protocols.TROJAN }.insecureRequested)
        assertEquals("2001:db8::1", parsed.nodes.first { it.name == "v6" }.server)
        assertTrue(parsed.nodes.all { it.toString().contains("example-password").not() })
        assertEquals(parsed.nodes.map { it.id }.distinct().size, parsed.nodes.size)
    }

    @Test
    fun parsesSingBoxJsonWithoutTakingItsRoute() {
        val text = """
            {
              "dns": {"servers": [{"type": "udp", "server": "8.8.8.8"}]},
              "route": {"final": "direct"},
              "outbounds": [
                {"type": "direct", "tag": "direct"},
                {"type": "vless", "tag": "node", "server": "B.Example", "server_port": 443, "uuid": "$uuid",
                 "tls": {"enabled": true, "server_name": "b.example", "insecure": true}}
              ]
            }
        """.trimIndent()
        val parsed = SubscriptionTextParser.parse(text)
        assertEquals(1, parsed.nodes.size)
        assertEquals("b.example", parsed.nodes[0].server)
        assertTrue(parsed.nodes[0].insecureRequested)
    }

    @Test
    fun parsesClashProxiesAndIgnoresRules() {
        val text = """
            mixed-port: 7890
            proxies:
              - name: "ss-a"
                type: ss
                server: a.example
                port: 8388
                cipher: aes-256-gcm
                password: "example-password"
              - {name: hy2-b, type: hysteria2, server: b.example, port: 443, password: example-password, sni: b.example}
              - name: skip-me
                type: wireguard
                server: c.example
                port: 51820
            proxy-groups:
              - name: AUTO
                type: url-test
                proxies:
                  - ss-a
            rules:
              - MATCH,AUTO
        """.trimIndent()
        val parsed = SubscriptionTextParser.parse(text)
        assertEquals(2, parsed.nodes.size)
        assertEquals(1, parsed.skipped)
        assertEquals(setOf(Protocols.SHADOWSOCKS, Protocols.HYSTERIA2), parsed.nodes.map { it.protocol }.toSet())
    }

    @Test
    fun mergeKeepsOtherSubscriptionsAndLatencyKeys() {
        val factory = NodeFactory()
        val first = factory.create("a", Protocols.VLESS, "a.example", 443, uuid, tls = true)!!
        val second = factory.create("b", Protocols.VLESS, "b.example", 443, uuid, tls = true)!!
        val third = factory.create("c", Protocols.VLESS, "c.example", 443, uuid, tls = true)!!
        val current = ProfileSnapshot(
            subscriptions = listOf(
                StoredSubscription("one", "one", nodeIds = listOf(first.id, second.id)),
                StoredSubscription("two", "two", nodeIds = listOf(first.id)),
            ),
            nodes = listOf(first, second),
            ewmaMs = mapOf(first.id to 20.0, second.id to 30.0),
            recommendedNodeId = second.id,
        )
        val (next, stats) = ProfileEditor.upsert(
            current,
            StoredSubscription("one", "one"),
            listOf(second, third),
            nowEpochMs = 10,
        )
        assertEquals(1, stats.added)
        assertEquals(0, stats.removed)
        assertEquals(1, stats.unchanged)
        assertEquals(setOf(first.id, second.id, third.id), next.nodes.map { it.id }.toSet())
        assertEquals(20.0, next.ewmaMs[first.id])
        assertFalse(next.ewmaMs.containsKey("missing"))
        assertEquals(second.id, next.recommendedNodeId)
    }

    @Test
    fun subscriptionUrlRejectsCleartextAndHidesToken() {
        assertThrows(SubscriptionParseException::class.java) {
            SubscriptionUrl.check("http://example.com/sub?token=secret")
        }
        assertEquals("example.com", SubscriptionUrl.displayHost("https://user:secret@example.com/path?token=secret"))
        assertEquals(
            listOf("If-None-Match" to "abc", "If-Modified-Since" to "yesterday"),
            ConditionalRequest.headers("abc", "yesterday"),
        )
        assertTrue(ConditionalRequest.isNotModified(304))
    }

    @Test
    fun generatedConfigKeepsSecurityDefaults() {
        val node = NodeFactory().create(
            name = "trojan",
            protocol = Protocols.TROJAN,
            server = "c.example",
            port = 443,
            secret = "example-password",
            sni = "c.example",
            tls = true,
            insecureRequested = true,
        )!!
        val json = ConfigGenerator.generate(
            nodes = listOf(node),
            selectedNodeId = node.id,
            autoSelect = false,
            settings = UserSettings(fakeIp = false, dnsRace = true),
            ruleSets = listOf(BinaryRuleSet("geo", "https://example.com/geosite-cn.srs")),
        )
        val root = Json.parseToJsonElement(json).jsonObject
        val inbound = root.getValue("inbounds").jsonArray[0].jsonObject
        val addresses = inbound.getValue("address").jsonArray.joinToString { it.jsonPrimitive.content }
        assertTrue(addresses.contains("fdfe:dcba:9876::1/126"))
        assertEquals("hijack", inbound.getValue("dns_mode").jsonPrimitive.content)
        assertEquals("true", inbound.getValue("strict_route").jsonPrimitive.content)
        val dnsServers = root.getValue("dns").jsonObject.getValue("servers").jsonArray
        assertTrue(dnsServers.all { it.jsonObject.getValue("type").jsonPrimitive.content == "https" })
        assertFalse(json.contains("\"type\":\"fakeip\""))
        assertFalse(json.contains("geosite\""))
        val tls = root.getValue("outbounds").jsonArray
            .first { it.jsonObject.getValue("type").jsonPrimitive.content == "trojan" }
            .jsonObject.getValue("tls").jsonObject
        assertFalse(tls.getValue("insecure").jsonPrimitive.boolean)
        val ruleSet = root.getValue("route").jsonObject.getValue("rule_set").jsonArray[0].jsonObject
        assertEquals("binary", ruleSet.getValue("format").jsonPrimitive.content)
        assertEquals("proxy", root.getValue("route").jsonObject.getValue("final").jsonPrimitive.content)
        assertEquals("false", root.getValue("route").jsonObject.getValue("override_android_vpn").jsonPrimitive.content)
        assertTrue(json.contains("\"tolerance\":50"))
        assertThrows(IllegalArgumentException::class.java) {
            BinaryRuleSet("geo", "https://example.com/geosite.json")
        }
        val direct = ConfigGenerator.generate(
            nodes = listOf(node),
            selectedNodeId = node.id,
            autoSelect = false,
            settings = UserSettings(),
            ruleSets = listOf(
                BinaryRuleSet(
                    tag = "geo",
                    httpsUrl = "https://example.com/geosite-cn.srs",
                    outbound = "direct",
                    localPath = "/data/user/0/hangxian/rules/geo.srs",
                ),
            ),
        )
        val directRoot = Json.parseToJsonElement(direct).jsonObject
        val directRule = directRoot.getValue("route").jsonObject.getValue("rules").jsonArray
            .map { it.jsonObject }
            .first { it["rule_set"] != null }
        assertEquals("direct", directRule.getValue("outbound").jsonPrimitive.content)
        assertEquals("proxy", directRoot.getValue("route").jsonObject.getValue("final").jsonPrimitive.content)
        val localSet = directRoot.getValue("route").jsonObject.getValue("rule_set").jsonArray[0].jsonObject
        assertEquals("local", localSet.getValue("type").jsonPrimitive.content)
        assertTrue(
            directRoot.getValue("outbounds").jsonArray.any {
                it.jsonObject.getValue("type").jsonPrimitive.content == "direct"
            },
        )
    }

    @Test
    fun fakeIpIsOptIn() {
        val node = NodeFactory().create("a", Protocols.VLESS, "a.example", 443, uuid, tls = true)!!
        val json = ConfigGenerator.generate(
            nodes = listOf(node),
            selectedNodeId = null,
            autoSelect = true,
            settings = UserSettings(fakeIp = true, dnsRace = true),
        )
        assertTrue(json.contains("\"type\":\"fakeip\""))
        assertTrue(json.contains("\"store_fakeip\":false").not() || !json.contains("cache_file"))
    }

    @Test
    fun configCacheBuildsOnce() {
        val cache = ConfigCache()
        var builds = 0
        val first = cache.getOrBuild("k") { builds += 1; "json" }
        val second = cache.getOrBuild("k") { builds += 1; "other" }
        assertEquals("json", first)
        assertEquals(first, second)
        assertEquals(1, builds)
    }

    @Test
    fun readLimitedRejectsOversizedBody() {
        val input = ByteArrayInputStream(ByteArray(32) { 1 })
        assertThrows(SubscriptionTooLargeException::class.java) {
            readLimited(input, maxBytes = 16)
        }
    }
}
