package com.roc.ui

import androidx.compose.material3.LinearProgressIndicator

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.roc.data.Home
import com.roc.data.LocationDb
import com.roc.data.NavBus
import com.roc.data.Note
import com.roc.data.Place
import com.roc.data.Pt
import com.roc.data.Seg
import com.roc.data.Stats
import com.roc.data.Timeline
import com.roc.data.TrackingState
import com.roc.data.match
import com.roc.service.TrackingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs

private class DayGroup(val date: LocalDate, val segs: List<Seg>, val distance: Double)

private class ViewData(
    val pts: List<Pt>,
    val groups: List<DayGroup>,
    val distance: Double,
    val places: List<Place>,
    val addresses: Map<Long, String>,
    val notes: List<Note> = emptyList(),
    /** Durak başlangıcı → "İlk kez" / "8 ay sonra" (sadece önemli dönüşlerde) */
    val tags: Map<Long, String> = emptyMap(),
) {
    fun noteFor(s: Seg.Stay): Note? = notes.firstOrNull { it.belongsTo(s.stop) }
    val stays get() = groups.flatMap { g -> g.segs.filterIsInstance<Seg.Stay>() }
    val segs get() = groups.flatMap { it.segs }
    val movingMs get() = groups.sumOf { g -> g.segs.filterIsInstance<Seg.Move>().sumOf { it.end - it.start } }
    val placeCount get() = stays.map { placeId(it.stop.lat, it.stop.lon, places) }.distinct().size
    fun label(s: Seg.Stay): String? = knownName(s.stop.lat, s.stop.lon, places) ?: addresses[s.stop.start]
    private val colors by lazy { assignColors(stays, places) }
    fun color(s: Seg.Stay): Color = colors[s.start] ?: placeColor(s.stop.lat, s.stop.lon, places)
}

private class LongPress(val lat: Double, val lon: Double, val place: Place?)

