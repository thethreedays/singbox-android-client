package io.github.thethreedays.singboxclient.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchTenTest {
    @Test
    fun speedWindowKeepsLatestPoints() {
        var window = emptyList<TrafficChart.SpeedPoint>()
        repeat(35) { index ->
            window = TrafficChart.push(window, index.toLong(), index * 2L)
        }
        assertEquals(TrafficChart.WINDOW, window.size)
        assertEquals(5L, window.first().up)
        assertEquals(34L, window.last().up)
        assertEquals(68L, TrafficChart.peak(window))
    }

    @Test
    fun weekBarsFillMissingDays() {
        val today = 20_000L
        val days = listOf(
            today to mapOf("n1" to TrafficLedger.Counter(10, 20)),
            today - 2 to mapOf("n1" to TrafficLedger.Counter(1, 2)),
        )
        val bars = TrafficChart.week(days, today)
        assertEquals(7, bars.size)
        assertEquals(today - 6, bars.first().day)
        assertEquals(0L, bars.first().total)
        assertEquals(3L, bars[4].total)
        assertEquals(30L, bars.last().total)
        assertEquals(1f, TrafficChart.barFraction(30, 30))
        assertEquals(0f, TrafficChart.barFraction(0, 30))
        assertTrue(TrafficChart.barFraction(15, 30) in 0.49f..0.51f)
    }
}
