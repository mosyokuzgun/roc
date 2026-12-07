package com.roc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.roc.data.LocationDb
import com.roc.data.NavBus
import com.roc.data.Stats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.math.ln

private class MonthData(val km: Map<LocalDate, Double>, val total: Double, val active: Int, val places: Int, val steps: Int, val yearKm: List<Double>)

/** Ay görünümü: günler km'ye göre renkli takvim + ay ve yıl toplamları. */
@Composable
fun MonthScreen() {
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    var ym by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val month = YearMonth.parse(ym)
    val today = LocalDate.now()
    var data by remember { mutableStateOf<MonthData?>(null) }
    LaunchedEffect(ym) {
        data = null
        data = withContext(Dispatchers.IO) {
            val stays = ArrayList<com.roc.data.Stop>()
            val km = (1..month.lengthOfMonth()).associate { i ->
                val d = month.atDay(i)
                d to if (d.isAfter(today)) 0.0 else {
                    val p = db.between(d.startMs(), d.plusDays(1).startMs())
                    com.roc.data.Timeline.build(p).forEach { if (it is com.roc.data.Seg.Stay) stays += it.stop }
                    Stats.pathDistance(p)
                }
            }
            val from = month.atDay(1).startMs(); val to = month.plusMonths(1).atDay(1).startMs()
            // Yılın ayları (geçen ayların toplamı, hızlı olsun diye ayda bir sorgu)
            val yearKm = (1..12).map { m ->
                val y = YearMonth.of(month.year, m)
                if (y.isAfter(YearMonth.now())) 0.0
                else if (y == month) km.values.sum()
                else Stats.pathDistance(db.between(y.atDay(1).startMs(), y.plusMonths(1).atDay(1).startMs()))
            }
            MonthData(km, km.values.sum(), km.values.count { it > 100 }, com.roc.data.countPlaces(stays),
                db.stepsBetween(month.atDay(1).toEpochDay(), month.plusMonths(1).atDay(1).toEpochDay()), yearKm)
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { ym = month.minusMonths(1).toString() }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Önceki ay") }
            Text(DateTimeFormatter.ofPattern("MMMM yyyy", TR).format(month).replaceFirstChar { it.uppercase(TR) },
                Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            IconButton(onClick = { ym = month.plusMonths(1).toString() }, enabled = month < YearMonth.now()) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Sonraki ay")
            }
        }
        val d = data
        if (d == null) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 24.dp)); return@Column }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("Yol", fmtDistance(d.total), Modifier.weight(1f))
            StatCard("Aktif gün", "${d.active}", Modifier.weight(1f))
            StatCard("Yer", "${d.places}", Modifier.weight(1f))
        }
        if (d.steps > 0) Text(String.format(TR, "%,d adım", d.steps), Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Takvim
        val maxKm = (d.km.values.maxOrNull() ?: 1.0).coerceAtLeast(1000.0)
        val base = MaterialTheme.colorScheme.primary
        val empty = MaterialTheme.colorScheme.surfaceContainerHigh
        Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp)) {
            for (n in listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")) Text(n, Modifier.weight(1f), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val lead = month.atDay(1).dayOfWeek.value - 1
        val cells = lead + month.lengthOfMonth()
        for (row in 0 until (cells + 6) / 7) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (col in 0 until 7) {
                val idx = row * 7 + col - lead + 1
                if (idx < 1 || idx > month.lengthOfMonth()) { Spacer(Modifier.weight(1f).aspectRatio(1f)); continue }
                val day = month.atDay(idx)
                val km = d.km[day] ?: 0.0
                val a = if (km < 100) 0f else (ln(1 + km / 1000) / ln(1 + maxKm / 1000)).toFloat().coerceIn(0.15f, 1f)
                Column(
                    Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (a == 0f) empty else base.copy(alpha = a))
                        .clickable(enabled = !day.isAfter(today)) { NavBus.openDay.value = day },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    val fg = if (a > 0.55f) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    Text("$idx", style = MaterialTheme.typography.labelLarge, fontWeight = if (day == today) FontWeight.Bold else FontWeight.Normal, color = fg)
                    if (km >= 100) Text(if (km < 10_000) String.format(TR, "%.1f", km / 1000) else "${(km / 1000).toInt()}",
                        style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.8f))
                }
            }
        }
        // Yıl
        Text("${month.year} · ${fmtDistance(d.yearKm.sum())}", Modifier.padding(top = 18.dp, bottom = 6.dp),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        val track = MaterialTheme.colorScheme.surfaceContainerHighest
        val ymax = (d.yearKm.maxOrNull() ?: 1.0).coerceAtLeast(1.0)
        Canvas(Modifier.fillMaxWidth().height(90.dp)) {
            val slot = size.width / 12; val bw = slot * 0.6f
            d.yearKm.forEachIndexed { i, v ->
                val x = slot * i + (slot - bw) / 2
                drawRoundRect(track, Offset(x, 0f), Size(bw, size.height), CornerRadius(bw / 3))
                val h = (v / ymax).toFloat() * size.height
                if (h > 0) drawRoundRect(if (i + 1 == month.monthValue) base else base.copy(alpha = 0.55f), Offset(x, size.height - h), Size(bw, h), CornerRadius(bw / 3))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            for (m in listOf("O", "Ş", "M", "N", "M", "H", "T", "A", "E", "E", "K", "A")) Text(m, Modifier.weight(1f), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(24.dp))
    }
}
