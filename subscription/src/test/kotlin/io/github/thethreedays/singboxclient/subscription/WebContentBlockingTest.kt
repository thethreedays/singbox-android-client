package io.github.thethreedays.singboxclient.subscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebContentBlockingTest {
    @Test
    fun disablingKeepsCustomRuleSets() {
        val custom = StoredRuleSet("custom", "user-ads", "mine", "https://example.com/custom.srs", "block", fileName = "custom.srs")
        val managed = RuleSetPresets.webBlock.map {
            StoredRuleSet(it.tag, it.tag, it.title, it.httpsUrl, "block", fileName = "${it.tag}.srs")
        }
        val kept = (managed + custom).filter { it.id !in WebContentBlocking.managed(managed + custom).map { rule -> rule.id } }
        assertEquals(listOf("custom"), kept.map { it.id })
        assertTrue(WebContentBlocking.enabled(managed))
        assertFalse(WebContentBlocking.enabled(managed.dropLast(1)))
    }

    @Test
    fun oldProfileBookDefaultsNotificationsOn() {
        val decoded = ProfileCodec.decode("""{"activeId":"default","profiles":[{"id":"default","name":"默认","snapshot":{}}]}""")
        assertTrue(decoded.notificationsEnabled)
        assertEquals("system", decoded.language)
    }
}
