package io.github.thethreedays.singboxclient.subscription

import io.github.thethreedays.singboxclient.panel.V2BoardPanel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsabilityConfigTest {
    @Test
    fun customRuleAndHostAreWritten() {
        val node = NodeFactory().create("n", Protocols.VLESS, "a.example", 443, "11111111-1111-4111-8111-111111111111", tls = true)!!
        val json = ConfigGenerator.generate(
            nodes = listOf(node),
            selectedNodeId = node.id,
            autoSelect = false,
            settings = UserSettings(),
            customRules = listOf(CustomRule("ads.example", "block"), CustomRule("1.2.3.4", "direct")),
            hosts = listOf(HostOverride("lan.example", "10.0.0.8")),
        )
        assertTrue(json.contains("\"domain\":\"ads.example\""))
        assertTrue(json.contains("\"outbound\":\"block\""))
        assertTrue(json.contains("\"ip_cidr\":\"1.2.3.4\""))
        assertTrue(json.contains("\"type\":\"direct\""))
        assertTrue(json.contains("lan.example. IN A 10.0.0.8"))
        val off = ConfigGenerator.generate(listOf(node), node.id, false, UserSettings(), rawConfig = "{\"insecure\":true}", useRawConfig = false)
        assertFalse(off.contains("\"insecure\":true"))
    }

    @Test
    fun rawConfigRejectsInsecureAndMissingOutbounds() {
        assertNull(RawConfig.accept("[]"))
        assertNull(RawConfig.accept("""{"outbounds":[{"type":"direct","tls":{"insecure":true}}]}"""))
        val ok = """{"outbounds":[{"type":"direct"}]}"""
        assertEquals(ok, RawConfig.accept(ok))
        val node = NodeFactory().create("n", Protocols.VLESS, "a.example", 443, "11111111-1111-4111-8111-111111111111")!!
        val used = ConfigGenerator.generate(listOf(node), node.id, false, UserSettings(), rawConfig = ok, useRawConfig = true)
        assertEquals(ok, used)
    }

    @Test
    fun panelNoticesAreOptional() {
        val body = """
            {"data":{"email":"a@b.c","u":1,"d":2,"transfer_enable":3,"expired_at":1,"subscribe_url":"https://example.com/s",
            "announcements":[{"title":"维护","content":"今晚"}],"tickets":[{"subject":"工单","body":"已回复"}]}}
        """.trim()
        val account = V2BoardPanel.parseAccount(body)
        assertEquals(2, account.notices.size)
        assertEquals("维护", account.notices[0].title)
        val plain = """{"data":{"email":"a@b.c","subscribe_url":"https://example.com/s"}}"""
        assertTrue(V2BoardPanel.parseAccount(plain).notices.isEmpty())
    }
}
