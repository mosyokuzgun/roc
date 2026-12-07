package com.roc.data

import android.content.Context
import java.time.Instant
import java.time.ZoneId

/**
 * Ev tahmini: son 60 günde gece 01:00–06:00 arasında en çok vakit geçirilen yer.
 * En az 2 saatlik gece verisi yoksa tahmin yapılmaz. Günde bir yeniden hesaplanır.
 */
object Home {
    data class Spot(val lat: Double, val lon: Double)

    @Volatile var spot: Spot? = null
        private set
    /** İş yeri tahmini: hafta içi 09–17 arası evden uzakta en çok kalınan yer (en az 10 saat). */
    @Volatile var work: Spot? = null
        private set

    fun nearWork(lat: Double, lon: Double, radius: Double = 250.0): Boolean =
        work?.let { Geo.dist(it.lat, it.lon, lat, lon) <= radius } ?: false

    fun near(lat: Double, lon: Double, radius: Double = 250.0): Boolean =
        spot?.let { Geo.dist(it.lat, it.lon, lat, lon) <= radius } ?: false

    fun load(ctx: Context, db: LocationDb) {
        val sp = ctx.getSharedPreferences("home", Context.MODE_PRIVATE)
        val at = sp.getLong("at", 0)
        if (sp.contains("lat")) spot = Spot(sp.getFloat("lat", 0f).toDouble(), sp.getFloat("lon", 0f).toDouble())
        if (sp.contains("wlat")) work = Spot(sp.getFloat("wlat", 0f).toDouble(), sp.getFloat("wlon", 0f).toDouble())
        val ttl = if (work == null || spot == null) 3 * 3600_000L else 24 * 3600_000L
        if (System.currentTimeMillis() - at < ttl && at > 0) return
        val now = System.currentTimeMillis()
        val pts = db.between(now - 60L * 24 * 3600_000L, now)
        val found = detect(pts, ZoneId.systemDefault())
        val e = sp.edit().putLong("at", now)
        if (found != null) { e.putFloat("lat", found.lat.toFloat()).putFloat("lon", found.lon.toFloat()); spot = found }
        val w = detectWork(pts, ZoneId.systemDefault(), spot)
        if (w != null) { e.putFloat("wlat", w.lat.toFloat()).putFloat("wlon", w.lon.toFloat()); work = w }
        e.apply()
    }

    fun detectWork(pts: List<Pt>, zone: ZoneId, home: Spot?): Spot? = best(pts, zone, 600.0) { z ->
        z.dayOfWeek.value <= 5 && z.hour in 8..17
    }?.takeIf { s -> home == null || Geo.dist(s.lat, s.lon, home.lat, home.lon) > 300 }

    private fun best(pts: List<Pt>, zone: ZoneId, minMinutes: Double, keep: (java.time.ZonedDateTime) -> Boolean): Spot? {
        val home = spot
        val weight = HashMap<Long, Double>()
        val sums = HashMap<Long, DoubleArray>()
        for (i in 0 until pts.size - 1) {
            val p = pts[i]
            if (p.acc > 100f || p.speed > 1.5f) continue
            if (!keep(Instant.ofEpochMilli(p.t).atZone(zone))) continue
            if (home != null && Geo.dist(home.lat, home.lon, p.lat, p.lon) < 300) continue
            val mins = ((pts[i + 1].t - p.t) / 60_000.0).coerceIn(0.0, 150.0)
            val k = (Math.round(p.lat * 500) shl 32) xor (Math.round(p.lon * 500) and 0xffffffffL)
            weight[k] = (weight[k] ?: 0.0) + mins
            val s = sums.getOrPut(k) { DoubleArray(3) }
            s[0] += p.lat * mins; s[1] += p.lon * mins; s[2] += mins
        }
        val b = weight.maxByOrNull { it.value } ?: return null
        if (b.value < minMinutes) return null
        val s = sums[b.key]!!
        return Spot(s[0] / s[2], s[1] / s[2])
    }

    fun detect(pts: List<Pt>, zone: ZoneId): Spot? {
        val weight = HashMap<Long, Double>()
        val sums = HashMap<Long, DoubleArray>()
        for (i in 0 until pts.size - 1) {
            val p = pts[i]
            if (p.acc > 100f) continue
            val h = Instant.ofEpochMilli(p.t).atZone(zone).hour
            if (h !in 1..5) continue
            val mins = ((pts[i + 1].t - p.t) / 60_000.0).coerceIn(0.0, 30.0)
            val k = (Math.round(p.lat * 500) shl 32) xor (Math.round(p.lon * 500) and 0xffffffffL)
            weight[k] = (weight[k] ?: 0.0) + mins
            val s = sums.getOrPut(k) { DoubleArray(3) }
            s[0] += p.lat * mins; s[1] += p.lon * mins; s[2] += mins
        }
        val best = weight.maxByOrNull { it.value } ?: return null
        if (best.value < 120) return null
        val s = sums[best.key]!!
        return Spot(s[0] / s[2], s[1] / s[2])
    }
}
