package com.roc.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.roc.data.LocationDb
import com.roc.data.Place
import com.roc.data.Timeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Görüntülenen dönem. dailyFrom/dailyTo (gün içi dakika) verilirse her gün yalnızca o saatler alınır. */
data class Period(val from: Long, val to: Long, val dailyFrom: Int = -1, val dailyTo: Int = -1) {
    val hasDaily get() = dailyFrom >= 0 && dailyTo >= 0
    fun inWindow(minuteOfDay: Int): Boolean = !hasDaily ||
        if (dailyFrom <= dailyTo) minuteOfDay in dailyFrom until dailyTo
        else minuteOfDay >= dailyFrom || minuteOfDay < dailyTo
}

private val dShort = DateTimeFormatter.ofPattern("d MMM yyyy", TR)
private val dtShort = DateTimeFormatter.ofPattern("d MMM HH:mm", TR)
fun fmtDateTime(ms: Long): String = dtShort.format(Instant.ofEpochMilli(ms).atZone(zone))
fun fmtMinute(m: Int) = "%02d:%02d".format(m / 60, m % 60)

private fun LocalDate.utcMs() = toEpochDay() * 86_400_000L
private fun utcMsToDate(ms: Long) = LocalDate.ofEpochDay(Math.floorDiv(ms, 86_400_000L))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RangeDialog(initial: Period?, onApply: (Period) -> Unit, onDismiss: () -> Unit) {
    val now = LocalDateTime.now()
    val initFrom = initial?.let { Instant.ofEpochMilli(it.from).atZone(zone).toLocalDateTime() } ?: now.minusHours(3).withSecond(0).withNano(0)
    val initTo = initial?.let { Instant.ofEpochMilli(it.to).atZone(zone).toLocalDateTime() } ?: now.withSecond(0).withNano(0)
    var fromDate by remember { mutableStateOf(initFrom.toLocalDate()) }
    var fromTime by remember { mutableStateOf(if (initial?.hasDaily == true) LocalTime.of(initial.dailyFrom / 60, initial.dailyFrom % 60) else initFrom.toLocalTime()) }
    var toDate by remember { mutableStateOf(if (initial?.hasDaily == true) initTo.toLocalDate().minusDays(1) else initTo.toLocalDate()) }
    var toTime by remember { mutableStateOf(if (initial?.hasDaily == true) LocalTime.of(initial.dailyTo / 60, initial.dailyTo % 60) else initTo.toLocalTime()) }
    var daily by remember { mutableStateOf(initial?.hasDaily == true) }
    var picking by remember { mutableStateOf("") } // fromDate, fromTime, toDate, toTime

    fun build(): Period? {
        if (daily) {
            val from = fromDate.startMs()
            val to = toDate.plusDays(1).startMs()
            if (to <= from) return null
            return Period(from, to, fromTime.hour * 60 + fromTime.minute, toTime.hour * 60 + toTime.minute)
        }
        val from = fromDate.atTime(fromTime).atZone(zone).toInstant().toEpochMilli()
        val to = toDate.atTime(toTime).atZone(zone).toInstant().toEpochMilli()
        return if (to > from) Period(from, to) else null
    }

    fun preset(from: LocalDateTime, to: LocalDateTime) {
        fromDate = from.toLocalDate(); fromTime = from.toLocalTime()
        toDate = to.toLocalDate(); toTime = to.toLocalTime(); daily = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("Zaman aralığı")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val n = LocalDateTime.now().withSecond(0).withNano(0)
                    AssistChip(onClick = { preset(n.minusHours(3), n) }, label = { Text(L("Son 3 saat")) })
                    AssistChip(onClick = { preset(n.toLocalDate().minusDays(1).atStartOfDay(), n.toLocalDate().atStartOfDay()) }, label = { Text(L("Dün")) })
                    AssistChip(onClick = { preset(n.toLocalDate().minusDays(6).atStartOfDay(), n) }, label = { Text(L("Son 7 gün")) })
                    AssistChip(onClick = { preset(n.toLocalDate().withDayOfMonth(1).atStartOfDay(), n) }, label = { Text(L("Bu ay")) })
                }
                Text(L("Başlangıç"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picking = "fromDate" }, Modifier.weight(1.4f)) { Text(dShort.format(fromDate)) }
                    OutlinedButton(onClick = { picking = "fromTime" }, Modifier.weight(1f)) { Text(fmtMinute(fromTime.hour * 60 + fromTime.minute)) }
                }
                Text(L("Bitiş"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picking = "toDate" }, Modifier.weight(1.4f)) { Text(dShort.format(toDate)) }
                    OutlinedButton(onClick = { picking = "toTime" }, Modifier.weight(1f)) { Text(fmtMinute(toTime.hour * 60 + toTime.minute)) }
                }
                Row(Modifier.fillMaxWidth().clickable { daily = !daily }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = daily, onCheckedChange = { daily = it })
                    Column {
                        Text(L("Her gün yalnızca bu saatler"), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            L("Ör. bir hafta boyunca her gün %1\$s–%2\$s arası", fmtMinute(fromTime.hour * 60 + fromTime.minute), fmtMinute(toTime.hour * 60 + toTime.minute)),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (build() == null) Text(L("Bitiş, başlangıçtan sonra olmalı"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { build()?.let(onApply) }, enabled = build() != null) { Text(L("Göster")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("Vazgeç")) } }
    )

    when (picking) {
        "fromDate", "toDate" -> {
            val st = rememberDatePickerState(
                initialSelectedDateMillis = (if (picking == "fromDate") fromDate else toDate).utcMs()
            )
            DatePickerDialog(
                onDismissRequest = { picking = "" },
                confirmButton = {
                    TextButton(onClick = {
                        st.selectedDateMillis?.let { val d = utcMsToDate(it); if (picking == "fromDate") fromDate = d else toDate = d }
                        picking = ""
                    }) { Text(L("Tamam")) }
                },
                dismissButton = { TextButton(onClick = { picking = "" }) { Text(L("Vazgeç")) } }
            ) { DatePicker(st) }
        }
        "fromTime", "toTime" -> {
            val cur = if (picking == "fromTime") fromTime else toTime
            val st = rememberTimePickerState(cur.hour, cur.minute, is24Hour = true)
            AlertDialog(
                onDismissRequest = { picking = "" },
                text = { TimePicker(st) },
                confirmButton = {
                    TextButton(onClick = {
                        val t = LocalTime.of(st.hour, st.minute)
                        if (picking == "fromTime") fromTime = t else toTime = t
                        picking = ""
                    }) { Text(L("Tamam")) }
                },
                dismissButton = { TextButton(onClick = { picking = "" }) { Text(L("Vazgeç")) } }
            )
        }
    }
}

