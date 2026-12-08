package com.roc.data

import com.roc.ui.L

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Sürüş, rutin, işe gidiş ve L("aynı yol") hesapları (Android'den bağımsız, test edilebilir). */
object Insights {

    data class Driving(val drivingMs: Long, val maxKmh: Int, val longestM: Double, val trips: Int)

    /** Ortalama hızı 20 km/sa üstündeki yolculuklar sürüş sayılır. */
    fun driving(segs: List<Seg>): Driving {
        var ms = 0L; var maxKmh = 0f; var longest = 0.0; var trips = 0
        for (s in segs) if (s is Seg.Move) {
            val dur = (s.end - s.start).coerceAtLeast(1)
            val kmh = s.distance / (dur / 1000.0) * 3.6
            if (kmh >= 20) {
                ms += dur; trips++
                longest = maxOf(longest, s.distance)
                for (p in s.pts) if (p.acc <= 30f && p.speed in 0f..60f) maxKmh = maxOf(maxKmh, p.speed * 3.6f)
            }
        }
        return Driving(ms, maxKmh.toInt(), longest, trips)
    }

    enum class Kind { HOME, WORK, OTHER }

    /** Bir günün rutini: işe varış/çıkış, sabah/akşam yolculuk süresi, yer türüne göre süre. */
    data class DayRoutine(
        val date: LocalDate,
        val workArrive: Long?, val workLeave: Long?,
        val commuteMorningMs: Long?, val commuteEveningMs: Long?,
        val homeMs: Long, val workMs: Long, val otherMs: Long, val movingMs: Long,
    )

    fun routine(date: LocalDate, segs: List<Seg>, kind: (Double, Double) -> Kind): DayRoutine {
        val stays = segs.filterIsInstance<Seg.Stay>()
        var home = 0L; var work = 0L; var other = 0L
        for (s in stays) when (kind(s.stop.lat, s.stop.lon)) {
            Kind.HOME -> home += s.stop.durationMs
            Kind.WORK -> work += s.stop.durationMs
            Kind.OTHER -> other += s.stop.durationMs
        }
        val moving = segs.filterIsInstance<Seg.Move>().sumOf { it.end - it.start }
        val workStays = stays.filter { kind(it.stop.lat, it.stop.lon) == Kind.WORK }
        val arrive = workStays.firstOrNull()?.start
        val leave = workStays.lastOrNull()?.end
        // Sabah: işe varmadan önceki son ev çıkışından işe varışa
        val morning = arrive?.let { a ->
            stays.lastOrNull { it.end <= a && kind(it.stop.lat, it.stop.lon) == Kind.HOME }?.let { a - it.end }
        }?.takeIf { it in 60_000..3 * 3600_000L }
        // Akşam: iş çıkışından sonraki ilk eve varışa
        val evening = leave?.let { l ->
            stays.firstOrNull { it.start >= l && kind(it.stop.lat, it.stop.lon) == Kind.HOME }?.let { it.start - l }
        }?.takeIf { it in 60_000..3 * 3600_000L }
        return DayRoutine(date, arrive, leave, morning, evening, home, work, other, moving)
    }

    /** Bir yolculuğun başı ve sonu (önceki ve sonraki durak). */
    data class Trip(val day: LocalDate, val start: Long, val end: Long, val distance: Double, val fromId: String, val toId: String)

    /** Durak → yolculuk(lar) → durak zincirlerini tek yolculuk olarak çıkarır. */
    fun trips(day: LocalDate, segs: List<Seg>, id: (Double, Double) -> String): List<Trip> {
        val out = ArrayList<Trip>()
        var lastStay: Seg.Stay? = null
        var dist = 0.0
        for (s in segs) when (s) {
            is Seg.Stay -> {
                val ls = lastStay
                if (ls != null && dist > 0) out.add(Trip(day, ls.end, s.start, dist,
                    id(ls.stop.lat, ls.stop.lon), id(s.stop.lat, s.stop.lon)))
                lastStay = s; dist = 0.0
            }
            is Seg.Move -> dist += s.distance
            is Seg.Gap -> { lastStay = null; dist = 0.0 }
        }
        return out.filter { it.fromId != it.toId }
    }

    /** Dakika cinsinden günün saati. */
    fun minuteOfDay(t: Long, zone: ZoneId = ZoneId.systemDefault()): Int =
        Instant.ofEpochMilli(t).atZone(zone).let { it.hour * 60 + it.minute }
}
