package com.roc.data

import com.roc.ui.L

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Tek bir konum kaydı. t = epoch ms, acc = doğruluk (m), speed = m/s. */
data class Pt(val t: Long, val lat: Double, val lon: Double, val acc: Float, val speed: Float = 0f)

/** Bir yerde en az birkaç dakika kalınan durak. */
data class Stop(val lat: Double, val lon: Double, val start: Long, val end: Long) {
    val durationMs get() = end - start
}

/** Isı haritası hücresi: ağırlık = o hücrede geçirilen dakika. */
data class HeatCell(val lat: Double, val lon: Double, val w: Float)

object Geo {
    private const val R = 6_371_000.0

    fun dist(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = (lat2 - lat1) * PI / 180
        val dLon = (lon2 - lon1) * PI / 180
        val a = sin(dLat / 2).let { it * it } +
            cos(lat1 * PI / 180) * cos(lat2 * PI / 180) * sin(dLon / 2).let { it * it }
        return 2 * R * asin(min(1.0, sqrt(a)))
    }

    fun dist(a: Pt, b: Pt) = dist(a.lat, a.lon, b.lat, b.lon)
}

object Stats {
    /** Uzaklık hesabına alınacak en kötü doğruluk. */
    const val DIST_MAX_ACC = 50f
    /** Bundan hızlı (m/s, ~250 km/s) sıçramalar GPS hatası sayılır. */
    const val MAX_SPEED = 70.0

    /**
     * GPS titremesini ve sıçramaları ayıklayarak toplam yol (metre).
     * Bir adım yalnızca hem 40 m'den hem de iki noktanın doğruluk toplamından
     * büyükse sayılır; küçük adımlar birikerek sayıldığı için yürüyüş kaybolmaz,
     * yerinde dururken ise titreme mesafe olarak birikmez.
     */
    fun pathDistance(pts: List<Pt>): Double {
        var total = 0.0
        var last: Pt? = null
        for (p in pts) {
            if (p.acc > DIST_MAX_ACC) continue
            val l = last
            if (l == null) { last = p; continue }
            val d = Geo.dist(l, p)
            if (d < max(40.0, (l.acc + p.acc).toDouble())) continue
            val dt = (p.t - l.t) / 1000.0
            if (dt > 0 && d / dt > MAX_SPEED) { last = p; continue }
            total += d
            last = p
        }
        return total
    }

    /** radius metre içinde en az minDurMs kalınan yerleri bulur. */
    fun detectStops(pts: List<Pt>, radius: Double = 100.0, minDurMs: Long = 10 * 60_000L): List<Stop> {
        val good = pts.filter { it.acc <= 100f }
        val res = ArrayList<Stop>()
        var i = 0
        while (i < good.size) {
            var sumLat = good[i].lat
            var sumLon = good[i].lon
            var n = 1
            var j = i + 1
            while (j < good.size) {
                val cLat = sumLat / n
                val cLon = sumLon / n
                if (Geo.dist(cLat, cLon, good[j].lat, good[j].lon) > radius) break
                sumLat += good[j].lat; sumLon += good[j].lon; n++; j++
            }
            val dur = good[j - 1].t - good[i].t
            if (dur >= minDurMs) {
                res.add(Stop(sumLat / n, sumLon / n, good[i].t, good[j - 1].t))
                i = j
            } else {
                i++
            }
        }
        return res
    }

    /** Hücre anahtarı (~280 m): L("yeni yer") sayımında kullanılır. */
    fun placeKey(lat: Double, lon: Double): Long {
        val y = Math.round(lat * 400).toLong()
        val x = Math.round(lon * 400).toLong()
        return (y shl 32) xor (x and 0xffffffffL)
    }

    /**
     * Noktaları ~55 m'lik hücrelerde toplar; her noktanın ağırlığı bir sonraki
     * kayda kadar geçen süre (en fazla 10 dk). Böylece ısı = orada geçirilen zaman.
     */
    fun heatCells(pts: Sequence<Pt>, cellsPerDeg: Int = 2000): List<HeatCell> {
        val map = HashMap<Long, FloatArray>() // key -> [sumW]
        var prev: Pt? = null
        fun add(p: Pt, w: Float) {
            val y = Math.round(p.lat * cellsPerDeg)
            val x = Math.round(p.lon * cellsPerDeg)
            val k = (y shl 32) xor (x and 0xffffffffL)
            map.getOrPut(k) { FloatArray(1) }[0] += w
        }
        for (p in pts) {
            if (p.acc > 100f) continue
            val pr = prev
            if (pr != null) {
                val mins = ((p.t - pr.t) / 60_000f).coerceIn(0.05f, 10f)
                add(pr, mins)
            }
            prev = p
        }
        prev?.let { add(it, 1f) }
        return map.map { (k, w) ->
            val y = (k shr 32).toInt()
            val x = k.toInt()
            HeatCell(y.toDouble() / cellsPerDeg, x.toDouble() / cellsPerDeg, w[0])
        }
    }

