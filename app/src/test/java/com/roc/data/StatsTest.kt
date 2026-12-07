package com.roc.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsTest {
    private val t0 = 1_700_000_000_000L
    private fun p(sec: Long, lat: Double, lon: Double, acc: Float = 8f) = Pt(t0 + sec * 1000, lat, lon, acc)

    @Test fun haversineKnownDistance() {
        // Taksim -> Kadıköy iskelesi ≈ 6 km (kuş uçuşu)
        val d = Geo.dist(41.0370, 28.9850, 40.9910, 29.0230)
        assertTrue("d=$d", d in 5800.0..6200.0)
    }

    @Test fun straightWalkIsCounted() {
        // Kuzeye 1 km, her 15 sn'de ~20.8 m (5 km/sa)
        val pts = (0..48).map { p(it * 15L, 41.0 + it * 0.0001875, 29.0) }
        val d = Stats.pathDistance(pts)
        assertTrue("d=$d", d in 950.0..1050.0)
    }

    @Test fun jitterWhileStillIsIgnored() {
        val rnd = java.util.Random(1)
        val pts = (0..200).map { p(it * 60L, 41.0 + (rnd.nextDouble() - .5) * 0.0003, 29.0 + (rnd.nextDouble() - .5) * 0.0003, 15f) }
        assertTrue(Stats.pathDistance(pts) < 100)
    }

    @Test fun teleportSpikeIsIgnored() {
        val pts = listOf(p(0, 41.0, 29.0), p(30, 41.0, 29.0005), p(60, 42.0, 30.0), p(90, 41.0, 29.0010))
        val d = Stats.pathDistance(pts)
        assertTrue("d=$d", d < 200)
    }

    @Test fun stopsDetected() {
        val home = (0..30).map { p(it * 60L, 41.0, 29.0) }                         // 30 dk evde
        val walk = (1..20).map { p(1800 + it * 15L, 41.0 + it * 0.0005, 29.0) }   // yürüyüş
        val cafe = (0..15).map { p(2100 + it * 60L, 41.01, 29.0) }                // 15 dk kafe
        val stops = Stats.detectStops(home + walk + cafe)
        assertEquals(2, stops.size)
        assertTrue(stops[0].durationMs >= 29 * 60_000)
    }

    @Test fun heatWeightsByTime() {
        // 2 saat evde (5 dk aralık) + 10 dk yürüyüş (15 sn aralık)
        val home = (0..24).map { p(it * 300L, 41.0, 29.0) }
        val walk = (1..40).map { p(7200 + it * 15L, 41.0 + it * 0.0002, 29.0) }
        val cells = Stats.heatCells((home + walk).asSequence())
        val top = cells.maxBy { it.w }
        assertEquals(41.0, top.lat, 0.001)
        assertTrue("w=${top.w}", top.w in 115f..130f)
        val places = Stats.topPlaces(cells, 1)
        assertEquals(41.0, places[0].lat, 0.003)
    }
}

class TimelineTest {
    private val t0 = 1_700_000_000_000L
    private fun p(sec: Long, lat: Double, lon: Double) = Pt(t0 + sec * 1000, lat, lon, 10f)

    @Test fun workDayTimeline() {
        val work = (0..60).map { p(it * 60L, 41.0, 29.0) }                          // 08:00-09:00 iş
        val drive = (1..80).map { p(3600 + it * 15L, 41.0 + it * 0.0005, 29.0) }    // 20 dk yol
        val home = (0..40).map { p(4800 + 15 + it * 60L, 41.04, 29.0) }             // evde
        val segs = Timeline.build(work + drive + home)
        assertEquals(listOf("Stay", "Move", "Stay"), segs.map { it::class.simpleName })
        val left = segs[0].end
        assertTrue(left - t0 in 3_600_000L..3_630_000L)
        assertTrue((segs[1] as Seg.Move).distance in 4000.0..4600.0)
    }

    @Test fun gapIsReported() {
        val a = (0..20).map { p(it * 15L, 41.0 + it * 0.0005, 29.0) }
        val b = (0..20).map { p(7200 + it * 15L, 41.1 + it * 0.0005, 29.0) }
        val segs = Timeline.build(a + b)
        assertEquals(listOf("Move", "Gap", "Move"), segs.map { it::class.simpleName })
    }

