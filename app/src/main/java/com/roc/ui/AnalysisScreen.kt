package com.roc.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.roc.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

private class Card(val title: String, val icon: ImageVector)
private val cards = listOf(
    Card(L("Bugün"), Icons.Outlined.Today), Card(L("Bu hafta"), Icons.Outlined.DateRange),
    Card(L("Bu ay"), Icons.Outlined.CalendarMonth), Card(L("Rutin"), Icons.Outlined.Schedule),
    Card(L("Yerler"), Icons.Outlined.Place), Card(L("Isı haritası"), Icons.Outlined.Map),
    Card(L("Notlar"), Icons.Outlined.EditNote), Card(L("Mesai defteri"), Icons.Outlined.WorkHistory),
)

/** Analiz: özet kartları; dokununca ayrıntı sayfası açılır. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalysisScreen() {
    var page by rememberSaveable { mutableIntStateOf(-1) }
    val navPage by NavBus.openAnalysis.collectAsState()
    LaunchedEffect(navPage) { navPage?.let { page = it; NavBus.openAnalysis.value = null } }
    if (page >= 0) {
        BackHandler { page = -1 }
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(cards[page].title, fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = { page = -1 }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, L("Geri")) } },
                windowInsets = WindowInsets(0)
            )
            Box(Modifier.weight(1f)) {
                when (page) {
                    0 -> DayRingScreen(); 1 -> SummaryScreen(); 2 -> MonthScreen(); 3 -> RoutineScreen()
                    4 -> PlacesScreen(); 5 -> HeatScreen(); 6 -> NotesScreen(); else -> ShiftScreen()
                }
            }
        }
        return
    }
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    // Önce son hesaplanan değerler (anında), sonra arka planda güncel hali
    val cache = remember { ctx.getSharedPreferences("cache", android.content.Context.MODE_PRIVATE) }
    var sum by remember { mutableStateOf(cache.getString("analysis", null)?.let(::decodeSums)) }
    LaunchedEffect(Unit) {
        val fresh = withContext(Dispatchers.IO) { runCatching { summaries(ctx, db) }.getOrNull() }
        if (fresh != null) { sum = fresh; cache.edit().putString("analysis", encodeSums(fresh)).apply() }
    }
    val s = sum
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(L("Analiz"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
        AnalysisSearch(db)
        // İlk iki kart geniş, kalanlar ikişerli
        SummaryCard(0, s, Modifier.fillMaxWidth()) { page = it }
        SummaryCard(7, s, Modifier.fillMaxWidth()) { page = it }
        for (row in listOf(1 to 2, 3 to 4, 5 to 6)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SummaryCard(row.first, s, Modifier.weight(1f)) { page = it }
            SummaryCard(row.second, s, Modifier.weight(1f)) { page = it }
        }
    }
}

@Composable
private fun SummaryCard(i: Int, s: List<Pair<String, String?>>?, modifier: Modifier, onOpen: (Int) -> Unit) {
    val c = cards[i]
    ElevatedCard(modifier.clickable { onOpen(i) }, colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(14.dp).heightIn(min = 92.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(c.icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text("  " + c.title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            val v = s?.getOrNull(i)
            Text(v?.first ?: "…", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            v?.second?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

private fun summaries(ctx: android.content.Context, db: LocationDb): List<Pair<String, String?>> {
    Home.load(ctx, db)
    val places = db.places()
    val today = LocalDate.now()
    // Son 30 gün (kartların çoğu buradan)
    val days = (0L until 30L).map { today.minusDays(it) }.associateWith { daySegs(db, it) }
    fun km(d: LocalDate) = days[d]?.let { Stats.pathDistance(it.first) } ?: Stats.pathDistance(db.between(d.startMs(), d.plusDays(1).startMs()))
    val tSegs = days[today]!!.second
    val tStays = tSegs.filterIsInstance<Seg.Stay>()
    val tMove = tSegs.filterIsInstance<Seg.Move>().sumOf { it.end - it.start }
    val todayS = fmtDistance(km(today)) to L("%1\$s yer · %2\$s yolda", countPlaces(tStays.map { it.stop }), fmtDuration(tMove)) +
        (db.steps(today.toEpochDay()).takeIf { it > 0 }?.let { String.format(TR, L(" · %,d adım"), it) } ?: "")

    val monday = today.minusDays(today.dayOfWeek.value - 1L)
    val week = generateSequence(monday) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()
    val wKm = week.sumOf { km(it) }
    val prevKm = Stats.pathDistance(db.between(monday.minusWeeks(1).startMs(), monday.startMs()))
    val drive = Insights.driving(week.flatMap { days[it]?.second.orEmpty() })
    val weekS = fmtDistance(wKm) to (if (drive.trips > 0) L("%1\$s sürüş · ", fmtDuration(drive.drivingMs)) else "") +
        (if (prevKm > 1000) { val p = ((wKm - prevKm) / prevKm * 100).toInt(); L("geçen haftaya göre ") + (if (p >= 0) "+%$p" else "-%${-p}") } else L("%1\$s aktif gün", week.count { km(it) > 100 }))

    val ym = YearMonth.now()
    val mDays = generateSequence(ym.atDay(1)) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()
    val mKm = mDays.sumOf { km(it) }
    val best = mDays.maxByOrNull { km(it) }
    val monthS = fmtDistance(mKm) to (best?.takeIf { km(it) > 100 }?.let { L("en uzun gün ") + java.time.format.DateTimeFormatter.ofPattern("d MMM", TR).format(it) + " · " + fmtDistance(km(it)) } ?: L("%1\$s aktif gün", mDays.count { km(it) > 100 }))

    val kind: (Double, Double) -> Insights.Kind = { la, lo -> when { Home.near(la, lo) -> Insights.Kind.HOME; Home.nearWork(la, lo) -> Insights.Kind.WORK; else -> Insights.Kind.OTHER } }
    val rs = (1L..28L).mapNotNull { d -> days[today.minusDays(d)]?.let { Insights.routine(today.minusDays(d), it.second, kind) } }
    val arr = rs.mapNotNull { it.workArrive }.map { Insights.minuteOfDay(it) }
    val lv = rs.mapNotNull { it.workLeave }.map { Insights.minuteOfDay(it) }
    val com = rs.mapNotNull { it.commuteMorningMs }
    val routineS = if (arr.isEmpty()) (L("İş yeri yok") to L("Tanınınca varış/çıkış saatlerin burada"))
        else ("${fmtMinute(arr.average().toInt())} → ${lv.takeIf { it.isNotEmpty() }?.let { fmtMinute(it.average().toInt()) } ?: "–"}") to
            (L("ortalama işe varış → çıkış") + (com.takeIf { it.isNotEmpty() }?.let { L(" · yol %1\$s", fmtDuration(it.average().toLong())) } ?: ""))

    val stays = days.values.flatMap { it.second }.filterIsInstance<Seg.Stay>()
    val top = stays.filter { !Home.near(it.stop.lat, it.stop.lon) }.groupBy { placeId(it.stop.lat, it.stop.lon, places) }
        .maxByOrNull { (_, l) -> l.sumOf { it.stop.durationMs } }?.value?.first()?.stop
    val placesS = L("%1\$s yer", countPlaces(stays.map { it.stop })) to (L("son 30 gün") + (top?.let { s -> knownName(s.lat, s.lon, places)?.let { L(" · en çok: %1\$s", it) } } ?: ""))

    val heatS = L("30 gün") to L("En çok vakit geçirdiğin yerler haritada")
    val notes = db.notesBetween(0, Long.MAX_VALUE)
    val notesS = L("%1\$s not", notes.size) to (notes.count { it.capsule && !it.delivered }.takeIf { it > 0 }?.let { L("%1\$s zaman kapsülü bekliyor", it) }
        ?: notes.maxByOrNull { it.start }?.text?.take(40))
    val wm = loadMonth(ctx, db, YearMonth.now())
    val shiftS = (if (wm.isEmpty()) L("Kayıt yok") else fmtDuration(wm.sumOf { it.netMs })) to
        (if (wm.isEmpty()) L("İş'e gidince kendiliğinden dolar") else L("bu ay · %1\$s fazla mesai", fmtDuration(wm.sumOf { it.overtimeMs })) +
            (wm.count { it.overtimeMs >= 15 * 60_000L && it.reason.isEmpty() }.takeIf { it > 0 }?.let { " · " + L("%1\$s neden eksik", it) } ?: ""))
    return listOf(todayS, weekS, monthS, routineS, placesS, heatS, notesS, shiftS)
}

private fun encodeSums(l: List<Pair<String, String?>>) = l.joinToString("\u0001") { it.first + "\u0002" + (it.second ?: "") }
private fun decodeSums(s: String): List<Pair<String, String?>>? = runCatching {
    s.split("\u0001").map { val p = it.split("\u0002"); p[0] to p.getOrNull(1)?.ifEmpty { null } }
}.getOrNull()?.takeIf { it.size == 8 }

/** Arama: tarih ("14.03.2026", "14 mart") → o günü açar; diğer metinler notlarda aranır. */
@Composable
private fun AnalysisSearch(db: LocationDb) {
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Note>>(emptyList()) }
    val day = remember(q) { parseDay(q) }
    LaunchedEffect(q) {
        kotlinx.coroutines.delay(250)
        results = if (q.trim().length < 2 || day != null) emptyList() else withContext(Dispatchers.IO) { db.searchNotes(q.trim()).take(20) }
    }
    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(16.dp),
        placeholder = { Text(L("Not ya da tarih ara (ör. 14.03.2026)")) },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Outlined.Close, "Temizle") } })
    if (day != null) ListItem(
        headlineContent = { Text(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy EEEE", TR).format(day)) },
        supportingContent = { Text(L("Bu günü aç")) },
        leadingContent = { Icon(Icons.Outlined.Today, null) },
        modifier = Modifier.clickable { NavBus.openDay.value = day; q = "" })
    for (n in results) ListItem(
        headlineContent = { Text(n.text, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(listOfNotNull(n.label, java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", TR)
            .format(java.time.Instant.ofEpochMilli(n.start).atZone(zone))).joinToString(" · ")) },
        leadingContent = { Icon(Icons.Outlined.EditNote, null) },
        modifier = Modifier.clickable { NavBus.openDay.value = java.time.Instant.ofEpochMilli(n.start).atZone(zone).toLocalDate(); q = "" })
    if (q.trim().length >= 2 && day == null && results.isEmpty()) Text(L("Sonuç yok"), Modifier.padding(8.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun parseDay(q: String): LocalDate? {
    val t = q.trim().lowercase(TR)
    if (t.isEmpty()) return null
    when (t) { L("bugün"), "today" -> return LocalDate.now(); L("dün"), "yesterday" -> return LocalDate.now().minusDays(1) }
    val y = LocalDate.now().year
    for (p in listOf("d.M.yyyy", "d/M/yyyy", "yyyy-M-d", "d MMMM yyyy", "d MMM yyyy")) runCatching {
        return LocalDate.parse(t, java.time.format.DateTimeFormatter.ofPattern(p, TR))
    }
    for (p in listOf("d.M", "d MMMM", "d MMM")) runCatching {
        return LocalDate.parse("$t $y".replace(". ", ".").let { if (p == "d.M") "$t.$y" else "$t $y" },
            java.time.format.DateTimeFormatter.ofPattern(if (p == "d.M") "d.M.yyyy" else "$p yyyy", TR))
    }
    return null
}