    /** Isı hücrelerini daha büyük bölgelerde toplayıp en çok vakit geçirilenleri döndürür. */
    fun topPlaces(cells: List<HeatCell>, count: Int = 5): List<HeatCell> {
        val agg = HashMap<Long, DoubleArray>() // sumW, sumLat*w, sumLon*w
        for (c in cells) {
            val k = placeKey(c.lat, c.lon)
            val a = agg.getOrPut(k) { DoubleArray(3) }
            a[0] += c.w; a[1] += c.lat * c.w; a[2] += c.lon * c.w
        }
        return agg.values.sortedByDescending { it[0] }.take(count)
            .map { HeatCell(it[1] / it[0], it[2] / it[0], it[0].toFloat()) }
    }
}

/** Zaman çizelgesi parçası: durak, yolculuk ya da kaydın olmadığı boşluk. */
sealed class Seg {
    abstract val start: Long
    abstract val end: Long

    data class Stay(val stop: Stop) : Seg() {
        override val start get() = stop.start
        override val end get() = stop.end
    }

    data class Move(override val start: Long, override val end: Long, val distance: Double, val pts: List<Pt>) : Seg()

    data class Gap(override val start: Long, override val end: Long) : Seg()
}

/** Bir durağa yazılmış not. */
data class Note(
    val id: Long, val start: Long, val end: Long, val lat: Double, val lon: Double,
    val label: String?, val text: String,
    /** Zaman kapsülü: bu yere geri dönünce bildirim olarak gösterilir. */
    val capsule: Boolean = false, val delivered: Boolean = false, val created: Long = 0,
) {
    /** Bu not verilen durağa mı ait? (zaman örtüşmesi + 200 m) */
    fun belongsTo(s: Stop) = start <= s.end && end >= s.start && Geo.dist(lat, lon, s.lat, s.lon) <= 200
}

/** Kayıtlı yer (ör. L("İş")). */
data class Place(val id: Long, val name: String, val lat: Double, val lon: Double, val radius: Float = 150f)

fun List<Place>.match(lat: Double, lon: Double): Place? =
    map { it to Geo.dist(it.lat, it.lon, lat, lon) }
        .filter { (p, d) -> d <= p.radius }
        .minByOrNull { it.second }?.first

object Timeline {
    /**
     * GPS sıçramalarını ayıklar: A→B→C'de B hem A'dan hem C'den uzak ama A ile C
     * birbirine yakınsa B bir sıçramadır (binalarda sık görülen zikzaklar).
     */
    fun despike(pts: List<Pt>): List<Pt> {
        val out = ArrayList<Pt>(pts.size)
        for (p in pts) {
            out.add(p)
            while (out.size >= 3) {
                val a = out[out.size - 3]; val b = out[out.size - 2]; val c = out[out.size - 1]
                val ab = Geo.dist(a, b); val bc = Geo.dist(b, c); val ac = Geo.dist(a, c)
                if (ab > 40 && bc > 40 && ac < 0.5 * minOf(ab, bc)) out.removeAt(out.size - 2) else break
            }
        }
        return out
    }

    /**
     * Arka arkaya gelen ve aynı yerdeki (200 m) durakları birleştirir; aradaki
     * kısa "yolculuk" (≤ 400 m, ≤ 15 dk) GPS kaymasıdır.
     */
    fun mergeStays(segs: List<Seg>): List<Seg> {
        val out = ArrayList<Seg>()
        for (s in segs) {
            out.add(s)
            while (true) {
                val n = out.size
                // Durak, Durak
                if (n >= 2 && out[n - 1] is Seg.Stay && out[n - 2] is Seg.Stay) {
                    val a = (out[n - 2] as Seg.Stay).stop; val b = (out[n - 1] as Seg.Stay).stop
                    if (Geo.dist(a.lat, a.lon, b.lat, b.lon) <= 200) {
                        out.removeAt(n - 1); out[n - 2] = Seg.Stay(merge(a, b)); continue
                    }
                }
                // Durak, kısa yolculuk, Durak
                if (n >= 3 && out[n - 1] is Seg.Stay && out[n - 2] is Seg.Move && out[n - 3] is Seg.Stay) {
                    val a = (out[n - 3] as Seg.Stay).stop; val m = out[n - 2] as Seg.Move; val b = (out[n - 1] as Seg.Stay).stop
                    if (Geo.dist(a.lat, a.lon, b.lat, b.lon) <= 200 && m.distance <= 400 && m.end - m.start <= 15 * 60_000L) {
                        out.removeAt(n - 1); out.removeAt(n - 2); out[n - 3] = Seg.Stay(merge(a, b)); continue
                    }
                }
                break
            }
        }
        return out
    }