    @Test fun visitsSplitByGap() {
        val v1 = (0..10).map { p(it * 60L, 41.0, 29.0) }
        val v2 = (0..10).map { p(86400 + it * 60L, 41.0, 29.0) }
        val v = Timeline.visits(v1 + v2)
        assertEquals(2, v.size)
        assertEquals(t0 + 600_000, v[0].second)
    }

    @Test fun parsers() {
        assertEquals(41.0123 to 29.5, Parse.latLng("41.0123°, 29.5°"))
        assertEquals(41.0 to -3.25, Parse.latLng("geo:41.0,-3.25"))
        assertEquals(1_700_000_000_000L, Parse.time("2023-11-14T22:13:20Z"))
        assertEquals(1_700_000_000_000L, Parse.time("2023-11-15T01:13:20.000+03:00"))
        assertEquals(1_700_000_000_000L, Parse.time("1700000000000"))
    }
}

class CleanupTest {
    private val t0 = 1_700_000_000_000L
    private fun p(sec: Long, lat: Double, lon: Double) = Pt(t0 + sec * 1000, lat, lon, 10f)

    @Test fun splitStayIsMerged() {
        // 30 dk aynı yerde, ortada 5 dk'lık 150 m'lik GPS kayması, sonra 30 dk yine aynı yer
        val a = (0..30).map { p(it * 60L, 41.0, 29.0) }
        val drift = (1..5).map { p(1800 + it * 60L, 41.0 + 0.0014, 29.0) }
        val b = (0..30).map { p(2160 + it * 60L, 41.0003, 29.0) }
        val segs = Timeline.build(a + drift + b)
        assertEquals(1, segs.size)
        assertTrue(segs[0] is Seg.Stay)
        assertEquals(t0, segs[0].start)
        assertEquals(t0 + (2160 + 1800) * 1000L, segs[0].end)
    }

    @Test fun differentPlacesStaySeparate() {
        val a = (0..20).map { p(it * 60L, 41.0, 29.0) }
        val drive = (1..20).map { p(1200 + it * 15L, 41.0 + it * 0.0005, 29.0) }
        val b = (0..20).map { p(1500 + it * 60L, 41.01, 29.0) }
        assertEquals(listOf("Stay", "Move", "Stay"), Timeline.build(a + drive + b).map { it::class.simpleName })
    }

    @Test fun spikeRemoved() {
        val pts = listOf(p(0, 41.0, 29.0), p(15, 41.0002, 29.0), p(30, 41.003, 29.003), p(45, 41.0004, 29.0), p(60, 41.0006, 29.0))
        val clean = Timeline.despike(pts)
        assertEquals(4, clean.size)
        assertTrue(clean.none { it.lat == 41.003 })
    }
}

class HomeTest {
    @Test fun nightsDefineHome() {
        val zone = java.time.ZoneId.of("Europe/Istanbul")
        val pts = ArrayList<Pt>()
        for (day in 0 until 5) {
            val base = java.time.LocalDate.of(2026, 11, 20).plusDays(day.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
            // Gece evde (00:00-07:00), gündüz işte (09:00-18:00)
            for (m in 0..420 step 5) pts.add(Pt(base + m * 60_000L, 38.4200, 27.1400, 15f))
            for (m in 540..1080 step 5) pts.add(Pt(base + m * 60_000L, 38.4600, 27.2100, 15f))
        }
        val h = Home.detect(pts, zone)!!
        assertEquals(38.42, h.lat, 0.002)
        assertEquals(27.14, h.lon, 0.002)
    }

    @Test fun tooLittleNightDataNoHome() {
        val zone = java.time.ZoneId.of("Europe/Istanbul")
        val base = java.time.LocalDate.of(2026, 11, 20).atStartOfDay(zone).toInstant().toEpochMilli()
        val pts = (0..10).map { Pt(base + 2 * 3600_000L + it * 5 * 60_000L, 38.42, 27.14, 15f) }
        assertEquals(null, Home.detect(pts, zone))
    }
}
