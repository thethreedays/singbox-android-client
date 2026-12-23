package io.github.thethreedays.singboxclient.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchNineTest {
    @Test
    fun latencyTiersSplitAt150And400() {
        assertEquals(LatencyTier.Good, LatencyScale.tier(149.0, false))
        assertEquals(LatencyTier.Fair, LatencyScale.tier(150.0, false))
        assertEquals(LatencyTier.Fair, LatencyScale.tier(400.0, false))
        assertEquals(LatencyTier.Bad, LatencyScale.tier(401.0, false))
        assertEquals(LatencyTier.Bad, LatencyScale.tier(null, true))
        assertEquals(LatencyTier.Unknown, LatencyScale.tier(null, false))
    }

    @Test
    fun catalogPinsSortsLatencyAndHidesTimeouts() {
        val items = listOf(
            CatalogItem("slow", "美国 慢", "a.example:443", 420.0, false),
            CatalogItem("fast", "日本 快", "b.example.jp:443", 40.0, false, pinned = true),
            CatalogItem("dead", "香港 挂", "c.example:443", null, false, timedOut = true),
            CatalogItem("mid", "新加坡", "d.example.sg:443", 200.0, false),
        )
        val sorted = NodeCatalog.arrange(items, "", NodeCatalog.SORT_LATENCY)
        assertEquals(listOf("fast", "mid", "slow", "dead"), sorted.map { it.id })
        val hidden = NodeCatalog.arrange(items, "", NodeCatalog.SORT_LATENCY, hideTimedOut = true)
        assertEquals(listOf("fast", "mid", "slow"), hidden.map { it.id })
        val sections = NodeCatalog.sections(sorted, NodeCatalog.GROUP_REGION)
        assertEquals("置顶", sections.first().first)
        assertEquals(listOf("fast"), sections.first().second.map { it.id })
        assertTrue(sections.any { it.first == "US" })
    }

    @Test
    fun connectionRowsKeepRuleAndAcceptOldRows() {
        val row = ConnectionRows.encode(LiveConnection("1", "n-abc", "tcp", "example.test:443", 3, 4, "geosite-cn"))
        val decoded = ConnectionRows.decode(row)!!
        assertEquals("geosite-cn", decoded.rule)
        val old = ConnectionRows.decode("1\u001fn-abc\u001ftcp\u001f3\u001f4\u001fexample.test:443")!!
        assertEquals("", old.rule)
        assertEquals("example.test:443", old.destination)
        assertNull(ConnectionRows.decode("too-short"))
    }

    @Test
    fun traceLocIsCountryCode() {
        val body = "ip=198.51.100.9\nloc=JP\n"
        assertEquals("198.51.100.9", LeakCheck.parseTraceIp(body))
        assertEquals("JP", LeakCheck.parseTraceLoc(body))
        assertNull(LeakCheck.parseTraceLoc("loc=not a code"))
    }
}
