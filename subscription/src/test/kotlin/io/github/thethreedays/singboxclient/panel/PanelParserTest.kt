package io.github.thethreedays.singboxclient.panel

import io.github.thethreedays.singboxclient.subscription.RefreshPolicy
import io.github.thethreedays.singboxclient.subscription.RuleSetPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelParserTest {
    @Test
    fun parsesXboardLoginAndSubscribe() {
        val login = V2BoardPanel.parseLogin(
            """
            {"data":{"token":"sub-token","is_admin":0,"auth_data":"Bearer panel-token"}}
            """.trimIndent(),
        )
        assertEquals("Bearer panel-token", login.authData)
        assertEquals("Bearer panel-token", V2BoardPanel.authorizationHeader(login.authData))

        val account = V2BoardPanel.parseAccount(
            """
            {
              "data": {
                "email": "user@example.com",
                "u": 10,
                "d": 20,
                "transfer_enable": 100,
                "expired_at": 1893456000,
                "plan": {"id": 1, "name": "月付"},
                "subscribe_url": "https://panel.example/s/secret-token"
              }
            }
            """.trimIndent(),
        )
        assertEquals("user@example.com", account.email)
        assertEquals("月付", account.planName)
        assertEquals(10, account.uploadBytes)
        assertEquals(20, account.downloadBytes)
        assertEquals(100, account.totalBytes)
        assertEquals(1893456000L, account.expireAtEpochSec)
        assertTrue(account.subscribeUrl.startsWith("https://"))
    }

    @Test
    fun parsesClassicJwtAndRejectsCleartextSubscribe() {
        val login = V2BoardPanel.parseLogin("""{"data":{"auth_data":"header.payload.sig"}}""")
        assertEquals("header.payload.sig", V2BoardPanel.authorizationHeader(login.authData))
        try {
            V2BoardPanel.parseAccount(
                """{"data":{"u":0,"d":0,"transfer_enable":1,"subscribe_url":"http://panel.example/s/t"}}""",
            )
            throw AssertionError("明文订阅地址应该被拒绝")
        } catch (error: PanelParseException) {
            assertTrue(error.message!!.contains("HTTPS"))
        }
    }

    @Test
    fun presetsAreSuggestionsOnly() {
        assertTrue(RuleSetPresets.all.all { it.httpsUrl.startsWith("https://") && it.httpsUrl.endsWith(".srs") })
        assertTrue(RuleSetPresets.all.any { it.outbound == "direct" })
        assertTrue(RuleSetPresets.all.any { it.outbound == "block" })
        assertFalse(RefreshPolicy.subscriptionsDue(0))
        assertTrue(RefreshPolicy.subscriptionsDue(24))
        assertEquals("old", RefreshPolicy.keepOnFailure("old", Result.failure(IllegalStateException("down"))))
        assertEquals("new", RefreshPolicy.keepOnFailure("old", Result.success("new")))
        assertTrue(RefreshPolicy.ruleSetDue(0, 24, 1))
        assertFalse(RefreshPolicy.ruleSetDue(1_000, 24, 1_000 + 60_000))
    }
}
