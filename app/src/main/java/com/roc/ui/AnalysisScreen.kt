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
import com.roc.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

private class Card(val title: String, val icon: ImageVector)
private val cards = listOf(
    Card("Bugün", Icons.Outlined.Today), Card("Bu hafta", Icons.Outlined.DateRange),
    Card("Bu ay", Icons.Outlined.CalendarMonth), Card("Rutin", Icons.Outlined.Schedule),
    Card("Yerler", Icons.Outlined.Place), Card("Isı haritası", Icons.Outlined.Map),
    Card("Notlar", Icons.Outlined.EditNote),
)

/** Analiz: özet kartları; dokununca ayrıntı sayfası açılır. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalysisScreen() {
    var page by rememberSaveable { mutableIntStateOf(-1) }
    if (page >= 0) {
        BackHandler { page = -1 }
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(cards[page].title, fontWeight = FontWeight.SemiBold) },
                navigationIcon = { IconButton(onClick = { page = -1 }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri") } },
                windowInsets = WindowInsets(0)
            )
            Box(Modifier.weight(1f)) {
                when (page) {
                    0 -> DayRingScreen(); 1 -> SummaryScreen(); 2 -> MonthScreen(); 3 -> RoutineScreen()
                    4 -> PlacesScreen(); 5 -> HeatScreen(); else -> NotesScreen()
                }
            }
        }
        return
    }
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    var sum by remember { mutableStateOf<List<Pair<String, String?>>?>(null) }
    LaunchedEffect(Unit) {
        sum = withContext(Dispatchers.IO) { runCatching { summaries(ctx, db) }.getOrNull() }
    }
    val s = sum
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Analiz", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
        // İlk iki kart geniş, kalanlar ikişerli
        SummaryCard(0, s, Modifier.fillMaxWidth()) { page = it }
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
    val todayS = fmtDistance(km(today)) to "${countPlaces(tStays.map { it.stop })} yer · ${fmtDuration(tMove)} yolda" +
        (db.steps(today.toEpochDay()).takeIf { it > 0 }?.let { String.format(TR, " · %,d adım", it) } ?: "")

    val monday = today.minusDays(today.dayOfWeek.value - 1L)
    val week = generateSequence(monday) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()
    val wKm = week.sumOf { km(it) }
    val prevKm = Stats.pathDistance(db.between(monday.minusWeeks(1).startMs(), monday.startMs()))
    val drive = Insights.driving(week.flatMap { days[it]?.second.orEmpty() })
    val weekS = fmtDistance(wKm) to (if (drive.trips > 0) "${fmtDuration(drive.drivingMs)} sürüş · " else "") +
        (if (prevKm > 1000) { val p = ((wKm - prevKm) / prevKm * 100).toInt(); "geçen haftaya göre " + (if (p >= 0) "+%$p" else "-%${-p}") } else "${week.count { km(it) > 100 }} aktif gün")

    val ym = YearMonth.now()
    val mDays = generateSequence(ym.atDay(1)) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()
    val mKm = mDays.sumOf { km(it) }
    val best = mDays.maxByOrNull { km(it) }
    val monthS = fmtDistance(mKm) to (best?.takeIf { km(it) > 100 }?.let { "en uzun gün " + java.time.format.DateTimeFormatter.ofPattern("d MMM", TR).format(it) + " · " + fmtDistance(km(it)) } ?: "${mDays.count { km(it) > 100 }} aktif gün")

    val kind: (Double, Double) -> Insights.Kind = { la, lo -> when { Home.near(la, lo) -> Insights.Kind.HOME; Home.nearWork(la, lo) -> Insights.Kind.WORK; else -> Insights.Kind.OTHER } }
    val rs = (1L..28L).mapNotNull { d -> days[today.minusDays(d)]?.let { Insights.routine(today.minusDays(d), it.second, kind) } }
    val arr = rs.mapNotNull { it.workArrive }.map { Insights.minuteOfDay(it) }
    val lv = rs.mapNotNull { it.workLeave }.map { Insights.minuteOfDay(it) }
    val com = rs.mapNotNull { it.commuteMorningMs }
    val routineS = if (arr.isEmpty()) ("İş yeri yok" to "Tanınınca varış/çıkış saatlerin burada")
        else ("${fmtMinute(arr.average().toInt())} → ${lv.takeIf { it.isNotEmpty() }?.let { fmtMinute(it.average().toInt()) } ?: "–"}") to
            ("ortalama işe varış → çıkış" + (com.takeIf { it.isNotEmpty() }?.let { " · yol ${fmtDuration(it.average().toLong())}" } ?: ""))

    val stays = days.values.flatMap { it.second }.filterIsInstance<Seg.Stay>()
    val top = stays.filter { !Home.near(it.stop.lat, it.stop.lon) }.groupBy { placeId(it.stop.lat, it.stop.lon, places) }
        .maxByOrNull { (_, l) -> l.sumOf { it.stop.durationMs } }?.value?.first()?.stop
    val placesS = "${countPlaces(stays.map { it.stop })} yer" to ("son 30 gün" + (top?.let { s -> knownName(s.lat, s.lon, places)?.let { " · en çok: $it" } } ?: ""))

    val heatS = "30 gün" to "En çok vakit geçirdiğin yerler haritada"
    val notes = db.notesBetween(0, Long.MAX_VALUE)
    val notesS = "${notes.size} not" to (notes.count { it.capsule && !it.delivered }.takeIf { it > 0 }?.let { "$it zaman kapsülü bekliyor" }
        ?: notes.maxByOrNull { it.start }?.text?.take(40))
    return listOf(todayS, weekS, monthS, routineS, placesS, heatS, notesS)
}