    private fun merge(a: Stop, b: Stop): Stop {
        val wa = (a.durationMs + 1).toDouble(); val wb = (b.durationMs + 1).toDouble()
        return Stop((a.lat * wa + b.lat * wb) / (wa + wb), (a.lon * wa + b.lon * wb) / (wa + wb), a.start, b.end)
    }

    /** Noktaları sırayla durak / yolculuk / boşluk parçalarına ayırır. */
    fun build(pts: List<Pt>, gapMs: Long = 45 * 60_000L): List<Seg> = mergeStays(buildRaw(pts, gapMs))

    private fun buildRaw(pts: List<Pt>, gapMs: Long): List<Seg> {
        val good = despike(pts.filter { it.acc <= 100f })
        if (good.isEmpty()) return emptyList()
        val stops = Stats.detectStops(good)
        val out = ArrayList<Seg>()

        fun addMove(r: List<Pt>) {
            if (r.size >= 2 && r.last().t - r.first().t >= 60_000L) {
                out.add(Seg.Move(r.first().t, r.last().t, Stats.pathDistance(r), r.toList()))
            }
        }

        fun emitMoves(run: List<Pt>) {
            if (run.size < 2) return
            var s = 0
            for (k in 1 until run.size) {
                if (run[k].t - run[k - 1].t > gapMs) {
                    addMove(run.subList(s, k))
                    out.add(Seg.Gap(run[k - 1].t, run[k].t))
                    s = k
                }
            }
            addMove(run.subList(s, run.size))
        }

        var idx = 0
        var prevEnd: Pt? = null
        for (st in stops) {
            val run = ArrayList<Pt>()
            prevEnd?.let { run.add(it) }
            while (idx < good.size && good[idx].t < st.start) run.add(good[idx++])
            if (idx < good.size) run.add(good[idx])
            emitMoves(run)
            out.add(Seg.Stay(st))
            while (idx < good.size && good[idx].t <= st.end) idx++
            prevEnd = good[idx - 1]
        }
        val run = ArrayList<Pt>()
        prevEnd?.let { run.add(it) }
        while (idx < good.size) run.add(good[idx++])
        emitMoves(run)
        return out
    }

    /**
     * Bir noktanın yakınındaki kayıtları ziyaretlere böler: aralarında gapMs'den
     * uzun boşluk olan kayıtlar ayrı ziyaret sayılır. Dönen çiftler (geliş, çıkış).
     */
    fun visits(near: List<Pt>, gapMs: Long = 20 * 60_000L): List<Pair<Long, Long>> {
        if (near.isEmpty()) return emptyList()
        val out = ArrayList<Pair<Long, Long>>()
        var s = near[0].t
        var e = near[0].t
        for (i in 1 until near.size) {
            val t = near[i].t
            if (t - e > gapMs) { out.add(s to e); s = t }
            e = t
        }
        out.add(s to e)
        return out
    }
}

/** İçe aktarma için saf (Android'den bağımsız) ayrıştırıcılar. */
object Parse {
    private val num = Regex("-?\\d+(?:\\.\\d+)?")

    /** "41.01°, 29.02°", "geo:41.01,29.02" veya "41.01, 29.02" */
    fun latLng(s: String): Pair<Double, Double>? {
        val n = num.findAll(s).take(2).map { it.value.toDouble() }.toList()
        if (n.size < 2 || n[0] !in -90.0..90.0 || n[1] !in -180.0..180.0) return null
        return n[0] to n[1]
    }

    /** ISO-8601 (ofsetli/Z) ya da epoch milisaniye. */
    fun time(s: String): Long? {
        val v = s.trim()
        if (v.isEmpty()) return null
        if (v.all { it.isDigit() }) return v.toLongOrNull()?.let { if (it < 100_000_000_000L) it * 1000 else it }
        return try {
            java.time.OffsetDateTime.parse(v).toInstant().toEpochMilli()
        } catch (_: Exception) {
            try { java.time.Instant.parse(v).toEpochMilli() } catch (_: Exception) {
                try { java.time.LocalDateTime.parse(v).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() } catch (_: Exception) { null }
            }
        }
    }
}


/** Birbirine 150 m'den yakın durakları tek yer sayar (GPS kaymasıyla şişmesin). */
fun countPlaces(stays: List<Stop>, radius: Double = 150.0): Int {
    val c = ArrayList<DoubleArray>()
    for (s in stays.sortedByDescending { it.durationMs }) {
        if (c.none { Geo.dist(it[0], it[1], s.lat, s.lon) < radius }) c += doubleArrayOf(s.lat, s.lon)
    }
    return c.size
}
