package com.roc.ui

import androidx.compose.ui.graphics.Color
import com.roc.data.Home
import com.roc.data.Place
import com.roc.data.Stats
import com.roc.data.match

/** Ev her zaman bu renk. */
val HOME_COLOR = Color(0xFF7C8CF8)
/** İş her zaman bu renk. */
val WORK_COLOR = Color(0xFF34D399)
/** Yolculuk rengi (şerit ve halkada ince çizgi). */
val MOVE_COLOR = Color(0xFFC9CED8)

internal val palette = listOf(
    Color(0xFFF0A6CA), Color(0xFF2DD4BF), Color(0xFFFBBF24), Color(0xFF60A5FA),
    Color(0xFFF87171), Color(0xFFA78BFA), Color(0xFF34D399), Color(0xFFFB923C)
)

/**
 * Bir yerin sabit rengi: Ev mor; isim verilen yer isme göre; diğerleri ~280 m'lik
 * bölgeye göre. Aynı yer her gün, haritada, şeritte, listede ve halkada aynı renkte görünür.
 */
fun placeColor(lat: Double, lon: Double, places: List<Place>): Color {
    if (Home.near(lat, lon)) return HOME_COLOR
    if (Home.nearWork(lat, lon)) return WORK_COLOR
    val key = places.match(lat, lon)?.name?.hashCode()?.toLong() ?: Stats.placeKey(lat, lon)
    val h = ((key xor (key ushr 29)) * 0x9E3779B97F4A7C15uL.toLong()) ushr 33
    return palette[(h % palette.size).toInt()]
}

/** Aynı yeri saymak için anahtar (Ev, isimli yer ya da bölge). */
fun placeId(lat: Double, lon: Double, places: List<Place>): String =
    when {
        Home.near(lat, lon) -> "home"
        Home.nearWork(lat, lon) -> "work"
        else -> places.match(lat, lon)?.let { "p" + it.id } ?: ("c" + Stats.placeKey(lat, lon))
    }

/**
 * Bir günün durakları için renkler: Ev mor, isimli yerler isme göre sabit;
 * diğer yerler o günde sırayla birbirinden farklı renk alır (aynı yer = aynı renk).
 */
fun assignColors(stays: List<com.roc.data.Seg.Stay>, places: List<Place>): Map<Long, Color> {
    val byId = HashMap<String, Color>()
    val used = HashSet<Color>()
    val out = HashMap<Long, Color>()
    // Önce Ev ve isimli yerler (sabit renkler)
    for (s in stays) {
        val id = placeId(s.stop.lat, s.stop.lon, places)
        if (id == "home") byId[id] = HOME_COLOR
        else if (id == "work") { byId[id] = WORK_COLOR; used.add(WORK_COLOR) }
        else if (id.startsWith("p")) byId.getOrPut(id) { placeColor(s.stop.lat, s.stop.lon, places) }.also { used.add(it) }
    }
    var next = 0
    for (s in stays) {
        val id = placeId(s.stop.lat, s.stop.lon, places)
        val c = byId.getOrPut(id) {
            val free = palette.filterNot { it in used }
            val pick = if (free.isNotEmpty()) free[next % free.size] else palette[next % palette.size]
            next++; used.add(pick); pick
        }
        out[s.start] = c
    }
    return out
}

/** Bir yerin görünen adı: isim verilmiş yer > Ev > İş > null (adres sonra çözülür). */
fun knownName(lat: Double, lon: Double, places: List<Place>): String? =
    places.match(lat, lon)?.name ?: (if (Home.near(lat, lon)) L("Ev") else if (Home.nearWork(lat, lon)) L("İş") else null)

/** Bir günün zaman çizelgesi. */
fun daySegs(db: com.roc.data.LocationDb, d: java.time.LocalDate): Pair<List<com.roc.data.Pt>, List<com.roc.data.Seg>> {
    val pts = db.between(d.startMs(), d.plusDays(1).startMs())
    return pts to extendToNow(d, com.roc.data.Timeline.build(pts))
}

/** Devam eden günde, kayıt açıkken son durak "şimdi"ye kadar sürer (sabitken kayıt seyrek olduğundan son nokta geride kalır). */
fun extendToNow(d: java.time.LocalDate, segs: List<com.roc.data.Seg>): List<com.roc.data.Seg> {
    if (d != java.time.LocalDate.now() || segs.isEmpty() || !com.roc.data.TrackingState.running.value) return segs
    val last = segs.last() as? com.roc.data.Seg.Stay ?: return segs
    val now = System.currentTimeMillis()
    // Uzun süredir hiç kayıt yoksa (servis durmuş olabilir) uzatma
    if (now - last.stop.end > 3 * 3_600_000L || now <= last.stop.end) return segs
    return segs.dropLast(1) + com.roc.data.Seg.Stay(last.stop.copy(end = now))
}
