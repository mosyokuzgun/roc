package com.roc.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class InsightsTest {
    private val m = 60_000L
    @Test fun drivingCountsFastMovesOnly() {
        val fast = Seg.Move(0, 10 * m, 10_000.0, listOf(Pt(0, 0.0, 0.0, 10f, 25f)))     // 60 km/sa, tepe 90
        val walk = Seg.Move(20 * m, 40 * m, 1_500.0, listOf(Pt(20 * m, 0.0, 0.0, 10f, 1.4f)))
        val d = Insights.driving(listOf(fast, walk))
        assertEquals(1, d.trips); assertEquals(10 * m, d.drivingMs); assertEquals(90, d.maxKmh); assertEquals(10_000.0, d.longestM, 0.1)
    }
    @Test fun tripsLinkNeighbourStays() {
        val a = Seg.Stay(Stop(41.0, 29.0, 0, 60 * m)); val mv = Seg.Move(60 * m, 90 * m, 8_000.0, emptyList())
        val b = Seg.Stay(Stop(41.1, 29.1, 90 * m, 200 * m))
        val t = Insights.trips(LocalDate.of(2026, 1, 5), listOf(a, mv, b)) { la, _ -> if (la < 41.05) "home" else "work" }
        assertEquals(1, t.size); assertEquals("home", t[0].fromId); assertEquals("work", t[0].toId); assertEquals(30 * m, t[0].end - t[0].start)
    }
}
