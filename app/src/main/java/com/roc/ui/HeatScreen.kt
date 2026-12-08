package com.roc.ui

import androidx.compose.foundation.clickable
import org.maplibre.android.style.expressions.Expression as E
import org.maplibre.android.style.layers.PropertyFactory as P
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.roc.data.HeatCell
import com.roc.data.LocationDb
import com.roc.data.Stats
import com.roc.data.match
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

private val ranges = listOf(L("7 gün") to 7L, L("30 gün") to 30L, L("1 yıl") to 365L, L("Tümü") to 0L)

private class HeatData(val cells: List<HeatCell>, val top: List<HeatCell>, val names: List<String?>)

@Composable
fun HeatScreen() {
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    var range by rememberSaveable { mutableIntStateOf(1) }
    var data by remember { mutableStateOf<HeatData?>(null) }
    var loading by remember { mutableStateOf(true) }
    var fitted by remember { mutableIntStateOf(-1) }
    var focus by remember { mutableStateOf<LL?>(null) }

    LaunchedEffect(range) {
        loading = true
        data = withContext(Dispatchers.IO) {
            val days = ranges[range].second
            val from = if (days == 0L) 0L else LocalDate.now().minusDays(days - 1).startMs()
            val cells = db.heatCells(from, Long.MAX_VALUE)
            val top = Stats.topPlaces(cells, 5)
            HeatData(cells, top, top.map { null })
        }
        loading = false
        val d = data ?: return@LaunchedEffect
        if (d.top.isNotEmpty()) {
            val names = withContext(Dispatchers.IO) {
                com.roc.data.Home.load(ctx, db)
                val places = db.places()
                d.top.map {
                    places.match(it.lat, it.lon)?.name
                        ?: (if (com.roc.data.Home.near(it.lat, it.lon)) L("Ev") else null)
                        ?: shortAddress(ctx, it.lat, it.lon)
                }
            }
            data = HeatData(d.cells, d.top, names)
        }
    }

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = data
        val hasTop = d != null && d.top.isNotEmpty()
        val mapH = if (hasTop) maxHeight * 0.58f else maxHeight
        Box(Modifier.fillMaxWidth().height(if (hasTop) mapH + 22.dp else mapH)) {
            LibreMap(
                Modifier.fillMaxSize(),
                attributionBottom = if (hasTop) 26.dp else 4.dp,
                compassTop = 72.dp,
                onReady = { h -> setupHeatLayer(h) }
            ) { h ->
                val hd = data ?: return@LibreMap
                val maxW = hd.cells.maxOfOrNull { it.w } ?: 1f
                val lnMax = kotlin.math.ln(1.0 + maxW)
                // En yoğun 8000 hücre yeter; fazlası hem yavaşlatır hem görünmez
                val cells = hd.cells.sortedByDescending { it.w }.take(8000).reversed()
                h.style.setData("heat", org.maplibre.geojson.FeatureCollection.fromFeatures(cells.map { c ->
                    org.maplibre.geojson.Feature.fromGeometry(org.maplibre.geojson.Point.fromLngLat(c.lon, c.lat)).apply {
                        addNumberProperty("w", kotlin.math.ln(1.0 + c.w) / lnMax)
                    }
                }))
                if (fitted != range && hd.cells.isNotEmpty()) {
                    fitted = range
                    val sorted = hd.cells.sortedByDescending { it.w }
                    val total = sorted.sumOf { it.w.toDouble() }
                    var acc = 0.0
                    val core = sorted.takeWhile { acc += it.w; acc - it.w < total * 0.97 }
                    h.map.fitTo(core.map { it.lat }, core.map { it.lon }, 120)
                }
                focus?.let { h.map.focus(it.lat, it.lon, 15.5); focus = null }
            }
            androidx.compose.material3.Surface(
                Modifier.align(Alignment.TopCenter).padding(12.dp),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 3.dp
            ) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ranges.forEachIndexed { i, (label, _) ->
                        FilterChip(
                            selected = range == i, onClick = { range = i }, label = { Text(label) },
                            border = null, shape = androidx.compose.foundation.shape.RoundedCornerShape(50)
                        )
                    }
                }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            if (!loading && d != null && d.cells.isEmpty()) {
                androidx.compose.material3.Surface(
                    Modifier.align(Alignment.Center),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface
                ) { Text(L("Bu aralıkta veri yok"), Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium) }
            }
        }

        if (d != null && hasTop) {
            androidx.compose.material3.Surface(
                Modifier.fillMaxSize().padding(top = mapH),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 8.dp
            ) {
                Column {
                    Text(
                        L("En çok vakit geçirdiğin yerler"),
                        Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
                    )
                    val maxW = d.top.maxOf { it.w }
                    LazyColumn(Modifier.fillMaxWidth()) {
                        itemsIndexed(d.top) { i, c ->
                            Column(
                                Modifier.fillMaxWidth().clickable { focus = LL(c.lat, c.lon) }
                                    .padding(horizontal = 20.dp, vertical = 10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("${i + 1}", Modifier.width(24.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                    Text(
                                        d.names[i] ?: String.format(TR, "%.4f, %.4f", c.lat, c.lon),
                                        Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                    Text("≈ " + fmtHours(c.w), style = MaterialTheme.typography.labelLarge)
                                }
                                androidx.compose.material3.LinearProgressIndicator(
                                    progress = { c.w / maxW },
                                    modifier = Modifier.fillMaxWidth().padding(start = 24.dp, top = 6.dp).height(4.dp),
                                    drawStopIndicator = {}
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Isı haritası, bulanık dairelerle çizilir. MapLibre'nin HeatmapLayer'ı ekran kartında
 * ayrı bir çizim yüzeyi açar ve bazı telefonlarda yerel kodda çöküyordu; dairelerde bu yok.
 * Renk ve opaklık "w" (0–1, orada geçen sürenin log ölçeği) ile artar.
 */
private fun setupHeatLayer(h: MapHandle) {
    h.style.setData("heat", emptyFc())
    h.style.addLayer(
        org.maplibre.android.style.layers.CircleLayer("heat", "heat").withProperties(
            P.circleRadius(E.interpolate(E.linear(), E.zoom(), E.stop(5, 3f), E.stop(10, 7f), E.stop(14, 16f), E.stop(17, 34f))),
            P.circleBlur(1f),
            P.circleColor(
                E.interpolate(
                    E.linear(), E.get("w"),
                    E.stop(0.0, E.rgb(37, 99, 235)),
                    E.stop(0.35, E.rgb(6, 182, 212)),
                    E.stop(0.55, E.rgb(34, 197, 94)),
                    E.stop(0.75, E.rgb(250, 204, 21)),
                    E.stop(1.0, E.rgb(239, 68, 68))
                )
            ),
            P.circleOpacity(E.interpolate(E.linear(), E.get("w"), E.stop(0.0, 0.18f), E.stop(1.0, 0.75f)))
        )
    )
}
