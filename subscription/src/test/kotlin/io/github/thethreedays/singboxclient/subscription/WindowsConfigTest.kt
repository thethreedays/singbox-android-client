package io.github.thethreedays.singboxclient.subscription

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowsConfigTest {
    private val uuid = "11111111-1111-4111-8111-111111111111"

    private fun node() = NodeFactory().create("东京", Protocols.VLESS, "a.example", 443, uuid, tls = true)!!

    @Test
    fun windowsTunKeepsLeakDefaultsAndNamesTheAdapter() {
        val item = node()
        val json = ConfigGenerator.generate(
            nodes = listOf(item),
            selectedNodeId = item.id,
            autoSelect = false,
            settings = UserSettings(),
            platform = ConfigPlatform.WINDOWS,
        )
        val root = Json.parseToJsonElement(json).jsonObject
        val inbound = root.getValue("inbounds").jsonArray[0].jsonObject
        assertEquals("tun", inbound.getValue("type").jsonPrimitive.content)
        assertEquals("Hangxian", inbound.getValue("interface_name").jsonPrimitive.content)
        assertEquals("true", inbound.getValue("auto_route").jsonPrimitive.content)
        assertEquals("true", inbound.getValue("strict_route").jsonPrimitive.content)
        assertEquals("hijack", inbound.getValue("dns_mode").jsonPrimitive.content)
        val addresses = inbound.getValue("address").jsonArray.joinToString { it.jsonPrimitive.content }
        assertTrue(addresses.contains("fdfe:dcba:9876::1/126"))
        assertEquals("proxy", root.getValue("route").jsonObject.getValue("final").jsonPrimitive.content)
        assertEquals("true", root.getValue("route").jsonObject.getValue("auto_detect_interface").jsonPrimitive.content)
        val android = ConfigGenerator.generate(listOf(item), item.id, false, UserSettings())
        assertFalse(android.contains("interface_name"))
        val androidKey = ConfigGenerator.cacheKey(listOf(item), item.id, false, UserSettings())
        val windowsKey = ConfigGenerator.cacheKey(
            listOf(item), item.id, false, UserSettings(), platform = ConfigPlatform.WINDOWS,
        )
        assertTrue(androidKey != windowsKey)
    }

    @Test
    fun clashApiStaysOnLoopbackAndSystemProxyDropsTun() {
        val item = node()
        val base = ConfigGenerator.generate(
            listOf(item), item.id, false, UserSettings(), platform = ConfigPlatform.WINDOWS,
        )
        val withApi = WindowsConfig.injectClashApi(base, "0123456789abcdef")
        assertTrue(withApi.contains("127.0.0.1:19090"))
        assertTrue(withApi.contains("0123456789abcdef"))
        val proxied = WindowsConfig.asSystemProxy(withApi)
        val root = Json.parseToJsonElement(proxied).jsonObject
        val types = root.getValue("inbounds").jsonArray.map { it.jsonObject.getValue("type").jsonPrimitive.content }
        assertTrue(types.contains("mixed"))
        assertFalse(types.contains("tun"))
        val mixed = root.getValue("inbounds").jsonArray.first().jsonObject
        assertEquals("127.0.0.1", mixed.getValue("listen").jsonPrimitive.content)
    }
}
