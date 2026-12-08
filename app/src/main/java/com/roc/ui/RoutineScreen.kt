package com.roc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.roc.data.Home
import com.roc.data.Insights
import com.roc.data.LocationDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

private class RoutineData(
    val hasWork: Boolean,
    val avgArrive: Int?, val avgLeave: Int?, val avgWorkMs: Long?,
    val byWeekday: List<LongArray>,          // Pzt..Paz: ev, iş, dışarı, yol (ortalama ms)
    val commute: List<Triple<LocalDate, Long?, Long?>>, // hafta başı, sabah ort., akşam ort.
)

/** Rutin: ortalama işe varış/çıkış, işe gidiş süresi eğilimi, haftanın günlerine göre zaman dağılımı (son 4 hafta). */
@Composable
fun RoutineScreen() {
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    var data by remember { mutableStateOf<RoutineData?>(null) }
    LaunchedEffect(Unit) {
        data = withContext(Dispatchers.IO) {
            Home.load(ctx, db)
            val today = LocalDate.now()
            val days = (1L..28L).map { today.minusDays(it) }
            val kind: (Double, Double) -> Insights.Kind = { la, lo ->
                when { Home.near(la, lo) -> Insights.Kind.HOME; Home.nearWork(la, lo) -> Insights.Kind.WORK; else -> Insights.Kind.OTHER }
            }
            val rs = days.map { d -> Insights.routine(d, daySegs(db, d).second, kind) }
            val workDays = rs.filter { it.workArrive != null }
            val by = (1..7).map { dow ->
                val l = rs.filter { it.date.dayOfWeek.value == dow && it.homeMs + it.workMs + it.otherMs + it.movingMs > 3_600_000L }
                val n = l.size.coerceAtLeast(1)
                longArrayOf(l.sumOf { it.homeMs } / n, l.sumOf { it.workMs } / n, l.sumOf { it.otherMs } / n, l.sumOf { it.movingMs } / n)
            }
            val weeks = rs.groupBy { it.date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }.toSortedMap()
            val commute = weeks.map { (w, l) ->
                Triple(w, l.mapNotNull { it.commuteMorningMs }.takeIf { it.isNotEmpty() }?.average()?.toLong(),
                    l.mapNotNull { it.commuteEveningMs }.takeIf { it.isNotEmpty() }?.average()?.toLong())
            }
            RoutineData(
                Home.work != null,
                workDays.map { Insights.minuteOfDay(it.workArrive!!) }.takeIf { it.isNotEmpty() }?.average()?.toInt(),
                workDays.mapNotNull { it.workLeave?.let { l -> Insights.minuteOfDay(l) } }.takeIf { it.isNotEmpty() }?.average()?.toInt(),
                workDays.map { it.workMs }.takeIf { it.isNotEmpty() }?.average()?.toLong(),
                by, commute
            )
        }
    }
    val d = data
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Text(L("Son 4 hafta · kayıtlı günlerin ortalaması"), Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (d == null) { LinearProgressIndicator(Modifier.fillMaxWidth()); return@Column }
        if (!d.hasWork) Text(L("İş yerin henüz tanınmadı. Hafta içi gündüz düzenli kaldığın bir yer olunca kendiliğinden \"İş\" olarak işaretlenir. İstersen bir durağa \"İş\" diye isim de verebilirsin."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard(L("Ort. işe varış"), d.avgArrive?.let { fmtMinute(it) } ?: "–", Modifier.weight(1f))
                StatCard(L("Ort. işten çıkış"), d.avgLeave?.let { fmtMinute(it) } ?: "–", Modifier.weight(1f))
                StatCard(L("İşte"), d.avgWorkMs?.let { fmtDuration(it) } ?: "–", Modifier.weight(1f), sub = L("gün başına"))
            }
            Text(L("İşe gidiş süresi"), Modifier.padding(top = 18.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            for ((w, m, e) in d.commute) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(java.time.format.DateTimeFormatter.ofPattern("d MMM", TR).format(w) + " haftası", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(L("sabah %1\$s · akşam %2\$s", m?.let { fmtDuration(it) } ?: "–", e?.let { fmtDuration(it) } ?: "–"),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Haftanın günlerine göre dağılım
        Text(L("Günlerin nasıl geçiyor"), Modifier.padding(top = 18.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        val colors = listOf(HOME_COLOR, WORK_COLOR, androidx.compose.ui.graphics.Color(0xFFFBBF24), MOVE_COLOR)
        val track = MaterialTheme.colorScheme.surfaceContainerHighest
        val names = weekdayShort()
        d.byWeekday.forEachIndexed { i, a ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(names[i], Modifier.width(36.dp), style = MaterialTheme.typography.labelMedium)
                Canvas(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(4.dp))) {
                    drawRect(track)
                    var x = 0f
                    a.forEachIndexed { k, ms -> val w = ms / 86_400_000f * size.width; drawRect(colors[k], Offset(x, 0f), Size(w, size.height)); x += w }
                }
            }
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(L("Ev"), L("İş"), L("Dışarı"), L("Yol")).forEachIndexed { k, n ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(colors[k]))
                    Text(" $n", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
