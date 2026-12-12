package com.roc.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.roc.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Mesai defteri: konumdan otomatik, elle düzeltilebilir; fazla mesai ve nedeni. */
@Composable
fun ShiftScreen() {
    val ctx = LocalContext.current
    val db = remember { LocationDb.get(ctx) }
    var ym by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val month = YearMonth.parse(ym)
    var reload by remember { mutableIntStateOf(0) }
    var days by remember { mutableStateOf<List<WorkDay>?>(null) }
    var edit by remember { mutableStateOf<LocalDate?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    LaunchedEffect(ym, reload) {
        days = null
        days = withContext(Dispatchers.IO) { loadMonth(ctx, db, month) }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ ym = month.minusMonths(1).toString() }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, L("Önceki ay")) }
            Text(DateTimeFormatter.ofPattern("MMMM yyyy", TR).format(month).replaceFirstChar { it.uppercase(TR) },
                Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            IconButton({ ym = month.plusMonths(1).toString() }, enabled = month < YearMonth.now()) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, L("Sonraki ay")) }
        }
        val l = days
        if (l == null) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)); return@Column }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard(L("Çalışma"), fmtDuration(l.sumOf { it.netMs }), Modifier.weight(1f), sub = L("%1\$s gün", l.count { it.netMs > 0 }))
            StatCard(L("Fazla mesai"), fmtDuration(l.sumOf { it.overtimeMs }), Modifier.weight(1f), sub = L("%1\$s gün", l.count { it.overtimeMs > 0 }))
        }
        val missing = l.count { it.overtimeMs >= 15 * 60_000L && it.reason.isEmpty() }
        if (missing > 0) Text(L("%1\$s günün fazla mesai nedeni eksik", missing), Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip({ pickDate(ctx, month) { edit = it } }, { Text(L("Gün ekle")) }, leadingIcon = { Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)) })
            AssistChip({ showSettings = true }, { Text(L("Normal mesai · %1\$s–%2\$s", fmtMinute(Prefs.workStartMin(ctx)), fmtMinute(Prefs.workEndMin(ctx)))) },
                leadingIcon = { Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp)) })
            AssistChip({ share(ctx, month, l) }, { Text(L("Dışa aktar")) }, leadingIcon = { Icon(Icons.Outlined.IosShare, null, Modifier.size(18.dp)) })
        }
        if (l.isEmpty()) Text(
            if (Home.work == null) L("İş yerin henüz tanınmadı. \"Gün ekle\" ile elle kayıt girebilir ya da bir durağa \"İş\" adını verebilirsin.")
            else L("Bu ay İş'te kayıt yok."), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f)) {
            items(l.sortedByDescending { it.date }, key = { it.date.toEpochDay() }) { w -> DayRow(w) { edit = w.date } }
        }
    }
    edit?.let { d -> ShiftDialog(ctx, db, d, days?.firstOrNull { it.date == d }, onDone = { edit = null; reload++ }) }
    if (showSettings) WorkSettingsDialog { showSettings = false; reload++ }
}

