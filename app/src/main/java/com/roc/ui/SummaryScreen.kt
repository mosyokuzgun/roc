package com.roc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.roc.data.LocationDb
import com.roc.data.Stats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

private class WeekData(
    val dailyKm: List<Double>,
    val totalM: Double,
    val prevTotalM: Double,
    val newPlaces: Int,
    val places: Int,
    val activeDays: Int,
    val firstWeek: Boolean,
    val hasData: Boolean,
    val driving: com.roc.data.Insights.Driving,
    val steps: Int,
)

private val dayLabels get() = weekdayShort()

@Composable
fun SummaryScreen() {
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val weekStart = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(offset.toLong())
    val weekEnd = weekStart.plusDays(7)
    var data by remember { mutableStateOf<WeekData?>(null) }

    LaunchedEffect(offset) {
        data = withContext(Dispatchers.IO) {
            val from = weekStart.startMs()
            val to = weekEnd.startMs()
            val days = (0 until 7).map { i ->
                val d = weekStart.plusDays(i.toLong())
                db.between(d.startMs(), d.plusDays(1).startMs())
            }
            val daily = days.map { Stats.pathDistance(it) }
            val prev = Stats.pathDistance(db.between(weekStart.minusWeeks(1).startMs(), from))
            val first = db.firstTime()
            val active = days.count { it.isNotEmpty() }
            WeekData(
                dailyKm = daily.map { it / 1000 },
                totalM = daily.sum(),
                prevTotalM = prev,
                newPlaces = db.newPlaces(from, to),
                places = com.roc.data.countPlaces(days.flatMap { com.roc.data.Timeline.build(it) }.filterIsInstance<com.roc.data.Seg.Stay>().map { it.stop }),
                activeDays = active,
                firstWeek = first != null && first >= from,
                hasData = active > 0,
                driving = days.map { com.roc.data.Timeline.build(it) }.flatten()
                    .let { com.roc.data.Insights.driving(it) },
                steps = db.stepsBetween(weekStart.toEpochDay(), weekEnd.toEpochDay()),
            )
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { offset++ }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, L("Önceki hafta")) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    when (offset) { 0 -> L("Bu hafta"); 1 -> L("Geçen hafta"); else -> L("%1\$s hafta önce", offset) },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
                )
                val f = DateTimeFormatter.ofPattern("d MMMM", TR)
                Text(
                    f.format(weekStart) + " – " + f.format(weekEnd.minusDays(1)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { offset-- }, enabled = offset > 0) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, L("Sonraki hafta"))
            }
        }

        val d = data ?: return@Column
        if (!d.hasData || (d.totalM < 50 && d.activeDays <= 1)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(L("Bu hafta için kayıt yok"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    L("Kayıt açık kaldıkça mesafe, yeni yerler ve günlük grafik burada oluşur."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            return@Column
        }

        // Büyük mesafe kartı
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Text(L("Toplam yol"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(
                    fmtDistance(d.totalM),
                    style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                val change = when {
                    d.prevTotalM < 100 && d.totalM < 100 -> null
                    d.prevTotalM < 100 -> L("Geçen hafta neredeyse hiç yol yoktu")
                    else -> {
                        val pct = ((d.totalM - d.prevTotalM) / d.prevTotalM * 100).roundToInt()
                        when {
                            pct > 0 -> L("Geçen haftaya göre %%%1\$s daha fazla", pct)
                            pct < 0 -> L("Geçen haftaya göre %%%1\$s daha az", -pct)
                            else -> L("Geçen haftayla aynı")
                        }
                    }
                }
                if (change != null) Text(change, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard(L("Durulan yer"), d.places.toString(), Modifier.weight(1f), sub = L("farklı"))
            // İlk haftada her yer "yeni" olduğu için aynı sayıyı iki kez göstermeyelim
            if (!d.firstWeek) StatCard(L("Yeni yer"), d.newPlaces.toString(), Modifier.weight(1f), sub = L("ilk kez"))
            StatCard(L("Aktif gün"), "${d.activeDays}/7", Modifier.weight(1f))
        }

        // Sürüş ve adımlar
        if (d.driving.trips > 0 || d.steps > 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (d.driving.trips > 0) {
                StatCard(L("Sürüş"), fmtDuration(d.driving.drivingMs), Modifier.weight(1f), sub = "${d.driving.trips} yolculuk")
                StatCard(L("En yüksek hız"), "${d.driving.maxKmh} km/sa", Modifier.weight(1f))
                StatCard(L("En uzun"), fmtDistance(d.driving.longestM), Modifier.weight(1f))
            }
            if (d.driving.trips == 0 && d.steps > 0) StatCard(L("Adım"), String.format(TR, "%,d", d.steps), Modifier.weight(1f))
        }
        if (d.driving.trips > 0 && d.steps > 0) Text(String.format(TR, L("%,d adım"), d.steps),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        // Günlük mesafe grafiği
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(L("Günlük mesafe"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                val maxKm = (d.dailyKm.maxOrNull() ?: 0.0).coerceAtLeast(1.0)
                val bar = MaterialTheme.colorScheme.primary
                val track = MaterialTheme.colorScheme.surfaceContainerHighest
                val todayIdx = if (offset == 0) LocalDate.now().dayOfWeek.value - 1 else -1
                Row(Modifier.fillMaxWidth()) {
                    d.dailyKm.forEach { km ->
                        Text(
                            if (km < 0.05) "" else if (km < 10) String.format(TR, "%.1f", km) else km.roundToInt().toString(),
                            Modifier.weight(1f), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Canvas(Modifier.fillMaxWidth().height(140.dp)) {
                    val slot = size.width / 7
                    val bw = slot * 0.55f
                    d.dailyKm.forEachIndexed { i, km ->
                        val x = slot * i + (slot - bw) / 2
                        drawRoundRect(track, Offset(x, 0f), Size(bw, size.height), CornerRadius(bw / 3))
                        val h = (km / maxKm).toFloat() * size.height
                        if (h > 0f) drawRoundRect(
                            if (i == todayIdx) bar else bar.copy(alpha = 0.75f),
                            Offset(x, size.height - h), Size(bw, h), CornerRadius(bw / 3)
                        )
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    dayLabels.forEachIndexed { i, l ->
                        Text(
                            l, Modifier.weight(1f), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (i == todayIdx) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        if (d.hasData) {
            val best = d.dailyKm.withIndex().maxBy { it.value }
            if (best.value > 0.1) {
                val dayName = DateTimeFormatter.ofPattern("EEEE", TR).format(weekStart.plusDays(best.index.toLong()))
                Text(
                    L("En hareketli gün: %1\$s · %2\$s", dayName, fmtDistance(best.value * 1000)),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Text(L("Bu hafta için kayıt yok."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
    }
}
