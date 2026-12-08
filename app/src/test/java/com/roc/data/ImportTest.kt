package com.roc.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class ImportTest {
    private fun collect(block: (DataIO.Sink) -> Unit): List<Pt> {
        val out = ArrayList<Pt>()
        val sink = DataIO.Sink { out += it.map { p -> p.first }; it.size }
        block(sink); sink.flush()
        return out
    }
    private fun s(t: String) = ByteArrayInputStream(t.toByteArray())

    @Test fun takeoutOldRecords() {
        val json = """{"locations":[
            {"latitudeE7":410000000,"longitudeE7":290000000,"accuracy":12,"timestamp":"2023-05-01T10:00:00Z"},
            {"latitudeE7":410100000,"longitudeE7":290100000,"timestampMs":"1682935260000"}]}"""
        val p = collect { DataIO.google(s(json), it) }
        assertEquals(2, p.size)
        assertEquals(41.0, p[0].lat, 1e-9); assertEquals(29.0, p[0].lon, 1e-9)
        assertEquals(1682935200000L, p[0].t); assertEquals(1682935260000L, p[1].t)
    }

    @Test fun takeoutNewDeviceExport() {
        val json = """{"semanticSegments":[
            {"startTime":"2025-01-10T08:00:00.000+03:00","endTime":"2025-01-10T09:00:00.000+03:00",
             "timelinePath":[{"point":"38.4192°, 27.1287°","time":"2025-01-10T08:05:00.000+03:00"},
                             {"point":"38.4300°, 27.1400°","time":"2025-01-10T08:10:00.000+03:00"}]},
            {"startTime":"2025-01-10T09:00:00.000+03:00","endTime":"2025-01-10T10:00:00.000+03:00",
             "visit":{"topCandidate":{"placeLocation":{"latLng":"38.4400°, 27.1500°"}}}}],
          "rawSignals":[{"position":{"LatLng":"38.4000°, 27.1000°","accuracyMeters":8,"timestamp":"2025-01-10T07:00:00.000+03:00"}}]}"""
        val p = collect { DataIO.google(s(json), it) }
        assertTrue(p.any { kotlin.math.abs(it.lat - 38.4192) < 1e-6 })
        assertTrue(p.any { kotlin.math.abs(it.lat - 38.44) < 1e-6 })      // ziyaret noktaları
        assertTrue(p.any { kotlin.math.abs(it.lat - 38.40) < 1e-6 })      // rawSignals
        assertTrue(p.size >= 9)
    }

    @Test fun takeoutIosArray() {
        val json = """[{"startTime":"2024-03-01T10:00:00.000Z","endTime":"2024-03-01T11:00:00.000Z",
            "timelinePath":[{"point":"geo:41.01,28.97","durationMinutesOffsetFromStartTime":"15"}]}]"""
        val p = collect { DataIO.google(s(json), it) }
        assertEquals(1, p.size); assertEquals(41.01, p[0].lat, 1e-9)
        assertEquals(java.time.Instant.parse("2024-03-01T10:15:00Z").toEpochMilli(), p[0].t)
    }

    @Test fun encryptedBackupRoundTrip() {
        val csv = "# roc-backup v1\ntime,lat,lon,accuracy_m,speed_ms,altitude_m\n" +
            (0 until 500).joinToString("\n") { "2026-11-30T10:%02d:%02dZ,41.0$it,29.0,10.0,1.5,".format(it / 60, it % 60) }
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(Crypto.encryptingStream(bos, "pw")).bufferedWriter().use { it.write(csv) }
        val ins = ByteArrayInputStream(bos.toByteArray())
        Crypto.readFully(ins, ByteArray(Crypto.MAGIC.size))
        val p = collect { DataIO.csv(GZIPInputStream(Crypto.decryptingStream(ins, "pw")), it) }
        assertEquals(500, p.size)
        assertEquals(1.5f, p[0].speed, 0.001f)
    }

    @Test fun newerBackupVersionRejected() {
        val failed = try { collect { DataIO.csv(s("# roc-backup v99\n2026-11-30T10:00:00Z,41,29"), it) }; false } catch (e: IllegalStateException) { true }
        assertTrue(failed)
    }
}