@Composable
fun DayScreen() {
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // Dönem: gün modu (epochDay) ya da aralık modu (rangeFrom >= 0)
    var epochDay by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var rangeFrom by rememberSaveable { mutableLongStateOf(-1L) }
    var rangeTo by rememberSaveable { mutableLongStateOf(-1L) }
    var dailyFrom by rememberSaveable { mutableIntStateOf(-1) }
    var dailyTo by rememberSaveable { mutableIntStateOf(-1) }
    val rangeMode = rangeFrom >= 0
    val date = LocalDate.ofEpochDay(epochDay)
    val today = LocalDate.now()
    // Bugün: zaman şeridi gece yarısından şu ana kadar (dakikada bir ilerler)
    var nowMin by remember { mutableLongStateOf(System.currentTimeMillis() / 60_000) }
    LaunchedEffect(date == today && !rangeMode) {
        while (date == today && !rangeMode) { kotlinx.coroutines.delay(60_000); nowMin = System.currentTimeMillis() / 60_000 }
    }
    val period = if (rangeMode) Period(rangeFrom, rangeTo, dailyFrom, dailyTo)
    else if (date == today) Period(date.startMs(), ((nowMin + 1) * 60_000).coerceIn(date.startMs() + 3_600_000L, date.plusDays(1).startMs()))
    else Period(date.startMs(), date.plusDays(1).startMs())
    val isToday = !rangeMode && date == today

    val lastFix by TrackingState.lastFix.collectAsState()
    val running by TrackingState.running.collectAsState()
    val moving by TrackingState.moving.collectAsState()
    val startTracking = rememberStartTracking()

    var data by remember { mutableStateOf<ViewData?>(null) }
    var loadedFor by remember { mutableStateOf<Any?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var fittedKey by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Seg?>(null) }
    var focus by remember { mutableStateOf<LL?>(null) }
    var cursor by remember { mutableFloatStateOf(1f) }      // gün şeridindeki konum (0–1, dönem boyunca)
    var cursorUsed by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var showRange by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var pickCompare by remember { mutableStateOf(false) }
    var headerMenu by remember { mutableStateOf(false) }
    var longPress by remember { mutableStateOf<LongPress?>(null) }
    var naming by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var editNote by remember { mutableStateOf<Pair<Seg.Stay, Note?>?>(null) }
    var compareDay by rememberSaveable { mutableLongStateOf(-1L) }
    var comparePts by remember { mutableStateOf<List<Pt>>(emptyList()) }
    var mapRef by remember { mutableStateOf<MapLibreMap?>(null) }
    val listState = rememberLazyListState()
    var scrollTo by remember { mutableStateOf<Seg?>(null) }
    var weekKm by remember { mutableStateOf<Map<LocalDate, Double>>(emptyMap()) }
    var confirmDelete by remember { mutableStateOf<Seg?>(null) }
    var tripsFor by remember { mutableStateOf<Seg.Move?>(null) }
    var stepsToday by remember { mutableIntStateOf(0) }

    fun resetView() { selected = null; cursorUsed = false; playing = false }
    fun openDay(d: LocalDate) {
        rangeFrom = -1; rangeTo = -1; dailyFrom = -1; dailyTo = -1
        epochDay = minOf(d.toEpochDay(), today.toEpochDay()); resetView(); compareDay = -1
    }

    val navDay by NavBus.openDay.collectAsState()
    LaunchedEffect(navDay) { navDay?.let { openDay(it); NavBus.openDay.value = null } }

    // ---- Veri ----
    val liveKey = if (isToday || (rangeMode && rangeTo > System.currentTimeMillis())) lastFix / 30_000 else 0L
    LaunchedEffect(period, liveKey, reload) {
        val old = data
        val base = withContext(Dispatchers.IO) {
            Home.load(ctx, db)
            val pts = db.between(period.from, period.to).let { raw ->
                if (!period.hasDaily) raw
                else raw.filter { val t = it.t.toLocalTime(); period.inWindow(t.hour * 60 + t.minute) }
            }
            val groups = pts.groupBy { Instant.ofEpochMilli(it.t).atZone(zone).toLocalDate() }
                .map { (d, list) -> DayGroup(d, if (period.hasDaily) Timeline.build(list) else extendToNow(d, Timeline.build(list)), Stats.pathDistance(list)) }
            val places = db.places()
            ViewData(pts, groups, groups.sumOf { it.distance }, places, old?.addresses ?: emptyMap(), db.notesBetween(period.from, period.to),
                if (groups.size > 3) emptyMap() else visitTags(db, groups.flatMap { it.segs }.filterIsInstance<Seg.Stay>(), places))
        }
        data = base; loadedFor = period
        if (!cursorUsed) {
            val last = base.pts.lastOrNull()?.t
            cursor = if (last == null) 1f else ((last - period.from).toFloat() / (period.to - period.from)).coerceIn(0f, 1f)
        }
        val missing = base.stays.filter { base.label(it) == null }.take(40)
        if (missing.isNotEmpty()) {
            val found = withContext(Dispatchers.IO) {
                missing.mapNotNull { s -> shortAddress(ctx, s.stop.lat, s.stop.lon)?.let { s.stop.start to it } }
            }
            if (found.isNotEmpty()) data = ViewData(base.pts, base.groups, base.distance, base.places, base.addresses + found, base.notes)
        }
    }
    LaunchedEffect(epochDay, liveKey / 10, rangeMode) {
        stepsToday = if (rangeMode) 0 else withContext(Dispatchers.IO) { db.steps(epochDay) }
    }
    // Hafta şeridi: seçili günün haftasındaki her günün km'si
    val weekStart = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    LaunchedEffect(weekStart, liveKey / 10) {
        weekKm = withContext(Dispatchers.IO) {
            (0 until 7).associate { i ->
                val d = weekStart.plusDays(i.toLong())
                d to if (d.isAfter(today)) -1.0 else Stats.pathDistance(db.between(d.startMs(), d.plusDays(1).startMs()))
            }
        }
    }
    LaunchedEffect(compareDay) {
        comparePts = if (compareDay < 0) emptyList() else withContext(Dispatchers.IO) {
            val cd = LocalDate.ofEpochDay(compareDay)
            db.between(cd.startMs(), cd.plusDays(1).startMs()).filter { it.acc <= 60f }
        }
        fittedKey = ""
    }
    val compareDist = remember(comparePts) { Stats.pathDistance(comparePts) }

    val d = data
    val pts = d?.pts.orEmpty()
    // Gün şeridindeki imlecin karşılık geldiği kayıt ve parça
    val cursorT = period.from + ((period.to - period.from) * cursor).toLong()
    val cursorPt: Pt? = if (pts.isEmpty()) null else {
        var lo = 0; var hi = pts.size - 1
        while (lo < hi) { val mid = (lo + hi) / 2; if (pts[mid].t < cursorT) lo = mid + 1 else hi = mid }
        if (lo > 0 && abs(pts[lo - 1].t - cursorT) < abs(pts[lo].t - cursorT)) pts[lo - 1] else pts[lo]
    }
    val cursorSeg = cursorPt?.let { cp -> d?.segs?.firstOrNull { cp.t in it.start..it.end } }
    // Durakta GPS titrer: imleç durağın içindeyse noktayı durağın merkezine sabitle
    fun posAt(t: Long): LL? {
        val seg = d?.segs?.firstOrNull { t in it.start..it.end }
        if (seg is Seg.Stay) return LL(seg.stop.lat, seg.stop.lon)
        return pts.minByOrNull { abs(it.t - t) }?.let { LL(it.lat, it.lon) }
    }
    val cursorPos = cursorPt?.let { posAt(it.t) }

    val primary = MaterialTheme.colorScheme.primary.toArgb()
    val surface = MaterialTheme.colorScheme.surface.toArgb()
    val lastKnown = remember { db.last() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fullH = constraints.maxHeight.toFloat()
        // En küçük hal: tutamak + başlık satırı + gün şeridi
        // En küçük hal = ölçülen başlık + gün şeridi yüksekliği (liste görünmesin)
        var headerH by remember { mutableIntStateOf(0) }
        var stripH by remember { mutableIntStateOf(0) }
        val peekPx = if (headerH > 0) headerH + stripH + with(density) { 9.dp.toPx() } else with(density) { 132.dp.toPx() }
        val anchors = floatArrayOf(with(density) { 96.dp.toPx() }, fullH * 0.5f, fullH - peekPx)
        val anchorsRef = rememberUpdatedState(anchors)
        val sheetTop = remember { Animatable(fullH - peekPx) }
        LaunchedEffect(peekPx) {
            // Kart en küçük haldeyse ölçülen yüksekliğe tam otur
            if (sheetTop.value > anchors[1] + 1) sheetTop.snapTo(anchors[2])
        }
        val visibleSheet = with(density) { (fullH - sheetTop.value).toDp() }
        // Haritanın görünen alanı: üstte hafta şeridi + düğmeler, altta kart
        fun visTop() = with(density) { (if (rangeMode) 64.dp else 150.dp).roundToPx() }
        fun visBottom() = (fullH - sheetTop.value).toInt().coerceAtLeast(0)
        fun snap(velocity: Float = 0f) {
            val v = sheetTop.value + velocity * 0.15f
            val target = anchorsRef.value.minBy { abs(it - v) }
            scope.launch { sheetTop.animateTo(target, spring(dampingRatio = 0.85f, stiffness = 500f)) }
        }

        // Liste ile kart birlikte: yukarı kaydırınca önce kart büyür, liste en üstteyken aşağı çekince kart küçülür
        val sheetScroll = remember {
            object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                    val a = anchorsRef.value
                    if (available.y < 0 && sheetTop.value > a[0]) {
                        val nv = (sheetTop.value + available.y).coerceAtLeast(a[0])
                        val used = nv - sheetTop.value
                        scope.launch { sheetTop.snapTo(nv) }
                        return Offset(0f, used)
                    }
                    return Offset.Zero
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                    val a = anchorsRef.value
                    if (available.y > 0 && source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) {
                        val nv = (sheetTop.value + available.y).coerceAtMost(a[2])
                        val used = nv - sheetTop.value
                        scope.launch { sheetTop.snapTo(nv) }
                        return Offset(0f, used)
                    }
                    return Offset.Zero
                }
                override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                    val a = anchorsRef.value
                    if (sheetTop.value > a[0] + 1 && sheetTop.value < a[2] - 1) { snap(available.y); return available }
                    return androidx.compose.ui.unit.Velocity.Zero
                }
            }
        }

        // ---------------- Harita (tam ekran) ----------------
        LibreMap(
            Modifier.fillMaxSize(),
            attributionBottom = visibleSheet + 6.dp,
            compassTop = 148.dp,
            onReady = { h -> setupDayLayers(h, primary, surface) },
            onClick = { h, p ->
                val pt = h.map.projection.toScreenLocation(p)
                val f = h.map.queryRenderedFeatures(pt, "stops").firstOrNull()
                val start = f?.getNumberProperty("start")?.toLong()
                val st = data?.stays?.firstOrNull { it.start == start }
                if (st != null) { selected = st; scrollTo = st; true } else false
            },
            onLongClick = { _, p ->
                val pl = data?.places?.match(p.latitude, p.longitude)
                longPress = LongPress(pl?.lat ?: p.latitude, pl?.lon ?: p.longitude, pl)
                true
            }
        ) { h ->
            val map = h.map
            mapRef = map
            val topPad = visTop()
            val bottomPad = visBottom()
            val st = h.style
            val vd = data
            val key = "${period.from}-${if (isToday) 0 else period.to}-${period.dailyFrom}-$compareDay"
            val sel = selected
            val moves = ArrayList<Feature>()
            val stops = ArrayList<Feature>()
            if (vd != null) for (sg in vd.segs) when (sg) {
                is Seg.Move -> {
                    val good = sg.pts.filter { it.acc <= 60f }.ifEmpty { sg.pts }
                    if (good.size >= 2) moves.add(Feature.fromGeometry(LineString.fromLngLats(good.map { Point.fromLngLat(it.lon, it.lat) })).apply {
                        addStringProperty("st", if (sel == null) "n" else if (sg == sel) "sel" else "dim")
                    })
                }
                is Seg.Stay -> stops.add(Feature.fromGeometry(Point.fromLngLat(sg.stop.lon, sg.stop.lat)).apply {
                    addNumberProperty("start", sg.start)
                    addStringProperty("st", if (sg == sel) "sel" else "n")
                    addStringProperty("color", hex(vd.color(sg).toArgb()))
                })
                else -> {}
            }
            st.setData("moves", FeatureCollection.fromFeatures(moves))
            st.setData("stops", FeatureCollection.fromFeatures(stops))
            st.setData("compare", if (comparePts.size >= 2) FeatureCollection.fromFeature(
                Feature.fromGeometry(LineString.fromLngLats(comparePts.map { Point.fromLngLat(it.lon, it.lat) }))
            ) else emptyFc())
            st.setData("cursor", cursorPos?.takeIf { pts.size >= 2 }?.let {
                FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)))
            } ?: emptyFc())

            if (vd != null && fittedKey != key) {
                fittedKey = key
                val good = vd.pts.filter { it.acc <= 60f }.ifEmpty { vd.pts } + comparePts
                val pad = with(density) { 48.dp.roundToPx() }
                if (good.isNotEmpty()) map.fitTo(good.map { it.lat }, good.map { it.lon }, pad, topPx = topPad + pad, bottomPx = bottomPad + pad)
                else if (lastKnown != null) map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lastKnown.lat, lastKnown.lon), 14.0))
            }
            focus?.let {
                map.animateCamera(CameraUpdateFactory.newCameraPosition(
                    org.maplibre.android.camera.CameraPosition.Builder().target(LatLng(it.lat, it.lon))
                        .zoom(maxOf(map.cameraPosition.zoom, 15.0)).padding(0.0, topPad.toDouble(), 0.0, bottomPad.toDouble()).build()
                ), 450)
                focus = null
            }
        }

        // ---------------- Üst: hafta şeridi ----------------
        if (!rangeMode) WeekStrip(
            weekStart = weekStart, selected = date, today = today, km = weekKm,
            onPick = { openDay(it) },
            onWeek = { delta -> openDay(date.plusWeeks(delta.toLong())) },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        )

        // Kayıt durumu + harita düğmeleri (şeridin altında)
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = if (rangeMode) 12.dp else 96.dp),
            verticalAlignment = Alignment.Top
        ) {
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface, shadowElevation = 3.dp) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(8.dp).clip(CircleShape).background(
                            if (!running) MaterialTheme.colorScheme.outline else if (moving) Color(0xFF22C55E) else Color(0xFFF59E0B)
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (running) L("Kayıtta") else L("Kayıt kapalı"), style = MaterialTheme.typography.labelLarge)
                    IconButton(onClick = { if (running) TrackingService.stop(ctx) else startTracking() }, modifier = Modifier.size(40.dp)) {
                        Icon(if (running) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (running) L("Durdur") else L("Başlat"), Modifier.size(20.dp))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 3.dp) {
                Column {
                    IconButton(onClick = {
                        val p = (if (isToday) pts.lastOrNull() else null) ?: db.last()
                        if (p != null) focus = LL(p.lat, p.lon)
                    }, modifier = Modifier.size(44.dp)) { Icon(Icons.Outlined.MyLocation, L("Son konumuma git"), Modifier.size(22.dp)) }
                    if (pts.isNotEmpty()) {
                        HorizontalDivider(Modifier.width(28.dp).align(Alignment.CenterHorizontally), color = MaterialTheme.colorScheme.outlineVariant)
                        IconButton(onClick = { fittedKey = ""; selected = null; reload++ }, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Outlined.CenterFocusWeak, L("Tüm rotayı göster"), Modifier.size(22.dp))
                        }
                    }
                }
            }
        }

        // İmleç etiketi (gün şeridinde gezinirken)
        val here = cursorPt?.let { cp ->
            when (val seg = cursorSeg) {
                is Seg.Stay -> d?.label(seg) ?: "Durakta"
                is Seg.Move -> { val kmh = (cp.speed * 3.6f).toInt(); if (kmh >= 3) L("Yolda · %1\$s km/sa", kmh) else L("Yolda") }
                is Seg.Gap -> L("Kayıt yok")
                else -> null
            }
        }
        if (cursorUsed && here != null && cursorPt != null) {
            Surface(
                Modifier.align(Alignment.TopCenter).offset { IntOffset(0, (sheetTop.value - with(density) { 52.dp.toPx() }).toInt()) },
                shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.inverseSurface, shadowElevation = 3.dp
            ) {
                Text(
                    (if ((d?.groups?.size ?: 0) > 1) fmtDateTime(cursorPt.t) else fmtTime(cursorPt.t)) + "  ·  " + here,
                    Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.inverseOnSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        // Karşılaştırma açıklaması
        if (compareDay >= 0 && !rangeMode) {
            Surface(
                Modifier.align(Alignment.TopStart).offset { IntOffset(with(density) { 12.dp.roundToPx() }, (sheetTop.value - with(density) { 70.dp.toPx() }).toInt()) },
                shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 3.dp
            ) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.padding(vertical = 6.dp)) {
                        LegendLine(MaterialTheme.colorScheme.primary, DateTimeFormatter.ofPattern("d MMM", TR).format(date), d?.let { fmtDistance(it.distance) } ?: "")
                        LegendLine(Color(COMPARE_COLOR), DateTimeFormatter.ofPattern("d MMM", TR).format(LocalDate.ofEpochDay(compareDay)),
                            if (comparePts.isEmpty()) L("kayıt yok") else fmtDistance(compareDist))
                    }
                    IconButton(onClick = { compareDay = -1 }) { Icon(Icons.Filled.Close, L("Karşılaştırmayı kapat"), Modifier.size(18.dp)) }
                }
            }
        }

        // ---------------- Alt sayfa ----------------
        Surface(
            Modifier.fillMaxWidth().height(with(density) { (fullH - sheetTop.value).coerceAtLeast(0f).toDp() })
                .offset { IntOffset(0, sheetTop.value.toInt()) },
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 10.dp
        ) {
            Column(Modifier.fillMaxSize().pointerInput(rangeMode, epochDay) {
                // Kartı sağa/sola kaydır: önceki/sonraki gün
                var acc = 0f
                detectHorizontalDragGestures(onDragStart = { acc = 0f }, onDragEnd = {
                    if (!rangeMode) {
                        if (acc > 90.dp.toPx()) openDay(date.minusDays(1))
                        else if (acc < -90.dp.toPx() && date < today) openDay(date.plusDays(1))
                    }
                }) { c, dx -> acc += dx; c.consume() }
            }.pointerInput(Unit) {
                // Kartı her yerinden yukarı/aşağı çek (liste kendi kaydırmasını önce alır)
                var vel = 0f
                detectVerticalDragGestures(onDragEnd = { snap(vel) }, onDragCancel = { snap() }) { c, dy ->
                    c.consume(); vel = dy * 60f
                    val a = anchorsRef.value
                    scope.launch { sheetTop.snapTo((sheetTop.value + dy).coerceIn(a[0], a[2])) }
                }
            }.nestedScroll(sheetScroll)) {
                // Sürüklenebilir üst kısım: tutamak + başlık + özet
                Column(
                    Modifier.fillMaxWidth().onSizeChanged { headerH = it.height }.clickable(interactionSource = null, indication = null) {
                        // Dokununca kademe değiştir: kapalı ↔ yarım
                        val a = anchorsRef.value
                        scope.launch { sheetTop.animateTo(if (sheetTop.value > a[1] + 10) a[1] else a[2]) }
                    }
                ) {
                    Box(
                        Modifier.padding(top = 6.dp, bottom = 2.dp).align(Alignment.CenterHorizontally)
                            .size(width = 36.dp, height = 4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant)
                    )
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 0.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (rangeMode) {
                            Column(Modifier.weight(1f).clickable { showRange = true }) {
                                Text(
                                    if (period.hasDaily) DateTimeFormatter.ofPattern("d MMM", TR).format(Instant.ofEpochMilli(period.from).atZone(zone)) +
                                        " – " + DateTimeFormatter.ofPattern("d MMM", TR).format(Instant.ofEpochMilli(period.to - 1).atZone(zone))
                                    else fmtDateTime(period.from) + " → " + fmtDateTime(period.to),
                                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (period.hasDaily) L("Her gün %1\$s–%2\$s", fmtMinute(period.dailyFrom), fmtMinute(period.dailyTo)) else L("Zaman aralığı"),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { openDay(today) }) { Icon(Icons.Filled.Close, L("Aralığı kapat")) }
                        } else {
                            Row(
                                Modifier.clip(RoundedCornerShape(10.dp)).clickable { pickDate = true }.padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    when (date) { today -> L("Bugün"); today.minusDays(1) -> L("Dün"); else -> DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM EEE" else "d MMM yyyy", TR).format(date) },
                                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1
                                )
                                Icon(Icons.Filled.ArrowDropDown, L("Takvimden gün seç"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.weight(1f))
                        }
                        if (d != null && d.segs.any { it is Seg.Move }) IconButton(onClick = { playing = !playing }) {
                            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) L("Durdur") else L("Günü oynat"),
                                tint = MaterialTheme.colorScheme.primary)
                        }
                        Box {
                            IconButton(onClick = { headerMenu = true }) { Icon(Icons.Outlined.MoreVert, L("Diğer")) }
                            DropdownMenu(headerMenu, { headerMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text(L("Zaman aralığı seç")) },
                                    leadingIcon = { Icon(Icons.Outlined.DateRange, null) },
                                    onClick = { headerMenu = false; showRange = true }
                                )
                                if (!rangeMode) DropdownMenuItem(
                                    text = { Text(L("Başka bir günle karşılaştır")) },
                                    leadingIcon = { Icon(Icons.Outlined.CompareArrows, null) },
                                    onClick = { headerMenu = false; pickCompare = true }
                                )
                                DropdownMenuItem(
                                    text = { Text(L("1 yıl önce bugün")) },
                                    leadingIcon = { Icon(Icons.Outlined.History, null) },
                                    onClick = { headerMenu = false; openDay((if (rangeMode) today else date).minusYears(1)) }
                                )
                                if (!isToday) DropdownMenuItem(
                                    text = { Text(L("Bugüne dön")) },
                                    leadingIcon = { Icon(Icons.Outlined.Today, null) },
                                    onClick = { headerMenu = false; openDay(today) }
                                )
                            }
                        }
                    }
                    // Günün özeti: 3 kutu
                    if (d != null && d.segs.isNotEmpty()) Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MiniStat(fmtDistance(d.distance), L("yol"), Modifier.weight(1f))
                        MiniStat(L("%1\$s yer", d.placeCount), if (stepsToday > 0) String.format(TR, L("%,d adım"), stepsToday) else L("durak"), Modifier.weight(1f))
                        MiniStat(fmtDuration(d.movingMs), L("yolda"), Modifier.weight(1f))
                    }
                }

                if (d == null) return@Column
                if (d.segs.isEmpty() && loadedFor != period) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(24.dp)); return@Column
                }
                if (d.segs.isEmpty()) {
                    EmptyDay(isToday = isToday, running = running, lastTime = pts.lastOrNull()?.t, onStart = startTracking, onPickDay = { pickDate = true })
                    return@Column
                }

                val scrub: (Float) -> Unit = { v ->
                        cursor = v; cursorUsed = true
                        val m = mapRef
                        val t = period.from + ((period.to - period.from) * v).toLong()
                        val p = posAt(t)
                        if (m != null && p != null) {
                            // Durakta yakın, yolda hıza göre geniş
                            val seg = d.segs.firstOrNull { t in it.start..it.end }
                            val near = pts.minByOrNull { abs(it.t - t) }
                            val zoom = when (seg) {
                                is Seg.Stay -> 16.0
                                is Seg.Move -> {
                                    // ±90 sn ortalama hız (anlık sıçramalar zoom'u oynatmasın), yolun ortalamasından aşağı düşmesin
                                    val win = seg.pts.filter { abs(it.t - t) <= 90_000 && it.speed > 0f }
                                    val local = if (win.isNotEmpty()) win.map { it.speed }.average() * 3.6 else (near?.speed ?: 0f) * 3.6
                                    val avg = seg.distance / ((seg.end - seg.start).coerceAtLeast(1) / 1000.0) * 3.6
                                    val kmh = maxOf(local, avg * 0.7)
                                    // Sürekli ölçek: hız iki katına çıkınca bir seviye uzaklaş
                                    (13.5 - kotlin.math.log2((kmh / 6.0).coerceAtLeast(1.0))).coerceIn(8.5, 13.5)
                                }
                                else -> m.cameraPosition.zoom
                            }
                            val same = cursorPos == p && abs(m.cameraPosition.zoom - zoom) < 0.2
                            if (!same) m.easeCamera(
                                CameraUpdateFactory.newCameraPosition(
                                    org.maplibre.android.camera.CameraPosition.Builder().target(LatLng(p.lat, p.lon)).zoom(zoom)
                                        .padding(0.0, visTop().toDouble(), 0.0, visBottom().toDouble()).build()
                                ), if (playing) 260 else 300
                            )
                        }
                    }
                val scrubNow by rememberUpdatedState(scrub)
                // Oynatma: yolculuklar hızlı ileri, duraklar kısa bir anda geçilir
                LaunchedEffect(playing, period) {
                    if (!playing) return@LaunchedEffect
                    val span = (period.to - period.from).toFloat()
                    val first = pts.firstOrNull()?.t ?: return@LaunchedEffect
                    val last = pts.last().t
                    var t = period.from + (span * cursor).toLong()
                    if (t >= last - 60_000 || t < first) t = first
                    while (playing && t < last) {
                        val seg = d.segs.firstOrNull { t >= it.start && t < it.end }
                        t = when (seg) {
                            is Seg.Move -> t + maxOf(12_000L, (seg.end - seg.start) / 120)   // yol en fazla ~30 sn
                            is Seg.Stay -> if (seg.end - t > 20 * 60_000L) t + (seg.end - seg.start) / 6 else seg.end
                            else -> d.segs.firstOrNull { it.start > t }?.start ?: last
                        }.coerceAtMost(last)
                        scrubNow(((t - period.from) / span).coerceIn(0f, 1f))
                        kotlinx.coroutines.delay(if (seg is Seg.Move) 250 else 400)
                    }
                    playing = false
                }
                // 24 saatlik gün şeridi (kaydırıcı görevi de görür)
                DayStrip(
                    data = d, period = period, cursor = cursor, showCursor = pts.size >= 2,
                    hourLabels = !rangeMode,
                    onCursor = { v -> playing = false; scrub(v) },
                    onEnd = { if (cursorSeg != null) scrollTo = cursorSeg },
                    modifier = Modifier.padding(horizontal = 16.dp).onSizeChanged { stripH = it.height }
                )
                HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                LaunchedEffect(scrollTo) {
                    val target = scrollTo ?: return@LaunchedEffect
                    var i = 0
                    for (g in d.groups) {
                        if (d.groups.size > 1) i++
                        val k = g.segs.indexOf(target)
                        if (k >= 0) { listState.animateScrollToItem(i + k); break }
                        i += g.segs.size
                    }
                    scrollTo = null
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState) {
                    for (g in d.groups) {
                        if (d.groups.size > 1) item(key = "h" + g.date) {
                            Row(
                                Modifier.fillMaxWidth().clickable { openDay(g.date) }.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(DateTimeFormatter.ofPattern("d MMMM, EEEE", TR).format(g.date), Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(fmtDistance(g.distance), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        for (s in g.segs) item(key = "${g.date}-${s.start}-${s::class.simpleName}") {
                            TimelineRow(
                                s, d,
                                isSelected = s == selected || (cursorUsed && selected == null && s == cursorSeg),
                                showActions = s == selected,
                                onClick = {
                                    selected = if (selected == s) null else s
                                    when (s) {
                                        is Seg.Stay -> focus = LL(s.stop.lat, s.stop.lon)
                                        is Seg.Move -> s.pts.getOrNull(s.pts.size / 2)?.let { focus = LL(it.lat, it.lon) }
                                        else -> {}
                                    }
                                },
                                onName = { st -> naming = st.stop.lat to st.stop.lon },
                                onNote = { st -> editNote = st to d.noteFor(st) },
                                onVisits = { st ->
                                    val pl = d.places.match(st.stop.lat, st.stop.lon)
                                    longPress = LongPress(pl?.lat ?: st.stop.lat, pl?.lon ?: st.stop.lon, pl)
                                },
                                onDelete = { confirmDelete = it },
                                onTrips = { tripsFor = it }
                            )
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    // ---------------- Pencereler ----------------
    if (pickDate) DayPickerDialog(initial = date, onPick = { openDay(it); pickDate = false }, onDismiss = { pickDate = false })
    if (pickCompare) DayPickerDialog(
        initial = date.minusWeeks(1),
        onPick = { compareDay = it.toEpochDay(); pickCompare = false },
        onDismiss = { pickCompare = false }
    )
    editNote?.let { (stay, note) ->
        NoteDialog(
            initial = note?.text ?: "", canDelete = note != null,
            initialCapsule = note?.capsule ?: false,
            onSave = { text, capsule ->
                editNote = null
                scope.launch {
                    withContext(Dispatchers.IO) {
                        db.saveNote(Note(note?.id ?: 0, stay.start, stay.end, stay.stop.lat, stay.stop.lon, data?.label(stay), text,
                            capsule = capsule, delivered = false, created = note?.created ?: 0))
                    }
                    reload++
                }
            },
            onDelete = { editNote = null; if (note != null) scope.launch { withContext(Dispatchers.IO) { db.deleteNote(note.id) }; reload++ } },
            onDismiss = { editNote = null }
        )
    }
    confirmDelete?.let { sg ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(if (sg is Seg.Stay) L("Bu durak silinsin mi?") else "Bu yolculuk silinsin mi?") },
            text = { Text(L("%1\$s – %2\$s arasındaki konum kayıtları kalıcı olarak silinecek.", fmtTime(sg.start), fmtTime(sg.end))) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null; selected = null
                    scope.launch { withContext(Dispatchers.IO) { db.deleteBetween(sg.start, sg.end) }; reload++ }
                }) { Text(L("Sil"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(L("Vazgeç")) } }
        )
    }
    tripsFor?.let { mv ->
        val segs = data?.segs.orEmpty()
        val i = segs.indexOf(mv)
        val from = segs.subList(0, maxOf(i, 0)).lastOrNull { it is Seg.Stay } as? Seg.Stay
        val to = segs.drop(i + 1).firstOrNull { it is Seg.Stay } as? Seg.Stay
        val places = data?.places.orEmpty()
        if (from == null || to == null) { tripsFor = null } else TripsSheet(
            fromId = placeId(from.stop.lat, from.stop.lon, places), toId = placeId(to.stop.lat, to.stop.lon, places),
            fromName = data?.label(from) ?: L("Durak"), toName = data?.label(to) ?: L("Durak"),
            onOpenDay = { day -> tripsFor = null; openDay(day) },
            onDismiss = { tripsFor = null }
        )
    }
    if (showRange) RangeDialog(
        initial = if (rangeMode) period else null,
        onApply = { p -> rangeFrom = p.from; rangeTo = p.to; dailyFrom = p.dailyFrom; dailyTo = p.dailyTo; resetView(); showRange = false },
        onDismiss = { showRange = false }
    )
    longPress?.let { lp ->
        VisitsSheet(
            lp.lat, lp.lon, lp.place,
            onOpenDay = { day -> longPress = null; openDay(day) },
            onName = { naming = lp.lat to lp.lon; longPress = null },
            onDeletePlace = { pl -> longPress = null; scope.launch { withContext(Dispatchers.IO) { db.deletePlace(pl.id) }; reload++ } },
            onDismiss = { longPress = null }
        )
    }
    naming?.let { (lat, lon) ->
        NameDialog(
            onSave = { name -> naming = null; scope.launch { withContext(Dispatchers.IO) { db.addPlace(name, lat, lon) }; reload++ } },
            onDismiss = { naming = null }
        )
    }
}

/** Haftanın 7 günü, altlarında km; dokun = o gün, yana kaydır = önceki/sonraki hafta. */
@Composable
private fun WeekStrip(
    weekStart: LocalDate, selected: LocalDate, today: LocalDate, km: Map<LocalDate, Double>,
    onPick: (LocalDate) -> Unit, onWeek: (Int) -> Unit, modifier: Modifier = Modifier,
) {
    val week by rememberUpdatedState(onWeek)
    Surface(
        modifier.fillMaxWidth().pointerInput(Unit) {
            var acc = 0f
            detectHorizontalDragGestures(onDragStart = { acc = 0f }, onDragEnd = {
                if (acc > 80) week(-1) else if (acc < -80) week(1)
            }) { c, dx -> c.consume(); acc += dx }
        },
        shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f), shadowElevation = 3.dp
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            for (i in 0 until 7) {
                val day = weekStart.plusDays(i.toLong())
                val isSel = day == selected
                val future = day.isAfter(today)
                val k = km[day]
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                        .background(if (isSel) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .clickable(enabled = !future) { onPick(day) }
                        .padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val fg = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    val muted = if (isSel) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                    Text(DateTimeFormatter.ofPattern("EEE", TR).format(day), style = MaterialTheme.typography.labelSmall, color = muted)
                    Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                        color = if (future) muted.copy(alpha = 0.4f) else fg)
                    Text(
                        when { k == null || k < 0 -> " "; k < 50 -> "·"; k < 10_000 -> fmtDistance(k); else -> fmtDistanceShort(k) },

                        style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1
                    )
                }
            }
        }
    }
}

/** 24 saatlik gün şeridi: yerler renkli blok, yolculuklar ince çizgi; dokun/sürükle = imleç. */
@Composable
private fun DayStrip(
    data: ViewData, period: Period, cursor: Float, showCursor: Boolean, hourLabels: Boolean,
    onCursor: (Float) -> Unit, onEnd: () -> Unit, modifier: Modifier = Modifier,
) {
    val move by rememberUpdatedState(onCursor)
    val cur by rememberUpdatedState(cursor)
    val end by rememberUpdatedState(onEnd)
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val cursorColor = MaterialTheme.colorScheme.onSurface
    val span = (period.to - period.from).toFloat()
    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(34.dp)
                .pointerInput(Unit) {
                    detectTapGestures { o -> move((o.x / size.width).coerceIn(0f, 1f)); end() }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(onDragEnd = { end() }) { c, _ ->
                        c.consume(); move((c.position.x / size.width).coerceIn(0f, 1f))
                    }
                }
        ) {
            val r = 8.dp.toPx()
            drawRoundRect(track, size = size, cornerRadius = CornerRadius(r))
            val w = size.width
            fun x(t: Long) = ((t - period.from) / span * w).coerceIn(0f, w)
            for (s in data.segs) when (s) {
                is Seg.Stay -> {
                    val x0 = x(s.start); val x1 = maxOf(x(s.end), x0 + 2.dp.toPx())
                    drawRoundRect(data.color(s), Offset(x0, 0f), Size(x1 - x0, size.height), CornerRadius(3.dp.toPx()))
                }
                is Seg.Move -> drawLine(MOVE_COLOR.copy(alpha = 0.7f), Offset(x(s.start), size.height / 2), Offset(x(s.end), size.height / 2), 4.dp.toPx(), StrokeCap.Round)
                else -> {}
            }
            if (showCursor) {
                val cx = cursor * w
                drawLine(cursorColor, Offset(cx, -2f), Offset(cx, size.height + 2f), 3.dp.toPx(), StrokeCap.Round)
            }
        }
        if (hourLabels) Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            // Tam gün: 00–24; süren gün: 00 … şimdi
            val full = period.to - period.from >= 86_000_000L
            val labels = if (full) listOf("00", "06", "12", "18", "24")
                else (0..4).map { i -> fmtTime(period.from + (period.to - period.from) * i / 4) }.let { l -> listOf("00") + l.drop(1).dropLast(1).map { it.take(2) } + l.last() }
            for (h in labels) Text(h, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TimelineRow(
    s: Seg, d: ViewData, isSelected: Boolean, showActions: Boolean,
    onClick: () -> Unit, onName: (Seg.Stay) -> Unit, onNote: (Seg.Stay) -> Unit, onVisits: (Seg.Stay) -> Unit,
    onDelete: (Seg) -> Unit = {}, onTrips: (Seg.Move) -> Unit = {},
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val bg = if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f) else Color.Transparent
    when (s) {
        is Seg.Stay -> {
            val place = d.places.match(s.stop.lat, s.stop.lon)
            val label = d.label(s)
            var menu by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().background(bg).clickable { onClick(); if (showActions) menu = true }.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(d.color(s)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            label ?: L("Adres alınıyor…"), style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (place != null || label == L("Ev")) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (label == null) muted else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${fmtTime(s.start)} – ${fmtTime(s.end)}", style = MaterialTheme.typography.bodySmall, color = muted)
                            d.tags[s.start]?.let { tag ->
                                Text(tag, Modifier.padding(start = 8.dp).clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 1.dp),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    Text(fmtDuration(s.stop.durationMs), style = MaterialTheme.typography.labelLarge, color = muted)
                    Box {
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text(if (d.noteFor(s) == null) L("Not ekle") else L("Notu düzenle")) }, onClick = { menu = false; onNote(s) })
                            DropdownMenuItem(text = { Text(L("Burada ne zaman bulundum?")) }, onClick = { menu = false; onVisits(s) })
                            if (place == null && label != L("Ev") && label != L("İş")) DropdownMenuItem(text = { Text(L("Bu yere isim ver")) }, onClick = { menu = false; onName(s) })
                            DropdownMenuItem(text = { Text(L("Bu durağı sil"), color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onDelete(s) })
                        }
                    }
                }
                val note = d.noteFor(s)
                if (note != null) Surface(
                    Modifier.padding(start = 24.dp, top = 6.dp).clickable { onNote(s) },
                    shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                ) {
                    Text(note.text, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic)
                }
            }
        }
        is Seg.Move -> { var menu by remember { mutableStateOf(false) }; Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).background(bg).clickable { onClick(); if (showActions) menu = true }.padding(start = 21.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(2.dp).height(28.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)))
            Spacer(Modifier.width(12.dp))
            // Ulaşım türü (ortalama hızdan tahmin)
            val kmh = s.distance / ((s.end - s.start).coerceAtLeast(1) / 3_600_000.0) / 1000
            Icon(if (kmh < 7) Icons.AutoMirrored.Filled.DirectionsWalk else Icons.Filled.DirectionsCar, null, Modifier.size(16.dp), tint = muted)
            Spacer(Modifier.width(8.dp))
            Text("${fmtDistance(s.distance)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = muted)
            Text(fmtDuration(s.end - s.start), style = MaterialTheme.typography.labelMedium, color = muted)
            Box {
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(L("Bu yolun diğer seferleri")) }, onClick = { menu = false; onTrips(s) })
                    DropdownMenuItem(text = { Text(L("Bu yolculuğu sil"), color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onDelete(s) })
                }
            }
        } }
        is Seg.Gap -> Text(
            L("Kayıt yok · %1\$s – %2\$s", fmtTime(s.start), fmtTime(s.end)),
            Modifier.fillMaxWidth().padding(start = 44.dp, top = 4.dp, bottom = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = muted.copy(alpha = 0.7f)
        )
    }
}