@Composable
private fun DayRow(w: WorkDay, onClick: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(DateTimeFormatter.ofPattern("d MMM EEE", TR).format(w.date), Modifier.width(92.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text("${w.start?.let { fmtTime(it) } ?: "–"} – ${w.end?.let { fmtTime(it) } ?: "–"}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (w.edited) Icon(Icons.Outlined.Edit, L("düzenlendi"), Modifier.size(14.dp).padding(end = 2.dp), tint = muted)
            Text(fmtDuration(w.netMs), style = MaterialTheme.typography.labelLarge)
        }
        val info = buildList {
            if (w.overtimeMs > 0) add(L("+%1\$s fazla mesai", fmtDuration(w.overtimeMs)) + (if (w.reason.isNotEmpty()) " · ${w.reason}" else " · " + L("neden yok")))
            if (w.edited && w.presentTo != null && w.end != null && kotlin.math.abs(w.presentTo - w.end) > 10 * 60_000L)
                add(L("konum: %1\$s'e kadar İş'te", fmtTime(w.presentTo)))
            if (w.manual) add(L("elle eklendi"))
            if (w.breakMin > 0) add(L("ara %1\$s dk", w.breakMin))
        }
        if (info.isNotEmpty()) Text(info.joinToString(" · "), Modifier.padding(start = 92.dp, top = 2.dp), style = MaterialTheme.typography.bodySmall,
            color = if (w.overtimeMs > 0 && w.reason.isEmpty()) MaterialTheme.colorScheme.tertiary else muted)
    }
}

@Composable
private fun ShiftDialog(ctx: Context, db: LocationDb, date: LocalDate, w: WorkDay?, onDone: () -> Unit) {
    val old = remember(date) { db.shift(date.toEpochDay()) }
    var start by remember { mutableStateOf(w?.start ?: Work.at(date, Prefs.workStartMin(ctx))) }
    var end by remember { mutableStateOf(w?.end ?: Work.at(date, Prefs.workEndMin(ctx))) }
    var brk by remember { mutableStateOf((w?.breakMin ?: 0).toString()) }
    var reason by remember { mutableStateOf(w?.reason ?: "") }
    var note by remember { mutableStateOf(w?.note ?: "") }
    val reasons = remember { db.recentReasons() + listOf(L("Yoğunluk"), L("Toplantı"), L("Arıza / acil iş")) }.distinct()
    fun pick(t: Long, set: (Long) -> Unit) {
        val z = java.time.Instant.ofEpochMilli(t).atZone(zone)
        TimePickerDialog(ctx, { _, h, m -> set(Work.at(date, h * 60 + m)) }, z.hour, z.minute, android.text.format.DateFormat.is24HourFormat(ctx)).show()
    }
    AlertDialog(onDismissRequest = onDone,
        title = { Text(DateTimeFormatter.ofPattern("d MMMM EEEE", TR).format(date)) },
        text = {
            Column(Modifier.verticalScrollSafe()) {
                if (w?.presentFrom != null) Text(L("Konuma göre İş'te: %1\$s – %2\$s", fmtTime(w.presentFrom), fmtTime(w.presentTo ?: w.presentFrom)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton({ pick(start) { start = it } }, Modifier.weight(1f)) { Text(L("Başlangıç ") + fmtTime(start)) }
                    OutlinedButton({ pick(end) { end = it } }, Modifier.weight(1f)) { Text(L("Bitiş ") + fmtTime(end)) }
                }
                OutlinedTextField(brk, { brk = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                    label = { Text(L("Ara (dakika)")) },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                OutlinedTextField(reason, { reason = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text(L("Fazla mesai nedeni")) })
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (r in reasons) SuggestionChip({ reason = r }, { Text(r) })
                }
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth().padding(top = 4.dp), label = { Text(L("Not (kim istedi, detay)")) })
            }
        },
        confirmButton = { TextButton({
            db.putShift(Shift(date.toEpochDay(), start, if (end > start) end else end + 86_400_000L, brk.toIntOrNull() ?: 0, reason.trim(), note.trim(),
                confirmed = true, manual = old?.manual ?: (w?.presentFrom == null)))
            onDone()
        }) { Text(L("Kaydet")) } },
        dismissButton = { Row {
            if (old != null) TextButton({ db.deleteShift(date.toEpochDay()); onDone() }) { Text(if (w?.presentFrom != null) L("Konuma dön") else L("Sil")) }
            TextButton(onDone) { Text(L("Vazgeç")) }
        } })
}

@Composable
private fun Modifier.verticalScrollSafe() = this.then(Modifier.verticalScroll(rememberScrollState()))

@Composable
private fun WorkSettingsDialog(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var s by remember { mutableIntStateOf(Prefs.workStartMin(ctx)) }
    var e by remember { mutableIntStateOf(Prefs.workEndMin(ctx)) }
    var days by remember { mutableIntStateOf(Prefs.workDays(ctx)) }
    var ask by remember { mutableStateOf(Prefs.shiftAsk(ctx)) }
    fun pick(init: Int, set: (Int) -> Unit) = TimePickerDialog(ctx, { _, h, m -> set(h * 60 + m) }, init / 60, init % 60,
        android.text.format.DateFormat.is24HourFormat(ctx)).show()
    AlertDialog(onDismissRequest = onDone, title = { Text(L("Normal mesai")) },
        text = { Column {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ pick(s) { s = it } }, Modifier.weight(1f)) { Text(fmtMinute(s)) }
                OutlinedButton({ pick(e) { e = it } }, Modifier.weight(1f)) { Text(fmtMinute(e)) }
            }
            Text(L("İş günleri"), Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                weekdayShort().forEachIndexed { i, n ->
                    val on = (days shr i) and 1 == 1
                    Box(Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { days = days xor (1 shl i) }, contentAlignment = Alignment.Center) {
                        Text(n.take(2), style = MaterialTheme.typography.labelMedium,
                            color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(L("Mesaiyi sor"), style = MaterialTheme.typography.bodyLarge)
                    Text(L("Bitişten sonra hâlâ İş'teysen \"devam ediyor mu?\", eve varınca fazla mesai nedenini sorar"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(ask, { ask = it })
            }
        } },
        confirmButton = { TextButton({
            Prefs.setWorkStartMin(ctx, s); Prefs.setWorkEndMin(ctx, e); Prefs.setWorkDays(ctx, days); Prefs.setShiftAsk(ctx, ask); onDone()
        }) { Text(L("Kaydet")) } },
        dismissButton = { TextButton(onDone) { Text(L("Vazgeç")) } })
}

private fun pickDate(ctx: Context, m: YearMonth, onPick: (LocalDate) -> Unit) {
    val d = if (m == YearMonth.now()) LocalDate.now() else m.atDay(1)
    DatePickerDialog(ctx, { _, y, mo, day -> onPick(LocalDate.of(y, mo + 1, day)) }, d.year, d.monthValue - 1, d.dayOfMonth)
        .apply { datePicker.maxDate = System.currentTimeMillis() }.show()
}

internal fun loadMonth(ctx: Context, db: LocationDb, month: YearMonth): List<WorkDay> {
    Home.load(ctx, db)
    val today = LocalDate.now()
    val shifts = db.shiftsBetween(month.atDay(1).toEpochDay(), month.plusMonths(1).atDay(1).toEpochDay())
    return (1..month.lengthOfMonth()).map { month.atDay(it) }.filter { !it.isAfter(today) }.mapNotNull { d ->
        val segs = if (Home.work != null) daySegs(db, d).second else emptyList()
        Work.build(ctx, d, segs, shifts[d.toEpochDay()])
    }
}

private fun share(ctx: Context, m: YearMonth, l: List<WorkDay>) {
    val csv = buildString {
        appendLine(L("tarih,başlangıç,bitiş,ara_dk,net_dk,fazla_mesai_dk,neden,not,konum_giriş,konum_çıkış,düzenlendi"))
        for (w in l.sortedBy { it.date }) appendLine(listOf(w.date, w.start?.let { fmtTime(it) } ?: "", w.end?.let { fmtTime(it) } ?: "", w.breakMin,
            w.netMs / 60_000, w.overtimeMs / 60_000, "\"${w.reason.replace("\"", "'")}\"", "\"${w.note.replace("\"", "'")}\"",
            w.presentFrom?.let { fmtTime(it) } ?: "", w.presentTo?.let { fmtTime(it) } ?: "", if (w.edited) 1 else 0).joinToString(","))
    }
    val f = java.io.File(ctx.cacheDir, "exports").apply { mkdirs() }.let { java.io.File(it, "roc-mesai-$m.csv") }.apply { writeText(csv) }
    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), L("Mesai defteri")))
}
