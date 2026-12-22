package io.github.thethreedays.singboxclient.subscription

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class AuditFixParserTest {
    private val uuid = "11111111-1111-1111-1111-111111111111"

    @Test
    fun grpcShareLinkKeepsServiceName() {
        val camel = "vless://$uuid@a.example:443?encryption=none&security=tls&type=grpc&serviceName=GunService#grpc-a"
        val dashed = "trojan://example-password@b.example:443?security=tls&type=grpc&service-name=TrojanGun#grpc-b"
        val parsed = SubscriptionTextParser.parse("$camel\n$dashed")
        assertEquals(2, parsed.nodes.size)
        assertEquals("GunService", parsed.nodes[0].path)
        assertEquals("TrojanGun", parsed.nodes[1].path)
        val json = ConfigGenerator.generate(parsed.nodes, parsed.nodes[0].id, false, UserSettings())
        assertTrue(json.contains("\"service_name\":\"GunService\""))
        assertTrue(json.contains("\"service_name\":\"TrojanGun\""))
    }

    @Test
    fun httpUpgradeWritesPathAndHost() {
        val link = "vless://$uuid@c.example:443?encryption=none&security=tls&type=httpupgrade&path=%2Fup&host=cdn.example#up"
        val node = SubscriptionTextParser.parse(link).nodes.single()
        assertEquals("httpupgrade", node.network)
        assertEquals("/up", node.path)
        assertEquals("cdn.example", node.host)
        val outbound = outbound(ConfigGenerator.generate(listOf(node), node.id, false, UserSettings()), node.tag)
        val transport = outbound["transport"]!!.jsonObject
        assertEquals("httpupgrade", transport["type"]!!.jsonPrimitive.content)
        assertEquals("/up", transport["path"]!!.jsonPrimitive.content)
        assertEquals("cdn.example", transport["host"]!!.jsonPrimitive.content)
    }

    @Test
    fun singBoxJsonReadsReality() {
        val text = """
            {"outbounds":[
              {"type":"vless","tag":"r","server":"r.example","server_port":443,"uuid":"$uuid",
               "tls":{"enabled":true,"server_name":"r.example","reality":{"enabled":true,"public_key":"pub-key","short_id":"abcd"}}}
            ]}
        """.trimIndent()
        val node = SubscriptionTextParser.parse(text).nodes.single()
        assertEquals("pub-key", node.realityPublicKey)
        assertEquals("abcd", node.realityShortId)
        val generated = ConfigGenerator.generate(listOf(node), node.id, false, UserSettings())
        assertTrue(generated.contains("\"public_key\":\"pub-key\""))
        assertTrue(generated.contains("\"short_id\":\"abcd\""))
    }

    @Test
    fun clashYamlReadsRealityAndGrpcServiceName() {
        val text = """
            proxies:
              - name: reality-a
                type: vless
                server: r.example
                port: 443
                uuid: $uuid
                tls: true
                servername: r.example
                network: grpc
                grpc-opts:
                  grpc-service-name: ClashGun
                reality-opts:
                  public-key: clash-pub
                  short-id: "12ab"
        """.trimIndent()
        val node = SubscriptionTextParser.parse(text).nodes.single()
        assertEquals("clash-pub", node.realityPublicKey)
        assertEquals("12ab", node.realityShortId)
        assertEquals("ClashGun", node.path)
        assertEquals("grpc", node.network)
    }

    @Test
    fun singBoxJsonRejectsXhttpWithReason() {
        val text = """
            {"outbounds":[
              {"type":"vless","tag":"x","server":"x.example","server_port":443,"uuid":"$uuid",
               "transport":{"type":"xhttp","path":"/x"}}
            ]}
        """.trimIndent()
        val parsed = SubscriptionTextParser.parse(text)
        assertTrue(parsed.nodes.isEmpty())
        assertEquals(listOf(Transports.XHTTP_REASON), parsed.skipReasons)
    }

    @Test
    fun xhttpIsRejectedWithReason() {
        val link = "vless://$uuid@x.example:443?encryption=none&security=tls&type=xhttp&path=%2Fx#x"
        val parsed = SubscriptionTextParser.parse(link)
        assertTrue(parsed.nodes.isEmpty())
        assertEquals(1, parsed.skipped)
        assertEquals(listOf(Transports.XHTTP_REASON), parsed.skipReasons)
        val clash = """
            proxies:
              - name: x
                type: vless
                server: x.example
                port: 443
                uuid: $uuid
                network: xhttp
        """.trimIndent()
        val clashParsed = SubscriptionTextParser.parse(clash)
        assertTrue(clashParsed.nodes.isEmpty())
        assertEquals(listOf(Transports.XHTTP_REASON), clashParsed.skipReasons)
    }

    @Test
    fun vmessAidBecomesAlterId() {
        val vmessJson = """
            {"ps":"vmess-aid","add":"a.example","port":"443","id":"$uuid","aid":"32","net":"tcp","tls":""}
        """.trim()
        val link = "vmess://" + Base64.getEncoder().encodeToString(vmessJson.toByteArray())
        val node = SubscriptionTextParser.parse(link).nodes.single()
        assertEquals(32, node.alterId)
        val outbound = outbound(ConfigGenerator.generate(listOf(node), node.id, false, UserSettings()), node.tag)
        assertEquals("32", outbound["alter_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun zeroAidKeepsAlterIdZero() {
        val node = NodeFactory().create("v", Protocols.VMESS, "a.example", 443, uuid)!!
        assertEquals(0, node.alterId)
        val outbound = outbound(ConfigGenerator.generate(listOf(node), node.id, false, UserSettings()), node.tag)
        assertEquals("0", outbound["alter_id"]!!.jsonPrimitive.content)
        assertFalse(node.id.isBlank())
    }

    private fun outbound(config: String, tag: String) =
        Json.parseToJsonElement(config).jsonObject["outbounds"]!!.jsonArray
            .map { it.jsonObject }
            .first { it["tag"]!!.jsonPrimitive.content == tag }
}
