package io.github.thethreedays.singboxclient.subscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchNineTest {
    private val uuid = "11111111-1111-4111-8111-111111111111"

    @Test
    fun userinfoHeaderParsesUsageAndExpiry() {
        val usage = SubscriptionUserinfo.parse("upload=10; download=20; total=100; expire=2000000000")!!
        assertEquals(30, usage.usedBytes)
        assertEquals(100, usage.totalBytes)
        assertEquals(2000000000L, usage.expireEpochSec)
        assertEquals(1L, SubscriptionUserinfo.remainingDays(86_400 * 2, 86_400))
        assertNull(SubscriptionUserinfo.parse(" "))
        assertNull(SubscriptionUserinfo.parse("upload=abc"))
    }

    @Test
    fun dedupeKeepsFirstAndRewritesReferences() {
        val first = NodeFactory().create("东京", Protocols.VLESS, "a.example", 443, uuid, tls = true)!!
        val again = first.copy(id = "ffffffffffffffff", name = "东京副本")
        val other = NodeFactory().create("香港", Protocols.VLESS, "b.example", 443, uuid, tls = true)!!
        val snapshot = ProfileSnapshot(
            nodes = listOf(first, again, other),
            selectedNodeId = again.id,
            favoriteIds = listOf(again.id),
            pinnedNodeIds = listOf(again.id),
            subscriptions = listOf(StoredSubscription("s", "sub", nodeIds = listOf(first.id, again.id, other.id))),
            groups = listOf(PolicyGroup("a11ce001", "自动最快", PolicyGroup.URLTEST, listOf(again.id, other.id))),
        )
        val (next, removed) = NodeDedup.apply(snapshot)
        assertEquals(1, removed)
        assertEquals(listOf(first.id, other.id), next.nodes.map { it.id })
        assertEquals(first.id, next.selectedNodeId)
        assertEquals(listOf(first.id), next.pinnedNodeIds)
        assertEquals(listOf(first.id, other.id), next.subscriptions.single().nodeIds)
    }

    @Test
    fun strategyTemplatesUseStableIds() {
        val urltest = StrategyTemplates.urltest(listOf("aa"))
        val fallback = StrategyTemplates.fallback(listOf("aa"))
        assertEquals(StrategyTemplates.URLTEST_ID, urltest.id)
        assertEquals(PolicyGroup.URLTEST, urltest.kind)
        assertEquals(PolicyGroup.FALLBACK, fallback.kind)
    }

    @Test
    fun globalModeAndLanInboundFollowSettings() {
        val node = NodeFactory().create("n", Protocols.VLESS, "a.example", 443, uuid, tls = true)!!
        val block = CustomRule("ads.example", "block")
        val direct = CustomRule("lan.example", "direct")
        val ruled = ConfigGenerator.generate(listOf(node), node.id, false, UserSettings(), customRules = listOf(block, direct))
        assertTrue(ruled.contains("\"domain\":\"ads.example\""))
        assertTrue(ruled.contains("\"domain\":\"lan.example\""))
        assertFalse(ruled.contains("\"listen\":\"0.0.0.0\""))
        val global = ConfigGenerator.generate(
            listOf(node),
            node.id,
            false,
            UserSettings(globalMode = true),
            customRules = listOf(block, direct),
        )
        assertTrue(global.contains("\"domain\":\"ads.example\""))
        assertFalse(global.contains("\"domain\":\"lan.example\""))
        assertTrue(global.contains("\"final\":\"proxy\""))
        val shared = ConfigGenerator.generate(listOf(node), node.id, false, UserSettings(shareLan = true, shareLanPort = 10808))
        assertTrue(shared.contains("\"type\":\"mixed\""))
        assertTrue(shared.contains("\"listen\":\"0.0.0.0\""))
        assertTrue(shared.contains("\"listen_port\":10808"))
        val group = StrategyTemplates.urltest(listOf(node.id))
        val activated = ConfigGenerator.generate(
            listOf(node),
            node.id,
            false,
            UserSettings(),
            groups = listOf(group),
            activeGroupId = group.id,
        )
        assertTrue(activated.contains("\"default\":\"${group.tag}\""))
        val keyOff = ConfigGenerator.cacheKey(listOf(node), node.id, false, UserSettings())
        val keyOn = ConfigGenerator.cacheKey(listOf(node), node.id, false, UserSettings(shareLan = true))
        assertTrue(keyOff != keyOn)
    }

    @Test
    fun profileRoundTripKeepsPinsAndUsage() {
        val book = ProfileBook(
            profiles = listOf(
                StoredProfile(
                    snapshot = ProfileSnapshot(
                        pinnedNodeIds = listOf("abc"),
                        activeGroupId = StrategyTemplates.URLTEST_ID,
                        settings = UserSettings(globalMode = true, shareLan = false),
                        subscriptions = listOf(
                            StoredSubscription("s", "sub", uploadBytes = 4, downloadBytes = 6, totalBytes = 20, expireEpochSec = 99),
                        ),
                    ),
                ),
            ),
        )
        val decoded = ProfileCodec.decode(ProfileCodec.encode(book))
        assertEquals(listOf("abc"), decoded.active.pinnedNodeIds)
        assertEquals(StrategyTemplates.URLTEST_ID, decoded.active.activeGroupId)
        assertTrue(decoded.active.settings.globalMode)
        assertFalse(decoded.active.settings.shareLan)
        assertEquals(20, decoded.active.subscriptions.single().totalBytes)
    }
}
