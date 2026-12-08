package com.roc.ui

import android.content.Context
import android.location.Geocoder
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.roc.data.Home
import com.roc.data.LocationDb
import com.roc.data.NavBus
import com.roc.data.Place
import com.roc.data.Seg
import com.roc.data.Stats
import com.roc.data.match
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private class PlaceRow(
    val id: String, val lat: Double, val lon: Double, val name: String?, val color: Color,
    val visits: Int, val totalMs: Long, val last: Long,
)

private class PlacesData(val rows: List<PlaceRow>, val regions: Map<String, List<Pair<String, Long>>>)

private val placeRanges = listOf(L("30 gün") to 30L, L("90 gün") to 90L, L("1 yıl") to 365L, L("Tümü") to 0L)

/** Yerler: gittiğin tüm yerler (ziyaret sayısı, toplam süre, son ziyaret) + gezilen il ve ilçeler. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesScreen() {
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    var range by rememberSaveable { mutableIntStateOf(1) }
    var data by remember { mutableStateOf<PlacesData?>(null) }
    var open by remember { mutableStateOf<PlaceRow?>(null) }
    var showRegions by remember { mutableStateOf(false) }

    LaunchedEffect(range) {
        data = null
        data = withContext(Dispatchers.IO) { computePlaces(ctx, db, placeRanges[range].second) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            placeRanges.forEachIndexed { i, (l, _) -> FilterChip(selected = range == i, onClick = { range = i }, label = { Text(l) }) }
        }
        val d = data
        if (d == null) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)); return@Column }
        val ilce = d.regions.values.sumOf { it.size }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(L("%1\$s yer · %2\$s il · %3\$s ilçe", d.rows.size, d.regions.size, ilce), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (d.regions.isNotEmpty()) TextButton(onClick = { showRegions = true }) { Text(L("İl ve ilçeler")) }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            items(d.rows, key = { it.id }) { r ->
                Row(Modifier.fillMaxWidth().clickable { open = r }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(r.color))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.name ?: String.format(TR, "%.4f, %.4f", r.lat, r.lon), style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(L("%1\$s ziyaret · son ", r.visits) + DateTimeFormatter.ofPattern("d MMM", TR).format(Instant.ofEpochMilli(r.last).atZone(zone)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(fmtDuration(r.totalMs), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    open?.let { r ->
        val place = remember(r) { db.places().match(r.lat, r.lon) }
        VisitsSheet(r.lat, r.lon, place,
            onOpenDay = { day -> open = null; NavBus.openDay.value = day },
            onName = { open = null },
            onDeletePlace = { open = null },
            onDismiss = { open = null })
    }
    if (showRegions) ModalBottomSheet(onDismissRequest = { showRegions = false }) {
        val regions = data?.regions.orEmpty()
        Text(L("Gezilen il ve ilçeler"), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(horizontal = 20.dp, vertical = 8.dp)) {
            for ((il, list) in regions.entries.sortedByDescending { it.value.size }) {
                item(key = "il$il") {
                    Text(L("%1\$s · %2\$s ilçe", il, list.size), Modifier.padding(top = 12.dp, bottom = 2.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                items(list.sortedBy { it.second }, key = { "$il/${it.first}" }) { (ilce, first) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(ilce, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(L("ilk ") + DateTimeFormatter.ofPattern("d MMM yyyy", TR).format(Instant.ofEpochMilli(first).atZone(zone)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

private fun computePlaces(ctx: Context, db: LocationDb, days: Long): PlacesData {
    Home.load(ctx, db)
    val places = db.places()
    val today = LocalDate.now()
    val first = if (days > 0) today.minusDays(days - 1)
        else db.firstTime()?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: today
    class Acc { var n = 0; var ms = 0L; var last = 0L; var first = Long.MAX_VALUE; var la = 0.0; var lo = 0.0; var w = 0.0 }
    val acc = LinkedHashMap<String, Acc>()
    var d = first
    while (!d.isAfter(today)) {
        for (s in daySegs(db, d).second) if (s is Seg.Stay) {
            val id = placeId(s.stop.lat, s.stop.lon, places)
            val a = acc.getOrPut(id) { Acc() }
            val w = (s.stop.durationMs / 60_000.0) + 1
            a.n++; a.ms += s.stop.durationMs; a.last = maxOf(a.last, s.end); a.first = minOf(a.first, s.start)
            a.la += s.stop.lat * w; a.lo += s.stop.lon * w; a.w += w
        }
        d = d.plusDays(1)
    }
    val sorted = acc.entries.sortedByDescending { it.value.ms }
    // Renkler: Ev/İş/isimli sabit; diğerleri sırayla
    var ci = 0
    val rows = sorted.mapIndexed { i, (id, a) ->
        val lat = a.la / a.w; val lon = a.lo / a.w
        val known = knownName(lat, lon, places)
        val name = known ?: if (i < 40) shortAddress(ctx, lat, lon) else null
        val color = when { id == "home" -> HOME_COLOR; id == "work" -> WORK_COLOR; id.startsWith("p") -> placeColor(lat, lon, places); else -> palette[ci++ % palette.size] }
        PlaceRow(id, lat, lon, name, color, a.n, a.ms, a.last)
    }
    // Gezilen il/ilçe (önbellekli; her açılışta en fazla 80 yeni sorgu)
    val regions = HashMap<String, HashMap<String, Long>>()
    var budget = 80
    for ((_, a) in sorted) {
        val lat = a.la / a.w; val lon = a.lo / a.w
        val cell = Stats.placeKey(lat, lon)
        var g = db.geo(cell)
        if (g == null && budget > 0 && Geocoder.isPresent() && com.roc.data.Prefs.geocode(ctx)) {
            budget--
            g = try {
                @Suppress("DEPRECATION")
                Geocoder(ctx, TR).getFromLocation(lat, lon, 1)?.firstOrNull()?.let { ad -> ad.adminArea to (ad.subAdminArea ?: ad.locality) }
            } catch (_: Exception) { null }
            if (g != null) db.putGeo(cell, g.first, g.second)
        }
        val il = g?.first ?: continue
        val ilce = g.second ?: il
        val m = regions.getOrPut(il) { HashMap() }
        m[ilce] = minOf(m[ilce] ?: Long.MAX_VALUE, a.first)
    }
    return PlacesData(rows, regions.mapValues { (_, m) -> m.entries.map { it.key to it.value } })
}