@Composable
fun NameDialog(initial: String = "", onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(L("Bu yere isim ver")) },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text(L("Ör. İş, Ev, Spor salonu")) })
                Spacer(Modifier.height(6.dp))
                Text(L("150 m çevresindeki duraklar bu isimle görünür."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name.trim()) }, enabled = name.isNotBlank()) { Text(L("Kaydet")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(L("Vazgeç")) } }
    )
}

/**
 * L("Burada ne zaman bulundum?") — bir noktanın 150 m yakınındaki tüm ziyaretler,
 * geliş ve çıkış saatleriyle. Kayıtlı yerler için de kullanılır.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisitsSheet(
    lat: Double, lon: Double, place: Place?,
    onOpenDay: (LocalDate) -> Unit,
    onName: () -> Unit,
    onDeletePlace: (Place) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    var visits by remember { mutableStateOf<List<Pair<Long, Long>>?>(null) }
    var address by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lat, lon) {
        visits = withContext(Dispatchers.IO) {
            Timeline.visits(LocationDb.get(ctx).near(lat, lon, (place?.radius ?: 150f).toDouble())).reversed()
        }
        if (place == null) address = withContext(Dispatchers.IO) { shortAddress(ctx, lat, lon) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    place?.name ?: address ?: L("Seçilen nokta"), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                val v = visits
                Text(
                    if (v == null) L("Yükleniyor…") else if (v.isEmpty()) L("Burada hiç bulunmamışsın") else L("%1\$s kez · toplam %2\$s", v.size, fmtDuration(v.sumOf { it.second - it.first })),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (place == null) OutlinedButton(onClick = onName) { Text(L("İsim ver")) }
            else TextButton(onClick = { onDeletePlace(place) }) { Text(L("İsmi kaldır"), color = MaterialTheme.colorScheme.error) }
        }
        val v = visits
        if (v == null) {
            CircularProgressIndicator(Modifier.padding(24.dp).align(Alignment.CenterHorizontally))
        } else if (v.isNotEmpty()) {
            HorizontalDivider()
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(v) { (s, e) ->
                    val d = Instant.ofEpochMilli(s).atZone(zone).toLocalDate()
                    val sameDay = Instant.ofEpochMilli(e).atZone(zone).toLocalDate() == d
                    ListItem(
                        headlineContent = { Text(DateTimeFormatter.ofPattern("d MMMM yyyy, EEEE", TR).format(d)) },
                        supportingContent = {
                            Text(
                                if (e - s < 3 * 60_000) L("Geçiş · %1\$s", fmtTime(s))
                                else L("Geliş %1\$s · Çıkış %2\$s", fmtTime(s), if (sameDay) fmtTime(e) else fmtDateTime(e))
                            )
                        },
                        trailingContent = { if (e - s >= 3 * 60_000) Text(fmtDuration(e - s), style = MaterialTheme.typography.labelLarge) },
                        modifier = Modifier.clickable { onOpenDay(d) }
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** Gün seçici: takvim + L("Bugün") ve L("1 yıl önce") kısayolları. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayPickerDialog(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val today = LocalDate.now()
    val st = rememberDatePickerState(
        initialSelectedDateMillis = initial.utcMs(),
        selectableDates = object : androidx.compose.material3.SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcMsToDate(utcTimeMillis) <= today
        }
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { st.selectedDateMillis?.let { onPick(utcMsToDate(it)) } ?: onDismiss() }) { Text(L("Git")) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onPick(initial.minusYears(1)) }) { Text(L("1 yıl önce")) }
                TextButton(onClick = { onPick(today) }) { Text(L("Bugün")) }
            }
        }
    ) { DatePicker(st, showModeToggle = false) }
}

@Composable
fun NoteDialog(
    initial: String, canDelete: Boolean, onSave: (String, Boolean) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit,
    initialCapsule: Boolean = false,
) {
    var text by remember { mutableStateOf(initial) }
    var capsule by remember { mutableStateOf(initialCapsule) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (canDelete) L("Notu düzenle") else L("Not ekle")) },
        text = {
            Column {
                OutlinedTextField(
                    text, { text = it }, minLines = 3, maxLines = 8,
                    placeholder = { Text(L("Ör. Annemlere gittik, doğum günü")) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth().clickable { capsule = !capsule }.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(capsule, { capsule = it })
                    Column {
                        Text(L("Buraya gelince hatırlat"), style = MaterialTheme.typography.bodyMedium)
                        Text(L("Bir dahaki gelişinde (en erken yarın) bu not bildirim olarak gelir"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.trim(), capsule) }, enabled = text.isNotBlank()) { Text(L("Kaydet")) } },
        dismissButton = {
            Row {
                if (canDelete) TextButton(onClick = onDelete) { Text(L("Sil"), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text(L("Vazgeç")) }
            }
        }
    )
}

/** Aynı yol, farklı gün: bu iki yer arasındaki tüm yolculuklar (son 180 gün). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripsSheet(fromId: String, toId: String, fromName: String, toName: String, onOpenDay: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var trips by remember { mutableStateOf<List<com.roc.data.Insights.Trip>?>(null) }
    LaunchedEffect(fromId, toId) {
        trips = withContext(Dispatchers.IO) {
            val db = LocationDb.get(ctx)
            val places = db.places()
            val today = LocalDate.now()
            (0L until 180L).flatMap { i ->
                val d = today.minusDays(i)
                val (_, segs) = daySegs(db, d)
                com.roc.data.Insights.trips(d, segs) { la, lo -> placeId(la, lo, places) }
                    .filter { it.fromId == fromId && it.toId == toId }
            }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text("$fromName → $toName", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2)
            val t = trips
            if (t == null) CircularProgressIndicator(Modifier.padding(24.dp).align(Alignment.CenterHorizontally))
            else if (t.isEmpty()) Text(L("Son 6 ayda başka sefer yok."), Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else {
                val fastest = t.minBy { it.end - it.start }; val slowest = t.maxBy { it.end - it.start }
                val avg = t.map { it.end - it.start }.average().toLong()
                Text(L("%1\$s sefer · ortalama %2\$s · en hızlı %3\$s", t.size, fmtDuration(avg), fmtDuration(fastest.end - fastest.start)),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(top = 8.dp)) {
                    items(t) { tr ->
                        val tag = when (tr) { fastest -> L(" · en hızlı"); slowest -> L(" · en yavaş"); else -> "" }
                        ListItem(
                            headlineContent = { Text(DateTimeFormatter.ofPattern("d MMMM EEEE", TR).format(tr.day) + tag) },
                            supportingContent = { Text("${fmtTime(tr.start)} → ${fmtTime(tr.end)} · ${fmtDistance(tr.distance)}") },
                            trailingContent = { Text(fmtDuration(tr.end - tr.start), style = MaterialTheme.typography.labelLarge) },
                            modifier = Modifier.clickable { onOpenDay(tr.day) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