@Composable
private fun ActionChip(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
    }
}

private const val COMPARE_COLOR = 0xFFF97316.toInt()

@Composable
private fun LegendLine(color: Color, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Box(Modifier.size(width = 14.dp, height = 4.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
        Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EmptyDay(isToday: Boolean, running: Boolean, lastTime: Long?, onStart: () -> Unit, onPickDay: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.DirectionsWalk, null, Modifier.size(26.dp))
        }
        Spacer(Modifier.height(12.dp))
        when {
            isToday && !running -> {
                Text(L("Kayıt kapalı"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(L("Başlatınca gün boyunca nerelere gittiğin burada sırayla listelenir."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(14.dp))
                Button(onClick = onStart) { Text(L("Kaydı başlat")) }
            }
            isToday -> {
                Text(L("Henüz hareket yok"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(L("Kayıt açık. Yola çıktığında ya da bir yerde 10 dakikadan uzun kaldığında burada görünecek.") +
                    (lastTime?.let { L("\nSon konum: %1\$s", fmtTime(it)) } ?: ""),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            else -> {
                Text(L("Bu dönemde kayıt yok"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onPickDay) { Text(L("Takvimden gün seç")) }
            }
        }
    }
}

data class LL(val lat: Double, val lon: Double)

/** Günlük haritasının katmanları: karşılaştırma, beyaz kenarlı rota, renkli duraklar, imleç. */
private fun setupDayLayers(h: MapHandle, primary: Int, surface: Int) {
    val st = h.style
    for (id in listOf("compare", "moves", "stops", "cursor")) st.setData(id, emptyFc())
    val round = arrayOf(PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND))
    st.addLayer(LineLayer("compare-casing", "compare").withProperties(*round, PropertyFactory.lineColor(hex(surface)), PropertyFactory.lineWidth(7f)))
    st.addLayer(LineLayer("compare-line", "compare").withProperties(*round, PropertyFactory.lineColor(hex(COMPARE_COLOR)), PropertyFactory.lineWidth(4f)))
    st.addLayer(LineLayer("moves-casing", "moves").withProperties(*round,
        PropertyFactory.lineColor(hex(surface)),
        PropertyFactory.lineWidth(Expression.match(Expression.get("st"), Expression.literal(8f), Expression.stop("sel", 11f), Expression.stop("dim", 0f)))))
    st.addLayer(LineLayer("moves-line", "moves").withProperties(*round,
        PropertyFactory.lineColor(hex(primary)),
        PropertyFactory.lineOpacity(Expression.match(Expression.get("st"), Expression.literal(1f), Expression.stop("dim", 0.35f))),
        PropertyFactory.lineWidth(Expression.match(Expression.get("st"), Expression.literal(5f), Expression.stop("sel", 7f)))))
    st.addLayer(CircleLayer("stops", "stops").withProperties(
        PropertyFactory.circleColor(Expression.toColor(Expression.get("color"))),
        PropertyFactory.circleStrokeColor(hex(surface)),
        PropertyFactory.circleStrokeWidth(2.5f),
        PropertyFactory.circleRadius(Expression.match(Expression.get("st"), Expression.literal(7f), Expression.stop("sel", 11f)))))
    st.addLayer(CircleLayer("cursor", "cursor").withProperties(
        PropertyFactory.circleColor(hex(primary)),
        PropertyFactory.circleStrokeColor("#FFFFFF"),
        PropertyFactory.circleStrokeWidth(3f),
        PropertyFactory.circleRadius(9f)))
}


@Composable
private fun MiniStat(value: String, label: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}


/**
 * Önemli dönüşler: her yerin kendi ritmine göre. Ev, İş ve 30 dk'dan kısa duraklar etiketlenmez.
 * "İlk kez" sadece en az 60 günlük kayıt varsa söylenir (yoksa her yer "ilk" görünürdü).
 */
private fun visitTags(db: com.roc.data.LocationDb, stays: List<Seg.Stay>, places: List<Place>): Map<Long, String> {
    val history = db.firstTime()?.let { System.currentTimeMillis() - it } ?: 0L
    val out = HashMap<Long, String>()
    for (s in stays) {
        val st = s.stop
        if (st.durationMs < 30 * 60_000L) continue
        if (com.roc.data.Home.near(st.lat, st.lon) || com.roc.data.Home.nearWork(st.lat, st.lon)) continue
        val past = com.roc.data.Timeline.visits(db.near(st.lat, st.lon, 150.0).filter { it.t < st.start - 30 * 60_000L })
            .filter { it.second - it.first >= 10 * 60_000L }
        if (past.isEmpty()) { if (history > 60L * 86_400_000L) out[s.start] = L("İlk kez"); continue }
        val gap = st.start - past.last().second
        val days = gap / 86_400_000L
        if (days < 30) continue
        // Yerin olağan aralığı (ziyaretler arası ortanca); seyrek gelinen yerde bile 3 katı aşılmalı
        val gaps = past.zipWithNext { a, b -> b.first - a.second }.sorted()
        val usual = gaps.getOrNull(gaps.size / 2) ?: 0L
        if (usual > 0 && gap < usual * 3) continue
        out[s.start] = when {
            days >= 365 -> L("%1\$s yıl sonra", days / 365)
            days >= 60 -> L("%1\$s ay sonra", days / 30)
            else -> L("%1\$s gün sonra", days)
        }
    }
    return out
}
