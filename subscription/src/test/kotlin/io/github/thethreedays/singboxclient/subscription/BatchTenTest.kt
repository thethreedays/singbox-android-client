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

class BatchTenTest {
    private val uuid = "11111111-1111-4111-8111-111111111111"

    @Test
    fun fetchPolicyPlansDirectThenProxy() {
        assertEquals(listOf(FetchPolicy.DIRECT), FetchPolicy.attempts(FetchPolicy.DIRECT, true, true))
        assertEquals(emptyList<String>(), FetchPolicy.attempts(FetchPolicy.PROXY, false, false))
        assertEquals(listOf(FetchPolicy.PROXY), FetchPolicy.attempts(FetchPolicy.PROXY, true, false))
        assertEquals(listOf(FetchPolicy.DIRECT), FetchPolicy.attempts(FetchPolicy.AUTO, false, false))
        assertEquals(listOf(FetchPolicy.DIRECT, FetchPolicy.PROXY), FetchPolicy.attempts(FetchPolicy.AUTO, true, false))
        assertEquals(FetchPolicy.PROXY, FetchPolicy.resolve("proxy", FetchPolicy.AUTO))
        assertEquals(FetchPolicy.AUTO, FetchPolicy.resolve("", FetchPolicy.AUTO))
        assertEquals("Hangxian/0.1", FetchPolicy.userAgent(FetchPolicy.UA_DEFAULT))
        assertEquals("sing-box", FetchPolicy.userAgent(FetchPolicy.UA_SINGBOX))
        assertEquals("clash-meta", FetchPolicy.userAgent(FetchPolicy.UA_CLASH))
        assertTrue(FetchPolicy.wantsLocalProxy(FetchPolicy.AUTO))
        assertFalse(FetchPolicy.wantsLocalProxy(FetchPolicy.DIRECT))
        assertTrue(FetchPolicy.wantsLocalProxy(FetchPolicy.DIRECT, listOf("proxy")))
    }

    @Test
    fun latencyEndpointAcceptsHttpsOnly() {
        assertTrue(LatencyEndpoint.allowed(LatencyEndpoint.GOOGLE))
        assertTrue(LatencyEndpoint.allowed(LatencyEndpoint.CLOUDFLARE))
        assertTrue(LatencyEndpoint.allowed(LatencyEndpoint.APPLE))
        assertTrue(LatencyEndpoint.allowed("https://example.com/generate_204"))
        assertFalse(LatencyEndpoint.allowed("http://www.gstatic.com/generate_204"))
        assertFalse(LatencyEndpoint.allowed("https://localhost/generate_204"))
        assertFalse(LatencyEndpoint.allowed("udp://1.1.1.1"))
        assertEquals(LatencyEndpoint.GOOGLE, LatencyEndpoint.normalize("http://example.com"))
    }

    @Test
    fun dnsUpstreamRejectsPlaintext() {
        assertTrue(DnsUpstream.allowed(DnsUpstream.CLOUDFLARE))
        assertTrue(DnsUpstream.allowed(DnsUpstream.QUAD9))
        assertTrue(DnsUpstream.allowed(DnsUpstream.ALIDNS))
        assertTrue(DnsUpstream.allowed(DnsUpstream.DNSPOD))
        assertTrue(DnsUpstream.allowed("https://dns.example/dns-query"))
        assertTrue(DnsUpstream.allowed("tls://1.1.1.1"))
        assertTrue(DnsUpstream.allowed("tls://dns.quad9.net:853"))
        assertFalse(DnsUpstream.allowed("udp://1.1.1.1"))
        assertFalse(DnsUpstream.allowed("tcp://1.1.1.1"))
        assertFalse(DnsUpstream.allowed("http://dns.google/dns-query"))
        assertFalse(DnsUpstream.allowed("1.1.1.1"))
        assertFalse(DnsUpstream.allowed("8.8.8.8"))
        assertEquals("tls", DnsUpstream.parse("tls://9.9.9.9")!!.kind)
        assertEquals(853, DnsUpstream.parse("tls://9.9.9.9")!!.port)
    }

    @Test
    fun connectionMatchStripsPort() {
        assertEquals("www.example.test", ConnectionMatch.hostOf("www.example.test:443"))
        assertEquals("1.2.3.4", ConnectionMatch.hostOf("1.2.3.4:443"))
        assertEquals("2001:db8::1", ConnectionMatch.hostOf("[2001:db8::1]:443"))
        assertNull(ConnectionMatch.hostOf("localhost:443"))
        assertNull(ConnectionMatch.hostOf(""))
    }

    @Test
    fun generatorWritesChosenDnsAndProbeUrl() {
        val node = NodeFactory().create("n", Protocols.VLESS, "a.example", 443, uuid, tls = true)!!
        val custom = ConfigGenerator.generate(
            listOf(node),
            node.id,
            false,
            UserSettings(
                dnsRace = false,
                urlTestUrl = LatencyEndpoint.CLOUDFLARE,
                dnsUpstream = "tls://9.9.9.9",
                subscriptionFetchMode = FetchPolicy.DIRECT,
            ),
        )
        val root = Json.parseToJsonElement(custom).jsonObject
        val servers = root.getValue("dns").jsonObject.getValue("servers").jsonArray.map { it.jsonObject }
        val primary = servers.first { it.getValue("tag").jsonPrimitive.content == "doh-cloudflare" }
        assertEquals("tls", primary.getValue("type").jsonPrimitive.content)
        assertEquals("9.9.9.9", primary.getValue("server").jsonPrimitive.content)
        assertEquals("853", primary.getValue("server_port").jsonPrimitive.content)
        assertFalse(custom.contains("\"listen\":\"0.0.0.0\""))
        assertFalse(custom.contains("mixed-local"))
        val urltest = root.getValue("outbounds").jsonArray.map { it.jsonObject }
            .first { it.getValue("type").jsonPrimitive.content == "urltest" }
        assertEquals(LatencyEndpoint.CLOUDFLARE, urltest.getValue("url").jsonPrimitive.content)

        val auto = ConfigGenerator.generate(listOf(node), node.id, false, UserSettings())
        assertTrue(auto.contains("\"listen\":\"127.0.0.1\""))
        assertTrue(auto.contains("\"tag\":\"mixed-local\""))
        assertTrue(auto.contains(LatencyEndpoint.GOOGLE))
        assertTrue(auto.contains("\"server\":\"1.1.1.1\""))

        val ali = ConfigGenerator.generate(
            listOf(node),
            node.id,
            false,
            UserSettings(dnsRace = false, dnsUpstream = DnsUpstream.ALIDNS, subscriptionFetchMode = FetchPolicy.DIRECT),
        )
        assertTrue(ali.contains("\"server\":\"223.5.5.5\""))
        assertTrue(ali.contains("dns.alidns.com"))
    }
}
