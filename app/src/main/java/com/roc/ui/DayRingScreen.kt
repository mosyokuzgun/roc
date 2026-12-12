package com.roc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.roc.data.Home
import com.roc.data.LocationDb
import com.roc.data.NavBus
import com.roc.data.Seg
import com.roc.data.Stats
import com.roc.data.Timeline
import com.roc.data.match
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private class RingData(
    val segs: List<Seg>, val dayStart: Long, val km: Double, val places: Int, val movingMs: Long,
    val colors: Map<Long, Color>, val names: Map<Long, String>,
    val legend: List<Triple<String, Long, Color>>, val firstOut: Pair<String, Long>?, val lastIn: Pair<String, Long>?,
)

/** Gün halkası: 24 saatin nerede geçtiği, evden ilk çıkış / eve son dönüş, yer yer toplam süre. */
@Composable
fun DayRingScreen() {
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    var epochDay by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    val date = LocalDate.ofEpochDay(epochDay)
    val today = LocalDate.now()
    var data by remember { mutableStateOf<RingData?>(null) }

    LaunchedEffect(epochDay) {
        data = withContext(Dispatchers.IO) {
            Home.load(ctx, db)
            val from = date.startMs()
            val pts = db.between(from, date.plusDays(1).startMs())
            val segs = extendToNow(date, Timeline.build(pts))
            val places = db.places()
            val stays = segs.filterIsInstance<Seg.Stay>()
            val colors = HashMap<Long, Color>(); val names = HashMap<Long, String>()
            val totals = LinkedHashMap<String, Pair<String, Long>>()   // id -> (ad, süre)
            val idColor = HashMap<String, Color>()
            val assigned = assignColors(stays, places)
            for (s in stays) {
                val id = placeId(s.stop.lat, s.stop.lon, places)
                val c = assigned[s.start] ?: placeColor(s.stop.lat, s.stop.lon, places)
                val name = knownName(s.stop.lat, s.stop.lon, places)
                    ?: totals[id]?.first ?: shortAddress(ctx, s.stop.lat, s.stop.lon) ?: L("Bilinmeyen yer")
                colors[s.start] = c; names[s.start] = name; idColor[id] = c
                totals[id] = name to ((totals[id]?.second ?: 0L) + s.stop.durationMs)
            }
            val moving = segs.filterIsInstance<Seg.Move>().sumOf { it.end - it.start }
            val legend = totals.entries.map { (id, v) -> Triple(v.first, v.second, idColor[id]!!) }.sortedByDescending { it.second } +
                (if (moving > 0) listOf(Triple(L("Yolda"), moving, MOVE_COLOR)) else emptyList())
            val homeStays = stays.filter { names[it.start] == L("Ev") }
            val firstOut = homeStays.firstOrNull { it != stays.last() }?.let { L("Evden ilk çıkış") to it.end }
                ?: stays.firstOrNull()?.takeIf { stays.size > 1 }?.let { L("İlk çıkış") to it.end }
            // Sağ kart her zaman ne anlattığını söyler
            val lastSeg = segs.lastOrNull()
            val lastStay = stays.lastOrNull()
            // "~" ile başlayan etiket: süregelen durum, saat "…'dan beri" diye gösterilir
            val lastIn = when {
                date == today && lastSeg is Seg.Move -> "~" + L("Yolda") to lastSeg.start
                date == today && lastStay != null && names[lastStay.start] != L("Ev") ->
                    "~" + L("Şu an · %1\$s", names[lastStay.start] ?: "") to lastStay.start
                stays.size < 2 -> null
                lastStay != null && names[lastStay.start] == L("Ev") -> L("Eve dönüş") to lastStay.start
                lastStay != null -> L("Son durak · %1\$s", names[lastStay.start] ?: "") to lastStay.start
                else -> null
            }
            RingData(segs, from, Stats.pathDistance(pts), totals.size, moving, colors, names, legend, firstOut, lastIn)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { epochDay-- }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, L("Önceki gün")) }
            Column(Modifier.weight(1f).clickable { NavBus.openDay.value = date }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(when (date) { today -> L("Bugün"); today.minusDays(1) -> L("Dün"); else -> DateTimeFormatter.ofPattern("d MMMM", TR).format(date) },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(DateTimeFormatter.ofPattern("d MMMM EEEE", TR).format(date), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { epochDay++ }, enabled = date < today) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, L("Sonraki gün")) }
        }
        val d = data ?: return@Column
        if (d.segs.isEmpty()) {
            Text(L("Bu gün için kayıt yok."), Modifier.padding(vertical = 40.dp).align(Alignment.CenterHorizontally),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        // Halka
        val track = MaterialTheme.colorScheme.surfaceContainerHighest
        val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
        Box(Modifier.size(260.dp).align(Alignment.CenterHorizontally).padding(top = 8.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(14.dp)) {
                val thick = 28.dp.toPx()
                val inset = thick / 2
                val arcSize = Size(size.width - thick, size.height - thick)
                val tl = Offset(inset, inset)
                drawArc(track, 0f, 360f, false, tl, arcSize, style = Stroke(thick))
                val day = 86_400_000f
                for (s in d.segs) {
                    val a = -90f + (s.start - d.dayStart) / day * 360f
                    val sw = ((s.end - s.start) / day * 360f).coerceAtLeast(0.8f)
                    when (s) {
                        is Seg.Stay -> drawArc(d.colors[s.start] ?: HOME_COLOR, a, sw, false, tl, arcSize, style = Stroke(thick))
                        is Seg.Move -> drawArc(MOVE_COLOR, a, sw, false, tl, arcSize, style = Stroke(8.dp.toPx()))
                        else -> {}
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(fmtDistance(d.km), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(L("%1\$s yer · %2\$s yolda", d.places, fmtDuration(d.movingMs)), style = MaterialTheme.typography.bodySmall, color = labelColor)
            }
            Text("00", Modifier.align(Alignment.TopCenter), style = MaterialTheme.typography.labelSmall, color = labelColor)
            Text("12", Modifier.align(Alignment.BottomCenter), style = MaterialTheme.typography.labelSmall, color = labelColor)
            Text("06", Modifier.align(Alignment.CenterEnd), style = MaterialTheme.typography.labelSmall, color = labelColor)
            Text("18", Modifier.align(Alignment.CenterStart), style = MaterialTheme.typography.labelSmall, color = labelColor)
        }
        // Öne çıkanlar
        if (d.firstOut != null || d.lastIn != null) Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (h in listOfNotNull(d.firstOut, d.lastIn)) Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp)
            ) {
                val ongoing = h.first.startsWith("~")
                Text(h.first.removePrefix("~"), style = MaterialTheme.typography.labelMedium, color = labelColor, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.Bottom) {
                    if (ongoing && !isTr()) Text(L("'dan beri") + " ", Modifier.padding(bottom = 3.dp), style = MaterialTheme.typography.labelMedium, color = labelColor)
                    Text(fmtTime(h.second), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (ongoing && isTr()) Text(" " + L("'dan beri"), Modifier.padding(bottom = 3.dp), style = MaterialTheme.typography.labelMedium, color = labelColor)
                }
            }
        }
        // Gün nerede geçti
        Text(L("Gün nerede geçti"), Modifier.padding(top = 18.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, color = labelColor)
        val maxMs = d.legend.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
        for ((name, ms, color) in d.legend) Column(Modifier.padding(vertical = 5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
                Spacer(Modifier.width(8.dp))
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(fmtDuration(ms), style = MaterialTheme.typography.labelLarge, color = labelColor)
            }
            Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(track)) {
                Box(Modifier.fillMaxWidth(ms.toFloat() / maxMs).height(4.dp).background(color))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
