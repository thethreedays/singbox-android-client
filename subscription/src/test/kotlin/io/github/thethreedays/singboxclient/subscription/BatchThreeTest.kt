package io.github.thethreedays.singboxclient.subscription

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyAndChainTest {
    @Test
    fun groupsAndChainAreWrittenTheWaySingBoxAccepts() {
        val entry = node("entry")
        val exit = node("exit")
        val spare = node("spare")
        val urltest = PolicyGroup("abcdef01", "自动", PolicyGroup.URLTEST, listOf(entry.id, exit.id))
        val fallback = PolicyGroup(
            "abcdef02",
            "备用",
            PolicyGroup.FALLBACK,
            listOf(exit.id, spare.id),
            activeNodeId = spare.id,
        )
        val balance = PolicyGroup("abcdef03", "均衡", PolicyGroup.LOAD_BALANCE, listOf(entry.id, exit.id))
        val json = ConfigGenerator.generate(
            nodes = listOf(entry, exit, spare),
            selectedNodeId = entry.id,
            autoSelect = false,
            settings = UserSettings(postQuantum = true, ech = false),
            groups = listOf(urltest, fallback, balance),
            chain = listOf(entry.id, exit.id),
        )
        val root = Json.parseToJsonElement(json).jsonObject
        val outbounds = root.getValue("outbounds").jsonArray.map { it.jsonObject }
        val byTag = outbounds.associateBy { it.getValue("tag").jsonPrimitive.content }
        assertEquals("urltest", byTag.getValue(urltest.tag).getValue("type").jsonPrimitive.content)
        assertEquals("selector", byTag.getValue(fallback.tag).getValue("type").jsonPrimitive.content)
        assertEquals(spare.tag, byTag.getValue(fallback.tag).getValue("default").jsonPrimitive.content)
        assertFalse(json.contains("\"type\":\"loadbalance\""))
        assertFalse(byTag.containsKey(balance.tag))
        assertEquals(entry.tag, byTag.getValue(exit.tag).getValue("detour").jsonPrimitive.content)
        assertFalse(byTag.getValue(entry.tag).containsKey("detour"))
        assertEquals(exit.tag, byTag.getValue("proxy").getValue("default").jsonPrimitive.content)
        val curves = byTag.getValue(entry.tag).getValue("tls").jsonObject.getValue("curve_preferences").jsonArray
            .joinToString { it.jsonPrimitive.content }
        assertTrue(curves.contains("X25519MLKEM768"))
    }
}

class ManualNodeTest {
    @Test
    fun acceptsVlessRealityAndRejectsBadFields() {
        val uuid = "11111111-1111-4111-8111-111111111111"
        val key = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
        val ok = ManualNode.build(
            NodeDraft(
                name = "reality",
                protocol = Protocols.VLESS,
                server = "a.example",
                port = "443",
                secret = uuid,
                reality = true,
                realityPublicKey = key,
                realityShortId = "abcd",
                sni = "www.example.com",
            ),
        )
        assertEquals(Protocols.VLESS, ok.protocol)
        assertEquals(key, ok.realityPublicKey)
        assertTrue(ManualNode.problems(NodeDraft(protocol = Protocols.VLESS, server = "a.example", port = "0", secret = uuid)).isNotEmpty())
        assertTrue(
            ManualNode.problems(
                NodeDraft(protocol = Protocols.VLESS, server = "a.example", port = "443", secret = uuid, reality = true),
            ).any { it.contains("Reality") },
        )
        assertTrue(
            ManualNode.problems(
                NodeDraft(protocol = Protocols.WIREGUARD, server = "a.example", port = "51820", secret = "not-a-key", peerPublicKey = key, localAddress = "10.0.0.2"),
            ).isNotEmpty(),
        )
        val wg = ManualNode.build(
            NodeDraft(
                protocol = Protocols.WIREGUARD,
                server = "wg.example",
                port = "51820",
                secret = key,
                peerPublicKey = key,
                localAddress = "10.0.0.2/32",
            ),
        )
        assertEquals(Protocols.WIREGUARD, wg.protocol)
    }
}

class QrParseTest {
    @Test
    fun encodesAndDecodesAShareLink() {
        val uuid = "11111111-1111-4111-8111-111111111111"
        val node = NodeFactory().create("节点", Protocols.VLESS, "a.example", 443, uuid, sni = "a.example", tls = true)!!
        val link = ShareLinkEncoder.encode(node)!!
        val (size, pixels) = QrCodec.toArgb(QrCodec.encode(link))
        val decoded = QrCodec.decodeArgb(size, size, pixels)
        assertEquals(link, decoded)
        val parsed = ShareLinkParser.parse(decoded!!, NodeFactory())
        assertEquals(node.id, parsed?.id)
        assertEquals("a.example", parsed?.server)
    }
}

private fun node(name: String): ProxyNode {
    val uuid = "11111111-1111-4111-8111-${name.hashCode().toUInt().toString().padStart(12, '0').take(12)}"
    return NodeFactory().create(name, Protocols.VLESS, "$name.example", 443, uuid, tls = true, sni = "$name.example")!!
}
